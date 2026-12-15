package io.github.mirageyep.personalagent.domain.tools.shell

import kotlin.io.encoding.Base64

/**
 * The wrapper's output: a header `CUPCAKE1 status=<ok|error|binary> key=value …`, then base64 payload lines. Header
 * values are numbers, hashes or names, never free text.
 */
data class ShellEnvelope(val status: String, val values: Map<String, String>, val payloads: List<ByteArray>) {
    val ok: Boolean get() = status == "ok"
    val code: String? get() = values["code"]

    fun int(key: String): Int? = values[key]?.toIntOrNull()

    fun long(key: String): Long? = values[key]?.toLongOrNull()

    /** Payload [index] as UTF-8; bad bytes become U+FFFD. */
    fun text(index: Int): String = payloads.getOrNull(index)?.decodeToString().orEmpty()

    companion object {
        private const val MAGIC = "CUPCAKE1"

        /** Null when the output is not from the wrapper (it failed before writing its header). */
        fun parse(stdout: String): ShellEnvelope? {
            val lines = stdout.split('\n')
            val header = lines.firstOrNull()?.trimEnd('\r') ?: return null
            val fields = header.split(' ').filter { it.isNotEmpty() }
            if (fields.firstOrNull() != MAGIC) return null
            val values = fields.drop(1).mapNotNull { f ->
                val eq = f.indexOf('=')
                if (eq <= 0) null else f.substring(0, eq) to f.substring(eq + 1)
            }.toMap()
            val status = values["status"] ?: return null
            // An empty line is an empty payload; only the final line break ends nothing.
            val body = lines.drop(1).let { if (it.lastOrNull() == "") it.dropLast(1) else it }
            val payloads = body.map { line ->
                try {
                    Base64.decode(line.trim())
                } catch (e: IllegalArgumentException) {
                    return null
                }
            }
            return ShellEnvelope(status, values - "status", payloads)
        }
    }
}
