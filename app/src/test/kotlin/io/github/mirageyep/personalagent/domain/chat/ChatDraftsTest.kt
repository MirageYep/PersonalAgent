package io.github.mirageyep.personalagent.domain.chat

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class ChatDraftsTest {
    private val drafts = ChatDrafts()

    @Test
    fun `text stays with its chat until it is empty or everything is cleared`() {
        drafts.keep("a", "Half a")
        drafts.keep("b", "Half b")
        assertThat(drafts.of("a") to drafts.of("b")).isEqualTo("Half a" to "Half b")
        assertThat(drafts.of("c")).isEmpty()
        drafts.keep("a", "")
        assertThat(drafts.of("a") to drafts.of("b")).isEqualTo("" to "Half b")
        drafts.clear()
        assertThat(drafts.of("b")).isEmpty()
    }
}
