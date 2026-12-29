package io.github.mirageyep.personalagent.domain.chat

import io.github.mirageyep.personalagent.domain.llm.MidChat
import io.github.mirageyep.personalagent.domain.llm.MidChatSupport
import io.github.mirageyep.personalagent.domain.model.ReasoningEffort
import java.security.MessageDigest

/**
 * How the requests of a chat begin, and how its answers were written (PLAN §9.6.7). A new level or persona is said where
 * it happens only as long as this is known; without a record the chat begins anew, as it always did.
 *
 * In memory only, because the provider's cache lives an hour at most, and without any text: a persona is read from the
 * database for every request, so what was edited or deleted is not sent again.
 */
class ChatOpenings {
    /** [persona]: a hash of the persona's text, which shows an edit. */
    data class Choice(val personaId: String?, val persona: String, val level: ReasoningEffort)

    data class Opening(
        /** A hash of what stands before the first answer. */
        val head: String,
        /** The level as sent at the top. Null: none was sent. */
        val effort: ReasoningEffort?,
        val start: Choice,
        /** By the id of the answer: settings belong to it, because one question can have several answers. */
        val answers: Map<String, Choice>,
        /** When the last request that was answered went out. */
        val sentAt: Long
    ) {
        /** The settings of those of [ids] that are known. */
        fun choices(ids: List<String>): List<Choice> = ids.mapNotNull(answers::get)
    }

    private val openings =
        object : LinkedHashMap<Pair<String, String>, Opening>(16, 0.75f, true) {
            override fun removeEldestEntry(eldest: Map.Entry<Pair<String, String>, Opening>) = size > KEPT
        }

    @Synchronized
    fun of(conversationId: String, modelRef: String): Opening? = openings[conversationId to modelRef]

    /** Keeps the [KEPT] used last. */
    @Synchronized
    fun put(conversationId: String, modelRef: String, opening: Opening) {
        openings[conversationId to modelRef] = opening
    }

    @Synchronized
    fun clear() = openings.clear()

    companion object {
        const val KEPT = 20

        /** SHA-256 over [parts], each with its length, so that nothing can move from one to the next unseen. */
        fun hash(vararg parts: String): String {
            val digest = MessageDigest.getInstance("SHA-256")
            parts.forEach { digest.update("${it.length}:$it".toByteArray()) }
            return digest.digest().joinToString("") { "%02x".format(it) }
        }
    }
}

/**
 * Whether [now] can be said in a chat that began like this. [answers]: those in the path. [continued]: the answer that
 * goes on after a pause, else null. The coordinator checks the rest: the personas' texts and the head.
 */
fun ChatOpenings.Opening.goesOn(
    now: ChatOpenings.Choice,
    answers: List<String>,
    continued: String?,
    support: MidChatSupport,
    at: Long
): Boolean {
    if (continued != null) {
        // Nothing can change inside an answer. If nothing did, it is the same request again, however long it paused.
        if (this.answers[continued] != now) return false
    } else if (at - sentAt !in 0..support.lifetimeMs) {
        return false
    }
    val all = choices(answers) + start + now
    val levels = all.mapTo(HashSet()) { it.level }
    val personas = all.mapTo(HashSet()) { it.personaId to it.persona }
    return (levels.size == 1 || (support.level && MidChat.LEVELS.containsAll(levels))) &&
        (personas.size == 1 || support.persona)
}
