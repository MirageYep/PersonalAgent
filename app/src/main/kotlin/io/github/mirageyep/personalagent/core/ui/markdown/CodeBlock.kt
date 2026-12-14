package io.github.mirageyep.personalagent.core.ui.markdown

import android.content.ClipData
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.snipme.highlights.Highlights
import dev.snipme.highlights.model.BoldHighlight
import dev.snipme.highlights.model.ColorHighlight
import dev.snipme.highlights.model.SyntaxLanguage
import dev.snipme.highlights.model.SyntaxTheme
import io.github.mirageyep.personalagent.R
import io.github.mirageyep.personalagent.core.designsystem.theme.Spacing
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** A code fence: language label, copy button, syntax colors and horizontal scrolling. */
@Composable
internal fun CodeBlock(
    code: String,
    language: String?,
    style: TextStyle,
    modifier: Modifier = Modifier,
    highlightDispatcher: CoroutineDispatcher? = Dispatchers.Default
) {
    val colors = MaterialTheme.colorScheme
    val theme =
        remember(colors) {
            fun rgb(c: Color) = c.toArgb() and 0xFFFFFF
            SyntaxTheme(
                key = "cupcake",
                code = rgb(colors.onSurface),
                keyword = rgb(colors.primary),
                string = rgb(colors.secondary),
                literal = rgb(colors.tertiary),
                comment = rgb(colors.onSurfaceVariant),
                metadata = rgb(colors.tertiary),
                multilineComment = rgb(colors.onSurfaceVariant),
                punctuation = rgb(colors.onSurface),
                mark = rgb(colors.onSurface)
            )
        }
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    val label = language?.trim()?.takeIf { it.isNotEmpty() }
    // Plain text first; colors follow from a background thread (or at once in screenshot tests).
    val highlighted by
        produceState(
            if (highlightDispatcher == null) highlight(code, label, theme) else AnnotatedString(code),
            code,
            label,
            theme
        ) {
            if (highlightDispatcher != null) {
                value = withContext(highlightDispatcher) { highlight(code, label, theme) }
            }
        }
    Surface(
        shape = MaterialTheme.shapes.small,
        color = colors.surfaceContainer,
        contentColor = colors.onSurface,
        modifier = modifier.fillMaxWidth().padding(vertical = Spacing.xs)
    ) {
        Column {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(start = Spacing.m)) {
                Text(
                    label ?: stringResource(R.string.code_block_label),
                    style = MaterialTheme.typography.labelMedium,
                    color = colors.onSurfaceVariant,
                    modifier = Modifier.weight(1f)
                )
                IconButton(
                    onClick = {
                        scope.launch { clipboard.setClipEntry(ClipEntry(ClipData.newPlainText("code", code))) }
                    }
                ) {
                    Icon(
                        painterResource(R.drawable.ic_content_copy),
                        contentDescription = stringResource(R.string.code_block_copy),
                        tint = colors.onSurfaceVariant,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
            Text(
                // While streaming, the colored text may lag behind; never show stale code.
                if (highlighted.text == code) highlighted else AnnotatedString(code),
                style = style,
                softWrap = false,
                modifier =
                    Modifier.horizontalScroll(rememberScrollState())
                        .padding(start = Spacing.m, end = Spacing.m, bottom = Spacing.m)
            )
        }
    }
}

private fun highlight(code: String, language: String?, theme: SyntaxTheme): AnnotatedString {
    val syntax = language?.let { SyntaxLanguage.getByName(it) } ?: return AnnotatedString(code)
    val spans =
        runCatching {
            Highlights.Builder().theme(theme).language(syntax).code(code).build().getHighlights()
        }.getOrDefault(emptyList())
    return buildAnnotatedString {
        append(code)
        for (s in spans) {
            val range = s.location.start.coerceIn(0, code.length) to s.location.end.coerceIn(0, code.length)
            if (range.first >= range.second) continue
            val span =
                when (s) {
                    is ColorHighlight -> SpanStyle(color = Color(s.rgb).copy(alpha = 1f))
                    is BoldHighlight -> SpanStyle(fontWeight = FontWeight.Bold)
                }
            addStyle(span, range.first, range.second)
        }
    }
}
