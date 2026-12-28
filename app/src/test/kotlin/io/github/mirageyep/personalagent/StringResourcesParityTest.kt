package io.github.mirageyep.personalagent

import com.google.common.truth.Truth.assertWithMessage
import io.github.mirageyep.personalagent.domain.schedule.CheckIns
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Test
import org.w3c.dom.Element
import org.w3c.dom.NodeList

/** Decision D1: every translatable string must exist in both English and Simplified Chinese. */
class StringResourcesParityTest {
    private val res = File("src/main/res")

    private fun elements(dir: String, vararg tags: String): List<Element> {
        val files = File(res, dir).listFiles { f -> f.name.endsWith(".xml") }.orEmpty()
        val builder = DocumentBuilderFactory.newInstance().newDocumentBuilder()
        return files.flatMap { file ->
            val doc = builder.parse(file)
            tags.flatMap { tag -> doc.getElementsByTagName(tag).all() }
        }
    }

    private fun NodeList.all() = (0 until length).map { item(it) as Element }

    private fun translatableKeys(dir: String): Set<String> = elements(dir, "string", "plurals", "string-array")
        .filter { it.getAttribute("translatable") != "false" }
        .map { it.getAttribute("name") }
        .toSet()

    @Test
    fun `english and chinese have the same translatable keys`() {
        val en = translatableKeys("values")
        val zh = translatableKeys("values-zh-rCN")
        assertWithMessage("missing in values-zh-rCN").that(en - zh).isEmpty()
        assertWithMessage("missing in values (English)").that(zh - en).isEmpty()
    }

    @Test
    fun `lists have as many items in both languages`() {
        fun lists(dir: String) = elements(dir, "string-array")
            .associate { list ->
                list.getAttribute("name") to
                    list.getElementsByTagName("item").all().map { it.textContent }
            }
        val en = lists("values")
        val zh = lists("values-zh-rCN")
        assertWithMessage("items").that(zh.mapValues { it.value.size }).isEqualTo(en.mapValues { it.value.size })
        for (questions in listOf(en, zh).map { it.getValue("check_in_questions") }) {
            assertWithMessage("questions").that(questions.toSet()).hasSize(CheckIns.QUESTIONS)
        }
    }
}
