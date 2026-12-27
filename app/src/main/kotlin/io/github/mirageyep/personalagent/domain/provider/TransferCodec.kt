package io.github.mirageyep.personalagent.domain.provider

import io.github.mirageyep.personalagent.domain.llm.HostKind
import io.github.mirageyep.personalagent.domain.llm.UrlCheck
import io.github.mirageyep.personalagent.domain.llm.UrlPolicy
import io.github.mirageyep.personalagent.domain.llm.UrlProblem
import io.github.mirageyep.personalagent.domain.model.ApiFormat
import io.github.mirageyep.personalagent.domain.model.AuthScheme
import io.github.mirageyep.personalagent.domain.model.HeaderSpec
import io.github.mirageyep.personalagent.domain.model.ModelCapabilities
import io.github.mirageyep.personalagent.domain.model.ModelConfig
import io.github.mirageyep.personalagent.domain.model.ModelPricing
import io.github.mirageyep.personalagent.domain.model.PresetAuth
import io.github.mirageyep.personalagent.domain.model.Provider
import io.github.mirageyep.personalagent.domain.model.ProviderOptions
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.URI
import java.net.URISyntaxException
import java.util.Base64
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject

/** Provider export format (PLAN §4.10). API keys and secret header values are never included. */
@Serializable
data class ProviderExport(
    val type: String = TransferCodec.TYPE,
    val version: Int = TransferCodec.VERSION,
    val exportedAt: String,
    val providers: List<ExportedProvider>
)

@Serializable
data class ExportedProvider(
    val name: String,
    val presetId: String? = null,
    val apiFormat: ApiFormat,
    val baseUrl: String,
    val auth: PresetAuth,
    val headers: List<HeaderSpec> = emptyList(),
    val options: ProviderOptions = ProviderOptions(),
    val extraBody: JsonObject? = null,
    val models: List<ExportedModel> = emptyList()
)

@Serializable
data class ExportedModel(
    val modelId: String,
    val displayName: String,
    val favorite: Boolean = false,
    val enabled: Boolean = true,
    val capabilities: ModelCapabilities = ModelCapabilities(),
    val pricing: ModelPricing? = null,
    val contextWindow: Int? = null,
    val maxOutputTokens: Int? = null
)

enum class ImportError {
    EMPTY,
    NOT_JSON,
    WRONG_TYPE,
    UNSUPPORTED_VERSION,
    TOO_LARGE,
    BAD_LINK,
    NO_PROVIDERS,

    /** The text was in memory only, and the app's process has ended since. */
    GONE,

    /** A CC Switch link for something else: an MCP server, a prompt or a skill. */
    NOT_PROVIDER,

    /** A CC Switch link that Cupcake cannot read, or whose settings are somewhere else. */
    UNSUPPORTED_LINK
}

enum class ImportWarning {
    INSECURE_HTTP,
    INVALID_URL,
    LAN_HOST,
    SECRET_HEADER_NEEDS_VALUE,
    NEEDS_KEY,

    /** The key in the link cannot be one, so it is left out. */
    BAD_KEY,

    /** A relay for Google's own API, which is used through its OpenAI-compatible side. */
    GEMINI_RELAY
}

data class ImportPreview(val provider: ExportedProvider, val host: String?, val warnings: Set<ImportWarning>)

sealed interface ImportResult {
    data class Ok(
        val export: ProviderExport,
        val previews: List<ImportPreview>,
        /** The key of the only provider. Our own exports never contain one. */
        val key: ImportedKey? = null,
        /** How many addresses the link gave; the first one is used. */
        val addresses: Int = 1
    ) : ImportResult

    data class Failed(val error: ImportError) : ImportResult
}

object TransferCodec {
    const val TYPE = "personalagent.providers"
    const val VERSION = 1
    const val MAX_DECODED_BYTES = 64 * 1024
    const val SCHEME = "personalagent"
    const val HOST = "import"

    private val json =
        Json {
            ignoreUnknownKeys = true
            explicitNulls = false
            encodeDefaults = true
            prettyPrint = true
        }

    fun export(providers: List<Pair<Provider, List<ModelConfig>>>, exportedAt: String): String {
        val export =
            ProviderExport(
                exportedAt = exportedAt,
                providers =
                    providers.map { (p, models) -> exported(p, models) }
            )
        return json.encodeToString(ProviderExport.serializer(), export)
    }

    /** One provider without its key and secret header values. */
    fun exported(p: Provider, models: List<ModelConfig>) = ExportedProvider(
        name = p.name,
        presetId = p.presetId,
        apiFormat = p.apiFormat,
        baseUrl = p.baseUrl,
        auth = PresetAuth(p.authScheme, p.authHeaderName),
        headers = p.headers.map { if (it.secret) it.copy(value = null) else it },
        options = p.options,
        extraBody = p.extraBody,
        models =
            models.map {
                ExportedModel(
                    it.modelId,
                    it.displayName,
                    it.favorite,
                    it.enabled,
                    it.capabilities,
                    it.pricing,
                    it.contextWindow,
                    it.maxOutputTokens
                )
            }
    )

