package io.github.mirageyep.personalagent.data.media

import android.content.Context
import android.provider.OpenableColumns
import androidx.core.net.toUri
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.mirageyep.personalagent.core.common.IoDispatcher
import io.github.mirageyep.personalagent.domain.media.TextFile
import io.github.mirageyep.personalagent.domain.media.TextFileReader
import io.github.mirageyep.personalagent.domain.media.TextFileReader.Result
import io.github.mirageyep.personalagent.domain.media.TextFiles
import java.io.IOException
import javax.inject.Inject
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext

/** Reads a picked document through the content resolver. Nothing is copied: the text goes into the message. */
class ContentTextFileReader
@Inject
constructor(
    @param:ApplicationContext private val context: Context,
    @param:IoDispatcher private val io: CoroutineDispatcher
) : TextFileReader {
    override suspend fun read(uri: String): Result = withContext(io) {
        val resolver = context.contentResolver
        val parsed = uri.toUri()
        try {
            val name =
                resolver.query(parsed, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                    if (c.moveToFirst()) c.getString(0) else null
                } ?: parsed.lastPathSegment ?: "file"
            val bytes =
                resolver.openInputStream(parsed)?.use { input ->
                    // One byte more than allowed tells a file that is too large from one that just fits.
                    TextFiles.readAtMost(input, TextFiles.MAX_BYTES + 1)
                } ?: return@withContext Result.Unreadable
            if (bytes.size > TextFiles.MAX_BYTES) return@withContext Result.TooLarge(name)
            val text = TextFiles.decode(bytes) ?: return@withContext Result.NotText(name)
            val mime = resolver.getType(parsed)?.takeIf { it.startsWith("text/") } ?: "text/plain"
            Result.Ok(TextFile(name, mime, text))
        } catch (e: IOException) {
            Result.Unreadable
        } catch (e: SecurityException) {
            Result.Unreadable
        } catch (e: IllegalArgumentException) {
            Result.Unreadable
        }
    }
}
