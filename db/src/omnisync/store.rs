//! The `omnisync_maps` / `omnisync_segments` store. A book holds at most
//! one queued-or-running request and one ready map; a regeneration runs
//! beside the ready map and swaps in only when it finishes, in the same
//! transaction that drops the old one. The queue is the `queued` rows in
//! request order, so it survives restarts with no other state.

use omnibus_shared::omnisync::OMNISYNC_COVERAGE_FLOOR;
use sqlx::{Row, SqlitePool};

use super::words::{pack_words, unpack_words, WordTiming};
use super::{OmnisyncError, ResolvedPair};

/// Segment rows per multi-row `INSERT`, under SQLite's bind cap.
const SEGMENT_BATCH: usize = 100;

/// Where a map row stands.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum MapStatus {
    Queued,
    Running,
    Ready,
    Failed,
}

impl MapStatus {
    fn parse(raw: &str) -> Self {
        // The CHECK constraint rules out anything else; an unknown value reads
        // as failed, the state nothing ever uses.
        match raw {
            "queued" => MapStatus::Queued,
            "running" => MapStatus::Running,
            "ready" => MapStatus::Ready,
            _ => MapStatus::Failed,
        }
    }
}

/// The audio a map covers.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum AudioChoice {
    /// Every audio file of the book, in `ordinal` order.
    All,
    /// One audio file on its own.
    File(i64),
}

/// One `omnisync_maps` row.
#[derive(Debug, Clone, PartialEq)]
pub struct MapRow {
    pub id: i64,
    pub book_id: i64,
    pub ebook_file_id: i64,
    pub ebook_snapshot: String,
    pub audio: AudioChoice,
    pub audio_file_ids: Vec<i64>,
    pub audio_snapshot: String,
    pub audio_seconds: f64,
    pub model_id: Option<String>,
    pub status: MapStatus,
    /// Text coverage: the share of the ebook's narrated words matched.
    pub coverage: Option<f64>,
    /// The share of the audio, in 30-second stretches, holding a matched word.
    pub audio_coverage: Option<f64>,
    pub progress: f64,
    pub error: Option<String>,
    pub requested_by: Option<i64>,
    pub requested_at: i64,
    pub started_at: Option<i64>,
    pub finished_at: Option<i64>,
}

impl MapRow {
    /// A ready map under the word-by-word floor: its gaps are cuts in the recording.
    pub fn is_abridged(&self) -> bool {
        self.coverage.is_some_and(|c| c < OMNISYNC_COVERAGE_FLOOR)
    }
}

/// A finished run's text and audio coverage, each from 0 to 1.
#[derive(Debug, Clone, Copy, PartialEq)]
pub struct RunShares {
    pub text: f64,
    pub audio: f64,
}

/// One matched sentence, with its audio start in seconds into `audio_file_id`.
#[derive(Debug, Clone, PartialEq)]
pub struct SegmentRow {
    pub spine_index: i64,
    pub char_start: i64,
    pub char_end: i64,
    pub audio_file_id: i64,
    pub audio_start: f64,
    pub audio_end: f64,
    pub confidence: f64,
    pub words: Vec<WordTiming>,
}

const MAP_COLUMNS: &str =
    "id, book_id, ebook_file_id, ebook_snapshot, audio_source, audio_file_ids,
     audio_snapshot, audio_seconds, model_id, status, coverage, audio_coverage, progress, error, requested_by,
     requested_at, started_at, finished_at";

fn map_from_row(row: &sqlx::sqlite::SqliteRow) -> Result<MapRow, sqlx::Error> {
    let ids: String = row.try_get("audio_file_ids")?;
    let audio_file_ids: Vec<i64> = serde_json::from_str(&ids).unwrap_or_default();
    let source: String = row.try_get("audio_source")?;
    let audio = match (source.as_str(), audio_file_ids.as_slice()) {
        ("file", [id]) => AudioChoice::File(*id),
        _ => AudioChoice::All,
    };
    Ok(MapRow {
        id: row.try_get("id")?,
        book_id: row.try_get("book_id")?,
        ebook_file_id: row.try_get("ebook_file_id")?,
        ebook_snapshot: row.try_get("ebook_snapshot")?,
        audio,
        audio_file_ids,
        audio_snapshot: row.try_get("audio_snapshot")?,
        audio_seconds: row.try_get("audio_seconds")?,
        model_id: row.try_get("model_id")?,
        status: MapStatus::parse(&row.try_get::<String, _>("status")?),
        coverage: row.try_get("coverage")?,
        audio_coverage: row.try_get("audio_coverage")?,
        progress: row.try_get("progress")?,
        error: row.try_get("error")?,
        requested_by: row.try_get("requested_by")?,
        requested_at: row.try_get("requested_at")?,
        started_at: row.try_get("started_at")?,
        finished_at: row.try_get("finished_at")?,
    })
}

