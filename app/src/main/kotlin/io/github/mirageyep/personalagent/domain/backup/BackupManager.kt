package io.github.mirageyep.personalagent.domain.backup

import io.github.mirageyep.personalagent.core.common.Clock
import io.github.mirageyep.personalagent.domain.chat.ChatDrafts
import io.github.mirageyep.personalagent.domain.chat.GenerationCoordinator
import io.github.mirageyep.personalagent.domain.chat.PromptBuilder
import io.github.mirageyep.personalagent.domain.media.AttachmentStore
import io.github.mirageyep.personalagent.domain.memory.MemoryScheduler
import io.github.mirageyep.personalagent.domain.model.AppSettings
import io.github.mirageyep.personalagent.domain.model.UserProfile
import io.github.mirageyep.personalagent.domain.notify.Notifier
import io.github.mirageyep.personalagent.domain.reminders.AlarmHandler
import io.github.mirageyep.personalagent.domain.repository.PersonaRepository
import io.github.mirageyep.personalagent.domain.repository.ProfileRepository
import io.github.mirageyep.personalagent.domain.repository.SettingsRepository
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.time.Instant
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import javax.inject.Inject
import kotlinx.coroutines.flow.first

/** The whole database at once. */
interface BackupStorage {
    /** A consistent snapshot. */
    suspend fun read(): StoredData

    /** Adds everything or nothing. The plan is made inside the transaction, from what is stored at that moment. */
    suspend fun restore(plan: (StoredData) -> RestorePlan): RestorePlan

    /** Empties all tables and removes every stored secret. */
    suspend fun deleteEverything()
}

/** A file the user picked, read and checked but not applied. */
data class OpenedBackup(val backup: Backup, val images: Int, val key: BackupKey? = null)

sealed interface OpenResult {
    data class Ok(val opened: OpenedBackup) : OpenResult

    data class Failed(val error: BackupError) : OpenResult

    /** Encrypted: it needs a passphrase, or another one if the one given was [wrong]. */
    data class Locked(val wrong: Boolean) : OpenResult
}

/**
 * Full export and import. Without images the file is plain JSON. With images it is a ZIP holding the same JSON as
 * `backup.json`, then `images/<name>`, so pictures never have to fit in memory. With a passphrase either of them lies in
 * an encrypted container (`CipherHeader`).
 */
