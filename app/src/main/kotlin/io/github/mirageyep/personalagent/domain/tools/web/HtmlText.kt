package io.github.mirageyep.personalagent.domain.tools.web

import java.net.URI

/** A page turned into plain text. */
data class HtmlPage(val title: String?, val text: String)

/**
 * HTML to readable text without a library (PLAN §9.3.4): a forgiving tokenizer and tree builder, then a renderer that
 * keeps headings, lists, tables, links and image descriptions. Scripts, styles and, when the whole body is used, page
 * furniture (navigation, sidebars, footers, forms) are dropped.
 */
object HtmlText {
    const val MAX_CHARS = 1_000_000
    private const val MAX_LINK_CHARS = 200

    private val VOID =
        setOf(
            "area", "base", "br", "col", "embed", "hr", "img", "input", "link", "meta", "param", "source", "track",
            "wbr"
        )

    /** Elements whose content is not markup; it is skipped (or, for title and textarea, kept as text). */
    private val RAW = setOf("script", "style", "xmp", "iframe", "noembed", "noframes", "noscript", "textarea", "title")
    private val DROPPED = setOf("script", "style", "noscript", "template", "svg", "canvas", "iframe", "object", "head")
    private val FURNITURE = setOf("nav", "aside", "footer", "form", "dialog")
    private val SPACED = setOf("p", "blockquote", "pre", "table", "ul", "ol", "dl", "figure")
    private val BLOCK =
        setOf(
            "div", "section", "article", "main", "header", "li", "tr", "figcaption", "dt", "dd", "address", "details",
            "summary", "fieldset", "center", "caption", "thead", "tbody", "tfoot", "hgroup", "menu", "body", "html"
        ) + SPACED
    private val CLOSES_P =
        setOf(
            "address", "article", "aside", "blockquote", "details", "dialog", "div", "dl", "fieldset", "figcaption",
            "figure", "footer", "form", "h1", "h2", "h3", "h4", "h5", "h6", "header", "hgroup", "hr", "main", "menu",
            "nav", "ol", "p", "pre", "section", "table", "ul", "li", "dd", "dt"
        )
    private val WHITESPACE = Regex("[\\s\\u00A0]+")

    private class Element(val name: String, val attrs: Map<String, String>) {
        val children = ArrayList<Any>(4)
    }

    fun convert(html: String, pageUrl: String): HtmlPage {
        val builder = TreeBuilder(html)
        val document = builder.build()
        val base = findFirst(document, "base")?.attrs?.get("href")?.let { resolve(pageUrl, it) } ?: pageUrl
        val main = findFirst(document, "main")
        val article = if (main == null) longestArticle(document) else null
        val root = main ?: article ?: findFirst(document, "body") ?: document
        val writer = Writer(MAX_CHARS)
        render(root, writer, Context(base, inPre = false, dropFurniture = main == null && article == null))
        return HtmlPage(builder.title, tidy(writer.text()))
    }

    private fun tidy(text: String): String = text.lines().joinToString("\n") { it.trimEnd() }
        .replace(Regex("\n{4,}"), "\n\n\n").trim()

    // ---- Tree ----

    private class TreeBuilder(private val html: String) {
        var title: String? = null
        private val document = Element("#document", emptyMap())
        private val stack = arrayListOf(document)

        fun build(): Element {
            var i = 0
            val n = html.length
            while (i < n) {
                val lt = html.indexOf('<', i)
                if (lt < 0) {
                    text(html.substring(i))
                    break
                }
                if (lt > i) text(html.substring(i, lt))
                i = when {
                    html.startsWith("<!--", lt) -> html.indexOf("-->", lt + 4).let { if (it < 0) n else it + 3 }

                    html.startsWith("<!", lt) || html.startsWith("<?", lt) ->
                        html.indexOf('>', lt).let { if (it < 0) n else it + 1 }

                    lt + 1 < n && html[lt + 1] == '/' -> endTag(lt + 2)

                    lt + 1 < n && html[lt + 1].isLetter() -> startTag(lt + 1)

                    else -> {
                        text("<")
                        lt + 1
                    }
                }
            }
            return document
        }

        private fun text(raw: String) {
            if (raw.isNotEmpty()) stack.last().children.add(decodeEntities(raw))
        }

        private fun endTag(from: Int): Int {
            var j = from
            while (j < html.length && (html[j].isLetterOrDigit() || html[j] == '-')) j++
            val name = html.substring(from, j).lowercase()
            val close = html.indexOf('>', j)
            if (name.isNotEmpty()) pop(name)
            return if (close < 0) html.length else close + 1
        }

