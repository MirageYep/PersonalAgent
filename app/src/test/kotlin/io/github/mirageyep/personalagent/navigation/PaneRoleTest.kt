package io.github.mirageyep.personalagent.navigation

import androidx.navigation3.runtime.NavKey
import com.google.common.truth.Truth.assertThat
import io.github.mirageyep.personalagent.feature.settings.SettingsPage
import java.io.File
import org.junit.Test

/** How each page behaves in a wide window (PLAN §9.6.6). */
class PaneRoleTest {
    private val roles: Map<NavKey, PaneRole?> =
        mapOf(
            TodayKey to PaneRole.BESIDE_CHATS,
            HomeKey to PaneRole.BESIDE_CHATS,
            ChatKey("c") to PaneRole.BESIDE_CHATS,
            SettingsKey to PaneRole.LIST,
            LifeMapKey to PaneRole.WHOLE,
            OnboardingKey to PaneRole.INPUT,
            ScanKey to PaneRole.INPUT,
            ImportKey("i") to PaneRole.INPUT,
            ProviderEditorKey() to PaneRole.INPUT,
            ModelEditorKey("m") to PaneRole.INPUT,
            PersonaEditorKey() to PaneRole.INPUT,
            ModeEditorKey() to PaneRole.INPUT,
            TaskEditorKey() to PaneRole.INPUT,
            MemoryKey to null,
            NotesKey() to null,
            AppearanceKey to null,
            ChatSettingsKey to null,
            DataKey to null,
            PrivacyKey to null,
            CheckInsKey to null,
            LicensesKey to null,
            UsageKey to null,
            PricesKey to null,
            ProvidersKey to null,
            ModelsKey("p") to null,
            ProfileKey to null,
            MemorySettingsKey to null,
            MeaningKey to null,
            TodaySettingsKey to null,
            PersonasKey to null,
            ModesKey to null,
            AppLockKey to null,
            ToolsSettingsKey to null,
            TermuxSetupKey to null,
            GalleryKey to null
        )

    @Test
    fun `every page has its role on purpose`() {
        for ((key, role) in roles) assertThat(key.paneRole).isEqualTo(role)
        assertThat(ChatKey("c", inHome = true).paneRole).isEqualTo(PaneRole.IN_HOME)
        // A new key has to be added above: does leaving it lose input?
        val declared =
            Regex("""(?:object|class) (\w+Key)\b""")
                .findAll(File("src/main/kotlin/io/github/mirageyep/personalagent/navigation/NavKeys.kt").readText())
                .map { it.groupValues[1] }
                .toList()
        assertThat(roles.keys.map { it::class.simpleName }).containsExactlyElementsIn(declared)
    }

    @Test
    fun `every page of Settings has a key of its own, and back`() {
        for (page in SettingsPage.entries) assertThat(page.key.settingsPage).isEqualTo(page)
        assertThat(PricesKey.settingsPage).isNull()
    }
}
