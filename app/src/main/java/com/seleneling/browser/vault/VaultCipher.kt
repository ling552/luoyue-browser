package com.seleneling.browser.vault

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** 加密单条密码。实现不得记录明文；[aad] 把密文绑定到具体条目，防止条目间互换密文。 */
interface VaultCipher {
    fun encrypt(plain: ByteArray, aad: ByteArray): ByteArray
    fun decrypt(blob: ByteArray, aad: ByteArray): ByteArray
}

/**
 * AES-256-GCM。密文格式：`[版本 1 字节][IV 12 字节][密文+16 字节标签]`。
 * IV 由 Cipher 随机生成（Keystore 密钥强制随机 IV）。
 * 生产环境 [key] 来自 AndroidKeyStore（[KeystoreKeys]）；单元测试传入软件密钥。
 */
class AesGcmVaultCipher(private val key: () -> SecretKey) : VaultCipher {
    override fun encrypt(plain: ByteArray, aad: ByteArray): ByteArray {
        val c = Cipher.getInstance(TRANSFORM)
        c.init(Cipher.ENCRYPT_MODE, key())
        c.updateAAD(aad)
        val iv = c.iv
        require(iv.size == IV_BYTES) { "unexpected iv" }
        val ct = c.doFinal(plain)
        return byteArrayOf(VERSION) + iv + ct
    }

    override fun decrypt(blob: ByteArray, aad: ByteArray): ByteArray {
        require(blob.size > 1 + IV_BYTES && blob[0] == VERSION) { "bad vault blob" }
        val c = Cipher.getInstance(TRANSFORM)
        c.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, blob, 1, IV_BYTES))
        c.updateAAD(aad)
        return c.doFinal(blob, 1 + IV_BYTES, blob.size - 1 - IV_BYTES)
    }

    companion object {
        const val TRANSFORM = "AES/GCM/NoPadding"
        const val IV_BYTES = 12
        const val VERSION: Byte = 1
    }
}

/**
 * AndroidKeyStore 里的保险箱密钥：AES-256，GCM，不可导出。
 * 不设「每次使用需用户验证」：登录后保存密码时要在后台加密，不能弹验证；
 * 查看 / 复制由界面层的 BiometricPrompt 把关（见 VaultAuth）。
 */
object KeystoreKeys {
    const val ALIAS = "luoyue_password_vault_v1"
    private const val PROVIDER = "AndroidKeyStore"

    @Synchronized
    fun getOrCreate(): SecretKey {
        val ks = KeyStore.getInstance(PROVIDER).apply { load(null) }
        (ks.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, PROVIDER)
        gen.init(
            KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .setRandomizedEncryptionRequired(true)
                .build(),
        )
        return gen.generateKey()
    }
}
