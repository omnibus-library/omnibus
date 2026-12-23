//! Fixtures the KOReader route tests share: a router with one KOReader device on a
//! fresh in-memory DB.

use axum::Router;
use omnibus_db as db;
use omnibus_shared::{DeviceKind, ProgressFormat};
use sqlx::SqlitePool;

use super::koreader_router;
use crate::auth::test_support as auth_test_support;
use crate::backend::AppState;

/// A KOReader router, its pool, the device's token and the owning user's id.
pub(super) async fn fixture() -> (Router, SqlitePool, String, i64) {
    let pool = db::init_db("sqlite::memory:").await.unwrap();
    let app = koreader_router(AppState::new(pool.clone()));
    let user = auth_test_support::create_user(&pool, "ko-reader").await;
    let device =
        db::kobo_devices::create_device(&pool, user.id, "Test KOReader", DeviceKind::Koreader)
            .await
            .unwrap();
    (app, pool, device.token, user.id)
}

/// An EPUB book whose file on disk holds `spine` (`(href, xhtml)` pairs, in order); returns
/// its uuid and the file's path. The library directory is a fresh temp dir.
pub(in crate::backend) async fn seed_epub_book(
    pool: &SqlitePool,
    spine: &[(&str, &str)],
) -> (String, std::path::PathBuf) {
    let lib = db::test_support::make_test_dir("koreader_state");
    let (_, uuid) = db::test_support::seed_epub_book_at(pool, &lib).await;
    let file = lib.join("sub").join("book.epub");
    std::fs::write(&file, db::test_support::build_test_epub(spine)).unwrap();
    (uuid, file)
}

/// Two chapters: `DocFragment[2]`'s second paragraph starts "Second paragraph.", which the
/// literals below address as `/4/4` (body, then its second element child) by hand.
pub(in crate::backend) const CHAPTER_ONE: &str = r#"<?xml version="1.0" encoding="utf-8"?>
<html xmlns="http://www.w3.org/1999/xhtml"><head><title>One</title></head><body><p>Opening chapter text.</p></body></html>"#;
pub(in crate::backend) const CHAPTER_TWO: &str = r#"<?xml version="1.0" encoding="utf-8"?>
<html xmlns="http://www.w3.org/1999/xhtml"><head><title>Two</title></head><body><p>First paragraph.</p><p>Second paragraph.</p></body></html>"#;

pub(in crate::backend) const SECOND_PARAGRAPH_XPOINTER: &str =
    "/body/DocFragment[2]/body/p[2]/text().6";
pub(in crate::backend) const SECOND_PARAGRAPH_CFI: &str = "epubcfi(/6/4!/4/4/1:6)";

/// A book whose file on disk is the two chapters above; returns its uuid and the file's path.
pub(in crate::backend) async fn seeded_two_chapter_epub(
    pool: &SqlitePool,
) -> (String, std::path::PathBuf) {
    seed_epub_book(
        pool,
        &[("c1.xhtml", CHAPTER_ONE), ("c2.xhtml", CHAPTER_TWO)],
    )
    .await
}

/// Where the word "paragraph." of `CHAPTER_TWO`'s second paragraph is spoken in the
/// audiobook [`map_two_chapter_book`] adds.
pub(in crate::backend) const SECOND_PARAGRAPH_WORD_SECONDS: f64 = 60.6;

/// The XPointer of that word, the first character after the one
/// [`SECOND_PARAGRAPH_XPOINTER`] addresses.
pub(in crate::backend) const SECOND_PARAGRAPH_WORD_XPOINTER: &str =
    "/body/DocFragment[2]/body/p[2]/text().7";

