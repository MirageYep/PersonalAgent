package io.github.mirageyep.personalagent.core.ui

import androidx.compose.runtime.compositionLocalOf

/** Home stays composed under the drawer and the Tasks page, and may want to know that it is out of sight. */
val LocalPageCovered = compositionLocalOf { false }
