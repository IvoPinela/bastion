package dev.bastion.app.data

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Where the remembered session is kept. Only the refresh token is ever stored. */
interface TokenVault {
    fun load(): String?
    fun save(refreshToken: String)
    fun clear()
}

/**
 * The refresh token, encrypted with an AES-GCM key that never leaves the Android
 * Keystore, and the server address, which is not a secret.
 */
class TokenStore(context: Context) : TokenVault {
    private val preferences =
        context.applicationContext.getSharedPreferences("session", Context.MODE_PRIVATE)

    var server: String?
        get() = preferences.getString(SERVER, null)
        set(value) = preferences.edit().putString(SERVER, value).apply()

    /** Null when nothing is stored, or when it can no longer be read. */
    override fun load(): String? {
        val stored = preferences.getString(TOKEN, null) ?: return null
        return runCatching {
            val (iv, sealed) = stored.split(':', limit = 2)
                .map { Base64.decode(it, Base64.NO_WRAP) }
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, iv))
            String(cipher.doFinal(sealed), Charsets.UTF_8)
        }.getOrElse {
            clear()
            null
        }
    }

    /** If the Keystore fails the session is simply not remembered. */
    override fun save(refreshToken: String) {
        runCatching {
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.ENCRYPT_MODE, key())
            val sealed = cipher.doFinal(refreshToken.toByteArray(Charsets.UTF_8))
            val value = listOf(cipher.iv, sealed)
                .joinToString(":") { Base64.encodeToString(it, Base64.NO_WRAP) }
            preferences.edit().putString(TOKEN, value).apply()
        }.onFailure { clear() }
    }

    override fun clear() = preferences.edit().remove(TOKEN).apply()

    private fun key(): SecretKey {
        val keystore = KeyStore.getInstance(KEYSTORE).apply { load(null) }
        (keystore.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE)
        generator.init(
            KeyGenParameterSpec.Builder(
                ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build()
        )
        return generator.generateKey()
    }

    private companion object {
        const val KEYSTORE = "AndroidKeyStore"
        const val ALIAS = "bastion.session"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val TOKEN = "refresh_token"
        const val SERVER = "server"
    }
}
