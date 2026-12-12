package com.omnibus.omnibus.data.libraries

import android.util.Log
import com.omnibus.omnibus.data.audiobook.playback.AudiobookController
import com.omnibus.omnibus.data.libraries.local.LibraryTokenStore
import com.omnibus.omnibus.data.libraries.local.PendingOpeningStore
import com.omnibus.omnibus.di.AppRestarter
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.cancellation.CancellationException
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

/** How long a switch waits for playback to stop and save its final position. Just above the controller's unload limit. */
internal val STOP_WAIT: Duration = 3.seconds

/** [LibrarySwitch] over the libraries, the playback controller and the pending opening (C11). */
@Singleton
class DefaultLibrarySwitch @Inject constructor(
    private val libraries: LibrariesRepository,
    private val activeLibrary: ActiveLibrary,
    private val pendingOpening: PendingOpeningStore,
    private val audiobook: AudiobookController,
    private val restarter: AppRestarter,
    private val tokens: LibraryTokenStore,
) : LibrarySwitch {

    override suspend fun commit(targetLibraryId: String, kind: SwitchKind, accountDeleted: Boolean) {
        when (kind) {
            SwitchKind.Switch, SwitchKind.Add -> {
                // Pin the old library in the ActiveLibrary cache, so stop()'s final save is scoped to it.
                activeLibrary.id()
                audiobook.stop()
                // stop() saves the final position in a launched coroutine, up to the controller's unload limit.
                withTimeoutOrNull(STOP_WAIT) { audiobook.state.first { it.book == null } }
                // The marker goes before setActive: dying in between leaves a stale marker, which MainViewModel clears.
                pendingOpening.save(PendingOpening(targetLibraryId, kind))
                libraries.setActive(targetLibraryId)
                restarter.restart()
            }
            // #374
            SwitchKind.RemoveActive -> {
                // The library active in this process is the one being removed; it is deleted only after the restart.
                val removed = activeLibrary.id()
                audiobook.stop()
                withTimeoutOrNull(STOP_WAIT) { audiobook.state.first { it.book == null } }
                val deletedAccount = removed.takeIf { accountDeleted }
                pendingOpening.save(
                    PendingOpening(targetLibraryId, kind, removedLibraryId = removed, accountDeleted = deletedAccount != null),
                )
                // After the marker, with the switching screen on top: the shell must not see the sign-out and leave for sign-in.
                deletedAccount?.let { clearToken(it) }
                // No other library remains when the target is the removed one: leave none active, so the new process lands on Connect.
                if (targetLibraryId == removed) libraries.deactivateAll() else libraries.setActive(targetLibraryId)
                restarter.restart()
            }
        }
    }

    /** Clears [libraryId]'s token, whose account the server deleted. A failure is logged: the restart removes it anyway. */
    private suspend fun clearToken(libraryId: String) {
        try {
            tokens.clear(libraryId)
        } catch (ex: CancellationException) {
            throw ex
        } catch (ex: Exception) {
            Log.e(TAG, "Unable to clear the token of a library whose account was deleted", ex)
        }
    }

    override fun getPendingOpeningFlow(): Flow<PendingOpening?> = pendingOpening.getFlow()

    override suspend fun clearPendingOpening() = pendingOpening.clear()

    private companion object {
        const val TAG = "DefaultLibrarySwitch"
    }
}
