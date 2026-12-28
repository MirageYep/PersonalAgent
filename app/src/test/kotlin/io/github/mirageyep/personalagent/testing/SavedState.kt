package io.github.mirageyep.personalagent.testing

import androidx.compose.runtime.State

/** Everything in the state that Compose saves; its containers do not print what is in them. */
fun textOf(value: Any?): String = when (value) {
    is Map<*, *> -> value.entries.joinToString { "${textOf(it.key)}=${textOf(it.value)}" }
    is Iterable<*> -> value.joinToString { textOf(it) }
    is Array<*> -> value.joinToString { textOf(it) }
    is State<*> -> textOf(value.value)
    else -> value.toString()
}
