package io.github.mirageyep.personalagent.domain.chat

import io.github.mirageyep.personalagent.domain.model.ToolKind
import io.github.mirageyep.personalagent.domain.tools.AskReason
import io.github.mirageyep.personalagent.domain.tools.ToolPreview

/** The user's answer on an approval card. */
enum class ApprovalDecision { ALLOW_ONCE, ALLOW_IN_THREAD, DENY }

/** A tool call that waits for approval or is running, per conversation. */
data class ToolActivity(
    val messageId: String,
    val callId: String,
    val toolName: String,
    val kind: ToolKind,
    val state: State,
    val preview: ToolPreview,
    val since: Long,
    /** Why a waiting call asks although its policy would let it run. */
    val askReason: AskReason? = null
) {
    enum class State { WAITING, RUNNING }
}
