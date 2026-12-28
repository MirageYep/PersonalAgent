package io.github.mirageyep.personalagent.feature.backup

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.mirageyep.personalagent.core.common.IoDispatcher
import io.github.mirageyep.personalagent.domain.backup.BackupError
import io.github.mirageyep.personalagent.domain.backup.BackupManager
import io.github.mirageyep.personalagent.domain.backup.OpenResult
import io.github.mirageyep.personalagent.domain.backup.OpenedBackup
import io.github.mirageyep.personalagent.domain.repository.ConversationRepository
import io.github.mirageyep.personalagent.domain.repository.ProviderRepository
import io.github.mirageyep.personalagent.feature.providers.ModelFormat
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.time.Instant
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** What a picked backup holds, shown before anything is changed. */
data class RestorePreview(
    /** Null when the file does not say. */
    val exportedAt: Instant?,
    val threads: Int,
    val memories: Int,
    val personas: Int,
    val images: Int,
    /** Name and host: after restoring, chats go to these addresses. */
    val providers: List<Pair<String, String>>,
    val replaceSettings: Boolean
)

data class BackupUiState(val busy: Boolean = false, val preview: RestorePreview? = null)

sealed interface BackupEvent {
    data object Exported : BackupEvent

    data object ExportFailed : BackupEvent

    data class OpenFailed(val error: BackupError) : BackupEvent

    data class Restored(val threads: Int, val memories: Int) : BackupEvent

    data object RestoreFailed : BackupEvent
}

@HiltViewModel
class BackupViewModel
@Inject
constructor(
    private val backups: BackupManager,
    private val providers: ProviderRepository,
    private val conversations: ConversationRepository,
    @param:IoDispatcher private val io: CoroutineDispatcher
) : ViewModel() {
    private class Pending(val backup: OpenedBackup, val source: () -> InputStream?)

    private var pending: Pending? = null
    private val _state = MutableStateFlow(BackupUiState())
    val state: StateFlow<BackupUiState> = _state.asStateFlow()

    private val events = Channel<BackupEvent>(Channel.BUFFERED)
    val eventFlow = events.receiveAsFlow()

    fun export(withImages: Boolean, appVersion: String, target: () -> OutputStream?) = work {
        val ok =
            orFalse {
                withContext(io) {
                    backups.export(target() ?: throw IOException("no stream"), withImages, appVersion)
                    true
                }
            }
        events.send(if (ok) BackupEvent.Exported else BackupEvent.ExportFailed)
    }

    /** Reads the picked file and shows what is in it. [source] is opened again for the images. */
    fun open(source: () -> InputStream?) = work {
        val result =
            withContext(io) {
                try {
                    source()?.let { backups.open(it) }
                } catch (e: IOException) {
                    null
                } catch (e: SecurityException) {
                    null
                }
            } ?: OpenResult.Failed(BackupError.UNREADABLE)
        when (result) {
            is OpenResult.Failed -> events.send(BackupEvent.OpenFailed(result.error))

            // The page asks for the passphrase in the next commit.
            is OpenResult.Locked -> events.send(BackupEvent.OpenFailed(BackupError.NEWER_VERSION))

            is OpenResult.Ok -> {
                pending = Pending(result.opened, source)
                val b = result.opened.backup
                val empty =
                    providers.observeProviders().first().isEmpty() &&
                        listOf(false, true).all { conversations.observeConversations(it).first().isEmpty() }
                _state.update {
                    it.copy(
                        preview =
                            RestorePreview(
                                exportedAt = runCatching { Instant.parse(b.exportedAt) }.getOrNull(),
                                threads = b.threads.size,
                                memories = b.memories.size,
                                personas = b.personas.count { p -> !p.isBuiltin },
                                images = result.opened.images,
                                providers =
                                    b.providers.map { p ->
                                        p.config.name to ModelFormat.host(p.config.baseUrl)
                                    },
                                replaceSettings = empty
                            )
                    )
                }
            }
        }
    }

    fun setReplaceSettings(on: Boolean) = _state.update {
        it.copy(preview = it.preview?.copy(replaceSettings = on))
    }

    fun dismissRestore() {
        pending = null
        _state.update { it.copy(preview = null) }
    }

    fun restore() {
        val p = pending ?: return
        val replace = _state.value.preview?.replaceSettings ?: return
        dismissRestore()
        work {
            var event: BackupEvent = BackupEvent.RestoreFailed
            orFalse {
                // Leaving the screen must not stop this between the database and the images.
                withContext(NonCancellable + io) {
                    val plan = backups.restore(p.backup, replace, p.source)
                    event = BackupEvent.Restored(plan.add.threads.size, plan.add.memories.size)
                }
                true
            }
            events.send(event)
        }
    }

    fun deleteEverything() = work { withContext(NonCancellable + io) { backups.deleteEverything() } }

    private fun work(block: suspend () -> Unit) {
        if (_state.value.busy) return
        _state.update { it.copy(busy = true) }
        viewModelScope.launch {
            try {
                block()
            } finally {
                _state.update { it.copy(busy = false) }
            }
        }
    }

    /** A full disk, a file provider that went away or a database error must not close the app. */
    private suspend fun orFalse(block: suspend () -> Boolean): Boolean = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        false
    }
}
