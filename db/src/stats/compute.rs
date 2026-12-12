//! SQL-heavy aggregation body for [`super::user_stats`]: `compute` runs one
//! query per [`StatsSummary`] field and assembles the result. Sibling modules
//! hold the rollups that grew their own sub-topic — `dnf` for the reads given
//! up on, `genre` for the donut,
//! `pages` for the page estimate, `patterns` for the time-of-day and
//! day-of-week strips, `ratings` for the star metrics, `superlatives` for
//! the window's most-X figures — keeping each file under the house
//! line-count cap.
//!
//! `offset_minutes` threads through everything with a day boundary. It is the
//! reader's calendar for this request, and `calendar` builds every expression
//! that applies it; see the module docs on `super`.

use omnibus_shared::{
    DayActivity, FinishedBook, MonthCount, PeriodComparison, RankedEntity, StatsRange, StatsSummary,
};
use sqlx::{Row, SqlitePool};

use crate::metadata_overrides::sql::{
    effective_text_sql, effective_value_sql, override_join_sql, override_present_sql,
    overrides_win_sql,
};

use super::{
    calendar, dnf, genre, goals, pages, patterns, ratings, sessionize, streak, superlatives,
    StatsError,
};

/// How many rows the top-authors / top-tags rollups return.
const TOP_N: i64 = 8;

/// Cap on the finished-books rail. `books_finished` counts every completion
/// via [`finished_count`]; this only bounds the rendered list so an
/// `AllTime` range on a long-lived library can't return an unbounded vec.
pub(super) const FINISHED_BOOKS_LIMIT: i64 = 100;

/// The book-scoped session union reused by the top-N rollups: one
/// `(book_uuid, secs)` row per reading and listening session in the window.
/// Bind order is `user_id, start, user_id, start`.
pub(super) const SESSION_BOOK_SECS: &str = concat!(
    "SELECT book_uuid, seconds_read AS secs FROM reading_sessions \
        WHERE user_id = ? AND started_at >= ? AND ",
    kept!("reading_sessions"),
    " \
     UNION ALL \
     SELECT book_uuid, seconds_listened AS secs FROM listening_sessions \
        WHERE user_id = ? AND started_at >= ? AND ",
    kept!("listening_sessions")
);

/// The time-scoped session union, reused by the busiest-week rollup, the
/// sitting count and the superlatives: one
/// `(book_uuid, started_at, ended_at, secs, is_audio)` checkpoint row per
/// session in the window, where `is_audio` discriminates the two tables for
/// [`sessionize::stitched`]. Bind order is `user_id, start, user_id, start`.
pub(super) const SESSION_ROWS: &str = concat!(
    "SELECT book_uuid, started_at, ended_at, seconds_read AS secs, 0 AS is_audio \
        FROM reading_sessions WHERE user_id = ? AND started_at >= ? AND ",
    kept!("reading_sessions"),
    " \
     UNION ALL \
     SELECT book_uuid, started_at, ended_at, seconds_listened AS secs, 1 AS is_audio \
        FROM listening_sessions WHERE user_id = ? AND started_at >= ? AND ",
    kept!("listening_sessions")
);

/// The **unwindowed** session union for one user: one `(book_uuid, started_at,
/// secs)` row per reading and listening session on record. Bind order is
/// `user_id, user_id`.
// Separate from `SESSION_ROWS`: a figure about how a book was read must not be
// clipped to a period, or a March-to-April read reports as an April sprint.
pub(super) const USER_SESSION_ROWS: &str = concat!(
    "SELECT book_uuid, started_at, seconds_read AS secs FROM reading_sessions \
        WHERE user_id = ? AND ",
    kept!("reading_sessions"),
    " \
     UNION ALL \
     SELECT book_uuid, started_at, seconds_listened AS secs FROM listening_sessions \
        WHERE user_id = ? AND ",
    kept!("listening_sessions")
);

