package io.github.mirageyep.personalagent.domain.chat

import io.github.mirageyep.personalagent.domain.model.Message
import io.github.mirageyep.personalagent.domain.model.MessageRole

/**
 * Branching conversation logic (PLAN §5 "Active path"). Messages form a tree through `parentId`;
 * siblings (same parent) are alternative variants from regenerate or edit. Pure functions, no I/O.
 */
object ThreadPath {
    /** The newest reply to one message, on whatever branch. */
    fun newestReply(all: List<Message>, to: String?): Message? =
        all.filter { it.parentId == to && it.role == MessageRole.ASSISTANT }.maxByOrNull { it.seq }

    private val newestFirst = compareByDescending<Message> { it.createdAt }.thenByDescending { it.seq }
    private val oldestFirst = compareBy<Message> { it.createdAt }.thenBy { it.seq }

    /**
     * The visible thread: root → [activeLeafId]. When the leaf is null or unknown, follows the newest
     * branch from the newest root.
     */
    fun compute(messages: List<Message>, activeLeafId: String?): List<Message> {
        if (messages.isEmpty()) return emptyList()
        val byId = messages.associateBy { it.id }
        val leaf = activeLeafId?.let(byId::get) ?: defaultLeafId(messages)?.let(byId::get) ?: return emptyList()
        val path = ArrayList<Message>()
        var current: Message? = leaf
        val seen = HashSet<String>()
        while (current != null && seen.add(current.id)) {
            path.add(current)
            current = current.parentId?.let(byId::get)
        }
        return path.asReversed()
    }

    /** Alternatives at the position of [messageId] (including itself), oldest first. */
    fun siblings(messages: List<Message>, messageId: String): List<Message> {
        val target = messages.firstOrNull { it.id == messageId } ?: return emptyList()
        return messages.filter { it.parentId == target.parentId }.sortedWith(oldestFirst)
    }

    /** The leaf reached from [startId] by always taking the most recently created child. */
    fun leafFrom(messages: List<Message>, startId: String): String {
        val children = messages.groupBy { it.parentId }
        var current = startId
        val seen = HashSet<String>()
        while (seen.add(current)) {
            val next = children[current]?.sortedWith(newestFirst)?.firstOrNull() ?: break
            current = next.id
        }
        return current
    }

    /** Leaf to activate when switching the variant at some position to [siblingId]. */
    fun switchVariant(messages: List<Message>, siblingId: String): String = leafFrom(messages, siblingId)

    /** [messageId] and everything below it (deleting a message cascades to its descendants). */
    fun descendants(messages: List<Message>, messageId: String): Set<String> {
        val children = messages.groupBy { it.parentId }
        val result = LinkedHashSet<String>()
        val queue = ArrayDeque(listOf(messageId))
        while (queue.isNotEmpty()) {
            val id = queue.removeFirst()
            if (result.add(id)) children[id]?.forEach { queue.add(it.id) }
        }
        return result
    }

    /**
     * Active leaf after deleting [deletedId]. If the active leaf survives it stays; otherwise the deepest
     * remaining ancestor (the deleted message's parent) becomes the leaf, or the newest remaining branch
     * when a root was deleted.
     */
    fun activeLeafAfterDeletion(messages: List<Message>, deletedId: String, activeLeafId: String?): String? {
        val removed = descendants(messages, deletedId)
        val remaining = messages.filterNot { it.id in removed }
        if (activeLeafId != null && activeLeafId !in removed &&
            remaining.any { it.id == activeLeafId }
        ) {
            return activeLeafId
        }
        val parentId = messages.firstOrNull { it.id == deletedId }?.parentId
        if (parentId != null && remaining.any { it.id == parentId }) return parentId
        return defaultLeafId(remaining)
    }

    private fun defaultLeafId(messages: List<Message>): String? {
        val root = messages.filter { it.parentId == null }.sortedWith(newestFirst).firstOrNull() ?: return null
        return leafFrom(messages, root.id)
    }
}
