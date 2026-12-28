package io.github.mirageyep.personalagent.feature.tasks

import android.app.Application
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import io.github.mirageyep.personalagent.core.designsystem.theme.CupcakeTheme
import io.github.mirageyep.personalagent.domain.schedule.Recurrence
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(application = Application::class)
class ReminderSheetTest {
    @get:Rule
    val rule = createComposeRule()

    private val zone = ZoneId.of("Europe/Berlin")
    private var now = at("2026-12-28T14:20")
    private val saved = mutableListOf<Triple<String, String, String?>>()

    private fun at(local: String): Instant = LocalDateTime.parse(local).atZone(zone).toInstant()

    private val restoration = StateRestorationTester(rule)

    private fun show(reminder: ReminderRowUi? = null, full: Boolean = false) = restoration.setContent {
        CupcakeTheme(reduceMotion = true) {
            ReminderSheetContent(
                reminder = reminder,
                zone = zone,
                full = full,
                onSave = { text, at, repeat ->
                    saved += Triple(text, at.atZone(zone).toLocalDateTime().toString(), repeat?.encode())
                },
                onOpenChat = {},
                now = { now }
            )
        }
    }

    private val save get() = rule.onNodeWithText("Save").performScrollTo()

    @Test
    fun `a new reminder needs a text, and comes at the next full hour unless it is changed`() {
        show()
        rule.onNodeWithText("New reminder").assertIsDisplayed()
        rule.onNodeWithText("Never").performScrollTo().assertIsSelected()
        save.assertIsNotEnabled()
        rule.onNode(hasSetTextAction()).performTextInput("Water the plants")
        save.assertIsEnabled().performClick()
        assertThat(saved).containsExactly(Triple("Water the plants", "2026-12-28T15:00", null))
    }

    @Test
    fun `how it repeats comes from its date`() {
        show()
        rule.onNode(hasSetTextAction()).performTextInput("Bins")
        rule.onNodeWithText("Every week").performScrollTo().performClick().assertIsSelected()
        rule.onNodeWithText("Next: ", substring = true).assertExists()
        save.performClick()
        assertThat(saved).containsExactly(Triple("Bins", "2026-12-28T15:00", "weekly 1 15:00"))
    }

    @Test
    fun `a time that passes while the sheet is open is not saved`() {
        val reminder = ReminderRowUi("r", "Tea", at("2026-12-28T14:25").toEpochMilli(), zone.id, false, null)
        show(reminder)
        rule.onNodeWithText("Edit reminder").assertIsDisplayed()
        save.assertIsEnabled()
        now = at("2026-12-28T14:25")
        save.performClick()
        assertThat(saved).isEmpty()
        // The next change draws the sheet again.
        rule.onNode(hasSetTextAction()).performTextInput("!")
        rule.onNodeWithText("This time has already passed.").assertExists()
        save.assertIsNotEnabled()
        rule.onNodeWithText("Every day").performScrollTo().performClick()
        save.performClick()
        assertThat(saved.single().second).isEqualTo("2026-12-29T14:25")
    }

    @Test
    fun `with 100 reminders there is no room for a new one, but they can be changed`() {
        show(full = true)
        rule.onNode(hasSetTextAction()).performTextInput("One more")
        rule.onNodeWithText("You can have 100 reminders. Cancel one to add another.").assertExists()
        save.assertIsNotEnabled()
    }

    @Test
    fun `turning the phone an hour later keeps what was written and chosen`() {
        show()
        rule.onNode(hasSetTextAction()).performTextInput("Bins")
        rule.onNodeWithText("Every week").performScrollTo().performClick()
        now = at("2026-12-28T14:59")
        restoration.emulateSavedInstanceStateRestore()
        save.performClick()
        now = at("2026-12-28T15:30")
        restoration.emulateSavedInstanceStateRestore()
        save.performClick()
        assertThat(saved)
            .containsExactly(
                Triple("Bins", "2026-12-28T15:00", "weekly 1 15:00"),
                Triple("Bins", "2027-01-04T15:00", "weekly 1 15:00")
            ).inOrder()
    }

    @Test
    fun `a repeating one keeps its days when only its text changes`() {
        val due = at("2027-02-28T09:00").toEpochMilli()
        val rent = ReminderRowUi("r", "Rent", due, zone.id, false, null, Recurrence.parse("monthly 31 09:00"))
        show(rent, full = true)
        rule.onNodeWithText("Every month").performScrollTo().assertIsSelected()
        rule.onNode(hasSetTextAction()).performTextInput("Pay ")
        save.performClick()
        assertThat(saved.single().second).isEqualTo("2027-02-28T09:00")
        assertThat(saved.single().third).isEqualTo("monthly 31 09:00")
    }
}
