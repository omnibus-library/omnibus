//! `list_visible_shelves` and the shelf page: owner/public/admin scoping,
//! the viewer's own shelves first, the hard cap, batched per-shelf counts,
//! the mosaic cover uuids, owner attribution by display name, the
//! recently-interacted ordering, the Author axis over edited books, the
//! viewer's favorite flag, and the favorites backfill migration.

use omnibus_shared::{
    MatchMode, RuleField, RuleOp, ShelfRule, SortDir, SortKey, ViewFilters, Visibility,
};

use super::super::*;
use super::{make_user, manual_req, smart_req, tag_rule};
use crate::pool::init_db;
use crate::test_support::{seed_discovery_fixture, seed_minimal_books, uuid_by_title};

#[tokio::test]
async fn list_visible_scopes_by_owner_public_and_admin() {
    let pool = init_db("sqlite::memory:").await.unwrap();
    let alice = make_user(&pool, "alice", false).await;
    let bob = make_user(&pool, "bob", false).await;
    let admin = make_user(&pool, "admin", true).await;

    create_shelf(&pool, alice, &manual_req("Alice private", vec![]))
        .await
        .unwrap();
    let mut public = manual_req("Alice public", vec![]);
    public.visibility = Visibility::Public;
    create_shelf(&pool, alice, &public).await.unwrap();

    // Bob sees only Alice's public shelf, attributed to its owner.
    let bob_view = list_visible_shelves(&pool, bob, false).await.unwrap();
    assert_eq!(bob_view.len(), 1);
    assert_eq!(bob_view[0].name, "Alice public");
    assert_eq!(bob_view[0].owner_username, "alice");

    // Alice sees both of her own.
    assert_eq!(
        list_visible_shelves(&pool, alice, false)
            .await
            .unwrap()
            .len(),
        2
    );
    // Admin sees everything.
    assert_eq!(
        list_visible_shelves(&pool, admin, true)
            .await
            .unwrap()
            .len(),
        2
    );
}

#[tokio::test]
async fn list_visible_shelves_orders_the_viewers_own_shelves_before_other_owners() {
    let pool = init_db("sqlite::memory:").await.unwrap();
    let alice = make_user(&pool, "alice", false).await;
    let bob = make_user(&pool, "bob", false).await;

    // Alice's public shelf is created first, so it wins on `position, id`
    // alone — only the owner term can pull Bob's own shelves ahead of it.
    let mut alice_public = manual_req("Alice public", vec![]);
    alice_public.visibility = Visibility::Public;
    create_shelf(&pool, alice, &alice_public).await.unwrap();
    create_shelf(&pool, bob, &manual_req("Bob first", vec![]))
        .await
        .unwrap();
    create_shelf(&pool, bob, &manual_req("Bob second", vec![]))
        .await
        .unwrap();

    let names: Vec<String> = list_visible_shelves(&pool, bob, false)
        .await
        .unwrap()
        .into_iter()
        .map(|s| s.name)
        .collect();
    assert_eq!(names, ["Bob first", "Bob second", "Alice public"]);

    // Alice sees her own first for the same reason, and `position, id` still
    // orders within each group.
    let names: Vec<String> = list_visible_shelves(&pool, alice, false)
        .await
        .unwrap()
        .into_iter()
        .map(|s| s.name)
        .collect();
    assert_eq!(names, ["Alice public"]);
}

#[tokio::test]
async fn list_visible_shelves_orders_an_admins_own_shelves_first_across_the_whole_instance() {
    let pool = init_db("sqlite::memory:").await.unwrap();
    let alice = make_user(&pool, "alice", false).await;
    let admin = make_user(&pool, "admin", true).await;

    create_shelf(&pool, alice, &manual_req("Alice private", vec![]))
        .await
        .unwrap();
    create_shelf(&pool, admin, &manual_req("Admin shelf", vec![]))
        .await
        .unwrap();

    // The admin read is unscoped, so it is the one place where a stranger's
    // *private* shelf could outrank the viewer's own without this ordering.
    let names: Vec<String> = list_visible_shelves(&pool, admin, true)
        .await
        .unwrap()
        .into_iter()
        .map(|s| s.name)
        .collect();
    assert_eq!(names, ["Admin shelf", "Alice private"]);
}

