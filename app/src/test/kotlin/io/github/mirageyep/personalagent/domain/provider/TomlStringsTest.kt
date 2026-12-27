package io.github.mirageyep.personalagent.domain.provider

import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import kotlinx.serialization.json.Json
import org.junit.Assert.assertThrows
import org.junit.Test

class TomlStringsTest {
    private fun assertReads(toml: String, json: String) =
        assertWithMessage(toml).that(TomlStrings.read(toml)).isEqualTo(Json.parseToJsonElement(json))

    @Test
    fun `tables, names and strings`() {
        assertReads("", "{}")
        assertReads("a = \"1\"\nb='2'", """{"a":"1","b":"2"}""")
        assertReads("  a=\"1\"  # why\r\n\r\n# \"b\" = 2\r\n[t]\r\nc = '3'", """{"a":"1","t":{"c":"3"}}""")
        assertReads(
            "[a.b]\nc='1'\n[a]\nd='2'\n[ a . \"x.y\" ]\ne='3'",
            """{"a":{"b":{"c":"1"},"d":"2","x.y":{"e":"3"}}}"""
        )
        assertReads("a.b.\"c d\" = '1'\na.e = '2'\n1-_x = '3'", """{"a":{"b":{"c d":"1"},"e":"2"},"1-_x":"3"}""")
        assertReads("[t]", """{"t":{}}""")
    }

    @Test
    fun `every kind of string`() {
        assertReads(
            """a = "q\" b\\ n\n t\t r\r \b\f\e \x41 \u4e2d \U0001F9C1"""",
            """{"a":"q\" b\\ n\n t\t r\r \b\f\u001b A 中 🧁"}"""
        )
        assertReads("a = 'C:\\path \"x\" # no comment'", """{"a":"C:\\path \"x\" # no comment"}""")
        assertReads("a = \"\"\nb = ''\nc = \"\"\"\"\"\"", """{"a":"","b":"","c":""}""")
        assertReads("a = \"\"\"\nline \"one\"\nline two\"\"\"", """{"a":"line \"one\"\nline two"}""")
        assertReads("a = \"\"\"one \\\n\n   two\"\"\"", """{"a":"one two"}""")
        assertReads("a = '''\nraw \\n 'x'\n'''\nb = '1'", """{"a":"raw \\n 'x'\n","b":"1"}""")
        assertReads("a = \"\"\"\"two\"\"\"\"\"", """{"a":"\"two\"\""}""")
    }

    @Test
    fun `everything else is read over`() {
        assertReads(
            """
            n = 272_000
            f = -1.5e3
            t = true
            d = 2026-12-27 10:00:00Z
            s = "kept"
            l = ["a", 'b', [1, 2], { x = "y" }]   # not kept
            many = [
              "one",  # with a comment ]
              "two",
            ]
            i = { a = "1", b.c = '2', n = 3, l = ["x"], e = {}, }
            [[list]]
            name = "lost"
            [after]
            name = "kept"
            """.trimIndent(),
            """{"s":"kept","i":{"a":"1","b":{"c":"2"},"e":{}},"after":{"name":"kept"}}"""
        )
    }

    @Test
    fun `what is not TOML`() {
        val broken =
            listOf(
                "a", "a =", "a = \n", "= 1", "a = \"open", "a = 'open\n'", "a = \"\"\"open\"\"", "a = \"\\q\"",
                "a = \"\\u12\"", "a = \"\\uzzzz\"", "a = \"\\UFFFFFFFF\"", "a = '1' b = '2'", "a = '1' '2'", "[a",
                "[a]b = 1", "[[a]", "[]", "[a.]", "a. = 1", "a = [1", "a = ['1' '2']", "a = { b = 1", "a = { b }",
                "{\"a\": 1}", "\u0000"
            )
        for (text in broken) {
            assertThrows(text, IllegalArgumentException::class.java) { TomlStrings.read(text) }
        }
    }

    @Test
    fun `no depth ends the app`() {
        for (text in listOf(
            "a = " + "[".repeat(50_000),
            "a = " + "{a=".repeat(20_000),
            "[a" + ".a".repeat(30_000) + "]"
        )) {
            assertThrows(IllegalArgumentException::class.java) { TomlStrings.read(text) }
        }
        assertThat(TomlStrings.read("[a" + ".a".repeat(19) + "]")).isNotEmpty()
    }

    @Test
    fun `an error never quotes the text`() {
        val e = assertThrows(IllegalArgumentException::class.java) { TomlStrings.read("api_key = \"sk-test-toml") }
        assertThat(e.toString()).doesNotContain("sk-test")
    }
}
