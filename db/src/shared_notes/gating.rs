//! The one gate on other readers' shared notes. A club note reaches a viewer
//! in any of its clubs, and names only the clubs the viewer is in. A note
//! unlocks for a viewer whose furthest place in the book, rounded down to a
//! basis point (a whole percent where that is all a device reports), reaches
//! the note's stored place (rounded up), or who marked the book read. The EPUB
//! reader may also name where its screen ends, which unlocks up to there in that
//! one answer and is stored nowhere. An unknown place unlocks nothing, and a
//! locked note is only counted, never described.

use std::collections::{HashMap, HashSet};

use omnibus_shared::{ClubPerson, HighlightColor, NoteAudience, NoteClub, SharedNote, SharedNotes};
use sqlx::{Row, SqlitePool};

use crate::anchor::AnchorIndex;
use crate::clubs::{current_book_uuid, resolve};
use crate::epub_structure::floor_bp;
use crate::hls::{book_runtime_seconds, HlsError};
use crate::journals::markdown;
use crate::settings::clubs_enabled;
use crate::Viewer;

use super::position::{note_positions_bp, Candidate, NoteAnchor, Screen, ScreenEnd, BOOK_END_BP};
use super::SharedNoteError;

/// Cap on the notes one read considers, so a pathological book can't produce an
/// unbounded response.
const NOTES_LIMIT: i64 = 2_000;

/// Which shared notes a read gathers.
#[derive(Clone, Copy)]
enum Scope {
    /// Every note on the book shared with everyone, or with any club the viewer is in.
    Book,
    /// Only notes whose clubs include this one.
    Club(i64),
}

/// Other readers' notes on a book that `viewer_id` may see: shared with
/// everyone, or with a club they are in while clubs are on.
pub async fn book_shared_notes(
    pool: &SqlitePool,
    viewer_id: i64,
    book_uuid: &str,
) -> Result<SharedNotes, SharedNoteError> {
    book_shared_notes_on_screen(pool, viewer_id, book_uuid, None).await
}

/// [`book_shared_notes`] for an EPUB reader showing `screen`: notes up to its end are
/// unlocked too, in this answer only. A screen that can't be placed unlocks nothing more.
pub async fn book_shared_notes_on_screen(
    pool: &SqlitePool,
    viewer_id: i64,
    book_uuid: &str,
    screen: Option<Screen>,
) -> Result<SharedNotes, SharedNoteError> {
    let Some(canonical) = crate::resolve_canonical_book_uuid(pool, book_uuid).await? else {
        return Err(SharedNoteError::NotFound("book"));
    };
    gate(pool, viewer_id, &canonical, Scope::Book, screen).await
}

/// Other members' notes shared with a club, on its current book. Members only.
pub async fn club_shared_notes(
    pool: &SqlitePool,
    viewer: Viewer,
    club_id: i64,
) -> Result<SharedNotes, SharedNoteError> {
    if !resolve(pool, viewer, club_id).await?.is_member() {
        return Err(SharedNoteError::Forbidden);
    }
    let Some(book_uuid) = current_book_uuid(pool, club_id).await? else {
        return Ok(SharedNotes::default());
    };
    gate(pool, viewer.user_id, &book_uuid, Scope::Club(club_id), None).await
}

