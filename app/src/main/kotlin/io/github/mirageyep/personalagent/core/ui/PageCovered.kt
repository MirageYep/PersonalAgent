package io.github.mirageyep.personalagent.core.ui

import androidx.compose.runtime.compositionLocalOf

/** Home, or the chat in its place, stays composed under its neighbors and may want to know that it is out of sight. */
val LocalPageCovered = compositionLocalOf { false }
