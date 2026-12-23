package com.omnibus.omnibus.feature.shell

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.navigation3.runtime.NavKey
import com.omnibus.omnibus.R
import kotlinx.serialization.Serializable

/**
 * The tabs the signed-in shell can show. [Bar] and [LibraryFirstBar] say which of them are in the bar, and in what order.
 *
 * Stats isn't in the default bar: it opens from Home and from You, onto the stack of the tab it was opened from.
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
    Stats(StatsRoot, R.string.shell_tab_stats, R.drawable.ic_tab_stats, R.drawable.ic_tab_stats_filled),
    You(YouRoot, R.string.shell_tab_you, R.drawable.ic_tab_you, R.drawable.ic_tab_you_filled);

    companion object {
        /** The tabs in the bar and the rail, in order. The first is the one the shell opens on. */
        val Bar = listOf(Home, Library, Search, You)

        /** The bar before Home existed, which the Start on Library setting brings back. */
        val LibraryFirstBar = listOf(Library, Search, Stats, You)

        /** The bar for the Start on Library setting. */
        fun bar(startOnLibrary: Boolean): List<ShellTab> = if (startOnLibrary) LibraryFirstBar else Bar
    }
}

@Serializable
data object HomeRoot : NavKey

@Serializable
data object LibraryRoot : NavKey

@Serializable
data object SearchRoot : NavKey

@Serializable
data object StatsRoot : NavKey

@Serializable
data object YouRoot : NavKey
