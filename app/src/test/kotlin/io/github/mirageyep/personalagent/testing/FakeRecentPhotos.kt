package io.github.mirageyep.personalagent.testing

import io.github.mirageyep.personalagent.domain.media.PhotoAccess
import io.github.mirageyep.personalagent.domain.media.RecentPhoto
import io.github.mirageyep.personalagent.domain.media.RecentPhotos

/** The pictures on a phone, and what Android lets Cupcake see of them. */
class FakeRecentPhotos : RecentPhotos {
    var access = PhotoAccess.NONE
    var photos = emptyList<RecentPhoto>()

    /** How many were asked for, each time they were read. */
    val asked = mutableListOf<Int>()

    override fun access() = access

    override suspend fun newest(limit: Int): List<RecentPhoto> {
        asked += limit
        return if (access == PhotoAccess.NONE) emptyList() else photos.take(limit)
    }
}
