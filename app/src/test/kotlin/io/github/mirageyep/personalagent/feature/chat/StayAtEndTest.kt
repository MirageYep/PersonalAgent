package io.github.mirageyep.personalagent.feature.chat

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** A chat stays at its end, and it never holds up the app for that, however little room the composer leaves it. */
@RunWith(AndroidJUnit4::class)
class StayAtEndTest {
    @get:Rule
    val rule = createComposeRule()

    private var height by mutableStateOf(300.dp)
    private var lines by mutableIntStateOf(20)
    private var lineHeight by mutableStateOf(40.dp)
    private var tries = 0
    private lateinit var list: LazyListState

    private fun launch() {
        rule.setContent {
            list = rememberLazyListState()
            LaunchedEffect(list) {
                list.stayAtEnd {
                    check(++tries < 100) { "The list never comes to rest" }
                    lines
                }
            }
            LazyColumn(Modifier.height(height), list, contentPadding = PaddingValues(vertical = 16.dp)) {
                items(lines) { Box(Modifier.size(lineHeight)) }
                item { Spacer(Modifier.height(1.dp)) }
            }
        }
        rule.waitForIdle()
    }

    private fun isAtEnd() {
        rule.waitForIdle()
        assertThat(list.canScrollForward).isFalse()
        assertThat(list.layoutInfo.visibleItemsInfo.last().index).isEqualTo(lines)
    }

    @Test
    fun `it follows new messages, growing ones and a rising composer`() {
        launch()
        isAtEnd()
        lines = 30
        isAtEnd()
        lineHeight = 90.dp
        isAtEnd()
        height = 120.dp
        isAtEnd()
        height = 300.dp
        isAtEnd()
    }

    @Test
    fun `without room for its end it comes to rest, and it is there again once there is room`() {
        launch()
        for (low in listOf(40, 33, 32, 20, 1, 0)) {
            height = low.dp
            rule.waitForIdle()
            lines++
            rule.waitForIdle()
        }
        height = 300.dp
        isAtEnd()
    }
}
