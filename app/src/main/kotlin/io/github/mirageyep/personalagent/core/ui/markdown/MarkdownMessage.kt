package io.github.mirageyep.personalagent.core.ui.markdown

import android.content.ActivityNotFoundException
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.UriHandler
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.isSpecified
import com.mikepenz.markdown.compose.components.markdownComponents
import com.mikepenz.markdown.compose.elements.MarkdownCodeBlock
import com.mikepenz.markdown.compose.elements.MarkdownCodeFence
import com.mikepenz.markdown.m3.Markdown
import com.mikepenz.markdown.m3.elements.MarkdownCheckBox
import com.mikepenz.markdown.m3.markdownColor
import com.mikepenz.markdown.m3.markdownTypography
import com.mikepenz.markdown.model.markdownAnimations
import com.mikepenz.markdown.model.rememberMarkdownState
import com.mikepenz.markdown.model.rememberStreamingMarkdownState
import io.github.mirageyep.personalagent.core.designsystem.theme.CodeTextStyle
import io.github.mirageyep.personalagent.core.designsystem.theme.MessageTextStyle
import kotlinx.coroutines.Dispatchers

/**
 * Renders model output. While [streaming], text is parsed incrementally: only the unfinished tail is parsed again, so
 * long replies stay smooth. A message that was streamed keeps that renderer until it leaves the screen, which avoids a
 * flash on completion.
 *
 * Images in the Markdown are never loaded: a reply could otherwise leak chat content through an image URL. Links open
 * only for web and mail addresses.
 */
@Composable
fun MarkdownMessage(
    text: String,
    modifier: Modifier = Modifier,
    streaming: Boolean = false,
    textScale: Float = 1f,
    style: TextStyle = MessageTextStyle,
    color: Color = MaterialTheme.colorScheme.onSurface
) {
    val type = MaterialTheme.typography
    val colors = MaterialTheme.colorScheme
    val body = style.scaled(textScale)
    val code = CodeTextStyle.scaled(textScale)
    val preview = LocalInspectionMode.current
    val typography =
        markdownTypography(
            h1 = type.headlineMedium.scaled(textScale),
            h2 = type.headlineSmall.scaled(textScale),
            h3 = type.titleLarge.scaled(textScale),
            h4 = type.titleMedium.scaled(textScale),
            h5 = type.titleSmall.scaled(textScale),
            h6 = type.titleSmall.scaled(textScale),
            text = body,
            code = code,
            inlineCode = body.copy(fontFamily = code.fontFamily, fontSize = code.fontSize),
            quote = body.copy(color = colors.onSurfaceVariant),
            paragraph = body,
            ordered = body,
            bullet = body,
            list = body,
            textLink =
                TextLinkStyles(
                    SpanStyle(
                        color = colors.primary,
                        fontWeight = FontWeight.Medium,
                        textDecoration = TextDecoration.Underline
                    )
                ),
            table = type.bodyMedium.scaled(textScale)
        )
    val markdownColors =
        markdownColor(
            text = color,
            codeBackground = colors.surfaceContainer,
            inlineCodeBackground = colors.surfaceContainerHigh,
            dividerColor = colors.outlineVariant,
            tableBackground = colors.surfaceContainerLow
        )
    val dispatcher = if (preview) null else Dispatchers.Default
    val components =
        remember(dispatcher) {
            markdownComponents(
                codeFence = { model ->
                    MarkdownCodeFence(model.content, model.node, model.typography.code) { source, language, s ->
                        CodeBlock(source, language, s, highlightDispatcher = dispatcher)
                    }
                },
                codeBlock = { model ->
                    MarkdownCodeBlock(model.content, model.node, model.typography.code) { source, language, s ->
                        CodeBlock(source, language, s, highlightDispatcher = dispatcher)
                    }
                },
                checkbox = { MarkdownCheckBox(it.content, it.node, it.typography.text) }
            )
        }
    val systemHandler = LocalUriHandler.current
    val uriHandler = remember(systemHandler) { SafeUriHandler(systemHandler) }
    val incremental = remember { streaming }
    // The default animates the size of every text block, which clips the newest line while a reply streams in.
    val animations = markdownAnimations(animateTextSize = { this })

    CompositionLocalProvider(LocalUriHandler provides uriHandler) {
        if (incremental) {
            val state = rememberStreamingMarkdownState()
            LaunchedEffect(text) {
                val done = state.content.length
                if (text.length > done) state.append(text.substring(done))
            }
            Markdown(
                state,
                markdownColors,
                typography,
                modifier.fillMaxWidth(),
                components = components,
                animations = animations
            )
        } else {
            // Parsed at once so list items have their final height when they scroll into view.
            val state = rememberMarkdownState(text, immediate = true)
            Markdown(
                state,
                markdownColors,
                typography,
                modifier.fillMaxWidth(),
                components = components,
                animations = animations
            )
        }
    }
}

/** Opens web and mail links only; a reply must not be able to launch other apps or this app's import screen. */
internal class SafeUriHandler(private val delegate: UriHandler) : UriHandler {
    override fun openUri(uri: String) {
        if (!isAllowed(uri)) return
        try {
            delegate.openUri(uri)
        } catch (e: ActivityNotFoundException) {
            // No app for this link.
        } catch (e: IllegalArgumentException) {
            // Compose wraps ActivityNotFoundException in this.
        }
    }

    companion object {
        private val ALLOWED = listOf("https://", "http://", "mailto:")

        fun isAllowed(uri: String) = ALLOWED.any { uri.trim().startsWith(it, ignoreCase = true) }
    }
}

private fun TextStyle.scaled(factor: Float): TextStyle =
    if (factor == 1f) this else copy(fontSize = fontSize.times(factor), lineHeight = lineHeight.times(factor))

private fun TextUnit.times(factor: Float): TextUnit = if (isSpecified) this * factor else this
