package io.github.mirageyep.personalagent.domain.chat

import io.github.mirageyep.personalagent.domain.model.Persona
import io.github.mirageyep.personalagent.domain.model.UserProfile
import java.time.DateTimeException
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** What the system prompt depends on. Nothing here changes from one message to the next. */
data class PromptContext(
    val persona: Persona?,
    val profile: UserProfile,
    val zone: ZoneId,
    val localeTag: String,
    /** Incognito threads get no personal data. */
    val incognito: Boolean
)

/**
 * Builds the system prompt and user turns (PLAN §4.11, golden-tested).
 *
 * The system prompt stays identical across a conversation and each user turn carries its own send time, so earlier
 * requests are always a prefix of later ones. Putting the clock in the system prompt would defeat provider prompt
 * caches and invalidate replayed thinking on every message (DEC-008).
 */
object PromptBuilder {
    private const val FALLBACK_PERSONA = "Cupcake"
    private val sentAtFormat = DateTimeFormatter.ofPattern("EEE, d MMM yyyy HH:mm", Locale.ENGLISH)

    fun system(context: PromptContext): String = buildString {
        val name = context.persona?.name?.trim().orEmpty().ifEmpty { FALLBACK_PERSONA }
        val user = context.profile.preferredName?.trim().orEmpty().takeIf { it.isNotEmpty() && !context.incognito }
        appendLine("You are $name, ${user?.let { "$it's" } ?: "the user's"} personal AI companion in the Cupcake app.")
        context.persona?.systemPrompt?.trim()?.takeIf { it.isNotEmpty() }?.let(::appendLine)
        appendLine(
            "Time zone: ${context.zone.id}. Locale: ${context.localeTag}. Each user message starts with the local " +
                "time it was sent, in <sent_at> tags. Use it when relevant; never mention or repeat the tags."
        )
        val about = if (context.incognito) emptyList() else profileLines(context.profile)
        if (about.isNotEmpty()) {
            appendLine("<about_user>")
            about.forEach(::appendLine)
            appendLine("</about_user>")
        }
        append(
            "Format: concise, warm, plain language; Markdown only when it helps (lists, tables, code). " +
                "Reply in the language the user writes in."
        )
    }

    fun userTurn(text: String, sentAt: Long, zone: ZoneId): String =
        "<sent_at>${sentAtFormat.format(Instant.ofEpochMilli(sentAt).atZone(zone))}</sent_at>\n$text"

    /** Tells a model without vision (or with too many images) that something is missing, so it does not guess. */
    fun imagesOmitted(count: Int): String =
        if (count == 1) "[1 image not included]\n" else "[$count images not included]\n"

    /** The profile's time zone when it is valid, otherwise the device's. */
    fun zone(profile: UserProfile, device: ZoneId = ZoneId.systemDefault()): ZoneId = try {
        profile.timeZoneId?.trim()?.takeIf { it.isNotEmpty() }?.let { ZoneId.of(it) } ?: device
    } catch (e: DateTimeException) {
        device
    }

    private fun profileLines(p: UserProfile): List<String> = listOf(
        "Name" to p.preferredName,
        "Pronouns" to p.pronouns,
        "Location" to p.location,
        "Occupation" to p.occupation,
        "Interests" to p.interests,
        "Preferred response style" to p.responseStyle,
        "Also" to p.anythingElse
    ).mapNotNull { (label, value) -> value?.trim()?.takeIf { it.isNotEmpty() }?.let { "$label: $it" } }
}
