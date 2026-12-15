package io.github.mirageyep.personalagent.data.termux

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** Receives the PendingIntent Termux fills in with a command's result. Not exported. */
class TermuxResultReceiver : BroadcastReceiver() {
    internal var bus: TermuxResultBus = TermuxResultBus.shared

    override fun onReceive(context: Context, intent: Intent) {
        val id = intent.getStringExtra(EXTRA_REQUEST_ID) ?: return
        val result = intent.getBundleExtra(TermuxContract.RESULT) ?: return
        bus.complete(id, result)
    }

    companion object {
        const val EXTRA_REQUEST_ID = "io.github.mirageyep.personalagent.TERMUX_REQUEST_ID"
    }
}