        private fun startTag(from: Int): Int {
            var j = from
            while (j < html.length && (html[j].isLetterOrDigit() || html[j] == '-' || html[j] == ':')) j++
            val name = html.substring(from, j).lowercase()
            val attrs = HashMap<String, String>(2)
            var selfClosing = false
            // Attributes, honoring quotes.
            while (j < html.length) {
                val c = html[j]
                when {
                    c == '>' -> {
                        j++
                        break
                    }

                    c == '/' && j + 1 < html.length && html[j + 1] == '>' -> {
                        selfClosing = true
                        j += 2
                        break
                    }

                    c.isWhitespace() || c == '/' -> j++

                    else -> {
                        val nameStart = j
                        while (j < html.length && !html[j].isWhitespace() && html[j] != '=' && html[j] != '>' &&
                            html[j] != '/'
                        ) {
                            j++
                        }
                        val attr = html.substring(nameStart, j).lowercase()
                        while (j < html.length && html[j].isWhitespace()) j++
                        var value = ""
                        if (j < html.length && html[j] == '=') {
                            j++
                            while (j < html.length && html[j].isWhitespace()) j++
                            if (j < html.length && (html[j] == '"' || html[j] == '\'')) {
                                val quote = html[j]
                                val end = html.indexOf(quote, j + 1).let { if (it < 0) html.length else it }
                                value = html.substring(j + 1, end)
                                j = minOf(end + 1, html.length)
                            } else {
                                val start = j
                                while (j < html.length && !html[j].isWhitespace() && html[j] != '>') j++
                                value = html.substring(start, j)
                            }
                        }
                        if (attr == "href" || attr == "alt") attrs.putIfAbsent(attr, decodeEntities(value))
                    }
                }
            }
            open(name, attrs, selfClosing)
            if (name in RAW && !selfClosing) {
                val end = indexOfClosing(name, j)
                val content = html.substring(j, end.coerceAtMost(html.length))
                when (name) {
                    "title" -> if (title == null) title = collapse(decodeEntities(content)).trim().ifEmpty { null }
                    "textarea" -> text(content)
                }
                pop(name)
                if (end >= html.length) return html.length
                val close = html.indexOf('>', end)
                return if (close < 0) html.length else close + 1
            }
            return j
        }

        private fun indexOfClosing(name: String, from: Int): Int {
            var k = from
            while (true) {
                val at = html.indexOf("</", k)
                if (at < 0) return html.length
                if (html.regionMatches(at + 2, name, 0, name.length, ignoreCase = true)) return at
                k = at + 2
            }
        }

        private fun open(name: String, attrs: Map<String, String>, selfClosing: Boolean) {
            closeImplied(name)
            val el = Element(name, attrs)
            stack.last().children.add(el)
            if (!selfClosing && name !in VOID) stack.add(el)
        }

        private fun closeImplied(name: String) {
            if (name in CLOSES_P) closeIfOpen("p", setOf("table", "td", "th", "button", "object"))
            when (name) {
                "li" -> closeIfOpen("li", setOf("ul", "ol", "menu"))

                "dt", "dd" -> {
                    closeIfOpen("dt", setOf("dl"))
                    closeIfOpen("dd", setOf("dl"))
                }

                "td", "th" -> {
                    closeIfOpen("td", setOf("tr", "table"))
                    closeIfOpen("th", setOf("tr", "table"))
                }

                "tr" -> {
                    closeIfOpen("td", setOf("table"))
                    closeIfOpen("th", setOf("table"))
                    closeIfOpen("tr", setOf("table"))
                }

                "option" -> closeIfOpen("option", setOf("select"))
            }
        }

        private fun closeIfOpen(name: String, stopAt: Set<String>) {
            for (k in stack.indices.reversed()) {
                if (k == 0) return
                val open = stack[k].name
                if (open == name) {
                    while (stack.size > k) stack.removeAt(stack.lastIndex)
                    return
                }
                if (open in stopAt) return
            }
        }

        private fun pop(name: String) {
            for (k in stack.indices.reversed()) {
                if (k == 0) return
                if (stack[k].name == name) {
                    while (stack.size > k) stack.removeAt(stack.lastIndex)
                    return
                }
            }
        }
    }

    private fun findFirst(el: Element, name: String): Element? {
        for (child in el.children) {
            if (child !is Element) continue
            if (child.name == name) return child
            findFirst(child, name)?.let { return it }
        }
        return null
    }

    private fun longestArticle(document: Element): Element? {
        var best: Element? = null
        var bestLength = 0
        fun visit(el: Element) {
            for (child in el.children) {
                if (child !is Element || child.name in DROPPED) continue
                if (child.name == "article") {
                    val length = textLength(child)
                    if (best == null || length > bestLength) {
                        best = child
                        bestLength = length
                    }
                }
                visit(child)
            }
        }
        visit(document)
        return best
    }

