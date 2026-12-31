package com.omnibus.omnibus.data.libraries

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow

/** A [LibrarySwitch] that records its calls. [commitGate], when set, holds [commit] until it is completed. */
class TestLibrarySwitch : LibrarySwitch {

    /** One call to [commit]. */
    data class Commit(val targetLibraryId: String, val kind: SwitchKind, val accountDeleted: Boolean)

    /** Every commit, in call order. */
    val commitCalls = mutableListOf<Commit>()

    /** The (target id, kind) of each commit, in call order. */
    val commits: List<Pair<String, SwitchKind>> get() = commitCalls.map { it.targetLibraryId to it.kind }

    /** When non-null, [commit] waits for it before it records anything. */
    var commitGate: CompletableDeferred<Unit>? = null

    /** The pending opening, as the flow reports it. */
    val pending = MutableStateFlow<PendingOpening?>(null)

    /** How many times [clearPendingOpening] was called. */
    var clears = 0

    override suspend fun commit(targetLibraryId: String, kind: SwitchKind, accountDeleted: Boolean) {
        commitGate?.await()
        commitCalls += Commit(targetLibraryId, kind, accountDeleted)
    }

    override fun getPendingOpeningFlow(): Flow<PendingOpening?> = pending

    override suspend fun clearPendingOpening() {
        clears++
        pending.value = null
    }
}
