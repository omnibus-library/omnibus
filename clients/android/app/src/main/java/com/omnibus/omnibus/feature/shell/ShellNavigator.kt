package com.omnibus.omnibus.feature.shell

import androidx.compose.runtime.MutableState
import androidx.compose.runtime.Stable
import androidx.compose.runtime.mutableStateMapOf
import androidx.navigation3.runtime.NavKey
import com.omnibus.omnibus.feature.bookdetail.ui.BookDetailRoute

/**
 * Navigation state for the signed-in shell: one back stack per [ShellTab] and which tab is selected.
 *
 * Every tab's stack stays alive while another tab is selected, so leaving a tab and returning keeps
 * its history and, through [backStack], its saved UI state. A tab that is off the [bar] keeps its stack too, so
 * a stack survives a change of bar, but shows nothing while it is off.
 *
 * @param stacks Each tab's back stack, which must begin with [ShellTab.root]. The caller supplies
 * them so they can be saveable.
 * @param selectedTab The selected tab. Written through [select], and by [back] returning to the bar's first tab.
 * @param bar The tabs in the bar, in order. The first is the start tab.
 */
@Stable
class ShellNavigator(
    private val stacks: Map<ShellTab, MutableList<NavKey>>,
    private val selectedTab: MutableState<ShellTab>,
    val bar: List<ShellTab> = ShellTab.Bar,
) {
    private val reselectionCounts = mutableStateMapOf<ShellTab, Int>()

    init {
        require(ShellTab.entries.all { stacks[it]?.firstOrNull() == it.root }) {
            "Every tab needs a back stack starting at its root"
        }
    }

    /** The selected tab. */
    val selected: ShellTab get() = selectedTab.value

    /**
     * The bar's stacks flattened with the selected tab's last, which is what a single `NavDisplay`
     * shows. Unselected tabs stay in the list so their entries keep their saved state. A tab off the bar adds nothing,
     * so Stats' own root is not in the list a second time when Home or You holds it. A key pushed onto two bar tabs'
     * stacks is still in the list twice, so each such screen has its own entry.
     */
    val backStack: List<NavKey>
        get() = bar.filter { it != selected }.flatMap { stacks.getValue(it) } + stacks.getValue(selected)

    /**
     * The tab a screen showing [key] belongs to. NavDisplay shows one flattened stack, so two tabs can both have [key] on
     * top and a screen can outlive its tab's selection: the selected tab wins, else the tab fading out, else the selected one.
     */
    fun ownerOf(key: NavKey): ShellTab = when {
        stacks.getValue(selected).lastOrNull() == key -> selected
        else -> bar.firstOrNull { stacks.getValue(it).lastOrNull() == key } ?: selected
    }

    /** How many times [tab] was selected while already selected. Read from Compose state, so a reader recomposes on change. */
    fun reselections(tab: ShellTab): Int = reselectionCounts[tab] ?: 0

    /** Selects [tab]. Selecting the selected tab pops it to its root and counts a re-selection. */
    fun select(tab: ShellTab) {
        if (tab == selected) {
            popToRoot(tab)
            reselectionCounts[tab] = reselections(tab) + 1
        } else {
            selectedTab.value = tab
        }
    }

    /** Selects [tab] showing its root: its stack is popped first. Unlike [select], opening the selected tab counts no re-selection. */
    fun openAtRoot(tab: ShellTab) {
        popToRoot(tab)
        selectedTab.value = tab
    }

    /**
     * Pushes [key] onto [tab]'s stack, the selected tab's by default. Pass the tab whose screen asked, so a push made
     * while another tab is fading in lands where it was meant. A [key] already on top is not pushed again.
     */
    fun navigateTo(key: NavKey, tab: ShellTab = selected) {
        val stack = stacks.getValue(tab)
        if (stack.lastOrNull() != key) stack.add(key)
    }

    /**
     * Opens [uuid]'s Book Detail on the Library tab, selecting that tab if needed, so Back returns to the Library. A book
     * already on top of the Library stack is not pushed again.
     */
    fun openScannedBook(uuid: String) {
        if (selected != ShellTab.Library) selectedTab.value = ShellTab.Library
        navigateTo(BookDetailRoute(uuid), ShellTab.Library)
    }

    /** Goes back to [key] when it is just below [tab]'s top, so a loop of links doesn't grow the stack, else pushes it. */
    fun openOrPop(key: NavKey, tab: ShellTab) {
        val stack = stacks.getValue(tab)
        if (stack.size >= 2 && stack[stack.lastIndex - 1] == key) stack.removeAt(stack.lastIndex) else navigateTo(key, tab)
    }

    /**
     * Pops [tab]'s stack (the selected tab's by default), or returns to the bar's first tab from the root of any other tab.
     *
     * @return False when there was nowhere to go, so the caller should leave the shell.
     */
    fun back(tab: ShellTab = selected): Boolean {
        val stack = stacks.getValue(tab)
        return when {
            stack.size > 1 -> {
                stack.removeAt(stack.lastIndex)
                true
            }

            selected != bar.first() -> {
                selectedTab.value = bar.first()
                true
            }

            else -> false
        }
    }

    private fun popToRoot(tab: ShellTab) {
        val stack = stacks.getValue(tab)
        while (stack.size > 1) stack.removeAt(stack.lastIndex)
    }
}
