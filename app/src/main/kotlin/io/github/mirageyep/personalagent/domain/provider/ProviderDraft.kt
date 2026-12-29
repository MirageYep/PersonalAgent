package io.github.mirageyep.personalagent.domain.provider

import io.github.mirageyep.personalagent.domain.llm.ProviderHosts
import io.github.mirageyep.personalagent.domain.llm.UrlCheck
import io.github.mirageyep.personalagent.domain.llm.UrlPolicy
import io.github.mirageyep.personalagent.domain.llm.UrlProblem
import io.github.mirageyep.personalagent.domain.model.ApiFormat
import io.github.mirageyep.personalagent.domain.model.AuthScheme
import io.github.mirageyep.personalagent.domain.model.HeaderSpec
import io.github.mirageyep.personalagent.domain.model.Provider
import io.github.mirageyep.personalagent.domain.model.ProviderOptions
import io.github.mirageyep.personalagent.domain.model.ProviderPreset
import io.github.mirageyep.personalagent.domain.model.ReasoningDialect
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject

/** One editable header row. A secret header's value lives in the SecretStore; [hasStoredSecret] means one is saved. */
data class HeaderDraft(
    val name: String = "",
    val value: String = "",
    val secret: Boolean = false,
    val hasStoredSecret: Boolean = false
)

/** Editable form state of the provider editor (PLAN §2.3). Text fields stay strings until saved. */
data class ProviderDraft(
    val presetId: String? = null,
    val name: String = "",
    val apiFormat: ApiFormat = ApiFormat.OPENAI_CHAT,
    val baseUrl: String = "",
    val authScheme: AuthScheme = AuthScheme.BEARER,
    val authHeaderName: String = "",
    /** What the user typed. Empty keeps the stored key (if any). */
    val apiKeyInput: String = "",
    val hasStoredKey: Boolean = false,
    /** Last four characters of the stored key, for the masked display. */
    val storedKeyLast4: String? = null,
    val clearStoredKey: Boolean = false,
    val headers: List<HeaderDraft> = emptyList(),
    val chatPath: String = ProviderOptions().chatPath,
    val modelsPath: String = ProviderOptions().modelsPath,
    val systemRole: String = ProviderOptions().systemRole,
    val maxTokensField: String = ProviderOptions().maxTokensField,
    val sendStreamUsage: Boolean = ProviderOptions().sendStreamUsage,
    val reasoningDialect: ReasoningDialect = ProviderOptions().reasoningDialect,
    val replayReasoning: Boolean? = ProviderOptions().replayReasoning,
    /** Anthropic Messages: Claude's server-side web search; null is automatic (on for Anthropic's API). */
    val webSearch: Boolean? = ProviderOptions().webSearch,
    /** Anthropic Messages: prompt cache marks; null is automatic (on for Anthropic's API). */
    val promptCaching: Boolean? = ProviderOptions().promptCaching,
    val anthropicVersion: String = ProviderOptions().anthropicVersion,
    val extraBodyText: String = "",
    val allowInsecureHttp: Boolean = false,
    val timeoutSecText: String = ProviderOptions().streamIdleTimeoutSec.toString(),
    /** Its models and how hard each of them can think, in the order they are listed. */
    val models: List<ModelEntry> = emptyList(),
    /** The [models] that are saved already. Here they can be changed, but only the model list deletes them. */
    val savedModels: List<ModelEntry> = emptyList(),
    /** [models] as text while the form shows them that way, exactly as typed. */
    val modelsCode: String? = null,
    /** What is in the field for one more model. */
    val newModelId: String = ""
) {
    /** True when an API key will be available after saving. */
    val willHaveKey: Boolean get() = apiKeyInput.isNotBlank() || (hasStoredKey && !clearStoredKey)

    companion object {
        fun fromPreset(preset: ProviderPreset): ProviderDraft = fromParts(
            presetId = preset.id,
            name = preset.name,
            apiFormat = preset.apiFormat,
            baseUrl = preset.baseUrl,
            authScheme = preset.auth.scheme,
            authHeaderName = preset.auth.headerName,
            headers = preset.headers,
            options = preset.options,
            extraBody = preset.extraBody
        )

        /** Blank custom endpoint of [format]. Anthropic-compatible servers usually expect the 2023-06-01 version. */
        fun custom(format: ApiFormat): ProviderDraft = if (format == ApiFormat.ANTHROPIC_MESSAGES) {
            ProviderDraft(apiFormat = format, authScheme = AuthScheme.X_API_KEY, anthropicVersion = "2023-06-01")
        } else {
            ProviderDraft(apiFormat = format)
        }

        fun fromProvider(p: Provider, keyLast4: String?, storedSecretHeaders: Set<String>): ProviderDraft = fromParts(
            presetId = p.presetId,
            name = p.name,
            apiFormat = p.apiFormat,
            baseUrl = p.baseUrl,
            authScheme = p.authScheme,
            authHeaderName = p.authHeaderName,
            headers = p.headers,
            options = p.options,
            extraBody = p.extraBody
        ).copy(
            hasStoredKey = p.hasApiKey,
            storedKeyLast4 = keyLast4,
            headers =
                p.headers.map {
                    HeaderDraft(
                        name = it.name,
                        value = if (it.secret) "" else it.value.orEmpty(),
                        secret = it.secret,
                        hasStoredSecret = it.secret && it.name in storedSecretHeaders
                    )
                }
        )

        private fun fromParts(
            presetId: String?,
            name: String,
            apiFormat: ApiFormat,
            baseUrl: String,
            authScheme: AuthScheme,
            authHeaderName: String?,
            headers: List<HeaderSpec>,
            options: ProviderOptions,
            extraBody: JsonObject?
        ) = ProviderDraft(
            presetId = presetId,
            name = name,
            apiFormat = apiFormat,
            baseUrl = baseUrl,
            authScheme = authScheme,
            authHeaderName = authHeaderName.orEmpty(),
            headers = headers.map { HeaderDraft(it.name, if (it.secret) "" else it.value.orEmpty(), it.secret) },
            chatPath = options.chatPath,
            modelsPath = options.modelsPath,
            systemRole = options.systemRole,
            maxTokensField = options.maxTokensField,
            sendStreamUsage = options.sendStreamUsage,
            reasoningDialect = options.reasoningDialect,
            replayReasoning = options.replayReasoning,
            webSearch = options.webSearch,
            promptCaching = options.promptCaching,
            anthropicVersion = options.anthropicVersion,
            extraBodyText = extraBody?.let { PrettyJson.encodeToString(JsonObject.serializer(), it) }.orEmpty(),
            allowInsecureHttp = options.allowInsecureHttp,
            timeoutSecText = options.streamIdleTimeoutSec.toString()
        )

        private val PrettyJson = Json { prettyPrint = true }
    }
}

