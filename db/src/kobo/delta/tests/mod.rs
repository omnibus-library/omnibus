//! Tests for `sync_delta`: per-device entitlement change tracking — new,
//! changed, and removed books since the last snapshot, ordering (removals
//! after adds/changes), idempotent recording, snapshot clearing, and
//! cascading cleanup when a device is deleted.

use omnibus_shared::{CreateShelfRequest, ShelfKind};

use super::*;
use crate::init_db;
use crate::shelves::{create_shelf, update_shelf};
use crate::test_support::{forget_read_status, place_position, seed_synced_ebook};

async fn make_user(pool: &SqlitePool, username: &str) -> i64 {
    sqlx::query_scalar::<_, i64>(
        "INSERT INTO users (username, password_hash, is_admin) VALUES (?, 'x', 0) RETURNING id",
    )
    .bind(username)
    .fetch_one(pool)
    .await
    .unwrap()
}

async fn make_device(pool: &SqlitePool, user_id: i64, name: &str) -> i64 {
    crate::kobo_devices::create_device(pool, user_id, name, omnibus_shared::DeviceKind::Kobo)
        .await
        .unwrap()
        .id
}

/// A hand-picked shelf holding `uuids`, flagged for Kobo sync. Returns its id.
async fn synced_shelf(pool: &SqlitePool, owner: i64, name: &str, uuids: &[String]) -> i64 {
    let shelf = create_shelf(
        pool,
        owner,
        &CreateShelfRequest {
            kind: ShelfKind::Manual,
            name: name.into(),
            description: None,
            visibility: Default::default(),
            match_mode: None,
            rules: Vec::new(),
            book_uuids: uuids.to_vec(),
            favorite: true,
        },
    )
    .await
    .unwrap();
    update_shelf(
        pool,
        shelf.id,
        &omnibus_shared::UpdateShelfRequest {
            sync_to_kobo: Some(true),
            ..Default::default()
        },
    )
    .await
    .unwrap();
    shelf.id
}

mod follow;
mod migrations;
mod state_watermark;

/// The states the server loads for a page of `changes`, as `library_sync` does.
async fn page_states(
    pool: &SqlitePool,
    user: i64,
    changes: &[SyncChange],
) -> HashMap<String, KoboBookState> {
    let uuids: Vec<String> = changes
        .iter()
        .filter_map(|change| match change {
            SyncChange::New(b) | SyncChange::Changed(b) | SyncChange::StateChanged(b) => {
                Some(b.uuid.clone())
            }
            SyncChange::Removed { .. } => None,
        })
        .collect();
    crate::kobo::reading_state_for(pool, user, &uuids)
        .await
        .unwrap()
}

/// The server's clock in whole seconds, the one `state_updated_at` is clamped to.
async fn server_now(pool: &SqlitePool) -> i64 {
    sqlx::query_scalar("SELECT CAST(strftime('%s','now') AS INTEGER)")
        .fetch_one(pool)
        .await
        .unwrap()
}

/// Drive one full sync: compute the delta, then commit it with the states it delivered.
async fn sync_once(pool: &SqlitePool, user: i64, device: i64) -> SyncDelta {
    let delta = sync_delta(pool, user, device).await.unwrap();
    let read_at = server_now(pool).await;
    let states = page_states(pool, user, &delta.changes).await;
    record_synced(pool, device, &delta.changes, &states, read_at)
        .await
        .unwrap();
    delta
}

#[tokio::test]
async fn sync_delta_emits_new_entitlements_on_a_devices_first_sync() {
    let pool = init_db("sqlite::memory:").await.unwrap();
    let user = make_user(&pool, "reader").await;
    let device = make_device(&pool, user, "Clara").await;
    let uuid = seed_synced_ebook(&pool, "dune.epub", "Dune", "Herbert").await;
    synced_shelf(&pool, user, "Kobo", std::slice::from_ref(&uuid)).await;

    let delta = sync_delta(&pool, user, device).await.unwrap();

    assert_eq!(delta.len(), 1);
    assert!(matches!(&delta.changes[0], SyncChange::New(b) if b.uuid == uuid));
}

