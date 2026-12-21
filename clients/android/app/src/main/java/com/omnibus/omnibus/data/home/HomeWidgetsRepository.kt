package com.omnibus.omnibus.data.home

import com.omnibus.omnibus.data.clubs.Club
import com.omnibus.omnibus.data.clubs.ClubsRepository
import com.omnibus.omnibus.data.clubs.ClubsResult
import com.omnibus.omnibus.data.library.Book
import com.omnibus.omnibus.data.library.LibraryCategory
import com.omnibus.omnibus.data.library.LibraryPageResult
import com.omnibus.omnibus.data.library.LibraryRepository
import com.omnibus.omnibus.data.library.ShelfPreview
import com.omnibus.omnibus.data.library.ShelfPreviewsResult
import com.omnibus.omnibus.data.library.RecentProgressResult
import com.omnibus.omnibus.data.library.ResumePoint
import com.omnibus.omnibus.data.requests.RequestListing
import com.omnibus.omnibus.data.requests.RequestScope
import com.omnibus.omnibus.data.requests.RequestSummary
import com.omnibus.omnibus.data.requests.RequestsRepository
import com.omnibus.omnibus.data.requests.RequestsResult
import com.omnibus.omnibus.data.series.SeriesInProgressResult
import com.omnibus.omnibus.data.series.SeriesProgress
import com.omnibus.omnibus.data.series.SeriesRepository
import com.omnibus.omnibus.data.stats.ReadingActivity
import com.omnibus.omnibus.data.stats.StatsRange
import com.omnibus.omnibus.data.stats.StatsRepository
import com.omnibus.omnibus.data.stats.StatsResult
import com.omnibus.omnibus.data.stats.StatsSummary
import com.omnibus.omnibus.data.wishlist.WantedBook
import com.omnibus.omnibus.data.wishlist.WishlistListResult
import com.omnibus.omnibus.data.wishlist.WishlistRepository
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.last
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

    /**
     * The reader's stats for the range the widget's figure needs, the activity its bars draw, which comes from the
     * all-time answer because the server cuts the heatmap to the range, and, at 3×2, the month's own answer for its hours.
     *
     * @property activityIsLifetime False at 1×1, which asks only for the figure's range, and when the all-time answer
     *   couldn't be read, so [activity] is that range's and says nothing about whether the reader has read before.
     * @property month Null below 3×2, and when only the month couldn't be read.
     */
    data class Stats(
        val summary: StatsSummary,
        val activity: ReadingActivity,
        val month: StatsSummary? = null,
        val activityIsLifetime: Boolean = true,
    ) : WidgetData

    /**
     * The library's size, and the covers its widget shows in the widget's sort.
     *
     * @property audiobooks How many of the books are audiobooks, or null below 2×2, whose caption doesn't say.
     */
    data class Library(val total: Long, val audiobooks: Long?, val books: List<Book>) : WidgetData

    /** The reader's shelves, in the order the server lists them. */
    data class Shelves(val previews: List<ShelfPreview>) : WidgetData

    /** The books on the reader's wishlist, in the server's order. */
    data class Wishlist(val books: List<WantedBook>) : WidgetData

    /** The series the reader is partway through, most recently read first. */
    data class Series(val series: List<SeriesProgress>) : WidgetData
}

