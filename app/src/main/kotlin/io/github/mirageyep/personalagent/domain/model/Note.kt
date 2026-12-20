package io.github.mirageyep.personalagent.domain.model

import kotlinx.serialization.Serializable

/**
 * A note the user keeps in Cupcake (PLAN §9.3.5), written by the user or by the `save_note` tool. Backups store it as
 * it is: never rename a field.
 */
@Serializable
data class Note(
    val id: String,
    val title: String,
    val body: String,
    /** The chat that saved it, if any; cleared when that chat is deleted. */
    val sourceConversationId: String? = null,
    /** The reply that saved it, if any. */
    val sourceMessageId: String? = null,
    val createdAt: Long,
    val updatedAt: Long
) {
    companion object {
        const val MAX_TITLE_CHARS = 100
        const val MAX_BODY_CHARS = 20_000
    }
}
