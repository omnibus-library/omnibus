//! A note an assistant writes for its user on a passage it quotes. The server
//! finds the quote in the named spine document's visible text and anchors the
//! note there itself, so a note can never land on the wrong passage: a quote
//! found zero times or more than once is refused. The row is an ordinary
//! highlight of the user's, marked `by_assistant`.

use omnibus_shared::{Highlight, HighlightColor, NoteAudience, QuotedNoteRequest, SetAudience};
use sqlx::SqlitePool;

use crate::annotations::get_highlight_by_id;
use crate::kobo_position::{quote_range_cfi, QuoteMatch};

use super::audience::{check_shareable, set_audience};
use super::SharedNoteError;

/// Write `req` as a new note of `user_id`'s on `book_uuid`, shared as it asks.
pub async fn write_quoted_note(
    pool: &SqlitePool,
    user_id: i64,
    book_uuid: &str,
    req: &QuotedNoteRequest,
) -> Result<Highlight, SharedNoteError> {
    req.validate().map_err(SharedNoteError::Invalid)?;
    let canonical = crate::resolve_canonical_book_uuid(pool, book_uuid)
        .await?
        .ok_or(SharedNoteError::NotFound("book"))?;
    let target = SetAudience {
        audience: req.audience,
        club_id: req.club_id,
    };
    // The club rule refuses before anything is written. EPUB-only holds for
    // every audience, since only an EPUB has text to quote.
    let book_id = check_shareable(pool, user_id, &canonical, club_of(target)).await?;
    let source = crate::book_text_source(pool, book_id)
        .await?
        .ok_or(SharedNoteError::NotFound("book"))?;

    let quote = req.quote.clone();
    let spine_index = req.spine_index as usize;
    let found =
        tokio::task::spawn_blocking(move || quote_range_cfi(&source.path, spine_index, &quote))
            .await
            .map_err(|e| SharedNoteError::Sqlx(sqlx::Error::Decode(e.to_string().into())))?
            .map_err(|e| {
                tracing::warn!(error = %e, book_uuid, "quoted note: book unreadable");
                SharedNoteError::Invalid("the book couldn't be read".into())
            })?;
    let (cfi, text) = match found {
        QuoteMatch::Unique { cfi, text } => (cfi, text),
        QuoteMatch::NotFound => {
            return Err(SharedNoteError::Invalid(
                "the quote isn't in that chapter".into(),
            ))
        }
        QuoteMatch::Ambiguous => {
            return Err(SharedNoteError::Invalid(
                "the quote appears more than once in that chapter; quote more of it".into(),
            ))
        }
    };

    let id: i64 = sqlx::query_scalar(
        "INSERT INTO annotations (user_id, book_uuid, epub_cfi_range, color, text, note, by_assistant)
         VALUES (?, ?, ?, ?, ?, ?, 1) RETURNING id",
    )
    .bind(user_id)
    .bind(&canonical)
    .bind(&cfi)
    .bind(req.color.unwrap_or(HighlightColor::Amber).as_str())
    .bind(&text)
    .bind(req.note.trim())
    .fetch_one(pool)
    .await?;
    if target.audience != NoteAudience::Private {
        if let Err(e) = set_audience(pool, user_id, id, target).await {
            // Checked above, so only a race gets here; don't leave a half-made note.
            sqlx::query("DELETE FROM annotations WHERE id = ?")
                .bind(id)
                .execute(pool)
                .await?;
            return Err(e);
        }
    }
    get_highlight_by_id(pool, user_id, id)
        .await
        .map_err(|e| match e {
            crate::annotations::HighlightError::Sqlx(inner) => SharedNoteError::Sqlx(inner),
            _ => SharedNoteError::NotFound("highlight"),
        })
}

fn club_of(target: SetAudience) -> Option<i64> {
    match target.audience {
        NoteAudience::Club => target.club_id,
        _ => None,
    }
}
