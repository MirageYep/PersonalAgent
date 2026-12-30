package io.github.mirageyep.personalagent.feature.attachments

import com.google.common.truth.Truth.assertThat
import io.github.mirageyep.personalagent.testing.FakeAttachmentStore
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Test

class AttachmentDraftTest {
    private val store = FakeAttachmentStore()

    @Test
    fun `a tap on an offered picture attaches it, and the next one takes it out`() = runTest {
        val draft = AttachmentDraft(store, backgroundScope)
        draft.toggle("content://media/1")
        // It shows as taken at once, and a second tap while it is copied changes nothing.
        assertThat(draft.state.value.sources).containsExactly("content://media/1")
        assertThat(draft.state.value.loading).isEqualTo(1)
        draft.toggle("content://media/1")
        assertThat(draft.state.value.loading).isEqualTo(1)
        runCurrent()
        assertThat(draft.state.value.images.map { it.path }).containsExactly("1.jpg")
        assertThat(draft.state.value.sources).containsExactly("content://media/1")

        draft.toggle("content://media/1")
        runCurrent()
        assertThat(draft.state.value).isEqualTo(DraftImages())
        assertThat(store.deleted).containsExactly("1.jpg")
    }

    @Test
    fun `it stops at eight, says when a picture cannot be read, and forgets what was sent`() = runTest {
        val draft = AttachmentDraft(store, backgroundScope)
        draft.add(List(5) { "content://media/$it" })
        assertThat(draft.state.value.isFull).isFalse()
        draft.add(List(5) { "content://media/${10 + it}" })
        assertThat(draft.state.value.isFull).isTrue()
        draft.toggle("content://media/20")
        runCurrent()
        assertThat(draft.state.value.images).hasSize(8)
        assertThat(draft.state.value.sources).doesNotContain("content://media/20")

        val sent = draft.take()
        assertThat(draft.state.value).isEqualTo(DraftImages())
        // The message was not accepted: they are back, and still those of the phone.
        draft.restore(sent.take(1))
        assertThat(draft.state.value.sources).containsExactly("content://media/0")

        draft.toggle("content://media/bad")
        runCurrent()
        assertThat(draft.state.value.failed).isTrue()
        assertThat(draft.state.value.sources).containsExactly("content://media/0")
    }
}
