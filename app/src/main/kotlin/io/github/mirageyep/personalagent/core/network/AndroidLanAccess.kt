package io.github.mirageyep.personalagent.core.network

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import io.github.mirageyep.personalagent.domain.llm.HostKind
import io.github.mirageyep.personalagent.domain.llm.LanAccess
import io.github.mirageyep.personalagent.domain.llm.UrlPolicy

/**
 * Android 17 (API 37) blocks LAN connections for apps targeting 37 until ACCESS_LOCAL_NETWORK is granted
 * (PLAN §3.5). Loopback is never blocked; nothing is requested below API 37.
 */
class AndroidLanAccess(private val context: Context) : LanAccess {
    override fun isBlocked(host: String): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.CINNAMON_BUN) return false
        if (UrlPolicy.hostKind(host) != HostKind.PRIVATE) return false
        return context.checkSelfPermission(Manifest.permission.ACCESS_LOCAL_NETWORK) !=
            PackageManager.PERMISSION_GRANTED
    }
}