/// Queue a generation for `pair`. Idempotent while the book already has a
/// queued or running request: that request comes back with `false`.
pub async fn enqueue(
    pool: &SqlitePool,
    book_id: i64,
    pair: &ResolvedPair,
    requested_by: Option<i64>,
) -> Result<(MapRow, bool), OmnisyncError> {
    let mut tx = pool.begin_with("BEGIN IMMEDIATE").await?;
    let pending = sqlx::query(&format!(
        "SELECT {MAP_COLUMNS} FROM omnisync_maps
         WHERE book_id = ? AND status IN ('queued', 'running')"
    ))
    .bind(book_id)
    .fetch_optional(&mut *tx)
    .await?;
    if let Some(row) = pending {
        return Ok((map_from_row(&row)?, false));
    }
    // A new request supersedes the last failure's message.
    sqlx::query("DELETE FROM omnisync_maps WHERE book_id = ? AND status = 'failed'")
        .bind(book_id)
        .execute(&mut *tx)
        .await?;
    let (source, ids) = match pair.audio {
        AudioChoice::All => ("all", &pair.audio_file_ids),
        AudioChoice::File(_) => ("file", &pair.audio_file_ids),
    };
    let row = sqlx::query(&format!(
        "INSERT INTO omnisync_maps
            (book_id, ebook_file_id, ebook_snapshot, audio_source, audio_file_ids,
             audio_snapshot, audio_seconds, status, requested_by, requested_at)
         VALUES (?, ?, ?, ?, ?, ?, ?, 'queued', ?,
             -- Strictly after every earlier request, so two in one second keep their order.
             (SELECT MAX(CAST(strftime('%s','now') AS INTEGER),
                         COALESCE(MAX(requested_at), 0)) FROM omnisync_maps))
         RETURNING {MAP_COLUMNS}"
    ))
    .bind(book_id)
    .bind(pair.ebook_file_id)
    .bind(&pair.ebook_snapshot)
    .bind(source)
    .bind(serde_json::to_string(ids).unwrap_or_else(|_| "[]".into()))
    .bind(&pair.audio_snapshot)
    .bind(pair.audio_seconds)
    .bind(requested_by)
    .fetch_one(&mut *tx)
    .await?;
    tx.commit().await?;
    Ok((map_from_row(&row)?, true))
}

/// The oldest queued request, when nothing is running.
pub async fn next_queued(pool: &SqlitePool) -> Result<Option<MapRow>, OmnisyncError> {
    let row = sqlx::query(&format!(
        "SELECT {MAP_COLUMNS} FROM omnisync_maps
         WHERE status = 'queued'
           AND NOT EXISTS (SELECT 1 FROM omnisync_maps WHERE status = 'running')
         ORDER BY requested_at, id LIMIT 1"
    ))
    .fetch_optional(pool)
    .await?;
    Ok(row.as_ref().map(map_from_row).transpose()?)
}

/// Move a queued request to running. `false` when it was removed meanwhile.
pub async fn mark_running(
    pool: &SqlitePool,
    map_id: i64,
    model_id: &str,
) -> Result<bool, OmnisyncError> {
    let done = sqlx::query(
        "UPDATE omnisync_maps
         SET status = 'running', model_id = ?, progress = 0,
             started_at = CAST(strftime('%s','now') AS INTEGER)
         WHERE id = ? AND status = 'queued'",
    )
    .bind(model_id)
    .bind(map_id)
    .execute(pool)
    .await?;
    Ok(done.rows_affected() > 0)
}

/// Record a running map's progress, from 0 to 1.
pub async fn set_progress(
    pool: &SqlitePool,
    map_id: i64,
    progress: f64,
) -> Result<(), OmnisyncError> {
    sqlx::query("UPDATE omnisync_maps SET progress = ? WHERE id = ? AND status = 'running'")
        .bind(progress.clamp(0.0, 1.0))
        .bind(map_id)
        .execute(pool)
        .await?;
    Ok(())
}

/// Store a batch of a running map's segments. Nothing reads them until the
/// map is ready, and a failure deletes them.
pub async fn insert_segments(
    pool: &SqlitePool,
    map_id: i64,
    segments: &[SegmentRow],
) -> Result<(), OmnisyncError> {
    let mut tx = pool.begin().await?;
    for chunk in segments.chunks(SEGMENT_BATCH) {
        let values = vec!["(?, ?, ?, ?, ?, ?, ?, ?, ?)"; chunk.len()].join(", ");
        let sql = format!(
            "INSERT OR REPLACE INTO omnisync_segments
                (map_id, spine_index, char_start, char_end, audio_file_id, audio_start,
                 audio_end, confidence, words)
             VALUES {values}"
        );
        let mut q = sqlx::query(&sql);
        for s in chunk {
            q = q
                .bind(map_id)
                .bind(s.spine_index)
                .bind(s.char_start)
                .bind(s.char_end)
                .bind(s.audio_file_id)
                .bind(s.audio_start)
                .bind(s.audio_end)
                .bind(s.confidence)
                .bind(pack_words(&s.words));
        }
        q.execute(&mut *tx).await?;
    }
    tx.commit().await?;
    Ok(())
}

