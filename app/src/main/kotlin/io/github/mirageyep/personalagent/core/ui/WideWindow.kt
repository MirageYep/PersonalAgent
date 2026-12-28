package io.github.mirageyep.personalagent.core.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.dp

/** Room for two panes (PLAN §9.6.6). The keyboard does not change it. */
@Composable
fun wideWindow(): Boolean = LocalWindowInfo.current.containerDpSize.let { it.width >= 840.dp && it.height >= 480.dp }
