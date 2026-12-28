package io.github.mirageyep.personalagent.feature.backup

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.mirageyep.personalagent.core.common.IoDispatcher
import io.github.mirageyep.personalagent.domain.backup.BackupError
import io.github.mirageyep.personalagent.domain.backup.BackupKey
import io.github.mirageyep.personalagent.domain.backup.BackupManager
import io.github.mirageyep.personalagent.domain.backup.OpenResult
import io.github.mirageyep.personalagent.domain.backup.OpenedBackup
import io.github.mirageyep.personalagent.domain.backup.Passphrase
import io.github.mirageyep.personalagent.domain.repository.ConversationRepository
import io.github.mirageyep.personalagent.domain.repository.ProviderRepository
import io.github.mirageyep.personalagent.domain.repository.SettingsRepository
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
import kotlinx.coroutines.flow.map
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

/** Which passphrase is asked for: that of a [NEW] file, or that of the picked one. */
enum class PassphraseAsk { NEW, OPEN, OPEN_WRONG }

data class BackupUiState(
    val busy: Boolean = false,
    val preview: RestorePreview? = null,
    /** An export asks for a passphrase first. */
    val encrypt: Boolean = false,
    val asking: PassphraseAsk? = null,
    /** The key is ready: open the file dialog, once. */
    val choosePlace: Boolean = false
)

sealed interface BackupEvent {
    data object Exported : BackupEvent

    data object ExportFailed : BackupEvent

    /** Android ended Cupcake while the file dialog was open, and the key with it. */
    data object NotSaved : BackupEvent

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
    private val settings: SettingsRepository,
    @param:IoDispatcher private val io: CoroutineDispatcher
) : ViewModel() {
    private class Pending(val backup: OpenedBackup, val source: () -> InputStream?)

    private var pending: Pending? = null

    /** The picked file while its passphrase is asked for. */
    private var locked: (() -> InputStream?)? = null

    /** From the passphrase to the end of the export. */
    private var key: BackupKey? = null
    private val _state = MutableStateFlow(BackupUiState())
    val state: StateFlow<BackupUiState> = _state.asStateFlow()

    private val events = Channel<BackupEvent>(Channel.BUFFERED)
    val eventFlow = events.receiveAsFlow()

    init {
        viewModelScope.launch {
            settings.settings.map { it.encryptBackups }.collect { on -> _state.update { it.copy(encrypt = on) } }
        }
    }

    fun setEncrypt(on: Boolean) {
        viewModelScope.launch { settings.update { it.copy(encryptBackups = on) } }
    }

    fun askNewPassphrase() = _state.update { it.copy(asking = PassphraseAsk.NEW) }

    /** The answer to [BackupUiState.asking]. */
    fun usePassphrase(typed: String) {
        when (_state.value.asking) {
            null -> Unit
            PassphraseAsk.NEW -> makeKey(typed)
            PassphraseAsk.OPEN, PassphraseAsk.OPEN_WRONG -> locked?.let { openWith(it, Passphrase.of(typed)) }
        }
    }

    private fun makeKey(typed: String) = work {
        val made = withContext(io) { backups.newKey(Passphrase.of(typed)) }
        // The sheet may have been closed meanwhile.
        if (_state.value.asking == PassphraseAsk.NEW) {
            key = made
            _state.update { it.copy(asking = null, choosePlace = true) }
        }
    }

    fun dismissPassphrase() {
        locked = null
        _state.update { it.copy(asking = null) }
    }

    fun placeAsked() = _state.update { it.copy(choosePlace = false) }

    /** The file dialog was closed. */
    fun dropKey() {
        key = null
    }

    /** Without the key nothing is written, and never a plain file instead: [delete] removes the empty one. */
    fun exportEncrypted(
        withImages: Boolean,
        appVersion: String,
        delete: suspend () -> Unit,
        target: () -> OutputStream?
    ) = work {
        val used = key
        key = null
        if (used == null) {
            delete()
            events.send(BackupEvent.NotSaved)
        } else {
            write(withImages, appVersion, used, target)
        }
    }

    fun export(withImages: Boolean, appVersion: String, target: () -> OutputStream?) = work {
        write(withImages, appVersion, null, target)
    }

    private suspend fun write(withImages: Boolean, appVersion: String, key: BackupKey?, target: () -> OutputStream?) {
        val ok =
            orFalse {
                // Leaving the page must not cut the file off.
                withContext(NonCancellable + io) {
                    backups.export(target() ?: throw IOException("no stream"), withImages, appVersion, key)
                    true
                }
            }
        events.send(if (ok) BackupEvent.Exported else BackupEvent.ExportFailed)
    }

    /** Reads the picked file and shows what is in it. [source] is opened again for the images. */
    fun open(source: () -> InputStream?) = openWith(source, null)

    private fun openWith(source: () -> InputStream?, passphrase: Passphrase?) = work {
        val result =
            withContext(io) {
                try {
                    source()?.let { backups.open(it, passphrase) }
                } catch (e: IOException) {
                    null
                } catch (e: SecurityException) {
                    null
                }
            } ?: OpenResult.Failed(BackupError.UNREADABLE)
        // The sheet was closed while the key was made.
        if (passphrase != null && locked !== source) return@work
        if (result is OpenResult.Locked) {
            locked = source
            _state.update { it.copy(asking = if (result.wrong) PassphraseAsk.OPEN_WRONG else PassphraseAsk.OPEN) }
            return@work
        }
        dismissPassphrase()
        when (result) {
            is OpenResult.Locked -> Unit

            is OpenResult.Failed -> events.send(BackupEvent.OpenFailed(result.error))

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
