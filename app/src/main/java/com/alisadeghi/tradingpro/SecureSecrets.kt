package com.alisadeghi.tradingpro

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** نگهداری رمزگذاری‌شده کلیدهای API با کلید AES داخل Android Keystore */
object SecureSecrets {
    private const val PREF = "nobitex_secure"
    private const val KEY_ALIAS = "alisadeghi_nobitex_aes"

    private fun secretKey(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        gen.init(KeyGenParameterSpec.Builder(KEY_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setRandomizedEncryptionRequired(true).build())
        return gen.generateKey()
    }

    fun save(context: Context, apiKey: String, privateKey: String) {
        val plain = "$apiKey\n$privateKey".toByteArray(Charsets.UTF_8)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, secretKey())
        val encrypted = cipher.doFinal(plain)
        context.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit()
            .putString("iv", Base64.encodeToString(cipher.iv, Base64.NO_WRAP))
            .putString("data", Base64.encodeToString(encrypted, Base64.NO_WRAP)).apply()
    }

    fun load(context: Context): Pair<String, String>? = runCatching {
        val p = context.getSharedPreferences(PREF, Context.MODE_PRIVATE)
        val iv = Base64.decode(p.getString("iv", "") ?: "", Base64.NO_WRAP)
        val data = Base64.decode(p.getString("data", "") ?: "", Base64.NO_WRAP)
        if (iv.isEmpty() || data.isEmpty()) return null
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, secretKey(), GCMParameterSpec(128, iv))
        val values = String(cipher.doFinal(data), Charsets.UTF_8).split("\n", limit = 2)
        values[0] to values[1]
    }.getOrNull()

    fun clear(context: Context) {
        context.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit().clear().apply()
    }
}