/// Give a [`seeded_two_chapter_epub`] book (`file` on disk) a 100 s audiobook and a ready
/// word-level map pairing each chapter-two paragraph with its own stretch of audio; returns
/// the audio file's id. The formats stay unlinked.
pub(in crate::backend) async fn map_two_chapter_book(
    pool: &SqlitePool,
    uuid: &str,
    file: &std::path::Path,
) -> i64 {
    let book_id = db::resolve_book_id_by_uuid(pool, uuid)
        .await
        .unwrap()
        .unwrap();
    let (epub, _) = db::book_file_with_id(pool, book_id, "EPUB")
        .await
        .unwrap()
        .unwrap();
    let structure = db::ebook::toc::extract_structure_from_path(file)
        .unwrap()
        .unwrap();
    db::epub_structure::replace_structure(pool, epub, &structure)
        .await
        .unwrap();
    let audio: i64 = sqlx::query_scalar(
        "INSERT INTO book_files (book_id, format, filename, size_bytes, mtime_epoch, scan_key, ordinal)
         VALUES (?, 'M4B', 'a', 5, 5, 'a.m4b', 0) RETURNING id",
    )
    .bind(book_id)
    .fetch_one(pool)
    .await
    .unwrap();
    sqlx::query(
        "INSERT INTO book_file_parts (book_file_id, ordinal, filename, size_bytes, mtime_epoch, duration_seconds)
         VALUES (?, 0, 'a.m4b', 5, 5, 100.0)",
    )
    .bind(audio)
    .execute(pool)
    .await
    .unwrap();
    // Chapter two reads "First paragraph." then "Second paragraph."; the
    // second starts 17 characters before the chapter's end.
    let second = structure.spine[1].visible_chars - 17;
    let word = |o: u16, s: f64| db::omnisync::WordTiming::new(o, Some(s));
    let segment = |start: i64, len: i64, at: f64, words| db::omnisync::SegmentRow {
        spine_index: 1,
        char_start: start,
        char_end: start + len,
        audio_file_id: audio,
        audio_start: at,
        audio_end: at + 1.5,
        confidence: 0.9,
        words,
    };
    let pair =
        db::omnisync::resolve_pair(pool, book_id, epub, db::omnisync::AudioChoice::File(audio))
            .await
            .unwrap();
    let (map, _) = db::omnisync::enqueue(pool, book_id, &pair, None)
        .await
        .unwrap();
    db::omnisync::mark_running(pool, map.id, "m1")
        .await
        .unwrap();
    db::omnisync::insert_segments(
        pool,
        map.id,
        &[
            segment(0, 16, 40.0, vec![word(0, 0.0), word(6, 0.5)]),
            segment(second, 17, 60.0, vec![word(0, 0.0), word(7, 0.6)]),
        ],
    )
    .await
    .unwrap();
    let shares = db::omnisync::RunShares {
        text: 0.97,
        audio: 0.97,
    };
    db::omnisync::finish(pool, map.id, shares).await.unwrap();
    audio
}

/// Link the book's formats with follow on, as confirming the alignment does.
pub(in crate::backend) async fn follow_link(pool: &SqlitePool, uid: i64, uuid: &str) {
    db::cross_format::upsert_link(
        pool,
        uid,
        uuid,
        omnibus_shared::cross_format::CrossFormatLinkMode::Sequence,
        None,
    )
    .await
    .unwrap();
}

/// Store `position` for the reader, dated `at`.
pub(in crate::backend) async fn position_at(
    pool: &SqlitePool,
    uid: i64,
    uuid: &str,
    position: Position<'_>,
    at: i64,
) {
    let (format, epub_cfi, progress_percent, audio_position_seconds, book_file_id) = match position
    {
        Position::Reading(cfi, percent) => (
            ProgressFormat::Epub,
            Some(cfi.to_owned()),
            Some(percent),
            None,
            None,
        ),
        Position::Listening(audio, seconds) => (
            ProgressFormat::Audio,
            None,
            None,
            Some(seconds),
            Some(audio),
        ),
    };
    let update = omnibus_shared::ProgressUpdate {
        book_uuid: uuid.to_owned(),
        format,
        epub_cfi,
        audio_position_seconds,
        progress_percent,
        kobo_location: None,
        book_file_id,
        client_updated_at: Some(at),
        read_client_id: None,
    };
    db::progress::upsert_progress(pool, uid, &update)
        .await
        .unwrap();
}

/// A position [`position_at`] stores.
pub(in crate::backend) enum Position<'a> {
    /// A reading position: an EPUB CFI and its whole percent.
    Reading(&'a str, i64),
    /// A listening position: an audio file's id and seconds into it.
    Listening(i64, f64),
}