    private fun textLength(el: Element): Int = el.children.sumOf { c ->
        when (c) {
            is String -> c.length
            is Element -> if (c.name in DROPPED) 0 else textLength(c)
            else -> 0
        }
    }

    // ---- Rendering ----

    private data class Context(val base: String, val inPre: Boolean, val dropFurniture: Boolean)

    private fun render(el: Element, w: Writer, ctx: Context) {
        for (child in el.children) {
            when (child) {
                is String -> if (ctx.inPre) w.raw(child) else w.inline(child)
                is Element -> renderElement(child, w, ctx)
            }
            if (w.full) return
        }
    }

    private fun renderElement(el: Element, w: Writer, ctx: Context) {
        val name = el.name
        if (name in DROPPED || (ctx.dropFurniture && name in FURNITURE)) return
        val heading = if (name.length == 2 && name[0] == 'h' && name[1] in '1'..'6') name[1] - '0' else 0
        when {
            name == "br" -> w.newline()

            name == "hr" -> w.lineBreak(1)

            name == "img" -> el.attrs["alt"]?.let { collapse(it).trim() }?.takeIf { it.isNotEmpty() }
                ?.let { w.word("[image: $it]") }

            heading > 0 -> {
                w.lineBreak(2)
                w.prefix("#".repeat(heading) + " ")
                render(el, w, ctx)
                w.prefix(null)
                w.lineBreak(2)
            }

            name == "li" -> {
                w.lineBreak(1)
                w.prefix("- ")
                render(el, w, ctx)
                w.prefix(null)
                w.lineBreak(1)
            }

            name == "tr" -> {
                w.lineBreak(1)
                var cells = 0
                for (child in el.children) {
                    if (child is Element && (child.name == "td" || child.name == "th")) {
                        if (cells++ > 0) w.word(" | ", spaced = false)
                        render(child, w, ctx)
                    } else if (child is Element) {
                        renderElement(child, w, ctx)
                    }
                }
                w.lineBreak(1)
            }

            name == "a" -> link(el, w, ctx)

            name == "pre" -> {
                w.lineBreak(2)
                render(el, w, ctx.copy(inPre = true))
                w.lineBreak(2)
            }

            name in BLOCK -> {
                val breaks = if (name in SPACED) 2 else 1
                w.lineBreak(breaks)
                render(el, w, ctx)
                w.lineBreak(breaks)
            }

            else -> render(el, w, ctx)
        }
    }

    private fun link(el: Element, w: Writer, ctx: Context) {
        val inner = Writer(MAX_LINK_TEXT)
        render(el, inner, ctx.copy(inPre = false))
        val text = collapse(inner.text()).trim()
        if (text.isEmpty()) return
        val href = el.attrs["href"]?.trim()
        val url = href?.takeIf { it.isNotEmpty() && !it.startsWith("#") }?.let { resolve(ctx.base, it) }
            ?.takeIf { (it.startsWith("http://") || it.startsWith("https://")) && it.length <= MAX_LINK_CHARS }
        w.word(if (url != null) "[$text]($url)" else text)
    }

    private const val MAX_LINK_TEXT = 1_000

    private fun resolve(base: String, href: String): String? = try {
        URI(base).resolve(URI(href.replace(" ", "%20"))).toString()
    } catch (e: IllegalArgumentException) {
        null
    } catch (e: java.net.URISyntaxException) {
        null
    }

    internal fun collapse(text: String): String = WHITESPACE.replace(text, " ")

    /** Collects text with collapsed spaces, requested line breaks and line prefixes. */
    private class Writer(private val limit: Int) {
        private val sb = StringBuilder()
        private var breaks = 0
        private var space = false
        private var linePrefix: String? = null
        var full = false
            private set

        fun text(): String = sb.toString()

        fun lineBreak(n: Int) {
            if (sb.isNotEmpty()) breaks = maxOf(breaks, n)
            space = false
        }

        fun newline() {
            flushBreaks()
            sb.append('\n')
            space = false
        }

        /** Starts the next line with [p]; null drops a prefix that no text used. */
        fun prefix(p: String?) {
            linePrefix = p
        }

        fun inline(raw: String) {
            val text = collapse(raw)
            if (text.isBlank()) {
                if (text.isNotEmpty()) space = true
                return
            }
            if (text.startsWith(" ")) space = true
            word(text.trim())
            if (text.endsWith(" ")) space = true
        }

