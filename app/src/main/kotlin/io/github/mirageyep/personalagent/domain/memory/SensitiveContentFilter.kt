package io.github.mirageyep.personalagent.domain.memory

/**
 * Keeps secrets out of long-term memory, whatever the model proposes: API keys and tokens, payment cards, IBANs and
 * passwords. It also hides them from the text that is sent for extraction.
 */
object SensitiveContentFilter {
    private val tokens =
        listOf(
            Regex("-----BEGIN [A-Z ]*PRIVATE KEY-----[\\s\\S]*?(-----END [A-Z ]*PRIVATE KEY-----|$)"),
            Regex("\\b(sk|pk|rk|key|xai|gsk|hf|pat|glpat|whsec)[-_][A-Za-z0-9_-]{12,}"),
            Regex("\\bgh[pousr]_[A-Za-z0-9]{20,}"),
            Regex("\\bgithub_pat_[A-Za-z0-9_]{20,}"),
            Regex("\\bxox[abeoprs]-[A-Za-z0-9-]{10,}"),
            Regex("\\bA(KIA|SIA)[A-Z0-9]{16}\\b"),
            Regex("\\bAIza[A-Za-z0-9_-]{30,}"),
            Regex("\\beyJ[A-Za-z0-9_-]{8,}\\.[A-Za-z0-9_-]{8,}(\\.[A-Za-z0-9_-]*)?"),
            // Long random strings: at least 32 characters with letters and digits mixed.
            Regex("\\b(?=[A-Za-z0-9+/_]*[0-9])(?=[A-Za-z0-9+/_]*[A-Za-z])[A-Za-z0-9+/_]{32,}={0,2}")
        )
    private val password =
        Regex(
            "\\b(password|passwd|passphrase|passcode|pwd|pin( code| number)?|cvv|cvc)\\b\\s*" +
                "(for\\s+[\\p{L}\\p{N}' -]{1,30}?\\s*)?(is|was|=|:|：)\\s*\\S+",
            RegexOption.IGNORE_CASE
        )
    private val passwordZh = Regex("(密码|口令|验证码|安全码)\\s*(是|为|：|:|=)\\s*\\S+")
    private val digits = Regex("(?<!\\d)(?<!\\d\\.)\\d(?:[ -]?\\d){12,18}(?!\\.?\\d)")
    private val iban = Regex("\\b[A-Z]{2}\\d{2}(?: ?[A-Z0-9]){11,30}\\b")

    fun isSensitive(text: String): Boolean = redact(text) != text

    fun redact(text: String, replacement: String = "[removed]"): String {
        var out = text
        for (pattern in tokens) out = pattern.replace(out, replacement)
        out = password.replace(out, replacement)
        out = passwordZh.replace(out, replacement)
        out = digits.replace(out) { if (isCard(it.value)) replacement else it.value }
        out = iban.replace(out) { m -> ibanLength(m.value)?.let { replacement + m.value.drop(it) } ?: m.value }
        return out
    }

    internal fun isCard(text: String): Boolean {
        val d = text.filter { it.isDigit() }
        if (d.length !in 13..19 || d.toSet().size < 2) return false
        val sum =
            d.reversed().mapIndexed { i, c ->
                val n = c - '0'
                if (i % 2 == 0) n else (n * 2).let { if (it > 9) it - 9 else it }
            }.sum()
        return sum % 10 == 0
    }

    /** Length of the valid IBAN at the start of [text] (the pattern may swallow a following word), or null. */
    private fun ibanLength(text: String): Int? = (text.length downTo 15).firstOrNull {
        text[it - 1] != ' ' &&
            isIban(text.take(it))
    }

    internal fun isIban(text: String): Boolean {
        val s = text.replace(" ", "")
        if (s.length !in 15..34) return false
        val remainder =
            (s.drop(4) + s.take(4)).fold(0) { acc, c ->
                val v = if (c.isDigit()) c - '0' else c - 'A' + 10
                (if (v > 9) acc * 100 + v else acc * 10 + v) % 97
            }
        return remainder == 1
    }
}
