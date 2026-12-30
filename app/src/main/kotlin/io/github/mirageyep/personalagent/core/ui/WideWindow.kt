package io.github.mirageyep.personalagent.core.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.dp

/** Room for two panes (PLAN §9.6.6). The keyboard does not change it. */
@Composable
fun wideWindow(): Boolean = LocalWindowInfo.current.containerDpSize.let { it.width >= 840.dp && it.height >= LOW }

/** Little more than the keyboard fits, as on a phone that lies on its side. The keyboard does not change it either. */
@Composable
fun lowWindow(): Boolean = LocalWindowInfo.current.containerDpSize.height < LOW

private val LOW = 480.dp
