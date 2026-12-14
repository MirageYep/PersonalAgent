package io.github.mirageyep.personalagent.core.security

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import com.google.crypto.tink.Aead
import com.google.crypto.tink.KeyTemplates
import com.google.crypto.tink.KeysetHandle
import com.google.crypto.tink.RegistryConfiguration
import com.google.crypto.tink.aead.AeadConfig
import com.google.crypto.tink.integration.android.AndroidKeysetManager
import java.security.GeneralSecurityException
import java.util.Base64
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

/** Supplies the AEAD keyset. Production wraps it with an Android Keystore key; tests use an in-memory keyset. */
fun interface KeysetProvider {
    fun keysetHandle(): KeysetHandle
}

/** Tink keyset stored in its own SharedPreferences file, encrypted by a non-exportable Android Keystore key. */
class AndroidKeystoreKeysetProvider(private val context: Context) : KeysetProvider {
    override fun keysetHandle(): KeysetHandle {
        AeadConfig.register()
        return AndroidKeysetManager
            .Builder()
            .withSharedPref(context, KEYSET_NAME, PREF_FILE)
            .withKeyTemplate(KeyTemplates.get("AES256_GCM"))
            .withMasterKeyUri(MASTER_KEY_URI)
            .build()
            .keysetHandle
    }

    companion object {
        const val KEYSET_NAME = "pa_secret_keyset"
        const val PREF_FILE = "pa_secret_prefs"
        const val MASTER_KEY_URI = "android-keystore://pa_secret_master_key"
    }
}

/**
 * AES-256-GCM via Tink. Ciphertext is Base64 in the `secrets` DataStore; the secret's name is the associated
 * data, so a ciphertext copied to another name fails to decrypt. Any crypto failure reads as Unavailable.
 */
class TinkSecretStore(private val keysetProvider: KeysetProvider, private val dataStore: DataStore<Preferences>) :
    SecretStore {
    private val aead: Aead? by lazy {
        try {
            AeadConfig.register()
            keysetProvider.keysetHandle().getPrimitive(RegistryConfiguration.get(), Aead::class.java)
        } catch (e: GeneralSecurityException) {
            null
        } catch (e: java.io.IOException) {
            null
        }
    }

    override suspend fun put(name: String, value: String) {
        val cipher = aead ?: throw GeneralSecurityException("Secret storage is unavailable on this device")
        val encrypted = cipher.encrypt(value.toByteArray(Charsets.UTF_8), name.toByteArray(Charsets.UTF_8))
        dataStore.edit { it[key(name)] = Base64.getEncoder().encodeToString(encrypted) }
    }

    override suspend fun get(name: String): SecretValue {
        val stored = dataStore.data.first()[key(name)] ?: return SecretValue.Missing
        val cipher = aead ?: return SecretValue.Unavailable
        return try {
            val plain = cipher.decrypt(Base64.getDecoder().decode(stored), name.toByteArray(Charsets.UTF_8))
            SecretValue.Present(String(plain, Charsets.UTF_8))
        } catch (e: GeneralSecurityException) {
            SecretValue.Unavailable
        } catch (e: IllegalArgumentException) {
            SecretValue.Unavailable
        }
    }

    override suspend fun remove(name: String) {
        dataStore.edit { it.remove(key(name)) }
    }

    override fun observeNames(): Flow<Set<String>> = dataStore.data.map { prefs ->
        prefs.asMap().keys.map { it.name }.filter { it.startsWith(PREFIX) }.map { it.removePrefix(PREFIX) }.toSet()
    }

    private fun key(name: String) = stringPreferencesKey(PREFIX + name)

    private companion object {
        const val PREFIX = "s:"
    }
}
