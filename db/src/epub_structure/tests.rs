//! Tests for the structure tables: replace/read round-trip and idempotency,
//! percent arithmetic parity rules, and the post-scan backfill end to end
//! (extracts, converges, and never fabricates chapters).

use omnibus_shared::EbookMetadata;
use sqlx::SqlitePool;

use crate::ebook::toc::{EpubStructure, SpineStat, TocChapter};
use crate::init_db;
use crate::test_support::{
    build_test_epub, build_test_epub_with_nav, make_test_dir, seed_minimal_books,
};

use super::*;

fn sample_structure() -> EpubStructure {
    EpubStructure {
        spine: vec![
            SpineStat {
                spine_index: 0,
                href: "c1.xhtml".into(),
                visible_chars: 40,
            },
            SpineStat {
                spine_index: 1,
                href: "c2.xhtml".into(),
                visible_chars: 60,
            },
        ],
        chapters: vec![TocChapter {
            ordinal: 0,
            title: "Chapter Two".into(),
            href: "c2.xhtml".into(),
            spine_index: 1,
            start_chars: 40,
            anchor_path: None,
        }],
    }
}

async fn seeded_file_id(pool: &SqlitePool) -> i64 {
    seed_minimal_books(pool, 1).await;
    sqlx::query_scalar("SELECT id FROM book_files LIMIT 1")
        .fetch_one(pool)
        .await
        .unwrap()
}

#[tokio::test]
async fn replace_structure_round_trips_and_is_idempotent() {
    let pool = init_db("sqlite::memory:").await.unwrap();
    let file_id = seeded_file_id(&pool).await;

    replace_structure(&pool, file_id, &sample_structure())
        .await
        .unwrap();
    replace_structure(&pool, file_id, &sample_structure())
        .await
        .unwrap();

    let stats = get_spine_stats(&pool, file_id).await.unwrap();
    assert_eq!(stats.len(), 2);
    assert_eq!((stats[0].visible_chars, stats[0].chars_before), (40, 0));
    assert_eq!((stats[1].visible_chars, stats[1].chars_before), (60, 40));

    let chapters = get_chapters(&pool, file_id).await.unwrap();
    assert_eq!(chapters.len(), 1);
    assert_eq!(chapters[0].title, "Chapter Two");
    assert_eq!(chapters[0].start_chars, 40);
    assert_eq!(chapters[0].anchor_path, None);
}

#[tokio::test]
async fn replace_structure_stores_a_chapter_anchor_path() {
    let pool = init_db("sqlite::memory:").await.unwrap();
    let file_id = seeded_file_id(&pool).await;
    let mut structure = sample_structure();
    structure.chapters[0].anchor_path = Some("/4/10/2".into());

    replace_structure(&pool, file_id, &structure).await.unwrap();

    let chapters = get_chapters(&pool, file_id).await.unwrap();
    assert_eq!(chapters[0].anchor_path.as_deref(), Some("/4/10/2"));
}

#[tokio::test]
async fn get_chapters_returns_rows_stored_in_toc_order_in_reading_order() {
    let pool = init_db("sqlite::memory:").await.unwrap();
    let file_id = seeded_file_id(&pool).await;
    let chapter = |ordinal: i64, title: &str, spine_index: i64| TocChapter {
        ordinal,
        title: title.into(),
        href: format!("c{spine_index}.xhtml"),
        spine_index,
        start_chars: 40 * spine_index,
        anchor_path: None,
    };
    let mut structure = sample_structure();
    // Stored as extraction wrote them before it sorted: a Contents page at the back, listed first.
    structure.chapters = vec![
        chapter(0, "Contents", 1),
        chapter(1, "Chapter One", 0),
        chapter(2, "Chapter One, Part Two", 0),
    ];

    replace_structure(&pool, file_id, &structure).await.unwrap();

    let chapters = get_chapters(&pool, file_id).await.unwrap();
    let order: Vec<(&str, i64)> = chapters
        .iter()
        .map(|c| (c.title.as_str(), c.ordinal))
        .collect();
    assert_eq!(
        order,
        [
            ("Chapter One", 1),
            ("Chapter One, Part Two", 2),
            ("Contents", 0)
        ]
    );
}

