package io.github.mirageyep.personalagent.domain.media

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

    /** Deletes files not in [used] that were last written before [olderThan]. Returns how many. */
    suspend fun deleteUnused(used: Set<String>, olderThan: Long): Int
}