/// Completion events for a user, unioned across the two ways a book can be
/// "finished": a 100% journal entry (keyed on `created_at`) and a finished read
/// (keyed on its end; a deleted or undated read is no completion). `is_read`
/// tells them apart for [`live_completions`], which counts each finished read
/// once and a journal-only book once. Bind order is `user_id, user_id`.
pub(super) const FINISHED_EVENTS: &str = concat!(
    "SELECT book_uuid, created_at AS finished_at, 0 AS is_read FROM journal_entries \
        WHERE user_id = ? AND progress = 100 AND ",
    kept!("journal_entries"),
    " \
     UNION ALL \
     SELECT book_uuid, ended_at AS finished_at, 1 AS is_read FROM reading_attempts \
        WHERE user_id = ? AND outcome = 'finished' AND deleted_at IS NULL \
          AND ended_at IS NOT NULL AND ",
    kept!("reading_attempts")
);

/// [`FINISHED_EVENTS`] narrowed to completions on a book that still exists, the
/// liveness filter **every** completion metric shares (so one that opts out has
/// to do so visibly). Same `(book_uuid, finished_at, is_read)` shape, same two binds.
pub(super) fn live_finished_events() -> String {
    format!(
        "SELECT f.book_uuid AS book_uuid, f.finished_at AS finished_at, f.is_read AS is_read \
         FROM ({FINISHED_EVENTS}) f \
         JOIN books b ON b.uuid = f.book_uuid"
    )
}

/// One `(book_uuid, finished_at)` row per completion whose time passes `window`
/// (a predicate on `f.finished_at`): every finished read, so a reread counts
/// again, and a book's newest 100% journal entry only when no read of it
/// finished in the window — finishing it both ways is one completion. Binds:
/// `user_id, user_id`, then `window`'s.
pub(super) fn live_completions(window: &str) -> String {
    format!(
        "SELECT book_uuid, finished_at FROM ( \
             SELECT f.book_uuid AS book_uuid, f.finished_at AS finished_at, f.is_read AS is_read, \
                    MAX(f.is_read) OVER (PARTITION BY f.book_uuid) AS any_read, \
                    ROW_NUMBER() OVER ( \
                        PARTITION BY f.book_uuid, f.is_read ORDER BY f.finished_at DESC \
                    ) AS nth \
             FROM ({}) f WHERE {window} \
         ) WHERE is_read = 1 OR (any_read = 0 AND nth = 1)",
        live_finished_events()
    )
}

