package io.github.mirageyep.personalagent.domain.memory

import com.google.common.truth.Truth.assertThat
import io.github.mirageyep.personalagent.domain.llm.LlmPart
import io.github.mirageyep.personalagent.domain.model.MemoryType
import io.github.mirageyep.personalagent.domain.model.UserProfile
import io.github.mirageyep.personalagent.testing.ChatWorld
import io.github.mirageyep.personalagent.testing.testMemory
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import org.junit.Test

/** The memories as short texts by topic (PLAN §9.5.4). */
@OptIn(ExperimentalCoroutinesApi::class)
class LifeMapTest {
    private lateinit var w: ChatWorld

    private fun mapTest(block: suspend TestScope.() -> Unit) = runTest {
        testScheduler.advanceTimeBy(100_000)
        w = ChatWorld(this) { currentTime }
        w.profile.update { UserProfile(language = "English", timeZoneId = "UTC") }
        w.memories.saveMemory(testMemory("mia", "User's sister Mia lives in Lyon", MemoryType.PERSON, at = 1))
        w.memories.saveMemory(testMemory("job", "User is a nurse since 2019", at = 2))
        w.memories.saveMemory(testMemory("run", "User wants to run a marathon", MemoryType.GOAL, at = 3))
        block()
    }

    private fun sentence(topic: String, text: String, vararg ids: String) =
        """{"topic":"$topic","text":"$text","ids":[${ids.joinToString(",") { "\"$it\"" }}]}"""

    private fun answer(vararg sentences: String) {
        w.gateway.completion = sentences.joinToString(",", "{\"sentences\":[", "]}")
    }

    private val good
        get() =
            arrayOf(
                sentence("PLANS", "You want to run a marathon.", "k3"),
                sentence("PEOPLE", "Your sister Mia lives in Lyon.", "k1"),
                sentence("WORK", "You have been a nurse since 2019.", "k2")
            )

    private fun TestScope.write() {
        w.lifeMap.write()
        advanceUntilIdle()
    }

    private val view get() = LifeMap.view(w.lifePages.pages.value, w.memories.rows.value.values.toList())
    private val texts get() = view?.pages.orEmpty().flatMap { p -> p.sentences.map { it.text } }

    @Test
    fun `memories become sentences by topic`() = mapTest {
        assertThat(view).isNull()
        w.memories.saveMemory(testMemory("rule", "Answer briefly", MemoryType.INSTRUCTION))
        w.memories.saveMemory(testMemory("health", "User takes pills").copy(sensitive = true))
        answer(*good)
        write()
        assertThat(w.lifeMap.state.value).isEqualTo(LifeMapWriter.State.IDLE)
        assertThat(view!!.pages.map { it.topic })
            .containsExactly(LifeTopic.PEOPLE, LifeTopic.WORK, LifeTopic.PLANS).inOrder()
        assertThat(view!!.changed).isFalse()
        assertThat(view!!.createdAt).isEqualTo(100_000)

        val request = w.gateway.completed.single().second
        assertThat(request.system).contains("in English")
        assertThat((request.messages.single().parts.single() as LlmPart.Text).text).isEqualTo(
            """{"memories":[{"id":"k1","type":"PERSON","content":"User's sister Mia lives in Lyon"},""" +
                """{"id":"k2","type":"FACT","content":"User is a nurse since 2019"},""" +
                """{"id":"k3","type":"GOAL","content":"User wants to run a marathon"}]}"""
        )
    }

    @Test
    fun `sentences that cannot be right are left out`() = mapTest {
        answer(
            *good,
            sentence("WORK", "You have been a nurse for 7 years.", "k2"), // a number of its own
            sentence("HEALTH", "You are well.", "k2"),
            sentence("WORK", "You like it.", "k9"),
            sentence("WORK", "You like it."),
            sentence("PLACES", "See www.lyon.example.com for more.", "k1"),
            sentence("PLACES", "a".repeat(241), "k1")
        )
        write()
        assertThat(texts).hasSize(3)
    }

