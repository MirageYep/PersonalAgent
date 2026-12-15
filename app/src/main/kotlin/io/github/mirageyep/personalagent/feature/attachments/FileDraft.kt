package io.github.mirageyep.personalagent.feature.attachments

import io.github.mirageyep.personalagent.domain.media.TextFile
import io.github.mirageyep.personalagent.domain.media.TextFileReader
import io.github.mirageyep.personalagent.domain.media.TextFiles
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Why the last file could not be added. */
sealed interface FileProblem {
    data class TooLarge(val name: String) : FileProblem

    data class NotText(val name: String) : FileProblem

    data object Unreadable : FileProblem
}

data class DraftFiles(
    val files: List<TextFile> = emptyList(),
    /** Files still being read. */
    val loading: Int = 0,
    val problem: FileProblem? = null
) {
    val isEmpty: Boolean get() = files.isEmpty() && loading == 0
}

/** Text files picked for a message that has not been sent. */
class FileDraft(private val reader: TextFileReader, private val scope: CoroutineScope) {
    private val _state = MutableStateFlow(DraftFiles())
    val state: StateFlow<DraftFiles> = _state.asStateFlow()

    fun add(uris: List<String>) {
        val accepted = uris.take(TextFiles.MAX_FILES - _state.value.files.size - _state.value.loading)
        if (accepted.isEmpty()) return
        _state.update { it.copy(loading = it.loading + accepted.size, problem = null) }
        scope.launch {
            for (uri in accepted) {
                val result = reader.read(uri)
                _state.update {
                    when (result) {
                        is TextFileReader.Result.Ok -> it.copy(files = it.files + result.file, loading = it.loading - 1)

                        is TextFileReader.Result.TooLarge ->
                            it.copy(loading = it.loading - 1, problem = FileProblem.TooLarge(result.name))

                        is TextFileReader.Result.NotText ->
                            it.copy(loading = it.loading - 1, problem = FileProblem.NotText(result.name))

                        TextFileReader.Result.Unreadable ->
                            it.copy(loading = it.loading - 1, problem = FileProblem.Unreadable)
                    }
                }
            }
        }
    }

    fun remove(index: Int) = _state.update {
        it.copy(files = it.files.filterIndexed { i, _ -> i != index }, problem = null)
    }

    /** Hands the files over to a message and empties the draft. */
    fun take(): List<TextFile> {
        val files = _state.value.files
        _state.update { DraftFiles(loading = it.loading) }
        return files
    }

    /** Puts files back when the message was not accepted. */
    fun restore(files: List<TextFile>) = _state.update { it.copy(files = files + it.files) }
}