#[tokio::test]
async fn sync_delta_is_empty_on_a_second_sync_with_no_changes() {
    // The whole point of the snapshot: a device that already holds everything
    // gets nothing, instead of re-downloading the library on every poll.
    let pool = init_db("sqlite::memory:").await.unwrap();
    let user = make_user(&pool, "reader").await;
    let device = make_device(&pool, user, "Clara").await;
    let uuid = seed_synced_ebook(&pool, "dune.epub", "Dune", "Herbert").await;
    synced_shelf(&pool, user, "Kobo", std::slice::from_ref(&uuid)).await;

    assert_eq!(sync_once(&pool, user, device).await.len(), 1);

    assert!(sync_delta(&pool, user, device).await.unwrap().is_empty());
}

#[tokio::test]
async fn sync_delta_emits_a_change_when_last_modified_advances() {
    let pool = init_db("sqlite::memory:").await.unwrap();
    let user = make_user(&pool, "reader").await;
    let device = make_device(&pool, user, "Clara").await;
    let uuid = seed_synced_ebook(&pool, "dune.epub", "Dune", "Herbert").await;
    synced_shelf(&pool, user, "Kobo", std::slice::from_ref(&uuid)).await;
    sync_once(&pool, user, device).await;

    sqlx::query("UPDATE books SET last_modified = 9999999999 WHERE uuid = ?")
        .bind(&uuid)
        .execute(&pool)
        .await
        .unwrap();

    let delta = sync_delta(&pool, user, device).await.unwrap();

    assert_eq!(delta.len(), 1);
    assert!(matches!(&delta.changes[0], SyncChange::Changed(b) if b.uuid == uuid));
}

#[tokio::test]
async fn sync_delta_emits_a_removal_when_a_book_leaves_the_opted_in_set() {
    let pool = init_db("sqlite::memory:").await.unwrap();
    let user = make_user(&pool, "reader").await;
    let device = make_device(&pool, user, "Clara").await;
    let uuid = seed_synced_ebook(&pool, "dune.epub", "Dune", "Herbert").await;
    let shelf = synced_shelf(&pool, user, "Kobo", std::slice::from_ref(&uuid)).await;
    sync_once(&pool, user, device).await;

    // Opt the shelf back out; the book is still indexed, just no longer synced.
    update_shelf(
        &pool,
        shelf,
        &omnibus_shared::UpdateShelfRequest {
            sync_to_kobo: Some(false),
            ..Default::default()
        },
    )
    .await
    .unwrap();

    let delta = sync_delta(&pool, user, device).await.unwrap();

    assert_eq!(delta.len(), 1);
    assert!(matches!(
        &delta.changes[0],
        SyncChange::Removed { book_uuid } if *book_uuid == uuid
    ));
}

#[tokio::test]
async fn sync_delta_orders_removals_after_adds_and_changes() {
    // A device applies the batch in order; archiving before the adds land would
    // briefly empty a book the same sync re-adds.
    let pool = init_db("sqlite::memory:").await.unwrap();
    let user = make_user(&pool, "reader").await;
    let device = make_device(&pool, user, "Clara").await;
    let going = seed_synced_ebook(&pool, "going.epub", "Going", "A").await;
    let shelf = synced_shelf(&pool, user, "Kobo", std::slice::from_ref(&going)).await;
    sync_once(&pool, user, device).await;

    let arriving = seed_synced_ebook(&pool, "new.epub", "Arriving", "B").await;
    crate::shelves::remove_book(&pool, shelf, &going)
        .await
        .unwrap();
    crate::shelves::add_books(&pool, shelf, std::slice::from_ref(&arriving), user)
        .await
        .unwrap();

    let delta = sync_delta(&pool, user, device).await.unwrap();

    assert_eq!(delta.len(), 2);
    assert!(matches!(&delta.changes[0], SyncChange::New(b) if b.uuid == arriving));
    assert!(matches!(
        &delta.changes[1],
        SyncChange::Removed { book_uuid } if *book_uuid == going
    ));
}

