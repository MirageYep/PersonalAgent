package io.github.mirageyep.personalagent.data.datastore

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import com.google.common.truth.Truth.assertThat
import io.github.mirageyep.personalagent.domain.model.AppSettings
import io.github.mirageyep.personalagent.domain.model.MemoryReviewMode
import io.github.mirageyep.personalagent.domain.model.ReasoningEffort
import io.github.mirageyep.personalagent.domain.model.ThemeMode
import io.github.mirageyep.personalagent.domain.model.UserProfile
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class PreferencesRepositoriesTest {
    @get:Rule
    val tmp = TemporaryFolder()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private fun store(name: String): DataStore<Preferences> =
        PreferenceDataStoreFactory.create(scope = scope) { tmp.root.resolve("$name.preferences_pb") }

    @After
    fun tearDown() = scope.cancel()

    @Test
    fun `settings default when empty and persist updates`() = runTest {
        val ds = store("settings")
        val repo = SettingsRepositoryImpl(ds)
        assertThat(repo.settings.first()).isEqualTo(AppSettings())

        repo.update {
            it.copy(
                activeModelRef = "m1",
                themeMode = ThemeMode.DARK,
                defaultEffort = ReasoningEffort.HIGH,
                memoryReviewMode = MemoryReviewMode.ASK,
                textScale = 9f,
                memoryBudgetTokens = 5
            )
        }
        val s = repo.settings.first()
        assertThat(s.activeModelRef).isEqualTo("m1")
        assertThat(s.themeMode).isEqualTo(ThemeMode.DARK)
        assertThat(s.defaultEffort).isEqualTo(ReasoningEffort.HIGH)
        assertThat(s.memoryReviewMode).isEqualTo(MemoryReviewMode.ASK)
        assertThat(s.textScale).isEqualTo(1.30f)
        assertThat(s.memoryBudgetTokens).isEqualTo(200)

        repo.update { it.copy(activeModelRef = null, defaultEffort = null) }
        assertThat(repo.settings.first().activeModelRef).isNull()
        assertThat(repo.settings.first().defaultEffort).isNull()
    }

    @Test
    fun `unknown stored values fall back to defaults`() = runTest {
        val ds = store("settings2")
        ds.edit {
            it[stringPreferencesKey("themeMode")] = "SEPIA"
            it[stringPreferencesKey("defaultEffort")] = "ULTRA"
            it[floatPreferencesKey("textScale")] = 0.1f
        }
        val s = SettingsRepositoryImpl(ds).settings.first()
        assertThat(s.themeMode).isEqualTo(ThemeMode.SYSTEM)
        assertThat(s.defaultEffort).isNull()
        assertThat(s.textScale).isEqualTo(0.85f)
    }

    @Test
    fun `profile round-trips and corrupt json reads as empty`() = runTest {
        val ds = store("profile")
        val repo = ProfileRepositoryImpl(ds, Json { ignoreUnknownKeys = true })
        assertThat(repo.profile.first().isEmpty).isTrue()

        repo.update { it.copy(preferredName = "Sam", interests = "climbing, tea") }
        assertThat(repo.profile.first()).isEqualTo(UserProfile(preferredName = "Sam", interests = "climbing, tea"))

        ds.edit { it[stringPreferencesKey("profile_json")] = "{not json" }
        assertThat(repo.profile.first()).isEqualTo(UserProfile())
    }
}
