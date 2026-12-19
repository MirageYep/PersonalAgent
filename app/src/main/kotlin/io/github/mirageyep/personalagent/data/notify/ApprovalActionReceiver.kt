package io.github.mirageyep.personalagent.data.notify

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import dagger.hilt.android.AndroidEntryPoint
import io.github.mirageyep.personalagent.core.common.AppIntents
import io.github.mirageyep.personalagent.domain.chat.ApprovalDecision
import io.github.mirageyep.personalagent.domain.chat.GenerationCoordinator
import io.github.mirageyep.personalagent.domain.notify.Notifier
import javax.inject.Inject

/** Deny from an approval notification. Allowing always needs the app, where the card shows what would run. */
@AndroidEntryPoint
class ApprovalActionReceiver : BroadcastReceiver() {
    @Inject lateinit var coordinator: GenerationCoordinator

    @Inject lateinit var notifier: Notifier

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION_DENY) return
        val conversationId = intent.getStringExtra(AppIntents.EXTRA_CONVERSATION_ID) ?: return
        val callId = intent.getStringExtra(EXTRA_CALL_ID) ?: return
        // When nothing waits any more (decided in the app, or the process restarted), only the notification goes.
        if (!coordinator.decide(conversationId, callId, ApprovalDecision.DENY)) notifier.approvalEnded(conversationId)
    }

    companion object {
        const val ACTION_DENY = "io.github.mirageyep.personalagent.action.DENY_TOOL"
        const val EXTRA_CALL_ID = "call_id"
    }
}
