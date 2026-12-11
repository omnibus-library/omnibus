//! Setting who can see a highlight, on any of the author's highlights whatever
//! device made it. Sharing beyond the author needs an EPUB book and, for clubs,
//! one or more clubs the author is in that are reading or have read the book;
//! a club the highlight is already shared with stays allowed after the author
//! leaves it. The server then stores the note's place. Writes touch only the
//! audience columns and `annotation_clubs`, never `updated_at`, so no Kobo or
//! KOReader sees an audience change.

use std::collections::{HashMap, HashSet};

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
/// highlight that isn't theirs, or can't take the audience, or any club that
/// can't take one of them, refuses the lot. A club every one of them is already
/// shared with is kept without the membership check.
pub async fn set_audience_bulk(
    pool: &SqlitePool,
    user_id: i64,
    highlight_ids: &[i64],
    target: SetAudience,
) -> Result<(), SharedNoteError> {
    target.validate().map_err(SharedNoteError::Invalid)?;
    let club_ids = target.clubs();
    let rows = load_rows(pool, user_id, highlight_ids).await?;
    if target.audience == NoteAudience::Private {
        let mut tx = pool.begin().await?;
        for row in &rows {
            write(&mut tx, user_id, row.id, NoteAudience::Private, &[], None).await?;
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
    if !club_ids.is_empty() {
        ensure_enabled(pool).await?;
    }
    let mut by_book: HashMap<&str, Vec<&Row>> = HashMap::new();
    for row in &rows {
        by_book.entry(row.book_uuid.as_str()).or_default().push(row);
    }
    let mut placed = Vec::with_capacity(rows.len());
    for (book_uuid, book_rows) in by_book {
        let kept = kept_by_all(pool, &book_rows).await?;
        let to_check: Vec<i64> = club_ids
            .iter()
            .copied()
            .filter(|id| !kept.contains(id))
            .collect();
        let book_id = check_shareable(pool, user_id, book_uuid, &to_check).await?;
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
        write(&mut tx, user_id, id, target.audience, &club_ids, bp).await?;
    }
    tx.commit().await?;
    Ok(())
}

/// Apply the audience a new highlight was made with. A club its author has
/// left since, or that no longer allows it, drops out rather than refusing the
/// highlight, since an offline device can't take the answer back; with no club
/// left, or an audience the book refuses, the highlight stays only theirs.
pub async fn apply_create_audience(
    pool: &SqlitePool,
    user_id: i64,
    highlight_id: i64,
    target: SetAudience,
) -> Result<(), SharedNoteError> {
    let target = match target.audience {
        NoteAudience::Private => return Ok(()),
        NoteAudience::Everyone => target,
        NoteAudience::Club => {
            let club_ids = still_open(pool, user_id, highlight_id, &target.clubs()).await?;
            if club_ids.is_empty() {
                return Ok(());
            }
            SetAudience {
                audience: NoteAudience::Club,
                club_ids,
            }
        }
    };
    match set_audience(pool, user_id, highlight_id, target).await {
        Err(
            SharedNoteError::Invalid(_)
            | SharedNoteError::Disabled
            | SharedNoteError::NotFound("club"),
        ) => Ok(()),
        other => other,
    }
}

/// The clubs among `club_ids` that `user_id`'s highlight may still go to.
async fn still_open(
    pool: &SqlitePool,
    user_id: i64,
    highlight_id: i64,
    club_ids: &[i64],
) -> Result<Vec<i64>, SharedNoteError> {
    let book_uuid: Option<String> =
        sqlx::query_scalar("SELECT book_uuid FROM annotations WHERE id = ? AND user_id = ?")
            .bind(highlight_id)
            .bind(user_id)
            .fetch_optional(pool)
            .await?;
    let Some(book_uuid) = book_uuid else {
        return Err(SharedNoteError::NotFound("highlight"));
    };
    let canonical = canonical_uuid(pool, &book_uuid).await?;
    let mut open = Vec::with_capacity(club_ids.len());
    for &club_id in club_ids {
        match check_club(pool, user_id, &canonical, club_id).await {
            Ok(()) => open.push(club_id),
            Err(
                SharedNoteError::Invalid(_)
                | SharedNoteError::Disabled
                | SharedNoteError::NotFound(_)
                | SharedNoteError::Forbidden,
            ) => {}
            Err(e) => return Err(e),
        }
    }
    Ok(open)
}

/// The clubs every one of `rows` is already shared with. A note stays with a
/// club after its author leaves, so re-sending its audience may keep it.
async fn kept_by_all(pool: &SqlitePool, rows: &[&Row]) -> Result<HashSet<i64>, SharedNoteError> {
    let mut kept: Option<HashSet<i64>> = None;
    for row in rows {
        let linked: HashSet<i64> = sqlx::query_scalar(
            "SELECT ac.club_id FROM annotation_clubs ac
             JOIN annotations a ON a.id = ac.annotation_id
             WHERE ac.annotation_id = ? AND a.audience = 'club'",
        )
        .bind(row.id)
        .fetch_all(pool)
        .await?
        .into_iter()
        .collect();
        kept = Some(match kept {
            None => linked,
            Some(k) => k.intersection(&linked).copied().collect(),
        });
        if kept.as_ref().is_some_and(HashSet::is_empty) {
            break;
        }
    }
    Ok(kept.unwrap_or_default())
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

/// The book's id once it may be shared: an EPUB, and each of `club_ids` a club
/// the author is in that is reading or has read it.
pub async fn check_shareable(
    pool: &SqlitePool,
    user_id: i64,
    book_uuid: &str,
    club_ids: &[i64],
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
    if !club_ids.is_empty() {
        let canonical = canonical_uuid(pool, book_uuid).await?;
        for &club_id in club_ids {
            check_club(pool, user_id, &canonical, club_id).await?;
        }
    }
    Ok(book_id)
}

/// One club may take a note on `canonical`: clubs are on, the author is in it,
/// and it is reading the book or has read it.
async fn check_club(
    pool: &SqlitePool,
    user_id: i64,
    canonical: &str,
    club_id: i64,
) -> Result<(), SharedNoteError> {
    ensure_enabled(pool).await?;
    let viewer = Viewer {
        user_id,
        is_admin: false,
    };
    if !resolve(pool, viewer, club_id).await?.is_member() {
        return Err(SharedNoteError::Invalid(format!(
            "you aren't in club {club_id}"
        )));
    }
    let read: bool = sqlx::query_scalar(
        "SELECT EXISTS(SELECT 1 FROM club_books WHERE club_id = ? AND book_uuid = ?)",
    )
    .bind(club_id)
    .bind(canonical)
    .fetch_one(pool)
    .await?;
    if !read {
        return Err(SharedNoteError::Invalid(format!(
            "club {club_id} isn't reading this book and hasn't read it"
        )));
    }
    Ok(())
}

async fn canonical_uuid(pool: &SqlitePool, book_uuid: &str) -> Result<String, SharedNoteError> {
    Ok(crate::resolve_canonical_book_uuid(pool, book_uuid)
        .await?
        .unwrap_or_else(|| book_uuid.to_string()))
}

async fn write(
    tx: &mut sqlx::Transaction<'_, sqlx::Sqlite>,
    user_id: i64,
    id: i64,
    audience: NoteAudience,
    club_ids: &[i64],
    bp: Option<i64>,
) -> Result<(), SharedNoteError> {
    // Deliberately leaves `updated_at` alone: devices read it as "edited".
    sqlx::query(
        "UPDATE annotations SET audience = ?, book_position_bp = ?
         WHERE id = ? AND user_id = ?",
    )
    .bind(audience.as_str())
    .bind(bp)
    .bind(id)
    .bind(user_id)
    .execute(&mut **tx)
    .await?;
    sqlx::query("DELETE FROM annotation_clubs WHERE annotation_id = ?")
        .bind(id)
        .execute(&mut **tx)
        .await?;
    for &club_id in club_ids {
        sqlx::query("INSERT INTO annotation_clubs (annotation_id, club_id) VALUES (?, ?)")
            .bind(id)
            .bind(club_id)
            .execute(&mut **tx)
            .await?;
    }
    Ok(())
}