#[tokio::test]
async fn structure_rows_cascade_away_with_their_book_file() {
    // The Changed sync path deletes + re-inserts `book_files`; the cascade
    // is what invalidates stale structure, so prove it fires.
    let pool = init_db("sqlite::memory:").await.unwrap();
    let file_id = seeded_file_id(&pool).await;
    replace_structure(&pool, file_id, &sample_structure())
        .await
        .unwrap();

    sqlx::query("DELETE FROM book_files WHERE id = ?")
        .bind(file_id)
        .execute(&pool)
        .await
        .unwrap();

    assert!(get_spine_stats(&pool, file_id).await.unwrap().is_empty());
    assert!(get_chapters(&pool, file_id).await.unwrap().is_empty());
}

#[test]
fn percent_at_uses_floor_semantics_and_clamps() {
    let stats = vec![
        SpineStatRow {
            spine_index: 0,
            href: "c1.xhtml".into(),
            visible_chars: 40,
            chars_before: 0,
        },
        SpineStatRow {
            spine_index: 1,
            href: "c2.xhtml".into(),
            visible_chars: 60,
            chars_before: 40,
        },
    ];
    assert_eq!(percent_at(&stats, 0, 0), Some(0));
    assert_eq!(percent_at(&stats, 1, 0), Some(40));
    assert_eq!(percent_at(&stats, 1, 30), Some(70));
    // Offsets past the end clamp rather than exceed 100.
    assert_eq!(percent_at(&stats, 1, 10_000), Some(100));
    // A spine index the stats don't cover is a refusal, not a guess.
    assert_eq!(percent_at(&stats, 7, 0), None);
    assert_eq!(percent_at(&[], 0, 0), None);
}

#[test]
fn fraction_at_keeps_sub_percent_precision_that_percent_at_floors() {
    let stats = vec![
        SpineStatRow {
            spine_index: 0,
            href: "c1.xhtml".into(),
            visible_chars: 40,
            chars_before: 0,
        },
        SpineStatRow {
            spine_index: 1,
            href: "c2.xhtml".into(),
            visible_chars: 60,
            chars_before: 40,
        },
    ];
    // 73 of 100 chars → 0.73; 33 chars into c2.
    assert!((fraction_at(&stats, 1, 33).unwrap() - 0.73).abs() < 1e-12);
    // A position percent_at floors away: 45/100 vs 45.0%… but with a
    // non-decimal total the fraction keeps what the integer loses.
    let uneven = vec![SpineStatRow {
        spine_index: 0,
        href: "c1.xhtml".into(),
        visible_chars: 90,
        chars_before: 0,
    }];
    let f = fraction_at(&uneven, 0, 50).unwrap();
    assert!((f - 50.0 / 90.0).abs() < 1e-12);
    assert_eq!(percent_at(&uneven, 0, 50), Some(55)); // floor(55.55…)
                                                      // Same refusal and clamp rules as percent_at.
    assert_eq!(fraction_at(&stats, 7, 0), None);
    assert_eq!(fraction_at(&stats, 1, 10_000), Some(1.0));
}

#[test]
fn percent_at_reads_forty_or_more_one_character_past_the_forty_percent_position() {
    // Floor semantics put `position_at_fraction(.., 0.40)` just short of 40% on
    // most lengths, so a reader placed there reads back a figure below 40.
    for total in 3..=400i64 {
        let stats = vec![
            SpineStatRow {
                spine_index: 0,
                href: "c1.xhtml".into(),
                visible_chars: total / 3,
                chars_before: 0,
            },
            SpineStatRow {
                spine_index: 1,
                href: "c2.xhtml".into(),
                visible_chars: total - total / 3,
                chars_before: total / 3,
            },
        ];
        let (spine, offset) = position_at_fraction(&stats, 0.40).unwrap();
        assert!(
            percent_at(&stats, spine, offset + 1).unwrap() >= 40,
            "total {total}: one character past {spine}:{offset} is below 40"
        );
    }
}

#[test]
fn percent_at_reports_zero_for_an_empty_book() {
    let stats = vec![SpineStatRow {
        spine_index: 0,
        href: "c1.xhtml".into(),
        visible_chars: 0,
        chars_before: 0,
    }];
    assert_eq!(percent_at(&stats, 0, 0), Some(0));
}

