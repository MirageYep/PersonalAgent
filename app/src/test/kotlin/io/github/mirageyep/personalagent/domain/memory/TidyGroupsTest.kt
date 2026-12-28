package io.github.mirageyep.personalagent.domain.memory

import com.google.common.truth.Truth.assertThat
import io.github.mirageyep.personalagent.testing.testMemory
import org.junit.Test

class TidyGroupsTest {
    private fun different(from: Int, to: Int) =
        (from..to).map { testMemory("m%03d".format(it), "number$it thing$it", at = it.toLong()) }

    @Test
    fun `all of them go out together while they fit`() {
        val sixty = different(1, 60)
        assertThat(TidyGroups.next(sixty, null, 60)).isEqualTo(TidyCall(sixty, 60))
        assertThat(TidyGroups.next(sixty.shuffled(), 59, 60)).isEqualTo(TidyCall(sixty, 60))
        assertThat(TidyGroups.next(sixty, 60, 60)).isNull()
        assertThat(TidyGroups.next(sixty.take(1), null, 60)).isNull()
        assertThat(TidyGroups.next(emptyList(), null, 60)).isNull()
        assertThat(TidyGroups.next(different(1, 61), null, 60)).isEqualTo(TidyCall(sixty, 60))
    }

    @Test
    fun `with more, what changed brings what looks similar`() {
        val all = different(1, 80) +
            testMemory("old", "User plays the violin in an orchestra", at = 0) +
            testMemory("far", "User repaired a violin case, a bicycle and two chairs", at = 0) +
            testMemory("new", "User sold the violin", at = 100)
        // One of two words is half of the shorter one.
        val call = TidyGroups.next(all, 80, 60)!!
        assertThat(call.memories.map { it.id }).containsExactly("far", "old", "new").inOrder()
        assertThat(call.until).isEqualTo(100)
    }

    @Test
    fun `Chinese is compared by pairs of characters`() {
        val all = different(1, 80) + testMemory("zh", "用户住在柏林", at = 0) + testMemory("zh2", "用户住在慕尼黑", at = 100)
        assertThat(TidyGroups.next(all, 80, 60)!!.memories.map { it.id }).containsExactly("zh", "zh2").inOrder()
    }

    @Test
    fun `a word that many have does not count, and at most five come along`() {
        val common = (1..80).map { testMemory("c%03d".format(it), "coffee thing$it", at = 0) }
        val new = testMemory("new", "coffee", at = 100)
        assertThat(TidyGroups.next(common + new, 50, 60)!!.memories).containsExactly(new)
        val violins = (1..7).map { testMemory("v$it", "violin thing$it", at = 0) }
        val call = TidyGroups.next(different(1, 80) + violins + testMemory("new", "violin", at = 100), 80, 60)!!
        assertThat(call.memories).hasSize(6)
    }

    @Test
    fun `memories with the same time are looked at twice rather than never`() {
        val same = different(1, 100).map { it.copy(updatedAt = if (it.updatedAt <= 50) 1 else 7) }
        val first = TidyGroups.next(same, null, 60)!!
        assertThat(first.memories).hasSize(60)
        assertThat(first.until).isEqualTo(6)
        assertThat(TidyGroups.next(same, first.until, 60)!!.until).isEqualTo(7)
    }

    @Test
    fun `vectors bring the nearest in meaning, also without a common word`() {
        val all = different(1, 80) + testMemory("berlin", "User lives in Berlin", at = 0) +
            testMemory("moved", "Moved to Munich", at = 100)
        val vectors = all.associate { it.id to floatArrayOf(0f, 1f) } +
            mapOf("moved" to floatArrayOf(1f, 0f), "berlin" to floatArrayOf(0.9f, 0.1f))
        val call = TidyGroups.next(all, 80, 60, vectors)!!
        assertThat(call.memories.map { it.id }).containsAtLeast("berlin", "moved")
        assertThat(call.memories).hasSize(4)
    }
}
