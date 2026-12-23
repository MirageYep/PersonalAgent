package io.github.mirageyep.personalagent.core.common

/** Actions and extras of the intents that notifications, the Quick Settings tile and shortcuts open Cupcake with. */
object AppIntents {
    const val ACTION_OPEN_CHAT = "io.github.mirageyep.personalagent.action.OPEN_CHAT"
    const val ACTION_OPEN_TASKS = "io.github.mirageyep.personalagent.action.OPEN_TASKS"
    const val EXTRA_CONVERSATION_ID = "conversation_id"

    /** Both `shortcuts.xml` use the same text. */
    const val ACTION_SWITCH_MODEL = "io.github.mirageyep.personalagent.action.SWITCH_MODEL"
}
