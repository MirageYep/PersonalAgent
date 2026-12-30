package io.github.mirageyep.personalagent.feature.composer

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.mirageyep.personalagent.domain.media.PhotoAccess
import io.github.mirageyep.personalagent.domain.media.RecentPhoto
import io.github.mirageyep.personalagent.domain.media.RecentPhotos
import javax.inject.Inject
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** [photos] is null until they have been read. */
data class RecentPhotosUi(val access: PhotoAccess = PhotoAccess.NONE, val photos: List<RecentPhoto>? = null)

/** The newest pictures for the panel under the plus. They are read whenever it opens, and never before. */
@HiltViewModel
class RecentPhotosViewModel
@Inject
constructor(private val recent: RecentPhotos) : ViewModel() {
    private val _state = MutableStateFlow(RecentPhotosUi())
    val state: StateFlow<RecentPhotosUi> = _state.asStateFlow()
    private var reading: Job? = null

    /** What was read before stays until the new list is there. */
    fun refresh() {
        val access = recent.access()
        val old = _state.value
        _state.value = RecentPhotosUi(access, old.photos.takeIf { access == old.access })
        reading?.cancel()
        reading =
            viewModelScope.launch {
                val photos = recent.newest(LIMIT)
                _state.value = RecentPhotosUi(access, photos)
            }
    }

    private companion object {
        /** Whoever looks for an older one takes Android's picker, which is beside them. */
        const val LIMIT = 30
    }
}