/// Run every per-field query and assemble the [`StatsSummary`] for one user's
/// window. This is the body [`super::user_stats_at`] caches.
pub(super) async fn compute(
    pool: &SqlitePool,
    user_id: i64,
    range: StatsRange,
    offset_minutes: i64,
) -> Result<StatsSummary, StatsError> {
    let start = window_start(pool, range, offset_minutes).await?;
    let reading_seconds =
        sum_seconds(pool, user_id, start, "reading_sessions", "seconds_read").await?;
    let listening_seconds = sum_seconds(
        pool,
        user_id,
        start,
        "listening_sessions",
        "seconds_listened",
    )
    .await?;
    let sessions = session_count(pool, user_id, start).await?;
    let avg_stars = ratings::avg_stars(pool, user_id, start).await?;
    let rating_histogram = ratings::rating_histogram(pool, user_id, start).await?;
    let heatmap = heatmap(pool, user_id, start, offset_minutes).await?;
    // One clock read feeds both the heatmap's right edge and the streak's
    // anchor, so the two can never land on different days.
    let (as_of_day, today) = as_of(pool, offset_minutes).await?;
    let streak = streak::streak(pool, user_id, start, today, offset_minutes).await?;
    let (busiest_week_start, busiest_week_seconds) =
        busiest_week(pool, user_id, start, offset_minutes).await?;
    let top_authors = top_authors(pool, user_id, start).await?;
    let top_tags = top_tags(pool, user_id, start).await?;
    let genre_share = genre::genre_share(pool, user_id, start).await?;
    let genre_tagged_books = genre::genre_tagged_books(pool, user_id, start).await?;
    let books_active = books_active(pool, user_id, start).await?;
    let finished_books = finished_books(pool, user_id, start).await?;
    let dnf_reads = dnf::dnf_reads(pool, user_id, start).await?;
    let books_finished = finished_count(pool, user_id, start).await?;
    let books_per_month = books_per_month(pool, user_id, offset_minutes).await?;
    let previous = previous_period(pool, user_id, range, offset_minutes).await?;
    let listening_daily = listening_daily(pool, user_id, start, offset_minutes).await?;
    let rating_monthly = ratings::rating_monthly(pool, user_id, offset_minutes).await?;
    let pages_read = pages::pages_read(pool, user_id, start, offset_minutes).await?;
    let pages_per_hour = pages::pages_per_hour(pool, user_id, start).await?;
    let length_buckets = pages::length_buckets(pool, user_id, start).await?;
    let time_patterns = patterns::time_patterns(pool, user_id, start).await?;
    // Deliberately not windowed on `range`: a goal is annual, so the same
    // current-year value rides every summary and a period switch never moves
    // it (the analogue of `current_streak_days`).
    let (goal, books_this_year) =
        goals::current_goal_and_progress(pool, user_id, offset_minutes).await?;
    // Unwindowed for the same reason, one period down: a daily target recurs,
    // so today's progress is what every range shows.
    let daily_goals = goals::daily_goals_at(pool, user_id, offset_minutes).await?;
    let superlatives = superlatives::superlatives(pool, user_id, start, offset_minutes).await?;
    let pages_detail = pages::pages_detail(pool, user_id, start, offset_minutes).await?;

    Ok(StatsSummary {
        range,
        reading_seconds,
        listening_seconds,
        avg_stars,
        sessions,
        active_days: streak.active_days,
        longest_streak_days: streak.longest_days,
        current_streak_days: streak.current_days,
        busiest_week_start,
        busiest_week_seconds,
        books_finished,
        books_active,
        as_of_day,
        heatmap,
        top_authors,
        top_tags,
        genre_share,
        genre_tagged_books,
        finished_books,
        dnf_reads,
        books_per_month,
        previous,
        listening_daily,
        rating_monthly,
        rating_histogram,
        pages_read,
        pages_per_hour,
        length_buckets,
        hour_of_day: time_patterns.hour_of_day,
        day_of_week: time_patterns.day_of_week,
        unzoned_seconds: time_patterns.unzoned_seconds,
        goal,
        books_this_year: Some(books_this_year),
        daily_goals,
        superlatives,
        pages_detail,
    })
}

/// Lower bound (unix secs, inclusive) of the reporting window, cut on the
/// reader's calendar — a Week opens at *their* Monday midnight, not UTC's. See
/// [`calendar::window_start_expr`].
pub(super) async fn window_start(
    pool: &SqlitePool,
    range: StatsRange,
    offset_minutes: i64,
) -> Result<i64, StatsError> {
    let expr = calendar::window_start_expr(range, offset_minutes);
    Ok(
        sqlx::query_scalar(&format!("SELECT CAST({expr} AS INTEGER)"))
            .fetch_one(pool)
            .await?,
    )
}

pub(super) async fn sum_seconds(
    pool: &SqlitePool,
    user_id: i64,
    start: i64,
    table: &str,
    col: &str,
) -> Result<i64, StatsError> {
    // `table` / `col` are fixed literals chosen by the caller, never user input.
    let sql = format!(
        "SELECT COALESCE(SUM({col}), 0) FROM {table} \
         WHERE user_id = ? AND started_at >= ? AND {}",
        kept!(table)
    );
    Ok(sqlx::query_scalar(&sql)
        .bind(user_id)
        .bind(start)
        .fetch_one(pool)
        .await?)
}

/// Sittings in the window, counted over [`sessionize::stitched`] groups rather than
/// raw checkpoint rows, which would report a client's flush cadence. Stitching is
/// per-book, so this is the sum of every book's Pickups; glances under
/// [`sessionize::MIN_SITTING_SECS`] don't count (their seconds still do). Rows are
/// windowed first, so a sitting straddling `start` is truncated to its in-window part.
pub(super) async fn session_count(
    pool: &SqlitePool,
    user_id: i64,
    start: i64,
) -> Result<i64, StatsError> {
    let sql = format!(
        "SELECT COUNT(*) FROM ({}) WHERE secs >= {}",
        sessionize::stitched(SESSION_ROWS),
        sessionize::MIN_SITTING_SECS
    );
    Ok(sqlx::query_scalar(&sql)
        .bind(user_id)
        .bind(start)
        .bind(user_id)
        .bind(start)
        .fetch_one(pool)
        .await?)
}

