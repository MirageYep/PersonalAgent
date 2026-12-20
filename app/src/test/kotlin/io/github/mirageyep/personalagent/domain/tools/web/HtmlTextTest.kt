package io.github.mirageyep.personalagent.domain.tools.web

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class HtmlTextTest {
    private fun text(html: String, url: String = "https://example.com/dir/page") = HtmlText.convert(html, url).text

    @Test
    fun `the title and the main content are kept, furniture and scripts are dropped`() {
        val page =
            HtmlText.convert(
                """
                <!DOCTYPE html><html><head><title>  Hello &amp; welcome </title><style>p{color:red}</style>
                <script>var x = "<p>not text</p>";</script></head>
                <body><nav><a href="/">Home</a></nav><!-- a comment -->
                <h1>Big news</h1><p>First <b>bold</b> paragraph.</p>
                <noscript>Enable JS</noscript><svg><title>icon</title></svg>
                <footer>Copyright</footer><form><input value="x">Search</form></body></html>
                """.trimIndent(),
                "https://example.com/"
            )
        assertThat(page.title).isEqualTo("Hello & welcome")
        assertThat(page.text).isEqualTo("# Big news\n\nFirst bold paragraph.")
    }

    @Test
    fun `main wins over article, and the longest article over body`() {
        assertThat(text("<body><p>Outside</p><main><p>Inside</p></main><nav>Menu</nav></body>")).isEqualTo("Inside")
        assertThat(text("<body><article>Short</article><article>The longer one</article><p>x</p></body>"))
            .isEqualTo("The longer one")
        // Inside main, navigation is content and is kept.
        assertThat(text("<main><nav>Steps</nav></main>")).isEqualTo("Steps")
    }

    @Test
    fun `headings, lists, tables, pre and line breaks keep their shape`() {
        val out =
            text(
                """
                <h2>Shopping</h2><ul><li>Milk<li>Eggs</ul><ol><li>One</li><li>Two</li></ol>
                <table><tr><th>Name</th><th>Age</th></tr><tr><td>Mia</td><td>7</td></tr></table>
                <pre>  a
                  b</pre><p>line<br>break</p><div>x</div><div>y</div>
                """.trimIndent()
            )
        assertThat(out)
            .isEqualTo(
                "## Shopping\n\n- Milk\n- Eggs\n\n- One\n- Two\n\nName | Age\nMia | 7\n\n  a\n  b\n\nline\nbreak\n\nx\ny"
            )
    }

    @Test
    fun `links become markdown with absolute addresses, images their description`() {
        val out =
            text(
                """<p>See <a href="/docs?x=1">the docs</a>, <a href="https://other.example/a">this</a>, """ +
                    """<a href="#top">top</a>, <a href="javascript:alert(1)">script</a> and """ +
                    """<a href="https://x.example/${"a".repeat(200)}">long</a>. <img src="c.png" alt=" A cat "></p>"""
            )
        assertThat(out)
            .isEqualTo(
                "See [the docs](https://example.com/docs?x=1), [this](https://other.example/a), top, script and " +
                    "long. [image: A cat]"
            )
        assertThat(
            text("""<base href="https://cdn.example/x/"><a href="y">rel</a>""")
        ).isEqualTo("[rel](https://cdn.example/x/y)")
    }

    @Test
    fun `entities are decoded and unknown ones stay`() {
        assertThat(text("<p>&lt;tag&gt; &quot;q&quot; &#39;s &#x4E2D;&#25991; caf&eacute; 5&nbsp;km &bogus; AT&T</p>"))
            .isEqualTo("<tag> \"q\" 's 中文 café 5 km &bogus; AT&T")
        assertThat(HtmlText.decodeEntities("&#0; &#xD800; &#1114112;")).isEqualTo("\uFFFD \uFFFD \uFFFD")
    }

    @Test
    fun `whitespace collapses, broken markup is forgiven, and Chinese text is kept`() {
        assertThat(text("<p>  many\n\n   spaces\there  </p>")).isEqualTo("many spaces here")
        assertThat(
            text("<div><p>unclosed <b>bold<i>both</p> after</div> <span>tail")
        ).isEqualTo("unclosed boldboth\n\nafter\ntail")
        assertThat(text("<p>番茄炒蛋：先炒蛋，再放番茄。</p><p>第二段</p>")).isEqualTo("番茄炒蛋：先炒蛋，再放番茄。\n\n第二段")
        assertThat(text("a < b and c > d")).isEqualTo("a < b and c > d")
        assertThat(text("")).isEmpty()
        assertThat(text("<p>a</p>" + "<br>".repeat(10) + "<p>b</p>")).isEqualTo("a\n\n\nb")
    }

    @Test
    fun `a two megabyte page converts quickly`() {
        val html = buildString {
            append("<html><body>")
            repeat(20_000) {
                append("<div class=\"row\"><p>Paragraph $it with <a href=\"/p$it\">a link</a>.</p></div>")
            }
            append("</body></html>")
        }
        assertThat(html.length).isGreaterThan(1_500_000)
        val started = System.nanoTime()
        val out = text(html)
        val ms = (System.nanoTime() - started) / 1_000_000
        assertThat(out).startsWith("Paragraph 0 with [a link](https://example.com/p0).")
        assertThat(ms).isLessThan(1_500)
    }
}
