package com.seleneling.browser.translate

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
 * 0.3.12：翻译供应商 API Key 加密存储。
 *
 * 仅使用 AndroidKeyStore 中的 AES-256-GCM 硬件/系统密钥加密后写入独立 SharedPreferences，
 * 绝不写入普通设置文件、绝不参与数据导出、绝不打日志。
 */
interface TranslateKeyCipher {
    fun encrypt(plain: String): String?
    fun decrypt(encoded: String): String?
}

object AndroidKeyStoreTranslateCipher : TranslateKeyCipher {
    private const val ANDROID_KEYSTORE = "AndroidKeyStore"
    private const val KEY_ALIAS = "luoyue_translate_api_key_v1"
    private const val TRANSFORMATION = "AES/GCM/NoPadding"
    private const val TAG_BITS = 128

    private fun getOrCreateKey(): SecretKey {
        val ks = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        (ks.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        gen.init(
            KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build(),
        )
        return gen.generateKey()
    }

    override fun encrypt(plain: String): String? = runCatching {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
        val iv = cipher.iv
        val ct = cipher.doFinal(plain.toByteArray(Charsets.UTF_8))
        val packed = ByteArray(1 + iv.size + ct.size)
        packed[0] = iv.size.toByte()
        System.arraycopy(iv, 0, packed, 1, iv.size)
        System.arraycopy(ct, 0, packed, 1 + iv.size, ct.size)
        Base64.encodeToString(packed, Base64.NO_WRAP)
    }.getOrNull()

    override fun decrypt(encoded: String): String? = runCatching {
        val packed = Base64.decode(encoded, Base64.NO_WRAP)
        if (packed.size < 2) return null
        val ivLen = packed[0].toInt() and 0xFF
        if (ivLen <= 0 || packed.size <= 1 + ivLen) return null
        val iv = packed.copyOfRange(1, 1 + ivLen)
        val ct = packed.copyOfRange(1 + ivLen, packed.size)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), GCMParameterSpec(TAG_BITS, iv))
        String(cipher.doFinal(ct), Charsets.UTF_8)
    }.getOrNull()
}

class TranslateKeyStore(
    private val prefs: android.content.SharedPreferences,
    private val cipher: TranslateKeyCipher = AndroidKeyStoreTranslateCipher,
) {
    fun saveKey(providerId: String, rawKey: String): Boolean {
        val trimmed = rawKey.trim()
        if (trimmed.isEmpty()) {
            removeKey(providerId)
            return true
        }
        val enc = cipher.encrypt(trimmed) ?: return false
        prefs.edit().putString(keyFor(providerId), enc).apply()
        return true
    }

    fun readKey(providerId: String): String? {
        val enc = prefs.getString(keyFor(providerId), null) ?: return null
        return cipher.decrypt(enc)?.takeIf { it.isNotBlank() }
    }

    fun hasKey(providerId: String): Boolean = !prefs.getString(keyFor(providerId), null).isNullOrBlank()

    fun maskedKey(providerId: String): String =
        readKey(providerId)?.let { TranslateUrlPolicy.maskApiKey(it) } ?: "未填 Key"

    fun removeKey(providerId: String) {
        prefs.edit().remove(keyFor(providerId)).apply()
    }

    fun configuredIds(): Set<String> = prefs.all.keys
        .filter { it.startsWith(PREFIX) && !prefs.getString(it, null).isNullOrBlank() }
        .map { it.removePrefix(PREFIX) }
        .toSet()

    companion object {
        private const val PREFS_NAME = "luoyue_translate_keys_enc"
        private const val PREFIX = "k_"
        private fun keyFor(providerId: String) = PREFIX + providerId

        fun of(context: Context): TranslateKeyStore = TranslateKeyStore(
            context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE),
        )
    }
}
