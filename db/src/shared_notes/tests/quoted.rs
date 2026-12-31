//! The quote-anchored note: a unique match, no match, two matches, and a book
//! with no EPUB.

use omnibus_shared::{NoteAudience, QuotedNoteRequest};

use super::*;

fn request(spine_index: i64, quote: &str) -> QuotedNoteRequest {
    QuotedNoteRequest {
        spine_index,
        quote: quote.into(),
        note: "The whole book in one word".into(),
        color: None,
        audience: NoteAudience::Everyone,
        club_ids: vec![],
    }
}

#[tokio::test]
async fn write_quoted_note_anchors_a_unique_quote_and_marks_it_by_the_assistant() {
    let f = fixture().await;
    let author = reader(&f.pool, "author").await;
    let note = write_quoted_note(&f.pool, author.user_id, &f.uuid, &request(2, "MARK2"))
        .await
        .unwrap();
    assert!(note.by_assistant);
    assert_eq!(note.text.as_deref(), Some("MARK2"));
    assert_eq!(note.audience, NoteAudience::Everyone);
    assert_eq!(stored(&f, note.id).await.2, Some(6513));
}

#[tokio::test]
async fn write_quoted_note_refuses_a_quote_not_in_the_chapter() {
    let f = fixture().await;
    let author = reader(&f.pool, "author").await;
    assert!(matches!(
        write_quoted_note(&f.pool, author.user_id, &f.uuid, &request(1, "MARK2")).await,
        Err(SharedNoteError::Invalid(_))
    ));
    assert_eq!(
        crate::test_support::count_rows(&f.pool, "SELECT COUNT(*) FROM annotations").await,
        0
    );
}

#[tokio::test]
async fn write_quoted_note_refuses_a_quote_found_twice() {
    let f = fixture().await;
    let author = reader(&f.pool, "author").await;
    let err = write_quoted_note(&f.pool, author.user_id, &f.uuid, &request(0, "aaaa"))
        .await
        .unwrap_err();
    assert!(matches!(&err, SharedNoteError::Invalid(msg) if msg.contains("more than once")));
}

#[tokio::test]
async fn write_quoted_note_refuses_a_book_without_an_epub() {
    let f = fixture().await;
    let author = reader(&f.pool, "author").await;
    sqlx::query("UPDATE book_files SET format = 'PDF' WHERE book_id = ?")
        .bind(f.book_id)
        .execute(&f.pool)
        .await
        .unwrap();
    assert!(matches!(
        write_quoted_note(&f.pool, author.user_id, &f.uuid, &request(0, "MARK0")).await,
        Err(SharedNoteError::Invalid(_))
    ));
}