pub(super) async fn heatmap(
    pool: &SqlitePool,
    user_id: i64,
    start: i64,
    offset_minutes: i64,
) -> Result<Vec<DayActivity>, StatsError> {
    let day = calendar::local_day("started_at", offset_minutes);
    let sql = format!(
        "SELECT day, SUM(secs) AS seconds FROM (
             SELECT {day} AS day, seconds_read AS secs
                 FROM reading_sessions   WHERE user_id = ? AND started_at >= ? AND {kept_r}
             UNION ALL
             SELECT {day}, seconds_listened
                 FROM listening_sessions WHERE user_id = ? AND started_at >= ? AND {kept_l}
         ) GROUP BY day ORDER BY day",
        kept_r = kept!("reading_sessions"),
        kept_l = kept!("listening_sessions"),
    );
    let rows = sqlx::query(&sql)
        .bind(user_id)
        .bind(start)
        .bind(user_id)
        .bind(start)
        .fetch_all(pool)
        .await?;

    Ok(rows
        .into_iter()
        .map(|r| DayActivity {
            day: r.get("day"),
            seconds: r.get("seconds"),
        })
        .collect())
}

/// The busiest ISO week: `(week's Monday, total seconds)`, `(None, 0)` when the
/// window has no sessions. The day is the bucket's Monday, not the first active
/// day ("Week of …"). Because the key comes from the calendar, **the Monday can
/// precede the window**: a `Month` can crown a partial leading week whose seconds
/// cover only the in-window days. Clamping would reintroduce the midweek mislabel.
pub(super) async fn busiest_week(
    pool: &SqlitePool,
    user_id: i64,
    start: i64,
    offset_minutes: i64,
) -> Result<(Option<String>, i64), StatsError> {
    let dnum = calendar::local_day_number("started_at", offset_minutes);
    // + 3: unix day 0 (1970-01-01) is a Thursday.
    let sql = format!(
        "SELECT date(week_start * 86400, 'unixepoch') AS start_day,
                SUM(secs) AS seconds FROM (
             SELECT {dnum} - ((({dnum}) + 3) % 7) AS week_start,
                    secs
             FROM ({SESSION_ROWS})
         ) GROUP BY week_start ORDER BY seconds DESC, week_start ASC LIMIT 1"
    );
    let row = sqlx::query(&sql)
        .bind(user_id)
        .bind(start)
        .bind(user_id)
        .bind(start)
        .fetch_optional(pool)
        .await?;

    Ok(match row {
        Some(r) => (r.get("start_day"), r.get("seconds")),
        None => (None, 0),
    })
}

/// Time spent per author, most-read first: the source of the "Most-read author"
/// standout. Grouped on the **effective** position-0 creator name rather than
/// `authors.id`, so a book re-attributed through `metadata_overrides` is credited
/// to the author the reader sees. The link joins are LEFT since an override-only
/// author has no link row, and an inner join would drop that time.
pub(super) async fn top_authors(
    pool: &SqlitePool,
    user_id: i64,
    start: i64,
) -> Result<Vec<RankedEntity>, StatsError> {
    let sql = format!(
        "SELECT name, SUM(secs) AS seconds FROM (
             SELECT {} AS name, x.secs AS secs FROM ({SESSION_BOOK_SECS}) x
                 JOIN books b ON b.uuid = x.book_uuid
                 LEFT JOIN books_authors_link bal ON bal.book = b.id AND bal.position = 0
                 LEFT JOIN authors a ON a.id = bal.author
                 {}
         ) WHERE name IS NOT NULL AND name <> ''
         GROUP BY name ORDER BY seconds DESC, name ASC LIMIT ?",
        effective_text_sql!("$.creators[0].name"; "a.name"),
        override_join_sql!()
    );
    ranked(pool, &sql, user_id, start).await
}