#[tokio::test]
async fn get_shelf_carries_owner_username() {
    let pool = init_db("sqlite::memory:").await.unwrap();
    let alice = make_user(&pool, "alice", false).await;
    let shelf = create_shelf(&pool, alice, &manual_req("Alice shelf", vec![]))
        .await
        .unwrap();

    let fetched = get_shelf(&pool, shelf.id).await.unwrap().unwrap();
    assert_eq!(fetched.owner_username, "alice");
}

/// Bulk-insert `count` manual shelf rows owned by `owner_id` without going
/// through `create_shelf` — too slow at over-cap row counts.
async fn seed_shelves_raw(pool: &sqlx::SqlitePool, owner_id: i64, count: i64) {
    sqlx::query(
        r"
        WITH RECURSIVE n(i) AS (
            SELECT 1 UNION ALL SELECT i + 1 FROM n WHERE i < ?
        )
        INSERT INTO shelves (owner_user_id, kind, name, position)
        SELECT ?, 'manual', 'Shelf ' || i, i FROM n
        ",
    )
    .bind(count)
    .bind(owner_id)
    .execute(pool)
    .await
    .unwrap();
}

#[tokio::test]
async fn list_visible_shelves_caps_response_at_hard_limit() {
    let pool = init_db("sqlite::memory:").await.unwrap();
    let owner = make_user(&pool, "owner", false).await;
    let over_cap = LIST_SHELVES_LIMIT + 50;
    seed_shelves_raw(&pool, owner, over_cap).await;

    let list = list_visible_shelves(&pool, owner, false).await.unwrap();
    assert_eq!(
        list.len() as i64,
        LIST_SHELVES_LIMIT,
        "list_visible_shelves must not return more than LIST_SHELVES_LIMIT rows",
    );
}

#[tokio::test]
async fn list_visible_shelves_keeps_a_favorite_that_sorts_past_the_cap() {
    let pool = init_db("sqlite::memory:").await.unwrap();
    let owner = make_user(&pool, "owner", false).await;
    let over_cap = LIST_SHELVES_LIMIT + 50;
    seed_shelves_raw(&pool, owner, over_cap).await;
    let last: i64 = sqlx::query_scalar("SELECT id FROM shelves WHERE position = ?")
        .bind(over_cap)
        .fetch_one(&pool)
        .await
        .unwrap();
    set_favorite(&pool, owner, last).await.unwrap();

    let list = list_visible_shelves(&pool, owner, false).await.unwrap();

    assert_eq!(list.len() as i64, LIST_SHELVES_LIMIT);
    let tail = list.last().unwrap();
    assert_eq!(
        (tail.id, tail.favorite),
        (last, true),
        "favorite dropped by the cap"
    );
    let names: Vec<_> = list[..3].iter().map(|s| s.name.as_str()).collect();
    assert_eq!(names, ["Shelf 1", "Shelf 2", "Shelf 3"], "order changed");
}

