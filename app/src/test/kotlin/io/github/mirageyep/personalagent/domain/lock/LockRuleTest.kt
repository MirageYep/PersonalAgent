package io.github.mirageyep.personalagent.domain.lock

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class LockRuleTest {
    @Test
    fun `it closes when the time is over, and not before`() {
        for (minutes in LockRule.AFTER_MINUTES) {
            val end = 5_000 + minutes * 60_000L
            assertThat(LockRule.locks(5_000, end, minutes)).isTrue()
            assertThat(LockRule.locks(5_000, end - 1, minutes)).isFalse()
        }
    }
}