/**
 * This draft after its format was changed to [format], in the dropdown or with a one-tap switch. The key header follows,
 * unless the user chose none or a custom one. On Google's host the address and the preset follow too: there the
 * OpenAI-compatible format lives under `/openai` (PLAN §9.4.21).
 */
fun ProviderDraft.withFormat(format: ApiFormat): ProviderDraft {
    if (format == apiFormat) return this
    val scheme =
        when {
            authScheme == AuthScheme.NONE || authScheme == AuthScheme.CUSTOM_HEADER -> authScheme
            format == ApiFormat.ANTHROPIC_MESSAGES -> AuthScheme.X_API_KEY
            format == ApiFormat.GEMINI_INTERACTIONS -> AuthScheme.X_GOOG_API_KEY
            else -> AuthScheme.BEARER
        }
    val changed = copy(apiFormat = format, authScheme = scheme)
    if (!ProviderHosts.isGeminiHost(baseUrl)) return changed
    val native = baseUrl.trim().trimEnd('/').removeSuffix("/openai")
    return when {
        format == ApiFormat.GEMINI_INTERACTIONS ->
            changed.copy(baseUrl = native, presetId = if (presetId == "gemini-openai") "gemini" else presetId)

        format == ApiFormat.OPENAI_CHAT && apiFormat == ApiFormat.GEMINI_INTERACTIONS ->
            changed.copy(baseUrl = "$native/openai", presetId = if (presetId == "gemini") "gemini-openai" else presetId)

        else -> changed
    }
}

/** In the order of the form, which shows the first mistake. From [CHAT_PATH] on they are under Advanced. */
enum class DraftField {
    NAME,
    BASE_URL,
    AUTH_HEADER,
    API_KEY,
    MODELS,
    HEADERS,
    CHAT_PATH,
    MODELS_PATH,
    ANTHROPIC_VERSION,
    EXTRA_BODY,
    TIMEOUT
}