#[tokio::test]
async fn list_visible_shelves_reports_correct_per_shelf_counts_when_batched() {
    // Exercises the batched rule-load / manual-count path with more than one
    // shelf of each kind, so a shelf_id mix-up in the batching would surface
    // as a wrong count on the wrong shelf.
    let (pool, _covers) = seed_discovery_fixture().await;
    let owner = make_user(&pool, "owner", false).await;

    let fiction = create_shelf(
        &pool,
        owner,
        &smart_req("Fiction", MatchMode::Any, vec![tag_rule("fiction")]),
    )
    .await
    .unwrap();
    let empty_smart = create_shelf(
        &pool,
        owner,
        &smart_req("No matches", MatchMode::Any, vec![tag_rule("no-such-tag")]),
    )
    .await
    .unwrap();

    let book_a = uuid_by_title(&pool, "Saga: Book One").await;
    let manual_with_book =
        create_shelf(&pool, owner, &manual_req("Manual with book", vec![book_a]))
            .await
            .unwrap();
    let manual_empty = create_shelf(&pool, owner, &manual_req("Manual empty", vec![]))
        .await
        .unwrap();

    let shelves = list_visible_shelves(&pool, owner, false).await.unwrap();
    let count_for = |id: i64| shelves.iter().find(|s| s.id == id).unwrap().book_count;

    assert_eq!(count_for(fiction.id), 2, "two books tagged fiction");
    assert_eq!(count_for(empty_smart.id), 0, "no book matches the tag");
    assert_eq!(count_for(manual_with_book.id), 1);
    assert_eq!(
        count_for(manual_empty.id),
        0,
        "an empty manual shelf has no shelf_books row and must default to 0"
    );
}

#[tokio::test]
async fn list_visible_shelves_computes_smart_counts_for_a_mix_of_owner_and_public_shelves() {
    // Regression for the N+1: three smart shelves (one the viewer's own, two
    // owned by other users but public) must each get their own correct
    // fanned-out count rather than a mixed-up or dropped one.
    let (pool, _covers) = seed_discovery_fixture().await;
    let viewer = make_user(&pool, "viewer", false).await;
    let other_a = make_user(&pool, "other_a", false).await;
    let other_b = make_user(&pool, "other_b", false).await;

    let mine = create_shelf(
        &pool,
        viewer,
        &smart_req("Mine", MatchMode::Any, vec![tag_rule("fiction")]),
    )
    .await
    .unwrap();

    let mut other_a_req = smart_req(
        "Other A public",
        MatchMode::Any,
        vec![ShelfRule {
            field: RuleField::Author,
            op: RuleOp::Is,
            value: "ada lovelace".into(),
        }],
    );
    other_a_req.visibility = Visibility::Public;
    let other_a_shelf = create_shelf(&pool, other_a, &other_a_req).await.unwrap();

    let mut other_b_req = smart_req(
        "Other B public",
        MatchMode::Any,
        vec![ShelfRule {
            field: RuleField::Series,
            op: RuleOp::StartsWith,
            value: "Sag".into(),
        }],
    );
    other_b_req.visibility = Visibility::Public;
    let other_b_shelf = create_shelf(&pool, other_b, &other_b_req).await.unwrap();

    let shelves = list_visible_shelves(&pool, viewer, false).await.unwrap();
    let ids: std::collections::HashSet<i64> = shelves.iter().map(|s| s.id).collect();
    for (id, label) in [
        (mine.id, "the viewer's own smart shelf"),
        (other_a_shelf.id, "other_a's public smart shelf"),
        (other_b_shelf.id, "other_b's public smart shelf"),
    ] {
        assert!(ids.contains(&id), "{label} must be in the visible set");
    }
    let count_for = |id: i64| shelves.iter().find(|s| s.id == id).unwrap().book_count;

    assert_eq!(count_for(mine.id), 2, "two books tagged fiction");
    assert_eq!(
        count_for(other_a_shelf.id),
        3,
        "three books authored by Ada Lovelace"
    );
    assert_eq!(
        count_for(other_b_shelf.id),
        2,
        "two books in the Saga series"
    );
}