/// Seed one on-disk EPUB through `replace_books` and return its
/// `book_files.id` plus the library dir.
async fn seed_epub_book(pool: &SqlitePool, tag: &str, bytes: Vec<u8>) -> (i64, String) {
    let dir = make_test_dir(&format!("epub_structure_{tag}"));
    std::fs::write(dir.join("book.epub"), bytes).unwrap();
    crate::replace_books(
        pool,
        dir.to_str().unwrap(),
        vec![crate::ebook::IndexedBook {
            metadata: EbookMetadata {
                filename: "book.epub".into(),
                title: Some("Book".into()),
                ..Default::default()
            },
            cover: None,
            mtime_epoch: 0,
            size_bytes: 0,
            word_count: None,
        }],
    )
    .await
    .unwrap();
    let file_id = sqlx::query_scalar("SELECT id FROM book_files LIMIT 1")
        .fetch_one(pool)
        .await
        .unwrap();
    (file_id, dir.to_str().unwrap().to_string())
}

const CH: &str = r#"<?xml version="1.0" encoding="utf-8"?>
<html xmlns="http://www.w3.org/1999/xhtml">
<head><title>C</title></head>
<body><p>First sentence here. Second sentence follows.</p></body>
</html>"#;

#[tokio::test]
async fn backfill_epub_structure_extracts_and_converges() {
    let pool = init_db("sqlite::memory:").await.unwrap();
    let epub = build_test_epub_with_nav(
        &[("c1.xhtml", CH), ("c2.xhtml", CH)],
        &[("One", "c1.xhtml"), ("Two", "c2.xhtml")],
    );
    let (file_id, dir) = seed_epub_book(&pool, "happy", epub).await;

    let mut seen = 0u32;
    crate::indexer::backfill_epub_structure(&pool, &dir, |_, _, _| seen += 1)
        .await
        .unwrap();
    assert_eq!(seen, 1);
    assert_eq!(get_spine_stats(&pool, file_id).await.unwrap().len(), 2);
    assert_eq!(get_chapters(&pool, file_id).await.unwrap().len(), 2);

    // Converged: the candidate query keys on existing stats, so a second
    // run visits nothing.
    let mut second = 0u32;
    crate::indexer::backfill_epub_structure(&pool, &dir, |_, _, _| second += 1)
        .await
        .unwrap();
    assert_eq!(second, 0);
}

#[tokio::test]
async fn backfill_epub_structure_marks_a_tocless_book_done_with_zero_chapters() {
    let pool = init_db("sqlite::memory:").await.unwrap();
    let epub = build_test_epub(&[("c1.xhtml", CH)]);
    let (file_id, dir) = seed_epub_book(&pool, "tocless", epub).await;

    crate::indexer::backfill_epub_structure(&pool, &dir, |_, _, _| {})
        .await
        .unwrap();
    assert!(!get_spine_stats(&pool, file_id).await.unwrap().is_empty());
    assert!(get_chapters(&pool, file_id).await.unwrap().is_empty());

    // "Extracted, honestly TOC-less" is done — not retried forever.
    let mut retries = 0u32;
    crate::indexer::backfill_epub_structure(&pool, &dir, |_, _, _| retries += 1)
        .await
        .unwrap();
    assert_eq!(retries, 0);
}

#[tokio::test]
async fn backfill_epub_structure_skips_an_unreadable_file_and_retries_later() {
    let pool = init_db("sqlite::memory:").await.unwrap();
    // The book_files row exists but the file on disk is garbage.
    let (file_id, dir) = seed_epub_book(&pool, "garbage", b"not an epub".to_vec()).await;

    crate::indexer::backfill_epub_structure(&pool, &dir, |_, _, _| {})
        .await
        .unwrap();
    assert!(get_spine_stats(&pool, file_id).await.unwrap().is_empty());

    // Still a candidate next time — unreadable is retried, not tombstoned.
    let mut seen = 0u32;
    crate::indexer::backfill_epub_structure(&pool, &dir, |_, _, _| seen += 1)
        .await
        .unwrap();
    assert_eq!(seen, 1);
}

