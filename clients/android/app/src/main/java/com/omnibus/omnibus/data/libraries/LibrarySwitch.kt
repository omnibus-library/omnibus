package com.omnibus.omnibus.data.libraries

import kotlinx.coroutines.flow.Flow
import kotlinx.serialization.Serializable

/** Switches the active library and restarts the app (C11). */
interface LibrarySwitch {

    /**
     * Commits a switch of [kind] to [targetLibraryId]: stops playback and waits for it to save, saves the pending
     * opening, makes the target active, then restarts the app. Never changes another library's token or rows.
     *
     * With [accountDeleted], a [SwitchKind.RemoveActive] records in the pending opening that the removed library's
     * account was deleted, so the next launch tells the reader. It is ignored for every other kind.
     */
    suspend fun commit(targetLibraryId: String, kind: SwitchKind, accountDeleted: Boolean = false)

    /** The pending opening a restart must reopen on, or null when none is waiting. */
    fun getPendingOpeningFlow(): Flow<PendingOpening?>

    /** Removes the pending opening, once the app has opened on it. */
    suspend fun clearPendingOpening()
}

/**
 * The library a restarted app reopens on, and the switch that asked for it. [removedLibraryId] is the library a
 * RemoveActive switch removes in the new process (#374). [accountDeleted] says its account was deleted on its server,
 * so the new process tells the reader.
 */
data class PendingOpening(
    val libraryId: String,
    val kind: SwitchKind,
    val removedLibraryId: String? = null,
    val accountDeleted: Boolean = false,
)

/** The kinds of switch. Each kind has its own branch in [DefaultLibrarySwitch.commit]. */
@Serializable
enum class SwitchKind {
    Switch,

    /** A library was just added and signed in; switch to it. */
    Add,

    // #374
    /**
     * The active library is being removed (#374): the target opens, and the removed library is deleted after the
     * restart. The target is the removed library itself when no other remains.
     */
    RemoveActive,
}