    fun parse(text: String): ImportResult {
        if (text.isBlank()) return ImportResult.Failed(ImportError.EMPTY)
        if (text.toByteArray().size > MAX_DECODED_BYTES) return ImportResult.Failed(ImportError.TOO_LARGE)
        val root =
            try {
                json.parseToJsonElement(text) as? JsonObject
            } catch (e: SerializationException) {
                null
            } ?: return ImportResult.Failed(ImportError.NOT_JSON)
        val type = (root["type"] as? kotlinx.serialization.json.JsonPrimitive)?.content
        if (type != TYPE) return ImportResult.Failed(ImportError.WRONG_TYPE)
        val version = (root["version"] as? kotlinx.serialization.json.JsonPrimitive)?.content?.toIntOrNull()
        if (version != VERSION) return ImportResult.Failed(ImportError.UNSUPPORTED_VERSION)
        val export =
            try {
                json.decodeFromJsonElement(ProviderExport.serializer(), root)
            } catch (e: SerializationException) {
                return ImportResult.Failed(ImportError.NOT_JSON)
            } catch (e: IllegalArgumentException) {
                return ImportResult.Failed(ImportError.NOT_JSON)
            }
        if (export.providers.isEmpty()) return ImportResult.Failed(ImportError.NO_PROVIDERS)
        // Never trust incoming secrets: drop any secret header values that slipped in.
        val clean = export.copy(
            providers = export.providers.map { p ->
                p.copy(headers = p.headers.map { if (it.secret) it.copy(value = null) else it })
            }
        )
        return ImportResult.Ok(clean, clean.providers.map(::preview))
    }

    /** [p] with its host and what the user should know before adding it. */
    fun preview(p: ExportedProvider): ImportPreview {
        val warnings = LinkedHashSet<ImportWarning>()
        var host: String? = null
        when (val check = UrlPolicy.check(p.baseUrl, allowInsecureHttp = false)) {
            is UrlCheck.Ok -> {
                host = check.host
                if (check.hostKind != HostKind.PUBLIC) warnings += ImportWarning.LAN_HOST
            }

            is UrlCheck.Rejected ->
                if (check.problem == UrlProblem.INSECURE_HTTP) {
                    warnings += ImportWarning.INSECURE_HTTP
                    host = runCatching { URI(p.baseUrl.trim()).host }.getOrNull()
                } else {
                    warnings += ImportWarning.INVALID_URL
                }
        }
        if (p.headers.any { it.secret }) warnings += ImportWarning.SECRET_HEADER_NEEDS_VALUE
        if (p.auth.scheme != AuthScheme.NONE) warnings += ImportWarning.NEEDS_KEY
        return ImportPreview(p, host, warnings)
    }

    /** `personalagent://import?v=1&data=<base64url(gzip(json))>` */
    fun toDeepLink(exportJson: String): String {
        val compact = json.parseToJsonElement(exportJson).toString()
        val bytes = ByteArrayOutputStream().also { out ->
            GZIPOutputStream(out).use { it.write(compact.toByteArray()) }
        }.toByteArray()
        return "$SCHEME://$HOST?v=$VERSION&data=" + Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
    }

    fun fromDeepLink(link: String): ImportResult {
        val uri =
            try {
                URI(link.trim())
            } catch (e: URISyntaxException) {
                return ImportResult.Failed(ImportError.BAD_LINK)
            }
        if (!uri.scheme.equals(SCHEME, ignoreCase = true) || !uri.host.equals(HOST, ignoreCase = true)) {
            return ImportResult.Failed(ImportError.BAD_LINK)
        }
        val params =
            uri.rawQuery
                ?.split('&')
                ?.mapNotNull { kv -> kv.split('=', limit = 2).takeIf { it.size == 2 }?.let { it[0] to it[1] } }
                ?.toMap()
                .orEmpty()
        if (params["v"] != VERSION.toString()) return ImportResult.Failed(ImportError.UNSUPPORTED_VERSION)
        val data = params["data"]?.takeIf { it.isNotEmpty() } ?: return ImportResult.Failed(ImportError.BAD_LINK)
        val compressed =
            try {
                Base64.getUrlDecoder().decode(data.trimEnd('='))
            } catch (e: IllegalArgumentException) {
                return ImportResult.Failed(ImportError.BAD_LINK)
            }
        val text = gunzipCapped(compressed) ?: return ImportResult.Failed(ImportError.TOO_LARGE)
        return parse(text)
    }

    /** Null when the payload is not gzip or inflates beyond [MAX_DECODED_BYTES] (zip-bomb guard). */
    private fun gunzipCapped(bytes: ByteArray): String? = try {
        GZIPInputStream(ByteArrayInputStream(bytes)).use { input ->
            val out = ByteArrayOutputStream()
            val buf = ByteArray(8 * 1024)
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                out.write(buf, 0, n)
                if (out.size() > MAX_DECODED_BYTES) return null
            }
            String(out.toByteArray(), Charsets.UTF_8)
        }
    } catch (e: IOException) {
        null
    }
}
