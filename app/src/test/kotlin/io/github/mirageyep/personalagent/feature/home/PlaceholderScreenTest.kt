package io.github.mirageyep.personalagent.feature.home

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
class PlaceholderScreenTest {
    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun `shows app name and tagline`() {
        composeRule.setContent { PlaceholderScreen() }
        composeRule.onNodeWithText("Cupcake").assertIsDisplayed()
        composeRule.onNodeWithText("Your personal agent, on your terms.").assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = "zh-rCN")
    fun `shows chinese tagline under zh-CN locale`() {
        composeRule.setContent { PlaceholderScreen() }
        composeRule.onNodeWithText("Cupcake").assertIsDisplayed()
        composeRule.onNodeWithText("你的私人助理，由你做主。").assertIsDisplayed()
    }

    @Test
    @Config(sdk = [37])
    fun `renders on sdk 37`() {
        composeRule.setContent { PlaceholderScreen() }
        composeRule.onNodeWithText("Cupcake").assertIsDisplayed()
    }
}
