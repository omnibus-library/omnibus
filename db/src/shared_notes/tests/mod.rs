//! Unit tests for shared notes, split by topic: placement, audience writes,
//! the gate, the reader's screen, the quote-anchored note and device isolation. The fixture book
//! lives here: a real EPUB of four 1,000-character chapters with its spine
//! stats, so every expected place is plain arithmetic.

mod audience;
mod clubs;
mod devices;
mod gating;
mod position;
mod quoted;
mod screen;

use std::path::PathBuf;

use omnibus_shared::{ClubVisibility, CreateClubRequest, CreateHighlight, HighlightColor};
use sqlx::SqlitePool;

use super::*;
use crate::pool::init_db;
use crate::test_support::{build_test_epub, make_test_dir, seed_epub_book_at, seed_user};
use crate::Viewer;

/// Chapter `i` of the fixture: 1,000 visible characters with a marker word
/// `MARKi` 600 characters in, so its end sits 605 characters into the chapter.
fn chapter(i: usize) -> String {
    let text = format!("{}MARK{i}{}", "a".repeat(600), "b".repeat(395));
    assert_eq!(text.chars().count(), 1000);
    format!(
        r#"<?xml version="1.0" encoding="utf-8"?><html xmlns="http://www.w3.org/1999/xhtml"><head><title>c</title></head><body><p>{text}</p></body></html>"#
    )
}

struct Fixture {
    pool: SqlitePool,
    book_id: i64,
    uuid: String,
    _dir: PathBuf,
}

/// The fixture book, written to disk with spine stats for its four chapters.
async fn fixture() -> Fixture {
    let pool = init_db("sqlite::memory:").await.unwrap();
    let dir = make_test_dir("shared_notes");
    let (book_id, uuid) = seed_epub_book_at(&pool, &dir).await;
    let chapters: Vec<(String, String)> = (0..4)
        .map(|i| (format!("c{i}.xhtml"), chapter(i)))
        .collect();
    let spine: Vec<(&str, &str)> = chapters
        .iter()
        .map(|(h, x)| (h.as_str(), x.as_str()))
        .collect();
    std::fs::write(dir.join("sub").join("book.epub"), build_test_epub(&spine)).unwrap();
    let file_id: i64 = sqlx::query_scalar("SELECT id FROM book_files WHERE book_id = ?")
        .bind(book_id)
        .fetch_one(&pool)
        .await
        .unwrap();
    let mut before = 0i64;
    for (i, (href, xhtml)) in chapters.iter().enumerate() {
        let chars = crate::kobo_position::visible_chars(xhtml.as_bytes()).unwrap() as i64;
        sqlx::query(
            "INSERT INTO epub_spine_stats (book_file_id, spine_index, href, visible_chars, chars_before)
             VALUES (?, ?, ?, ?, ?)",
        )
        .bind(file_id)
        .bind(i as i64)
        .bind(href)
        .bind(chars)
        .bind(before)
        .execute(&pool)
        .await
        .unwrap();
        before += chars;
    }
    Fixture {
        pool,
        book_id,
        uuid,
        _dir: dir,
    }
}

async fn reader(pool: &SqlitePool, name: &str) -> Viewer {
    Viewer {
        user_id: seed_user(pool, name).await,
        is_admin: false,
    }
}

/// The range CFI over `MARK{chapter}`, found the way the quoted note finds it.
async fn mark_cfi(f: &Fixture, chapter: usize) -> String {
    let path = f._dir.join("sub").join("book.epub");
    match crate::kobo_position::quote_range_cfi(&path, chapter, &format!("MARK{chapter}")).unwrap()
    {
        crate::kobo_position::QuoteMatch::Unique { cfi, .. } => cfi,
        other => panic!("fixture marker not unique: {other:?}"),
    }
}

