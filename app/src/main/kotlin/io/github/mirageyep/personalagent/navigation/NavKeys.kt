package io.github.mirageyep.personalagent.navigation

import androidx.navigation3.runtime.NavKey
import io.github.mirageyep.personalagent.domain.model.ApiFormat
import kotlinx.serialization.Serializable

/** Top-level tabs, in bottom-bar order. */
@Serializable
data object TodayKey : NavKey

/** Chats with terminal mode on, and what they ran. */
@Serializable
data object TasksKey : NavKey

@Serializable
data object MemoryKey : NavKey

/** The tabs together, as the one screen below all pushed screens. Only for display, never on the saved back stack. */
data object TabsKey : NavKey

/** Pushed screens. */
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

@Serializable
data object LicensesKey : NavKey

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

/** Import confirmation for pasted JSON, a file's contents or a `personalagent://import` link (at most 64 KB). */
@Serializable
data class ImportKey(val payload: String) : NavKey

@Serializable
data object ProfileKey : NavKey

@Serializable
data object MemorySettingsKey : NavKey

@Serializable
data object PersonasKey : NavKey

/** Persona editor; null creates a new one. */
@Serializable
data class PersonaEditorKey(val personaId: String? = null) : NavKey

/** Coding tools: Termux, approvals and limits. */
@Serializable
data object ToolsSettingsKey : NavKey

/** Steps to install and allow Termux, with a test. */
@Serializable
data object TermuxSetupKey : NavKey

/** Debug-only design-system gallery. */
@Serializable
data object GalleryKey : NavKey

val TopLevelKeys: List<NavKey> = listOf(TodayKey, TasksKey, MemoryKey)