#[tokio::test]
async fn sync_delta_does_not_advance_the_snapshot_on_its_own() {
    // `sync_delta` is read-only so a device that drops the connection mid-body
    // sees the same delta again rather than silently losing the book.
    let pool = init_db("sqlite::memory:").await.unwrap();
    let user = make_user(&pool, "reader").await;
    let device = make_device(&pool, user, "Clara").await;
    let uuid = seed_synced_ebook(&pool, "dune.epub", "Dune", "Herbert").await;
    synced_shelf(&pool, user, "Kobo", std::slice::from_ref(&uuid)).await;

    let first = sync_delta(&pool, user, device).await.unwrap();
    let second = sync_delta(&pool, user, device).await.unwrap();

    assert_eq!(first.len(), 1);
    assert_eq!(second.len(), 1, "delta must survive an uncommitted sync");
}

#[tokio::test]
async fn sync_delta_is_scoped_per_device() {
    // Two devices on one account track independently — syncing one must not
    // mark the book as delivered to the other.
    let pool = init_db("sqlite::memory:").await.unwrap();
    let user = make_user(&pool, "reader").await;
    let clara = make_device(&pool, user, "Clara").await;
    let libra = make_device(&pool, user, "Libra").await;
    let uuid = seed_synced_ebook(&pool, "dune.epub", "Dune", "Herbert").await;
    synced_shelf(&pool, user, "Kobo", std::slice::from_ref(&uuid)).await;

    sync_once(&pool, user, clara).await;

    let libra_delta = sync_delta(&pool, user, libra).await.unwrap();
    assert_eq!(libra_delta.len(), 1);
    assert!(matches!(&libra_delta.changes[0], SyncChange::New(_)));
}

#[tokio::test]
async fn record_synced_is_idempotent_for_a_repeated_change() {
    let pool = init_db("sqlite::memory:").await.unwrap();
    let user = make_user(&pool, "reader").await;
    let device = make_device(&pool, user, "Clara").await;
    let uuid = seed_synced_ebook(&pool, "dune.epub", "Dune", "Herbert").await;
    synced_shelf(&pool, user, "Kobo", std::slice::from_ref(&uuid)).await;

    let delta = sync_delta(&pool, user, device).await.unwrap();
    let states = page_states(&pool, user, &delta.changes).await;
    record_synced(
        &pool,
        device,
        &delta.changes,
        &states,
        server_now(&pool).await,
    )
    .await
    .unwrap();
    record_synced(
        &pool,
        device,
        &delta.changes,
        &states,
        server_now(&pool).await,
    )
    .await
    .unwrap();

    let held: i64 = sqlx::query_scalar("SELECT COUNT(*) FROM kobo_books_sync WHERE device_id = ?")
        .bind(device)
        .fetch_one(&pool)
        .await
        .unwrap();
    assert_eq!(held, 1);
}

#[tokio::test]
async fn fresh_sync_delta_resends_every_still_synced_book() {
    let pool = init_db("sqlite::memory:").await.unwrap();
    make_user(&pool, "filler").await; // so the user id differs from the device id
    let user = make_user(&pool, "reader").await;
    let device = make_device(&pool, user, "Clara").await;
    let uuid = seed_synced_ebook(&pool, "dune.epub", "Dune", "Herbert").await;
    synced_shelf(&pool, user, "Kobo", std::slice::from_ref(&uuid)).await;
    sync_once(&pool, user, device).await;
    assert!(sync_delta(&pool, user, device).await.unwrap().is_empty());

    let delta = fresh_sync_delta(&pool, user, device).await.unwrap();

    assert_eq!(delta.len(), 1);
    assert!(matches!(&delta.changes[0], SyncChange::New(b) if b.uuid == uuid));
}

