package com.omnibus.omnibus.data.stats.remote

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** Reads the stats summary, which holds many more figures than the app shows, so unknown keys are ignored. */
internal val StatsJson = Json { ignoreUnknownKeys = true }

/**
 * The part of `GET api/stats` the app reads. [heatmap] has no default, so a body without it is an unexpected response
 * rather than a reader with no activity.
 */
@Serializable
internal data class StatsSummaryResponseDto(
    @SerialName("as_of_day") val asOfDay: String = "",
    val heatmap: List<DayActivityDto>,
)

/** The seconds read and listened on one `YYYY-MM-DD` day. The server sends active days only. */
@Serializable
internal data class DayActivityDto(
    val day: String,
    val seconds: Long,
)
