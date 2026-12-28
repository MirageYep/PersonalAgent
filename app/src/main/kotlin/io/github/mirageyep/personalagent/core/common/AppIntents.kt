package io.github.mirageyep.personalagent.core.common

/** Actions and extras of the intents that notifications, the Quick Settings tile and shortcuts open Cupcake with. */
object AppIntents {
    const val ACTION_OPEN_CHAT = "io.github.mirageyep.personalagent.action.OPEN_CHAT"
    const val ACTION_OPEN_TASKS = "io.github.mirageyep.personalagent.action.OPEN_TASKS"
    const val EXTRA_CONVERSATION_ID = "conversation_id"
    const val EXTRA_MESSAGE_ID = "message_id"

    /** With the number of the question, never its text: other apps can send this too. */
    const val ACTION_CHECK_IN = "io.github.mirageyep.personalagent.action.CHECK_IN"
    const val EXTRA_QUESTION = "question"

    /** Both `shortcuts.xml` use the same text. */
    const val ACTION_SWITCH_MODEL = "io.github.mirageyep.personalagent.action.SWITCH_MODEL"
}