async fn gate(
    pool: &SqlitePool,
    viewer_id: i64,
    canonical: &str,
    scope: Scope,
    screen: Option<Screen>,
) -> Result<SharedNotes, SharedNoteError> {
    let clubs_on = clubs_enabled(pool)
        .await
        .map_err(crate::clubs::ClubError::from)?;
    let (book_scope, club_filter) = match scope {
        Scope::Book => (true, None),
        Scope::Club(id) => (false, Some(id)),
    };
    place_pending(pool, canonical).await?;
    let rows = sqlx::query(
        "SELECT a.id, a.user_id, COALESCE(u.display_name, u.username) AS author_name,
                EXISTS(SELECT 1 FROM user_avatars av WHERE av.user_id = u.id) AS has_avatar,
                a.by_assistant, a.audience,
                a.color, a.text, a.note, a.epub_cfi_range, a.book_position_bp, a.created_at
         FROM annotations a
         JOIN users u ON u.id = a.user_id
         WHERE a.book_uuid = ?1 AND a.user_id <> ?2
           AND ((?3 AND a.audience = 'everyone')
                OR (a.audience = 'club' AND ?4
                    AND (?5 IS NULL
                         OR EXISTS(SELECT 1 FROM annotation_clubs ac
                                   WHERE ac.annotation_id = a.id AND ac.club_id = ?5))
                    AND EXISTS(SELECT 1 FROM annotation_clubs ac
                               JOIN club_members m ON m.club_id = ac.club_id
                               WHERE ac.annotation_id = a.id AND m.user_id = ?2)))
         ORDER BY a.book_position_bp IS NULL, a.book_position_bp, a.created_at, a.id
         LIMIT ?6",
    )
    .bind(canonical)
    .bind(viewer_id)
    .bind(book_scope)
    .bind(clubs_on)
    .bind(club_filter)
    .bind(NOTES_LIMIT)
    .fetch_all(pool)
    .await?;

    let mut clubs = viewer_clubs_by_note(pool, viewer_id, canonical).await?;
    let reached = viewer_reach_bp(pool, viewer_id, canonical).await?;
    let on_screen = match screen {
        Some(screen) => passed_on_screen(pool, canonical, screen, &rows).await?,
        None => HashSet::new(),
    };
    let index = AnchorIndex::load_canonical(pool, canonical)
        .await
        .map_err(|crate::anchor::AnchorError::Sqlx(e)| SharedNoteError::Sqlx(e))?;
    let mut out = SharedNotes::default();
    for r in &rows {
        let bp: Option<i64> = r.try_get("book_position_bp")?;
        // An unknown place, the reader's or the note's, unlocks nothing,
        // except that a reader who finished the book has passed every note.
        let unlocked = match (reached, bp) {
            (Some(BOOK_END_BP), _) => true,
            (Some(reach), Some(bp)) => reach >= bp,
            _ => false,
        };
        if !unlocked && !on_screen.contains(&r.try_get("id")?) {
            out.locked_count += 1;
            continue;
        }
        let mut note = note_from_row(r, canonical, bp.unwrap_or(BOOK_END_BP), &index)?;
        if note.audience == NoteAudience::Club {
            note.clubs = clubs.remove(&note.id).unwrap_or_default();
        }
        out.notes.push(note);
    }
    Ok(out)
}

/// The ids of the notes in `rows` that end at or before the end of `screen`.
async fn passed_on_screen(
    pool: &SqlitePool,
    canonical: &str,
    screen: Screen,
    rows: &[sqlx::sqlite::SqliteRow],
) -> Result<HashSet<i64>, SharedNoteError> {
    let Some(book_id) = crate::resolve_book_id_by_uuid(pool, canonical).await? else {
        return Ok(HashSet::new());
    };
    let mut candidates = Vec::with_capacity(rows.len());
    for r in rows {
        if let Some(bp) = r.try_get("book_position_bp")? {
            candidates.push(Candidate {
                id: r.try_get("id")?,
                bp,
                cfi: r.try_get("epub_cfi_range")?,
            });
        }
    }
    if candidates.is_empty() {
        return Ok(HashSet::new());
    }
    Ok(match ScreenEnd::measure(pool, book_id, screen).await? {
        Some(end) => end.passed(candidates).await,
        None => HashSet::new(),
    })
}

/// Place the shared notes on this book that were shared before its structure
/// was extracted, now that it may be. Ones still unplaceable stay unplaced.
async fn place_pending(pool: &SqlitePool, canonical: &str) -> Result<(), SharedNoteError> {
    let pending: Vec<(i64, Option<String>, Option<String>)> = sqlx::query_as(
        "SELECT id, epub_cfi_range, kobo_location FROM annotations
         WHERE book_uuid = ? AND audience <> 'private' AND book_position_bp IS NULL",
    )
    .bind(canonical)
    .fetch_all(pool)
    .await?;
    if pending.is_empty() {
        return Ok(());
    }
    let Some(book_id) = crate::resolve_book_id_by_uuid(pool, canonical).await? else {
        return Ok(());
    };
    let anchors = pending
        .iter()
        .map(|(_, cfi, kobo_location)| NoteAnchor {
            cfi: cfi.clone(),
            kobo_location: kobo_location.clone(),
        })
        .collect();
    let positions = note_positions_bp(pool, book_id, anchors).await?;
    for ((id, _, _), bp) in pending.iter().zip(positions) {
        let Some(bp) = bp else { continue };
        // Never `updated_at`: a device would read the placement as an edit.
        sqlx::query(
            "UPDATE annotations SET book_position_bp = ? WHERE id = ? AND book_position_bp IS NULL",
        )
        .bind(bp)
        .bind(id)
        .execute(pool)
        .await?;
    }
    Ok(())
}