#[tokio::test]
async fn fresh_sync_delta_still_owes_the_removal_of_a_book_no_longer_synced() {
    // A device that kept its library but arrives without our sync token must
    // still be told about a book unshelved meanwhile, or it keeps it forever.
    let pool = init_db("sqlite::memory:").await.unwrap();
    make_user(&pool, "filler").await; // so the user id differs from the device id
    let user = make_user(&pool, "reader").await;
    let device = make_device(&pool, user, "Clara").await;
    let kept = seed_synced_ebook(&pool, "dune.epub", "Dune", "Herbert").await;
    let gone = seed_synced_ebook(&pool, "emma.epub", "Emma", "Austen").await;
    let shelf = synced_shelf(&pool, user, "Kobo", &[kept.clone(), gone.clone()]).await;
    sync_once(&pool, user, device).await;
    crate::shelves::remove_book(&pool, shelf, &gone)
        .await
        .unwrap();

    let delta = fresh_sync_delta(&pool, user, device).await.unwrap();

    assert_eq!(delta.len(), 2);
    assert!(matches!(&delta.changes[0], SyncChange::New(b) if b.uuid == kept));
    assert!(matches!(
        &delta.changes[1],
        SyncChange::Removed { book_uuid } if *book_uuid == gone
    ));
}

#[tokio::test]
async fn fresh_sync_delta_leaves_its_books_pending_for_the_plain_sync_that_follows() {
    // Page 2 of a continue loop echoes the token and takes the plain path; it
    // must still find the page-1 books unrecorded, not the old snapshot.
    let pool = init_db("sqlite::memory:").await.unwrap();
    make_user(&pool, "filler").await; // so the user id differs from the device id
    let user = make_user(&pool, "reader").await;
    let device = make_device(&pool, user, "Clara").await;
    let uuid = seed_synced_ebook(&pool, "dune.epub", "Dune", "Herbert").await;
    synced_shelf(&pool, user, "Kobo", std::slice::from_ref(&uuid)).await;
    sync_once(&pool, user, device).await;
    fresh_sync_delta(&pool, user, device).await.unwrap();

    let delta = sync_delta(&pool, user, device).await.unwrap();

    assert_eq!(delta.len(), 1);
    assert!(matches!(&delta.changes[0], SyncChange::New(b) if b.uuid == uuid));
}

#[tokio::test]
async fn record_synced_clears_the_pending_mark_a_fresh_sync_left() {
    let pool = init_db("sqlite::memory:").await.unwrap();
    make_user(&pool, "filler").await; // so the user id differs from the device id
    let user = make_user(&pool, "reader").await;
    let device = make_device(&pool, user, "Clara").await;
    let uuid = seed_synced_ebook(&pool, "dune.epub", "Dune", "Herbert").await;
    synced_shelf(&pool, user, "Kobo", std::slice::from_ref(&uuid)).await;
    sync_once(&pool, user, device).await;
    let fresh = fresh_sync_delta(&pool, user, device).await.unwrap();

    let states = page_states(&pool, user, &fresh.changes).await;
    record_synced(
        &pool,
        device,
        &fresh.changes,
        &states,
        server_now(&pool).await,
    )
    .await
    .unwrap();

    assert!(sync_delta(&pool, user, device).await.unwrap().is_empty());
}

#[tokio::test]
async fn fresh_sync_delta_still_owes_a_removal_when_a_book_is_opted_out_after_an_aborted_resend() {
    // The first fresh response never reached the device, so nothing was recorded.
    // The retry carries no token either, and must still archive the book opted
    // out in between.
    let pool = init_db("sqlite::memory:").await.unwrap();
    make_user(&pool, "filler").await; // so the user id differs from the device id
    let user = make_user(&pool, "reader").await;
    let device = make_device(&pool, user, "Clara").await;
    let kept = seed_synced_ebook(&pool, "dune.epub", "Dune", "Herbert").await;
    let gone = seed_synced_ebook(&pool, "emma.epub", "Emma", "Austen").await;
    let shelf = synced_shelf(&pool, user, "Kobo", &[kept.clone(), gone.clone()]).await;
    sync_once(&pool, user, device).await;
    fresh_sync_delta(&pool, user, device).await.unwrap();
    crate::shelves::remove_book(&pool, shelf, &gone)
        .await
        .unwrap();

    let delta = fresh_sync_delta(&pool, user, device).await.unwrap();

    assert_eq!(delta.len(), 2, "got {:?}", delta.changes);
    assert!(matches!(&delta.changes[0], SyncChange::New(b) if b.uuid == kept));
    assert!(matches!(
        &delta.changes[1],
        SyncChange::Removed { book_uuid } if *book_uuid == gone
    ));
}