// Mosaic cover uuids on ShelfSummary (landing shelf gallery)
#[tokio::test]
async fn list_visible_shelves_caps_manual_cover_uuids_at_four_cover_bearing_members() {
    let pool = init_db("sqlite::memory:").await.unwrap();
    let owner = make_user(&pool, "owner", false).await;
    seed_minimal_books(&pool, 6).await;
    // First member lacks a cover: the mosaic must skip it, then cap at four.
    sqlx::query("UPDATE books SET has_cover = 1 WHERE uuid != 'uuid-1'")
        .execute(&pool)
        .await
        .unwrap();

    let members: Vec<String> = (1..=6).map(|i| format!("uuid-{i}")).collect();
    let shelf = create_shelf(&pool, owner, &manual_req("Six", members))
        .await
        .unwrap();

    let shelves = list_visible_shelves(&pool, owner, false).await.unwrap();
    let summary = shelves.iter().find(|s| s.id == shelf.id).unwrap();
    assert_eq!(
        summary.cover_uuids,
        vec!["uuid-2", "uuid-3", "uuid-4", "uuid-5"],
        "mosaic skips coverless members and caps at four, in shelf position order"
    );
}

#[tokio::test]
async fn list_visible_shelves_returns_smart_cover_uuids() {
    let (pool, _covers) = seed_discovery_fixture().await;
    let owner = make_user(&pool, "owner", false).await;
    // Every fixture book except Saga Two gets a cover; the smart mosaic must
    // exclude the uncovered match.
    sqlx::query("UPDATE books SET has_cover = 1 WHERE title != 'Saga: Book Two'")
        .execute(&pool)
        .await
        .unwrap();

    let fiction = create_shelf(
        &pool,
        owner,
        &smart_req("Fiction", MatchMode::Any, vec![tag_rule("fiction")]),
    )
    .await
    .unwrap();

    let saga1 = uuid_by_title(&pool, "Saga: Book One").await;

    let shelves = list_visible_shelves(&pool, owner, false).await.unwrap();
    let summary = shelves.iter().find(|s| s.id == fiction.id).unwrap();

    assert_eq!(
        summary.cover_uuids,
        vec![saga1],
        "only the cover-bearing fiction match feeds the smart mosaic"
    );
}

#[tokio::test]
async fn list_visible_shelves_returns_empty_cover_uuids_for_empty_shelf() {
    let pool = init_db("sqlite::memory:").await.unwrap();
    let owner = make_user(&pool, "owner", false).await;
    let shelf = create_shelf(&pool, owner, &manual_req("Empty", vec![]))
        .await
        .unwrap();

    let shelves = list_visible_shelves(&pool, owner, false).await.unwrap();
    let summary = shelves.iter().find(|s| s.id == shelf.id).unwrap();
    assert!(summary.cover_uuids.is_empty());
}

#[tokio::test]
async fn shelf_owner_attribution_uses_the_display_name_when_one_is_set() {
    let pool = init_db("sqlite::memory:").await.unwrap();
    let owner = make_user(&pool, "cool-guy-7", false).await;
    let id = create_shelf(&pool, owner, &manual_req("Favourites", vec![]))
        .await
        .unwrap()
        .id;

    crate::auth::set_display_name(&pool, owner, Some("Seamus"))
        .await
        .unwrap();

    let shelf = get_shelf(&pool, id).await.unwrap().unwrap();
    assert_eq!(shelf.owner_username, "Seamus");
    let listed = list_visible_shelves(&pool, owner, false).await.unwrap();
    let row = listed.iter().find(|s| s.id == id).unwrap();
    assert_eq!(row.owner_username, "Seamus");
}

#[tokio::test]
async fn shelf_owner_has_avatar_follows_the_owners_uploaded_avatar() {
    let pool = init_db("sqlite::memory:").await.unwrap();
    let owner = make_user(&pool, "alice", false).await;
    let id = create_shelf(&pool, owner, &manual_req("Favourites", vec![]))
        .await
        .unwrap()
        .id;
    let listed_flag = |shelves: Vec<omnibus_shared::ShelfSummary>| {
        shelves
            .iter()
            .find(|s| s.id == id)
            .unwrap()
            .owner_has_avatar
    };

    assert!(
        !get_shelf(&pool, id)
            .await
            .unwrap()
            .unwrap()
            .owner_has_avatar
    );
    assert!(!listed_flag(
        list_visible_shelves(&pool, owner, false).await.unwrap()
    ));

    crate::auth::upsert_user_avatar(&pool, owner, "image/png", b"\x89PNG\r\n\x1a\nfake")
        .await
        .unwrap();

    assert!(
        get_shelf(&pool, id)
            .await
            .unwrap()
            .unwrap()
            .owner_has_avatar
    );
    assert!(listed_flag(
        list_visible_shelves(&pool, owner, false).await.unwrap()
    ));
}

