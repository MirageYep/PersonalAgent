package io.github.mirageyep.personalagent.data.termux

import android.content.Context
import android.content.pm.PackageManager
import io.github.mirageyep.personalagent.domain.tools.shell.ShellReadiness
import io.github.mirageyep.personalagent.domain.tools.shell.ShellStatus

/** What can be told about Termux without running a command. Cheap; checked before every reply. */
class TermuxPackage(private val context: Context) {
    fun status(): ShellStatus {
        val pm = context.packageManager
        val info =
            try {
                pm.getPackageInfo(TermuxContract.PACKAGE, 0)
            } catch (e: PackageManager.NameNotFoundException) {
                return ShellStatus(ShellReadiness.NOT_INSTALLED)
            }
        val version = info.versionName
        val readiness =
            when {
                isPlayBuild(version, installer()) -> ShellReadiness.UNSUPPORTED_BUILD

                !isRecentEnough(version) -> ShellReadiness.TOO_OLD

                context.checkSelfPermission(TermuxContract.PERMISSION) != PackageManager.PERMISSION_GRANTED ->
                    ShellReadiness.NEEDS_PERMISSION

                else -> ShellReadiness.READY
            }
        return ShellStatus(readiness, version)
    }

    private fun installer(): String? = try {
        context.packageManager.getInstallSourceInfo(TermuxContract.PACKAGE).installingPackageName
    } catch (e: PackageManager.NameNotFoundException) {
        null
    }

    companion object {
        private val VERSION = Regex("^v?(\\d+)\\.(\\d+)(?:\\.(\\d+))?")

        /** The Google Play build lacks RUN_COMMAND results; it is installed by Play or named "googleplay…". */
        fun isPlayBuild(versionName: String?, installer: String?): Boolean =
            installer == "com.android.vending" || versionName?.startsWith("googleplay", ignoreCase = true) == true

        fun isRecentEnough(versionName: String?): Boolean {
            val m = VERSION.find(versionName.orEmpty()) ?: return false
            val parts = listOf(m.groupValues[1], m.groupValues[2], m.groupValues[3].ifEmpty { "0" }).map { it.toInt() }
            for (i in parts.indices) {
                if (parts[i] != TermuxContract.MIN_VERSION[i]) return parts[i] > TermuxContract.MIN_VERSION[i]
            }
            return true
        }
    }
}
