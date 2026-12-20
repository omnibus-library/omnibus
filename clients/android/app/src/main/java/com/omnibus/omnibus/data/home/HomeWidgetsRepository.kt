package com.omnibus.omnibus.data.home

import com.omnibus.omnibus.data.clubs.Club
import com.omnibus.omnibus.data.clubs.ClubsRepository
import com.omnibus.omnibus.data.clubs.ClubsResult
import com.omnibus.omnibus.data.library.LibraryRepository
import com.omnibus.omnibus.data.library.RecentProgressResult
import com.omnibus.omnibus.data.library.ResumePoint
import com.omnibus.omnibus.data.requests.RequestListing
import com.omnibus.omnibus.data.requests.RequestScope
import com.omnibus.omnibus.data.requests.RequestSummary
import com.omnibus.omnibus.data.requests.RequestsRepository
import com.omnibus.omnibus.data.requests.RequestsResult
import com.omnibus.omnibus.data.stats.StatsRepository
import com.omnibus.omnibus.data.stats.StatsResult
import com.omnibus.omnibus.data.stats.StatsSummary
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject

/** What one widget shows, as its data layer reads it. The UI folds each into what it draws. */
sealed interface WidgetData {

    /** The reader's books in progress, as the Library's Continue cards read them. */
    data class CurrentRead(val points: List<ResumePoint>) : WidgetData

    /** The request counts, and the newest requests of every reader when the widget is tall enough to list them. */
    data class Requests(val summary: RequestSummary, val listings: List<RequestListing>) : WidgetData

    /** The reader's clubs, in the order of the clubs list. */
    data class Clubs(val clubs: List<Club>) : WidgetData

    /** The reader's stats for the range the widget's figure needs. */
    data class Stats(val summary: StatsSummary) : WidgetData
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
    private val requestsRepository: RequestsRepository,
    private val clubsRepository: ClubsRepository,
    private val statsRepository: StatsRepository,
) : HomeWidgetsRepository {

    private val cache = ConcurrentHashMap<CacheKey, WidgetData>()

    override fun cached(item: HomeItem): WidgetData? = cache[CacheKey(item)]

    override suspend fun load(item: HomeItem): WidgetResult {
        val result = when (item.kind) {
            WidgetKind.CurrentRead -> currentRead()
            WidgetKind.Requests -> requests(item)
            WidgetKind.Clubs -> clubs()
            WidgetKind.Stats -> stats(item)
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

    /** One call for the widget: the figure's range, since the streak, the year's books, today's minutes and the week's days don't depend on it. */
    private suspend fun stats(item: HomeItem): WidgetResult = when (val result = statsRepository.load(StatsFigure.fromKey(item.optionValue()).range)) {
        is StatsResult.Success -> WidgetResult.Success(WidgetData.Stats(result.summary))
        StatsResult.NoServer -> WidgetResult.NoServer
        is StatsResult.Failure -> WidgetResult.Failure
    }

    /** Clubs being off is a failure here: a widget that is off is not shown, so nothing is left to say. */
    private suspend fun clubs(): WidgetResult = when (val result = clubsRepository.list()) {
        is ClubsResult.Success -> WidgetResult.Success(WidgetData.Clubs(result.clubs))
        ClubsResult.NoServer -> WidgetResult.NoServer
        ClubsResult.Disabled, is ClubsResult.Failure -> WidgetResult.Failure
    }

    /** Counts the reader's own requests or everyone's, and lists the newest when the widget has two rows to show them in. */
    private suspend fun requests(item: HomeItem): WidgetResult = coroutineScope {
        val counted = async { requestsRepository.summary(RequestScope.fromWire(item.optionValue())) }
        val listed = if (item.size.rows > 1) async { requestsRepository.list() } else null
        val summary = counted.await()
        val listings = listed?.await() ?: RequestsResult.Success(emptyList())
        when {
            summary is RequestsResult.NoServer || listings is RequestsResult.NoServer -> WidgetResult.NoServer
            summary is RequestsResult.Success && listings is RequestsResult.Success ->
                WidgetResult.Success(WidgetData.Requests(summary.value, listings.value))
            else -> WidgetResult.Failure
        }
    }

    /** A widget's data depends on its kind, its size and its options, such as the scope of Requests. */
    private data class CacheKey(val kind: WidgetKind, val size: WidgetSize, val options: Map<String, String>) {
        constructor(item: HomeItem) : this(item.kind, item.size, item.options)
    }
}
