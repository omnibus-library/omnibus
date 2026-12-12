package com.omnibus.omnibus.feature.libraries.switching

import androidx.navigation3.runtime.NavKey
import com.omnibus.omnibus.data.libraries.SwitchKind
import kotlinx.serialization.Serializable

/**
 * The switching screen for a switch to [toLibraryId]. A root route above the shell. After the restart it is the only
 * route, restored with [atOpening] so it shows the Opening stage until the shell takes over.
 *
 * For [SwitchKind.RemoveActive] (#374), before the restart [toLibraryId] is the library being removed; the view model
 * picks the library to open. With [accountDeleted] the server has deleted that library's account, so nothing is synced.
 */
@Serializable
data class SwitchingRoute(
    val toLibraryId: String,
    val kind: SwitchKind = SwitchKind.Switch,
    val atOpening: Boolean = false,
    val accountDeleted: Boolean = false,
) : NavKey

// #374
/**
 * Opens the switching screen to remove [libraryId], the active library, unless a switching screen is already on top.
 * [accountDeleted] says the server has deleted its account, so the removal skips the sync.
 */
internal fun MutableList<NavKey>.openRemoveActive(libraryId: String, accountDeleted: Boolean = false) {
    if (lastOrNull() !is SwitchingRoute) {
        add(SwitchingRoute(libraryId, kind = SwitchKind.RemoveActive, accountDeleted = accountDeleted))
    }
}
