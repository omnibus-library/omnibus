package com.omnibus.omnibus.feature.shell

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.navigation3.runtime.NavKey
import com.omnibus.omnibus.R
import kotlinx.serialization.Serializable

/**
 * The tabs in the signed-in shell's bar. [Bar] says in what order.
 *
 * Stats isn't a tab: [StatsRoot] opens from Home and from You, onto the stack of the tab it was opened from.
 *
 * @property root The destination at the bottom of the tab's back stack.
 * @property label The tab's name in the bar and to screen readers.
 * @property icon Outline glyph for the resting state.
 * @property selectedIcon Filled glyph for the selected state.
 */
enum class ShellTab(
    val root: NavKey,
    @param:StringRes val label: Int,
    @param:DrawableRes val icon: Int,
    @param:DrawableRes val selectedIcon: Int,
) {
    Home(HomeRoot, R.string.shell_tab_home, R.drawable.ic_tab_home, R.drawable.ic_tab_home_filled),
    Library(LibraryRoot, R.string.shell_tab_library, R.drawable.ic_tab_library, R.drawable.ic_tab_library_filled),
    Search(SearchRoot, R.string.shell_tab_search, R.drawable.ic_tab_search, R.drawable.ic_tab_search_filled),
    You(YouRoot, R.string.shell_tab_you, R.drawable.ic_tab_you, R.drawable.ic_tab_you_filled);

    companion object {
        /** The tabs in the bar and the rail, in order. The first is the one the shell opens on. */
        val Bar = listOf(Home, Library, Search, You)
    }
}

@Serializable
data object HomeRoot : NavKey

@Serializable
data object LibraryRoot : NavKey

@Serializable
data object SearchRoot : NavKey

/** Stats, pushed onto the stack of the tab that opened it. */
@Serializable
data object StatsRoot : NavKey

@Serializable
data object YouRoot : NavKey
