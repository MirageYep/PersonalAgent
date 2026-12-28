package io.github.mirageyep.personalagent.navigation

import androidx.navigation3.runtime.NavKey
import io.github.mirageyep.personalagent.domain.model.ApiFormat
import kotlinx.serialization.Serializable

/** The root of the back stack: Home. */
@Serializable
data object TodayKey : NavKey

/**
 * Home with its neighbors (the chats drawer and the terminal tasks page), as the one screen below all pushed screens.
 * Only for display, never on the saved back stack.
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

/** One conversation, optionally opened at a message (search results). */
@Serializable
data class ChatKey(val conversationId: String, val messageId: String? = null) : NavKey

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
