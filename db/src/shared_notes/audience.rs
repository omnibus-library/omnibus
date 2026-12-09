//! Setting who can see a highlight, on any of the author's highlights whatever
//! device made it. Sharing beyond the author needs an EPUB book and, for a
//! club, a club the author is in that is reading or has read the book; the
//! server then stores the note's place. Writes touch only the audience columns,
//! never `updated_at`, so no Kobo or KOReader sees an audience change.

use std::collections::HashMap;

use omnibus_shared::{NoteAudience, SetAudience};
use sqlx::SqlitePool;

use crate::clubs::{ensure_enabled, resolve};
use crate::Viewer;

use super::position::{note_positions_bp, NoteAnchor};
use super::SharedNoteError;

/// One of the author's highlights, as the audience rules need it.
struct Row {
    id: i64,
    book_uuid: String,
    cfi: Option<String>,
    kobo_location: Option<String>,
}

/// Give one of `user_id`'s highlights `target` as its audience.
pub async fn set_audience(
    pool: &SqlitePool,
    user_id: i64,
    highlight_id: i64,
    target: SetAudience,
) -> Result<(), SharedNoteError> {
    set_audience_bulk(pool, user_id, &[highlight_id], target).await
}

/// Give several of `user_id`'s highlights one audience. All or nothing: any
/// highlight that isn't theirs, or can't take the audience, refuses the lot.
pub async fn set_audience_bulk(
    pool: &SqlitePool,
    user_id: i64,
    highlight_ids: &[i64],
    target: SetAudience,
) -> Result<(), SharedNoteError> {
    target.validate().map_err(SharedNoteError::Invalid)?;
    let rows = load_rows(pool, user_id, highlight_ids).await?;
    if target.audience == NoteAudience::Private {
        let mut tx = pool.begin().await?;
        for row in &rows {
            write(&mut tx, user_id, row.id, NoteAudience::Private, None, None).await?;
        }
        tx.commit().await?;
        return Ok(());
    }
    if rows.iter().any(|r| {
        r.cfi
            .as_deref()
            .and_then(omnibus_shared::pdf_anchor_page)
            .is_some()
    }) {
        return Err(SharedNoteError::Invalid(
            "only highlights in EPUB books can be shared".into(),
        ));
    }
    let club_id = match target.audience {
        NoteAudience::Club => target.club_id,
        _ => None,
    };
    let mut by_book: HashMap<&str, Vec<&Row>> = HashMap::new();
    for row in &rows {
        by_book.entry(row.book_uuid.as_str()).or_default().push(row);
    }
    let mut placed = Vec::with_capacity(rows.len());
    for (book_uuid, book_rows) in by_book {
        let book_id = check_shareable(pool, user_id, book_uuid, club_id).await?;
        let anchors = book_rows
            .iter()
            .map(|r| NoteAnchor {
                cfi: r.cfi.clone(),
                kobo_location: r.kobo_location.clone(),
            })
            .collect();
        let positions = note_positions_bp(pool, book_id, anchors).await?;
        placed.extend(book_rows.iter().map(|r| r.id).zip(positions));
    }
    let mut tx = pool.begin().await?;
    for (id, bp) in placed {
        write(&mut tx, user_id, id, target.audience, club_id, Some(bp)).await?;
    }
    tx.commit().await?;
    Ok(())
}

/// Apply the audience a new highlight was made with. A highlight that arrives
/// after its author left the club, or whose club or book no longer allows it,
/// is kept as only theirs rather than refused, since an offline device can't
/// take the answer back.
pub async fn apply_create_audience(
    pool: &SqlitePool,
    user_id: i64,
    highlight_id: i64,
    target: SetAudience,
) -> Result<(), SharedNoteError> {
    if target.audience == NoteAudience::Private {
        return Ok(());
    }
    match set_audience(pool, user_id, highlight_id, target).await {
        Err(
            SharedNoteError::Invalid(_)
            | SharedNoteError::Disabled
            | SharedNoteError::NotFound("club"),
        ) => Ok(()),
        other => other,
    }
}

async fn load_rows(
    pool: &SqlitePool,
    user_id: i64,
    ids: &[i64],
) -> Result<Vec<Row>, SharedNoteError> {
    let mut rows = Vec::with_capacity(ids.len());
    for &id in ids {
        let row: Option<(String, Option<String>, Option<String>)> = sqlx::query_as(
            "SELECT book_uuid, epub_cfi_range, kobo_location FROM annotations
             WHERE id = ? AND user_id = ?",
        )
        .bind(id)
        .bind(user_id)
        .fetch_optional(pool)
        .await?;
        let Some((book_uuid, cfi, kobo_location)) = row else {
            return Err(SharedNoteError::NotFound("highlight"));
        };
        rows.push(Row {
            id,
            book_uuid,
            cfi,
            kobo_location,
        });
    }
    Ok(rows)
}

/// The book's id once it may be shared: an EPUB, and for a club audience a club
/// the author is in that is reading or has read it.
pub async fn check_shareable(
    pool: &SqlitePool,
    user_id: i64,
    book_uuid: &str,
    club_id: Option<i64>,
) -> Result<i64, SharedNoteError> {
    let book_id = crate::resolve_book_id_by_uuid(pool, book_uuid)
        .await?
        .ok_or(SharedNoteError::NotFound("book"))?;
    let is_epub = crate::book_text_source(pool, book_id)
        .await?
        .is_some_and(|s| s.format == "EPUB");
    if !is_epub {
        return Err(SharedNoteError::Invalid(
            "only highlights in EPUB books can be shared".into(),
        ));
    }
    if let Some(club_id) = club_id {
        ensure_enabled(pool).await?;
        let viewer = Viewer {
            user_id,
            is_admin: false,
        };
        if !resolve(pool, viewer, club_id).await?.is_member() {
            return Err(SharedNoteError::Invalid("you aren't in that club".into()));
        }
        let canonical = crate::resolve_canonical_book_uuid(pool, book_uuid)
            .await?
            .unwrap_or_else(|| book_uuid.to_string());
        let read: bool = sqlx::query_scalar(
            "SELECT EXISTS(SELECT 1 FROM club_books WHERE club_id = ? AND book_uuid = ?)",
        )
        .bind(club_id)
        .bind(&canonical)
        .fetch_one(pool)
        .await?;
        if !read {
            return Err(SharedNoteError::Invalid(
                "that club isn't reading this book and hasn't read it".into(),
            ));
        }
    }
    Ok(book_id)
}

async fn write(
    tx: &mut sqlx::Transaction<'_, sqlx::Sqlite>,
    user_id: i64,
    id: i64,
    audience: NoteAudience,
    club_id: Option<i64>,
    bp: Option<i64>,
) -> Result<(), SharedNoteError> {
    // Deliberately leaves `updated_at` alone: devices read it as "edited".
    sqlx::query(
        "UPDATE annotations SET audience = ?, audience_club_id = ?, book_position_bp = ?
         WHERE id = ? AND user_id = ?",
    )
    .bind(audience.as_str())
    .bind(club_id)
    .bind(bp)
    .bind(id)
    .bind(user_id)
    .execute(&mut **tx)
    .await?;
    Ok(())
}
