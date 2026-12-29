package io.github.mirageyep.personalagent.data.datastore

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import com.google.common.truth.Truth.assertThat
import io.github.mirageyep.personalagent.domain.model.AppSettings
import io.github.mirageyep.personalagent.domain.model.CodingTools
import io.github.mirageyep.personalagent.domain.model.EverydayTools
import io.github.mirageyep.personalagent.domain.model.MemoryReviewMode
import io.github.mirageyep.personalagent.domain.model.PromptCacheMode
import io.github.mirageyep.personalagent.domain.model.ReasoningEffort
import io.github.mirageyep.personalagent.domain.model.ThemeMode
import io.github.mirageyep.personalagent.domain.model.ToolCatalog
import io.github.mirageyep.personalagent.domain.model.ToolPolicy
import io.github.mirageyep.personalagent.domain.model.UserProfile
import java.time.LocalDate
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
                defaultEffort = ReasoningEffort.of("HIGH"),
                memoryReviewMode = MemoryReviewMode.ASK,
                textScale = 9f,
                memoryBudgetTokens = 5
            )
        }
        val s = repo.settings.first()
        assertThat(s.activeModelRef).isEqualTo("m1")
        assertThat(s.themeMode).isEqualTo(ThemeMode.DARK)
        assertThat(s.defaultEffort).isEqualTo(ReasoningEffort.of("HIGH"))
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
            it[stringPreferencesKey("defaultEffort")] = "not, a level"
            it[floatPreferencesKey("textScale")] = 0.1f
        }
        val s = SettingsRepositoryImpl(ds).settings.first()
        assertThat(s.themeMode).isEqualTo(ThemeMode.SYSTEM)
        assertThat(s.defaultEffort).isNull()
        assertThat(s.textScale).isEqualTo(0.85f)
    }

    @Test
    fun `tool settings persist, keeping only policies that differ from the default`() = runTest {
        val repo = SettingsRepositoryImpl(store("tools"))
        repo.update {
            it.copy(
                toolPolicies =
                    mapOf(
                        CodingTools.READ_FILE to ToolPolicy.AUTO,
                        CodingTools.RUN_SHELL to ToolPolicy.AUTO,
                        CodingTools.EDIT_FILE to ToolPolicy.OFF
                    ),
                toolMaxSteps = 24,
                toolTimeoutSec = 600,
                termuxWorkspace = "~/code"
            )
        }
        val s = repo.settings.first()
        assertThat(s.toolPolicies)
            .containsExactly(CodingTools.RUN_SHELL, ToolPolicy.AUTO, CodingTools.EDIT_FILE, ToolPolicy.OFF)
        assertThat(ToolCatalog.policy(s, CodingTools.READ_FILE)).isEqualTo(ToolPolicy.AUTO)
        assertThat(ToolCatalog.policy(s, CodingTools.WRITE_FILE)).isEqualTo(ToolPolicy.ASK)
        assertThat(listOf(s.toolMaxSteps, s.toolTimeoutSec)).containsExactly(24, 600).inOrder()
        assertThat(s.termuxWorkspace).isEqualTo("~/code")

        repo.update { it.copy(toolMaxSteps = 7, toolTimeoutSec = 9999) }
        assertThat(repo.settings.first().toolMaxSteps).isEqualTo(12)
        assertThat(repo.settings.first().toolTimeoutSec).isEqualTo(120)
    }

    @Test
    fun `everyday tool settings round-trip and policies equal to the default are not stored`() = runTest {
        val repo = SettingsRepositoryImpl(store("settings_everyday"))
        assertThat(repo.settings.first().everydayTools).isTrue()
        assertThat(repo.settings.first().webSearchMaxUses).isEqualTo(5)
        repo.update {
            it.copy(
                toolPolicies =
                    mapOf(
                        EverydayTools.SAVE_NOTE to ToolPolicy.AUTO,
                        EverydayTools.WEB_FETCH to ToolPolicy.AUTO,
                        EverydayTools.REMEMBER to ToolPolicy.OFF
                    ),
                everydayTools = false,
                webFetchLocalNetwork = true,
                webSearch = false,
                webSearchMaxUses = 10,
                approvalNotifications = false
            )
        }
        val s = repo.settings.first()
        assertThat(s.toolPolicies)
            .containsExactly(EverydayTools.WEB_FETCH, ToolPolicy.AUTO, EverydayTools.REMEMBER, ToolPolicy.OFF)
        assertThat(listOf(s.everydayTools, s.webFetchLocalNetwork, s.webSearch, s.approvalNotifications))
            .containsExactly(false, true, false, false).inOrder()
        assertThat(s.webSearchMaxUses).isEqualTo(10)

        repo.update { it.copy(webSearchMaxUses = 7) }
        assertThat(repo.settings.first().webSearchMaxUses).isEqualTo(5)
    }

    @Test
    fun `check-ins and quiet hours round-trip, and a number that is no time reads as the default`() = runTest {
        val repo = SettingsRepositoryImpl(store("settings_checkins"))
        assertThat(repo.settings.first().checkIn).isFalse()
        val asked = AppSettings(checkIn = true, checkInAt = 1_439, checkInShownAt = 5, checkInUnanswered = 2)
        repo.update { asked.copy(quietFrom = 0, quietTo = 60) }
        assertThat(repo.settings.first()).isEqualTo(asked.copy(quietFrom = 0, quietTo = 60))
        repo.update { it.copy(journal = true, journalId = "j") }
        assertThat(repo.settings.first().isJournal("j")).isTrue()
        repo.update { it.copy(journalId = null) }
        assertThat(repo.settings.first().journalId).isNull()
        repo.update { it.copy(journal = false) }
        val day = LocalDate.of(2026, 12, 28)
        repo.update { it.copy(dayCard = true, dayText = true, dayClosedOn = day) }
        assertThat(repo.settings.first().run { Triple(dayCard, dayText, dayClosedOn) })
            .isEqualTo(Triple(true, true, day))
        repo.update { it.copy(moments = true, hiddenDays = setOf("2025-12-28", "2024-12-28")) }
        assertThat(repo.settings.first().run { moments to hiddenDays })
            .isEqualTo(true to setOf("2025-12-28", "2024-12-28"))

        repo.update { it.copy(encryptBackups = true, lockNotifications = false) }
        assertThat(repo.settings.first().run { encryptBackups to lockNotifications }).isEqualTo(true to false)
        repo.update { it.copy(appLock = true, appLockAfter = 15) }
        assertThat(repo.settings.first().run { appLock to appLockAfter }).isEqualTo(true to 15)
        // Not one of the times to choose from.
        repo.update { it.copy(appLockAfter = 7) }
        assertThat(repo.settings.first().appLockAfter).isEqualTo(1)

        repo.update { it.copy(voiceInput = true, voiceService = "app", voiceLanguage = "zh-CN") }
        assertThat(repo.settings.first().run { Triple(voiceInput, voiceService, voiceLanguage) })
            .isEqualTo(Triple(true, "app", "zh-CN"))

        repo.update { it.copy(widgetGoals = true) }
        assertThat(repo.settings.first().widgetGoals).isTrue()

        repo.update { AppSettings(checkInAt = 1_440, quietFrom = -1, quietTo = 9_999) }
        assertThat(repo.settings.first()).isEqualTo(AppSettings())
    }

    @Test
    fun `the prompt cache setting round-trips and an unknown name reads as the default`() = runTest {
        val ds = store("settings_cache")
        val repo = SettingsRepositoryImpl(ds)
        assertThat(repo.settings.first().promptCache).isEqualTo(PromptCacheMode.ONE_HOUR)
        repo.update { it.copy(promptCache = PromptCacheMode.OFF) }
        assertThat(repo.settings.first().promptCache).isEqualTo(PromptCacheMode.OFF)
        ds.edit { it[stringPreferencesKey("promptCache")] = "FOREVER" }
        assertThat(repo.settings.first().promptCache).isEqualTo(PromptCacheMode.ONE_HOUR)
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