class BackupManager
@Inject
constructor(
    private val storage: BackupStorage,
    private val settings: SettingsRepository,
    private val profile: ProfileRepository,
    private val personas: PersonaRepository,
    private val attachments: AttachmentStore,
    private val coordinator: GenerationCoordinator,
    private val scheduler: MemoryScheduler,
    private val alarms: Set<@JvmSuppressWildcards AlarmHandler>,
    private val notifier: Notifier,
    private val clock: Clock,
    private val cipher: BackupCipher,
    private val drafts: ChatDrafts
) {
    /** Takes seconds. For one [export]. */
    fun newKey(passphrase: Passphrase): BackupKey = cipher.newKey(passphrase)

    /** Writes to [out] and closes it, encrypted when there is a [key]. */
    suspend fun export(out: OutputStream, withImages: Boolean, appVersion: String, key: BackupKey? = null) =
        out.use { file ->
            val target = if (key == null) file else cipher.encrypt(file, key)
            write(target, withImages, appVersion)
            // Not when something fails: closing is what makes an encrypted file whole.
            target.close()
        }

    private suspend fun write(target: OutputStream, withImages: Boolean, appVersion: String) {
        val data = storage.read()
        val backup =
            Backup(
                exportedAt = Instant.ofEpochMilli(clock.now()).toString(),
                appVersion = appVersion,
                providers = data.providers.map { BackupProvider.of(it) },
                models = data.models,
                personas = data.personas,
                threads = data.threads,
                messages = data.messages,
                memories = data.memories,
                profile = profile.profile.first(),
                settings = settings.settings.first(),
                notes = data.notes,
                reminders = data.reminders,
                usage = data.usage.map { it.copy(conversationId = null) },
                modes = data.modes,
                tasks = data.tasks
            )
        val json = BackupCodec.encode(backup).toByteArray()
        if (!withImages) {
            target.write(json)
            return
        }
        val zip = ZipOutputStream(target)
        zip.putNextEntry(ZipEntry(JSON_ENTRY))
        zip.write(json)
        zip.closeEntry()
        zip.setLevel(0) // JPEG does not get smaller
        for (path in data.messages.flatMap { m -> m.parts.mapNotNull { it.localPath } }.distinct()) {
            zip.putNextEntry(ZipEntry(IMAGE_FOLDER + path))
            attachments.copyTo(path, zip)
            zip.closeEntry()
        }
        zip.close()
    }

    /** Reads and checks a backup without changing anything. Closes [input]. */
    fun open(input: InputStream, passphrase: Passphrase? = null): OpenResult {
        val source = WatchedStream(input)
        return try {
            source.use { read(BufferedInputStream(it), passphrase) }
        } catch (e: IOException) {
            // A file that ends too early or was changed fails in the same way as a broken disk.
            OpenResult.Failed(if (source.failed) BackupError.UNREADABLE else BackupError.DAMAGED)
        } catch (e: IllegalArgumentException) { // ZipInputStream, on a broken entry name
            OpenResult.Failed(BackupError.DAMAGED)
        }
    }

    private fun read(input: InputStream, passphrase: Passphrase?): OpenResult {
        if (!input.startsWith(CipherHeader.MAGIC)) return readPlain(input)
        val header =
            when (val decoded = CipherHeader.decode(input.readUpTo(CipherHeader.SIZE))) {
                is CipherHeader.Decoded.Ok -> decoded.header
                is CipherHeader.Decoded.Failed -> return OpenResult.Failed(decoded.error)
            }
        val key = cipher.keyFor(header, passphrase ?: return OpenResult.Locked(wrong = false))
        if (key == null) return OpenResult.Locked(wrong = true)
        val plain = BufferedInputStream(cipher.decrypt(input, key))
        val result = readPlain(plain)
        // Only the last segment proves that nothing is missing, and a ZIP reader stops before it.
        val rest = ByteArray(64 * 1024)
        while (plain.read(rest) >= 0) Unit
        return if (result is OpenResult.Ok) OpenResult.Ok(result.opened.copy(key = key)) else result
    }

    private fun readPlain(input: InputStream): OpenResult {
        var images = 0
        val text =
            if (input.startsWith(ZIP_START)) {
                var json: String? = null
                val zip = ZipInputStream(input)
                while (true) {
                    val entry = zip.nextEntry ?: break
                    if (entry.name == JSON_ENTRY && json == null) {
                        json = zip.readCapped() ?: return OpenResult.Failed(BackupError.TOO_LARGE)
                    } else if (entry.name.startsWith(IMAGE_FOLDER)) {
                        images++
                    }
                }
                json ?: return OpenResult.Failed(BackupError.NOT_A_BACKUP)
            } else {
                input.readCapped() ?: return OpenResult.Failed(BackupError.TOO_LARGE)
            }
        return when (val result = BackupCodec.decode(text)) {
            is BackupResult.Ok -> OpenResult.Ok(OpenedBackup(result.backup, images))
            is BackupResult.Failed -> OpenResult.Failed(result.error)
        }
    }

    /**
     * Adds what is missing. [reopen] gives the file again, for its images.
     *
     * @param replaceSettings also take the settings and "About you" from the backup. Otherwise only empty ones are
     *   filled in: the default model, and the profile.
     */
    suspend fun restore(opened: OpenedBackup, replaceSettings: Boolean, reopen: () -> InputStream?): RestorePlan {
        val theirs = opened.backup.profile

        fun about(current: UserProfile) =
            if ((replaceSettings && !theirs.isEmpty) || current.isEmpty) theirs else current
        val zone = PromptBuilder.zone(about(profile.profile.first()))
        val plan =
            settings.settings.first().journalId.let { journal ->
                storage.restore { BackupMerge.plan(opened.backup, it, clock.now(), zone, journal) }
            }
        settings.update { current ->
            if (replaceSettings) {
                plan.settings.copy(
                    activeModelRef = plan.settings.activeModelRef ?: current.activeModelRef,
                    utilityModelRef = plan.settings.utilityModelRef ?: current.utilityModelRef,
                    // A file never makes the phone less safe.
                    secureScreen = current.secureScreen || plan.settings.secureScreen,
                    appLock = current.appLock,
                    appLockAfter = current.appLockAfter,
                    lockNotifications = current.lockNotifications,
                    voiceInput = current.voiceInput,
                    voiceService = current.voiceService,
                    voiceLanguage = current.voiceLanguage,
                    widgetGoals = current.widgetGoals,
                    hiddenDays = current.hiddenDays + plan.settings.hiddenDays
                )
            } else {
                current.copy(
                    activeModelRef = current.activeModelRef ?: plan.settings.activeModelRef,
                    // Whether there is a journal is a setting, which chat it is belongs to the chats.
                    journalId = plan.settings.journalId,
                    hiddenDays = current.hiddenDays + plan.settings.hiddenDays,
                    // Restored memories have not been looked at.
                    memoryTidiedUntil = null,
                    onboardingDone = true
                )
            }
        }
        profile.update(::about)
        if (opened.images > 0 && plan.images.isNotEmpty()) restoreImages(plan.images, opened.key, reopen)
        alarms.forEach { it.rescheduleAll() }
        return plan
    }

    /** A picture that cannot be read is left out; the message then says that it is missing. */
    private suspend fun restoreImages(wanted: Set<String>, key: BackupKey?, reopen: () -> InputStream?) {
        try {
            val file = BufferedInputStream(reopen() ?: return)
            val input =
                if (key == null) {
                    file
                } else {
                    // Another file may be there by now.
                    val same = file.readUpTo(CipherHeader.SIZE).contentEquals(key.header)
                    if (!same) return file.close()
                    cipher.decrypt(file, key)
                }
            ZipInputStream(input).use { zip ->
                while (true) {
                    val entry = zip.nextEntry ?: break
                    val name = entry.name.removePrefix(IMAGE_FOLDER)
                    if (name != entry.name && name in wanted) attachments.addFile(name, zip, MAX_IMAGE_BYTES)
                }
            }
        } catch (e: IOException) {
            return
        } catch (e: IllegalArgumentException) {
            return
        }
    }

    /** Back to a fresh install: chats, memories, providers, keys, images, settings and profile. */
    suspend fun deleteEverything() {
        // Tasks first: a reply that is stopped below would otherwise end as a run and set the next alarm.
        alarms.forEach { it.cancelAll() }
        scheduler.cancelAll()
        coordinator.stopAll()
        notifier.cancelAll()
        drafts.clear()
        storage.deleteEverything()
        settings.update { AppSettings() }
        profile.update { UserProfile() }
        attachments.deleteUnused(emptySet(), olderThan = Long.MAX_VALUE)
        personas.ensureBuiltins()
    }

    private fun InputStream.startsWith(start: ByteArray): Boolean {
        mark(start.size)
        val found = readUpTo(start.size)
        reset()
        return found.contentEquals(start)
    }

    /** `InputStream.readNBytes` came with Android 13. */
    private fun InputStream.readUpTo(count: Int): ByteArray {
        val bytes = ByteArray(count)
        var size = 0
        while (size < count) {
            val n = read(bytes, size, count - size)
            if (n < 0) break
            size += n
        }
        return bytes.copyOf(size)
    }

    /** Remembers whether reading [source] itself failed. */
    private class WatchedStream(private val source: InputStream) : InputStream() {
        var failed = false
            private set

        override fun read(): Int = watch { source.read() }

        override fun read(b: ByteArray, off: Int, len: Int): Int = watch { source.read(b, off, len) }

        override fun close() = source.close()

        private fun watch(read: () -> Int): Int = try {
            read()
        } catch (e: IOException) {
            failed = true
            throw e
        }
    }

    /** Null when there is more than [MAX_JSON_BYTES], so a manipulated file cannot fill the memory. */
    private fun InputStream.readCapped(): String? {
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(64 * 1024)
        while (true) {
            val n = read(buffer)
            if (n < 0) return String(out.toByteArray(), Charsets.UTF_8)
            if (out.size() + n > MAX_JSON_BYTES) return null
            out.write(buffer, 0, n)
        }
    }

    companion object {
        const val JSON_ENTRY = "backup.json"
        const val IMAGE_FOLDER = "images/"
        private val ZIP_START = "PK".toByteArray()
        const val MAX_JSON_BYTES = 64 * 1024 * 1024
        const val MAX_IMAGE_BYTES = 20L * 1024 * 1024
    }
}
