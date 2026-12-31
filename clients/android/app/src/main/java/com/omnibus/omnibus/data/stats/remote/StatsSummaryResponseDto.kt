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
    @SerialName("hour_of_day") val hourOfDay: List<HourBucketDto> = emptyList(),
    @SerialName("day_of_week") val dayOfWeek: List<WeekdayBucketDto> = emptyList(),
    @SerialName("unzoned_seconds") val unzonedSeconds: Long = 0,
    @SerialName("genre_share") val genreShare: List<GenreShareDto> = emptyList(),
    @SerialName("genre_tagged_books") val genreTaggedBooks: Int = 0,
    @SerialName("books_active") val booksActive: Int = 0,
    val superlatives: SuperlativesDto = SuperlativesDto(),
    @SerialName("busiest_week_start") val busiestWeekStart: String? = null,
    @SerialName("busiest_week_seconds") val busiestWeekSeconds: Long = 0,
    @SerialName("top_authors") val topAuthors: List<RankedEntityDto> = emptyList(),
    @SerialName("top_tags") val topTags: List<RankedEntityDto> = emptyList(),
    @SerialName("books_per_month") val booksPerMonth: List<MonthCountDto> = emptyList(),
    @SerialName("finished_books") val finishedBooks: List<FinishedBookDto> = emptyList(),
    val sessions: Long = 0,
    @SerialName("daily_goals") val dailyGoals: DailyGoalsDto = DailyGoalsDto(),
)

/** The reader's daily goals and today's minutes, none of which depend on the range. */
@Serializable
internal data class DailyGoalsDto(
    val minutes: DailyGoalDto? = null,
    @SerialName("minutes_today") val minutesToday: Long? = null,
)

/** A daily goal's target. Its progress is [DailyGoalsDto.minutesToday], which is set with or without a goal. */
@Serializable
internal data class DailyGoalDto(val target: Long)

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

/**
 * The seconds in one hour of the day, from 0 to 23, on the clock where each session was recorded. A bucket without
 * its hour reads as -1, which no hour matches.
 */
@Serializable
internal data class HourBucketDto(
    val hour: Int = -1,
    val seconds: Long = 0,
)

/**
 * The seconds on one weekday, from 0 for Monday to 6 for Sunday, on the clock where each session was recorded. Its
 * `label` is left unread, so the rows keep the app's English names.
 */
@Serializable
internal data class WeekdayBucketDto(
    val weekday: Int = -1,
    val seconds: Long = 0,
)

/** One genre of the range's books, with how many of them have it. */
@Serializable
internal data class GenreShareDto(
    val name: String = "",
    val books: Int = 0,
)

/** The range's records. Each is absent when the range has none. */
@Serializable
internal data class SuperlativesDto(
    @SerialName("longest_book") val longestBook: BookSuperlativeDto? = null,
    @SerialName("shortest_book") val shortestBook: BookSuperlativeDto? = null,
    @SerialName("fastest_read") val fastestRead: BookSuperlativeDto? = null,
    @SerialName("longest_sit") val longestSit: BookSuperlativeDto? = null,
    @SerialName("biggest_day") val biggestDay: DayActivityDto? = null,
)

/** A book that holds a record. `value` is pages, days or seconds, depending on the record. */
@Serializable
internal data class BookSuperlativeDto(
    @SerialName("book_uuid") val bookUuid: String = "",
    val title: String = "",
    val value: Long = 0,
)

/** An author or tag, with the seconds spent in its books in the range. */
@Serializable
internal data class RankedEntityDto(
    val name: String = "",
    val seconds: Long = 0,
)

/** The books finished in one `YYYY-MM` month. */
@Serializable
internal data class MonthCountDto(
    val month: String = "",
    val books: Int = 0,
)

/** A book finished in the range. `cover_url` is only read for whether it is there. */
@Serializable
internal data class FinishedBookDto(
    @SerialName("book_uuid") val bookUuid: String = "",
    val title: String = "",
    val author: String? = null,
    @SerialName("cover_url") val coverUrl: String? = null,
    val rating: Double? = null,
)
