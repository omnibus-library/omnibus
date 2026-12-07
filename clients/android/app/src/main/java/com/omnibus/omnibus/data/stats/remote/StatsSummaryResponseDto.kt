package com.omnibus.omnibus.data.stats.remote

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * Reads the stats summary, which holds many more figures than the app shows, so unknown keys are ignored. A null where
 * a field has a non-null default reads as that default.
 */
internal val StatsJson = Json {
    ignoreUnknownKeys = true
    coerceInputValues = true
}

/**
 * The part of `GET api/stats` the app reads. [heatmap] has no default, so a body without it is an unexpected response
 * rather than a reader with no activity.
 */
@Serializable
internal data class StatsSummaryResponseDto(
    @SerialName("as_of_day") val asOfDay: String = "",
    val heatmap: List<DayActivityDto>,
    @SerialName("reading_seconds") val readingSeconds: Long = 0,
    @SerialName("listening_seconds") val listeningSeconds: Long = 0,
    @SerialName("books_finished") val booksFinished: Int = 0,
    @SerialName("pages_read") val pagesRead: Long? = null,
    @SerialName("pages_detail") val pagesDetail: PagesDetailDto = PagesDetailDto(),
    @SerialName("avg_stars") val avgStars: Double? = null,
    val previous: PeriodComparisonDto? = null,
    @SerialName("current_streak_days") val currentStreakDays: Int = 0,
    @SerialName("longest_streak_days") val longestStreakDays: Int = 0,
    @SerialName("books_this_year") val booksThisYear: Int? = null,
)

/** The seconds read and listened on one `YYYY-MM-DD` day. The server sends active days only. */
@Serializable
internal data class DayActivityDto(
    val day: String,
    val seconds: Long,
)

/** How the range's books split by whether their pages can be measured. */
@Serializable
internal data class PagesDetailDto(
    @SerialName("measured_books") val measuredBooks: Int = 0,
    @SerialName("unmeasured_books") val unmeasuredBooks: Int = 0,
    @SerialName("audio_books") val audioBooks: Int = 0,
)

/** The same elapsed stretch of the range before. All zero, with no rating, for all time. */
@Serializable
internal data class PeriodComparisonDto(
    @SerialName("books_finished") val booksFinished: Int = 0,
    @SerialName("avg_stars") val avgStars: Double? = null,
    @SerialName("listening_seconds") val listeningSeconds: Long = 0,
    @SerialName("pages_read") val pagesRead: Long = 0,
)