/** How many covers a Library widget of [size] shows. A 1×1 shows only the library's size. */
fun libraryCoverCount(size: WidgetSize): Int = when (size) {
    WidgetSize.OneByOne -> 0
    WidgetSize.TwoByOne -> 4
    WidgetSize.ThreeByOne -> 6
    WidgetSize.TwoByTwo -> 8
    WidgetSize.ThreeByTwo -> 12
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
    private val wishlistRepository: WishlistRepository,
    private val seriesRepository: SeriesRepository,
) : HomeWidgetsRepository {

    private val cache = ConcurrentHashMap<CacheKey, WidgetData>()

    override fun cached(item: HomeItem): WidgetData? = cache[CacheKey(item)]

    override suspend fun load(item: HomeItem): WidgetResult {
        val result = when (item.kind) {
            WidgetKind.CurrentRead -> currentRead()
            WidgetKind.Requests -> requests(item)
            WidgetKind.Clubs -> clubs()
            WidgetKind.Stats -> stats(item)
            WidgetKind.Library -> library(item)
            WidgetKind.Shelves -> shelves()
            WidgetKind.Wishlist -> wishlist()
            WidgetKind.Series -> series()
            // A shortcut has no feed, so nothing asks.
            WidgetKind.Search, WidgetKind.Scanner -> WidgetResult.Failure
        }
        if (result is WidgetResult.Success) cache[CacheKey(item)] = result.data
        return result
    }

    private suspend fun currentRead(): WidgetResult = when (val result = library.getRecentProgressFlow().first()) {
        is RecentProgressResult.Success -> WidgetResult.Success(WidgetData.CurrentRead(result.points))
        is RecentProgressResult.Failure -> WidgetResult.Failure
        RecentProgressResult.NoServer -> WidgetResult.NoServer
    }

    /**
     * The library's size from an All query and, from 2×2, the audiobook count from an Audiobooks query, both in the widget's
     * sort, so the covers come from the All query's first page.
     */
    private suspend fun library(item: HomeItem): WidgetResult = coroutineScope {
        val sort = librarySortOf(item)
        val all = async { library.getBooksPageFlow(LibraryCategory.All.toQuery(sort.sort, sort.direction)).first() }
        val audiobooks = if (item.size.rows == 1) {
            null
        } else {
            async { library.getBooksPageFlow(LibraryCategory.Audiobooks.toQuery(sort.sort, sort.direction)).first() }
        }
        val counted = all.await()
        val audio = audiobooks?.await()
        when {
            counted is LibraryPageResult.NoServer || audio is LibraryPageResult.NoServer -> WidgetResult.NoServer
            counted is LibraryPageResult.Success && (audio == null || audio is LibraryPageResult.Success) -> {
                val page = counted.page
                WidgetResult.Success(
                    WidgetData.Library(
                        total = page.total ?: page.books.size.toLong(),
                        audiobooks = (audio as? LibraryPageResult.Success)?.page?.let { it.total ?: it.books.size.toLong() },
                        books = page.books.take(libraryCoverCount(item.size)),
                    ),
                )
            }
            else -> WidgetResult.Failure
        }
    }

    private suspend fun wishlist(): WidgetResult = when (val result = wishlistRepository.wanted()) {
        is WishlistListResult.Success -> WidgetResult.Success(WidgetData.Wishlist(result.books))
        WishlistListResult.NoServer -> WidgetResult.NoServer
        is WishlistListResult.Failed -> WidgetResult.Failure
    }

    private suspend fun series(): WidgetResult = when (val result = seriesRepository.inProgress()) {
        is SeriesInProgressResult.Success -> WidgetResult.Success(WidgetData.Series(result.series))
        SeriesInProgressResult.NoServer -> WidgetResult.NoServer
        is SeriesInProgressResult.Failure -> WidgetResult.Failure
    }

    /** The last emission, since a shelf list may answer from its cache before it answers from the server. */
    private suspend fun shelves(): WidgetResult = when (val result = library.getShelfPreviewsFlow().last()) {
        is ShelfPreviewsResult.Success -> WidgetResult.Success(WidgetData.Shelves(result.previews))
        ShelfPreviewsResult.NoServer -> WidgetResult.NoServer
        is ShelfPreviewsResult.Failure -> WidgetResult.Failure
    }

    /**
     * The figure's range for the headline and, from 2×1, the all-time answer for the bars, since the server cuts the
     * heatmap to the range and a week starts on Monday. The two are asked together. Only the figure's failure fails the
     * widget: the bars fall back to the figure's own days when the all-time answer can't be read.
     */
    private suspend fun stats(item: HomeItem): WidgetResult = coroutineScope {
        val range = StatsFigure.fromKey(item.optionValue()).range
        val figure = async { statsRepository.load(range) }
        val chart = if (item.size == WidgetSize.OneByOne) null else async { statsRepository.load(StatsRange.Lifetime) }
        val month = if (item.size == WidgetSize.ThreeByTwo && range != StatsRange.Month) async { statsRepository.load(StatsRange.Month) } else null
        val counted = figure.await()
        val allTime = chart?.await()
        // The month and the all-time answer are bonuses: without them the card shows what it has rather than failing.
        val monthly = (month?.await() ?: counted.takeIf { item.size == WidgetSize.ThreeByTwo }) as? StatsResult.Success
        val lifetime = allTime as? StatsResult.Success
        when {
            counted is StatsResult.NoServer || allTime is StatsResult.NoServer -> WidgetResult.NoServer
            counted is StatsResult.Success ->
                WidgetResult.Success(WidgetData.Stats(counted.summary, (lifetime ?: counted).summary.activity, monthly?.summary, activityIsLifetime = lifetime != null))
            else -> WidgetResult.Failure
        }
    }

    /** Clubs being off is a failure here: a widget that is off is not shown, so nothing is left to say. */
    private suspend fun clubs(): WidgetResult = when (val result = clubsRepository.list()) {
        is ClubsResult.Success -> WidgetResult.Success(WidgetData.Clubs(result.clubs))
        ClubsResult.NoServer -> WidgetResult.NoServer
        ClubsResult.Disabled, is ClubsResult.Failure -> WidgetResult.Failure
    }

    /** Counts the reader's own requests or everyone's, and lists the newest when the widget has room to show them: a line at 3×1, two at 2×2 and up. */
    private suspend fun requests(item: HomeItem): WidgetResult = coroutineScope {
        val counted = async { requestsRepository.summary(RequestScope.fromWire(item.optionValue())) }
        val listed = if (item.size.rows > 1 || item.size == WidgetSize.ThreeByOne) async { requestsRepository.list() } else null
        val summary = counted.await()
        // At 3×1 the newest request is an extra beside the pie, so a list that can't be read leaves it out.
        val listings = listed?.await()?.takeIf { it is RequestsResult.Success || item.size.rows > 1 } ?: RequestsResult.Success(emptyList())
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
