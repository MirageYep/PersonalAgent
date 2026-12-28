package io.github.mirageyep.personalagent.domain.chat

import io.github.mirageyep.personalagent.domain.model.Message
import io.github.mirageyep.personalagent.domain.model.MessagePart
import io.github.mirageyep.personalagent.domain.model.MessageRole
import io.github.mirageyep.personalagent.domain.model.PartType

/** Which entries of the journal the summary takes in next (PLAN §9.5.3). */
object SummaryCut {
    /** A fold starts when what is sent whole is larger than this many tokens. */
    const val START_TOKENS = 24_000

    /** What [Message]s of [path] follow the summary up to [throughId]. All of them when that is on another branch. */
    fun after(path: List<Message>, throughId: String?): List<Message> {
        val fold = path.indexOfFirst { it.id == throughId }
        // The question to answer always goes out whole.
        return if (fold in 0 until path.lastIndex) path.drop(fold + 1) else path
    }

    /**
     * The entries to fold, oldest first, or none: all but the newest third. The cut lies before a message of the user
     * and never touches the last exchange. [room]: the tokens the chat's model has for messages.
     */
    fun toFold(path: List<Message>, throughId: String?, room: Int): List<Message> {
        val rest = after(path, throughId)
        val limit = minOf(START_TOKENS.toLong(), room.coerceAtLeast(0) * 3L / 4)
        val runs = rest.filter { it.taskId != null }.mapTo(HashSet()) { it.id }
        val sizes = rest.map { size(it, short = it.id in runs || it.parentId in runs).toLong() }
        if (sizes.sum() <= limit) return emptyList()
        val lastExchange = rest.indexOfLast { it.role == MessageRole.USER && it.taskId == null }
        var kept = 0L
        var cut = lastExchange
        for (i in rest.indices.reversed()) {
            kept += sizes[i]
            if (kept > limit / 3) break
            if (i < lastExchange && rest[i].role == MessageRole.USER) cut = i
        }
        return rest.take(cut.coerceAtLeast(0))
    }

    /** Roughly what a message adds to a request. [short]: only the text of a run goes along. */
    private fun size(message: Message, short: Boolean): Int = if (short) {
        ContextWindowPlanner.estimateText(message.answer())
    } else {
        message.parts.sumOf(::size)
    }

    private fun size(part: MessagePart): Int = when (part.type) {
        PartType.IMAGE -> ContextWindowPlanner.IMAGE_TOKENS
        PartType.THINKING -> 0
        else -> ContextWindowPlanner.estimateText(part.text.orEmpty() + part.toolArgsJson.orEmpty())
    }
}
