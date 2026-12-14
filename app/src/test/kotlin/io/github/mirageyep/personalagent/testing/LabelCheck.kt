package io.github.mirageyep.personalagent.testing

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import com.google.common.truth.Truth.assertWithMessage

/** Everything that reacts to a tap or takes text must have words a screen reader can say (PLAN §6.6). */
fun ComposeContentTestRule.assertEverythingIsLabelled(where: String) {
    val silent = mutableListOf<String>()

    fun visit(node: SemanticsNode) {
        val c = node.config
        val active =
            SemanticsActions.OnClick in c || SemanticsActions.SetText in c || SemanticsActions.SetProgress in c ||
                SemanticsProperties.ToggleableState in c
        // A link inside a text: screen readers offer it as part of that text.
        val link = c.any { (key, _) -> key.name == "LinkTestMarker" }
        if (active && !link && !node.hasWords()) silent += "${node.boundsInRoot} $c"
        node.children.forEach(::visit)
    }
    onAllNodes(isRoot()).fetchSemanticsNodes().forEach(::visit)
    assertWithMessage("controls without a label in $where").that(silent).isEmpty()
}

private fun SemanticsNode.hasWords(): Boolean = listOf(
    config.getOrNull(SemanticsProperties.ContentDescription)?.joinToString(""),
    config.getOrNull(SemanticsProperties.Text)?.joinToString(""),
    config.getOrNull(SemanticsProperties.EditableText)?.text
).any { !it.isNullOrBlank() }
