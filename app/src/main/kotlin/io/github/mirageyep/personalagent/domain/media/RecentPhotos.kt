package io.github.mirageyep.personalagent.domain.media

/** What Android lets Cupcake see of the pictures on the phone. */
enum class PhotoAccess {
    NONE,

    /** Only those the user picked for it (Android 14+). */
    SOME,
    ALL
}

/** A picture on the phone. [savedAt] is when it came there, in milliseconds. */
data class RecentPhoto(val uri: String, val savedAt: Long)

/** The newest pictures on the phone, to attach one with a tap. They are only looked at, and only while that is shown. */
interface RecentPhotos {
    fun access(): PhotoAccess

    /** The newest first; empty without access. */
    suspend fun newest(limit: Int): List<RecentPhoto>
}
