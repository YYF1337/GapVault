package org.gapvault.view.watch

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Monero view key 的本地加密存储。
 *
 * view key 可读取该钱包全部收支，因此不以明文落盘：
 * 使用 Android Keystore 中不可导出的 AES-256-GCM 密钥加密，按地址索引。
 * 密钥丢失（如清除应用数据）只影响观察功能，不涉及资金。
 */
class MoneroViewKeyStore(context: Context) {

    private val prefs = context.getSharedPreferences("gapvault.monero.viewkeys", Context.MODE_PRIVATE)

    fun has(address: String): Boolean = prefs.contains(keyOf(address))

    fun get(address: String): String? {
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
            val plain = cipher.doFinal(raw, IV_BYTES, raw.size - IV_BYTES)
            String(plain, Charsets.US_ASCII).also { plain.fill(0) }
        }.getOrNull()
    }

    fun put(address: String, viewKeyHex: String): Boolean = runCatching {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, secretKey())
        val encrypted = cipher.doFinal(viewKeyHex.toByteArray(Charsets.US_ASCII))
        val payload = cipher.iv + encrypted
        prefs.edit().putString(keyOf(address), Base64.encodeToString(payload, Base64.NO_WRAP)).apply()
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
        const val ALIAS = "gapvault.monero.viewkey.v1"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val IV_BYTES = 12
        const val TAG_BITS = 128
    }
}