/// A private highlight of `user`'s on `cfi`; returns its id.
async fn highlight(f: &Fixture, user: Viewer, cfi: &str) -> i64 {
    crate::annotations::create_highlight(
        &f.pool,
        user.user_id,
        &CreateHighlight {
            book_uuid: f.uuid.clone(),
            epub_cfi_range: cfi.into(),
            color: HighlightColor::Amber,
            text: Some("passage".into()),
            client_id: None,
            audience: None,
        },
    )
    .await
    .unwrap()
    .id
}

/// A club owned by `owner`, with `members` in it, reading the fixture book.
async fn club_reading(f: &Fixture, owner: Viewer, members: &[Viewer]) -> i64 {
    named_club_reading(f, "Club", owner, members).await
}

/// [`club_reading`] under a name of the test's choosing.
async fn named_club_reading(f: &Fixture, name: &str, owner: Viewer, members: &[Viewer]) -> i64 {
    let club = crate::clubs::create_club(
        &f.pool,
        owner,
        &CreateClubRequest {
            name: name.into(),
            description: None,
            visibility: ClubVisibility::Open,
        },
    )
    .await
    .unwrap();
    let id = club.summary.id;
    for m in members {
        crate::clubs::join_club(&f.pool, *m, id).await.unwrap();
    }
    crate::clubs::start_book(&f.pool, owner, id, &f.uuid)
        .await
        .unwrap();
    id
}

/// A shared note of `author`'s written straight to the tables at `bp`.
async fn note_at(f: &Fixture, author: Viewer, audience: &str, clubs: &[i64], bp: i64) -> i64 {
    let id = sqlx::query_scalar(
        "INSERT INTO annotations (user_id, book_uuid, epub_cfi_range, text, audience, book_position_bp)
         VALUES (?, ?, 'epubcfi(/6/2!/4/2,/1:0,/1:4)', 'passage', ?, ?) RETURNING id",
    )
    .bind(author.user_id)
    .bind(&f.uuid)
    .bind(audience)
    .bind(bp)
    .fetch_one(&f.pool)
    .await
    .unwrap();
    for club in clubs {
        sqlx::query("INSERT INTO annotation_clubs (annotation_id, club_id) VALUES (?, ?)")
            .bind(id)
            .bind(club)
            .execute(&f.pool)
            .await
            .unwrap();
    }
    id
}

/// A highlight's stored audience, its club links in id order, its place and
/// its `updated_at`.
async fn stored(f: &Fixture, id: i64) -> (String, Vec<i64>, Option<i64>, i64) {
    let (audience, bp, updated_at): (String, Option<i64>, i64) = sqlx::query_as(
        "SELECT audience, book_position_bp, updated_at FROM annotations WHERE id = ?",
    )
    .bind(id)
    .fetch_one(&f.pool)
    .await
    .unwrap();
    let clubs = sqlx::query_scalar(
        "SELECT club_id FROM annotation_clubs WHERE annotation_id = ? ORDER BY club_id",
    )
    .bind(id)
    .fetch_all(&f.pool)
    .await
    .unwrap();
    (audience, clubs, bp, updated_at)
}

/// Take the fixture's spine stats away, as before a fresh scan's backfill
/// extracts them, returning them so a test can put them back.
async fn take_spine_stats(f: &Fixture) -> Vec<(i64, i64, String, i64, i64)> {
    let rows = sqlx::query_as(
        "SELECT book_file_id, spine_index, href, visible_chars, chars_before FROM epub_spine_stats",
    )
    .fetch_all(&f.pool)
    .await
    .unwrap();
    sqlx::query("DELETE FROM epub_spine_stats")
        .execute(&f.pool)
        .await
        .unwrap();
    rows
}

async fn restore_spine_stats(f: &Fixture, rows: Vec<(i64, i64, String, i64, i64)>) {
    for (file, spine, href, visible, before) in rows {
        sqlx::query(
            "INSERT INTO epub_spine_stats (book_file_id, spine_index, href, visible_chars, chars_before)
             VALUES (?, ?, ?, ?, ?)",
        )
        .bind(file)
        .bind(spine)
        .bind(href)
        .bind(visible)
        .bind(before)
        .execute(&f.pool)
        .await
        .unwrap();
    }
}
