package io.github.mirageyep.personalagent.domain.tools

/** The replacement behind `edit_file`. Pure, so the preview is exactly what is written. */
object TextEdit {
    sealed interface Result {
        data class Ok(val text: String, val count: Int) : Result

        /** [message] is for the model, without the "Error: " prefix. */
        data class Failed(val message: String) : Result
    }

    fun apply(content: String, oldText: String, newText: String, replaceAll: Boolean): Result {
        if (oldText.isEmpty()) return Result.Failed("old_text is empty. Use write_file to create a file.")
        if (oldText == newText) return Result.Failed("old_text and new_text are the same, so nothing would change.")
        var old = oldText
        var new = newText
        var count = occurrences(content, old)
        // Models write "\n"; a Windows-style file has "\r\n".
        if (count == 0 && "\r\n" in content && '\n' in old && '\r' !in old) {
            old = old.replace("\n", "\r\n")
            new = new.replace("\r\n", "\n").replace("\n", "\r\n")
            count = occurrences(content, old)
        }
        return when {
            count == 0 -> Result.Failed(
                "old_text was not found in the file. Read the file again and copy the text exactly, " +
                    "without the line-number prefixes."
            )

            count > 1 && !replaceAll -> Result.Failed(
                "old_text was found $count times. Add more surrounding lines to make it unique, or set replace_all."
            )

            replaceAll -> Result.Ok(content.replace(old, new), count)

            else -> Result.Ok(content.replaceFirst(old, new), 1)
        }
    }

    private fun occurrences(text: String, part: String): Int {
        var count = 0
        var from = 0
        while (true) {
            val at = text.indexOf(part, from)
            if (at < 0) return count
            count++
            from = at + part.length
        }
    }
}
