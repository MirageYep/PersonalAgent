package io.github.mirageyep.personalagent.feature.gallery

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import io.github.mirageyep.personalagent.R
import io.github.mirageyep.personalagent.core.designsystem.component.BreathingIndicator
import io.github.mirageyep.personalagent.core.designsystem.component.Chevron
import io.github.mirageyep.personalagent.core.designsystem.component.ChoiceChip
import io.github.mirageyep.personalagent.core.designsystem.component.Composer
import io.github.mirageyep.personalagent.core.designsystem.component.ConfirmDialog
import io.github.mirageyep.personalagent.core.designsystem.component.EmptyState
import io.github.mirageyep.personalagent.core.designsystem.component.ListRow
import io.github.mirageyep.personalagent.core.designsystem.component.ModelPill
import io.github.mirageyep.personalagent.core.designsystem.component.PaTopBar
import io.github.mirageyep.personalagent.core.designsystem.component.RowGroup
import io.github.mirageyep.personalagent.core.designsystem.component.SearchField
import io.github.mirageyep.personalagent.core.designsystem.component.SectionHeader
import io.github.mirageyep.personalagent.core.designsystem.component.StateChip
import io.github.mirageyep.personalagent.core.designsystem.component.Status
import io.github.mirageyep.personalagent.core.designsystem.component.StatusPill
import io.github.mirageyep.personalagent.core.designsystem.theme.CodeTextStyle
import io.github.mirageyep.personalagent.core.designsystem.theme.MessageTextStyle
import io.github.mirageyep.personalagent.core.designsystem.theme.Spacing
import io.github.mirageyep.personalagent.core.designsystem.theme.UserBubbleShape

/**
 * Debug-only showcase of the design system (reachable from Settings › Developer in debug builds).
 * Sample texts are intentionally not translated: this screen is a developer tool.
 */
@Suppress("HardcodedText")
@Composable
fun GalleryScreen(modifier: Modifier = Modifier) {
    var showDialog by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    val draft = rememberTextFieldState()
    Scaffold(modifier = modifier, topBar = { PaTopBar(title = "Component gallery") }) { padding ->
        Column(
            Modifier
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = Spacing.l, vertical = Spacing.s)
        ) {
            SectionHeader("Typography")
            Text("Good evening.", style = MaterialTheme.typography.displaySmall)
            Text("Headline · Newsreader", style = MaterialTheme.typography.headlineSmall)
            Text("Title · Inter semibold", style = MaterialTheme.typography.titleMedium)
            Text("Body text for reading. 正文中文回退到系统字体。", style = MessageTextStyle)
            Text("Label · 12k tokens · \$0.006", style = MaterialTheme.typography.labelMedium)
            Text("val answer = 42 // JetBrains Mono", style = CodeTextStyle)

            SectionHeader("Color")
            val c = MaterialTheme.colorScheme
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(Spacing.s),
                verticalArrangement = Arrangement.spacedBy(Spacing.s)
            ) {
                Swatch("primary", c.primary, c.onPrimary)
                Swatch("primaryC", c.primaryContainer, c.onPrimaryContainer)
                Swatch("secondaryC", c.secondaryContainer, c.onSecondaryContainer)
                Swatch("memory", c.tertiaryContainer, c.onTertiaryContainer)
                Swatch("surfaceC", c.surfaceContainer, c.onSurface)
                Swatch("error", c.errorContainer, c.onErrorContainer)
            }

            SectionHeader("Chips and status")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.s)) {
                ModelPill(model = null, level = null, onClick = {})
                ModelPill(model = "Claude Sonnet 5.5", level = "high", onClick = {})
                StateChip("Terminal", R.drawable.ic_terminal, "Turn off", onOff = {})
                ChoiceChip("High", selected = true, onClick = {})
                ChoiceChip("Low", selected = false, onClick = {})
            }
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(Spacing.s),
                modifier = Modifier.padding(top = Spacing.s)
            ) {
                StatusPill(Status.Ok, "OK · 142 ms")
                StatusPill(Status.Warning, "Slow")
                StatusPill(Status.Error, "Unreachable")
                StatusPill(Status.Neutral, "Not tested")
            }

            SectionHeader("Streaming and messages")
            Row(verticalAlignment = Alignment.CenterVertically) {
                BreathingIndicator()
                Spacer(Modifier.width(Spacing.s))
                Text("Thinking…", style = MaterialTheme.typography.labelLarge, color = c.onSurfaceVariant)
            }
            Surface(
                shape = UserBubbleShape,
                color = c.secondaryContainer,
                modifier = Modifier.padding(top = Spacing.m).align(Alignment.End)
            ) {
                Text(
                    "Move my long run to Sunday?",
                    modifier = Modifier.padding(Spacing.m),
                    style = MessageTextStyle
                )
            }
            Text(
                "Sure. Here's the revised week, keeping your rest day on Monday.",
                style = MessageTextStyle,
                modifier = Modifier.padding(top = Spacing.m)
            )
            Surface(
                shape = MaterialTheme.shapes.small,
                color = c.tertiaryContainer,
                border = BorderStroke(1.dp, c.tertiaryContainer),
                modifier = Modifier.padding(top = Spacing.s)
            ) {
                Text(
                    "Remembered: prefers Sunday long runs",
                    style = MaterialTheme.typography.labelLarge,
                    color = c.onTertiaryContainer,
                    modifier = Modifier.padding(horizontal = Spacing.m, vertical = Spacing.xs)
                )
            }

            SectionHeader("Composer and search")
            Composer(
                state = draft,
                onSend = { draft.clearText() },
                choice = { ModelPill(model = "Claude Haiku 5.5", level = "max", onClick = {}) },
                panel = { Text("The panel", Modifier.fillMaxWidth().padding(Spacing.xl)) }
            )
            SearchField(query, { query = it }, "Find something", Modifier.padding(top = Spacing.s))

            SectionHeader("Buttons")
            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.s)) {
                Button(onClick = { showDialog = true }) { Text("Show dialog") }
                OutlinedButton(onClick = {}) { Text("Outlined") }
                TextButton(onClick = {}) { Text("Text") }
            }

            RowGroup(title = "Rows") {
                ListRow(
                    title = "Language",
                    supporting = "Follows system",
                    leadingIcon = R.drawable.ic_language,
                    trailing = { Chevron() },
                    onClick = {}
                )
                ListRow(title = "Version", supporting = "0.1.0", leadingIcon = R.drawable.ic_info)
            }

            SectionHeader("Empty state")
            EmptyState(
                icon = R.drawable.ic_forum,
                title = "No conversations yet",
                body = "Your chats will appear here."
            )
        }
    }
    if (showDialog) {
        ConfirmDialog(
            title = "Delete everything?",
            text = "This removes all chats, memories and keys from this device.",
            confirmLabel = "Delete",
            onConfirm = { showDialog = false },
            onDismiss = { showDialog = false },
            destructive = true
        )
    }
}

@Composable
private fun Swatch(name: String, container: Color, content: Color) {
    Surface(
        color = container,
        shape = MaterialTheme.shapes.small,
        modifier = Modifier.size(width = 96.dp, height = 48.dp)
    ) {
        Text(
            name,
            color = content,
            style = MaterialTheme.typography.labelMedium,
            modifier = Modifier.padding(Spacing.s)
        )
    }
}