/// Finish a running map: it becomes the book's ready map, and the previous
/// ready map and any old failure go in the same transaction. `false` when
/// the request was removed meanwhile, which leaves everything as it was.
pub async fn finish(
    pool: &SqlitePool,
    map_id: i64,
    shares: RunShares,
) -> Result<bool, OmnisyncError> {
    let mut tx = pool.begin_with("BEGIN IMMEDIATE").await?;
    let book_id: Option<i64> =
        sqlx::query_scalar("SELECT book_id FROM omnisync_maps WHERE id = ? AND status = 'running'")
            .bind(map_id)
            .fetch_optional(&mut *tx)
            .await?;
    let Some(book_id) = book_id else {
        return Ok(false);
    };
    sqlx::query(
        "DELETE FROM omnisync_maps WHERE book_id = ? AND id != ? AND status IN ('ready', 'failed')",
    )
    .bind(book_id)
    .bind(map_id)
    .execute(&mut *tx)
    .await?;
    sqlx::query(
        "UPDATE omnisync_maps
         SET status = 'ready', coverage = ?, audio_coverage = ?, progress = 1, error = NULL,
             finished_at = CAST(strftime('%s','now') AS INTEGER)
         WHERE id = ?",
    )
    .bind(shares.text)
    .bind(shares.audio)
    .bind(map_id)
    .execute(&mut *tx)
    .await?;
    tx.commit().await?;
    Ok(true)
}

/// Fail a running or queued map with a plain-words `reason` and, for a run
/// that fell short of the bars, its shares, dropping its segments. The
/// book's ready map, if any, stays in use.
pub async fn fail(
    pool: &SqlitePool,
    map_id: i64,
    reason: &str,
    shares: Option<RunShares>,
) -> Result<(), OmnisyncError> {
    let mut tx = pool.begin_with("BEGIN IMMEDIATE").await?;
    let updated = sqlx::query(
        "UPDATE omnisync_maps
         SET status = 'failed', error = ?, coverage = ?, audio_coverage = ?,
             finished_at = CAST(strftime('%s','now') AS INTEGER)
         WHERE id = ? AND status IN ('queued', 'running')
         RETURNING book_id",
    )
    .bind(reason)
    .bind(shares.map(|s| s.text))
    .bind(shares.map(|s| s.audio))
    .bind(map_id)
    .fetch_optional(&mut *tx)
    .await?;
    if let Some(row) = updated {
        let book_id: i64 = row.try_get("book_id")?;
        sqlx::query("DELETE FROM omnisync_segments WHERE map_id = ?")
            .bind(map_id)
            .execute(&mut *tx)
            .await?;
        sqlx::query(
            "DELETE FROM omnisync_maps WHERE book_id = ? AND id != ? AND status = 'failed'",
        )
        .bind(book_id)
        .bind(map_id)
        .execute(&mut *tx)
        .await?;
    }
    tx.commit().await?;
    Ok(())
}

/// Remove every map row of a book, queued and running ones included, with
/// their segments. Returns the ids of the rows that were running, whose
/// child processes the caller must stop.
pub async fn remove_for_book(pool: &SqlitePool, book_id: i64) -> Result<Vec<i64>, OmnisyncError> {
    let running: Vec<i64> =
        sqlx::query_scalar("SELECT id FROM omnisync_maps WHERE book_id = ? AND status = 'running'")
            .bind(book_id)
            .fetch_all(pool)
            .await?;
    sqlx::query("DELETE FROM omnisync_maps WHERE book_id = ?")
        .bind(book_id)
        .execute(pool)
        .await?;
    Ok(running)
}

/// Delete the book's queued or running request, keeping its ready map and
/// any failed row. Returns the ids of the rows that were running.
pub async fn cancel_for_book(pool: &SqlitePool, book_id: i64) -> Result<Vec<i64>, OmnisyncError> {
    let running: Vec<i64> =
        sqlx::query_scalar("SELECT id FROM omnisync_maps WHERE book_id = ? AND status = 'running'")
            .bind(book_id)
            .fetch_all(pool)
            .await?;
    sqlx::query("DELETE FROM omnisync_maps WHERE book_id = ? AND status IN ('queued', 'running')")
        .bind(book_id)
        .execute(pool)
        .await?;
    Ok(running)
}

