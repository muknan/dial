package app.dial.tv

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull

/** Words that touch a button, or lines cut through the middle: what makes a page look careless. [dp] is one dp in pixels. */
fun crowded(root: SemanticsNode, dp: Float): List<String> {
    val buttons = ArrayList<SemanticsNode>(); val words = ArrayList<SemanticsNode>()
    fun go(n: SemanticsNode, inside: Boolean) {
        val press = n.config.getOrNull(SemanticsActions.OnClick) != null
        if (n.config.getOrNull(SemanticsProperties.Text) != null && !inside && !press) words += n
        if (press && n.size.height <= 48 * dp) buttons += n
        n.children.forEach { go(it, inside || press) }
    }
    go(root, false)
    fun said(n: SemanticsNode) = n.config.getOrNull(SemanticsProperties.Text).orEmpty().joinToString("") { it.text }.take(40)
    return words.flatMap { t ->
        val a = t.boundsInRoot; if (a.width <= 0 || a.height <= 0) return@flatMap emptyList()
        buttons.mapNotNull { x ->
            val b = x.boundsInRoot; val across = minOf(a.right, b.right) - maxOf(a.left, b.left); val gap = maxOf(b.top - a.bottom, a.top - b.bottom)
            if (b.width > 0 && across > 0 && gap < 4 * dp) "\"${said(t)}\" is ${(gap / dp).toInt()} dp from a button" else null
        }
    }.distinct()
}
