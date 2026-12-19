package com.omnibus.omnibus.data.home

import com.omnibus.omnibus.data.library.LibraryRepository
import com.omnibus.omnibus.data.library.RecentProgressResult
import com.omnibus.omnibus.data.library.ResumePoint
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.first
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject

/** What one widget shows, as its data layer reads it. The UI folds each into what it draws. */
sealed interface WidgetData {

    /** The reader's books in progress, as the Library's Continue cards read them. */
    data class CurrentRead(val points: List<ResumePoint>) : WidgetData
}

/** The outcome of loading one widget. */
sealed interface WidgetResult {
    data class Success(val data: WidgetData) : WidgetResult

    /** The widget's feed failed, whatever the cause. */
    data object Failure : WidgetResult

    /** No server is saved, so nothing was asked. */
    data object NoServer : WidgetResult
}

/** Loads the data behind each Home widget, and remembers the last good copy of each for the session. */
interface HomeWidgetsRepository {

    /** The last good data of [item]'s widget, or null when it hasn't loaded in this session. */
    fun cached(item: HomeItem): WidgetData?

    /** Loads [item]'s widget. A failure is a result, so nothing throws except cancellation. */
    suspend fun load(item: HomeItem): WidgetResult
}

/**
 * Default [HomeWidgetsRepository]. It is unscoped, so each Home view model holds its own cache, which ends with the
 * signed-in shell: one reader's widgets never show to the next.
 */
class DefaultHomeWidgetsRepository @Inject constructor(
    private val library: LibraryRepository,
) : HomeWidgetsRepository {

    private val cache = ConcurrentHashMap<CacheKey, WidgetData>()

    override fun cached(item: HomeItem): WidgetData? = cache[CacheKey(item)]

    override suspend fun load(item: HomeItem): WidgetResult {
        val result = when (item.kind) {
            WidgetKind.CurrentRead -> currentRead()
            // Kinds are added as their widgets land, and until then they never answer.
            else -> awaitCancellation()
        }
        if (result is WidgetResult.Success) cache[CacheKey(item)] = result.data
        return result
    }

    private suspend fun currentRead(): WidgetResult = when (val result = library.getRecentProgressFlow().first()) {
        is RecentProgressResult.Success -> WidgetResult.Success(WidgetData.CurrentRead(result.points))
        is RecentProgressResult.Failure -> WidgetResult.Failure
        RecentProgressResult.NoServer -> WidgetResult.NoServer
    }

    /** A widget's data depends on its kind and its options, such as the scope of Requests. */
    private data class CacheKey(val kind: WidgetKind, val options: Map<String, String>) {
        constructor(item: HomeItem) : this(item.kind, item.options)
    }
}
