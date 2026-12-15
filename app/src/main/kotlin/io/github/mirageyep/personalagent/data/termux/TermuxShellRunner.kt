package io.github.mirageyep.personalagent.data.termux

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Bundle
import io.github.mirageyep.personalagent.core.common.IdGenerator
import io.github.mirageyep.personalagent.domain.tools.shell.ShellFailure
import io.github.mirageyep.personalagent.domain.tools.shell.ShellRequest
import io.github.mirageyep.personalagent.domain.tools.shell.ShellResult
import io.github.mirageyep.personalagent.domain.tools.shell.ShellRunner
import io.github.mirageyep.personalagent.domain.tools.shell.ShellScript
import io.github.mirageyep.personalagent.domain.tools.shell.ShellStatus
import io.github.mirageyep.personalagent.domain.tools.shell.ShellUnavailable
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** Starts the intent; injected so tests can capture it. */
fun interface IntentStarter {
    fun start(intent: Intent)
}

/**
 * [ShellRunner] over Termux's RUN_COMMAND intent (PLAN §9.2.1). Every command is a background "app-shell" command:
 * `bash -c <cupcake.sh> cupcake <args>`. Termux returns the result through a PendingIntent to [TermuxResultReceiver].
 */
class TermuxShellRunner(
    private val context: Context,
    private val pkg: TermuxPackage,
    private val bus: TermuxResultBus,
    private val ids: IdGenerator,
    private val scope: CoroutineScope,
    private val starter: IntentStarter = IntentStarter { context.startForegroundService(it) }
) : ShellRunner {
    override suspend fun status(): ShellStatus = pkg.status()

    override suspend fun run(request: ShellRequest): ShellResult {
        val result = bus.register(request.id)
        try {
            start(request)
            val bundle = withTimeoutOrNull(request.timeoutMs + ANSWER_GRACE_MS) { result.await() }
            if (bundle == null) {
                sendKill(request.id)
                throw ShellUnavailable(ShellFailure.NO_ANSWER)
            }
            return parse(bundle)
        } catch (e: CancellationException) {
            // The command still runs; stop() may want its result for a little while.
            scope.launch {
                delay(KEEP_AFTER_CANCEL_MS)
                bus.forget(request.id)
            }
            throw e
        } catch (e: ShellUnavailable) {
            bus.forget(request.id)
            throw e
        }
    }

    override suspend fun stop(id: String, graceMs: Long): ShellResult? {
        val pending = bus.waiting(id)
        sendKill(id)
        val bundle = pending?.let { withTimeoutOrNull(graceMs) { it.await() } }
        bus.forget(id)
        return bundle?.let { runCatching { parse(it) }.getOrNull() }
    }

    private fun sendKill(id: String) {
        runCatching {
            start(ShellRequest(ids.newId(), listOf("kill", id), timeoutMs = KILL_TIMEOUT_MS), reply = false)
        }
    }

    private fun start(request: ShellRequest, reply: Boolean = true) {
        val intent =
            Intent(TermuxContract.ACTION)
                .setClassName(TermuxContract.PACKAGE, TermuxContract.SERVICE)
                .putExtra(TermuxContract.EXTRA_PATH, TermuxContract.BASH)
                .putExtra(
                    TermuxContract.EXTRA_ARGUMENTS,
                    (listOf("-c", ShellScript.text, "cupcake") + request.args).toTypedArray()
                )
                .putExtra(TermuxContract.EXTRA_WORKDIR, TermuxContract.HOME)
                .putExtra(TermuxContract.EXTRA_BACKGROUND, true)
                .putExtra(TermuxContract.EXTRA_RUNNER, TermuxContract.RUNNER_APP_SHELL)
                // Never the command: the label shows in Termux's notification.
                .putExtra(TermuxContract.EXTRA_LABEL, "Cupcake")
                .putExtra(TermuxContract.EXTRA_LOG_LEVEL, TermuxContract.LOG_LEVEL_OFF)
        request.stdin?.let { intent.putExtra(TermuxContract.EXTRA_STDIN, it) }
        if (reply) intent.putExtra(TermuxContract.EXTRA_PENDING_INTENT, replyIntent(request.id))
        try {
            starter.start(intent)
        } catch (e: SecurityException) {
            throw ShellUnavailable(ShellFailure.NEEDS_PERMISSION, e.message)
        } catch (e: IllegalStateException) {
            // Includes ForegroundServiceStartNotAllowedException.
            throw ShellUnavailable(ShellFailure.START_FAILED, e.message)
        } catch (e: IllegalArgumentException) {
            throw ShellUnavailable(ShellFailure.START_FAILED, e.message)
        }
    }

    private fun replyIntent(id: String): PendingIntent {
        val intent =
            Intent(context, TermuxResultReceiver::class.java)
                .setIdentifier(id)
                .putExtra(TermuxResultReceiver.EXTRA_REQUEST_ID, id)
        // Mutable so Termux can fill in the result; explicit, as Android 14+ requires for mutable intents.
        return PendingIntent.getBroadcast(
            context,
            0,
            intent,
            PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_ONE_SHOT or PendingIntent.FLAG_UPDATE_CURRENT
        )
    }

    companion object {
        /** Extra time for Termux to start and answer, beyond the command's own limit. */
        const val ANSWER_GRACE_MS = 30_000L
        const val KEEP_AFTER_CANCEL_MS = 5_000L
        private const val KILL_TIMEOUT_MS = 10_000L

        /** Termux's result bundle; throws [ShellUnavailable] when Termux reports it could not run the command. */
        fun parse(bundle: Bundle): ShellResult {
            val err = bundle.getInt(TermuxContract.RESULT_ERR, TermuxContract.ERR_NONE)
            if (err != TermuxContract.ERR_NONE) {
                val message = bundle.getString(TermuxContract.RESULT_ERRMSG).orEmpty()
                throw ShellUnavailable(failureOf(message), message.take(500))
            }
            val stdout = bundle.getString(TermuxContract.RESULT_STDOUT).orEmpty()
            val stderr = bundle.getString(TermuxContract.RESULT_STDERR).orEmpty()
            val outLength = bundle.getString(TermuxContract.RESULT_STDOUT_LENGTH)?.toIntOrNull()
            val errLength = bundle.getString(TermuxContract.RESULT_STDERR_LENGTH)?.toIntOrNull()
            val exit = if (bundle.containsKey(TermuxContract.RESULT_EXIT_CODE)) {
                bundle.getInt(TermuxContract.RESULT_EXIT_CODE)
            } else {
                null
            }
            return ShellResult(
                exitCode = exit,
                stdout = stdout,
                stderr = stderr,
                truncatedByHost = (outLength ?: 0) > stdout.length || (errLength ?: 0) > stderr.length
            )
        }

        fun failureOf(errmsg: String): ShellFailure = when {
            "allow-external-apps" in errmsg -> ShellFailure.EXTERNAL_APPS_OFF

            listOf("No such file", "does not exist", "not executable", "not found").any { errmsg.contains(it, true) } ->
                ShellFailure.NOT_SET_UP

            else -> ShellFailure.REJECTED
        }
    }
}
