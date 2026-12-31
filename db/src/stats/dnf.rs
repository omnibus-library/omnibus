//! The reads a reader gave up on in a stats window, listed beside the finished
//! ones so a client can show "DNF at N%". A DNF read is never a completion; its
//! reading time stays in every time figure through the session tables.

use omnibus_shared::DnfRead;
use sqlx::{Row, SqlitePool};

use crate::metadata_overrides::sql::{
    effective_text_sql, effective_value_sql, override_join_sql, override_present_sql,
    overrides_win_sql,
};

use super::compute::FINISHED_BOOKS_LIMIT;
use super::StatsError;

/// DNF reads that ended at or after `start` (the window's start on the reader's
/// calendar), newest first, capped like the finished rail. Deleted and undated reads,
/// excluded books and books no longer in the library are left out. Titles and authors
/// read the effective (override-aware) value.
pub(super) async fn dnf_reads(
    pool: &SqlitePool,
    user_id: i64,
    start: i64,
) -> Result<Vec<DnfRead>, StatsError> {
    let sql = format!(
        "SELECT b.uuid AS uuid, {title} AS title, {author} AS author,
                ra.ended_at AS ended_at, ra.furthest_percent AS furthest_percent,
                MAX(b.has_cover) AS has_cover
         FROM reading_attempts ra
         JOIN books b ON b.uuid = ra.book_uuid
         LEFT JOIN books_authors_link bal ON bal.book = b.id AND bal.position = 0
         LEFT JOIN authors a ON a.id = bal.author
         {overrides}
         WHERE ra.user_id = ? AND ra.outcome = 'dnf' AND ra.deleted_at IS NULL
           AND ra.ended_at IS NOT NULL AND ra.ended_at >= ? AND {kept}
         GROUP BY ra.id
         ORDER BY ra.ended_at DESC, ra.id DESC
         LIMIT ?",
        title = concat!(
            "COALESCE(",
            effective_value_sql!("$.title"; "b.title"),
            ", 'Untitled')"
        ),
        author = effective_text_sql!("$.creators[0].name"; "a.name"),
        overrides = override_join_sql!(),
        kept = kept!("ra"),
    );
    let rows = sqlx::query(&sql)
        .bind(user_id)
        .bind(start)
        .bind(FINISHED_BOOKS_LIMIT)
        .fetch_all(pool)
        .await?;
    Ok(rows
        .into_iter()
        .map(|r| {
            let uuid: String = r.get("uuid");
            let has_cover: i64 = r.get("has_cover");
            DnfRead {
                cover_url: (has_cover != 0).then(|| format!("/api/covers/{uuid}")),
                book_uuid: uuid,
                title: r.get("title"),
                author: r.get("author"),
                ended_at: r.get("ended_at"),
                ended_at_iso: None,
                furthest_percent: r.get("furthest_percent"),
            }
            .with_iso()
        })
        .collect())
}
