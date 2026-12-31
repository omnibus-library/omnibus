//! Unit tests for clubs, split by topic: the access resolver, the writes, the
//! invitations and the reads. The pool, reader and club fixtures they share
//! live here.

mod access;
mod books;
mod invitations;
mod progress;
mod read;
mod write;

use omnibus_shared::{Club, ClubVisibility, CreateClubRequest};
use sqlx::SqlitePool;

use super::*;
use crate::pool::init_db;
use crate::settings::set_clubs_enabled;
use crate::test_support::{seed_minimal_books, seed_user};
use crate::Viewer;

async fn pool() -> SqlitePool {
    init_db("sqlite::memory:").await.unwrap()
}

/// A non-admin reader.
async fn reader(pool: &SqlitePool, name: &str) -> Viewer {
    Viewer {
        user_id: seed_user(pool, name).await,
        is_admin: false,
    }
}

/// An admin reader.
async fn admin(pool: &SqlitePool, name: &str) -> Viewer {
    let v = reader(pool, name).await;
    sqlx::query("UPDATE users SET is_admin = 1 WHERE id = ?")
        .bind(v.user_id)
        .execute(pool)
        .await
        .unwrap();
    Viewer {
        is_admin: true,
        ..v
    }
}

async fn make_club(pool: &SqlitePool, owner: Viewer, visibility: ClubVisibility) -> Club {
    create_club(
        pool,
        owner,
        &CreateClubRequest {
            name: "Sunday Readers".into(),
            description: Some("One book a month".into()),
            visibility,
        },
    )
    .await
    .unwrap()
}

/// A club owned by `owner` with `member` already in it.
async fn club_with_member(
    pool: &SqlitePool,
    owner: Viewer,
    member: Viewer,
    visibility: ClubVisibility,
) -> i64 {
    let club = make_club(pool, owner, visibility).await;
    invite(pool, owner, club.summary.id, member.user_id)
        .await
        .unwrap();
    answer_invitation(pool, member, club.summary.id, true)
        .await
        .unwrap();
    club.summary.id
}

async fn turn_clubs_off(pool: &SqlitePool) {
    set_clubs_enabled(pool, false).await.unwrap();
}

/// Four books, `uuid-1`..`uuid-4`: the first with a file, the second only on a
/// wishlist, the third only as a physical copy, the fourth with no record left.
async fn seed_library(pool: &SqlitePool, wisher: Viewer) {
    seed_minimal_books(pool, 4).await;
    sqlx::query(
        "DELETE FROM book_files WHERE book_id IN
            (SELECT id FROM books WHERE uuid IN ('uuid-2', 'uuid-3', 'uuid-4'))",
    )
    .execute(pool)
    .await
    .unwrap();
    sqlx::query(
        "INSERT INTO wishlist_entries (user_id, book_uuid, source) VALUES (?, 'uuid-2', 'manual')",
    )
    .bind(wisher.user_id)
    .execute(pool)
    .await
    .unwrap();
    sqlx::query("INSERT INTO physical_copies (book_uuid) VALUES ('uuid-3')")
        .execute(pool)
        .await
        .unwrap();
}
