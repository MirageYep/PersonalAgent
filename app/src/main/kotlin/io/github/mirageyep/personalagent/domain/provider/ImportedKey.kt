package io.github.mirageyep.personalagent.domain.provider

/**
 * An API key that came with a link. It travels apart from the provider and is neither serializable nor a data class, so
 * that it cannot end up in a saved state, an export or a log line.
 */
class ImportedKey(private val value: String) {
    /** The last four characters to recognize it by, or none if the key is so short that they would give much away. */
    val last4: String get() = if (value.length < MIN_LENGTH_FOR_LAST4) "" else value.takeLast(4)

    fun reveal(): String = value

    override fun toString() = "ImportedKey(…)"

    private companion object {
        const val MIN_LENGTH_FOR_LAST4 = 12
    }
}
