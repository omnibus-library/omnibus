//! The REST-facing reads: how the admin card names the running book.

use crate::init_db;
use crate::omnisync::*;

use super::seed_book;

#[tokio::test]
async fn admin_view_names_the_running_book_by_its_overridden_title() {
    let pool = init_db("sqlite::memory:").await.unwrap();
    let (book_id, uuid, epubs, audio) = seed_book(&pool, "b1", &["Book"], &[10.0]).await;
    sqlx::query(
        "INSERT INTO metadata_overrides (book_uuid, overrides)
         VALUES (?, json_object('title', 'The Edited Title'))",
    )
    .bind(&uuid)
    .execute(&pool)
    .await
    .unwrap();
    let pair = resolve_pair(&pool, book_id, epubs[0], AudioChoice::File(audio[0]))
        .await
        .unwrap();
    let (row, _) = enqueue(&pool, book_id, &pair, None).await.unwrap();
    assert!(mark_running(&pool, row.id, "model-v1").await.unwrap());

    let view = admin_view(&pool).await.unwrap();

    let running = view.running.unwrap();
    assert_eq!(running.book_uuid, uuid);
    assert_eq!(running.title, "The Edited Title");
}