#[tokio::test]
async fn sync_delta_still_owes_a_removal_when_a_book_is_opted_out_between_pages() {
    // Page 1 of a continue loop landed for `kept` only; `gone` was opted out
    // before page 2, which echoes the token and takes the plain path.
    let pool = init_db("sqlite::memory:").await.unwrap();
    make_user(&pool, "filler").await; // so the user id differs from the device id
    let user = make_user(&pool, "reader").await;
    let device = make_device(&pool, user, "Clara").await;
    let kept = seed_synced_ebook(&pool, "dune.epub", "Dune", "Herbert").await;
    let gone = seed_synced_ebook(&pool, "emma.epub", "Emma", "Austen").await;
    let shelf = synced_shelf(&pool, user, "Kobo", &[kept.clone(), gone.clone()]).await;
    sync_once(&pool, user, device).await;
    let page_one = fresh_sync_delta(&pool, user, device).await.unwrap();
    let kept_only: Vec<SyncChange> = page_one
        .changes
        .into_iter()
        .filter(|change| matches!(change, SyncChange::New(b) if b.uuid == kept))
        .collect();
    let states = page_states(&pool, user, &kept_only).await;
    record_synced(&pool, device, &kept_only, &states, server_now(&pool).await)
        .await
        .unwrap();
    crate::shelves::remove_book(&pool, shelf, &gone)
        .await
        .unwrap();

    let delta = sync_delta(&pool, user, device).await.unwrap();

    assert_eq!(delta.len(), 1, "got {:?}", delta.changes);
    assert!(matches!(
        &delta.changes[0],
        SyncChange::Removed { book_uuid } if *book_uuid == gone
    ));
}

#[tokio::test]
async fn deleting_a_device_cascades_its_snapshot() {
    let pool = init_db("sqlite::memory:").await.unwrap();
    let user = make_user(&pool, "reader").await;
    let device = make_device(&pool, user, "Clara").await;
    let uuid = seed_synced_ebook(&pool, "dune.epub", "Dune", "Herbert").await;
    synced_shelf(&pool, user, "Kobo", std::slice::from_ref(&uuid)).await;
    sync_once(&pool, user, device).await;

    crate::kobo_devices::revoke_device(&pool, user, device)
        .await
        .unwrap();

    let orphans: i64 =
        sqlx::query_scalar("SELECT COUNT(*) FROM kobo_books_sync WHERE device_id = ?")
            .bind(device)
            .fetch_one(&pool)
            .await
            .unwrap();
    assert_eq!(orphans, 0);
}

#[tokio::test]
async fn sync_delta_propagates_db_error_when_pool_is_closed() {
    let pool = init_db("sqlite::memory:").await.unwrap();
    let user = make_user(&pool, "reader").await;
    let device = make_device(&pool, user, "Clara").await;
    pool.close().await;

    assert!(matches!(
        sync_delta(&pool, user, device).await,
        Err(KoboError::Sqlx(_))
    ));
}

#[tokio::test]
async fn sync_delta_emits_a_state_change_when_read_status_moves_elsewhere() {
    // A book marked Finished on the web must be re-announced to a device that
    // already holds it — its metadata never changed, so the `Changed` arm
    // alone would stay silent forever.
    let pool = init_db("sqlite::memory:").await.unwrap();
    let user = make_user(&pool, "reader").await;
    let device = make_device(&pool, user, "Clara").await;
    let uuid = seed_synced_ebook(&pool, "dune.epub", "Dune", "Herbert").await;
    synced_shelf(&pool, user, "Kobo", std::slice::from_ref(&uuid)).await;
    sync_once(&pool, user, device).await;
    assert!(sync_delta(&pool, user, device).await.unwrap().is_empty());

    // `synced_at` has 1-second granularity, so age the snapshot rather than
    // racing it — the assertion is about the comparison, not the clock.
    sqlx::query("UPDATE kobo_books_sync SET synced_at = 1 WHERE device_id = ?")
        .bind(device)
        .execute(&pool)
        .await
        .unwrap();
    crate::read_status::set_read_status(
        &pool,
        user,
        &omnibus_shared::SetReadStatus {
            book_uuid: uuid.clone(),
            status: omnibus_shared::ReadStatus::Finished,
        },
    )
    .await
    .unwrap();

    let delta = sync_delta(&pool, user, device).await.unwrap();

    assert_eq!(delta.len(), 1);
    assert!(matches!(&delta.changes[0], SyncChange::StateChanged(b) if b.uuid == uuid));
}

