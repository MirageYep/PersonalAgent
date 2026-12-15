package io.github.mirageyep.personalagent.data.termux

/**
 * Termux's RUN_COMMAND intent, as defined in termux-app's `TermuxConstants` (checked against v0.118, 2026-12-14;
 * PLAN §9.2.1).
 */
internal object TermuxContract {
    const val PACKAGE = "com.termux"
    const val SERVICE = "com.termux.app.RunCommandService"
    const val ACTION = "com.termux.RUN_COMMAND"
    const val PERMISSION = "com.termux.permission.RUN_COMMAND"

    const val HOME = "/data/data/com.termux/files/home"
    const val BASH = "/data/data/com.termux/files/usr/bin/bash"

    const val EXTRA_PATH = "com.termux.RUN_COMMAND_PATH"
    const val EXTRA_ARGUMENTS = "com.termux.RUN_COMMAND_ARGUMENTS"
    const val EXTRA_STDIN = "com.termux.RUN_COMMAND_STDIN"
    const val EXTRA_WORKDIR = "com.termux.RUN_COMMAND_WORKDIR"
    const val EXTRA_BACKGROUND = "com.termux.RUN_COMMAND_BACKGROUND"
    const val EXTRA_RUNNER = "com.termux.RUN_COMMAND_RUNNER"
    const val EXTRA_LABEL = "com.termux.RUN_COMMAND_COMMAND_LABEL"
    const val EXTRA_LOG_LEVEL = "com.termux.RUN_COMMAND_BACKGROUND_CUSTOM_LOG_LEVEL"
    const val EXTRA_PENDING_INTENT = "com.termux.RUN_COMMAND_PENDING_INTENT"

    const val RUNNER_APP_SHELL = "app-shell"

    /** Off, so file contents never reach logcat. */
    const val LOG_LEVEL_OFF = "0"

    const val RESULT = "result"
    const val RESULT_STDOUT = "stdout"
    const val RESULT_STDOUT_LENGTH = "stdout_original_length"
    const val RESULT_STDERR = "stderr"
    const val RESULT_STDERR_LENGTH = "stderr_original_length"
    const val RESULT_EXIT_CODE = "exitCode"
    const val RESULT_ERR = "err"
    const val RESULT_ERRMSG = "errmsg"

    /** `Activity.RESULT_OK`: no internal error. */
    const val ERR_NONE = -1

    /** Results arrive from 0.109; app-shell runner and log level from 0.118. */
    val MIN_VERSION = listOf(0, 118, 0)
}
