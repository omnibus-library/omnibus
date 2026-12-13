//! Pair validation: resolve an admin's chosen EPUB file and audio source
//! into a map's files and snapshots, and list the choices the generate
//! dialog offers. The only audio sources are the two timelines a reader's
//! link can produce: every file in `ordinal` order, or one file alone.

use sqlx::SqlitePool;

use crate::cross_format::{audio_files, snapshot_json, AudioFile};
use crate::metadata_overrides::sql::{override_join_sql, override_present_sql, overrides_win_sql};

use super::{AudioChoice, OmnisyncError};

/// A requested pair, resolved against the book's current files.
#[derive(Debug, Clone, PartialEq)]
pub struct ResolvedPair {
    pub ebook_file_id: i64,
    pub ebook_snapshot: String,
    pub audio: AudioChoice,
    /// The covered audio files, in timeline order.
    pub audio_file_ids: Vec<i64>,
    /// Snapshot of the covered files; for [`AudioChoice::All`], of the book's whole set.
    pub audio_snapshot: String,
    pub audio_seconds: f64,
}

/// One file of a book, as the generate dialog lists it.
#[derive(Debug, Clone, PartialEq)]
pub struct FileChoice {
    pub book_file_id: i64,
    /// The file's name with its extension.
    pub label: String,
    pub size_bytes: i64,
    pub duration_seconds: f64,
}

/// A book's EPUB files and audio files, each in stored order.
#[derive(Debug, Clone, PartialEq)]
pub struct PairChoices {
    pub ebooks: Vec<FileChoice>,
    pub audio: Vec<FileChoice>,
}

impl PairChoices {
    /// Whether *all files, played in order* is a choice of its own.
    pub fn offers_all_files(&self) -> bool {
        self.audio.len() > 1
    }
}

/// Resolve `(ebook_file_id, audio)` on `book_id`, refusing a file that
/// isn't one of the book's EPUBs or audio files, *all files* on a book with
/// only one, or a book missing a format.
pub async fn resolve_pair(
    pool: &SqlitePool,
    book_id: i64,
    ebook_file_id: i64,
    audio: AudioChoice,
) -> Result<ResolvedPair, OmnisyncError> {
    let choices = pair_choices(pool, book_id).await?;
    if choices.ebooks.is_empty() || choices.audio.is_empty() {
        return Err(OmnisyncError::MissingFormat);
    }
    if !choices
        .ebooks
        .iter()
        .any(|f| f.book_file_id == ebook_file_id)
    {
        return Err(OmnisyncError::NotOnBook(format!(
            "file {ebook_file_id} isn't one of this book's EPUB files"
        )));
    }
    if audio == AudioChoice::All && !choices.offers_all_files() {
        return Err(OmnisyncError::NotOnBook(
            "this book has one audio file; choose that file".into(),
        ));
    }
    let all = audio_files(pool, book_id).await?;
    let covered: Vec<AudioFile> = match audio {
        AudioChoice::All => all.clone(),
        AudioChoice::File(id) => {
            let one: Vec<AudioFile> = all
                .iter()
                .filter(|f| f.book_file_id == id)
                .cloned()
                .collect();
            if one.is_empty() {
                return Err(OmnisyncError::NotOnBook(format!(
                    "file {id} isn't one of this book's audio files"
                )));
            }
            one
        }
    };
    // An all-files map goes out of date when the book's audio set changes,
    // so its snapshot is of the whole set; a single-file map watches its file.
    let audio_snapshot = snapshot_json(match audio {
        AudioChoice::All => &all,
        AudioChoice::File(_) => &covered,
    });
    Ok(ResolvedPair {
        ebook_file_id,
        ebook_snapshot: ebook_snapshot(pool, ebook_file_id)
            .await?
            .unwrap_or_default(),
        audio,
        audio_file_ids: covered.iter().map(|f| f.book_file_id).collect(),
        audio_snapshot,
        audio_seconds: covered.iter().map(|f| f.duration_seconds.max(0.0)).sum(),
    })
}

