package io.github.mirageyep.personalagent.feature.backup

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
import io.github.mirageyep.personalagent.testing.ChatWorld
import io.github.mirageyep.personalagent.testing.MemProviders
import io.github.mirageyep.personalagent.testing.testConversation
import io.github.mirageyep.personalagent.testing.testProvider
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.OutputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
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
    private val storage =
        object : BackupStorage {
            override suspend fun read() = StoredData()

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
                TinkBackupCipher(iterations = 1_000)
            )
        return BackupViewModel(manager, providers, w.conversations, dispatcher)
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
