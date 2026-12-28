package io.github.mirageyep.personalagent.testing

import android.app.Activity
import io.github.mirageyep.personalagent.core.ui.LockAnswer
import io.github.mirageyep.personalagent.core.ui.LockCheck
import kotlinx.coroutines.CompletableDeferred

/** A prompt that waits until the test says what the user did. */
class FakeLockCheck : LockCheck {
    var screenLock = true

    /** The titles of all prompts so far. */
    val asked = mutableListOf<String>()
    private var open = CompletableDeferred<LockAnswer>()

    override fun possible() = screenLock

    override suspend fun ask(activity: Activity, title: String): LockAnswer {
        asked += title
        open = CompletableDeferred()
        return open.await()
    }

    fun answer(answer: LockAnswer) = open.complete(answer)
}
