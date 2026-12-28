package io.github.mirageyep.personalagent.feature.chat

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import io.github.mirageyep.personalagent.R
import io.github.mirageyep.personalagent.core.designsystem.component.SheetTitle
import io.github.mirageyep.personalagent.core.designsystem.theme.Spacing
import io.github.mirageyep.personalagent.core.ui.mediumDate
import io.github.mirageyep.personalagent.domain.chat.ThreadSummarizer

/** The journal's summary, which the user can correct (PLAN §9.5.3). */
@Composable
internal fun SummaryContent(summary: SummaryUi, onSave: (String) -> Unit, modifier: Modifier = Modifier) {
    val text = rememberTextFieldState(summary.text)
    val length = text.text.trim().length
    val tooLong = length > ThreadSummarizer.MAX_CHARS
    val title = stringResource(R.string.summary_title)
    Column(modifier.fillMaxWidth().imePadding().verticalScroll(rememberScrollState())) {
        SheetTitle(title, supporting = stringResource(R.string.summary_about, mediumDate(summary.through)))
        Column(
            Modifier.padding(start = Spacing.l, end = Spacing.l, bottom = Spacing.xl),
            verticalArrangement = Arrangement.spacedBy(Spacing.m)
        ) {
            OutlinedTextField(
                state = text,
                label = { Text(title) },
                supportingText =
                    if (length > ThreadSummarizer.MAX_CHARS / 2) {
                        { Text(stringResource(R.string.memory_length, length, ThreadSummarizer.MAX_CHARS)) }
                    } else {
                        null
                    },
                isError = tooLong,
                modifier = Modifier.fillMaxWidth()
            )
            Button(
                onClick = { onSave(text.text.toString()) },
                enabled = !tooLong,
                modifier = Modifier.fillMaxWidth()
            ) { Text(stringResource(R.string.action_save)) }
        }
    }
}
