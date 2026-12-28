package io.github.mirageyep.personalagent.data.search

/** Hears of every change of the messages. Never waits and never throws, so no message is lost because of the index. */
interface MessageWatcher {
    /** Before a message is written. */
    fun saving(id: String) = Unit

    /** After it, also when that failed. Not [finished]: the reply is still being written. */
    fun saved(id: String, finished: Boolean) = Unit

    /** Messages went or changed in some other way. */
    fun changed() = Unit

    /** A backup came in. */
    fun restored() = Unit

    /** "Delete everything", after the chats are gone. */
    suspend fun clear() = Unit

    object None : MessageWatcher
}
