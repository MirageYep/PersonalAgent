package io.github.mirageyep.personalagent.domain.chat

import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

/** Unsent text by chat. In memory only, never on disk: gone with the process. */
@Singleton
class ChatDrafts
@Inject
constructor() {
    private val texts = ConcurrentHashMap<String, String>()

    fun of(conversationId: String): String = texts[conversationId].orEmpty()

    /** An empty [text] removes it. */
    fun keep(conversationId: String, text: String) {
        if (text.isEmpty()) texts.remove(conversationId) else texts[conversationId] = text
    }

    fun clear() = texts.clear()
}