#[tokio::test]
async fn sync_delta_announces_an_offline_status_dated_before_the_devices_last_sync() {
    // A KOReader that read offline reports a status at its own, older event time.
    let pool = init_db("sqlite::memory:").await.unwrap();
    let user = make_user(&pool, "alice").await;
    let device = make_device(&pool, user, "Clara").await;
    let uuid = seed_synced_ebook(&pool, "a.epub", "A", "Author").await;
    synced_shelf(&pool, user, "Kobo", std::slice::from_ref(&uuid)).await;
    // The device holds a state newer than the status, so only `reannounce_state_since`
    // can bring the older write past its watermark.
    let now = server_now(&pool).await;
    place_position(&pool, user, &uuid, 40, now - 10).await;
    forget_read_status(&pool, user, &uuid).await;
    sync_once(&pool, user, device).await;
    assert!(sync_delta(&pool, user, device).await.unwrap().is_empty());

    let mut tx = pool.begin_with("BEGIN IMMEDIATE").await.unwrap();
    crate::read_status::set_read_status_at_tx(
        &mut tx,
        user,
        &omnibus_shared::SetReadStatus {
            book_uuid: uuid.clone(),
            status: omnibus_shared::ReadStatus::Finished,
        },
        now - 100,
    )
    .await
    .unwrap();
    tx.commit().await.unwrap();

    let delta = sync_delta(&pool, user, device).await.unwrap();
    assert_eq!(delta.len(), 1, "got {:?}", delta.changes);
    assert!(matches!(&delta.changes[0], SyncChange::StateChanged(b) if b.uuid == uuid));
}

#[tokio::test]
async fn recording_a_state_change_preserves_last_modified_seen() {
    // The state watermark and the metadata watermark are independent: bumping
    // the former must not mark unsent metadata as already delivered.
    let pool = init_db("sqlite::memory:").await.unwrap();
    let user = make_user(&pool, "reader").await;
    let device = make_device(&pool, user, "Clara").await;
    let uuid = seed_synced_ebook(&pool, "dune.epub", "Dune", "Herbert").await;
    synced_shelf(&pool, user, "Kobo", std::slice::from_ref(&uuid)).await;
    sync_once(&pool, user, device).await;
    let seen_before: i64 = sqlx::query_scalar(
        "SELECT last_modified_seen FROM kobo_books_sync WHERE device_id = ? AND book_uuid = ?",
    )
    .bind(device)
    .bind(&uuid)
    .fetch_one(&pool)
    .await
    .unwrap();

    let row = crate::kobo::book_for_sync(&pool, &uuid)
        .await
        .unwrap()
        .unwrap();
    let changes = [SyncChange::StateChanged(row)];
    let states = page_states(&pool, user, &changes).await;
    record_synced(&pool, device, &changes, &states, server_now(&pool).await)
        .await
        .unwrap();

    let seen_after: i64 = sqlx::query_scalar(
        "SELECT last_modified_seen FROM kobo_books_sync WHERE device_id = ? AND book_uuid = ?",
    )
    .bind(device)
    .bind(&uuid)
    .fetch_one(&pool)
    .await
    .unwrap();
    assert_eq!(seen_after, seen_before, "metadata watermark must not move");
}

/// A synthetic row for the batching tests below. `kobo_books_sync` has no FK
/// to `books`, so these never need a real indexed book behind them.
fn synthetic_book(n: usize, last_modified_epoch: i64) -> KoboBookRow {
    KoboBookRow {
        id: n as i64,
        uuid: format!("synthetic-{n:05}"),
        title: format!("Book {n}"),
        authors: vec!["Author".into()],
        description: String::new(),
        series: None,
        series_index: None,
        last_modified_epoch,
        download_size_bytes: 0,
        has_epub: true,
        has_cbz: false,
    }
}

