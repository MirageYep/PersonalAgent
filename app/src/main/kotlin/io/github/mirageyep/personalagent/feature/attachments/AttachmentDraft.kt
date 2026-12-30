package io.github.mirageyep.personalagent.feature.attachments

import io.github.mirageyep.personalagent.domain.media.Attachment
import io.github.mirageyep.personalagent.domain.media.AttachmentStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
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
    val failed: Boolean = false,
    /** Where they were on the phone, with those still being copied: a picture that is offered shows that it is taken. */
    val sources: Set<String> = emptySet()
) {
    val isEmpty: Boolean get() = images.isEmpty() && loading == 0

    val isFull: Boolean get() = images.size + loading >= AttachmentDraft.MAX_IMAGES
}

fun Attachment.toUi(store: AttachmentStore) = ImageUi(path, store.absolutePath(path), width, height)

/** Images picked for a message that has not been sent. */
class AttachmentDraft(private val store: AttachmentStore, private val scope: CoroutineScope) {
    private var items = emptyList<Attachment>()
    private var copying = emptyList<String>()

    /** From the path in the store to where the picture was on the phone. */
    private val sources = mutableMapOf<String, String>()
    private val _state = MutableStateFlow(DraftImages())
    val state: StateFlow<DraftImages> = _state.asStateFlow()

    fun add(uris: List<String>) {
        val accepted = uris.take(MAX_IMAGES - items.size - copying.size)
        if (accepted.isEmpty()) return
        copying = copying + accepted
        publish()
        scope.launch {
            for (uri in accepted) {
                val image = store.import(uri)
                if (image != null) {
                    items = items + image
                    sources[image.path] = uri
                }
                copying = copying - uri
                publish(failed = _state.value.failed || image == null)
            }
        }
    }

    fun remove(path: String) {
        items = items.filterNot { it.path == path }
        publish()
        scope.launch { store.delete(listOf(path)) }
    }

    /** A tap on a picture that is offered: adds it, or takes it out again. Nothing while it is being copied. */
    fun toggle(uri: String) {
        val image = items.firstOrNull { sources[it.path] == uri }
        when {
            image != null -> remove(image.path)
            uri !in copying -> add(listOf(uri))
        }
    }

    /** Hands the images over to a message and empties the draft. */
    fun take(): List<Attachment> = items.also { set(emptyList()) }

    /** Puts images back when the message was not accepted. */
    fun restore(images: List<Attachment>) = set(images + items)

    private fun set(images: List<Attachment>) {
        items = images
        publish()
    }

    private fun publish(failed: Boolean = false) {
        _state.value =
            DraftImages(
                images = items.map { it.toUi(store) },
                loading = copying.size,
                failed = failed,
                sources = (items.mapNotNull { sources[it.path] } + copying).toSet()
            )
    }

    companion object {
        const val MAX_IMAGES = 8
    }
}
