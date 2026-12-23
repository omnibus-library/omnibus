package com.omnibus.omnibus.data.home

import kotlinx.coroutines.awaitCancellation

/**
 * In-memory [HomeWidgetsRepository] for tests. [results] holds what [load] answers for each kind, and a kind with none
 * never answers, so its widget stays loading. Every call to [load] is recorded in [loads].
 */
class TestHomeWidgetsRepository : HomeWidgetsRepository {

    /** What [load] answers, by kind. */
    val results = mutableMapOf<WidgetKind, WidgetResult>()

    /** What [cached] returns, by kind. */
    val cache = mutableMapOf<WidgetKind, WidgetData>()

    /** Every item passed to [load], in call order. */
    val loads = mutableListOf<HomeItem>()

    override fun cached(item: HomeItem): WidgetData? = cache[item.kind]

    override suspend fun load(item: HomeItem): WidgetResult {
        loads += item
        return results[item.kind] ?: awaitCancellation()
    }
}
