package io.github.mirageyep.personalagent.domain.provider

import io.github.mirageyep.personalagent.domain.llm.ProviderHosts
import io.github.mirageyep.personalagent.domain.model.ApiFormat
import io.github.mirageyep.personalagent.domain.model.AuthScheme
import io.github.mirageyep.personalagent.domain.model.CatalogModel
import io.github.mirageyep.personalagent.domain.model.PresetAuth
import io.github.mirageyep.personalagent.domain.model.ProviderPreset
import java.net.URLDecoder
import java.util.Base64
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * Provider links of CC Switch, `ccswitch://v1/import?resource=provider&app=…` (PLAN §9.4.24): the "one-click import" of
 * API relays. Cupcake takes the name, the address, the key, the models and the format from a link. It ignores everything
 * else in it, and neither fetches nor runs anything.
 */
internal object CcSwitchLink {
    const val SCHEME = "ccswitch"
    private const val PLACE = "//v1/import"
    private const val MAX_NAME = 60
    private const val MAX_KEY = 4_096
    private const val MAX_MODELS = 50
    private const val MAX_MODEL_ID = 200
    private const val GOOGLE_URL = "https://generativelanguage.googleapis.com/v1beta"

    /** CC Switch sets `ANTHROPIC_AUTH_TOKEN` for these, which goes out as a bearer token. */
    private val CLAUDE_APPS = setOf("claude", "claude-desktop")

    /** [cut] is what an address may end with because it names the whole path. */
    private enum class Format(val id: String, val cut: String) {
        ANTHROPIC("anthropic", "/messages"),
        CHAT("openai_chat", "/chat/completions"),
        RESPONSES("openai_responses", "/responses"),
        GEMINI("gemini_native", "")
    }

    private val MODEL_PARAMS = listOf("model", "sonnetModel", "opusModel", "haikuModel", "fableModel")

    // Where the apps' own settings, which a link can embed, keep these values. The first place with a value counts.
    private val KEY_PLACES =
        listOf(
            "env/ANTHROPIC_AUTH_TOKEN",
            "env/ANTHROPIC_API_KEY",
            "auth/OPENAI_API_KEY",
            "GEMINI_API_KEY",
            "env/GEMINI_API_KEY",
            "provider/apiKey",
            "provider/bearerToken",
            "provider/api_key",
            "options/apiKey",
            "apiKey",
            "api_key"
        )
    private val ADDRESS_PLACES =
        listOf(
            "env/ANTHROPIC_BASE_URL",
            "GOOGLE_GEMINI_BASE_URL",
            "env/GOOGLE_GEMINI_BASE_URL",
            "GEMINI_BASE_URL",
            "env/GEMINI_BASE_URL",
            "provider/baseUrl",
            "provider/base_url",
            "options/baseURL",
            "baseUrl",
            "base_url",
            "url"
        )
    private val MODEL_PLACES =
        listOf(
            "env/ANTHROPIC_MODEL",
            "env/ANTHROPIC_DEFAULT_SONNET_MODEL",
            "env/ANTHROPIC_DEFAULT_OPUS_MODEL",
            "env/ANTHROPIC_DEFAULT_HAIKU_MODEL",
            "env/ANTHROPIC_DEFAULT_FABLE_MODEL",
            "gateway/defaultModel",
            "config/model/name",
            "GEMINI_MODEL",
            "env/GEMINI_MODEL",
            "model"
        )

    /** The embedded settings: a JSON object, a TOML text, or a JSON object with a TOML text in it. */
    private class Config(private val objects: List<JsonObject>) {
        /** Of a `config.toml` for Codex or Grok Build, the table it uses: the one it names, or its only one. */
        private val tables =
            objects.mapNotNull { it.table("model_providers", named = it.text("model_provider")) } +
                objects.mapNotNull { it.table("model", named = it.text("models/default")) }

        val key get() = first(KEY_PLACES) ?: tables.first("experimental_bearer_token") ?: tables.first("api_key")

        val address get() = first(ADDRESS_PLACES) ?: tables.first("base_url")

        val models get() =
            objects.flatMap { o -> MODEL_PLACES.mapNotNull { o.text(it) } } + tables.mapNotNull { it.text("model") } +
                objects.flatMap { it.list("gateway/models") + it.list("models") }
                    .mapNotNull { it.asText() ?: (it as? JsonObject)?.text("id") }

        /** The settings themselves say Chat Completions, where the app would otherwise use Responses. */
        val chat get() = tables.any { it.text("wire_api") == "chat" || it.text("api_backend") == "chat_completions" }

        private fun first(places: List<String>) = places.firstNotNullOfOrNull { objects.first(it) }

        private fun List<JsonObject>.first(place: String) = firstNotNullOfOrNull { it.text(place) }
    }