/// For each club note on the book, the clubs it is shared with that the viewer
/// is in, by name then id. Never a club the viewer isn't in: a private club's
/// name stays with its members.
async fn viewer_clubs_by_note(
    pool: &SqlitePool,
    viewer_id: i64,
    canonical: &str,
) -> Result<HashMap<i64, Vec<NoteClub>>, SharedNoteError> {
    let rows: Vec<(i64, i64, String)> = sqlx::query_as(
        "SELECT ac.annotation_id, c.id, c.name
         FROM annotation_clubs ac
         JOIN annotations a ON a.id = ac.annotation_id
         JOIN clubs c ON c.id = ac.club_id
         JOIN club_members m ON m.club_id = ac.club_id AND m.user_id = ?
         WHERE a.book_uuid = ? AND a.audience = 'club'
         ORDER BY c.name COLLATE NOCASE, c.id",
    )
    .bind(viewer_id)
    .bind(canonical)
    .fetch_all(pool)
    .await?;
    let mut by_note: HashMap<i64, Vec<NoteClub>> = HashMap::new();
    for (note_id, id, name) in rows {
        by_note
            .entry(note_id)
            .or_default()
            .push(NoteClub { id, name });
    }
    Ok(by_note)
}

/// How far the viewer has reached, in basis points: 10000 once they marked the
/// book read (a reread keeps it), else their furthest format's place;
/// `None` when unknown.
async fn viewer_reach_bp(
    pool: &SqlitePool,
    viewer_id: i64,
    canonical: &str,
) -> Result<Option<i64>, SharedNoteError> {
    let finished: bool = sqlx::query_scalar(
        "SELECT EXISTS(SELECT 1 FROM book_read_status
                       WHERE user_id = ? AND book_uuid = ?
                         AND status IN ('finished', 'rereading'))",
    )
    .bind(viewer_id)
    .bind(canonical)
    .fetch_one(pool)
    .await?;
    if finished {
        return Ok(Some(BOOK_END_BP));
    }
    furthest_place_bp(pool, viewer_id, canonical).await
}

/// The viewer's furthest saved place across formats, in basis points, always
/// rounded down: the stored basis points, else the whole percent, and a listening
/// place as its share of the runtime. Stored columns only, no file opened (rule 11).
async fn furthest_place_bp(
    pool: &SqlitePool,
    viewer_id: i64,
    canonical: &str,
) -> Result<Option<i64>, SharedNoteError> {
    let rows: Vec<(Option<i64>, Option<i64>, Option<f64>)> = sqlx::query_as(
        "SELECT progress_bp, progress_percent, audio_position_seconds
         FROM reading_progress WHERE user_id = ? AND book_uuid = ?",
    )
    .bind(viewer_id)
    .bind(canonical)
    .fetch_all(pool)
    .await?;
    let mut furthest = None;
    for (bp, percent, seconds) in rows {
        let place = match seconds {
            Some(seconds) => book_runtime_seconds(pool, canonical)
                .await
                .map_err(|HlsError::Db(e)| SharedNoteError::Sqlx(e))?
                .filter(|total| *total > 0.0)
                .map(|total| floor_bp(seconds / total)),
            None => bp.or(percent.map(|p| p * 100)),
        };
        furthest = furthest.max(place);
    }
    Ok(furthest)
}

fn note_from_row(
    r: &sqlx::sqlite::SqliteRow,
    book_uuid: &str,
    bp: i64,
    index: &AnchorIndex,
) -> Result<SharedNote, SharedNoteError> {
    let audience = NoteAudience::from_db(&r.try_get::<String, _>("audience")?);
    let cfi: Option<String> = r.try_get("epub_cfi_range")?;
    let placed = cfi
        .as_deref()
        .map(|cfi| index.locate(cfi))
        .unwrap_or_default();
    let note: Option<String> = r.try_get("note")?;
    Ok(SharedNote {
        id: r.try_get("id")?,
        book_uuid: book_uuid.to_string(),
        author: ClubPerson {
            user_id: r.try_get("user_id")?,
            name: r.try_get("author_name")?,
            has_avatar: r.try_get::<i64, _>("has_avatar")? != 0,
        },
        by_assistant: r.try_get::<i64, _>("by_assistant")? != 0,
        audience,
        // The viewer's share of its clubs, filled by the caller.
        clubs: Vec::new(),
        color: HighlightColor::parse(&r.try_get::<String, _>("color")?)
            .unwrap_or(HighlightColor::Amber),
        text: r.try_get("text")?,
        note_html: note.as_deref().map(markdown::render),
        note,
        epub_cfi_range: cfi,
        spine_index: placed.spine_index,
        chapter_title: placed.chapter_title,
        book_position_bp: bp,
        created_at: r.try_get("created_at")?,
    })
}
