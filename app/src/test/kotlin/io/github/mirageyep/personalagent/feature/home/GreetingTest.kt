package io.github.mirageyep.personalagent.feature.home

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class GreetingTest {
    @Test
    fun `greeting boundaries`() {
        assertThat((0..23).map { greetingFor(it) }).containsExactlyElementsIn(
            List(5) { Greeting.Night } +
                List(7) { Greeting.Morning } +
                List(5) { Greeting.Afternoon } +
                List(5) { Greeting.Evening } +
                List(2) { Greeting.Night }
        ).inOrder()
    }
}
