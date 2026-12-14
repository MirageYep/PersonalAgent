package io.github.mirageyep.personalagent.data.media

import android.content.Context
import android.graphics.ImageDecoder
import androidx.core.net.toUri
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.mirageyep.personalagent.core.common.IdGenerator
import io.github.mirageyep.personalagent.core.common.IoDispatcher
import io.github.mirageyep.personalagent.domain.media.Attachment
import io.github.mirageyep.personalagent.domain.media.AttachmentStore
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.Base64
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext

@Singleton
class FileAttachmentStore
@Inject
constructor(
    @param:ApplicationContext private val context: Context,
    private val ids: IdGenerator,
    @param:IoDispatcher private val io: CoroutineDispatcher
) : AttachmentStore {
    private val dir: File get() = File(context.filesDir, "attachments").apply { mkdirs() }

    override suspend fun import(uri: String): Attachment? = withContext(io) {
        val file = File(dir, "${ids.newId()}.jpg")
        try {
            val source = ImageDecoder.createSource(context.contentResolver, uri.toUri())
            val size = ImageProcessor.process(source, file)
            Attachment(file.name, "image/jpeg", size.width, size.height)
        } catch (e: IOException) {
            file.delete()
            null
        } catch (e: SecurityException) {
            file.delete() // the picker's permission is gone
            null
        }
    }

    override suspend fun readBase64(path: String): String? = withContext(io) {
        try {
            Base64.getEncoder().encodeToString(resolve(path).readBytes())
        } catch (e: IOException) {
            null
        }
    }

    override fun absolutePath(path: String): String = resolve(path).absolutePath

    override suspend fun delete(paths: Collection<String>) = withContext(io) { paths.forEach { resolve(it).delete() } }

    override suspend fun copyTo(path: String, out: OutputStream): Boolean = withContext(io) {
        val file = resolve(path)
        if (!file.isFile) return@withContext false
        file.inputStream().use { it.copyTo(out) }
        true
    }

    override suspend fun addFile(path: String, input: InputStream, maxBytes: Long): Boolean = withContext(io) {
        if (!path.matches(FILE_NAME)) return@withContext false
        val target = resolve(path)
        if (target.exists()) return@withContext true
        val partial = File(dir, "$path.part")
        try {
            val complete = partial.outputStream().use { out -> input.copyCapped(out, maxBytes) }
            complete && partial.renameTo(target)
        } finally {
            partial.delete()
        }
    }

    private fun InputStream.copyCapped(out: OutputStream, maxBytes: Long): Boolean {
        val buffer = ByteArray(16 * 1024)
        var total = 0L
        while (true) {
            val n = read(buffer)
            if (n < 0) return true
            total += n
            if (total > maxBytes) return false
            out.write(buffer, 0, n)
        }
    }

    override suspend fun deleteUnused(used: Set<String>, olderThan: Long): Int = withContext(io) {
        dir.listFiles().orEmpty().count { it.name !in used && it.lastModified() < olderThan && it.delete() }
    }

    /** Only plain file names are valid, so a stored path can never point outside the folder. */
    private fun resolve(path: String) = File(dir, File(path).name)

    private companion object {
        val FILE_NAME = Regex("[A-Za-z0-9-]{1,64}\\.jpg")
    }
}
