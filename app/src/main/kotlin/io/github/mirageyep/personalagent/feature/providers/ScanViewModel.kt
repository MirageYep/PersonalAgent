package io.github.mirageyep.personalagent.feature.providers

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.mirageyep.personalagent.core.qr.QrPictures
import io.github.mirageyep.personalagent.domain.provider.ImportReader
import javax.inject.Inject
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Why there is nothing to import yet. */
enum class ScanHint { NOT_IMPORT, NO_CODE, SEVERAL, UNREADABLE }

/** What scanning led to so far. [reading]: a picture is being looked at. */
data class ScanProgress(val hint: ScanHint? = null, val reading: Boolean = false)

/**
 * Looks for a provider import link in what the camera sees and in pictures (PLAN §9.4.24). It adds nothing itself: the
 * link goes to the import page. What any other code says is neither shown nor opened.
 */
@HiltViewModel
class ScanViewModel @Inject constructor(private val pictures: QrPictures) : ViewModel() {
    private val _progress = MutableStateFlow(ScanProgress())
    val progress = _progress.asStateFlow()

    /** The link that was found, once. It can contain an API key, so it is in no state. */
    private val found = Channel<String>(Channel.CONFLATED)
    val foundFlow = found.receiveAsFlow()

    private var done = false
    private var forgetHint: Job? = null

    /** What a code in front of the camera says. Comes from another thread, several times a second. */
    fun onCode(text: String) {
        viewModelScope.launch {
            when {
                done -> Unit

                ImportReader.isLink(text) -> finish(text)

                else -> {
                    _progress.update { it.copy(hint = ScanHint.NOT_IMPORT) }
                    forgetHint?.cancel()
                    forgetHint =
                        launch {
                            delay(HINT_MS)
                            _progress.update { it.copy(hint = null) }
                        }
                }
            }
        }
    }

    /** The user picked the picture at [uri]. */
    fun onPicture(uri: String) {
        if (done || _progress.value.reading) return
        forgetHint?.cancel()
        _progress.value = ScanProgress(reading = true)
        viewModelScope.launch {
            val codes = pictures.read(uri)
            val links = codes.orEmpty().filter(ImportReader::isLink)
            val hint =
                when {
                    links.size == 1 -> null
                    links.isNotEmpty() -> ScanHint.SEVERAL
                    codes == null -> ScanHint.UNREADABLE
                    codes.isEmpty() -> ScanHint.NO_CODE
                    else -> ScanHint.NOT_IMPORT
                }
            forgetHint?.cancel()
            _progress.value = ScanProgress(hint)
            links.singleOrNull()?.let(::finish)
        }
    }

    private fun finish(link: String) {
        if (done) return
        done = true
        found.trySend(link)
    }

    private companion object {
        /** How long the camera's hint stays after its code is out of sight. */
        const val HINT_MS = 4_000L
    }
}
