package io.github.mirageyep.personalagent.core.security

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import com.google.common.truth.Truth.assertThat
import com.google.crypto.tink.KeysetHandle
import com.google.crypto.tink.RegistryConfiguration
import com.google.crypto.tink.aead.AeadConfig
import com.google.crypto.tink.aead.PredefinedAeadParameters
import java.util.Base64
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class TinkSecretStoreTest {
    @get:Rule
    val tmp = TemporaryFolder()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val dataStore by lazy {
        PreferenceDataStoreFactory.create(scope = scope) { tmp.root.resolve("secrets.preferences_pb") }
    }

    private val keyset: KeysetHandle =
        run {
            AeadConfig.register()
            KeysetHandle.generateNew(PredefinedAeadParameters.AES256_GCM, RegistryConfiguration.get())
        }

    private fun store(provider: KeysetProvider = KeysetProvider { keyset }) = TinkSecretStore(provider, dataStore)

    @After
    fun tearDown() = scope.cancel()

    @Test
    fun `round trip, list names, remove`() = runTest {
        val s = store()
        assertThat(s.get("provider_key:p1")).isEqualTo(SecretValue.Missing)
        s.put("provider_key:p1", "sk-test-abc123")
        assertThat(s.get("provider_key:p1")).isEqualTo(SecretValue.Present("sk-test-abc123"))
        assertThat(s.observeNames().first()).containsExactly("provider_key:p1")
        s.remove("provider_key:p1")
        assertThat(s.get("provider_key:p1")).isEqualTo(SecretValue.Missing)
    }

    @Test
    fun `plaintext never reaches disk and toString is redacted`() = runTest {
        store().put("provider_key:p1", "sk-test-plaintext-marker")
        val raw = dataStore.data.first()[stringPreferencesKey("s:provider_key:p1")]!!
        assertThat(raw).doesNotContain("sk-test")
        assertThat(String(Base64.getDecoder().decode(raw), Charsets.ISO_8859_1)).doesNotContain("sk-test")
        assertThat(SecretValue.Present("sk-test-x").toString()).doesNotContain("sk-test")
    }

    @Test
    fun `tampered or moved ciphertext reads as unavailable`() = runTest {
        val s = store()
        s.put("provider_key:p1", "sk-test-one")
        val key = stringPreferencesKey("s:provider_key:p1")
        val bytes = Base64.getDecoder().decode(dataStore.data.first()[key]!!)
        bytes[bytes.size - 1] = (bytes[bytes.size - 1].toInt() xor 1).toByte()
        dataStore.edit { it[key] = Base64.getEncoder().encodeToString(bytes) }
        assertThat(s.get("provider_key:p1")).isEqualTo(SecretValue.Unavailable)

        // A valid ciphertext copied under another name fails: the name is bound as associated data.
        s.put("provider_key:p2", "sk-test-two")
        val p2 = dataStore.data.first()[stringPreferencesKey("s:provider_key:p2")]!!
        dataStore.edit { it[stringPreferencesKey("s:provider_key:p3")] = p2 }
        assertThat(s.get("provider_key:p3")).isEqualTo(SecretValue.Unavailable)

        dataStore.edit { it[stringPreferencesKey("s:provider_key:p4")] = "%%% not base64" }
        assertThat(s.get("provider_key:p4")).isEqualTo(SecretValue.Unavailable)
    }

    @Test
    fun `a different key (keystore reset) cannot read old secrets`() = runTest {
        store().put("provider_key:p1", "sk-test-one")
        val other = KeysetHandle.generateNew(PredefinedAeadParameters.AES256_GCM, RegistryConfiguration.get())
        assertThat(store { other }.get("provider_key:p1")).isEqualTo(SecretValue.Unavailable)
    }

    @Test
    fun `broken keystore reads as unavailable and refuses writes`() = runTest {
        val broken = store { throw java.security.GeneralSecurityException("keystore gone") }
        assertThat(broken.get("provider_key:p1")).isEqualTo(SecretValue.Missing)
        dataStore.edit { it[stringPreferencesKey("s:provider_key:p1")] = "AAAA" }
        assertThat(broken.get("provider_key:p1")).isEqualTo(SecretValue.Unavailable)
        val result = runCatching { broken.put("provider_key:p1", "sk-test-x") }
        assertThat(result.exceptionOrNull()).isInstanceOf(java.security.GeneralSecurityException::class.java)
    }
}
