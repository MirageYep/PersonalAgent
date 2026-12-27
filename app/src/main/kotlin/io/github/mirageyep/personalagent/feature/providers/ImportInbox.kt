package io.github.mirageyep.personalagent.feature.providers

import io.github.mirageyep.personalagent.core.common.IdGenerator
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Hands text to the import page in memory (PLAN §9.4.24). Android writes the back stack to disk, so it holds only an id:
 * a link can contain an API key, and a paste whatever was on the clipboard. There is one entry, the newest, and it is
 * gone once it was taken or the app's process ended.
 */
@Singleton
class ImportInbox
@Inject
constructor(private val ids: IdGenerator) {
    private var entry: Pair<String, String>? = null

    /** Returns the id under which [take] gives [text] back. */
    @Synchronized
    fun put(text: String): String = ids.newId().also { entry = it to text }

    /** The text, once. */
    @Synchronized
    fun take(id: String): String? = entry?.takeIf { it.first == id }?.second?.also { entry = null }
}
