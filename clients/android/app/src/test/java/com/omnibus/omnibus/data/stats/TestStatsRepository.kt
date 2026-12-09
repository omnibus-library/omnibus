package com.omnibus.omnibus.data.stats

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation

/**
 * In-memory [StatsRepository] for tests. A [load] takes its result from the queue for its range in [results] *before*
 * it waits on the head of that range's [gates], so a gated call still returns the result it queued. A call with no
 * result never answers.
 */
class TestStatsRepository : StatsRepository {

    /** Each range's next results, in call order. */
    val results = mutableMapOf<StatsRange, ArrayDeque<StatsResult>>()

    /** When a range's queue is non-empty, its next call waits on the head after taking its result. */
    val gates = mutableMapOf<StatsRange, ArrayDeque<CompletableDeferred<Unit>>>()

    /** What [today] answers. */
    var deviceToday: Long = 0L

    /** Every range [load] was called for, in call order. */
    val loads = mutableListOf<StatsRange>()

    /** Queues [result] as the next answer for [range]. */
    fun answer(range: StatsRange, result: StatsResult) {
        results.getOrPut(range) { ArrayDeque() } += result
    }

    /** Makes the next call for [range] wait on [gate]. */
    fun gate(range: StatsRange, gate: CompletableDeferred<Unit>) {
        gates.getOrPut(range) { ArrayDeque() } += gate
    }

    override suspend fun load(range: StatsRange): StatsResult {
        loads += range
        val result = results[range]?.removeFirstOrNull() ?: awaitCancellation()
        gates[range]?.removeFirstOrNull()?.await()
        return result
    }

    override fun today(): Long = deviceToday
}
