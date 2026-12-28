package io.github.mirageyep.personalagent.core.common

import javax.inject.Qualifier
import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid

/** Injected so tests are deterministic. */
fun interface Clock {
    fun now(): Long
}

object SystemClock : Clock {
    override fun now(): Long = System.currentTimeMillis()
}

/** Time since the phone started, for spans. Unlike [Clock] nobody can set it. */
fun interface ElapsedTime {
    fun now(): Long
}

fun interface IdGenerator {
    fun newId(): String
}

@OptIn(ExperimentalUuidApi::class)
object UuidGenerator : IdGenerator {
    override fun newId(): String = Uuid.random().toString()
}

@Qualifier
@Retention(AnnotationRetention.BINARY)
annotation class IoDispatcher

@Qualifier
@Retention(AnnotationRetention.BINARY)
annotation class DefaultDispatcher

/** A CoroutineScope that lives as long as the app (for work that must outlive a screen). */
@Qualifier
@Retention(AnnotationRetention.BINARY)
annotation class ApplicationScope

/** The first [max] characters of [text], without cutting an emoji in half. */
fun cutText(text: String, max: Int): String = text.take(max).dropLastWhile { it.isHighSurrogate() }
