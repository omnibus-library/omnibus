package com.omnibus.omnibus.data.stats

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation

/**
 * In-memory [StatsRepository] for tests. A [refresh] takes its result from [results] *before* it waits on the head of
 * [gates], so a gated call still returns the result it queued. A call with no result never answers.
 */
class TestStatsRepository : StatsRepository {

    /** The next call's result, in call order. */
    val results = ArrayDeque<ReadingActivityResult>()

    /** When non-empty, the next call waits on the head after taking its result. */
    val gates = ArrayDeque<CompletableDeferred<Unit>>()

    /** What [savedActivity] answers. */
    var saved: ReadingActivity? = null

    override suspend fun savedActivity(): ReadingActivity? = saved

    /** How many times [refresh] was called. */
    var refreshCalls = 0
        private set

    override suspend fun refresh(): ReadingActivityResult {
        refreshCalls++
        val result = results.removeFirstOrNull() ?: awaitCancellation()
        gates.removeFirstOrNull()?.await()
        return result
    }
}
