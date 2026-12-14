package io.github.mirageyep.personalagent.navigation

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import dagger.hilt.android.testing.HiltAndroidRule
import dagger.hilt.android.testing.HiltAndroidTest
import dagger.hilt.android.testing.HiltTestApplication
import io.github.mirageyep.personalagent.HiltTestActivity
import io.github.mirageyep.personalagent.core.designsystem.theme.CupcakeTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@HiltAndroidTest
@RunWith(AndroidJUnit4::class)
@Config(application = HiltTestApplication::class)
class CupcakeAppTest {
    @get:Rule(order = 0)
    val hilt = HiltAndroidRule(this)

    @get:Rule(order = 1)
    val composeRule = createAndroidComposeRule<HiltTestActivity>()

    private fun launch() {
        hilt.inject()
        composeRule.setContent {
            CupcakeTheme(reduceMotion = true) { CupcakeApp() }
        }
    }

    @Test
    fun `opens on Today with the composer and model chip`() {
        launch()
        composeRule.onNodeWithText("Today").assertIsSelected()
        composeRule.onNodeWithText("What's on your mind?").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Model: Choose a model").assertIsDisplayed()
    }

    @Test
    fun `tabs switch screens`() {
        launch()
        composeRule.onNodeWithText("Threads").performClick()
        // Shown once the database has answered.
        composeRule.waitUntil(10_000) {
            composeRule.onAllNodesWithText("No conversations yet").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("Memory").performClick()
        composeRule.waitUntil(10_000) {
            composeRule.onAllNodes(hasText("Nothing remembered yet")).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("Today").performClick()
        composeRule.onNodeWithText("What's on your mind?").assertIsDisplayed()
    }

    @Test
    fun `settings opens from Today and back returns`() {
        launch()
        composeRule.onNodeWithContentDescription("Settings").performClick()
        composeRule.onNodeWithText("Language").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Models & providers").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Component gallery").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Back").performClick()
        composeRule.onNodeWithText("What's on your mind?").assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = "zh-rCN")
    fun `chinese labels`() {
        launch()
        composeRule.onNodeWithText("今天").assertIsSelected()
        composeRule.onNodeWithText("在想些什么？").assertIsDisplayed()
    }

    @Test
    @Config(sdk = [37])
    fun `runs on sdk 37`() {
        launch()
        composeRule.onNodeWithText("What's on your mind?").assertIsDisplayed()
    }
}