pub(super) async fn top_tags(
    pool: &SqlitePool,
    user_id: i64,
    start: i64,
) -> Result<Vec<RankedEntity>, StatsError> {
    let sql = format!(
        "SELECT t.name AS name, SUM(x.secs) AS seconds FROM ({SESSION_BOOK_SECS}) x
             JOIN books b ON b.uuid = x.book_uuid
             JOIN books_tags_link btl ON btl.book = b.id
             JOIN tags t ON t.id = btl.tag
         GROUP BY t.id ORDER BY seconds DESC, t.name ASC LIMIT ?"
    );
    ranked(pool, &sql, user_id, start).await
}

async fn ranked(
    pool: &SqlitePool,
    sql: &str,
    user_id: i64,
    start: i64,
) -> Result<Vec<RankedEntity>, StatsError> {
    let rows = sqlx::query(sql)
        .bind(user_id)
        .bind(start)
        .bind(user_id)
        .bind(start)
        .bind(TOP_N)
        .fetch_all(pool)
        .await?;

    Ok(rows
        .into_iter()
        .map(|r| RankedEntity {
            name: r.get("name"),
            seconds: r.get("seconds"),
        })
        .collect())
}

/// Distinct books with any session activity in the window.
pub(super) async fn books_active(
    pool: &SqlitePool,
    user_id: i64,
    start: i64,
) -> Result<i64, StatsError> {
    let sql = format!("SELECT COUNT(DISTINCT book_uuid) FROM ({SESSION_BOOK_SECS})");
    Ok(sqlx::query_scalar(&sql)
        .bind(user_id)
        .bind(start)
        .bind(user_id)
        .bind(start)
        .fetch_one(pool)
        .await?)
}

/// Today on the reader's calendar, as both the `YYYY-MM-DD` string stamped on the
/// summary (the heatmap grid's right edge) and its unix day number, which anchors
/// the current streak. Both come from **one** statement: SQLite holds `'now'`
/// fixed within one, so they can't straddle midnight and describe different days.
pub(super) async fn as_of(
    pool: &SqlitePool,
    offset_minutes: i64,
) -> Result<(String, i64), StatsError> {
    let row = sqlx::query(&calendar::today_expr(offset_minutes))
        .fetch_one(pool)
        .await?;
    Ok((row.get("day"), row.get("dnum")))
}

/// Total completions in the window under the same definition as
/// [`finished_books`], uncapped — the rail is limited to
/// [`FINISHED_BOOKS_LIMIT`] rows but `books_finished` must reflect the
/// real count. Counts each completion on a live book (see [`live_completions`]):
/// a book finished twice counts twice.
pub(super) async fn finished_count(
    pool: &SqlitePool,
    user_id: i64,
    start: i64,
) -> Result<i64, StatsError> {
    let sql = format!(
        "SELECT COUNT(*) FROM ({})",
        live_completions("f.finished_at >= ?")
    );
    Ok(sqlx::query_scalar(&sql)
        .bind(user_id)
        .bind(user_id)
        .bind(start)
        .fetch_one(pool)
        .await?)
}

/// Completions in the window (see [`live_completions`]), one row each: a book
/// finished twice is listed twice, and a book finished both ways once. Ghosted
/// books are omitted from the rail and the count. Capped at
/// [`FINISHED_BOOKS_LIMIT`] newest completions. Titles and authors read the
/// effective (override-aware) value.
pub(super) async fn finished_books(
    pool: &SqlitePool,
    user_id: i64,
    start: i64,
) -> Result<Vec<FinishedBook>, StatsError> {
    let sql = format!(
        "SELECT b.uuid AS uuid,
                {} AS title,
                {} AS author,
                f.finished_at AS finished_at,
                MAX(b.has_cover) AS has_cover,
                MAX(ur.half_stars) AS half_stars
         FROM ({}) f
         JOIN books b ON b.uuid = f.book_uuid
         LEFT JOIN books_authors_link bal ON bal.book = b.id AND bal.position = 0
         LEFT JOIN authors a ON a.id = bal.author
         {}
         LEFT JOIN reviews ur ON ur.user_id = ? AND ur.book_uuid = b.uuid
         GROUP BY b.uuid, f.finished_at
         ORDER BY f.finished_at DESC, b.uuid
         LIMIT ?",
        concat!(
            "COALESCE(",
            effective_value_sql!("$.title"; "b.title"),
            ", 'Untitled') COLLATE NOCASE"
        ),
        effective_text_sql!("$.creators[0].name"; "a.name"),
        live_completions("f.finished_at >= ?"),
        override_join_sql!()
    );
    let rows = sqlx::query(&sql)
        .bind(user_id)
        .bind(user_id)
        .bind(start)
        .bind(user_id)
        .bind(FINISHED_BOOKS_LIMIT)
        .fetch_all(pool)
        .await?;

    Ok(rows
        .into_iter()
        .map(|r| {
            let uuid: String = r.get("uuid");
            let has_cover: i64 = r.get("has_cover");
            let half_stars: Option<i64> = r.get("half_stars");
            FinishedBook {
                cover_url: (has_cover != 0).then(|| format!("/api/covers/{uuid}")),
                rating: half_stars
                    .map(|h| f64::from(u32::try_from(h.clamp(0, 10)).unwrap_or(0)) / 2.0),
                book_uuid: uuid,
                title: r.get("title"),
                author: r.get("author"),
                finished_at: r.get("finished_at"),
                finished_at_iso: None,
            }
            .with_iso()
        })
        .collect())
}