#[tokio::test]
async fn shelf_page_recently_interacted_orders_the_latest_signal_first() {
    let (pool, _covers) = seed_discovery_fixture().await;
    let owner = make_user(&pool, "owner", false).await;
    let shelf = create_shelf(
        &pool,
        owner,
        &smart_req("Fiction", MatchMode::Any, vec![tag_rule("fiction")]),
    )
    .await
    .unwrap();

    // Flatten the fixture's clocks so the rating below is unambiguously the
    // most recent thing that happened to either book.
    sqlx::query("UPDATE books SET timestamp = 1000, last_modified = 1000")
        .execute(&pool)
        .await
        .unwrap();
    let page = shelf_page(
        &pool,
        &shelf,
        SortKey::Title,
        SortDir::Asc,
        &ViewFilters::default(),
        Viewer::default(),
    )
    .await
    .unwrap();
    let last_by_title = page
        .books
        .last()
        .unwrap()
        .unique_identifier
        .clone()
        .unwrap();

    sqlx::query(
        "INSERT INTO reviews (user_id, book_uuid, half_stars, rated_at, updated_at)
         VALUES (?1, ?2, 10, 9000, 9000)",
    )
    .bind(owner)
    .bind(&last_by_title)
    .execute(&pool)
    .await
    .unwrap();

    let page = shelf_page(
        &pool,
        &shelf,
        SortKey::RecentlyInteracted,
        SortDir::Desc,
        &ViewFilters::default(),
        Viewer::default(),
    )
    .await
    .unwrap();
    assert_eq!(
        page.books.first().unwrap().unique_identifier.as_deref(),
        Some(last_by_title.as_str()),
        "the freshly rated book must lead the shelf on this axis"
    );
}

/// A smart shelf files an edited book under the author its page shows,
/// keyed surname-first like the library does — not under the scanned author.
#[tokio::test]
async fn shelf_page_sorts_a_smart_shelf_by_the_edited_author() {
    let (pool, _covers) = seed_discovery_fixture().await;
    let owner = make_user(&pool, "owner", false).await;
    let shelf = create_shelf(
        &pool,
        owner,
        &smart_req("Fiction", MatchMode::Any, vec![tag_rule("fiction")]),
    )
    .await
    .unwrap();
    // Both members are scanned under Lovelace; re-attributing Book Two to a
    // display name that keys under B must move it first.
    let book_two = uuid_by_title(&pool, "Saga: Book Two").await;
    let overrides = omnibus_shared::MetadataOverrides {
        creators: Some(vec![omnibus_shared::Contributor {
            name: "Charles Babbage".into(),
            ..Default::default()
        }]),
        ..Default::default()
    };
    crate::upsert_metadata_overrides(&pool, &book_two, &overrides, false, owner)
        .await
        .unwrap();

    let page = shelf_page(
        &pool,
        &shelf,
        SortKey::Author,
        SortDir::Asc,
        &ViewFilters::default(),
        Viewer::default(),
    )
    .await
    .unwrap();
    let titles: Vec<_> = page.books.iter().filter_map(|b| b.title.clone()).collect();
    assert_eq!(titles, ["Saga: Book Two", "Saga: Book One"]);
}

