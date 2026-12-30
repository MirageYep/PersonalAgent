package io.github.mirageyep.personalagent.data.media

import android.Manifest.permission.READ_EXTERNAL_STORAGE
import android.Manifest.permission.READ_MEDIA_IMAGES
import android.Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED
import android.app.Application
import android.content.ContentProvider
import android.content.ContentResolver
import android.content.ContentValues
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.Bundle
import android.provider.MediaStore
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import io.github.mirageyep.personalagent.domain.media.PhotoAccess
import io.github.mirageyep.personalagent.domain.media.RecentPhoto
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(application = Application::class)
class MediaStorePhotosTest {
    private val app: Application = ApplicationProvider.getApplicationContext()
    private val photos = MediaStorePhotos(app, Dispatchers.Unconfined)

    /** Android's index: more rows than were asked for, as a phone may answer that does not know the limit. */
    class Index : ContentProvider() {
        var asked: Bundle? = null
        var fails = false

        override fun onCreate() = true

        override fun query(
            uri: Uri,
            columns: Array<String>?,
            args: Bundle?,
            signal: android.os.CancellationSignal?
        ): Cursor {
            if (fails) throw SecurityException("taken back")
            asked = args
            return MatrixCursor(columns).apply { for (id in 9 downTo 1) addRow(arrayOf<Any>(id, 1_000 + id)) }
        }

        override fun query(uri: Uri, c: Array<String>?, s: String?, a: Array<String>?, o: String?): Cursor? = null

        override fun getType(uri: Uri): String? = null

        override fun insert(uri: Uri, values: ContentValues?): Uri? = null

        override fun delete(uri: Uri, selection: String?, args: Array<String>?) = 0

        override fun update(uri: Uri, values: ContentValues?, selection: String?, args: Array<String>?) = 0
    }

    private val index = Robolectric.buildContentProvider(Index::class.java).create(MediaStore.AUTHORITY).get()

    @Test
    fun `the newest come first, and no more than were asked for`() = runTest {
        shadowOf(app).grantPermissions(READ_MEDIA_IMAGES)
        val images = MediaStore.Images.Media.EXTERNAL_CONTENT_URI
        assertThat(photos.newest(2))
            .containsExactly(RecentPhoto("$images/9", 1_009_000), RecentPhoto("$images/8", 1_008_000)).inOrder()
        val asked = checkNotNull(index.asked)
        assertThat(asked.getInt(ContentResolver.QUERY_ARG_LIMIT)).isEqualTo(2)
        // With two sort columns and one direction, a real phone began with the oldest.
        assertThat(asked.getString(ContentResolver.QUERY_ARG_SQL_SORT_ORDER)).isEqualTo("date_added DESC, _id DESC")
        assertThat(asked.keySet()).doesNotContain(ContentResolver.QUERY_ARG_SORT_COLUMNS)
    }

    @Test
    fun `without access the index is not asked, and losing it is no crash`() = runTest {
        assertThat(photos.access()).isEqualTo(PhotoAccess.NONE)
        assertThat(photos.newest(5)).isEmpty()
        assertThat(index.asked).isNull()
        shadowOf(app).grantPermissions(READ_MEDIA_VISUAL_USER_SELECTED)
        assertThat(photos.access()).isEqualTo(PhotoAccess.SOME)
        index.fails = true
        assertThat(photos.newest(5)).isEmpty()
        shadowOf(app).grantPermissions(READ_MEDIA_IMAGES)
        assertThat(photos.access()).isEqualTo(PhotoAccess.ALL)
    }

    @Test
    @Config(sdk = [31])
    fun `before Android 13 it is the permission for the whole storage`() {
        assertThat(photos.access()).isEqualTo(PhotoAccess.NONE)
        shadowOf(app).grantPermissions(READ_EXTERNAL_STORAGE)
        assertThat(photos.access()).isEqualTo(PhotoAccess.ALL)
    }
}
