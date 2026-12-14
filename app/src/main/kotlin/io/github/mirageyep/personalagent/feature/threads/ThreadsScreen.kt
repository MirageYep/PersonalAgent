package io.github.mirageyep.personalagent.feature.threads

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

/** Conversation list. Phase 1: empty state only; the list arrives with storage and chat (Phases 2, 5, 6). */
@Composable
fun ThreadsScreen(modifier: Modifier = Modifier) {
    Scaffold(modifier = modifier, topBar = { PaTopBar(title = stringResource(R.string.nav_threads)) }) { padding ->
        Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
            EmptyState(
                icon = R.drawable.ic_forum,
                title = stringResource(R.string.threads_empty_title),
                body = stringResource(R.string.threads_empty_body)
            )
        }
    }
}
