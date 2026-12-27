package io.github.mirageyep.personalagent.domain.provider

import io.github.mirageyep.personalagent.domain.model.CatalogModel
import io.github.mirageyep.personalagent.domain.model.ProviderPreset

/** Reads whatever the user brings to the import page: a link of ours or of CC Switch, or the contents of an export. */
object ImportReader {
    /** Nothing but an import link, so that it can be opened as one. */
    fun isLink(text: String): Boolean {
        val t = text.trim()
        return (t.hasScheme(TransferCodec.SCHEME) || t.hasScheme(CcSwitchLink.SCHEME)) && t.none { it.isWhitespace() }
    }

    /** What [text] would add. [presets] and [catalog] fill in what a CC Switch link leaves out. */
    fun read(text: String, presets: List<ProviderPreset>, catalog: List<CatalogModel>): ImportResult {
        val t = text.trim()
        return try {
            when {
                t.isEmpty() -> ImportResult.Failed(ImportError.EMPTY)
                t.hasScheme(TransferCodec.SCHEME) -> TransferCodec.fromDeepLink(t)
                t.hasScheme(CcSwitchLink.SCHEME) -> CcSwitchLink.read(t, presets, catalog)
                else -> TransferCodec.parse(t)
            }
        } catch (e: RuntimeException) {
            // Not logged: the message can quote the text, and with it a key.
            ImportResult.Failed(if (isLink(t)) ImportError.BAD_LINK else ImportError.NOT_JSON)
        }
    }

    private fun String.hasScheme(scheme: String) = startsWith("$scheme:", ignoreCase = true)
}
