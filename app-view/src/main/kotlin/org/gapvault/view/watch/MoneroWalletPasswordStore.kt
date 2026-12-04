package org.gapvault.view.watch

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * wallet2 观察钱包文件的随机口令。
 *
 * 口令仅用于 wallet2 的本地文件加密，不能替代 view key 的访问控制；
 * 使用 Android Keystore 不可导出的 AES-256-GCM 密钥包装后按地址保存。
 */
class MoneroWalletPasswordStore(context: Context) {

    private val prefs = context.getSharedPreferences("gapvault.monero.wallet", Context.MODE_PRIVATE)

    fun ensure(address: String): ByteArray {
        get(address)?.let { return it }
        val password = ByteArray(32).also { SecureRandom().nextBytes(it) }
        check(put(address, password)) { "无法保存 Monero 钱包口令" }
        return password
    }

    fun get(address: String): ByteArray? {
        val stored = prefs.getString(keyOf(address), null) ?: return null
        return runCatching {
            val raw = Base64.decode(stored, Base64.NO_WRAP)
            if (raw.size <= IV_BYTES) return null
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(
                Cipher.DECRYPT_MODE,
                secretKey(),
                GCMParameterSpec(TAG_BITS, raw, 0, IV_BYTES)
            )
            cipher.doFinal(raw, IV_BYTES, raw.size - IV_BYTES)
        }.getOrNull()
    }

    fun put(address: String, password: ByteArray): Boolean = runCatching {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, secretKey())
        val encrypted = cipher.doFinal(password)
        val payload = cipher.iv + encrypted
        prefs.edit()
            .putString(keyOf(address), Base64.encodeToString(payload, Base64.NO_WRAP))
            .apply()
        true
    }.getOrDefault(false)

    fun remove(address: String) {
        prefs.edit().remove(keyOf(address)).apply()
    }

    private fun keyOf(address: String): String = "v1:$address"

    private fun secretKey(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getEntry(ALIAS, null) as? KeyStore.SecretKeyEntry)?.let { return it.secretKey }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        generator.init(
            KeyGenParameterSpec.Builder(
                ALIAS,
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

    private companion object {
        const val ALIAS = "gapvault.monero.wallet.pwd.v1"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val IV_BYTES = 12
        const val TAG_BITS = 128
    }
}
