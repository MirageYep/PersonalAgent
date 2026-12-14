package io.github.mirageyep.personalagent

import com.google.common.truth.Truth.assertWithMessage
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Test
import org.w3c.dom.Element

/** Decision D1: every translatable string must exist in both English and Simplified Chinese. */
class StringResourcesParityTest {
    private val res = File("src/main/res")

    private fun translatableKeys(dir: String): Set<String> {
        val files = File(res, dir).listFiles { f -> f.name.endsWith(".xml") }.orEmpty()
        val builder = DocumentBuilderFactory.newInstance().newDocumentBuilder()
        return files.flatMap { file ->
            val doc = builder.parse(file)
            listOf("string", "plurals", "string-array").flatMap { tag ->
                val nodes = doc.getElementsByTagName(tag)
                (0 until nodes.length).map { nodes.item(it) as Element }
            }
        }.filter { it.getAttribute("translatable") != "false" }
            .map { it.getAttribute("name") }
            .toSet()
    }

    @Test
    fun `english and chinese have the same translatable keys`() {
        val en = translatableKeys("values")
        val zh = translatableKeys("values-zh-rCN")
        assertWithMessage("missing in values-zh-rCN").that(en - zh).isEmpty()
        assertWithMessage("missing in values (English)").that(zh - en).isEmpty()
    }
}
