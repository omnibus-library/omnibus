package com.omnibus.omnibus.data.stats

import android.util.Log
import com.omnibus.omnibus.data.audiobook.position.DeviceTimeZone
import com.omnibus.omnibus.data.network.OmnibusHttpClient
import com.omnibus.omnibus.data.stats.remote.BookSuperlativeDto
import com.omnibus.omnibus.data.stats.remote.FinishedBookDto
import com.omnibus.omnibus.data.stats.remote.MonthCountDto
import com.omnibus.omnibus.data.stats.remote.PeriodComparisonDto
import com.omnibus.omnibus.data.stats.remote.RankedEntityDto
import com.omnibus.omnibus.data.stats.remote.StatsJson
import com.omnibus.omnibus.data.stats.remote.StatsSummaryResponseDto
import com.omnibus.omnibus.data.stats.remote.SuperlativesDto
import com.omnibus.omnibus.di.IoDispatcher
import com.omnibus.omnibus.di.TimeSource
import java.io.IOException
import javax.inject.Inject
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext

/**
 * Default [StatsRepository]. Every failure becomes a result, so no exception leaves this class,
 * except cancellation, which always propagates.
 */
class DefaultStatsRepository @Inject constructor(
    @param:IoDispatcher private val ioDispatcher: CoroutineDispatcher,
    private val omnibusHttpClient: OmnibusHttpClient,
    private val timeSource: TimeSource,
    private val deviceTimeZone: DeviceTimeZone,
) : StatsRepository {

    override suspend fun load(range: StatsRange): StatsResult = withContext(ioDispatcher) { request(range) }

    override fun today(): Long = epochDayAt(timeSource.nowMillis(), deviceTimeZone.current())

    /** One GET of the stats for [range], reduced to its summary or a [StatsError]. */
    private suspend fun request(range: StatsRange): StatsResult {
        val builder = omnibusHttpClient.request(STATS_PATH) ?: return StatsResult.NoServer
        val now = timeSource.nowMillis()
        val zone = deviceTimeZone.current()
        // Without the offset the server uses the last reading session's, which can put today on the wrong day.
        val url = builder.build().url.newBuilder()
            .addQueryParameter("range", range.wireName)
            .addQueryParameter("utc_offset_minutes", (zone.getOffset(now) / MILLIS_PER_MINUTE).toString())
            .build()
        val request = builder.url(url).get().build()

        return try {
            omnibusHttpClient.execute(request).use { response ->
                when {
                    response.isSuccessful -> {
                        val dto = StatsJson.decodeFromString<StatsSummaryResponseDto>(response.body.string())
                        StatsResult.Success(dto.toSummary(today = epochDayAt(now, zone)))
                    }
                    response.code == HTTP_UNAUTHORIZED -> StatsResult.Failure(StatsError.SessionExpired)
                    else -> StatsResult.Failure(StatsError.Http(response.code))
                }
            }
        } catch (ex: CancellationException) {
            throw ex
        } catch (ex: IOException) {
            Log.w(TAG, "Unable to reach the server for the stats", ex)
            StatsResult.Failure(StatsError.Unreachable)
        } catch (ex: Exception) {
            // A body that doesn't decode lands here too.
            Log.w(TAG, "Unexpected stats response", ex)
            StatsResult.Failure(StatsError.UnexpectedResponse)
        }
    }

    /** [today] stands in for a missing as-of day. */
    private fun StatsSummaryResponseDto.toSummary(today: Long): StatsSummary {
        val lastDay = epochDayOf(asOfDay) ?: today
        return StatsSummary(
            asOfDay = lastDay,
            activity = toActivity(lastDay),
            readingSeconds = readingSeconds,
            listeningSeconds = listeningSeconds,
            booksFinished = booksFinished,
            pagesRead = pagesRead,
            pagesDetail = PagesDetail(
                measuredBooks = pagesDetail.measuredBooks,
                unmeasuredBooks = pagesDetail.unmeasuredBooks,
                audioBooks = pagesDetail.audioBooks,
            ),
            averageStars = avgStars,
            previous = previous?.toTotals(),
            currentRunDays = currentStreakDays,
            longestRunDays = longestStreakDays,
            booksThisYear = booksThisYear,
            secondsByHour = slots(HOURS_PER_DAY, hourOfDay.map { it.hour to it.seconds }),
            secondsByWeekday = slots(WEEKDAYS, dayOfWeek.map { it.weekday to it.seconds }),
            unzonedSeconds = unzonedSeconds.coerceAtLeast(0),
            // A genre with no books would be a slice of nothing.
            genreShares = genreShare.filter { it.books > 0 }.map { GenreShare(name = it.name, books = it.books) },
            genreTaggedBooks = genreTaggedBooks.coerceAtLeast(0),
            booksActive = booksActive.coerceAtLeast(0),
            records = superlatives.toRecords(),
            busiestWeekStartDay = busiestWeekStart?.let(::epochDayOf),
            busiestWeekSeconds = busiestWeekSeconds.coerceAtLeast(0),
            topAuthors = topAuthors.map { it.toRankedTime() },
            topSubjects = topTags.map { it.toRankedTime() },
            booksPerMonth = booksPerMonth.mapNotNull { it.toMonthBooks() },
            finishedBooks = finishedBooks.map { it.toFinishedBook() },
            sessions = sessions.coerceAtLeast(0),
            minutesToday = dailyGoals.minutesToday,
            minutesGoal = dailyGoals.minutes?.target,
        )
    }

    /** A biggest day whose day can't be read is left out, as there is nothing to name it by. */
    private fun SuperlativesDto.toRecords() = StatsRecords(
        longestBook = longestBook?.toRecord(),
        shortestBook = shortestBook?.toRecord(),
        fastestRead = fastestRead?.toRecord(),
        longestSitting = longestSit?.toRecord(),
        biggestDay = biggestDay?.let { day -> epochDayOf(day.day)?.let { DayRecord(day = it, seconds = day.seconds) } },
    )

    private fun BookSuperlativeDto.toRecord() = BookRecord(bookId = bookUuid, title = title, value = value)

    /** A month that can't be read is left out, as there is nothing to place it by. */
    private fun MonthCountDto.toMonthBooks(): MonthBooks? {
        val match = MONTH_PATTERN.matchEntire(month) ?: return null
        val monthNumber = match.groupValues[2].toInt()
        if (monthNumber !in 1..MONTHS_PER_YEAR) return null
        return MonthBooks(year = match.groupValues[1].toInt(), month = monthNumber, books = books.coerceAtLeast(0))
    }

    /** A blank author reads as none. */
    private fun FinishedBookDto.toFinishedBook() = FinishedBook(
        bookUuid = bookUuid,
        title = title,
        author = author?.takeIf { it.isNotBlank() },
        hasCover = coverUrl != null,
        rating = rating,
    )

    private fun RankedEntityDto.toRankedTime() = RankedTime(name = name, seconds = seconds)

    /** [count] totals, one per slot, from the server's (slot, seconds) [buckets]. A slot it didn't send is zero. */
    private fun slots(count: Int, buckets: List<Pair<Int, Long>>): List<Long> {
        val totals = LongArray(count)
        for ((slot, seconds) in buckets) {
            if (slot in 0 until count && seconds > 0) totals[slot] += seconds
        }
        return totals.toList()
    }

    private fun PeriodComparisonDto.toTotals() = PeriodTotals(
        booksFinished = booksFinished,
        averageStars = avgStars,
        listeningSeconds = listeningSeconds,
        pagesRead = pagesRead,
    )

    /**
     * Cuts the activity down to the chart's days, keeping the busiest day the server sent. The server cuts the heatmap
     * to the range, so only the all-time answer holds the whole chart and the busiest day of all.
     */
    private fun StatsSummaryResponseDto.toActivity(lastDay: Long): ReadingActivity {
        val totals = mutableMapOf<Long, Long>()
        for (entry in heatmap) {
            val day = epochDayOf(entry.day) ?: continue
            if (entry.seconds > 0) totals[day] = (totals[day] ?: 0L) + entry.seconds
        }
        return ReadingActivity(
            lastDay = lastDay,
            busiestDaySeconds = totals.values.maxOrNull() ?: 0L,
            secondsByDay = totals.filterKeys { it in (lastDay - ACTIVITY_DAYS + 1)..lastDay },
        )
    }

    private companion object {
        const val TAG = "DefaultStatsRepository"
        const val STATS_PATH = "api/stats"
        const val MILLIS_PER_MINUTE = 60_000
        const val HTTP_UNAUTHORIZED = 401
        const val MONTHS_PER_YEAR = 12

        /** A `YYYY-MM` month. */
        val MONTH_PATTERN = Regex("""(\d{4})-(\d{2})""")

        /** The range's `range` query value. */
        val StatsRange.wireName: String
            get() = when (this) {
                StatsRange.Week -> "week"
                StatsRange.Month -> "month"
                StatsRange.Year -> "year"
                StatsRange.Lifetime -> "all_time"
            }
    }
}
