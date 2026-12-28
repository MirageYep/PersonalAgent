package io.github.mirageyep.personalagent.domain.model

import java.time.LocalDate
import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient

enum class ThemeMode { SYSTEM, LIGHT, DARK }

/** AUTO applies memory changes and shows "Remembered" chips with Undo; ASK puts them in the review inbox. */
enum class MemoryReviewMode { AUTO, ASK }

/**
 * An embedding model as it was tested when it was chosen (PLAN §9.5.4). [near] and [far] are what its test measured
 * for texts that belong together and that do not. [space] is new with each choice: vectors of two cannot be compared.
 */
@Serializable
data class MeaningModel(
    val providerId: String,
    val baseUrl: String,
    val modelId: String,
    val dimensions: Int? = null,
    val inputPerMTok: Double? = null,
    val near: Double,
    val far: Double,
    val space: String
)

/** How long Claude keeps a chat's start in Anthropic's prompt cache (PLAN §9.4). Stored by name: never rename. */
enum class PromptCacheMode { OFF, FIVE_MINUTES, ONE_HOUR }

@Serializable
data class AppSettings(
    /** Global default model (model ref). */
    val activeModelRef: String? = null,
    /** Cheap model for titles and memory extraction. */
    val utilityModelRef: String? = null,
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val dynamicColor: Boolean = false,
    /** Chat text size, 0.85–1.30. */
    val textScale: Float = 1f,
    val enterToSend: Boolean = false,
    val showThinking: Boolean = true,
    val showUsage: Boolean = true,
    val defaultPersonaId: String? = null,
    val defaultEffort: ReasoningEffort? = null,
    val memoryEnabled: Boolean = true,
    val memoryReviewMode: MemoryReviewMode = MemoryReviewMode.AUTO,
    /** 200–3000. */
    val memoryBudgetTokens: Int = 800,
    val incognitoDefault: Boolean = false,
    val secureScreen: Boolean = false,
    /** The app lock (`AppLock`) belongs to this phone: it is in no backup, and a restore keeps it. */
    @Transient val appLock: Boolean = false,
    /** Minutes after leaving, one of `LockRule.AFTER_MINUTES`. */
    @Transient val appLockAfter: Int = 1,
    /** With the lock on, notifications and widgets name no content. */
    @Transient val lockNotifications: Boolean = true,
    /** Speaking instead of typing (`VoiceSetup`) belongs to this phone, too. */
    @Transient val voiceInput: Boolean = false,
    /** The package of the speech app that the user agreed to. */
    @Transient val voiceService: String? = null,
    /** A language tag; null: like the phone. */
    @Transient val voiceLanguage: String? = null,
    /** The widget "My day" may show a goal. */
    @Transient val widgetGoals: Boolean = false,
    val onboardingDone: Boolean = false,
    /** Most recently chosen models (model refs), newest first. */
    val recentModelRefs: List<String> = emptyList(),
    /** Tool name → policy; tools not listed use the default for their kind. */
    val toolPolicies: Map<String, ToolPolicy> = emptyMap(),
    /** Model calls one reply may make before it pauses. */
    val toolMaxSteps: Int = 12,
    /** Upper limit for a command's run time, in seconds. */
    val toolTimeoutSec: Int = 120,
    /** Workspace root in Termux. */
    val termuxWorkspace: String = DEFAULT_WORKSPACE,
    /** Everyday tools (time, web pages, notes, reminders, remember) in every chat whose model can use tools. */
    val everydayTools: Boolean = true,
    /** Lets `web_fetch` open addresses on the local network or on this phone. Never taken from a backup. */
    val webFetchLocalNetwork: Boolean = false,
    /** Claude's server-side web search, where the provider offers it. */
    val webSearch: Boolean = true,
    /** At most this many web searches per reply; one of [WEB_SEARCH_MAX_USES]. */
    val webSearchMaxUses: Int = 5,
    /** A notification when a chat waits for an approval while Cupcake is in the background. */
    val approvalNotifications: Boolean = true,
    /** Prompt caching for Claude; tool steps always keep it for 5 minutes. */
    val promptCache: PromptCacheMode = PromptCacheMode.ONE_HOUR,
    /** One question a day (`CheckIns`). Never turned on by a backup. */
    val checkIn: Boolean = false,
    /** Times of the day are in minutes. */
    val checkInAt: Int = 20 * 60,
    /** What became of the last questions is not part of a backup. */
    @Transient val checkInShownAt: Long? = null,
    @Transient val checkInUnanswered: Int = 0,
    /** Quiet hours (`QuietHours`), also across midnight; the same time twice means none. */
    val quietFrom: Int = 22 * 60,
    val quietTo: Int = 7 * 60,
    /** One chat for all days (`Journal`), and which one it is, or was before it was turned off. */
    val journal: Boolean = false,
    val journalId: String? = null,
    /** The card "My day" on Home (`DayList`), and the day for which it was closed. */
    val dayCard: Boolean = false,
    @Transient val dayClosedOn: LocalDate? = null,
    /** Lets the helper model write a few sentences about it (`BriefWriter`). Never turned on by a backup. */
    val dayText: Boolean = false,
    /** "On this day" (`Moments`), and the dates it leaves out. */
    val moments: Boolean = false,
    val hiddenDays: Set<String> = emptySet(),
    /** Tidying up memories once a week, after a chat (`MemoryTidier`). Never turned on by a backup. */
    val memoryTidy: Boolean = false,
    /** "Export everything" asks for a passphrase. */
    val encryptBackups: Boolean = false,
    /** The Life map is written again after that (`LifeMapWriter`). Never turned on by a backup either. */
    val lifeMapAuto: Boolean = false,
    /** When it last began, and which ones it looked at: those that changed until then. */
    @Transient val memoryTidiedAt: Long? = null,
    @Transient val memoryTidiedUntil: Long? = null,
    /** The model that finds memories by meaning (`MemoryVectors`); null while words alone decide. */
    @Transient val meaning: MeaningModel? = null
) {
    fun isJournal(conversationId: String) = journal && conversationId == journalId

    /** Makes [ref] the default model and moves it to the front of the recents. */
    fun withActiveModel(ref: String): AppSettings = withRecentModel(ref).copy(activeModelRef = ref)

    /** Moves [ref] to the front of the recents without changing the default. */
    fun withRecentModel(ref: String): AppSettings = copy(
        recentModelRefs = (
            listOf(ref) + recentModelRefs.filter {
                it != ref
            }
            ).take(MAX_RECENTS)
    )

    companion object {
        val TEXT_SCALE_RANGE = 0.85f..1.30f
        val MEMORY_BUDGET_RANGE = 200..3000
        const val MAX_RECENTS = 5
        const val DEFAULT_WORKSPACE = "~/cupcake"
        val TOOL_MAX_STEPS = listOf(6, 12, 24, 48)
        val TOOL_TIMEOUTS_SEC = listOf(30, 60, 120, 300, 600)
        val WEB_SEARCH_MAX_USES = listOf(3, 5, 10)
        val MINUTES_OF_DAY = 0 until 24 * 60
    }
}