/// A delivered state with only its clock set.
fn state_at(state_updated_at: i64) -> KoboBookState {
    KoboBookState {
        status: omnibus_shared::ReadStatus::Reading,
        percent: None,
        kobo_location: None,
        epub_cfi: None,
        koreader_xpointer: None,
        koreader_percentage: None,
        book_file_id: None,
        state_updated_at,
        progress_updated_at: 0,
        status_updated_at: 0,
        statistics: None,
    }
}

#[tokio::test]
async fn record_synced_applies_every_group_across_multiple_chunks() {
    // Large enough in every bucket (upsert, state-changed, removed) to force
    // more than one chunk each, so a bug in the per-chunk boundary — a
    // dropped row, a double-bound param, an off-by-one in the WHERE IN list —
    // would show up as a wrong count or a wrong value here.
    let pool = init_db("sqlite::memory:").await.unwrap();
    let user = make_user(&pool, "reader").await;
    let device = make_device(&pool, user, "Clara").await;

    // Seed 1950 pre-existing rows: 50 will be updated (`Changed`), 950 will
    // have their reading-state watermark bumped, 950 will be removed.
    let seed: Vec<SyncChange> = (0..1950)
        .map(|n| SyncChange::New(synthetic_book(n, 1)))
        .collect();
    record_synced(&pool, device, &seed, &HashMap::new(), 0)
        .await
        .unwrap();

    let mut batch = Vec::new();
    batch.extend((0..350).map(|n| SyncChange::New(synthetic_book(2000 + n, 1))));
    batch.extend((0..50).map(|n| SyncChange::Changed(synthetic_book(n, 42))));
    batch.extend((50..1000).map(|n| SyncChange::StateChanged(synthetic_book(n, 1))));
    batch.extend((1000..1950).map(|n| SyncChange::Removed {
        book_uuid: format!("synthetic-{n:05}"),
    }));
    assert_eq!(
        batch.len(),
        2300,
        "sanity: every bucket crosses its chunk size"
    );

    // States for every kind of upsert and update row: the 400 upserts (350 new, 50
    // changed) straddle the 200-row chunk boundary.
    let delivered: HashMap<String, KoboBookState> = (50..1000)
        .map(|n| (n, 7000))
        .chain((2000..2350).map(|n| (n, 9000)))
        .chain((0..50).map(|n| (n, 8000)))
        .map(|(n, base)| (format!("synthetic-{n:05}"), state_at(base + n as i64)))
        .collect();
    record_synced(&pool, device, &batch, &delivered, 0)
        .await
        .unwrap();

    let total: i64 = sqlx::query_scalar("SELECT COUNT(*) FROM kobo_books_sync WHERE device_id = ?")
        .bind(device)
        .fetch_one(&pool)
        .await
        .unwrap();
    assert_eq!(total, 1950 + 350 - 950, "new rows land, removed rows drop");

    let changed_seen: i64 = sqlx::query_scalar(
        "SELECT last_modified_seen FROM kobo_books_sync WHERE device_id = ? AND book_uuid = ?",
    )
    .bind(device)
    .bind("synthetic-00000")
    .fetch_one(&pool)
    .await
    .unwrap();
    assert_eq!(changed_seen, 42, "a Changed row's watermark must advance");

    let state_changed_seen: i64 = sqlx::query_scalar(
        "SELECT last_modified_seen FROM kobo_books_sync WHERE device_id = ? AND book_uuid = ?",
    )
    .bind(device)
    .bind("synthetic-00500")
    .fetch_one(&pool)
    .await
    .unwrap();
    assert_eq!(
        state_changed_seen, 1,
        "a StateChanged row's metadata watermark must not move"
    );

    // Both sides of each chunk boundary: state rows by 450, upserts by 200.
    for n in [50, 499, 500, 999, 2000, 2199, 2200, 2349, 0, 49] {
        let watermark: i64 = sqlx::query_scalar(
            "SELECT synced_at FROM kobo_books_sync WHERE device_id = ? AND book_uuid = ?",
        )
        .bind(device)
        .bind(format!("synthetic-{n:05}"))
        .fetch_one(&pool)
        .await
        .unwrap();
        let base = match n {
            50..=999 => 7000,
            2000.. => 9000,
            _ => 8000,
        };
        assert_eq!(watermark, base + n, "row {n} gets its own delivered stamp");
    }

    let last_new: i64 = sqlx::query_scalar(
        "SELECT COUNT(*) FROM kobo_books_sync WHERE device_id = ? AND book_uuid = ?",
    )
    .bind(device)
    .bind("synthetic-02349")
    .fetch_one(&pool)
    .await
    .unwrap();
    assert_eq!(last_new, 1, "the last chunk of new rows must land");

    let removed_gone: i64 = sqlx::query_scalar(
        "SELECT COUNT(*) FROM kobo_books_sync WHERE device_id = ? AND book_uuid = ?",
    )
    .bind(device)
    .bind("synthetic-01949")
    .fetch_one(&pool)
    .await
    .unwrap();
    assert_eq!(removed_gone, 0, "the last chunk of removals must apply");
}

