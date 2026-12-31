package com.omnibus.omnibus.feature.libraries.remove

import androidx.annotation.StringRes
import com.omnibus.omnibus.R

/** Where removing a library, from its detail screen, has got to. */
sealed interface RemoveLibraryState {

    /** No removal is in progress; the confirm dialog is closed. */
    data object Hidden : RemoveLibraryState

    /** The confirm dialog is open, with Cancel and Remove. */
    data object Confirming : RemoveLibraryState

    /** The sync runs in the confirm dialog, which shows Removing. */
    data object Syncing : RemoveLibraryState

    /** The sync failed: the dialog offers Remove anyway. */
    data object SyncFailed : RemoveLibraryState

    /** Remove anyway was tapped: the failure dialog shows Removing. */
    data object RemovingAnyway : RemoveLibraryState

    /** Whether the dialog is about a failed sync, offering Remove anyway in place of Remove. */
    val offersRemoveAnyway: Boolean get() = this == SyncFailed || this == RemovingAnyway

    /** Whether a removal is running: the dialog shows Removing, and Cancel, Back and taps outside do nothing. */
    val isRemoving: Boolean get() = this == Syncing || this == RemovingAnyway

    /** The dialog's title, formatted with the library's name. */
    @get:StringRes
    val title: Int
        get() = if (offersRemoveAnyway) R.string.libraries_remove_failed_title else R.string.libraries_remove_confirm_title

    /** The dialog's body, formatted with the library's name. */
    @get:StringRes
    val body: Int
        get() = if (offersRemoveAnyway) R.string.libraries_remove_failed_body else R.string.libraries_remove_confirm_body

    /** The confirm button's label while no removal is running. */
    @get:StringRes
    val confirmLabel: Int
        get() = if (offersRemoveAnyway) R.string.libraries_remove_anyway else R.string.libraries_remove_confirm
}
