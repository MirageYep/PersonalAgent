package io.github.mirageyep.personalagent.domain.model

import kotlinx.serialization.Serializable

/**
 * A mode (PLAN §9.4.23): persona, model and effort in one choice. Null means the default, so a mode gives the same
 * result whatever was chosen before. Backups store it as it is: never rename a field.
 */
@Serializable
data class ChatMode(
    val id: String,
    val name: String,
    val personaId: String? = null,
    /** The row id of a [ModelConfig]. */
    val modelRef: String? = null,
    val effort: ReasoningEffort? = null,
    val sortOrder: Int,
    val createdAt: Long,
    val updatedAt: Long
) {
    companion object {
        const val MAX_NAME_CHARS = 40
    }
}