enum class DraftError {
    REQUIRED,
    INVALID_URL,
    UNSUPPORTED_SCHEME,
    CREDENTIALS_IN_URL,
    INSECURE_HTTP,
    INVALID_KEY,
    INVALID_HEADER_NAME,
    INVALID_HEADER_VALUE,
    DUPLICATE_HEADER,
    RESERVED_HEADER,
    INVALID_PATH,
    INVALID_VERSION,
    INVALID_JSON,
    OUT_OF_RANGE
}

/** Secrets to write or remove when a draft is saved. Null map values remove a stored secret header. */
data class SecretChanges(
    /** New key to store, or null to leave the stored key alone. */
    val apiKey: String?,
    val clearApiKey: Boolean,
    val headers: Map<String, String?>
)

object ProviderValidator {
    val TIMEOUT_RANGE = 10..3600
    private val RESERVED = setOf("host", "content-length", "content-type", "transfer-encoding", "connection", "accept")
    private val VERSION = Regex("\\d{4}-\\d{2}-\\d{2}")

    /** RFC 9110 `token` characters, the only ones allowed in header names. */
    fun isToken(s: String) =
        s.isNotEmpty() && s.all { (it.isLetterOrDigit() && it.code < 128) || it in "!#$%&'*+-.^_`|~" }

    /** Header values must be visible ASCII (OkHttp rejects anything else, and CR/LF would allow injection). */
    fun isHeaderValue(s: String) = s.all { it == ' ' || it == '\t' || it.code in 0x21..0x7E }

    /** [key], already trimmed, can go into a header as a key: visible ASCII without spaces. */
    fun isUsableKey(key: String) = key.isNotEmpty() && key.all { it.code in 0x21..0x7E }

    fun validate(d: ProviderDraft): Map<DraftField, DraftError> {
        val e = LinkedHashMap<DraftField, DraftError>()
        if (d.name.isBlank()) e[DraftField.NAME] = DraftError.REQUIRED
        when (val check = UrlPolicy.check(d.baseUrl, d.allowInsecureHttp)) {
            is UrlCheck.Ok -> Unit

            is UrlCheck.Rejected ->
                e[DraftField.BASE_URL] =
                    when (check.problem) {
                        UrlProblem.EMPTY -> DraftError.REQUIRED
                        UrlProblem.MALFORMED -> DraftError.INVALID_URL
                        UrlProblem.UNSUPPORTED_SCHEME -> DraftError.UNSUPPORTED_SCHEME
                        UrlProblem.CREDENTIALS_IN_URL -> DraftError.CREDENTIALS_IN_URL
                        UrlProblem.INSECURE_HTTP -> DraftError.INSECURE_HTTP
                    }
        }
        if (d.authScheme != AuthScheme.NONE) {
            val typed = d.apiKeyInput.trim()
            if (typed.isNotEmpty() && !isUsableKey(typed)) {
                e[DraftField.API_KEY] = DraftError.INVALID_KEY
            } else if (!d.willHaveKey) {
                e[DraftField.API_KEY] = DraftError.REQUIRED
            }
        }
        if (d.authScheme == AuthScheme.CUSTOM_HEADER) {
            val n = d.authHeaderName.trim()
            if (n.isEmpty()) {
                e[DraftField.AUTH_HEADER] = DraftError.REQUIRED
            } else if (!isToken(n)) {
                e[DraftField.AUTH_HEADER] = DraftError.INVALID_HEADER_NAME
            }
        }
        headerError(d)?.let { e[DraftField.HEADERS] = it }
        if (d.modelsCode != null && ModelsCode.read(d.modelsCode) is ModelsCode.Result.Failed) {
            e[DraftField.MODELS] = DraftError.INVALID_JSON
        }
        if (d.apiFormat == ApiFormat.OPENAI_CHAT &&
            !isPath(d.chatPath)
        ) {
            e[DraftField.CHAT_PATH] = DraftError.INVALID_PATH
        }
        if ((d.apiFormat == ApiFormat.OPENAI_CHAT || d.apiFormat == ApiFormat.OPENAI_RESPONSES) &&
            !isPath(d.modelsPath)
        ) {
            e[DraftField.MODELS_PATH] = DraftError.INVALID_PATH
        }
        if (d.apiFormat == ApiFormat.ANTHROPIC_MESSAGES && !VERSION.matches(d.anthropicVersion.trim())) {
            e[DraftField.ANTHROPIC_VERSION] = DraftError.INVALID_VERSION
        }
        if (d.extraBodyText.isNotBlank() && parseObject(d.extraBodyText) == null) {
            e[DraftField.EXTRA_BODY] = DraftError.INVALID_JSON
        }
        val timeout = d.timeoutSecText.trim().toIntOrNull()
        if (timeout == null || timeout !in TIMEOUT_RANGE) e[DraftField.TIMEOUT] = DraftError.OUT_OF_RANGE
        return e
    }

