package io.github.mirageyep.personalagent.feature.attachments

import io.github.mirageyep.personalagent.domain.media.Attachment
import io.github.mirageyep.personalagent.domain.media.AttachmentStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class ImageUi(
    /** Key inside the store. */
    val path: String,
    /** Location to load from. */
    val file: String,
    val width: Int = 0,
    val height: Int = 0
)

data class DraftImages(
    val images: List<ImageUi> = emptyList(),
    /** Pictures still being copied. */
    val loading: Int = 0,
    /** At least one picture could not be read. */
    val failed: Boolean = false
) {
    val isEmpty: Boolean get() = images.isEmpty() && loading == 0
}

fun Attachment.toUi(store: AttachmentStore) = ImageUi(path, store.absolutePath(path), width, height)

/** Images picked for a message that has not been sent. */
class AttachmentDraft(private val store: AttachmentStore, private val scope: CoroutineScope) {
    private var items = emptyList<Attachment>()
    private val _state = MutableStateFlow(DraftImages())
    val state: StateFlow<DraftImages> = _state.asStateFlow()

    fun add(uris: List<String>) {
        val accepted = uris.take(MAX_IMAGES - items.size - _state.value.loading)
        if (accepted.isEmpty()) return
        _state.update { it.copy(loading = it.loading + accepted.size, failed = false) }
        scope.launch {
            for (uri in accepted) {
                val image = store.import(uri)
                if (image != null) items = items + image
                _state.update {
                    it.copy(
                        images = items.map { a -> a.toUi(store) },
                        loading = it.loading - 1,
                        failed =
                            it.failed || image == null
                    )
                }
            }
        }
    }

    fun remove(path: String) {
        items = items.filterNot { it.path == path }
        _state.update { it.copy(images = items.map { a -> a.toUi(store) }, failed = false) }
        scope.launch { store.delete(listOf(path)) }
    }

    /** Hands the images over to a message and empties the draft. */
    fun take(): List<Attachment> = items.also { set(emptyList()) }

    /** Puts images back when the message was not accepted. */
    fun restore(images: List<Attachment>) = set(images + items)

    private fun set(images: List<Attachment>) {
        items = images
        _state.update { DraftImages(items.map { a -> a.toUi(store) }, it.loading) }
    }

    companion object {
        const val MAX_IMAGES = 8
    }
}
