package io.github.mirageyep.personalagent.data.datastore

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import io.github.mirageyep.personalagent.domain.lock.LockRule
import io.github.mirageyep.personalagent.domain.model.AppSettings
import io.github.mirageyep.personalagent.domain.model.MeaningModel
import io.github.mirageyep.personalagent.domain.model.ReasoningEffort
import io.github.mirageyep.personalagent.domain.model.ToolCatalog
import io.github.mirageyep.personalagent.domain.model.ToolPolicy
import io.github.mirageyep.personalagent.domain.model.UserProfile
import io.github.mirageyep.personalagent.domain.repository.ProfileRepository
import io.github.mirageyep.personalagent.domain.repository.SettingsRepository
import java.time.LocalDate
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json

/** Settings in the `settings` Preferences DataStore (PLAN §5). Unknown or invalid values fall back to defaults. */
class SettingsRepositoryImpl(private val dataStore: DataStore<Preferences>) : SettingsRepository {
    override val settings: Flow<AppSettings> = dataStore.data.map { it.toSettings() }

    override suspend fun update(transform: (AppSettings) -> AppSettings) {
        dataStore.edit { prefs ->
            val updated = transform(prefs.toSettings())
            prefs.write(updated)
            prefs[Keys.schemaVersion] = SCHEMA_VERSION
        }
    }

    private fun Preferences.toSettings(): AppSettings {
        val d = AppSettings()
        return AppSettings(
            activeModelRef = this[Keys.activeModelRef],
            utilityModelRef = this[Keys.utilityModelRef],
            themeMode = enumOr(this[Keys.themeMode], d.themeMode),
            dynamicColor = this[Keys.dynamicColor] ?: d.dynamicColor,
            textScale = (this[Keys.textScale] ?: d.textScale).coerceIn(AppSettings.TEXT_SCALE_RANGE),
            enterToSend = this[Keys.enterToSend] ?: d.enterToSend,
            showThinking = this[Keys.showThinking] ?: d.showThinking,
            showUsage = this[Keys.showUsage] ?: d.showUsage,
            defaultPersonaId = this[Keys.defaultPersonaId],
            defaultEffort = this[Keys.defaultEffort]?.let(ReasoningEffort::ofStored),
            memoryEnabled = this[Keys.memoryEnabled] ?: d.memoryEnabled,
            memoryReviewMode = enumOr(this[Keys.memoryReviewMode], d.memoryReviewMode),
            memoryBudgetTokens = (this[Keys.memoryBudgetTokens] ?: d.memoryBudgetTokens).coerceIn(
                AppSettings.MEMORY_BUDGET_RANGE
            ),
            incognitoDefault = this[Keys.incognitoDefault] ?: d.incognitoDefault,
            secureScreen = this[Keys.secureScreen] ?: d.secureScreen,
            appLock = this[Keys.appLock] ?: d.appLock,
            appLockAfter = this[Keys.appLockAfter]?.takeIf { it in LockRule.AFTER_MINUTES } ?: d.appLockAfter,
            lockNotifications = this[Keys.lockNotifications] ?: d.lockNotifications,
            voiceInput = this[Keys.voiceInput] ?: d.voiceInput,
            voiceService = this[Keys.voiceService],
            voiceLanguage = this[Keys.voiceLanguage],
            widgetGoals = this[Keys.widgetGoals] ?: d.widgetGoals,
            onboardingDone = this[Keys.onboardingDone] ?: d.onboardingDone,
            recentModelRefs = this[Keys.recentModelRefs]?.split(",")?.filter { it.isNotBlank() }.orEmpty(),
            toolPolicies = decodePolicies(this[Keys.toolPolicies]),
            toolMaxSteps = (this[Keys.toolMaxSteps] ?: d.toolMaxSteps).takeIf { it in AppSettings.TOOL_MAX_STEPS }
                ?: d.toolMaxSteps,
            toolTimeoutSec = (this[Keys.toolTimeoutSec] ?: d.toolTimeoutSec)
                .takeIf { it in AppSettings.TOOL_TIMEOUTS_SEC } ?: d.toolTimeoutSec,
            termuxWorkspace = this[Keys.termuxWorkspace]?.takeIf { it.isNotBlank() } ?: d.termuxWorkspace,
            everydayTools = this[Keys.everydayTools] ?: d.everydayTools,
            webFetchLocalNetwork = this[Keys.webFetchLocalNetwork] ?: d.webFetchLocalNetwork,
            webSearch = this[Keys.webSearch] ?: d.webSearch,
            webSearchMaxUses = (this[Keys.webSearchMaxUses] ?: d.webSearchMaxUses)
                .takeIf { it in AppSettings.WEB_SEARCH_MAX_USES } ?: d.webSearchMaxUses,
            approvalNotifications = this[Keys.approvalNotifications] ?: d.approvalNotifications,
            promptCache = enumOr(this[Keys.promptCache], d.promptCache),
            checkIn = this[Keys.checkIn] ?: d.checkIn,
            checkInAt = minutes(this[Keys.checkInAt], d.checkInAt),
            checkInShownAt = this[Keys.checkInShownAt],
            checkInUnanswered = this[Keys.checkInUnanswered] ?: d.checkInUnanswered,
            quietFrom = minutes(this[Keys.quietFrom], d.quietFrom),
            quietTo = minutes(this[Keys.quietTo], d.quietTo),
            journal = this[Keys.journal] ?: d.journal,
            journalId = this[Keys.journalId],
            dayCard = this[Keys.dayCard] ?: d.dayCard,
            dayClosedOn = this[Keys.dayClosedOn]?.let { runCatching { LocalDate.parse(it) }.getOrNull() },
            dayText = this[Keys.dayText] ?: d.dayText,
            moments = this[Keys.moments] ?: d.moments,
            hiddenDays = this[Keys.hiddenDays] ?: d.hiddenDays,
            memoryTidy = this[Keys.memoryTidy] ?: d.memoryTidy,
            encryptBackups = this[Keys.encryptBackups] ?: d.encryptBackups,
            lifeMapAuto = this[Keys.lifeMapAuto] ?: d.lifeMapAuto,
            memoryTidiedAt = this[Keys.memoryTidiedAt],
            memoryTidiedUntil = this[Keys.memoryTidiedUntil],
            meaning = this[Keys.meaning]?.let { runCatching { Json.decodeFromString<MeaningModel>(it) }.getOrNull() }
        )
    }

