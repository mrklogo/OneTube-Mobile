package com.example.data.security

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import com.example.core.ContractConstants
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

interface PairTokenStore {
    fun getToken(): String?
    fun saveToken(token: String)
    fun clearToken()
}

/**
 * §5.3.2 Encrypts the 64-char hex pair-token using an AES-256-GCM key in Android Keystore.
 * Never writes the token into SQLite or logs.
 */
class AndroidKeystoreTokenStore(context: Context) : PairTokenStore {

    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    override fun getToken(): String? {
        val blob = prefs.getString(KEY_ENCRYPTED_TOKEN, null) ?: return null
        return runCatching {
            val parts = blob.split(":")
            if (parts.size != 2) return null
            val iv = Base64.decode(parts[0], Base64.NO_WRAP)
            val cipherText = Base64.decode(parts[1], Base64.NO_WRAP)
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, getOrCreateSecretKey(), GCMParameterSpec(GCM_TAG_BITS, iv))
            val plain = String(cipher.doFinal(cipherText), Charsets.UTF_8)
            plain.takeIf { ContractConstants.PAIR_TOKEN_REGEX.matches(it) }
        }.getOrNull()
    }

    override fun saveToken(token: String) {
        require(ContractConstants.PAIR_TOKEN_REGEX.matches(token)) {
            "Pair token must be 64 lowercase hex characters"
        }
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateSecretKey())
        val iv = cipher.iv
        val encrypted = cipher.doFinal(token.toByteArray(Charsets.UTF_8))
        val encoded = "${Base64.encodeToString(iv, Base64.NO_WRAP)}:${Base64.encodeToString(encrypted, Base64.NO_WRAP)}"
        prefs.edit().putString(KEY_ENCRYPTED_TOKEN, encoded).apply()
    }

    override fun clearToken() {
        prefs.edit().remove(KEY_ENCRYPTED_TOKEN).apply()
    }

    private fun getOrCreateSecretKey(): SecretKey {
        val keyStore = KeyStore.getInstance(KEYSTORE_PROVIDER).apply { load(null) }
        val existing = keyStore.getKey(KEY_ALIAS, null) as? SecretKey
        if (existing != null) return existing

        val keyGenerator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE_PROVIDER)
        val spec = KeyGenParameterSpec.Builder(
            KEY_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()
        keyGenerator.init(spec)
        return keyGenerator.generateKey()
    }

    companion object {
        private const val KEYSTORE_PROVIDER = "AndroidKeyStore"
        private const val KEY_ALIAS = "onetube_pair_token_aes_key"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val GCM_TAG_BITS = 128
        private const val PREFS_NAME = "onetube_secure_auth"
        private const val KEY_ENCRYPTED_TOKEN = "pair_token_gcm"
    }
}

/**
 * In-memory token store for deterministic JVM unit tests.
 */
class InMemoryPairTokenStore(private var token: String? = null) : PairTokenStore {
    override fun getToken(): String? = token
    override fun saveToken(token: String) {
        this.token = token
    }
    override fun clearToken() {
        this.token = null
    }
}
