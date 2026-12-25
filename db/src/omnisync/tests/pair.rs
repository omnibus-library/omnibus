//! Pair validation: the two audio timelines a link can produce, and the
//! files a request may name.

use crate::init_db;
use crate::omnisync::*;

use super::seed_book;

#[tokio::test]
async fn resolve_pair_orders_all_files_by_ordinal() {
    let pool = init_db("sqlite::memory:").await.unwrap();
    let (book_id, _, epubs, audio) = seed_book(&pool, "b1", &["Book"], &[10.0, 20.0, 30.0]).await;
    // Reverse the stored order: the pair must follow ordinals, not ids.
    for (i, id) in audio.iter().rev().enumerate() {
        // Off to the side first: (book, format, ordinal) is unique.
        sqlx::query("UPDATE book_files SET ordinal = ? + 100 WHERE id = ?")
            .bind(i as i64)
            .bind(id)
            .execute(&pool)
            .await
            .unwrap();
    }

    let pair = resolve_pair(&pool, book_id, epubs[0], AudioChoice::All)
        .await
        .unwrap();

    let expected: Vec<i64> = audio.iter().rev().copied().collect();
    assert_eq!(pair.audio_file_ids, expected);
    assert_eq!(pair.audio_seconds, 60.0);
}

#[tokio::test]
async fn resolve_pair_rejects_ebook_file_from_another_book() {
    let pool = init_db("sqlite::memory:").await.unwrap();
    let (book_id, _, _, audio) = seed_book(&pool, "b1", &["Book"], &[10.0]).await;
    let (_, _, other_epubs, other_audio) = seed_book(&pool, "b2", &["Other"], &[10.0]).await;

    let err = resolve_pair(&pool, book_id, other_epubs[0], AudioChoice::File(audio[0]))
        .await
        .unwrap_err();
    assert!(matches!(err, OmnisyncError::NotOnBook(_)), "{err:?}");
    let err = resolve_pair(
        &pool,
        book_id,
        other_epubs[0],
        AudioChoice::File(other_audio[0]),
    )
    .await
    .unwrap_err();
    assert!(matches!(err, OmnisyncError::NotOnBook(_)), "{err:?}");
}

#[tokio::test]
async fn resolve_pair_rejects_non_epub_ebook_file() {
    let pool = init_db("sqlite::memory:").await.unwrap();
    let (book_id, _, _, audio) = seed_book(&pool, "b1", &["Book"], &[10.0, 20.0]).await;

    let err = resolve_pair(&pool, book_id, audio[1], AudioChoice::File(audio[0]))
        .await
        .unwrap_err();
    assert!(matches!(err, OmnisyncError::NotOnBook(_)), "{err:?}");
}

#[tokio::test]
async fn resolve_pair_rejects_book_missing_a_format() {
    let pool = init_db("sqlite::memory:").await.unwrap();
    let (book_id, _, epubs, _) = seed_book(&pool, "b1", &["Book"], &[]).await;

    let err = resolve_pair(&pool, book_id, epubs[0], AudioChoice::All)
        .await
        .unwrap_err();
    assert!(matches!(err, OmnisyncError::MissingFormat), "{err:?}");
}

#[tokio::test]
async fn resolve_pair_rejects_all_files_on_a_single_file_book() {
    let pool = init_db("sqlite::memory:").await.unwrap();
    let (book_id, _, epubs, _) = seed_book(&pool, "b1", &["Book"], &[10.0]).await;

    let err = resolve_pair(&pool, book_id, epubs[0], AudioChoice::All)
        .await
        .unwrap_err();
    assert!(matches!(err, OmnisyncError::NotOnBook(_)), "{err:?}");
}

#[tokio::test]
async fn pair_choices_offer_all_files_only_with_several_audio_files() {
    let pool = init_db("sqlite::memory:").await.unwrap();
    let (one, _, _, _) = seed_book(&pool, "b1", &["Book"], &[10.0]).await;
    let (three, _, _, _) = seed_book(&pool, "b2", &["A", "B"], &[10.0, 20.0, 30.0]).await;

    let single = pair_choices(&pool, one).await.unwrap();
    assert!(!single.offers_all_files());
    assert_eq!(single.audio.len(), 1);
    let several = pair_choices(&pool, three).await.unwrap();
    assert!(several.offers_all_files());
    assert_eq!(several.ebooks.len(), 2);
    assert_eq!(several.ebooks[0].label, "A.epub");
}

/// Link the book to the scanned language `code`.
async fn scan_language(pool: &sqlx::SqlitePool, book_id: i64, code: &str) {
    sqlx::query("INSERT OR IGNORE INTO languages (code) VALUES (?)")
        .bind(code)
        .execute(pool)
        .await
        .unwrap();
    sqlx::query(
        "INSERT INTO books_languages_link (book, language)
         SELECT ?, id FROM languages WHERE code = ?",
    )
    .bind(book_id)
    .bind(code)
    .execute(pool)
    .await
    .unwrap();
}

/// Set the language Edit metadata stores for the book.
async fn override_language(pool: &sqlx::SqlitePool, uuid: &str, value: &str) {
    sqlx::query("INSERT INTO metadata_overrides (book_uuid, overrides) VALUES (?, json_object('language', ?))")
        .bind(uuid)
        .bind(value)
        .execute(pool)
        .await
        .unwrap();
}

#[tokio::test]
async fn is_english_treats_no_language_as_english_and_refuses_french() {
    let pool = init_db("sqlite::memory:").await.unwrap();
    let (book_id, _, _, _) = seed_book(&pool, "b1", &["Book"], &[10.0]).await;
    assert!(is_english(&pool, book_id).await.unwrap());

    scan_language(&pool, book_id, "fre").await;
    assert!(!is_english(&pool, book_id).await.unwrap());
}

#[tokio::test]
async fn is_english_refuses_scanned_english_book_overridden_to_french() {
    let pool = init_db("sqlite::memory:").await.unwrap();
    let (book_id, uuid, _, _) = seed_book(&pool, "b1", &["Book"], &[10.0]).await;
    scan_language(&pool, book_id, "en").await;

    override_language(&pool, &uuid, "fr").await;

    assert!(!is_english(&pool, book_id).await.unwrap());
}

#[tokio::test]
async fn is_english_allows_scanned_french_book_overridden_to_english() {
    let pool = init_db("sqlite::memory:").await.unwrap();
    let (book_id, uuid, _, _) = seed_book(&pool, "b1", &["Book"], &[10.0]).await;
    let (other_id, other_uuid, _, _) = seed_book(&pool, "b2", &["Book"], &[10.0]).await;
    scan_language(&pool, book_id, "fre").await;
    scan_language(&pool, other_id, "fre").await;

    override_language(&pool, &uuid, "en-GB").await;
    override_language(&pool, &other_uuid, "English").await;

    assert!(is_english(&pool, book_id).await.unwrap());
    assert!(is_english(&pool, other_id).await.unwrap());
}
