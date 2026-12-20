package io.github.mirageyep.personalagent.domain.tools.web

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class WebTextTest {
    @Test
    fun `content types are classified, and missing or generic ones are sniffed`() {
        assertThat(WebText.kindOf("text/html; charset=UTF-8")).isEqualTo(ContentKind.HTML)
        assertThat(WebText.kindOf("application/xhtml+xml")).isEqualTo(ContentKind.HTML)
        for (t in listOf(
            "text/plain",
            "text/csv",
            "application/json",
            "application/ld+json",
            "application/xml",
            "application/rss+xml",
            "application/x-ndjson"
        )) {
            assertThat(WebText.kindOf(t)).isEqualTo(ContentKind.TEXT)
        }
        assertThat(WebText.kindOf("application/pdf")).isEqualTo(ContentKind.PDF)
        assertThat(WebText.kindOf("image/png")).isEqualTo(ContentKind.BINARY)
        assertThat(WebText.kindOf(null)).isNull()
        assertThat(WebText.kindOf("application/octet-stream")).isNull()

        assertThat(WebText.sniff("%PDF-1.7 ...".toByteArray())).isEqualTo(ContentKind.PDF)
        assertThat(WebText.sniff("\n  <!DOCTYPE html><html>".toByteArray())).isEqualTo(ContentKind.HTML)
        assertThat(WebText.sniff("{\"a\":1}".toByteArray())).isEqualTo(ContentKind.TEXT)
        assertThat(
            WebText.sniff(byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0, 0, 0, 13))
        ).isEqualTo(ContentKind.BINARY)
        assertThat(WebText.mediaType("Text/HTML; charset=gbk")).isEqualTo("text/html")
    }

    @Test
    fun `the charset comes from the BOM, the header, the page, valid UTF-8, then the app language`() {
        val chinese = "中文网页"
        val gbk = chinese.toByteArray(charset("GB18030"))
        fun html(meta: String) = "<html><head>$meta</head><body>".toByteArray() + gbk

        assertThat(
            WebText.decode(
                byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()) + "é".toByteArray(),
                "text/html; charset=gbk",
                ContentKind.HTML,
                false
            )
        )
            .isEqualTo("é")
        assertThat(WebText.decode(gbk, "text/plain; charset=GBK", ContentKind.TEXT, false)).isEqualTo(chinese)
        assertThat(
            WebText.decode(html("<meta charset=\"gb2312\">"), "text/html", ContentKind.HTML, false)
        ).endsWith(chinese)
        assertThat(
            WebText.decode(
                html("<meta http-equiv=\"Content-Type\" content=\"text/html; charset=GBK\">"),
                null,
                ContentKind.HTML,
                false
            )
        ).endsWith(chinese)
        assertThat(
            WebText.decode(
                "<?xml version=\"1.0\" encoding=\"GBK\"?><a>".toByteArray() + gbk,
                null,
                ContentKind.TEXT,
                false
            )
        )
            .endsWith(chinese)
        assertThat(WebText.decode("naïve".toByteArray(), "text/plain", ContentKind.TEXT, false)).isEqualTo("naïve")
        // Not UTF-8 and nothing declared: the app language decides.
        assertThat(WebText.decode(gbk, null, ContentKind.TEXT, chinese = true)).isEqualTo(chinese)
        assertThat(WebText.decode(byteArrayOf(0xE9.toByte()), null, ContentKind.TEXT, chinese = false)).isEqualTo("é")
        // A page cut inside a character is still UTF-8.
        val cut = "héllo 中".toByteArray().let { it.copyOf(it.size - 1) }
        assertThat(WebText.decode(cut, null, ContentKind.TEXT, false, truncated = true)).isEqualTo("héllo ")
    }

    @Test
    fun `charset labels map as browsers map them`() {
        for (l in listOf(
            "gb2312",
            "GBK",
            "x-gbk",
            "chinese"
        )) {
            assertThat(WebText.charsetFor(l).name()).isEqualTo("GB18030")
        }
        for (l in listOf("latin1", "ISO-8859-1", "ascii", "us-ascii")) {
            assertThat(WebText.charsetFor(l).name()).isEqualTo("windows-1252")
        }
        assertThat(WebText.charsetFor("no-such-charset").name()).isEqualTo("UTF-8")
        assertThat(WebText.charsetParam("text/html; Charset=\"Shift_JIS\"")).isEqualTo("Shift_JIS")
    }
}
