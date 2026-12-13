//! Device isolation: Kobo and KOReader feeds carry only the owner's own
//! highlights, and an audience change leaves what a device receives as it was.

use omnibus_shared::{NoteAudience, SetAudience};

use super::*;
use crate::annotations::{koreader_annotations_since, served_kobo_annotations, KoreaderCursor};

const KOBO_LOCATION: &str = r#"{"type":"KoboSpan","source":"c0.xhtml","value":"kobo.1.1"}"#;

async fn kobo_highlight(f: &Fixture, user: Viewer) -> i64 {
    sqlx::query_scalar(
        "INSERT INTO annotations (user_id, book_uuid, epub_cfi_range, kobo_location, client_id, text)
         VALUES (?, ?, ?, ?, 'kobo-1', 'MARK0') RETURNING id",
    )
    .bind(user.user_id)
    .bind(&f.uuid)
    .bind(mark_cfi(f, 0).await)
    .bind(KOBO_LOCATION)
    .fetch_one(&f.pool)
    .await
    .unwrap()
}

fn everyone() -> SetAudience {
    SetAudience {
        audience: NoteAudience::Everyone,
        club_ids: vec![],
    }
}

#[tokio::test]
async fn kobo_feed_never_carries_another_readers_shared_highlight() {
    let f = fixture().await;
    let author = reader(&f.pool, "author").await;
    let other = reader(&f.pool, "other").await;
    let id = kobo_highlight(&f, author).await;
    set_audience(&f.pool, author.user_id, id, everyone())
        .await
        .unwrap();
    let served = served_kobo_annotations(&f.pool, other.user_id, &f.uuid)
        .await
        .unwrap();
    assert!(served.is_empty());
}

#[tokio::test]
async fn kobo_feed_is_unchanged_by_an_audience_change() {
    let f = fixture().await;
    let author = reader(&f.pool, "author").await;
    let id = kobo_highlight(&f, author).await;
    let before = served_kobo_annotations(&f.pool, author.user_id, &f.uuid)
        .await
        .unwrap();
    set_audience(&f.pool, author.user_id, id, everyone())
        .await
        .unwrap();
    let after = served_kobo_annotations(&f.pool, author.user_id, &f.uuid)
        .await
        .unwrap();
    assert_eq!(before, after);
    assert_eq!(after.len(), 1);
}

#[tokio::test]
async fn koreader_feed_never_carries_another_readers_shared_highlight() {
    let f = fixture().await;
    let author = reader(&f.pool, "author").await;
    let other = reader(&f.pool, "other").await;
    let id = highlight(&f, author, &mark_cfi(&f, 1).await).await;
    set_audience(&f.pool, author.user_id, id, everyone())
        .await
        .unwrap();
    let since = KoreaderCursor::parse("0.0.0.").unwrap();
    let listed = koreader_annotations_since(&f.pool, other.user_id, &f.uuid, &since)
        .await
        .unwrap();
    assert!(listed.annotations.is_empty());
    assert!(listed.deleted.is_empty());
}

#[tokio::test]
async fn koreader_feed_sees_no_change_after_an_audience_change() {
    let f = fixture().await;
    let author = reader(&f.pool, "author").await;
    let id = highlight(&f, author, &mark_cfi(&f, 1).await).await;
    // Older than the cursor's second, which the window lists again by design.
    sqlx::query("UPDATE annotations SET updated_at = updated_at - 100 WHERE id = ?")
        .bind(id)
        .execute(&f.pool)
        .await
        .unwrap();
    let since = KoreaderCursor::parse("0.0.0.").unwrap();
    let first = koreader_annotations_since(&f.pool, author.user_id, &f.uuid, &since)
        .await
        .unwrap();
    set_audience(&f.pool, author.user_id, id, everyone())
        .await
        .unwrap();
    let next = koreader_annotations_since(&f.pool, author.user_id, &f.uuid, &first.cursor)
        .await
        .unwrap();
    assert!(next.annotations.is_empty());
    assert!(next.deleted.is_empty());
}

#[tokio::test]
async fn sharing_with_two_clubs_changes_no_device_field() {
    let f = fixture().await;
    let owner = reader(&f.pool, "owner").await;
    let author = reader(&f.pool, "author").await;
    let first = named_club_reading(&f, "One", owner, &[author]).await;
    let second = named_club_reading(&f, "Two", owner, &[author]).await;
    let id = kobo_highlight(&f, author).await;
    sqlx::query("UPDATE annotations SET updated_at = 42 WHERE id = ?")
        .bind(id)
        .execute(&f.pool)
        .await
        .unwrap();
    let before = served_kobo_annotations(&f.pool, author.user_id, &f.uuid)
        .await
        .unwrap();
    let both = SetAudience {
        audience: NoteAudience::Club,
        club_ids: vec![first, second],
    };
    set_audience(&f.pool, author.user_id, id, both)
        .await
        .unwrap();
    crate::clubs::delete_club(&f.pool, owner, first)
        .await
        .unwrap();
    crate::clubs::delete_club(&f.pool, owner, second)
        .await
        .unwrap();
    assert_eq!(stored(&f, id).await.3, 42);
    let after = served_kobo_annotations(&f.pool, author.user_id, &f.uuid)
        .await
        .unwrap();
    assert_eq!(before, after);
}
