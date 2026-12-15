package io.github.mirageyep.personalagent.domain.model

import kotlinx.serialization.Serializable

/** "About you": always injected into the system prompt unless the thread is incognito. All fields optional. */
@Serializable
data class UserProfile(
    val preferredName: String? = null,
    val pronouns: String? = null,
    val location: String? = null,
    /** IANA zone id; null means use the device zone. */
    val timeZoneId: String? = null,
    val occupation: String? = null,
    val interests: String? = null,
    val responseStyle: String? = null,
    val anythingElse: String? = null,
    /** The user's own language, in their words ("中文", "Deutsch"). Memories are written in it; null: the device's. */
    val language: String? = null
) {
    val isEmpty: Boolean
        get() =
            listOf(
                preferredName,
                pronouns,
                location,
                timeZoneId,
                occupation,
                interests,
                responseStyle,
                anythingElse,
                language
            )
                .all { it.isNullOrBlank() }
}