/// Bounds `(start, end)` (unix secs, `start` inclusive, `end` exclusive) of the
/// baseline the current window is compared against: the **same elapsed slice** of
/// the preceding period, so the two are commensurable. `None` for
/// [`StatsRange::AllTime`]. `end` is clamped to the current period's start (30
/// days into March against a 28-day February).
pub(super) async fn prev_window_bounds(
    pool: &SqlitePool,
    range: StatsRange,
    offset_minutes: i64,
) -> Result<Option<(i64, i64)>, StatsError> {
    let Some(prev_start_expr) = calendar::prev_window_start_expr(range, offset_minutes) else {
        return Ok(None);
    };
    let cur_start_expr = calendar::window_start_expr(range, offset_minutes);
    // One statement, so `now` is read from the same clock tick as both period
    // starts and the elapsed offset can't straddle a second boundary.
    let row = sqlx::query(&format!(
        "SELECT CAST({prev_start_expr} AS INTEGER) AS prev_start,
                CAST({cur_start_expr} AS INTEGER) AS cur_start,
                CAST(strftime('%s', 'now') AS INTEGER) AS now_secs"
    ))
    .fetch_one(pool)
    .await?;
    Ok(Some(prev_window_from(
        row.get("prev_start"),
        row.get("cur_start"),
        row.get("now_secs"),
    )))
}

/// The bounds arithmetic of [`prev_window_bounds`], split from its clock so it
/// can be tested on fixed dates. Yields `[prev_start, prev_start + elapsed)`,
/// clamped to `cur_start`; `elapsed` is zero for a period's first second, which
/// yields an empty baseline, correct since the current window is empty too.
pub(super) fn prev_window_from(prev_start: i64, cur_start: i64, now: i64) -> (i64, i64) {
    let elapsed = now.saturating_sub(cur_start).max(0);
    (
        prev_start,
        prev_start.saturating_add(elapsed).min(cur_start),
    )
}

/// The window immediately preceding `range`'s current one — feeds the drill-in's
/// vs-previous-period delta. Zeroed for [`StatsRange::AllTime`] (no prior window).
pub(super) async fn previous_period(
    pool: &SqlitePool,
    user_id: i64,
    range: StatsRange,
    offset_minutes: i64,
) -> Result<PeriodComparison, StatsError> {
    let Some((start, end)) = prev_window_bounds(pool, range, offset_minutes).await? else {
        return Ok(PeriodComparison::default());
    };
    let listening_seconds = sum_seconds_bounded(
        pool,
        user_id,
        start,
        end,
        "listening_sessions",
        "seconds_listened",
    )
    .await?;
    let avg_stars = ratings::avg_stars_bounded(pool, user_id, start, end).await?;
    let books_finished = finished_count_bounded(pool, user_id, start, end).await?;
    let pages_read = pages::pages_read_bounded(pool, user_id, start, end, offset_minutes).await?;
    Ok(PeriodComparison {
        books_finished,
        avg_stars,
        listening_seconds,
        pages_read,
    })
}

