package io.github.mirageyep.personalagent.data.backup

import android.app.Application
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import io.github.mirageyep.personalagent.core.common.Clock
import io.github.mirageyep.personalagent.core.security.TinkBackupCipher
import io.github.mirageyep.personalagent.data.db.AppDatabase
import io.github.mirageyep.personalagent.data.media.FileAttachmentStore
import io.github.mirageyep.personalagent.data.repository.BackupStorageImpl
import io.github.mirageyep.personalagent.data.repository.ConversationRepositoryImpl
import io.github.mirageyep.personalagent.data.repository.MemoryRepositoryImpl
import io.github.mirageyep.personalagent.data.repository.ModeRepositoryImpl
import io.github.mirageyep.personalagent.data.repository.ModelRepositoryImpl
import io.github.mirageyep.personalagent.data.repository.PersonaRepositoryImpl
import io.github.mirageyep.personalagent.data.repository.ProviderRepositoryImpl
import io.github.mirageyep.personalagent.data.repository.ReminderRepositoryImpl
import io.github.mirageyep.personalagent.data.repository.TaskRepositoryImpl
import io.github.mirageyep.personalagent.data.repository.UsageRepositoryImpl
import io.github.mirageyep.personalagent.data.search.MessageWatcher
import io.github.mirageyep.personalagent.domain.backup.Backup
import io.github.mirageyep.personalagent.domain.backup.BackupCodec
import io.github.mirageyep.personalagent.domain.backup.BackupError
import io.github.mirageyep.personalagent.domain.backup.BackupManager
import io.github.mirageyep.personalagent.domain.backup.BackupMerge
import io.github.mirageyep.personalagent.domain.backup.BackupResult
import io.github.mirageyep.personalagent.domain.backup.OpenResult
import io.github.mirageyep.personalagent.domain.backup.OpenedBackup
import io.github.mirageyep.personalagent.domain.backup.Passphrase
import io.github.mirageyep.personalagent.domain.backup.StoredData
import io.github.mirageyep.personalagent.domain.chat.ChatDrafts
import io.github.mirageyep.personalagent.domain.llm.TokenUsage
import io.github.mirageyep.personalagent.domain.model.AppSettings
import io.github.mirageyep.personalagent.domain.model.BuiltinPersonas
import io.github.mirageyep.personalagent.domain.model.ChatMode
import io.github.mirageyep.personalagent.domain.model.MemoryStatus
import io.github.mirageyep.personalagent.domain.model.Message
import io.github.mirageyep.personalagent.domain.model.MessagePart
import io.github.mirageyep.personalagent.domain.model.MessageRole
import io.github.mirageyep.personalagent.domain.model.MessageStatus
import io.github.mirageyep.personalagent.domain.model.PartType
import io.github.mirageyep.personalagent.domain.model.ReasoningEffort
import io.github.mirageyep.personalagent.domain.model.Reminder
import io.github.mirageyep.personalagent.domain.model.ReminderStatus
import io.github.mirageyep.personalagent.domain.model.TaskRun
import io.github.mirageyep.personalagent.domain.model.ThemeMode
import io.github.mirageyep.personalagent.domain.model.UsageEvent
import io.github.mirageyep.personalagent.domain.model.UsagePurpose
import io.github.mirageyep.personalagent.domain.model.UserProfile
import io.github.mirageyep.personalagent.domain.reminders.AlarmKey
import io.github.mirageyep.personalagent.domain.reminders.RemindersManager
import io.github.mirageyep.personalagent.domain.schedule.CheckIns
import io.github.mirageyep.personalagent.domain.schedule.TaskManager
import io.github.mirageyep.personalagent.domain.schedule.checkInTime
import io.github.mirageyep.personalagent.testing.ChatWorld
import io.github.mirageyep.personalagent.testing.FakeAlarmScheduler
import io.github.mirageyep.personalagent.testing.FakeNotifier
import io.github.mirageyep.personalagent.testing.FakeSecretStore
import io.github.mirageyep.personalagent.testing.MemProfile
import io.github.mirageyep.personalagent.testing.MemSettings
import io.github.mirageyep.personalagent.testing.testConversation
import io.github.mirageyep.personalagent.testing.testMemory
import io.github.mirageyep.personalagent.testing.testModel
import io.github.mirageyep.personalagent.testing.testProvider
import io.github.mirageyep.personalagent.testing.testTask
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.SequenceInputStream
import java.time.LocalTime
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** Export, import and "Delete everything" against a real database and real files. */
@RunWith(AndroidJUnit4::class)
@Config(application = Application::class)
class BackupManagerTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val folder = File(app.filesDir, "attachments")
    private val devices = mutableListOf<Device>()
    private val jpeg = ByteArray(50_000) { (it % 251).toByte() }

    private inner class Device(scope: TestScope) {
        val db =
            Room.inMemoryDatabaseBuilder(app, AppDatabase::class.java).allowMainThreadQueries().build()
        val clock = Clock { 5_000 }
        val secrets = FakeSecretStore()
        val providers = ProviderRepositoryImpl(db.providerDao(), secrets, clock)
        val models = ModelRepositoryImpl(db.modelDao(), clock)
        val personas = PersonaRepositoryImpl(db.personaDao(), clock)
        val conversations = ConversationRepositoryImpl(db.conversationDao(), db.messageDao())
        val memories = MemoryRepositoryImpl(db.memoryDao())
        val usage = UsageRepositoryImpl(db.usageDao())
        val modes = ModeRepositoryImpl(db.modeDao())
        val tasks = TaskRepositoryImpl(db.taskDao())
        val settings = MemSettings(AppSettings())
        val profile = MemProfile(UserProfile())
        private val world = ChatWorld(scope) { 5_000 }
        val alarms = FakeAlarmScheduler()
        val notifier = FakeNotifier()
        val reminderRows = ReminderRepositoryImpl(db.reminderDao())

        // Over this device's database, as in the app, so a restore reaches the alarms.
        val reminders = RemindersManager(reminderRows, alarms, notifier, conversations, profile, clock) { "unused" }
        val taskAlarms =
            TaskManager(tasks, alarms, { error("unused") }, notifier, conversations, profile, settings, clock, scope)
        val checkIns = CheckIns(settings, conversations, profile, alarms, notifier, clock)
        val told = mutableListOf<String>()
        private val watcher =
            object : MessageWatcher {
                override fun restored() {
                    told += "restored"
                }

                override suspend fun clear() {
                    told += "clear"
                }
            }
        val drafts = ChatDrafts()
        val storage = BackupStorageImpl(db, secrets, Dispatchers.Unconfined, watcher)
        val manager =
            BackupManager(
                storage,
                settings,
                profile,
                personas,
                FileAttachmentStore(app, { "new" }, Dispatchers.Unconfined),
                world.coordinator,
                world.scheduler,
                setOf(reminders, taskAlarms, checkIns),
                notifier,
                clock,
                TinkBackupCipher(iterations = 1_000),
                drafts
            )

        init {
            devices += this
        }

        suspend fun fill() {
            personas.ensureBuiltins()
            providers.saveProvider(testProvider())
            providers.setApiKey("p1", "sk-test-export-me-not")
            models.saveModels(listOf(testModel()))
            conversations.saveConversation(testConversation("c1", 5).copy(activeLeafId = "b"))
            conversations.saveMessage(
                message("a", null, 0, MessagePart("a0", "a", 0, PartType.IMAGE, localPath = "pic.jpg", width = 1))
            )
            conversations.saveMessage(message("b", "a", 1, MessagePart("b0", "b", 0, PartType.TEXT, text = "Nice")))
            memories.saveMemory(testMemory("new", "User lives in Lyon", status = MemoryStatus.PENDING))
            memories.saveMemory(testMemory("old", "User lives in Berlin").copy(supersededById = "new"))
            usage.record(call("u1", at = 11))
            usage.record(call("u2", at = 12).copy(providerId = "deleted", usage = TokenUsage(), costUsd = null))
            modes.saveModes(
                listOf(ChatMode("o1", "Deep", BuiltinPersonas.COACH_ID, "m1", ReasoningEffort.LOW, 0, 3, 3))
            )
            tasks.saveTask(testTask().copy(modelRef = "m1", run = TaskRun(since = 5, lastChatId = "c1")))
            settings.update { it.copy(activeModelRef = "m1", themeMode = ThemeMode.DARK) }
            profile.update { UserProfile(preferredName = "Alex") }
            folder.mkdirs()
            File(folder, "pic.jpg").writeBytes(jpeg)
        }

        suspend fun export(images: Boolean) = ByteArrayOutputStream().also { manager.export(it, images, "0.1.0") }
            .toByteArray()

        suspend fun restore(file: ByteArray, replaceSettings: Boolean = true) =
            manager.restore(open(file), replaceSettings) { ByteArrayInputStream(file) }

        fun open(file: ByteArray): OpenedBackup = (manager.open(ByteArrayInputStream(file)) as OpenResult.Ok).opened
    }

    private fun call(id: String, at: Long) = UsageEvent(
        id,
        at,
        UsagePurpose.CHAT,
        "p1",
        "claude-sonnet-5-5",
        conversationId = "c1",
        TokenUsage(6_000, 400, 4_000, 600, 90, webSearchRequests = 1, cacheWrite1hTokens = 400),
        costUsd = 0.0175
    )

    /** What comes back from a backup of [this]: calls lose their chat, and tasks are paused. */
    private fun StoredData.exported() = copy(
        usage = usage.map { it.copy(conversationId = null) },
        tasks = tasks.map { it.copy(enabled = false, run = TaskRun()) }
    )

    private fun message(id: String, parent: String?, seq: Int, part: MessagePart) = Message(
        id,
        "c1",
        parent,
        seq,
        if (seq == 0) MessageRole.USER else MessageRole.ASSISTANT,
        MessageStatus.COMPLETE,
        providerId = "p1",
        modelRef = "m1",
        createdAt = 10L + seq,
        parts = listOf(part)
    )

    @After
    fun tearDown() = devices.forEach { it.db.close() }

    @Test
    fun `a full backup moves everything to another device, and twice changes nothing`() = runTest {
        val old = Device(this).apply { fill() }
        val file = old.export(images = true)
        assertThat(String(file, Charsets.ISO_8859_1)).doesNotContain("sk-test")
        File(folder, "pic.jpg").delete()

        val new = Device(this)
        new.personas.ensureBuiltins()
        assertThat(new.open(file).images).isEqualTo(1)
        new.restore(file)
        assertThat(old.storage.read().usage.map { it.conversationId }).containsExactly("c1", "c1")
        assertThat(new.storage.read()).isEqualTo(old.storage.read().exported())
        assertThat(new.settings.settings.value.themeMode).isEqualTo(ThemeMode.DARK)
        assertThat(new.settings.settings.value.activeModelRef).isEqualTo("m1")
        assertThat(new.profile.profile.first().preferredName).isEqualTo("Alex")
        assertThat(File(folder, "pic.jpg").readBytes()).isEqualTo(jpeg)
        assertThat(new.providers.observeProviders().first().single().hasApiKey).isFalse()

        val before = new.storage.read()
        val again = new.restore(file)
        assertThat(again.add.threads).isEmpty()
        assertThat(new.storage.read()).isEqualTo(before)
    }

    @Test
    fun `calls older than the newest of a full list are not added twice`() = runTest {
        val device = Device(this)
        (1L..5L).forEach { device.usage.record(call("u$it", at = it)) }
        // Only the newest are read, oldest first.
        assertThat(device.db.backupDao().usage(2).map { it.id }).containsExactly("u4", "u5").inOrder()
        val stored = device.storage.read()
        device.storage.restore { stored.toPlan(usage = listOf(call("u1", at = 1).copy(costUsd = 9.0), call("u9", 9))) }
        assertThat(device.storage.read().usage).isEqualTo(stored.usage + call("u9", 9))
    }

    private fun StoredData.toPlan(usage: List<UsageEvent>) =
        BackupMerge.plan(Backup(exportedAt = "", appVersion = ""), this, now = 0).let {
            it.copy(add = it.add.copy(usage = usage))
        }

    @Test
    fun `without images the file is JSON, and settings here are kept when asked`() = runTest {
        val file = Device(this).apply { fill() }.export(images = false)
        assertThat(file.decodeToString()).startsWith("{")
        val new = Device(this)
        new.settings.update { it.copy(themeMode = ThemeMode.LIGHT) }
        new.profile.update { UserProfile(preferredName = "Sam") }
        new.restore(file, replaceSettings = false)
        assertThat(new.settings.settings.value.themeMode).isEqualTo(ThemeMode.LIGHT)
        assertThat(new.settings.settings.value.activeModelRef).isEqualTo("m1") // there was none
        assertThat(new.profile.profile.first().preferredName).isEqualTo("Sam")
    }

    @Test
    fun `a file never makes the phone less safe`() = runTest {
        val open = Device(this).apply { fill() }
        val file = open.export(images = false)
        assertThat(file.decodeToString()).doesNotContain("appLock")
        val new = Device(this)
        new.settings.update {
            it.copy(secureScreen = true, appLock = true, appLockAfter = 5, lockNotifications = false)
        }
        // Another phone has another speech app.
        new.settings.update {
            it.copy(voiceInput = true, voiceService = "app", voiceLanguage = "zh-CN", widgetGoals = true)
        }
        new.restore(file)
        assertThat(new.settings.settings.value.run { Triple(voiceInput, voiceService, voiceLanguage) })
            .isEqualTo(Triple(true, "app", "zh-CN"))
        assertThat(new.settings.settings.value.run { Triple(secureScreen, appLock, appLockAfter) })
            .isEqualTo(Triple(true, true, 5))
        assertThat(new.settings.settings.value.run { lockNotifications to widgetGoals }).isEqualTo(false to true)

        // It can make it safer.
        open.settings.update { it.copy(secureScreen = true, appLock = true, voiceInput = true) }
        val other = Device(this)
        other.restore(open.export(images = false))
        assertThat(other.settings.settings.value.run { Triple(secureScreen, appLock, voiceInput) })
            .isEqualTo(Triple(true, false, false))
        new.drafts.keep("c1", "Half a message")
        new.manager.deleteEverything()
        assertThat(new.drafts.of("c1")).isEmpty()
        assertThat(new.settings.settings.value.run { appLock || voiceInput }).isFalse()
    }

    @Test
    fun `a failing restore leaves nothing behind`() = runTest {
        val device = Device(this)
        val broken = message("x", "missing-parent", 0, MessagePart("x0", "x", 0, PartType.TEXT, text = "x"))
        runCatching {
            device.storage.restore { stored ->
                val plan =
                    BackupMerge.plan(
                        Backup(exportedAt = "", appVersion = ""),
                        stored,
                        now = 0
                    )
                plan.copy(add = plan.add.copy(providers = listOf(testProvider()), messages = listOf(broken)))
            }
        }.also { assertThat(it.isFailure).isTrue() }
        assertThat(device.providers.observeProviders().first()).isEmpty()
    }

    private val passphrase = Passphrase.of("four random words here")

    private suspend fun Device.exportEncrypted(images: Boolean) = ByteArrayOutputStream()
        .also { manager.export(it, images, "0.1.0", manager.newKey(passphrase)) }.toByteArray()

    private fun Device.openWith(file: ByteArray, passphrase: Passphrase? = this@BackupManagerTest.passphrase) =
        manager.open(ByteArrayInputStream(file), passphrase)

    @Test
    fun `an encrypted backup needs its passphrase, and then holds the same`() = runTest {
        for (images in listOf(true, false)) {
            val old = Device(this).apply { fill() }
            val file = old.exportEncrypted(images)
            assertThat(
                String(file, Charsets.ISO_8859_1)
            ).doesNotContainMatch("Berlin|personalagent|backup.json|pic.jpg")
            val new = Device(this)
            new.personas.ensureBuiltins()
            assertThat(new.openWith(file, null)).isEqualTo(OpenResult.Locked(wrong = false))
            assertThat(
                new.openWith(file, Passphrase.of("four random words"))
            ).isEqualTo(OpenResult.Locked(wrong = true))
            assertThat(new.storage.read().threads).isEmpty()

            File(folder, "pic.jpg").delete()
            val opened = (new.openWith(file) as OpenResult.Ok).opened
            assertThat(opened.images).isEqualTo(if (images) 1 else 0)
            new.manager.restore(opened, replaceSettings = true) { ByteArrayInputStream(file) }
            assertThat(new.storage.read()).isEqualTo(old.storage.read().exported())
            assertThat(File(folder, "pic.jpg").exists()).isEqualTo(images)
        }
    }

    @Test
    fun `pictures of another file are left out`() = runTest {
        val old = Device(this).apply { fill() }
        val file = old.exportEncrypted(images = true)
        val other = old.exportEncrypted(images = true)
        File(folder, "pic.jpg").delete()
        val new = Device(this)
        val opened = (new.openWith(file) as OpenResult.Ok).opened
        new.manager.restore(opened, replaceSettings = true) { ByteArrayInputStream(other) }
        assertThat(new.storage.read().threads).hasSize(1)
        assertThat(File(folder, "pic.jpg").exists()).isFalse()
    }

    @Test
    fun `a file that was changed or cut off is damaged, one that cannot be read is not`() = runTest {
        val device = Device(this).apply { fill() }

        fun error(bytes: ByteArray) = (device.openWith(bytes) as OpenResult.Failed).error
        for (images in listOf(true, false)) {
            val file = device.exportEncrypted(images)
            for (size in listOf(8, 20, 46, 100, file.size - 1)) {
                assertThat(error(file.copyOf(size))).isEqualTo(BackupError.DAMAGED)
            }
            val changed = file.copyOf().also { it[it.size - 1] = (it[it.size - 1] + 1).toByte() }
            assertThat(error(changed)).isEqualTo(BackupError.DAMAGED)
            assertThat(error(file + 0)).isEqualTo(BackupError.DAMAGED)
            // Fewer than the first eight bytes are no Cupcake file.
            assertThat(error(file.copyOf(7))).isEqualTo(BackupError.NOT_A_BACKUP)

            val broken = SequenceInputStream(ByteArrayInputStream(file.copyOf(300)), failingStream())
            assertThat(device.manager.open(broken, passphrase)).isEqualTo(OpenResult.Failed(BackupError.UNREADABLE))
        }
        // A plain one with pictures, too.
        assertThat(error(device.export(images = true).copyOf(2_000))).isEqualTo(BackupError.DAMAGED)
    }

    private fun failingStream() = object : InputStream() {
        override fun read(): Int = throw IOException("disk")
    }

    /** Written once, with the real number of iterations and Chinese letters in the passphrase. Never write it again. */
    @Test
    fun `an encrypted file of the first version still opens`() = runTest {
        val file = File("src/test/resources/backup/v1.cupcake")
        val words = Passphrase.of("四个 随机 的词 cupcake")
        val plain = File("src/test/resources/backup/v1.json").readBytes()
        if (!file.exists()) {
            val cipher = TinkBackupCipher()
            file.outputStream().use { out -> cipher.encrypt(out, cipher.newKey(words)).use { it.write(plain) } }
            fail("Wrote ${file.path}; run again.")
        }
        val opened = (Device(this).openWith(file.readBytes(), words) as OpenResult.Ok).opened
        assertThat(BackupResult.Ok(opened.backup)).isEqualTo(BackupCodec.decode(plain.decodeToString()))
    }

    @Test
    fun `unreadable files are reported`() = runTest {
        val manager = Device(this).manager

        fun error(bytes: ByteArray) = (manager.open(ByteArrayInputStream(bytes)) as OpenResult.Failed).error
        assertThat(error(ByteArray(0))).isEqualTo(BackupError.NOT_A_BACKUP)
        assertThat(error(jpeg)).isEqualTo(BackupError.NOT_A_BACKUP)
        val otherZip =
            ByteArrayOutputStream().also { out ->
                ZipOutputStream(out).use {
                    it.putNextEntry(ZipEntry("readme.txt"))
                    it.write(1)
                }
            }.toByteArray()
        assertThat(error(otherZip)).isEqualTo(BackupError.NOT_A_BACKUP)
        val bomb =
            ByteArrayOutputStream().also { out ->
                ZipOutputStream(out).use { zip ->
                    zip.putNextEntry(ZipEntry(BackupManager.JSON_ENTRY))
                    val zeros = ByteArray(1024 * 1024)
                    repeat(BackupManager.MAX_JSON_BYTES / zeros.size + 1) { zip.write(zeros) }
                }
            }.toByteArray()
        assertThat(error(bomb)).isEqualTo(BackupError.TOO_LARGE)
        val gone =
            object : InputStream() {
                override fun read(): Int = throw IOException("gone")
            }
        assertThat((manager.open(gone) as OpenResult.Failed).error).isEqualTo(BackupError.UNREADABLE)
    }

    @Test
    fun `stored names and sizes of images are checked`() = runTest {
        val store = FileAttachmentStore(app, { "n" }, Dispatchers.Unconfined)

        suspend fun add(name: String, max: Long = 100) = store.addFile(name, ByteArrayInputStream(ByteArray(10)), max)
        assertThat(add("good-1.jpg")).isTrue()
        assertThat(add("../bad.jpg")).isFalse()
        assertThat(add("bad.so")).isFalse()
        assertThat(add("big.jpg", max = 5)).isFalse()
        assertThat(folder.list()!!.toList()).containsExactly("good-1.jpg")
    }

    @Test
    fun `restored reminders get their alarms back, past ones are missed, and delete everything cancels them`() =
        runTest {
            val old = Device(this).apply { fill() }
            old.checkIns.setTime(LocalTime.of(21, 30))
            old.checkIns.setOn(true)
            fun reminder(id: String, dueAt: Long) =
                Reminder(id, "Call $id", dueAt, "UTC", sourceConversationId = "c1", createdAt = 1, updatedAt = 1)
            old.reminderRows.save(reminder("later", 900_000))
            old.reminderRows.save(reminder("gone", 1_000))
            val file = old.export(images = false)

            val new = Device(this)
            new.personas.ensureBuiltins()
            new.restore(file)
            assertThat(new.alarms.alarms).containsExactly(AlarmKey(RemindersManager.KIND, "later"), 900_000L)
            assertThat(new.reminderRows.get("gone")!!.status).isEqualTo(ReminderStatus.MISSED)
            // Nothing happens by itself on another phone until the user wants it there too.
            assertThat(
                new.settings.settings.value.run {
                    checkIn to checkInTime
                }
            ).isEqualTo(false to LocalTime.of(21, 30))
            new.checkIns.setOn(true)
            assertThat(new.alarms.alarms).hasSize(2)

            new.manager.deleteEverything()
            assertThat(new.alarms.alarms).isEmpty()
            assertThat(new.notifier.cancelledAll).isEqualTo(1)
            assertThat(new.reminderRows.get("later")).isNull()
        }

    @Test
    fun `restored tasks wait for the user, and delete everything takes their alarms away`() = runTest {
        val old = Device(this)
        old.taskAlarms.save(testTask("news"))
        val key = AlarmKey(TaskManager.KIND, "news")
        assertThat(old.alarms.alarms.keys).containsExactly(key)
        val file = old.export(images = false)

        val new = Device(this)
        new.restore(file)
        assertThat(new.tasks.getTask("news")!!.enabled).isFalse()
        assertThat(new.alarms.alarms).isEmpty()
        new.taskAlarms.setEnabled("news", true)
        assertThat(new.alarms.alarms.keys).containsExactly(key)
        assertThat(new.told).containsExactly("restored")

        new.manager.deleteEverything()
        // The index of the messages hears of both.
        assertThat(new.told).containsExactly("restored", "clear").inOrder()
        assertThat(new.alarms.alarms).isEmpty()
        assertThat(new.tasks.getTask("news")).isNull()
    }

    @Test
    fun `a repeating reminder that came due gets its next date in the zone of the restored profile`() = runTest {
        val old = Device(this).apply { fill() }
        // The clock of both devices stands at 1970-01-01T00:00:05Z.
        old.profile.update { it.copy(timeZoneId = "Asia/Shanghai") }
        old.reminderRows.save(
            Reminder(
                "plants",
                "Water the plants",
                1_000,
                "UTC",
                createdAt = 1,
                updatedAt = 1,
                repeat = "weekly 4 08:30"
            )
        )
        val file = old.export(images = false)
        val new = Device(this)
        new.restore(file)
        val halfPastEightInShanghai = 30 * 60_000L
        assertThat(new.reminderRows.get("plants")!!.dueAt).isEqualTo(halfPastEightInShanghai)
        assertThat(new.alarms.alarms.values).containsExactly(halfPastEightInShanghai)
    }

    @Test
    fun `delete everything leaves a fresh app`() = runTest {
        val device = Device(this).apply { fill() }
        // Longer than SQLite follows links from one message to the next.
        for (i in 0 until 1_200) {
            device.conversations.saveMessage(
                Message(
                    "long-$i",
                    "c1",
                    if (i == 0) null else "long-${i - 1}",
                    100 + i,
                    MessageRole.USER,
                    MessageStatus.COMPLETE,
                    createdAt = i.toLong(),
                    parts = emptyList()
                )
            )
        }
        device.manager.deleteEverything()
        val left = device.storage.read()
        assertThat(left.copy(personas = emptyList()))
            .isEqualTo(StoredData())
        assertThat(left.personas.all { it.isBuiltin }).isTrue()
        assertThat(left.personas).hasSize(BuiltinPersonas.all(0).size)
        assertThat(device.secrets.snapshot).isEmpty()
        assertThat(device.settings.settings.value).isEqualTo(AppSettings())
        assertThat(device.profile.profile.first()).isEqualTo(UserProfile())
        assertThat(folder.list()!!.toList()).isEmpty()
    }

    private suspend fun Device.journal(id: String, written: Boolean) {
        personas.ensureBuiltins()
        conversations.saveConversation(testConversation(id, 1).copy(title = id))
        if (written) {
            val part = MessagePart("$id-p", "$id-m", 0, PartType.TEXT, text = "A day")
            conversations.saveMessage(
                message("$id-m", null, 0, part).copy(conversationId = id, providerId = null, modelRef = null)
            )
        }
        settings.update { it.copy(journal = true, journalId = id) }
    }

    private suspend fun Device.chats() = storage.read().threads.map { it.id }

    @Test
    fun `the journal of a file is taken when there is none here, and the switch only with the settings`() = runTest {
        val file = Device(this).apply { journal("theirs", written = true) }.export(images = false)
        val whole = Device(this).apply { restore(file) }
        assertThat(whole.settings.settings.value.journal).isTrue()
        assertThat(whole.settings.settings.value.journalId).isEqualTo("theirs")
        val chats = Device(this).apply { restore(file, replaceSettings = false) }
        assertThat(chats.settings.settings.value.journal).isFalse()
        assertThat(chats.settings.settings.value.journalId).isEqualTo("theirs")
    }

    @Test
    fun `a journal with entries here stays, an empty one gives way`() = runTest {
        val file = Device(this).apply { journal("theirs", written = true) }.export(images = false)
        for (replace in listOf(true, false)) {
            val written = Device(this).apply { journal("own", written = true) }
            written.restore(file, replace)
            assertThat(written.settings.settings.value.journalId).isEqualTo("own")
            assertThat(written.chats()).containsExactly("own", "theirs")
            val empty = Device(this).apply { journal("own", written = false) }
            empty.restore(file, replace)
            assertThat(empty.settings.settings.value.journalId).isEqualTo("theirs")
            assertThat(empty.chats()).containsExactly("theirs")
        }
        val without = Device(this).apply { fill() }.export(images = false)
        val empty = Device(this).apply { journal("own", written = false) }
        empty.restore(without)
        assertThat(empty.settings.settings.value.journalId).isEqualTo("own")
        assertThat(empty.chats()).containsExactly("own", "c1")
    }
}
