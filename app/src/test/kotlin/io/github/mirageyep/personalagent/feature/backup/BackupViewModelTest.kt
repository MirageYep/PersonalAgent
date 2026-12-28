package io.github.mirageyep.personalagent.feature.backup

import androidx.lifecycle.viewModelScope
import app.cash.turbine.test
import com.google.common.truth.Truth.assertThat
import io.github.mirageyep.personalagent.core.security.TinkBackupCipher
import io.github.mirageyep.personalagent.domain.backup.Backup
import io.github.mirageyep.personalagent.domain.backup.BackupCodec
import io.github.mirageyep.personalagent.domain.backup.BackupError
import io.github.mirageyep.personalagent.domain.backup.BackupManager
import io.github.mirageyep.personalagent.domain.backup.BackupProvider
import io.github.mirageyep.personalagent.domain.backup.BackupStorage
import io.github.mirageyep.personalagent.domain.backup.RestorePlan
import io.github.mirageyep.personalagent.domain.backup.StoredData
import io.github.mirageyep.personalagent.domain.chat.ChatDrafts
import io.github.mirageyep.personalagent.testing.ChatWorld
import io.github.mirageyep.personalagent.testing.MemProviders
import io.github.mirageyep.personalagent.testing.testConversation
import io.github.mirageyep.personalagent.testing.testProvider
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.OutputStream
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class BackupViewModelTest {
    private val dispatcher = UnconfinedTestDispatcher()
    private var failing = false
    private var deleted = false

    /** While it is open, an export waits for its data. */
    private var reading: CompletableDeferred<Unit>? = null
    private val storage =
        object : BackupStorage {
            override suspend fun read(): StoredData {
                reading?.await()
                return StoredData()
            }

            override suspend fun restore(plan: (StoredData) -> RestorePlan): RestorePlan =
                if (failing) error("disk full") else plan(StoredData())

            override suspend fun deleteEverything() {
                deleted = true
            }
        }
    private val file =
        BackupCodec.encode(
            Backup(
                exportedAt = "not a date",
                appVersion = "0.1.0",
                providers = listOf(BackupProvider.of(testProvider())),
                threads = listOf(testConversation("c", 1))
            )
        ).toByteArray()

    @Before
    fun setUp() = Dispatchers.setMain(dispatcher)

    @After
    fun tearDown() = Dispatchers.resetMain()

    private fun TestScope.viewModel(providers: MemProviders = MemProviders()): BackupViewModel {
        val w = ChatWorld(backgroundScope) { 1 }
        val manager =
            BackupManager(
                storage,
                w.settings,
                w.profile,
                w.personas,
                w.store,
                w.coordinator,
                w.scheduler,
                setOf(w.reminders, w.tasks),
                w.notifier,
                { 1 },
                TinkBackupCipher(iterations = 1_000),
                ChatDrafts()
            )
        return BackupViewModel(manager, providers, w.conversations, w.settings, dispatcher)
    }

    @Test
    fun `shows the content first and restores only after confirming`() = runTest(dispatcher) {
        val vm = viewModel()
        vm.eventFlow.test {
            vm.open { file.inputStream() }
            val preview = vm.state.value.preview!!
            assertThat(preview.exportedAt).isNull()
            assertThat(preview.threads).isEqualTo(1)
            assertThat(preview.providers).containsExactly("Anthropic" to "api.anthropic.com")
            assertThat(preview.replaceSettings).isTrue() // nothing here to lose
            expectNoEvents()
            vm.restore()
            assertThat(awaitItem()).isEqualTo(BackupEvent.Restored(threads = 1, memories = 0))
            assertThat(vm.state.value).isEqualTo(BackupUiState())
            vm.restore() // a second tap
            expectNoEvents()
        }
    }

    @Test
    fun `keeps the settings here by default when the app is in use`() = runTest(dispatcher) {
        val vm = viewModel(MemProviders(testProvider()))
        vm.open { file.inputStream() }
        assertThat(vm.state.value.preview!!.replaceSettings).isFalse()
        vm.dismissRestore()
        assertThat(vm.state.value.preview).isNull()
    }

    @Test
    fun `leaving the page does not cut an export off`() = runTest(dispatcher) {
        val gate = CompletableDeferred<Unit>()
        reading = gate
        val out = ByteArrayOutputStream()
        val vm = viewModel()
        vm.export(false, "0.1.0") { out }
        vm.viewModelScope.cancel()
        gate.complete(Unit)

        val next = viewModel()
        next.open { out.toByteArray().inputStream() }
        assertThat(next.state.value.preview).isNotNull()
    }

    private val words = "four random words"

    private fun BackupViewModel.encrypted(out: ByteArrayOutputStream): ByteArray {
        askNewPassphrase()
        usePassphrase(words)
        placeAsked()
        exportEncrypted(false, "0.1.0", delete = { error("not empty") }) { out }
        return out.toByteArray()
    }

    @Test
    fun `an encrypted export asks for the passphrase, then for the place, once`() = runTest(dispatcher) {
        val vm = viewModel()
        vm.setEncrypt(true)
        assertThat(vm.state.value).isEqualTo(BackupUiState(encrypt = true))
        vm.eventFlow.test {
            vm.askNewPassphrase()
            assertThat(vm.state.value.asking).isEqualTo(PassphraseAsk.NEW)
            vm.usePassphrase(words)
            assertThat(vm.state.value).isEqualTo(BackupUiState(encrypt = true, choosePlace = true))
            vm.placeAsked()
            assertThat(vm.state.value.choosePlace).isFalse()
            val out = ByteArrayOutputStream()
            vm.exportEncrypted(false, "0.1.0", delete = { error("not empty") }) { out }
            assertThat(awaitItem()).isEqualTo(BackupEvent.Exported)
            assertThat(out.toString()).startsWith("CUPCAKE")
            assertThat(out.toString()).doesNotContain("personalagent")
        }
    }

    @Test
    fun `without its key an export writes nothing and removes the empty file`() = runTest(dispatcher) {
        val vm = viewModel()
        vm.eventFlow.test {
            // The sheet was closed: there is no key, and no file dialog.
            vm.askNewPassphrase()
            vm.dismissPassphrase()
            vm.usePassphrase(words)
            assertThat(vm.state.value).isEqualTo(BackupUiState())
            // The file dialog was closed, or Android ended Cupcake behind it.
            vm.askNewPassphrase()
            vm.usePassphrase(words)
            vm.dropKey()
            var removed = 0
            vm.exportEncrypted(false, "0.1.0", delete = { removed++ }) { error("must not be opened") }
            assertThat(awaitItem()).isEqualTo(BackupEvent.NotSaved)
            assertThat(removed).isEqualTo(1)
            // One key is for one file.
            vm.encrypted(ByteArrayOutputStream())
            assertThat(awaitItem()).isEqualTo(BackupEvent.Exported)
            vm.exportEncrypted(false, "0.1.0", delete = { removed++ }) { error("must not be opened") }
            assertThat(awaitItem()).isEqualTo(BackupEvent.NotSaved)
        }
    }

    @Test
    fun `an encrypted file asks until the passphrase is right, then shows what is in it`() = runTest(dispatcher) {
        val vm = viewModel()
        vm.eventFlow.test {
            val file = vm.encrypted(ByteArrayOutputStream())
            assertThat(awaitItem()).isEqualTo(BackupEvent.Exported)
            vm.open { file.inputStream() }
            assertThat(vm.state.value.asking).isEqualTo(PassphraseAsk.OPEN)
            vm.usePassphrase("three random words")
            assertThat(vm.state.value).isEqualTo(BackupUiState(asking = PassphraseAsk.OPEN_WRONG))
            vm.usePassphrase(words)
            assertThat(vm.state.value.asking).isNull()
            assertThat(vm.state.value.preview!!.threads).isEqualTo(0)
            vm.restore()
            assertThat(awaitItem()).isEqualTo(BackupEvent.Restored(threads = 0, memories = 0))

            vm.open { file.inputStream() }
            vm.dismissPassphrase()
            vm.usePassphrase(words)
            assertThat(vm.state.value).isEqualTo(BackupUiState())
            vm.open { file.copyOf(file.size - 1).inputStream() }
            vm.usePassphrase(words)
            assertThat(awaitItem()).isEqualTo(BackupEvent.OpenFailed(BackupError.DAMAGED))
            assertThat(vm.state.value).isEqualTo(BackupUiState())
        }
    }

    @Test
    fun `problems are reported and the app goes on`() = runTest(dispatcher) {
        val vm = viewModel()
        vm.eventFlow.test {
            vm.open { "hello".byteInputStream() }
            assertThat(awaitItem()).isEqualTo(BackupEvent.OpenFailed(BackupError.NOT_A_BACKUP))
            vm.open { throw SecurityException("no access") }
            assertThat(awaitItem()).isEqualTo(BackupEvent.OpenFailed(BackupError.UNREADABLE))
            vm.open { null }
            assertThat(awaitItem()).isEqualTo(BackupEvent.OpenFailed(BackupError.UNREADABLE))
            failing = true
            vm.open { file.inputStream() }
            vm.restore()
            assertThat(awaitItem()).isEqualTo(BackupEvent.RestoreFailed)
            vm.export(false, "0.1.0") {
                object : OutputStream() {
                    override fun write(b: Int) = throw IOException("full")
                }
            }
            assertThat(awaitItem()).isEqualTo(BackupEvent.ExportFailed)
            val out = ByteArrayOutputStream()
            vm.export(false, "0.1.0") { out }
            assertThat(awaitItem()).isEqualTo(BackupEvent.Exported)
            assertThat(out.toString()).contains("personalagent.backup")
            assertThat(vm.state.value.busy).isFalse()
        }
        vm.deleteEverything()
        assertThat(deleted).isTrue()
    }
}
