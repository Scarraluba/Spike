package com.example.data.security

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
 * Hardware-backed Android Keystore (AES-256-GCM) storage for optional Authorised Deriv API Token
 * and custom Deriv App ID. Tokens are never logged, never stored in plaintext, and never
 * mixed into unauthenticated market-data requests.
 */
class SecureTokenStore(context: Context) {

    companion object {
        private const val KEYSTORE_PROVIDER = "AndroidKeyStore"
        private const val KEY_ALIAS = "spikepulse_deriv_token_aes_gcm"
        private const val PREFS_NAME = "spikepulse_secure_vault"
        private const val KEY_TOKEN_CIPHER = "deriv_token_cipher_b64"
        private const val KEY_TOKEN_IV = "deriv_token_iv_b64"
        private const val KEY_APP_ID = "deriv_custom_app_id"
        private const val GCM_TAG_BITS = 128
    }

    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun saveCredentials(apiToken: String, appId: String = "1089") {
        val cleanedToken = apiToken.trim()
        val cleanedAppId = appId.trim().ifEmpty { "1089" }
        if (cleanedToken.isEmpty()) {
            clearToken()
            return
        }
        val secretKey = getOrCreateSecretKey()
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, secretKey)
        val encrypted = cipher.doFinal(cleanedToken.toByteArray(Charsets.UTF_8))
        val iv = cipher.iv
        prefs.edit()
            .putString(KEY_TOKEN_CIPHER, Base64.encodeToString(encrypted, Base64.NO_WRAP))
            .putString(KEY_TOKEN_IV, Base64.encodeToString(iv, Base64.NO_WRAP))
            .putString(KEY_APP_ID, cleanedAppId)
            .apply()
    }

    fun getToken(): String? {
        val cipherB64 = prefs.getString(KEY_TOKEN_CIPHER, null) ?: return null
        val ivB64 = prefs.getString(KEY_TOKEN_IV, null) ?: return null
        return runCatching {
            val secretKey = getOrCreateSecretKey()
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            val iv = Base64.decode(ivB64, Base64.NO_WRAP)
            val cipherBytes = Base64.decode(cipherB64, Base64.NO_WRAP)
            cipher.init(Cipher.DECRYPT_MODE, secretKey, GCMParameterSpec(GCM_TAG_BITS, iv))
            String(cipher.doFinal(cipherBytes), Charsets.UTF_8)
        }.getOrNull()
    }

    fun getAppId(): String = prefs.getString(KEY_APP_ID, "1089") ?: "1089"

    fun hasToken(): Boolean = !prefs.getString(KEY_TOKEN_CIPHER, null).isNullOrBlank()

    fun maskedTokenPreview(): String? {
        val tok = getToken() ?: return null
        if (tok.length <= 6) return "••••••"
        return "${tok.take(2)}••••••${tok.takeLast(3)}"
    }

    fun clearToken() {
        prefs.edit()
            .remove(KEY_TOKEN_CIPHER)
            .remove(KEY_TOKEN_IV)
            .apply()
    }

    private fun getOrCreateSecretKey(): SecretKey {
        val ks = KeyStore.getInstance(KEYSTORE_PROVIDER).apply { load(null) }
        val existing = ks.getKey(KEY_ALIAS, null) as? SecretKey
        if (existing != null) return existing

        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE_PROVIDER)
        val spec = KeyGenParameterSpec.Builder(
            KEY_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()
        generator.init(spec)
        return generator.generateKey()
    }
}
