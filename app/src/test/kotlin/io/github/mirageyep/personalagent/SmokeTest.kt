package io.github.mirageyep.personalagent

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class SmokeTest {
    @Test
    fun `jvm unit tests run`() {
        assertThat(BuildConfig.APPLICATION_ID).startsWith("io.github.mirageyep.personalagent")
    }
}
