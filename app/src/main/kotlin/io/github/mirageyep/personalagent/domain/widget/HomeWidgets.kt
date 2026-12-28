package io.github.mirageyep.personalagent.domain.widget

enum class WidgetKind { WRITE, DAY }

/** For the page in Settings. */
interface HomeWidgets {
    /** The home screen app places widgets when asked. Read again whenever the page comes back. */
    val canAdd: Boolean

    /** Asks for it; the home screen app may ask the user. False if it cannot. */
    fun add(kind: WidgetKind): Boolean
}
