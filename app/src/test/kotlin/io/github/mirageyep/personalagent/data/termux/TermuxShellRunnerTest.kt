package io.github.mirageyep.personalagent.data.termux

import android.app.Application
import android.app.PendingIntent
import android.content.Intent
import android.content.pm.PackageInfo
import android.os.Bundle
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import io.github.mirageyep.personalagent.core.common.IdGenerator
import io.github.mirageyep.personalagent.domain.tools.shell.ShellFailure
import io.github.mirageyep.personalagent.domain.tools.shell.ShellReadiness
import io.github.mirageyep.personalagent.domain.tools.shell.ShellRequest
import io.github.mirageyep.personalagent.domain.tools.shell.ShellScript
import io.github.mirageyep.personalagent.domain.tools.shell.ShellUnavailable
import kotlinx.coroutines.async
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(application = Application::class)
class TermuxShellRunnerTest {
    private val context = ApplicationProvider.getApplicationContext<Application>()
    private val bus = TermuxResultBus()
    private val started = mutableListOf<Intent>()
    private var n = 0
    private val ids = IdGenerator { "id${n++}" }

    private fun result(stdout: String = "CUPCAKE1 status=ok\n", exit: Int? = 0, err: Int = -1, errmsg: String? = null) =
        Bundle().apply {
            putString("stdout", stdout)
            putString("stdout_original_length", stdout.length.toString())
            putString("stderr", "")
            putString("stderr_original_length", "0")
            exit?.let { putInt("exitCode", it) }
            putInt("err", err)
            errmsg?.let { putString("errmsg", it) }
        }

    @Test
    fun `the intent runs the script in the background and asks for the result`() = runTest {
        val runner = TermuxShellRunner(context, TermuxPackage(context), bus, ids, backgroundScope) { started += it }
        val call = async { runner.run(ShellRequest("req-1", listOf("read", "~/cupcake", "", "a.txt"), "c3Rk", 30_000)) }
        runCurrent()
        val intent = started.single()
        assertThat(intent.action).isEqualTo("com.termux.RUN_COMMAND")
        assertThat(intent.component!!.className).isEqualTo("com.termux.app.RunCommandService")
        assertThat(
            intent.getStringExtra("com.termux.RUN_COMMAND_PATH")
        ).isEqualTo("/data/data/com.termux/files/usr/bin/bash")
        assertThat(intent.getStringArrayExtra("com.termux.RUN_COMMAND_ARGUMENTS")!!.toList())
            .containsExactly("-c", ShellScript.text, "cupcake", "read", "~/cupcake", "", "a.txt").inOrder()
        assertThat(intent.getStringExtra("com.termux.RUN_COMMAND_STDIN")).isEqualTo("c3Rk")
        assertThat(intent.getBooleanExtra("com.termux.RUN_COMMAND_BACKGROUND", false)).isTrue()
        assertThat(intent.getStringExtra("com.termux.RUN_COMMAND_RUNNER")).isEqualTo("app-shell")
        assertThat(intent.getStringExtra("com.termux.RUN_COMMAND_COMMAND_LABEL")).isEqualTo("Cupcake")
        assertThat(intent.getStringExtra("com.termux.RUN_COMMAND_BACKGROUND_CUSTOM_LOG_LEVEL")).isEqualTo("0")
        val reply = intent.getParcelableExtra("com.termux.RUN_COMMAND_PENDING_INTENT", PendingIntent::class.java)!!
        val shadow = shadowOf(reply)
        assertThat(shadow.isBroadcast).isTrue()
        assertThat(shadow.savedIntent.component!!.className).isEqualTo(TermuxResultReceiver::class.java.name)
        assertThat(shadow.savedIntent.getStringExtra(TermuxResultReceiver.EXTRA_REQUEST_ID)).isEqualTo("req-1")
        assertThat(shadow.flags and PendingIntent.FLAG_MUTABLE).isNotEqualTo(0)

        // The receiver hands the result to the waiting call.
        TermuxResultReceiver().apply { this.bus = this@TermuxShellRunnerTest.bus }.onReceive(
            context,
            Intent().putExtra(TermuxResultReceiver.EXTRA_REQUEST_ID, "req-1").putExtra("result", result(exit = 3))
        )
        val r = call.await()
        assertThat(r.exitCode).isEqualTo(3)
        assertThat(r.stdout).isEqualTo("CUPCAKE1 status=ok\n")
    }

