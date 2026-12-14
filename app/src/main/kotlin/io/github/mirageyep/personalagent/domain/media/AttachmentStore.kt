package io.github.mirageyep.personalagent.domain.media

import java.io.InputStream
import java.io.OutputStream

/** An image stored in the app's private files. [path] is relative to the store. */
data class Attachment(val path: String, val mimeType: String, val width: Int, val height: Int)

interface AttachmentStore {
    /**
     * Copies the image at [uri] into the store, scaled down and re-encoded so that no metadata (location, camera)
     * survives. Null when it cannot be read as an image.
     */
    suspend fun import(uri: String): Attachment?

    /** File contents as Base64 for a model request; null when the file is gone. */
    suspend fun readBase64(path: String): String?

    /** Absolute location, for display and sharing. */
    fun absolutePath(path: String): String

    suspend fun delete(paths: Collection<String>)

    /** Writes the stored file to [out], which stays open. False when the file is gone. */
    suspend fun copyTo(path: String, out: OutputStream): Boolean

    /**
     * Stores a file from a backup under its old name. An existing file is kept. False when the name is not one this
     * store creates, or when [input] is longer than [maxBytes].
     */
    suspend fun addFile(path: String, input: InputStream, maxBytes: Long): Boolean

    /** Deletes files not in [used] that were last written before [olderThan]. Returns how many. */
    suspend fun deleteUnused(used: Set<String>, olderThan: Long): Int
}
