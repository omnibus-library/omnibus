package com.omnibus.omnibus.data.stats

import android.util.Log
import com.omnibus.omnibus.data.audiobook.position.DeviceTimeZone
import com.omnibus.omnibus.data.network.OmnibusHttpClient
import com.omnibus.omnibus.data.stats.local.ReadingActivityStore
import com.omnibus.omnibus.data.stats.remote.StatsJson
import com.omnibus.omnibus.data.stats.remote.StatsSummaryResponseDto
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
    private val store: ReadingActivityStore,
) : StatsRepository {

    override suspend fun savedActivity(): ReadingActivity? = withContext(ioDispatcher) { store.read() }

    override suspend fun refresh(): ReadingActivityResult = withContext(ioDispatcher) {
        // Taken before the request, so the answer is filed under the account that asked for it, even if that changes.
        val account = store.account()
        val result = request()
        if (account != null && result is ReadingActivityResult.Success) store.save(account, result.activity)
        result
    }

    /** One GET of the stats, reduced to the activity or a [StatsError]. */
    private suspend fun request(): ReadingActivityResult {
        val builder = omnibusHttpClient.request(STATS_PATH) ?: return ReadingActivityResult.NoServer
        val now = timeSource.nowMillis()
        val zone = deviceTimeZone.current()
        // The server cuts the activity to the range, so only all time holds the whole chart and the busiest day. Without
        // the offset it uses the last reading session's, which can put today on the wrong day.
        val url = builder.build().url.newBuilder()
            .addQueryParameter("range", RANGE_ALL_TIME)
            .addQueryParameter("utc_offset_minutes", (zone.getOffset(now) / MILLIS_PER_MINUTE).toString())
            .build()
        val request = builder.url(url).get().build()

        return try {
            omnibusHttpClient.execute(request).use { response ->
                when {
                    response.isSuccessful -> {
                        val dto = StatsJson.decodeFromString<StatsSummaryResponseDto>(response.body.string())
                        ReadingActivityResult.Success(dto.toActivity(today = epochDayAt(now, zone)))
                    }
                    response.code == HTTP_UNAUTHORIZED -> ReadingActivityResult.Failure(StatsError.SessionExpired)
                    else -> ReadingActivityResult.Failure(StatsError.Http(response.code))
                }
            }
        } catch (ex: CancellationException) {
            throw ex
        } catch (ex: IOException) {
            Log.w(TAG, "Unable to reach the server for the stats", ex)
            ReadingActivityResult.Failure(StatsError.Unreachable)
        } catch (ex: Exception) {
            // A body that doesn't decode lands here too.
            Log.w(TAG, "Unexpected stats response", ex)
            ReadingActivityResult.Failure(StatsError.UnexpectedResponse)
        }
    }

    /** Cuts the all-time activity down to the chart's days, keeping the busiest day of all. [today] stands in for a missing as-of day. */
    private fun StatsSummaryResponseDto.toActivity(today: Long): ReadingActivity {
        val lastDay = epochDayOf(asOfDay) ?: today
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
        const val RANGE_ALL_TIME = "all_time"
        const val MILLIS_PER_MINUTE = 60_000
        const val HTTP_UNAUTHORIZED = 401
    }
}