#[test]
fn percent_at_saturates_on_absurd_offsets_and_ignores_slice_order() {
    let stats = vec![
        SpineStatRow {
            spine_index: 1,
            href: "c2.xhtml".into(),
            visible_chars: 60,
            chars_before: 40,
        },
        SpineStatRow {
            spine_index: 0,
            href: "c1.xhtml".into(),
            visible_chars: 40,
            chars_before: 0,
        },
    ];
    // Reversed slice order must not distort the total.
    assert_eq!(percent_at(&stats, 1, 0), Some(40));
    // A u64 offset beyond i64 saturates and clamps instead of overflowing.
    assert_eq!(percent_at(&stats, 1, u64::MAX), Some(100));
}

#[test]
fn position_at_fraction_inverts_fraction_at() {
    let stats = vec![
        SpineStatRow {
            spine_index: 0,
            href: "c1.xhtml".into(),
            visible_chars: 40,
            chars_before: 0,
        },
        SpineStatRow {
            spine_index: 1,
            href: "c2.xhtml".into(),
            visible_chars: 60,
            chars_before: 40,
        },
    ];
    assert_eq!(position_at_fraction(&stats, 0.0), Some((0, 0)));
    assert_eq!(position_at_fraction(&stats, 0.73), Some((1, 33)));
    // 1.0 clamps to the last visible char, never past the end.
    assert_eq!(position_at_fraction(&stats, 1.0), Some((1, 59)));
    assert_eq!(position_at_fraction(&[], 0.5), None);
}

/// Version of `0101_ebook_chapter_anchor_path.sql`.
const ANCHOR_PATH_VERSION: i64 = 101;

/// One connection migrated to just below [`ANCHOR_PATH_VERSION`], holding an
/// EPUB with two chapters in one spine item, an EPUB with one per item, and a
/// PDF with two outline entries on one page.
async fn pool_before_anchor_paths() -> SqlitePool {
    static MIGRATOR: sqlx::migrate::Migrator = sqlx::migrate!("./migrations");
    let pool = sqlx::sqlite::SqlitePoolOptions::new()
        .max_connections(1)
        .connect("sqlite::memory:")
        .await
        .unwrap();
    for m in MIGRATOR.iter().filter(|m| m.version < ANCHOR_PATH_VERSION) {
        sqlx::raw_sql(&m.sql).execute(&pool).await.unwrap();
    }
    sqlx::raw_sql(
        "INSERT INTO scan_roots (id, path, display_name) VALUES (1, '/lib', 'Lib');
         INSERT INTO books (id, uuid, scan_key, library_id, path, title)
              VALUES (1, 'u1', 'a.epub', 1, '/lib/a', 'A');
         INSERT INTO book_files (id, book_id, format, ordinal, filename, size_bytes, mtime_epoch)
              VALUES (1, 1, 'EPUB', 0, 'shared', 1, 1), (2, 1, 'EPUB', 1, 'own', 1, 1),
                     (3, 1, 'PDF', 0, 'pages', 1, 1);
         INSERT INTO epub_spine_stats (book_file_id, spine_index)
              VALUES (1, 0), (2, 0), (2, 1), (3, 0);
         INSERT INTO ebook_chapters (book_file_id, ordinal, spine_index)
              VALUES (1, 0, 0), (1, 1, 0), (2, 0, 0), (2, 1, 1), (3, 0, 0), (3, 1, 0);",
    )
    .execute(&pool)
    .await
    .unwrap();
    let m = MIGRATOR
        .iter()
        .find(|m| m.version == ANCHOR_PATH_VERSION)
        .expect("0101 must exist");
    sqlx::raw_sql(&m.sql).execute(&pool).await.unwrap();
    pool
}

#[tokio::test]
async fn migration_0101_hands_only_shared_spine_epubs_back_to_the_backfill() {
    let pool = pool_before_anchor_paths().await;
    let rows = |table: &'static str, file: i64| {
        let pool = pool.clone();
        async move {
            crate::test_support::count_rows(
                &pool,
                &format!("SELECT COUNT(*) FROM {table} WHERE book_file_id = {file}"),
            )
            .await
        }
    };
    assert_eq!(rows("epub_spine_stats", 1).await, 0);
    assert_eq!(rows("ebook_chapters", 1).await, 0);
    assert_eq!(rows("epub_spine_stats", 2).await, 2);
    assert_eq!(rows("ebook_chapters", 2).await, 2);
    // A PDF's page-per-spine outline is untouched: its entries can't carry a fragment.
    assert_eq!(rows("epub_spine_stats", 3).await, 1);
    assert_eq!(rows("ebook_chapters", 3).await, 2);
}