    private fun headerError(d: ProviderDraft): DraftError? {
        val authHeader =
            when (d.authScheme) {
                AuthScheme.BEARER -> "authorization"
                AuthScheme.X_API_KEY -> "x-api-key"
                AuthScheme.X_GOOG_API_KEY -> "x-goog-api-key"
                AuthScheme.CUSTOM_HEADER -> d.authHeaderName.trim().lowercase()
                AuthScheme.NONE -> null
            }
        val seen = HashSet<String>()
        for (h in d.headers) {
            val name = h.name.trim()
            if (name.isEmpty() && h.value.isEmpty()) continue
            if (!isToken(name)) return DraftError.INVALID_HEADER_NAME
            val lower = name.lowercase()
            if (lower in RESERVED || lower == authHeader || lower == "anthropic-version") {
                return DraftError.RESERVED_HEADER
            }
            if (!seen.add(lower)) return DraftError.DUPLICATE_HEADER
            if (!isHeaderValue(h.value)) return DraftError.INVALID_HEADER_VALUE
            if (h.value.isEmpty() && !(h.secret && h.hasStoredSecret)) return DraftError.REQUIRED
        }
        return null
    }

    private fun isPath(p: String) = p.startsWith("/") && p.none { it.isWhitespace() } && "://" !in p

    private fun parseObject(text: String): JsonObject? =
        runCatching { Json.parseToJsonElement(text) as? JsonObject }.getOrNull()

    /** Builds the provider row from a valid draft. Secret header values are never put in the row. */
    fun toProvider(d: ProviderDraft, id: String, sortOrder: Int, createdAt: Long, now: Long): Provider = Provider(
        id = id,
        name = d.name.trim(),
        presetId = d.presetId,
        apiFormat = d.apiFormat,
        baseUrl = d.baseUrl.trim().trimEnd('/'),
        authScheme = d.authScheme,
        authHeaderName =
            d.authHeaderName.trim().takeIf { d.authScheme == AuthScheme.CUSTOM_HEADER && it.isNotEmpty() },
        headers =
            d.headers
                .filter { it.name.isNotBlank() }
                .map { HeaderSpec(it.name.trim(), if (it.secret) null else it.value, it.secret) },
        options =
            ProviderOptions(
                anthropicVersion = d.anthropicVersion.trim(),
                chatPath = d.chatPath.trim(),
                modelsPath = d.modelsPath.trim(),
                systemRole = d.systemRole,
                maxTokensField = d.maxTokensField,
                sendStreamUsage = d.sendStreamUsage,
                reasoningDialect = d.reasoningDialect,
                allowInsecureHttp = d.allowInsecureHttp,
                replayReasoning = d.replayReasoning,
                webSearch = d.webSearch,
                promptCaching = d.promptCaching,
                streamIdleTimeoutSec =
                    d.timeoutSecText.trim().toIntOrNull()?.coerceIn(TIMEOUT_RANGE)
                        ?: ProviderOptions().streamIdleTimeoutSec
            ),
        extraBody = d.extraBodyText.takeIf { it.isNotBlank() }?.let(::parseObject),
        enabled = true,
        sortOrder = sortOrder,
        hasApiKey = d.authScheme != AuthScheme.NONE && d.willHaveKey,
        lastTest = null,
        createdAt = createdAt,
        updatedAt = now
    )

    fun secretChanges(d: ProviderDraft): SecretChanges {
        val typed = d.apiKeyInput.trim()
        val noAuth = d.authScheme == AuthScheme.NONE
        val headers = LinkedHashMap<String, String?>()
        for (h in d.headers) {
            val name = h.name.trim()
            if (name.isEmpty()) continue
            if (h.secret && h.value.isNotEmpty()) headers[name] = h.value
            if (!h.secret && h.hasStoredSecret) headers[name] = null
        }
        return SecretChanges(
            apiKey = typed.takeIf { it.isNotEmpty() && !noAuth },
            clearApiKey = noAuth || (d.clearStoredKey && typed.isEmpty()),
            headers = headers
        )
    }
}