    /** Can throw when the link is damaged; [ImportReader.read] takes care of that. */
    fun read(link: String, presets: List<ProviderPreset>, catalog: List<CatalogModel>): ImportResult {
        if (link.length > TransferCodec.MAX_DECODED_BYTES) return ImportResult.Failed(ImportError.TOO_LARGE)
        val params = params(link) ?: return unsupported()
        when (params["resource"]) {
            "provider" -> Unit
            "mcp", "prompt", "skill" -> return ImportResult.Failed(ImportError.NOT_PROVIDER)
            else -> return unsupported()
        }
        val config = config(params) ?: return unsupported()
        val app = params["app"].orEmpty()
        val format = format(params["apiFormat"], app, config) ?: return unsupported()
        val addresses = params["endpoint"].orEmpty().split(',').map { it.trim() }.filter { it.isNotEmpty() }
        val address = clean(addresses.firstOrNull() ?: config.address ?: return unsupported())
        // A password in the address would be saved and shown with it.
        if ('@' in address.substringAfter("//").substringBefore('/')) return unsupported()

        val warnings = LinkedHashSet<ImportWarning>()
        val given = (params["apiKey"] ?: config.key)?.trim()
        val key = given?.takeIf { it.length <= MAX_KEY && ProviderValidator.isUsableKey(it) }?.let(::ImportedKey)
        if (given != null && key == null) warnings += ImportWarning.BAD_KEY
        if (format == Format.GEMINI && !ProviderHosts.isGeminiHost(address)) warnings += ImportWarning.GEMINI_RELAY

        val setup = provider(params["name"], address, format, app, presets)
        val preset = presets.firstOrNull { it.id == setup.presetId }
        val provider = setup.copy(
            models = models(
                MODEL_PARAMS.mapNotNull {
                    params[it]
                } + config.models,
                preset,
                catalog
            )
        )
        val preview = TransferCodec.preview(provider)
        return ImportResult.Ok(
            ProviderExport(exportedAt = "", providers = listOf(provider)),
            listOf(preview.copy(warnings = preview.warnings + warnings)),
            key = key,
            addresses = addresses.size.coerceAtLeast(1)
        )
    }

    private fun unsupported() = ImportResult.Failed(ImportError.UNSUPPORTED_LINK)

    /** The parameters that have a value; of two with the same name the last. Null when it is another kind of link. */
    private fun params(link: String): Map<String, String>? {
        val rest = link.substringAfter(':').substringBefore('#')
        if (rest.substringBefore('?').trimEnd('/') != PLACE) return null
        return rest.substringAfter('?', "").split('&').associate {
            decoded(it.substringBefore('=')) to decoded(it.substringAfter('=', ""))
        }.filterValues { it.isNotBlank() }
    }

    /** Form encoding, where `+` is a space. Text with a `%` that means nothing is taken as it is. */
    private fun decoded(text: String): String = try {
        URLDecoder.decode(text, "UTF-8")
    } catch (e: IllegalArgumentException) {
        text
    }

    /** Null when the settings cannot be read, or would have to be fetched. */
    private fun config(params: Map<String, String>): Config? {
        if ("configUrl" in params) return null
        val encoded = params["config"] ?: return Config(emptyList())
        return try {
            // A `+` that the site forgot to encode arrived as a space.
            val base64 = encoded.replace(' ', '+').replace('-', '+').replace('_', '/').filterNot { it.isWhitespace() }
            val text = String(Base64.getDecoder().decode(base64.trimEnd('=')), Charsets.UTF_8)
            when (params["configFormat"] ?: "json") {
                "json" -> {
                    val root = Json.parseToJsonElement(text) as? JsonObject ?: return null
                    Config(listOfNotNull(root, root.text("config")?.let(TomlStrings::read)))
                }

                "toml" -> Config(listOf(TomlStrings.read(text)))

                else -> null
            }
        } catch (e: IllegalArgumentException) {
            null
        }
    }

    /** Null for a format that does not exist. Without [id] the app's own format counts. */
    private fun format(id: String?, app: String, config: Config): Format? = when {
        id != null -> Format.entries.firstOrNull { it.id == id }
        config.chat -> Format.CHAT
        app in CLAUDE_APPS -> Format.ANTHROPIC
        app == "codex" || app == "grokbuild" -> Format.RESPONSES
        app == "gemini" || app == "agy" -> Format.GEMINI
        else -> Format.CHAT
    }

    /** Without what a base address cannot have: a query, and slashes at its end. */
    private fun clean(address: String) = address.substringBefore('#').substringBefore('?').trimEnd('/')