/// Delete every queued and running request, as turning Omnisync off does.
/// Ready maps stay. Returns the ids of the rows that were running.
pub async fn drop_pending(pool: &SqlitePool) -> Result<Vec<i64>, OmnisyncError> {
    let running: Vec<i64> =
        sqlx::query_scalar("SELECT id FROM omnisync_maps WHERE status = 'running'")
            .fetch_all(pool)
            .await?;
    sqlx::query("DELETE FROM omnisync_maps WHERE status IN ('queued', 'running')")
        .execute(pool)
        .await?;
    Ok(running)
}

/// At boot, a map left running goes back to the queue, keeping its place.
pub async fn requeue_running(pool: &SqlitePool) -> Result<u64, OmnisyncError> {
    let mut tx = pool.begin().await?;
    sqlx::query(
        "DELETE FROM omnisync_segments
         WHERE map_id IN (SELECT id FROM omnisync_maps WHERE status = 'running')",
    )
    .execute(&mut *tx)
    .await?;
    let done = sqlx::query(
        "UPDATE omnisync_maps SET status = 'queued', progress = 0, started_at = NULL
         WHERE status = 'running'",
    )
    .execute(&mut *tx)
    .await?;
    tx.commit().await?;
    Ok(done.rows_affected())
}

/// One map row by id.
pub async fn map_by_id(pool: &SqlitePool, map_id: i64) -> Result<Option<MapRow>, OmnisyncError> {
    let row = sqlx::query(&format!(
        "SELECT {MAP_COLUMNS} FROM omnisync_maps WHERE id = ?"
    ))
    .bind(map_id)
    .fetch_optional(pool)
    .await?;
    Ok(row.as_ref().map(map_from_row).transpose()?)
}

/// Every map row of a book, oldest request first.
pub async fn maps_for_book(pool: &SqlitePool, book_id: i64) -> Result<Vec<MapRow>, OmnisyncError> {
    let rows = sqlx::query(&format!(
        "SELECT {MAP_COLUMNS} FROM omnisync_maps WHERE book_id = ? ORDER BY requested_at, id"
    ))
    .bind(book_id)
    .fetch_all(pool)
    .await?;
    Ok(rows.iter().map(map_from_row).collect::<Result<_, _>>()?)
}

/// The book's ready map, stale or not.
pub async fn ready_map(pool: &SqlitePool, book_id: i64) -> Result<Option<MapRow>, OmnisyncError> {
    let row = sqlx::query(&format!(
        "SELECT {MAP_COLUMNS} FROM omnisync_maps WHERE book_id = ? AND status = 'ready'"
    ))
    .bind(book_id)
    .fetch_optional(pool)
    .await?;
    Ok(row.as_ref().map(map_from_row).transpose()?)
}

/// How many segments a map holds.
pub async fn segment_count(pool: &SqlitePool, map_id: i64) -> Result<i64, OmnisyncError> {
    Ok(
        sqlx::query_scalar("SELECT COUNT(*) FROM omnisync_segments WHERE map_id = ?")
            .bind(map_id)
            .fetch_one(pool)
            .await?,
    )
}

/// The queue as the admin card shows it.
#[derive(Debug, Clone, PartialEq)]
pub struct QueueOverview {
    pub running: Option<MapRow>,
    pub queued: Vec<MapRow>,
}

/// The running request and the queue in order.
pub async fn queue_overview(pool: &SqlitePool) -> Result<QueueOverview, OmnisyncError> {
    let fetch = |sql: String| async move {
        let rows = sqlx::query(&sql).fetch_all(pool).await?;
        rows.iter()
            .map(map_from_row)
            .collect::<Result<Vec<_>, sqlx::Error>>()
    };
    let running = fetch(format!(
        "SELECT {MAP_COLUMNS} FROM omnisync_maps WHERE status = 'running' LIMIT 1"
    ))
    .await?
    .into_iter()
    .next();
    let queued = fetch(format!(
        "SELECT {MAP_COLUMNS} FROM omnisync_maps WHERE status = 'queued' ORDER BY requested_at, id"
    ))
    .await?;
    Ok(QueueOverview { running, queued })
}

/// Decode a stored segment row, for the mapping tier.
pub(crate) fn segment_from_row(row: &sqlx::sqlite::SqliteRow) -> Result<SegmentRow, OmnisyncError> {
    let blob: Vec<u8> = row.try_get("words")?;
    Ok(SegmentRow {
        spine_index: row.try_get("spine_index")?,
        char_start: row.try_get("char_start")?,
        char_end: row.try_get("char_end")?,
        audio_file_id: row.try_get("audio_file_id")?,
        audio_start: row.try_get("audio_start")?,
        audio_end: row.try_get("audio_end")?,
        confidence: row.try_get("confidence")?,
        words: unpack_words(&blob)?,
    })
}
