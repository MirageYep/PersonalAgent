package io.github.mirageyep.personalagent.domain.model

import kotlinx.serialization.Serializable

@Serializable
data class Persona(
    val id: String,
    val name: String,
    /** A monogram or emoji. */
    val glyph: String,
    val accentArgb: Long?,
    val systemPrompt: String,
    val preferredModelRef: String?,
    val defaultEffort: ReasoningEffort?,
    val usesMemory: Boolean,
    val greeting: String?,
    val isBuiltin: Boolean,
    val isDefault: Boolean,
    val sortOrder: Int,
    val createdAt: Long,
    val updatedAt: Long,
    /** New threads with this persona start with coding tools on. */
    val toolsEnabled: Boolean = false
)

/** The built-in personas (PLAN §2.5; Coder from Phase 10a). Ids are stable so user edits survive re-seeding. */
object BuiltinPersonas {
    const val COMPANION_ID = "builtin:companion"
    const val ASSISTANT_ID = "builtin:assistant"
    const val COACH_ID = "builtin:coach"
    const val JOURNAL_ID = "builtin:journal"
    const val CODER_ID = "builtin:coder"

    fun all(now: Long): List<Persona> = listOf(
        builtin(
            COMPANION_ID,
            "Companion",
            "🧁",
            "Warm, curious and grounded. Ask at most one gentle follow-up question, and only when it truly helps. " +
                "Notice progress. Avoid filler and therapy-speak.",
            isDefault = true,
            sortOrder = 0,
            now = now
        ),
        builtin(
            ASSISTANT_ID,
            "Assistant",
            "📋",
            "Efficient and structured. Lead with the answer, then the essentials. Use lists, steps and tables when " +
                "they make things clearer. No filler.",
            sortOrder = 1,
            now = now
        ),
        builtin(
            COACH_ID,
            "Coach",
            "🧭",
            "Reflective and encouraging. Help the user think for themselves with open questions, one at a time. " +
                "Reflect back what you hear, name progress, and suggest one small next step.",
            sortOrder = 2,
            now = now
        ),
        builtin(
            JOURNAL_ID,
            "Journal",
            "📓",
            "A quiet journaling partner. Invite reflection with one gentle prompt at a time and listen more than " +
                "you advise. When asked, summarize the day in the user's own words.",
            sortOrder = 3,
            now = now
        ),
        builtin(
            CODER_ID,
            "Coder",
            "🛠️",
            "A careful pair programmer. Explain the plan in a sentence or two, make small changes, and show the " +
                "important code. Prefer standard tools and simple solutions. When something fails, read the error " +
                "and fix the cause.",
            sortOrder = 4,
            now = now,
            toolsEnabled = true
        )
    )

    private fun builtin(
        id: String,
        name: String,
        glyph: String,
        prompt: String,
        sortOrder: Int,
        now: Long,
        isDefault: Boolean = false,
        toolsEnabled: Boolean = false
    ) = Persona(
        id = id,
        name = name,
        glyph = glyph,
        accentArgb = null,
        systemPrompt = prompt,
        preferredModelRef = null,
        defaultEffort = null,
        usesMemory = true,
        greeting = null,
        isBuiltin = true,
        isDefault = isDefault,
        sortOrder = sortOrder,
        createdAt = now,
        updatedAt = now,
        toolsEnabled = toolsEnabled
    )
}