    @Test
    fun `termux errors map to failures`() {
        fun failure(msg: String) = try {
            TermuxShellRunner.parse(result(err = 2, errmsg = msg))
            null
        } catch (e: ShellUnavailable) {
            e.failure
        }
        assertThat(failure("RUN_COMMAND requires `allow-external-apps` property to be set to `true`"))
            .isEqualTo(ShellFailure.EXTERNAL_APPS_OFF)
        assertThat(failure("The executable /data/data/com.termux/files/usr/bin/bash does not exist"))
            .isEqualTo(ShellFailure.NOT_SET_UP)
        assertThat(failure("Something else")).isEqualTo(ShellFailure.REJECTED)
        val cut = Bundle(result()).apply { putString("stdout_original_length", "200000") }
        assertThat(TermuxShellRunner.parse(cut).truncatedByHost).isTrue()
    }

    @Test
    fun `a refused start means permission or a failed start`() = runTest {
        val denied =
            TermuxShellRunner(context, TermuxPackage(context), bus, ids, backgroundScope) {
                throw SecurityException("no")
            }
        try {
            denied.run(ShellRequest("a", listOf("probe"), timeoutMs = 1_000))
            fail()
        } catch (e: ShellUnavailable) {
            assertThat(e.failure).isEqualTo(ShellFailure.NEEDS_PERMISSION)
        }
        val blocked =
            TermuxShellRunner(context, TermuxPackage(context), bus, ids, backgroundScope) {
                throw IllegalStateException("bg")
            }
        try {
            blocked.run(ShellRequest("b", listOf("probe"), timeoutMs = 1_000))
            fail()
        } catch (e: ShellUnavailable) {
            assertThat(e.failure).isEqualTo(ShellFailure.START_FAILED)
        }
    }

    @Test
    fun `no answer in time sends a kill, and stop returns a late result`() = runTest {
        val runner = TermuxShellRunner(context, TermuxPackage(context), bus, ids, backgroundScope) { started += it }
        val call = async { runCatching { runner.run(ShellRequest("slow", listOf("probe"), timeoutMs = 1_000)) } }
        advanceTimeBy(1_000 + TermuxShellRunner.ANSWER_GRACE_MS + 1)
        assertThat((call.await().exceptionOrNull() as ShellUnavailable).failure).isEqualTo(ShellFailure.NO_ANSWER)
        assertThat(started.last().getStringArrayExtra("com.termux.RUN_COMMAND_ARGUMENTS")!!.takeLast(2))
            .containsExactly("kill", "slow").inOrder()

        val running = async { runCatching { runner.run(ShellRequest("job", listOf("run"), timeoutMs = 60_000)) } }
        runCurrent()
        val stopping = async { runner.stop("job") }
        runCurrent()
        bus.complete("job", result(exit = 143))
        assertThat(stopping.await()!!.exitCode).isEqualTo(143)
        running.cancel()
    }

    @Test
    fun `package checks`() {
        val pkg = TermuxPackage(context)
        assertThat(pkg.status().readiness).isEqualTo(ShellReadiness.NOT_INSTALLED)
        shadowOf(context.packageManager).installPackage(
            PackageInfo().apply {
                packageName = "com.termux"
                versionName =
                    "0.117.0"
            }
        )
        assertThat(pkg.status().readiness).isEqualTo(ShellReadiness.TOO_OLD)
        shadowOf(context.packageManager).installPackage(
            PackageInfo().apply {
                packageName = "com.termux"
                versionName =
                    "0.118.3"
            }
        )
        assertThat(
            pkg.status()
        ).isEqualTo(
            io.github.mirageyep.personalagent.domain.tools.shell.ShellStatus(ShellReadiness.NEEDS_PERMISSION, "0.118.3")
        )
        shadowOf(context).grantPermissions("com.termux.permission.RUN_COMMAND")
        assertThat(pkg.status().readiness).isEqualTo(ShellReadiness.READY)

        assertThat(TermuxPackage.isRecentEnough("0.119.0-beta.3")).isTrue()
        assertThat(TermuxPackage.isRecentEnough("v0.118")).isTrue()
        assertThat(TermuxPackage.isRecentEnough("0.109.1")).isFalse()
        assertThat(TermuxPackage.isRecentEnough("1.0")).isTrue()
        assertThat(TermuxPackage.isRecentEnough(null)).isFalse()
        assertThat(TermuxPackage.isPlayBuild("googleplay.2025.01.18", null)).isTrue()
        assertThat(TermuxPackage.isPlayBuild("0.118.3", "com.android.vending")).isTrue()
        assertThat(TermuxPackage.isPlayBuild("0.118.3", "org.fdroid.fdroid")).isFalse()
    }
}