    private fun minutes(stored: Int?, default: Int) = stored?.takeIf { it in AppSettings.MINUTES_OF_DAY } ?: default

    private fun MutablePreferences.write(s: AppSettings) {
        setOrRemove(Keys.activeModelRef, s.activeModelRef)
        setOrRemove(Keys.utilityModelRef, s.utilityModelRef)
        this[Keys.themeMode] = s.themeMode.name
        this[Keys.dynamicColor] = s.dynamicColor
        this[Keys.textScale] = s.textScale.coerceIn(AppSettings.TEXT_SCALE_RANGE)
        this[Keys.enterToSend] = s.enterToSend
        this[Keys.showThinking] = s.showThinking
        this[Keys.showUsage] = s.showUsage
        setOrRemove(Keys.defaultPersonaId, s.defaultPersonaId)
        setOrRemove(Keys.defaultEffort, s.defaultEffort?.stored)
        this[Keys.memoryEnabled] = s.memoryEnabled
        this[Keys.memoryReviewMode] = s.memoryReviewMode.name
        this[Keys.memoryBudgetTokens] = s.memoryBudgetTokens.coerceIn(AppSettings.MEMORY_BUDGET_RANGE)
        this[Keys.incognitoDefault] = s.incognitoDefault
        this[Keys.secureScreen] = s.secureScreen
        this[Keys.appLock] = s.appLock
        this[Keys.appLockAfter] = s.appLockAfter
        this[Keys.lockNotifications] = s.lockNotifications
        this[Keys.voiceInput] = s.voiceInput
        setOrRemove(Keys.voiceService, s.voiceService)
        setOrRemove(Keys.voiceLanguage, s.voiceLanguage)
        this[Keys.widgetGoals] = s.widgetGoals
        this[Keys.onboardingDone] = s.onboardingDone
        this[Keys.recentModelRefs] = s.recentModelRefs.take(AppSettings.MAX_RECENTS).joinToString(",")
        setOrRemove(Keys.toolPolicies, encodePolicies(s.toolPolicies))
        this[Keys.toolMaxSteps] = s.toolMaxSteps
        this[Keys.toolTimeoutSec] = s.toolTimeoutSec
        this[Keys.termuxWorkspace] = s.termuxWorkspace
        this[Keys.everydayTools] = s.everydayTools
        this[Keys.webFetchLocalNetwork] = s.webFetchLocalNetwork
        this[Keys.webSearch] = s.webSearch
        this[Keys.webSearchMaxUses] = s.webSearchMaxUses
        this[Keys.approvalNotifications] = s.approvalNotifications
        this[Keys.promptCache] = s.promptCache.name
        this[Keys.checkIn] = s.checkIn
        this[Keys.checkInAt] = s.checkInAt
        setOrRemove(Keys.checkInShownAt, s.checkInShownAt)
        this[Keys.checkInUnanswered] = s.checkInUnanswered
        this[Keys.quietFrom] = s.quietFrom
        this[Keys.quietTo] = s.quietTo
        this[Keys.journal] = s.journal
        setOrRemove(Keys.journalId, s.journalId)
        this[Keys.dayCard] = s.dayCard
        this[Keys.dayText] = s.dayText
        this[Keys.moments] = s.moments
        this[Keys.hiddenDays] = s.hiddenDays
        this[Keys.memoryTidy] = s.memoryTidy
        this[Keys.encryptBackups] = s.encryptBackups
        this[Keys.lifeMapAuto] = s.lifeMapAuto
        setOrRemove(Keys.memoryTidiedAt, s.memoryTidiedAt)
        setOrRemove(Keys.memoryTidiedUntil, s.memoryTidiedUntil)
        setOrRemove(Keys.meaning, s.meaning?.let { Json.encodeToString(it) })
        setOrRemove(Keys.dayClosedOn, s.dayClosedOn?.toString())
    }

