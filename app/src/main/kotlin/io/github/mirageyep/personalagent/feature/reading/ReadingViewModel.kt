package io.github.mirageyep.personalagent.feature.reading

import androidx.activity.compose.LocalActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.mirageyep.personalagent.core.ui.LocalPageCovered
import io.github.mirageyep.personalagent.domain.speech.Speaker
import io.github.mirageyep.personalagent.domain.speech.SpokenText
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** Reads answers aloud (PLAN §9.6.4), one for each chat. */
@HiltViewModel
class ReadingViewModel
@Inject
constructor(private val speaker: Speaker) : ViewModel() {
    private val possible = MutableStateFlow(false)
    val state =
        combine(possible, speaker.state, ::ReadingUi).stateIn(viewModelScope, SharingStarted.Eagerly, ReadingUi())

    init {
        refresh()
    }

    /** A voice app may have come or gone while Cupcake was away. */
    fun refresh() {
        viewModelScope.launch { possible.value = speaker.possible() }
    }

    /** [codeWord] stands for a block of code. */
    fun read(id: String, markdown: String, codeWord: String) = speaker.read(id, SpokenText.pieces(markdown, codeWord))

    fun stop() = speaker.stop()

    /** The answer may have been deleted, or another version is shown. */
    fun onShown(ids: Set<String>) {
        val id = state.value.id ?: return
        if (id !in ids) speaker.stop()
    }

    override fun onCleared() = speaker.close()
}

/** What a page shows of [viewModel]. Reading ends when the page goes out of sight, but not with a rotation. */
@Composable
fun rememberReading(viewModel: ReadingViewModel): ReadingUi {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val activity = LocalActivity.current
    LifecycleResumeEffect(viewModel) {
        viewModel.refresh()
        onPauseOrDispose {}
    }
    LifecycleStartEffect(viewModel) {
        onStopOrDispose { if (activity?.isChangingConfigurations != true) viewModel.stop() }
    }
    val covered = LocalPageCovered.current
    LaunchedEffect(covered) { if (covered) viewModel.stop() }
    return state
}
