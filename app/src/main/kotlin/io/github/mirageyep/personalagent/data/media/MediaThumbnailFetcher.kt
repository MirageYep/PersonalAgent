package io.github.mirageyep.personalagent.data.media

import android.content.Context
import android.os.CancellationSignal
import android.util.Size
import coil3.ImageLoader
import coil3.Uri
import coil3.asImage
import coil3.decode.DataSource
import coil3.fetch.FetchResult
import coil3.fetch.Fetcher
import coil3.fetch.ImageFetchResult
import coil3.request.Options
import coil3.size.pxOrElse
import coil3.toAndroidUri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.job
import kotlinx.coroutines.withContext

/**
 * Pictures of Android's media index come as its own small previews. Those are kept by Android, so a row of them is there
 * at once, while decoding a dozen photos of the camera would take seconds.
 */
class MediaThumbnailFetcher private constructor(private val uri: Uri, private val options: Options) : Fetcher {
    override suspend fun fetch(): FetchResult = withContext(Dispatchers.IO) {
        val cancelled = CancellationSignal()
        val watch = coroutineContext.job.invokeOnCompletion { if (it != null) cancelled.cancel() }
        try {
            val size = Size(options.size.width.pxOrElse { EDGE }, options.size.height.pxOrElse { EDGE })
            val picture = options.context.contentResolver.loadThumbnail(uri.toAndroidUri(), size, cancelled)
            ImageFetchResult(picture.asImage(), isSampled = true, DataSource.DISK)
        } finally {
            watch.dispose()
        }
    }

    class Factory : Fetcher.Factory<Uri> {
        override fun create(data: Uri, options: Options, imageLoader: ImageLoader): Fetcher? =
            if (data.scheme == "content" && data.authority == "media") MediaThumbnailFetcher(data, options) else null
    }

    companion object {
        /** For a view that has not said how large it is. */
        private const val EDGE = 320

        /** The app's loader of pictures. */
        fun loader(context: Context): ImageLoader = ImageLoader.Builder(context).components { add(Factory()) }.build()
    }
}
