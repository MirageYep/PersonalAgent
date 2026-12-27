package io.github.mirageyep.personalagent.domain.provider

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * Reads a TOML text, such as the `config.toml` in a CC Switch link, into the shape of JSON: its tables, names and
 * strings. Everything else (numbers, lists, lists of tables) is read over, because nothing that Cupcake takes from a
 * link is one of those. It accepts a little more than TOML allows, for example a table that is defined twice.
 */
internal class TomlStrings private constructor(private val text: String) {
    private var at = 0

    private class Table {
        /** Strings and tables. */
        val values = LinkedHashMap<String, Any>()

        fun child(name: String): Table = values[name] as? Table ?: Table().also { values[name] = it }

        fun toJson(): JsonObject =
            JsonObject(values.mapValues { (_, v) -> if (v is Table) v.toJson() else JsonPrimitive(v as String) })
    }

    private fun document(): JsonObject {
        val root = Table()
        var table = root
        while (true) {
            blank(lines = true)
            if (at == text.length) return root.toJson()
            if (text[at] == '[') table = header(root) else assignment(table, depth = 0)
            blank(lines = false)
            require(at == text.length || text[at] == '\n')
        }
    }

    /** `[a."b c"]`, or `[[a]]`, whose content leads nowhere. */
    private fun header(root: Table): Table {
        val list = text.startsWith("[[", at)
        val brackets = if (list) 2 else 1
        at += brackets
        val path = path()
        repeat(brackets) { expect(']') }
        return if (list) Table() else path.fold(root) { table, name -> table.child(name) }
    }

    private fun assignment(table: Table, depth: Int) {
        val path = path()
        expect('=')
        blank(lines = false)
        val value = value(depth) ?: return
        path.dropLast(1).fold(table) { t, name -> t.child(name) }.values[path.last()] = value
    }

    /** `a.b."c d"`, with the blanks around it. */
    private fun path(): List<String> {
        val names = ArrayList<String>()
        do {
            if (names.isNotEmpty()) at++
            require(names.size < MAX_DEPTH)
            blank(lines = false)
            names += if (peek() == '"' || peek() == '\'') string() else bare()
            blank(lines = false)
        } while (peek() == '.')
        return names
    }

    private fun bare(): String {
        val start = at
        while (at < text.length && (text[at].isLetterOrDigit() || text[at] == '_' || text[at] == '-')) at++
        require(at > start)
        return text.substring(start, at)
    }

    /** A string, a [Table], or null for anything else. */
    private fun value(depth: Int): Any? {
        require(depth < MAX_DEPTH)
        return when (peek()) {
            '"', '\'' -> string()

            '{' -> Table().also { table -> items('}') { assignment(table, depth + 1) } }

            '[' -> {
                items(']') { value(depth + 1) }
                null
            }

            else -> {
                val start = at
                while (at < text.length && text[at] !in ",]}#\n") at++
                require(at > start)
                null
            }
        }
    }

    /** What stands between two brackets, separated by commas. */
    private fun items(end: Char, item: () -> Unit) {
        at++
        blank(lines = true)
        while (peek() != end) {
            item()
            blank(lines = true)
            if (peek() == ',') at++ else require(peek() == end)
            blank(lines = true)
        }
        at++
    }

    private fun string(): String {
        val quote = text[at]
        val long = quote.toString().repeat(3)
        val end = if (text.startsWith(long, at)) long else quote.toString()
        at += end.length
        if (end == long && peek() == '\n') at++
        val out = StringBuilder()
        while (!text.startsWith(end, at)) {
            val c = peek()
            require(c != null && (c != '\n' || end == long))
            at++
            if (c == '\\' && quote == '"') escaped(out) else out.append(c)
        }
        at += end.length
        // Up to two quotes may stand right before the closing three.
        while (end == long && peek() == quote) {
            out.append(quote)
            at++
        }
        return out.toString()
    }

    private fun escaped(out: StringBuilder) {
        val c = peek()
        at++
        when (c) {
            '"', '\\' -> out.append(c)

            'n' -> out.append('\n')

            't' -> out.append('\t')

            'r' -> out.append('\r')

            'b' -> out.append('\b')

            'f' -> out.append('\u000C')

            'e' -> out.append('\u001B')

            'x' -> codePoint(out, digits = 2)

            'u' -> codePoint(out, digits = 4)

            'U' -> codePoint(out, digits = 8)

            // The end of a line in a long string: the string goes on at the next letter.
            ' ', '\t', '\n' -> while (peek()?.isWhitespace() == true) at++

            else -> throw IllegalArgumentException("no such escape")
        }
    }

    private fun codePoint(out: StringBuilder, digits: Int) {
        require(at + digits <= text.length)
        out.appendCodePoint(text.substring(at, at + digits).toInt(16))
        at += digits
    }

    private fun expect(c: Char) {
        require(peek() == c)
        at++
    }

    private fun peek(): Char? = text.getOrNull(at)

    /** Skips blanks and comments, and line breaks too when [lines]. */
    private fun blank(lines: Boolean) {
        while (at < text.length) {
            when (text[at]) {
                ' ', '\t' -> at++
                '\n' -> if (lines) at++ else return
                '#' -> while (at < text.length && text[at] != '\n') at++
                else -> return
            }
        }
    }

    companion object {
        /** Of tables in tables, and of names in a path. */
        private const val MAX_DEPTH = 20

        /** @throws IllegalArgumentException when [text] is not TOML */
        fun read(text: String): JsonObject = TomlStrings(text.replace("\r\n", "\n")).document()
    }
}
