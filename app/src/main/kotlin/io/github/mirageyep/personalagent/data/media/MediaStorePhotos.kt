package io.github.mirageyep.personalagent.data.media

import android.Manifest
import android.content.ContentResolver
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.mirageyep.personalagent.core.common.IoDispatcher
import io.github.mirageyep.personalagent.domain.media.PhotoAccess
import io.github.mirageyep.personalagent.domain.media.RecentPhoto
import io.github.mirageyep.personalagent.domain.media.RecentPhotos
import javax.inject.Inject
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext

/** Asks Android's index of the pictures on the phone. */
class MediaStorePhotos
@Inject
constructor(
    @param:ApplicationContext private val context: Context,
    @param:IoDispatcher private val io: CoroutineDispatcher
) : RecentPhotos {
    override fun access(): PhotoAccess {
        fun granted(permission: String) = context.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED
        return when {
            Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ->
                if (granted(Manifest.permission.READ_EXTERNAL_STORAGE)) PhotoAccess.ALL else PhotoAccess.NONE

            granted(Manifest.permission.READ_MEDIA_IMAGES) -> PhotoAccess.ALL

            Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE &&
                granted(Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED) -> PhotoAccess.SOME

            else -> PhotoAccess.NONE
        }
    }

    override suspend fun newest(limit: Int): List<RecentPhoto> = withContext(io) {
        // Without it Android would answer with the pictures that Cupcake itself saved.
        if (access() == PhotoAccess.NONE) return@withContext emptyList()
        val images = MediaStore.Images.Media.EXTERNAL_CONTENT_URI
        val order =
            Bundle().apply {
                // Written out: of several sort columns, Android applies the direction only to the last.
                putString(
                    ContentResolver.QUERY_ARG_SQL_SORT_ORDER,
                    "${MediaStore.Images.Media.DATE_ADDED} DESC, ${MediaStore.Images.Media._ID} DESC"
                )
                putInt(ContentResolver.QUERY_ARG_LIMIT, limit)
            }
        val columns = arrayOf(MediaStore.Images.Media._ID, MediaStore.Images.Media.DATE_ADDED)
        try {
            context.contentResolver.query(images, columns, order, null)?.use { rows ->
                buildList {
                    while (size < limit && rows.moveToNext()) {
                        val uri = ContentUris.withAppendedId(images, rows.getLong(0))
                        add(RecentPhoto(uri.toString(), rows.getLong(1) * 1_000))
                    }
                }
            }.orEmpty()
        } catch (e: RuntimeException) {
            emptyList() // The access was taken back a moment ago, or this phone's index does not answer.
        }
    }
}