    /** "name=POLICY,…"; entries that equal the default are left out. */
    private fun encodePolicies(policies: Map<String, ToolPolicy>): String? = policies
        .filter { (name, policy) -> ToolCatalog.defaultPolicy(name) != policy }
        .entries.sortedBy { it.key }
        .joinToString(",") { "${it.key}=${it.value.name}" }
        .ifEmpty { null }

    private fun decodePolicies(raw: String?): Map<String, ToolPolicy> = raw.orEmpty().split(",").mapNotNull { entry ->
        val name = entry.substringBefore('=', "").trim()
        val policy = ToolPolicy.entries.firstOrNull { it.name == entry.substringAfter('=', "").trim() }
        if (name.isEmpty() || policy == null) null else name to policy
    }.toMap()

    private fun <T> MutablePreferences.setOrRemove(key: Preferences.Key<T>, value: T?) {
        if (value == null) remove(key) else this[key] = value
    }

    private inline fun <reified E : Enum<E>> enumOr(name: String?, default: E): E =
        name?.let { n -> enumValues<E>().firstOrNull { it.name == n } } ?: default

    private object Keys {
        val schemaVersion = intPreferencesKey("schemaVersion")
        val activeModelRef = stringPreferencesKey("activeModelRef")
        val utilityModelRef = stringPreferencesKey("utilityModelRef")
        val themeMode = stringPreferencesKey("themeMode")
        val dynamicColor = booleanPreferencesKey("dynamicColor")
        val textScale = floatPreferencesKey("textScale")
        val enterToSend = booleanPreferencesKey("enterToSend")
        val showThinking = booleanPreferencesKey("showThinking")
        val showUsage = booleanPreferencesKey("showUsage")
        val defaultPersonaId = stringPreferencesKey("defaultPersonaId")
        val defaultEffort = stringPreferencesKey("defaultEffort")
        val memoryEnabled = booleanPreferencesKey("memoryEnabled")
        val memoryReviewMode = stringPreferencesKey("memoryReviewMode")
        val memoryBudgetTokens = intPreferencesKey("memoryBudgetTokens")
        val incognitoDefault = booleanPreferencesKey("incognitoDefault")
        val secureScreen = booleanPreferencesKey("secureScreen")
        val appLock = booleanPreferencesKey("appLock")
        val appLockAfter = intPreferencesKey("appLockAfter")
        val lockNotifications = booleanPreferencesKey("lockNotifications")
        val voiceInput = booleanPreferencesKey("voiceInput")
        val voiceService = stringPreferencesKey("voiceService")
        val voiceLanguage = stringPreferencesKey("voiceLanguage")
        val widgetGoals = booleanPreferencesKey("widgetGoals")
        val onboardingDone = booleanPreferencesKey("onboardingDone")
        val recentModelRefs = stringPreferencesKey("recentModelRefs")
        val toolPolicies = stringPreferencesKey("toolPolicies")
        val toolMaxSteps = intPreferencesKey("toolMaxSteps")
        val toolTimeoutSec = intPreferencesKey("toolTimeoutSec")
        val termuxWorkspace = stringPreferencesKey("termuxWorkspace")
        val everydayTools = booleanPreferencesKey("everydayTools")
        val webFetchLocalNetwork = booleanPreferencesKey("webFetchLocalNetwork")
        val webSearch = booleanPreferencesKey("webSearch")
        val webSearchMaxUses = intPreferencesKey("webSearchMaxUses")
        val approvalNotifications = booleanPreferencesKey("approvalNotifications")
        val promptCache = stringPreferencesKey("promptCache")
        val checkIn = booleanPreferencesKey("checkIn")
        val checkInAt = intPreferencesKey("checkInAt")
        val checkInShownAt = longPreferencesKey("checkInShownAt")
        val checkInUnanswered = intPreferencesKey("checkInUnanswered")
        val quietFrom = intPreferencesKey("quietFrom")
        val quietTo = intPreferencesKey("quietTo")
        val journal = booleanPreferencesKey("journal")
        val journalId = stringPreferencesKey("journalId")
        val dayCard = booleanPreferencesKey("dayCard")
        val dayText = booleanPreferencesKey("dayText")
        val moments = booleanPreferencesKey("moments")
        val hiddenDays = stringSetPreferencesKey("hiddenDays")
        val memoryTidy = booleanPreferencesKey("memoryTidy")
        val encryptBackups = booleanPreferencesKey("encryptBackups")
        val lifeMapAuto = booleanPreferencesKey("lifeMapAuto")
        val memoryTidiedAt = longPreferencesKey("memoryTidiedAt")
        val memoryTidiedUntil = longPreferencesKey("memoryTidiedUntil")
        val meaning = stringPreferencesKey("meaning")
        val dayClosedOn = stringPreferencesKey("dayClosedOn")
    }

    companion object {
        const val SCHEMA_VERSION = 1
    }
}

/** "About you", stored as one JSON value in the `profile` DataStore. Corrupt JSON reads as an empty profile. */
class ProfileRepositoryImpl(private val dataStore: DataStore<Preferences>, private val json: Json) :
    ProfileRepository {
    private val key = stringPreferencesKey("profile_json")

    override val profile: Flow<UserProfile> = dataStore.data.map { decode(it[key]) }

    override suspend fun update(transform: (UserProfile) -> UserProfile) {
        dataStore.edit { prefs ->
            val updated = transform(decode(prefs[key]))
            prefs[key] = json.encodeToString(UserProfile.serializer(), updated)
        }
    }

    private fun decode(raw: String?): UserProfile {
        if (raw == null) return UserProfile()
        return try {
            json.decodeFromString(UserProfile.serializer(), raw)
        } catch (e: SerializationException) {
            UserProfile()
        } catch (e: IllegalArgumentException) {
            UserProfile()
        }
    }
}