    @Test
    fun `after a failure the old map stays`() = mapTest {
        answer(*good)
        write()
        val before = w.lifePages.pages.value
        answer(good[0], good[1]) // too little
        write()
        assertThat(w.lifeMap.state.value).isEqualTo(LifeMapWriter.State.FAILED)
        w.gateway.completion = null
        write()
        assertThat(w.lifeMap.state.value).isEqualTo(LifeMapWriter.State.FAILED)
        w.gateway.onComplete = { delay(LifeMapWriter.LIMIT_MS * 2) }
        answer(*good)
        write()
        assertThat(w.lifeMap.state.value).isEqualTo(LifeMapWriter.State.FAILED)
        assertThat(w.lifePages.pages.value).isEqualTo(before)
    }

    @Test
    fun `a sentence hides once its memory is not what it was`() = mapTest {
        answer(*good)
        write()
        testScheduler.advanceTimeBy(1_000)
        w.manager.edit("mia", "User's sister Mia lives in Nantes", MemoryType.PERSON)
        assertThat(texts).containsExactly("You have been a nurse since 2019.", "You want to run a marathon.")
        assertThat(view!!.changed).isTrue()
        w.manager.setPinned("job", true) // says the same as before
        w.manager.setArchived("run", true)
        assertThat(texts).containsExactly("You have been a nurse since 2019.")
    }

    @Test
    fun `what changes while it is written does not get in`() = mapTest {
        for (i in 4..6) w.memories.saveMemory(testMemory("m$i", "User likes tea number $i", at = i.toLong()))
        answer(*good, *(4..6).map { sentence("EVERYDAY", "You like tea number $it.", "k$it") }.toTypedArray())
        w.gateway.onComplete = {
            w.memories.deleteMemory("mia")
            w.memories.saveMemory(testMemory("job", "User is a teacher", at = currentTime))
        }
        write()
        assertThat(w.lifePages.pages.value.flatMap { p -> p.sentences.flatMap { it.ids } })
            .containsExactly("run", "m4", "m5", "m6")

        val before = w.lifePages.pages.value
        w.gateway.onComplete = { w.manager.forgetEverything() }
        write()
        assertThat(w.lifePages.pages.value).isEqualTo(before) // the database deletes it with the memories
        assertThat(texts).isEmpty()
    }

    @Test
    fun `by itself it is written again only when it is on, there is one and it is out of date`() = mapTest {
        answer(*good)
        suspend fun calls(): Int {
            w.gateway.completed.clear()
            w.lifeMap.afterTidying()
            return w.gateway.completed.size
        }
        w.settings.update { it.copy(memoryTidy = true, lifeMapAuto = true) }
        assertThat(calls()).isEqualTo(0) // there is none
        write()
        assertThat(calls()).isEqualTo(0) // nothing changed
        testScheduler.advanceTimeBy(1_000)
        w.memories.saveMemory(testMemory("new", "User has a cat", at = currentTime))
        w.settings.update { it.copy(lifeMapAuto = false) }
        assertThat(calls()).isEqualTo(0)
        w.settings.update { it.copy(lifeMapAuto = true) }
        w.gateway.completion = null
        assertThat(calls()).isEqualTo(1)
        assertThat(w.lifeMap.state.value).isEqualTo(LifeMapWriter.State.IDLE) // nobody asked, so nothing is said
        answer(*good)
        assertThat(calls()).isEqualTo(1)
        assertThat(view!!.changed).isFalse()
    }

    @Test
    fun `the most important memories go first when not all fit`() {
        val many = (1..250).map { testMemory("m$it", "User likes tea number $it", importance = 2, at = it.toLong()) }
        val all = many + testMemory("top", "User has twins", importance = 5, at = 0)
        val chosen = LifeMap.chosen(all, now = 1_000, maxTokens = Int.MAX_VALUE)
        assertThat(chosen).hasSize(LifeMap.MAX_MEMORIES)
        assertThat(chosen.first().id).isEqualTo("top")
        assertThat(chosen.map { it.updatedAt }).isInOrder()
        assertThat(LifeMap.chosen(all, now = 1_000, maxTokens = 100).size).isIn(1..5)
    }
}
