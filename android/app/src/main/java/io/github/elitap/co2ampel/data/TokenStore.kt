package io.github.elitap.co2ampel.data

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.security.GeneralSecurityException
import java.security.KeyStore
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

private val Context.tokenStore: DataStore<Preferences> by preferencesDataStore(name = "control")

/**
 * Hält den GitHub-Schlüssel für die Gerätesteuerung. Er liegt nur verschlüsselt auf dem Gerät
 * (AES-GCM mit einem Schlüssel im Android Keystore) und wird nie geloggt oder angezeigt.
 */
class TokenStore(context: Context) {
    private val store = context.applicationContext.tokenStore

    val hasToken: Flow<Boolean> = store.data.map { it[TOKEN] != null }

    suspend fun token(): String? {
        val stored = store.data.first()[TOKEN] ?: return null
        return try {
            decrypt(stored)
        } catch (_: GeneralSecurityException) {
            null
        } catch (_: IllegalArgumentException) {
            null
        }
    }

    suspend fun setToken(token: String) {
        val t = token.trim()
        if (t.isEmpty()) return
        val encrypted = encrypt(t)
        store.edit { it[TOKEN] = encrypted }
    }

    suspend fun clear() {
        store.edit { it.remove(TOKEN) }
    }

    private fun key(): SecretKey {
        val ks = KeyStore.getInstance(KEYSTORE).apply { load(null) }
        (ks.getEntry(ALIAS, null) as? KeyStore.SecretKeyEntry)?.let { return it.secretKey }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE)
        gen.init(
            KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build(),
        )
        return gen.generateKey()
    }

    private fun encrypt(plain: String): String {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key())
        val iv = cipher.iv
        val data = cipher.doFinal(plain.toByteArray(Charsets.UTF_8))
        val enc = Base64.getEncoder()
        return enc.encodeToString(iv) + ":" + enc.encodeToString(data)
    }

    private fun decrypt(stored: String): String {
        val parts = stored.split(':')
        require(parts.size == 2)
        val dec = Base64.getDecoder()
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, dec.decode(parts[0])))
        return String(cipher.doFinal(dec.decode(parts[1])), Charsets.UTF_8)
    }

    companion object {
        private const val KEYSTORE = "AndroidKeyStore"
        private const val ALIAS = "geraetesteuerung"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private val TOKEN = stringPreferencesKey("github_token")
    }
}