#[tokio::test]
async fn sync_delta_prefers_a_metadata_change_over_a_state_change() {
    // When both moved, the device needs the full `Changed` pair — a bare
    // reading-state item would leave its metadata stale.
    let pool = init_db("sqlite::memory:").await.unwrap();
    let user = make_user(&pool, "reader").await;
    let device = make_device(&pool, user, "Clara").await;
    let uuid = seed_synced_ebook(&pool, "dune.epub", "Dune", "Herbert").await;
    synced_shelf(&pool, user, "Kobo", std::slice::from_ref(&uuid)).await;
    sync_once(&pool, user, device).await;

    sqlx::query("UPDATE kobo_books_sync SET synced_at = 1 WHERE device_id = ?")
        .bind(device)
        .execute(&pool)
        .await
        .unwrap();
    sqlx::query("UPDATE books SET last_modified = 9999999999 WHERE uuid = ?")
        .bind(&uuid)
        .execute(&pool)
        .await
        .unwrap();
    crate::read_status::set_read_status(
        &pool,
        user,
        &omnibus_shared::SetReadStatus {
            book_uuid: uuid.clone(),
            status: omnibus_shared::ReadStatus::Reading,
        },
    )
    .await
    .unwrap();

    let delta = sync_delta(&pool, user, device).await.unwrap();

    assert_eq!(delta.len(), 1);
    assert!(matches!(&delta.changes[0], SyncChange::Changed(_)));
}

#[tokio::test]
async fn sync_delta_removes_a_held_book_that_no_longer_has_a_downloadable_file() {
    // A book the device already holds can stop being downloadable — its EPUB
    // is removed from the library and only an audio format remains. It must
    // be archived on the device rather than left as an entitlement whose
    // download 404s forever.
    let pool = init_db("sqlite::memory:").await.unwrap();
    let user = make_user(&pool, "reader").await;
    let device = make_device(&pool, user, "Clara").await;
    let uuid = seed_synced_ebook(&pool, "dune.epub", "Dune", "Herbert").await;
    synced_shelf(&pool, user, "Kobo", std::slice::from_ref(&uuid)).await;

    let first = sync_once(&pool, user, device).await;
    assert!(matches!(&first.changes[0], SyncChange::New(b) if b.uuid == uuid));

    // Swap the EPUB for an M4B, leaving the book itself (and its shelf
    // membership) intact — the shape a dual-format book takes when its
    // ebook file goes away.
    sqlx::query(
        "UPDATE book_files SET format = 'M4B' \
           WHERE book_id = (SELECT id FROM books WHERE uuid = ?)",
    )
    .bind(&uuid)
    .execute(&pool)
    .await
    .unwrap();

    let delta = sync_delta(&pool, user, device).await.unwrap();

    assert_eq!(delta.len(), 1, "got {:?}", delta.changes);
    assert!(matches!(
        &delta.changes[0],
        SyncChange::Removed { book_uuid } if *book_uuid == uuid
    ));
}