    private fun provider(
        name: String?,
        address: String,
        format: Format,
        app: String,
        presets: List<ProviderPreset>
    ): ExportedProvider {
        val google = ProviderHosts.isGeminiHost(address)
        val api =
            when (format) {
                Format.ANTHROPIC -> ApiFormat.ANTHROPIC_MESSAGES
                Format.CHAT -> ApiFormat.OPENAI_CHAT
                Format.RESPONSES -> ApiFormat.OPENAI_RESPONSES
                Format.GEMINI -> if (google) ApiFormat.GEMINI_INTERACTIONS else ApiFormat.OPENAI_CHAT
            }
        val host = ProviderHosts.host(address)
        val label = label(name) ?: host ?: address.take(MAX_NAME)

        // A vendor that Cupcake knows is set up as if the user had added it by hand.
        val vendor =
            presets.firstOrNull {
                it.apiFormat == api && !it.isLocal && host != null &&
                    ProviderHosts.host(it.baseUrl) == host
            }
        if (vendor != null) {
            return ExportedProvider(
                name = label,
                presetId = vendor.id,
                apiFormat = api,
                baseUrl = vendor.baseUrl,
                auth = vendor.auth,
                headers = vendor.headers,
                options = vendor.options,
                extraBody = vendor.extraBody
            )
        }

        val custom = ProviderDraft.custom(api)
        val scheme =
            when (api) {
                ApiFormat.ANTHROPIC_MESSAGES -> if (app in CLAUDE_APPS) AuthScheme.BEARER else AuthScheme.X_API_KEY
                ApiFormat.GEMINI_INTERACTIONS -> AuthScheme.X_GOOG_API_KEY
                ApiFormat.OPENAI_CHAT, ApiFormat.OPENAI_RESPONSES -> AuthScheme.BEARER
            }
        return ExportedProvider(
            name = label,
            apiFormat = api,
            baseUrl = if (api == ApiFormat.GEMINI_INTERACTIONS) GOOGLE_URL else base(address, format),
            auth = PresetAuth(scheme),
            options = ProviderValidator.toProvider(custom, id = "", sortOrder = 0, createdAt = 0, now = 0).options
        )
    }

    /** [address] in the form to which our adapters add their path. */
    private fun base(address: String, format: Format): String {
        val base = address.removeSuffix(format.cut)
        return when (format) {
            // Our adapter adds "/v1" itself.
            Format.ANTHROPIC -> base.removeSuffix("/v1")

            // An address that named the whole path is complete. One without any path lacks the usual "/v1".
            Format.CHAT, Format.RESPONSES ->
                if (base != address || '/' in base.substringAfter("//")) base else "$base/v1"

            // The OpenAI-compatible side of a relay is next to its Gemini side.
            Format.GEMINI -> base.removeSuffix("/v1").removeSuffix("/v1beta") + "/v1"
        }
    }

    /** The name without control characters, including those that reverse the direction of the text after them. */
    private fun label(name: String?): String? =
        name.orEmpty().filterNot { it.isISOControl() || it in '\u202A'..'\u202E' || it in '\u2066'..'\u2069' }
            .trim().take(MAX_NAME).trimEnd { it.isHighSurrogate() || it.isWhitespace() }.ifEmpty { null }

    private fun models(ids: List<String>, preset: ProviderPreset?, catalog: List<CatalogModel>): List<ExportedModel> =
        // "[1m]" asks Claude Code for the long context window and is not part of the name.
        ids.map { it.trim().removeSuffix("[1m]").trim() }
            .filter { id -> id.length in 1..MAX_MODEL_ID && id.none { it.isISOControl() } }
            .distinct()
            .take(MAX_MODELS)
            .map { id ->
                val info = CapabilityResolver.known(id, preset, catalog)
                ExportedModel(
                    modelId = id,
                    displayName = info.displayName,
                    capabilities = info.capabilities,
                    pricing = info.pricing,
                    contextWindow = info.contextWindow,
                    maxOutputTokens = info.maxOutputTokens
                )
            }

    private fun JsonElement?.asText(): String? =
        (this as? JsonPrimitive)?.takeIf { it.isString }?.content?.trim()?.ifEmpty { null }

    /** What is at [place], such as `env/ANTHROPIC_MODEL`. */
    private fun JsonObject.at(place: String): JsonElement? =
        place.split('/').fold<String, JsonElement?>(this) { o, name -> (o as? JsonObject)?.get(name) }

    private fun JsonObject.text(place: String): String? = at(place).asText()

    private fun JsonObject.list(place: String): List<JsonElement> = (at(place) as? JsonArray).orEmpty()

    /** The table [named] in the table [parent]; without a name its only one. */
    private fun JsonObject.table(parent: String, named: String?): JsonObject? {
        val tables = this[parent] as? JsonObject ?: return null
        return (if (named != null) tables[named] else tables.values.singleOrNull()) as? JsonObject
    }
}