/// The book's EPUB files and audio files, for the generate dialog.
pub async fn pair_choices(pool: &SqlitePool, book_id: i64) -> Result<PairChoices, OmnisyncError> {
    let rows: Vec<(i64, String, String, i64, f64)> = sqlx::query_as(
        "SELECT bf.id, bf.filename, bf.format, bf.size_bytes,
                COALESCE((SELECT SUM(duration_seconds) FROM book_file_parts
                          WHERE book_file_id = bf.id), 0.0)
         FROM book_files bf
         WHERE bf.book_id = ? AND bf.format IN ('EPUB', 'M4B', 'M4A', 'MP3')
         ORDER BY bf.ordinal, bf.id",
    )
    .bind(book_id)
    .fetch_all(pool)
    .await?;
    let mut choices = PairChoices {
        ebooks: Vec::new(),
        audio: Vec::new(),
    };
    for (book_file_id, filename, format, size_bytes, duration_seconds) in rows {
        let choice = FileChoice {
            book_file_id,
            label: format!("{filename}.{}", format.to_ascii_lowercase()),
            size_bytes,
            duration_seconds,
        };
        if format.eq_ignore_ascii_case("EPUB") {
            choices.ebooks.push(choice);
        } else {
            choices.audio.push(choice);
        }
    }
    Ok(choices)
}

/// The `(scan_key, etag)` snapshot of one file, as links snapshot audio;
/// `None` when the row is gone.
pub(super) async fn ebook_snapshot(
    pool: &SqlitePool,
    book_file_id: i64,
) -> Result<Option<String>, OmnisyncError> {
    let row: Option<(String, i64, i64)> = sqlx::query_as(
        "SELECT COALESCE(scan_key, ''), size_bytes, mtime_epoch FROM book_files WHERE id = ?",
    )
    .bind(book_file_id)
    .fetch_optional(pool)
    .await?;
    Ok(row.map(|(scan_key, size_bytes, mtime_epoch)| {
        snapshot_json(&[AudioFile {
            book_file_id,
            scan_key,
            size_bytes,
            mtime_epoch,
            duration_seconds: 0.0,
        }])
    }))
}

/// Whether the book may be matched: its displayed language is English, or
/// it declares none (an undetermined code counts as none). A winning
/// language override replaces the scanned codes, as the book page shows it.
pub async fn is_english(pool: &SqlitePool, book_id: i64) -> Result<bool, OmnisyncError> {
    let codes = match language_override(pool, book_id).await? {
        Some(value) => vec![value],
        None => {
            sqlx::query_scalar(
                "SELECT l.code FROM books_languages_link bll
                 JOIN languages l ON l.id = bll.language WHERE bll.book = ?",
            )
            .bind(book_id)
            .fetch_all(pool)
            .await?
        }
    };
    let labels: Vec<String> = codes
        .iter()
        .map(|c| {
            // Edit metadata takes free text, so a typed name counts as its label.
            if c.trim().eq_ignore_ascii_case("English") {
                "English".to_string()
            } else {
                crate::stats::language_label(c)
            }
        })
        .filter(|l| l != crate::stats::UNKNOWN_LABEL)
        .collect();
    Ok(labels.is_empty() || labels.iter().any(|l| l == "English"))
}

/// The book's language override, when one is set and its scan root ranks
/// overrides above the scan.
async fn language_override(
    pool: &SqlitePool,
    book_id: i64,
) -> Result<Option<String>, OmnisyncError> {
    let value: Option<Option<String>> = sqlx::query_scalar(concat!(
        "SELECT CASE WHEN ",
        override_present_sql!("$.language"),
        " THEN json_extract(mo.overrides, '$.language') END FROM books b",
        override_join_sql!(),
        "WHERE b.id = ?"
    ))
    .bind(book_id)
    .fetch_optional(pool)
    .await?;
    Ok(value.flatten())
}
