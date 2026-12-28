package io.github.mirageyep.personalagent.feature.lock

import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.lifecycle.Lifecycle
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import dagger.Lazy
import dagger.hilt.android.testing.HiltAndroidRule
import dagger.hilt.android.testing.HiltAndroidTest
import dagger.hilt.android.testing.HiltTestApplication
import io.github.mirageyep.personalagent.HiltTestActivity
import io.github.mirageyep.personalagent.core.designsystem.theme.CupcakeTheme
import io.github.mirageyep.personalagent.core.ui.AppLock
import io.github.mirageyep.personalagent.core.ui.LockAnswer
import io.github.mirageyep.personalagent.domain.model.AppSettings
import io.github.mirageyep.personalagent.domain.repository.SettingsRepository
import io.github.mirageyep.personalagent.testing.FakeLockCheck
import javax.inject.Inject
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@HiltAndroidTest
@RunWith(AndroidJUnit4::class)
@Config(application = HiltTestApplication::class)
class LockScreenTest {
    @get:Rule(order = 0)
    val hilt = HiltAndroidRule(this)

    @get:Rule(order = 1)
    val rule = createAndroidComposeRule<HiltTestActivity>()

    @Inject lateinit var check: FakeLockCheck

    @Inject lateinit var settings: SettingsRepository

    /** Created after the settings are stored, like in a new process. */
    @Inject lateinit var lazyLock: Lazy<AppLock>

    private val lock get() = lazyLock.get()

    @Before
    fun setUp() = hilt.inject()

    private fun stored(): AppSettings = runBlocking { settings.settings.first() }

    private fun store(change: (AppSettings) -> AppSettings) = runBlocking { settings.update(change) }

    private fun awaitThat(condition: () -> Boolean) = rule.waitUntil(10_000) {
        rule.waitForIdle()
        condition()
    }

    private fun awaitState(state: AppLock.State) = awaitThat { lock.state == state }

    private fun showLockScreen() {
        store { it.copy(appLock = true) }
        rule.setContent { CupcakeTheme { LockRoute() } }
        awaitState(AppLock.State.LOCKED)
    }

    private fun showPage() {
        rule.setContent { CupcakeTheme { AppLockRoute(onBack = {}) } }
        rule.waitUntil(10_000) {
            rule.onAllNodes(isToggleable()).fetchSemanticsNodes().isNotEmpty()
        }
    }

    @Test
    fun `it asks once per start, and after that only with the button`() {
        showLockScreen()
        rule.onNodeWithText("Unlock").assertExists()
        assertThat(check.asked).containsExactly("Unlock Cupcake")
        rule.runOnIdle { check.answer(LockAnswer.Dismissed) }
        rule.waitForIdle()
        assertThat(lock.state).isEqualTo(AppLock.State.LOCKED)
        assertThat(check.asked).hasSize(1)

        // A prompt that only pauses the app does not make it ask again.
        rule.activityRule.scenario.moveToState(Lifecycle.State.STARTED)
        rule.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        rule.waitForIdle()
        assertThat(check.asked).hasSize(1)

        rule.onNodeWithText("Unlock").performClick()
        rule.waitForIdle()
        assertThat(check.asked).hasSize(2)
        rule.runOnIdle { check.answer(LockAnswer.Failed("Too many attempts. Try again later.")) }
        rule.onNodeWithText("Too many attempts. Try again later.").assertExists()
        assertThat(lock.state).isEqualTo(AppLock.State.LOCKED)

        // Coming to the front again does.
        rule.activityRule.scenario.moveToState(Lifecycle.State.CREATED)
        rule.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        rule.waitForIdle()
        assertThat(check.asked).hasSize(3)
        rule.runOnIdle { check.answer(LockAnswer.Passed) }
        awaitState(AppLock.State.OPEN)
        assertThat(stored().appLock).isTrue()
    }

    @Test
    fun `without a screen lock on the phone it opens and turns itself off`() {
        check.screenLock = false
        showLockScreen()
        assertThat(check.asked).isEmpty()
        rule.onNodeWithText("Open Cupcake").performClick()
        awaitState(AppLock.State.OPEN)
        assertThat(stored().appLock).isFalse()
    }

    @Test
    fun `a screen lock that is back meanwhile keeps it closed`() {
        check.screenLock = false
        showLockScreen()
        check.screenLock = true
        rule.onNodeWithText("Open Cupcake").performClick()
        rule.waitForIdle()
        assertThat(lock.state).isEqualTo(AppLock.State.LOCKED)
        rule.onNodeWithText("Unlock").assertExists()
        assertThat(stored().appLock).isTrue()
    }

    /** With the lock on there is a second switch. */
    private fun lockSwitch() = rule.onNodeWithText("Lock Cupcake")

    @Test
    fun `the switch moves only after a check, both ways`() {
        showPage()
        lockSwitch().assertIsOff().performClick()
        rule.waitForIdle()
        assertThat(check.asked).containsExactly("Turn on the app lock")
        rule.runOnIdle { check.answer(LockAnswer.Dismissed) }
        lockSwitch().assertIsOff().performClick()
        rule.waitForIdle()
        rule.runOnIdle { check.answer(LockAnswer.Passed) }
        awaitThat { stored().appLock }
        awaitThat { rule.onAllNodesWithText("After 1 minute").fetchSemanticsNodes().size == 1 }

        lockSwitch().assertIsOn().performClick()
        rule.waitForIdle()
        assertThat(check.asked.last()).isEqualTo("Turn off the app lock")
        assertThat(stored().appLock).isTrue()
        rule.runOnIdle { check.answer(LockAnswer.Passed) }
        awaitThat { !stored().appLock }
    }

    @Test
    fun `without a screen lock the switch leads to Android's settings`() {
        check.screenLock = false
        showPage()
        rule.onNode(isToggleable()).performClick()
        rule.onNodeWithText("Set up a screen lock first").assertExists()
        rule.onNodeWithText("Cancel").performClick()
        rule.onNodeWithText("Set up a screen lock first").assertDoesNotExist()
        assertThat(check.asked).isEmpty()
        assertThat(stored().appLock).isFalse()
    }
}
