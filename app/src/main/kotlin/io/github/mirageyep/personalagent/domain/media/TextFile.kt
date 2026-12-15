package io.github.mirageyep.personalagent.domain.media

/** A text file attached to a message. Its contents travel with the message, as text. */
data class TextFile(val name: String, val mimeType: String, val text: String)

/** Reads a file the user picked, as text. */
interface TextFileReader {
    sealed interface Result {
        data class Ok(val file: TextFile) : Result

        /** Larger than [TextFiles.MAX_BYTES]. */
        data class TooLarge(val name: String) : Result

        /** Not text: an image, an archive, a PDF and so on. */
        data class NotText(val name: String) : Result

        /** Gone, or the permission to read it was lost. */
        data object Unreadable : Result
    }

    suspend fun read(uri: String): Result
}

object TextFiles {
    /** A file this size is about 50,000 tokens. */
    const val MAX_BYTES = 200 * 1024
    const val MAX_FILES = 5

    /** Written as an escape: lint refuses the character itself in a source file. */
    private const val BYTE_ORDER_MARK = "\uFEFF"

    /** Reads at most [limit] bytes (Android 12 has no `readNBytes`). */
    fun readAtMost(input: java.io.InputStream, limit: Int): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(8 * 1024)
        while (out.size() < limit) {
            val read = input.read(buffer, 0, minOf(buffer.size, limit - out.size()))
            if (read < 0) break
            out.write(buffer, 0, read)
        }
        return out.toByteArray()
    }

    /** Decodes [bytes] as UTF-8 text, or returns null when they are not text. */
    fun decode(bytes: ByteArray): String? {
        if (bytes.any { it == 0.toByte() }) return null
        val decoder =
            Charsets.UTF_8.newDecoder()
                .onMalformedInput(java.nio.charset.CodingErrorAction.REPORT)
                .onUnmappableCharacter(java.nio.charset.CodingErrorAction.REPORT)
        val text =
            try {
                decoder.decode(java.nio.ByteBuffer.wrap(bytes)).toString()
            } catch (e: java.nio.charset.CharacterCodingException) {
                return null
            }
        return text.removePrefix(BYTE_ORDER_MARK)
    }
}
