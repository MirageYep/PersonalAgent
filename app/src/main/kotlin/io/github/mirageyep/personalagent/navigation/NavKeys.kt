package io.github.mirageyep.personalagent.navigation

import androidx.navigation3.runtime.NavKey
import io.github.mirageyep.personalagent.domain.model.ApiFormat
import io.github.mirageyep.personalagent.feature.settings.SettingsPage
import kotlinx.serialization.Serializable

/** The root of the back stack: Home. */
@Serializable
data object TodayKey : NavKey

/**
 * Home with its neighbors (the pages of the chats and of the tasks), as the one screen below all pushed screens. Only
 * for display, never on the saved back stack.
 */
data object HomeKey : NavKey

/** Pushed screens. */
@Serializable
data object MemoryKey : NavKey

/** The notes the user keeps, optionally opening one at once (from a chat's card). */
@Serializable
data class NotesKey(val noteId: String? = null) : NavKey

@Serializable
data object SettingsKey : NavKey

/** The first-run steps. */
@Serializable
data object OnboardingKey : NavKey

@Serializable
data object AppearanceKey : NavKey

@Serializable
data object ChatSettingsKey : NavKey

/** Export, import, delete everything. */
@Serializable
data object DataKey : NavKey

@Serializable
data object PrivacyKey : NavKey

/** What Cupcake does by itself for the user: weekly reflection, daily check-in, quiet hours. */
@Serializable
data object CheckInsKey : NavKey

@Serializable
data object LicensesKey : NavKey

/** What the calls cost: totals, a chart and lists. */
@Serializable
data object UsageKey : NavKey

/** Reading prices from the public lists, and choosing which to save. */
@Serializable
data object PricesKey : NavKey

/**
 * One conversation, optionally opened at a message (search results). [inHome] is for a chat in Home's place, between
 * Home's neighbors; only [TopLevelNavigator.showChat] makes such a key. Any other is a page over what it was opened from.
 */
@Serializable
data class ChatKey(val conversationId: String, val messageId: String? = null, val inHome: Boolean = false) : NavKey

/** Models & providers list. */
@Serializable
data object ProvidersKey : NavKey

/** Provider editor: an existing provider, a new one from a preset, or a blank custom endpoint. */
@Serializable
data class ProviderEditorKey(
    val providerId: String? = null,
    val presetId: String? = null,
    val customFormat: ApiFormat? = null
) : NavKey

/** One provider's saved models. */
@Serializable
data class ModelsKey(val providerId: String) : NavKey

/** One model's page: thinking levels first, then details and capabilities. */
@Serializable
data class ModelEditorKey(val modelRef: String) : NavKey

/** Scan a provider import link with the camera or from a picture. */
@Serializable
data object ScanKey : NavKey

/**
 * Import confirmation for pasted text, a file's contents or a link. Android writes the back stack to disk and the text
 * can contain an API key, so this holds only its id in the `ImportInbox`; `AppViewModel.receive` makes these.
 */
@Serializable
data class ImportKey(val id: String) : NavKey

@Serializable
data object ProfileKey : NavKey

@Serializable
data object MemorySettingsKey : NavKey

/** The memories as short texts by topic. */
@Serializable
data object LifeMapKey : NavKey

/** Which embedding model finds memories by meaning. */
@Serializable
data object MeaningKey : NavKey

/** What Home shows of the day, and the journal. */
@Serializable
data object TodaySettingsKey : NavKey

@Serializable
data object PersonasKey : NavKey

/** Persona editor; null creates a new one. */
@Serializable
data class PersonaEditorKey(val personaId: String? = null) : NavKey

/** Persona, model and effort in one choice. */
@Serializable
data object ModesKey : NavKey

/** Mode editor; null creates a new one. */
@Serializable
data class ModeEditorKey(val modeId: String? = null) : NavKey

/** Editor of a scheduled task; null creates a new one, and so does the id of the weekly reflection at first. */
@Serializable
data class TaskEditorKey(val taskId: String? = null) : NavKey

/** The app lock and when it closes. */
@Serializable
data object AppLockKey : NavKey

/** Coding tools: Termux, approvals and limits. */
@Serializable
data object ToolsSettingsKey : NavKey

/** Steps to install and allow Termux, with a test. */
@Serializable
data object TermuxSetupKey : NavKey

/** Debug-only design-system gallery. */
@Serializable
data object GalleryKey : NavKey

/** How a page behaves in a wide window. Most have none: they stand at the right. */
enum class PaneRole {
    /** A list: at the left of the pages above it. */
    LIST,

    /** Always beside the chats. */
    BESIDE_CHATS,

    /** Not a page: it stands in the middle of Home, in any window. */
    IN_HOME,

    /** Over the whole window while it is on top. */
    WHOLE,

    /** Holds input that leaving would lose: over the whole window, with everything opened from it. */
    INPUT
}

val NavKey.paneRole: PaneRole?
    get() =
        when (this) {
            is SettingsKey -> PaneRole.LIST

            is HomeKey, is TodayKey -> PaneRole.BESIDE_CHATS

            is ChatKey -> if (inHome) PaneRole.IN_HOME else PaneRole.BESIDE_CHATS

            is LifeMapKey -> PaneRole.WHOLE

            is OnboardingKey, is ScanKey, is ImportKey, is ProviderEditorKey, is ModelEditorKey, is PersonaEditorKey,
            is ModeEditorKey, is TaskEditorKey -> PaneRole.INPUT

            else -> null
        }

/** The key of each page of Settings, and back. */
val SettingsPage.key: NavKey
    get() =
        when (this) {
            SettingsPage.PROVIDERS -> ProvidersKey
            SettingsPage.MODES -> ModesKey
            SettingsPage.USAGE -> UsageKey
            SettingsPage.PROFILE -> ProfileKey
            SettingsPage.PERSONAS -> PersonasKey
            SettingsPage.MEMORY -> MemorySettingsKey
            SettingsPage.CHECK_INS -> CheckInsKey
            SettingsPage.TODAY -> TodaySettingsKey
            SettingsPage.APPEARANCE -> AppearanceKey
            SettingsPage.CHAT -> ChatSettingsKey
            SettingsPage.TOOLS -> ToolsSettingsKey
            SettingsPage.LOCK -> AppLockKey
            SettingsPage.DATA -> DataKey
            SettingsPage.PRIVACY -> PrivacyKey
            SettingsPage.LICENSES -> LicensesKey
            SettingsPage.GALLERY -> GalleryKey
        }

val NavKey.settingsPage: SettingsPage?
    get() = SettingsPage.entries.find { it.key == this }
