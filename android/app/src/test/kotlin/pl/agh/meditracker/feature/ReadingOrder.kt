package pl.agh.meditracker.feature

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.test.onRoot
import org.junit.Assert.assertTrue

/**
 * Kolejność czytania bez niejasności dla starszych czytników (Samsung Voice Assistant na Androidzie 10).
 * Compose podaje kolejność łańcuchem traversalBefore między elementami fokusu: tekstami, węzłami scalonymi
 * i klikalnymi. Voice Assistant przestawia według niego węzły drzewa i gubi się w dwóch przypadkach:
 * 1. kontener bez akcji i bez scalenia, bezpośrednio w liście przewijanej, z samym tekstem w środku: czytnik
 *    czyta go jako jedną pozycję, choć nie ma go w łańcuchu, więc odwiedza go poza kolejnością;
 * 2. element fokusu w środku innego elementu fokusu (przycisk w klikalnej karcie): oba są w łańcuchu, a przestawienie
 *    węzła przed jego własnego potomka rozbija drzewo.
 * Sprawdzone na telefonie: oba przypadki dawały skoki z góry ekranu na jego środek lub dół.
 */
fun ComposeTestRule.assertReadingOrderUnambiguous(screen: String) {
    val problems = mutableListOf<String>()
    fun SemanticsNode.actionable() = SemanticsActions.OnClick in config || SemanticsProperties.ToggleableState in config ||
        SemanticsActions.SetText in config
    fun SemanticsNode.unit() = config.isMergingSemanticsOfDescendants || actionable()
    fun SemanticsNode.speaks() = SemanticsProperties.Text in config || SemanticsProperties.ContentDescription in config ||
        SemanticsProperties.ProgressBarRangeInfo in config
    // clearAndSetSemantics: potomkowie nie trafiają do czytnika, choć test widzi je w niescalonym drzewie
    fun SemanticsNode.shown() = if (config.isClearingSemantics) emptyList() else children
    fun SemanticsNode.label(): String = config.getOrNull(SemanticsProperties.Text)?.joinToString()
        ?: config.getOrNull(SemanticsProperties.ContentDescription)?.joinToString()
        ?: shown().firstNotNullOfOrNull { it.label().ifEmpty { null } }.orEmpty()
    fun SemanticsNode.looseText(): Boolean = shown().any {
        !it.actionable() && (it.config.isMergingSemanticsOfDescendants || it.speaks() || it.looseText())
    }
    fun visit(node: SemanticsNode, unit: SemanticsNode?) {
        if (node.unit() && unit != null) problems += "„${node.label()}” w „${unit.label()}”"
        if (SemanticsActions.ScrollBy in node.config) node.shown()
            .filter { !it.unit() && it.shown().isNotEmpty() && it.looseText() }
            .forEach { problems += "karta bez scalenia „${it.label()}”" }
        node.shown().forEach { visit(it, if (node.unit()) node else unit) }
    }
    visit(onRoot(useUnmergedTree = true).fetchSemanticsNode(), null)
    assertTrue("$screen: " + problems.joinToString("; "), problems.isEmpty())
}
