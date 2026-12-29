package io.github.mirageyep.personalagent.core.ui

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

/**
 * Scrolls what is wider than its place. What fits takes no touch, so that a swipe over it still brings one of Home's
 * neighbors (`HomeHost`).
 */
@Composable
fun Modifier.sidewaysScroll(state: ScrollState = rememberScrollState()): Modifier =
    horizontalScroll(state, enabled = state.maxValue > 0)
