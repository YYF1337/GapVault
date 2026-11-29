package org.gapvault.cold.vault

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import com.lambdapioneer.argon2kt.Argon2Kt
import com.lambdapioneer.argon2kt.Argon2Mode
import java.nio.ByteBuffer
import java.security.KeyStore
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * 保险库密码学原语。
 *
 * 随机 DEK 由 Android Keystore 密钥与 Argon2id 口令密钥分别包装；
 * 数据使用 AES-256-GCM 加密，所有中间密钥用后清零。
 */
internal object VaultCrypto {

    private const val ANDROID_KEYSTORE = "AndroidKeyStore"
    private const val KEY_ALIAS = "org.gapvault.vault.v1"
    private const val TRANSFORMATION = "AES/GCM/NoPadding"
    private const val TAG_BITS = 128
    private const val IV_BYTES = 12

    const val DEK_BYTES = 32
    const val SALT_BYTES = 16
    const val ARGON2_ITERATIONS = 3
    const val ARGON2_MEMORY_KIB = 64 * 1024

    /** 解锁时的内存上限；恶意保险库不得触发过量分配。 */
    const val MAX_MEMORY_KIB = 256 * 1024
    const val ARGON2_PARALLELISM = 1

    /** Argon2id 参数，随密文保存以便后续调整；读取时校验范围，防止解锁资源耗尽。 */
    data class Argon2Params(
        val iterations: Int = ARGON2_ITERATIONS,
        val memoryKib: Int = ARGON2_MEMORY_KIB,
        val parallelism: Int = ARGON2_PARALLELISM
    ) {
        init {
            require(iterations in 1..16) { "Argon2 迭代次数超出范围" }
            require(parallelism in 1..16) { "Argon2 并行度超出范围" }
            require(memoryKib >= 8 * parallelism && memoryKib <= MAX_MEMORY_KIB) {
                "Argon2 内存参数超出范围"
            }
        }
    }

    private val random = SecureRandom()

    fun randomBytes(size: Int): ByteArray = ByteArray(size).also(random::nextBytes)

    fun aesGcmEncrypt(key: ByteArray, plain: ByteArray): ByteArray {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"))
        val iv = cipher.iv
        val encrypted = cipher.doFinal(plain)
        return iv + encrypted
    }

    fun aesGcmDecrypt(key: ByteArray, blob: ByteArray): ByteArray {
        require(blob.size > IV_BYTES) { "密文长度非法" }
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(
            Cipher.DECRYPT_MODE,
            SecretKeySpec(key, "AES"),
            GCMParameterSpec(TAG_BITS, blob, 0, IV_BYTES)
        )
        return cipher.doFinal(blob, IV_BYTES, blob.size - IV_BYTES)
    }

    fun keystoreEncrypt(plain: ByteArray): ByteArray {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, keystoreKey())
        return cipher.iv + cipher.doFinal(plain)
    }

    fun keystoreDecrypt(blob: ByteArray): ByteArray {
        require(blob.size > IV_BYTES) { "密文长度非法" }
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(
            Cipher.DECRYPT_MODE,
            keystoreKey(),
            GCMParameterSpec(TAG_BITS, blob, 0, IV_BYTES)
        )
        return cipher.doFinal(blob, IV_BYTES, blob.size - IV_BYTES)
    }

    fun deleteKeystoreKey() {
        val store = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        if (store.containsAlias(KEY_ALIAS)) store.deleteEntry(KEY_ALIAS)
    }

    fun derivePasswordKey(
        password: ByteArray,
        salt: ByteArray,
        params: Argon2Params = Argon2Params()
    ): ByteArray {
        val passwordBuffer = directBuffer(password)
        val saltBuffer = directBuffer(salt)
        try {
            val result = Argon2Kt().hash(
                mode = Argon2Mode.ARGON2_ID,
                password = passwordBuffer,
                salt = saltBuffer,
                tCostInIterations = params.iterations,
                mCostInKibibyte = params.memoryKib,
                parallelism = params.parallelism,
                hashLengthInBytes = DEK_BYTES
            )
            return result.rawHashAsByteArray()
        } finally {
            wipe(passwordBuffer)
            wipe(saltBuffer)
        }
    }

    private fun directBuffer(bytes: ByteArray): ByteBuffer =
        ByteBuffer.allocateDirect(bytes.size).apply {
            put(bytes)
            flip()
        }

    private fun wipe(buffer: ByteBuffer) {
        buffer.clear()
        buffer.put(ByteArray(buffer.capacity()))
        buffer.clear()
    }

    private fun keystoreKey(): SecretKey {
        val store = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        (store.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        generator.init(
            KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .setRandomizedEncryptionRequired(true)
                .build()
        )
        return generator.generateKey()
    }
}