        fun word(text: String, spaced: Boolean = true) {
            if (full || text.isEmpty()) return
            val atLineStart = flushBreaks()
            linePrefix?.let {
                sb.append(it)
                linePrefix = null
            } ?: run {
                if (spaced && space && !atLineStart && sb.isNotEmpty()) sb.append(' ')
            }
            space = false
            sb.append(text)
            if (sb.length > limit) {
                sb.setLength(limit)
                full = true
            }
        }

        fun raw(text: String) {
            if (full || text.isEmpty()) return
            flushBreaks()
            linePrefix?.let {
                sb.append(it)
                linePrefix = null
            }
            space = false
            sb.append(text)
            if (sb.length > limit) {
                sb.setLength(limit)
                full = true
            }
        }

        /** Writes the requested breaks; true when the next text starts a line. */
        private fun flushBreaks(): Boolean {
            if (breaks > 0 && sb.isNotEmpty()) {
                var have = 0
                while (have < sb.length && sb[sb.length - 1 - have] == '\n') have++
                repeat(maxOf(0, breaks - have)) { sb.append('\n') }
            }
            breaks = 0
            return sb.isEmpty() || sb.last() == '\n'
        }
    }

    // ---- Entities ----

    fun decodeEntities(s: String): String {
        if ('&' !in s) return s
        val sb = StringBuilder(s.length)
        var i = 0
        while (i < s.length) {
            val c = s[i]
            if (c != '&') {
                sb.append(c)
                i++
                continue
            }
            val semi = s.indexOf(';', i + 1)
            val name = if (semi in (i + 2)..(i + 33)) s.substring(i + 1, semi) else null
            val decoded =
                when {
                    name == null -> null

                    name.startsWith("#x") || name.startsWith("#X") ->
                        name.substring(2).toIntOrNull(16)?.let(::codePoint)

                    name.startsWith("#") -> name.substring(1).toIntOrNull()?.let(::codePoint)

                    else -> NAMED[name]
                }
            if (decoded == null) {
                sb.append(c)
                i++
            } else {
                sb.append(decoded)
                i = semi + 1
            }
        }
        return sb.toString()
    }

    private fun codePoint(cp: Int): String =
        if (cp <= 0 || cp > 0x10FFFF || cp in 0xD800..0xDFFF) "\uFFFD" else String(Character.toChars(cp))

    private val NAMED: Map<String, String> =
        HashMap<String, String>().apply {
            val latin1 =
                listOf(
                    "nbsp iexcl cent pound curren yen brvbar sect uml copy ordf laquo not shy reg macr deg",
                    "plusmn sup2 sup3 acute micro para middot cedil sup1 ordm raquo frac14 frac12 frac34",
                    "iquest Agrave Aacute Acirc Atilde Auml Aring AElig Ccedil Egrave Eacute Ecirc Euml",
                    "Igrave Iacute Icirc Iuml ETH Ntilde Ograve Oacute Ocirc Otilde Ouml times Oslash",
                    "Ugrave Uacute Ucirc Uuml Yacute THORN szlig agrave aacute acirc atilde auml aring aelig",
                    "ccedil egrave eacute ecirc euml igrave iacute icirc iuml eth ntilde ograve oacute ocirc",
                    "otilde ouml divide oslash ugrave uacute ucirc uuml yacute thorn yuml"
                ).joinToString(" ").split(' ')
            latin1.forEachIndexed { i, n -> put(n, (160 + i).toChar().toString()) }
            put("nbsp", " ")
            put("shy", "")
            putAll(
                mapOf(
                    "amp" to "&", "lt" to "<", "gt" to ">", "quot" to "\"", "apos" to "'", "trade" to "\u2122",
                    "hellip" to "\u2026", "mdash" to "\u2014", "ndash" to "\u2013", "lsquo" to "\u2018",
                    "rsquo" to "\u2019", "ldquo" to "\u201C", "rdquo" to "\u201D", "sbquo" to "\u201A",
                    "bdquo" to "\u201E", "lsaquo" to "\u2039", "rsaquo" to "\u203A", "bull" to "\u2022",
                    "euro" to "\u20AC", "zwj" to "\u200D", "zwnj" to "\u200C", "ensp" to " ", "emsp" to " ",
                    "thinsp" to " ", "larr" to "\u2190", "rarr" to "\u2192", "uarr" to "\u2191", "darr" to "\u2193",
                    "harr" to "\u2194", "dagger" to "\u2020", "Dagger" to "\u2021", "permil" to "\u2030",
                    "prime" to "\u2032", "Prime" to "\u2033", "minus" to "\u2212", "le" to "\u2264", "ge" to "\u2265",
                    "ne" to "\u2260", "infin" to "\u221E", "asymp" to "\u2248", "check" to "\u2713"
                )
            )
        }
}
