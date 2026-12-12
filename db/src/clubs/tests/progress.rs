//! Members' progress on the current book: the furthest format wins, no
//! position is "not tracked", finished comes from the read status, household
//! sharing is bypassed, and only club members see it.

use omnibus_shared::{ClubReadingState, ClubVisibility, ReadStatus};

use super::*;
use crate::test_support::{mark_status, place_position};

/// A club reading `uuid-1` with `owner` and `member` in it.
async fn reading_club(pool: &SqlitePool, owner: Viewer, member: Viewer) -> i64 {
    seed_library(pool, owner).await;
    let id = club_with_member(pool, owner, member, ClubVisibility::Private).await;
    start_book(pool, owner, id, "uuid-1").await.unwrap();
    id
}

fn progress_of(club: &Club, user_id: i64) -> omnibus_shared::ClubMemberProgress {
    *club
        .summary
        .progress
        .iter()
        .find(|p| p.user_id == user_id)
        .unwrap()
}

#[tokio::test]
async fn member_progress_takes_the_audiobook_when_it_is_further_than_the_ebook() {
    let pool = pool().await;
    let owner = reader(&pool, "owner").await;
    let member = reader(&pool, "member").await;
    let id = reading_club(&pool, owner, member).await;
    let file_id: i64 = sqlx::query_scalar(
        "INSERT INTO book_files (book_id, format, filename, size_bytes, mtime_epoch)
         SELECT id, 'M4B', 'b.m4b', 1, 1 FROM books WHERE uuid = 'uuid-1' RETURNING id",
    )
    .fetch_one(&pool)
    .await
    .unwrap();
    sqlx::query(
        "INSERT INTO book_file_parts (book_file_id, ordinal, filename, size_bytes, mtime_epoch, duration_seconds)
         VALUES (?, 0, 'b.m4b', 1, 1, 1000.0)",
    )
    .bind(file_id)
    .execute(&pool)
    .await
    .unwrap();
    place_position(&pool, member.user_id, "uuid-1", 25, 100).await;
    sqlx::query(
        "INSERT INTO reading_progress (user_id, book_uuid, format, audio_position_seconds)
         VALUES (?, 'uuid-1', 'audio', 400.0)",
    )
    .bind(member.user_id)
    .execute(&pool)
    .await
    .unwrap();
    let club = get_club(&pool, owner, id).await.unwrap();
    let p = progress_of(&club, member.user_id);
    assert_eq!(p.state, ClubReadingState::Reading);
    assert_eq!(p.percent, Some(40));
    assert!(p.last_read_at.is_some());
}

#[tokio::test]
async fn member_progress_is_not_tracked_without_a_position() {
    let pool = pool().await;
    let owner = reader(&pool, "owner").await;
    let member = reader(&pool, "member").await;
    let id = reading_club(&pool, owner, member).await;
    let club = get_club(&pool, owner, id).await.unwrap();
    let p = progress_of(&club, member.user_id);
    assert_eq!(p.state, ClubReadingState::NotTracked);
    assert_eq!(p.percent, None);
    assert_eq!(p.last_read_at, None);
}

#[tokio::test]
async fn member_progress_says_finished_once_the_book_is_marked_read() {
    let pool = pool().await;
    let owner = reader(&pool, "owner").await;
    let member = reader(&pool, "member").await;
    let id = reading_club(&pool, owner, member).await;
    mark_status(&pool, member.user_id, "uuid-1", ReadStatus::Finished).await;
    let club = get_club(&pool, owner, id).await.unwrap();
    assert_eq!(
        progress_of(&club, member.user_id).state,
        ClubReadingState::Finished
    );
}

#[tokio::test]
async fn member_progress_keeps_finished_while_the_member_rereads() {
    let pool = pool().await;
    let owner = reader(&pool, "owner").await;
    let member = reader(&pool, "member").await;
    let id = reading_club(&pool, owner, member).await;
    mark_status(&pool, member.user_id, "uuid-1", ReadStatus::Finished).await;
    mark_status(&pool, member.user_id, "uuid-1", ReadStatus::Reading).await;
    let club = get_club(&pool, owner, id).await.unwrap();
    assert_eq!(
        progress_of(&club, member.user_id).state,
        ClubReadingState::Finished
    );
}

#[tokio::test]
async fn member_progress_shows_even_when_household_sharing_is_off() {
    let pool = pool().await;
    let owner = reader(&pool, "owner").await;
    let member = reader(&pool, "member").await;
    let id = reading_club(&pool, owner, member).await;
    sqlx::query("UPDATE users SET share_stats = 0 WHERE id = ?")
        .bind(member.user_id)
        .execute(&pool)
        .await
        .unwrap();
    place_position(&pool, member.user_id, "uuid-1", 62, 100).await;
    // Their position in another book stays out of it.
    place_position(&pool, member.user_id, "uuid-2", 90, 100).await;
    let club = get_club(&pool, owner, id).await.unwrap();
    assert_eq!(progress_of(&club, member.user_id).percent, Some(62));
    assert_eq!(club.summary.progress.len(), 2);
}

#[tokio::test]
async fn member_progress_is_withheld_from_an_invitee_and_an_admin_outside_the_club() {
    let pool = pool().await;
    let owner = reader(&pool, "owner").await;
    let member = reader(&pool, "member").await;
    let guest = reader(&pool, "guest").await;
    let boss = admin(&pool, "boss").await;
    let id = reading_club(&pool, owner, member).await;
    invite(&pool, owner, id, guest.user_id).await.unwrap();
    for viewer in [guest, boss] {
        let club = get_club(&pool, viewer, id).await.unwrap();
        assert!(club.summary.current_book.is_some());
        assert!(club.summary.progress.is_empty());
    }
    let invitation = &my_invitations(&pool, guest).await.unwrap()[0];
    assert!(invitation.club.current_book.is_some());
}

#[tokio::test]
async fn list_my_clubs_carries_each_clubs_progress() {
    let pool = pool().await;
    let owner = reader(&pool, "owner").await;
    let member = reader(&pool, "member").await;
    reading_club(&pool, owner, member).await;
    place_position(&pool, owner.user_id, "uuid-1", 10, 100).await;
    let mine = list_my_clubs(&pool, member).await.unwrap();
    assert_eq!(mine[0].progress.len(), 2);
}