/// `sum_seconds`, upper-bounded — `started_at` in `[start, end)`.
async fn sum_seconds_bounded(
    pool: &SqlitePool,
    user_id: i64,
    start: i64,
    end: i64,
    table: &str,
    col: &str,
) -> Result<i64, StatsError> {
    // `table` / `col` are fixed literals chosen by the caller, never user input.
    let sql = format!(
        "SELECT COALESCE(SUM({col}), 0) FROM {table} \
         WHERE user_id = ? AND started_at >= ? AND started_at < ? AND {}",
        kept!(table)
    );
    Ok(sqlx::query_scalar(&sql)
        .bind(user_id)
        .bind(start)
        .bind(end)
        .fetch_one(pool)
        .await?)
}

/// Count of completions on live books (see [`live_completions`]) with the
/// completion moment in `[start, end)`. Shares [`finished_count`]'s definition
/// exactly, so the drill-in's delta compares two counts of the same thing.
pub(super) async fn finished_count_bounded(
    pool: &SqlitePool,
    user_id: i64,
    start: i64,
    end: i64,
) -> Result<i64, StatsError> {
    let sql = format!(
        "SELECT COUNT(*) FROM ({})",
        live_completions("f.finished_at >= ? AND f.finished_at < ?")
    );
    Ok(sqlx::query_scalar(&sql)
        .bind(user_id)
        .bind(user_id)
        .bind(start)
        .bind(end)
        .fetch_one(pool)
        .await?)
}

/// Daily listening seconds within the window — the Listening tile's drill-in
/// trend chart. Mirrors [`heatmap`] but scoped to `listening_sessions` alone.
pub(super) async fn listening_daily(
    pool: &SqlitePool,
    user_id: i64,
    start: i64,
    offset_minutes: i64,
) -> Result<Vec<DayActivity>, StatsError> {
    let sql = format!(
        "SELECT {} AS day, SUM(seconds_listened) AS seconds
         FROM listening_sessions WHERE user_id = ? AND started_at >= ? AND {}
         GROUP BY day ORDER BY day",
        calendar::local_day("started_at", offset_minutes),
        kept!("listening_sessions")
    );
    let rows = sqlx::query(&sql)
        .bind(user_id)
        .bind(start)
        .fetch_all(pool)
        .await?;

    Ok(rows
        .into_iter()
        .map(|r| DayActivity {
            day: r.get("day"),
            seconds: r.get("seconds"),
        })
        .collect())
}

/// Books finished per calendar month over the trailing 12 months (oldest first,
/// ending at the current month), independent of any windowing. Uses the same
/// completion definition as [`finished_books`] (see [`live_completions`]). A month
/// with no finishes comes back as zero rather than being omitted.
pub(super) async fn books_per_month(
    pool: &SqlitePool,
    user_id: i64,
    offset_minutes: i64,
) -> Result<Vec<MonthCount>, StatsError> {
    // The spine and the completions are both cut on the reader's calendar: a
    // month spine in UTC joined against local completion months would drop
    // December's finishes off the end of a reader east of UTC every year.
    let sql = format!(
        "WITH RECURSIVE {}
         SELECT months.month AS month, COUNT(f.book_uuid) AS books
         FROM months
         LEFT JOIN ({}) f
               ON {} = months.month
         GROUP BY months.month
         ORDER BY months.month",
        calendar::month_spine(offset_minutes),
        // Cut to the spine, as `finished_count` is cut to its window: an old finished
        // read must not hide a recent journal-only finish of the same book.
        live_completions(&format!(
            "{} BETWEEN (SELECT MIN(month) FROM months) AND (SELECT MAX(month) FROM months)",
            calendar::local_month("f.finished_at", offset_minutes)
        )),
        calendar::local_month("f.finished_at", offset_minutes)
    );
    let rows = sqlx::query(&sql)
        .bind(user_id)
        .bind(user_id)
        .fetch_all(pool)
        .await?;

    Ok(rows
        .into_iter()
        .map(|r| MonthCount {
            month: r.get("month"),
            books: r.get("books"),
        })
        .collect())
}