/// The shelf's Author sort shares the library's axis, so emptying a member's
/// creators files it with the authorless books rather than under the author
/// the page no longer shows.
#[tokio::test]
async fn shelf_page_files_an_emptied_creators_override_as_authorless() {
    let (pool, _covers) = seed_discovery_fixture().await;
    let owner = make_user(&pool, "owner", false).await;
    let shelf = create_shelf(
        &pool,
        owner,
        &smart_req("Fiction", MatchMode::Any, vec![tag_rule("fiction")]),
    )
    .await
    .unwrap();
    // Both members are scanned under Lovelace, so without the fix they tie
    // and Book One leads on id.
    let book_two = uuid_by_title(&pool, "Saga: Book Two").await;
    let overrides = omnibus_shared::MetadataOverrides {
        creators: Some(vec![]),
        ..Default::default()
    };
    crate::upsert_metadata_overrides(&pool, &book_two, &overrides, false, owner)
        .await
        .unwrap();

    let page = shelf_page(
        &pool,
        &shelf,
        SortKey::Author,
        SortDir::Asc,
        &ViewFilters::default(),
        Viewer::default(),
    )
    .await
    .unwrap();
    let titles: Vec<_> = page.books.iter().filter_map(|b| b.title.clone()).collect();
    assert_eq!(titles, ["Saga: Book Two", "Saga: Book One"]);
}

/// A smart shelf's mosaic takes its first four cover-bearing members in the
/// library's title order, which reads the title override — so retitling a
/// member changes which four covers the gallery shows.
#[tokio::test]
async fn list_visible_shelves_picks_smart_mosaic_covers_by_the_edited_title() {
    let pool = init_db("sqlite::memory:").await.unwrap();
    let owner = make_user(&pool, "owner", false).await;
    seed_minimal_books(&pool, 6).await;
    sqlx::query("UPDATE books SET has_cover = 1")
        .execute(&pool)
        .await
        .unwrap();
    // Scanned, uuid-6 is last by title; retitled, it files first.
    sqlx::query(
        "INSERT INTO metadata_overrides (book_uuid, overrides)
         VALUES ('uuid-6', '{\"title\":\"Aardvark\"}')",
    )
    .execute(&pool)
    .await
    .unwrap();
    let epub = ShelfRule {
        field: RuleField::Format,
        op: RuleOp::Includes,
        value: "EPUB".into(),
    };
    let shelf = create_shelf(&pool, owner, &smart_req("Epub", MatchMode::Any, vec![epub]))
        .await
        .unwrap();

    let shelves = list_visible_shelves(&pool, owner, false).await.unwrap();
    let summary = shelves.iter().find(|s| s.id == shelf.id).unwrap();
    assert_eq!(
        summary.cover_uuids,
        vec!["uuid-6", "uuid-1", "uuid-2", "uuid-3"]
    );
}

#[tokio::test]
async fn list_visible_shelves_flags_only_the_viewers_own_favorites() {
    let pool = init_db("sqlite::memory:").await.unwrap();
    let alice = make_user(&pool, "alice", false).await;
    let bob = make_user(&pool, "bob", false).await;
    let mut public = manual_req("Alice public", vec![]);
    public.visibility = Visibility::Public;
    let shared = create_shelf(&pool, alice, &public).await.unwrap();
    let mut unstarred = manual_req("Alice unstarred", vec![]);
    unstarred.favorite = false;
    create_shelf(&pool, alice, &unstarred).await.unwrap();

    // Bob's favorite is his alone: Alice's flag is her own creation default.
    set_favorite(&pool, bob, shared.id).await.unwrap();
    clear_favorite(&pool, alice, shared.id).await.unwrap();

    let flags = |shelves: Vec<omnibus_shared::ShelfSummary>| {
        shelves
            .into_iter()
            .map(|s| (s.name, s.favorite))
            .collect::<Vec<_>>()
    };
    assert_eq!(
        flags(list_visible_shelves(&pool, alice, false).await.unwrap()),
        [
            ("Alice public".to_string(), false),
            ("Alice unstarred".to_string(), false)
        ]
    );
    assert_eq!(
        flags(list_visible_shelves(&pool, bob, false).await.unwrap()),
        [("Alice public".to_string(), true)]
    );
}

