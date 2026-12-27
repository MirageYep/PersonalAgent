package io.github.mirageyep.personalagent.feature.providers

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class ImportInboxTest {
    private var n = 0
    private val inbox = ImportInbox { "id${n++}" }

    @Test
    fun `text is handed over once`() {
        val id = inbox.put("a link")
        assertThat(inbox.take("another")).isNull()
        assertThat(inbox.take(id)).isEqualTo("a link")
        assertThat(inbox.take(id)).isNull()
    }

    @Test
    fun `the newest replaces the one before`() {
        val first = inbox.put("one")
        val second = inbox.put("two")
        assertThat(first).isNotEqualTo(second)
        assertThat(inbox.take(first)).isNull()
        assertThat(inbox.take(second)).isEqualTo("two")
    }
}
