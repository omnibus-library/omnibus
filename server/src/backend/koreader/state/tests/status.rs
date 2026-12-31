//! The six statuses over the KOReader wire: On hold (`abandoned`) is DNF both ways,
//! Unread and Want to read send nothing, and a device's token applies the matching
//! rule on the reader's reads.

use omnibus_shared::{ReadOutcome, ReadingStatus};

use super::*;

/// A status the reader chose on the web, dated `at`.
async fn web_choice(pool: &SqlitePool, uid: i64, uuid: &str, status: ReadingStatus, at: i64) {
    let update = SetReadStatus::new(uuid.to_owned(), status);
    let mut tx = pool.begin_with("BEGIN IMMEDIATE").await.unwrap();
    db::read_status::set_read_status_at_tx(&mut tx, uid, &update, at)
        .await
        .unwrap();
    tx.commit().await.unwrap();
}

/// The reader's status and each read's outcome, oldest read first.
async fn reads_of(pool: &SqlitePool, uid: i64, uuid: &str) -> (ReadingStatus, Vec<ReadOutcome>) {
    let status = db::read_status::get_read_status(pool, uid, uuid)
        .await
        .unwrap()
        .map_or(ReadingStatus::Unread, |r| r.reading_status);
    let mut reads = db::read_status::list_reads(pool, uid, uuid).await.unwrap();
    reads.sort_by_key(|r| r.number);
    (status, reads.into_iter().map(|r| r.outcome).collect())
}

#[tokio::test]
async fn put_state_maps_abandoned_to_dnf() {
    let (app, pool, token, uid, uuid) = seeded().await;
    web_choice(&pool, uid, &uuid, ReadingStatus::Reading, now() - 100).await;

    let res = put(
        &app,
        &token,
        &uuid,
        json!({ "percent": 30, "status": "abandoned", "event_at": now() - 5 }),
    )
    .await;

    assert_eq!(res.status(), StatusCode::OK);
    assert_eq!(
        body_json::<Value>(res).await["status"]["status"],
        "abandoned"
    );
    assert_eq!(
        reads_of(&pool, uid, &uuid).await,
        (ReadingStatus::Dnf, vec![ReadOutcome::Dnf])
    );
}

#[tokio::test]
async fn put_state_reading_applies_the_reading_rule() {
    let (app, pool, token, uid, uuid) = seeded().await;
    web_choice(&pool, uid, &uuid, ReadingStatus::Finished, now() - 100).await;

    let res = put(
        &app,
        &token,
        &uuid,
        json!({ "status": "reading", "event_at": now() - 5 }),
    )
    .await;

    assert_eq!(res.status(), StatusCode::OK);
    assert_eq!(
        reads_of(&pool, uid, &uuid).await,
        (
            ReadingStatus::Rereading,
            vec![ReadOutcome::Finished, ReadOutcome::Open]
        )
    );
}

#[tokio::test]
async fn put_state_complete_closes_the_open_read() {
    let (app, pool, token, uid, uuid) = seeded().await;
    web_choice(&pool, uid, &uuid, ReadingStatus::Finished, now() - 300).await;
    web_choice(&pool, uid, &uuid, ReadingStatus::Reading, now() - 200).await;
    put(
        &app,
        &token,
        &uuid,
        json!({ "percent": 40, "event_at": now() - 100 }),
    )
    .await;

    let res = put(
        &app,
        &token,
        &uuid,
        json!({ "percent": 100, "status": "complete", "event_at": now() - 5 }),
    )
    .await;

    assert_eq!(res.status(), StatusCode::OK);
    assert_eq!(
        reads_of(&pool, uid, &uuid).await,
        (
            ReadingStatus::Finished,
            vec![ReadOutcome::Finished, ReadOutcome::Finished]
        )
    );
}

#[tokio::test]
async fn put_state_position_on_want_to_read_book_opens_read() {
    let (app, pool, token, uid, uuid) = seeded().await;
    web_choice(&pool, uid, &uuid, ReadingStatus::WantToRead, now() - 100).await;

    let res = put(
        &app,
        &token,
        &uuid,
        json!({ "percent": 3, "event_at": now() - 5 }),
    )
    .await;

    assert_eq!(res.status(), StatusCode::OK);
    assert_eq!(body_json::<Value>(res).await["status"]["status"], "reading");
    assert_eq!(
        reads_of(&pool, uid, &uuid).await,
        (ReadingStatus::Reading, vec![ReadOutcome::Open])
    );
}

#[tokio::test]
async fn get_state_sends_abandoned_for_dnf() {
    let (app, pool, token, uid, uuid) = seeded().await;
    let at = now() - 50;
    web_choice(&pool, uid, &uuid, ReadingStatus::Dnf, at).await;

    let res = get(&app, &token, &uuid).await;

    assert_eq!(res.status(), StatusCode::OK);
    assert_eq!(
        body_json::<Value>(res).await["status"],
        json!({ "status": "abandoned", "event_at": at })
    );
}

#[tokio::test]
async fn get_state_sends_no_status_for_want_to_read() {
    let (app, pool, token, uid, uuid) = seeded().await;
    web_choice(&pool, uid, &uuid, ReadingStatus::WantToRead, now() - 50).await;

    let res = get(&app, &token, &uuid).await;

    assert_eq!(res.status(), StatusCode::OK);
    assert_eq!(body_json::<Value>(res).await["status"], Value::Null);
    assert_eq!(
        reads_of(&pool, uid, &uuid).await,
        (ReadingStatus::WantToRead, vec![])
    );
}

#[tokio::test]
async fn get_state_sends_reading_for_rereading() {
    let (app, pool, token, uid, uuid) = seeded().await;
    web_choice(&pool, uid, &uuid, ReadingStatus::Finished, now() - 100).await;
    web_choice(&pool, uid, &uuid, ReadingStatus::Reading, now() - 50).await;

    let res = get(&app, &token, &uuid).await;

    assert_eq!(body_json::<Value>(res).await["status"]["status"], "reading");
}