#[tokio::test]
async fn list_visible_shelves_hides_a_favorite_while_private_and_restores_it_once_public() {
    let pool = init_db("sqlite::memory:").await.unwrap();
    let alice = make_user(&pool, "alice", false).await;
    let bob = make_user(&pool, "bob", false).await;
    let mut public = manual_req("Shared", vec![]);
    public.visibility = Visibility::Public;
    let shelf = create_shelf(&pool, alice, &public).await.unwrap();
    set_favorite(&pool, bob, shelf.id).await.unwrap();
    let set_visibility = |visibility| omnibus_shared::UpdateShelfRequest {
        visibility: Some(visibility),
        ..Default::default()
    };

    update_shelf(&pool, shelf.id, &set_visibility(Visibility::Private))
        .await
        .unwrap();
    assert!(list_visible_shelves(&pool, bob, false)
        .await
        .unwrap()
        .is_empty());

    update_shelf(&pool, shelf.id, &set_visibility(Visibility::Public))
        .await
        .unwrap();
    let back = list_visible_shelves(&pool, bob, false).await.unwrap();
    assert_eq!(back.len(), 1);
    assert!(back[0].favorite);
}

/// The favorites migration's version.
const SHELF_FAVORITES_VERSION: i64 = 123;

/// Run every migration below `SHELF_FAVORITES_VERSION` (`below`) or that one
/// alone, on one connection so the in-memory database is shared.
async fn run_migrations(pool: &sqlx::SqlitePool, below: bool) {
    static MIGRATOR: sqlx::migrate::Migrator = sqlx::migrate!("./migrations");
    for m in MIGRATOR.iter().filter(|m| {
        if below {
            m.version < SHELF_FAVORITES_VERSION
        } else {
            m.version == SHELF_FAVORITES_VERSION
        }
    }) {
        sqlx::raw_sql(&m.sql).execute(pool).await.unwrap();
    }
}

#[tokio::test]
async fn migration_backfills_own_non_wishlist_shelves_as_favorites() {
    let pool = sqlx::sqlite::SqlitePoolOptions::new()
        .max_connections(1)
        .connect("sqlite::memory:")
        .await
        .unwrap();
    run_migrations(&pool, true).await;
    sqlx::raw_sql(
        "INSERT INTO users (id, username, password_hash) VALUES (1, 'ada', 'x'), (2, 'bo', 'x');
         INSERT INTO shelves (id, owner_user_id, kind, name, visibility) VALUES
             (1, 1, 'manual', 'Read', 'private'),
             (2, 1, 'smart', 'Empty', 'private'),
             (3, 1, 'wishlist', 'Wishlist', 'public'),
             (4, 2, 'manual', 'Bo shared', 'public');
         INSERT INTO shelf_books (shelf_id, book_uuid) VALUES (1, 'uuid-1');",
    )
    .execute(&pool)
    .await
    .unwrap();

    run_migrations(&pool, false).await;

    let ada: Vec<i64> = sqlx::query_scalar(
        "SELECT shelf_id FROM shelf_favorites WHERE user_id = 1 ORDER BY shelf_id",
    )
    .fetch_all(&pool)
    .await
    .unwrap();
    assert_eq!(ada, [1, 2]);
    // Bo owns shelf 4, so it is Bo's favorite; it never becomes Ada's.
    let bo: Vec<i64> = sqlx::query_scalar("SELECT shelf_id FROM shelf_favorites WHERE user_id = 2")
        .fetch_all(&pool)
        .await
        .unwrap();
    assert_eq!(bo, [4]);
}

#[tokio::test]
async fn a_user_created_after_the_migration_starts_with_no_favorites() {
    let pool = init_db("sqlite::memory:").await.unwrap();
    let user = crate::auth::create_user(&pool, "newcomer", "correct horse battery")
        .await
        .unwrap();

    let favorites: i64 =
        sqlx::query_scalar("SELECT COUNT(*) FROM shelf_favorites WHERE user_id = ?")
            .bind(user.id)
            .fetch_one(&pool)
            .await
            .unwrap();
    assert_eq!(favorites, 0);
}
