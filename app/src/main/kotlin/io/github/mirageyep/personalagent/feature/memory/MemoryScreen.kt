package io.github.mirageyep.personalagent.feature.memory

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import io.github.mirageyep.personalagent.R
import io.github.mirageyep.personalagent.core.designsystem.component.EmptyState
import io.github.mirageyep.personalagent.core.designsystem.component.PaTopBar

/** Memory home. Phase 1: empty state only; memories arrive in Phase 7. */
@Composable
fun MemoryScreen(modifier: Modifier = Modifier) {
    Scaffold(modifier = modifier, topBar = { PaTopBar(title = stringResource(R.string.nav_memory)) }) { padding ->
        Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
            EmptyState(
                icon = R.drawable.ic_neurology,
                title = stringResource(R.string.memory_empty_title),
                body = stringResource(R.string.memory_empty_body)
            )
        }
    }
}
