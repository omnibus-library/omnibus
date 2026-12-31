//! The gate: the exact boundary, an unknown place, a finished book, the
//! author's own notes, membership, a departed author, and the switch.

use omnibus_shared::{ProgressFormat, ProgressUpdate, ReadStatus};

use super::*;
use crate::test_support::{mark_status, place_position};

#[tokio::test]
async fn book_shared_notes_unlocks_at_the_boundary_and_counts_the_rest() {
    let f = fixture().await;
    let author = reader(&f.pool, "author").await;
    let viewer = reader(&f.pool, "viewer").await;
    note_at(&f, author, "everyone", &[], 4500).await;
    note_at(&f, author, "everyone", &[], 4501).await;
    place_position(&f.pool, viewer.user_id, &f.uuid, 45, 100).await;
    let seen = book_shared_notes(&f.pool, viewer.user_id, &f.uuid)
        .await
        .unwrap();
    assert_eq!(seen.notes.len(), 1);
    assert_eq!(seen.notes[0].book_position_bp, 4500);
    assert_eq!(seen.locked_count, 1);
}

/// Save `viewer`'s epub place at `bp`, the way a position the server measured is saved.
async fn place_at_bp(f: &Fixture, viewer: Viewer, bp: i64, at: i64) {
    let update = ProgressUpdate {
        book_uuid: f.uuid.clone(),
        format: ProgressFormat::Epub,
        epub_cfi: Some("epubcfi(/6/4!/4/2/1:0)".into()),
        audio_position_seconds: None,
        progress_percent: Some(bp / 100),
        kobo_location: None,
        book_file_id: None,
        client_updated_at: Some(at),
        read_client_id: None,
    };
    crate::progress::upsert_progress_at(&f.pool, viewer.user_id, &update, Some(bp))
        .await
        .unwrap();
}

/// How many of the book's notes `viewer` sees, and how many stay locked.
async fn seen_and_locked(f: &Fixture, viewer: Viewer) -> (usize, i64) {
    let seen = book_shared_notes(&f.pool, viewer.user_id, &f.uuid)
        .await
        .unwrap();
    (seen.notes.len(), seen.locked_count)
}

#[tokio::test]
async fn book_shared_notes_unlocks_within_a_percent_and_locks_again_on_going_back() {
    let f = fixture().await;
    let author = reader(&f.pool, "author").await;
    let viewer = reader(&f.pool, "viewer").await;
    note_at(&f, author, "everyone", &[], 4531).await;

    place_at_bp(&f, viewer, 4529, 100).await;
    assert_eq!(seen_and_locked(&f, viewer).await, (0, 1));

    place_at_bp(&f, viewer, 4534, 200).await;
    assert_eq!(seen_and_locked(&f, viewer).await, (1, 0));

    place_at_bp(&f, viewer, 3000, 300).await;
    assert_eq!(seen_and_locked(&f, viewer).await, (0, 1));
}

#[tokio::test]
async fn book_shared_notes_takes_a_whole_percent_place_no_further_than_it_says() {
    let f = fixture().await;
    let author = reader(&f.pool, "author").await;
    let viewer = reader(&f.pool, "viewer").await;
    note_at(&f, author, "everyone", &[], 4500).await;
    note_at(&f, author, "everyone", &[], 4531).await;
    // A Kobo at 45%: no finer place is stored.
    place_position(&f.pool, viewer.user_id, &f.uuid, 45, 100).await;
    assert_eq!(seen_and_locked(&f, viewer).await, (1, 1));
}

#[tokio::test]
async fn book_shared_notes_measures_a_listening_place_within_a_percent() {
    let f = fixture().await;
    let author = reader(&f.pool, "author").await;
    let viewer = reader(&f.pool, "viewer").await;
    let file_id: i64 = sqlx::query_scalar(
        "INSERT INTO book_files (book_id, format, filename, size_bytes, mtime_epoch)
         VALUES (?, 'M4B', 'book', 1, 0) RETURNING id",
    )
    .bind(f.book_id)
    .fetch_one(&f.pool)
    .await
    .unwrap();
    sqlx::query(
        "INSERT INTO book_file_parts (book_file_id, ordinal, filename, size_bytes, mtime_epoch, duration_seconds)
         VALUES (?, 0, 'b.m4b', 1, 1, 10000.0)",
    )
    .bind(file_id)
    .execute(&f.pool)
    .await
    .unwrap();
    note_at(&f, author, "everyone", &[], 4531).await;
    let listen = |seconds: f64, at: i64| ProgressUpdate {
        book_uuid: f.uuid.clone(),
        format: ProgressFormat::Audio,
        epub_cfi: None,
        audio_position_seconds: Some(seconds),
        progress_percent: None,
        kobo_location: None,
        book_file_id: Some(file_id),
        client_updated_at: Some(at),
        read_client_id: None,
    };

    crate::progress::upsert_progress(&f.pool, viewer.user_id, &listen(4_530.9, 100))
        .await
        .unwrap();
    assert_eq!(seen_and_locked(&f, viewer).await, (0, 1));

    crate::progress::upsert_progress(&f.pool, viewer.user_id, &listen(4_531.0, 200))
        .await
        .unwrap();
    assert_eq!(seen_and_locked(&f, viewer).await, (1, 0));

    // The furthest format wins, whichever it is.
    place_at_bp(&f, viewer, 100, 300).await;
    assert_eq!(seen_and_locked(&f, viewer).await, (1, 0));
}

#[tokio::test]
async fn book_shared_notes_gives_each_note_its_range_for_book_order() {
    let f = fixture().await;
    let author = reader(&f.pool, "author").await;
    let viewer = reader(&f.pool, "viewer").await;
    note_at(&f, author, "everyone", &[], 4500).await;
    mark_status(&f.pool, viewer.user_id, &f.uuid, ReadStatus::Finished).await;
    let seen = book_shared_notes(&f.pool, viewer.user_id, &f.uuid)
        .await
        .unwrap();
    assert_eq!(
        seen.notes[0].epub_cfi_range.as_deref(),
        Some("epubcfi(/6/2!/4/2,/1:0,/1:4)")
    );
}

#[tokio::test]
async fn book_shared_notes_shows_nothing_without_a_known_place() {
    let f = fixture().await;
    let author = reader(&f.pool, "author").await;
    let viewer = reader(&f.pool, "viewer").await;
    note_at(&f, author, "everyone", &[], 0).await;
    let seen = book_shared_notes(&f.pool, viewer.user_id, &f.uuid)
        .await
        .unwrap();
    assert!(seen.notes.is_empty());
    assert_eq!(seen.locked_count, 1);
}

#[tokio::test]
async fn book_shared_notes_shows_everything_once_the_book_is_marked_read() {
    let f = fixture().await;
    let author = reader(&f.pool, "author").await;
    let viewer = reader(&f.pool, "viewer").await;
    note_at(&f, author, "everyone", &[], 10_000).await;
    mark_status(&f.pool, viewer.user_id, &f.uuid, ReadStatus::Finished).await;
    let seen = book_shared_notes(&f.pool, viewer.user_id, &f.uuid)
        .await
        .unwrap();
    assert_eq!(seen.notes.len(), 1);
}

#[tokio::test]
async fn book_shared_notes_leaves_out_the_viewers_own_and_private_notes() {
    let f = fixture().await;
    let author = reader(&f.pool, "author").await;
    let viewer = reader(&f.pool, "viewer").await;
    note_at(&f, viewer, "everyone", &[], 0).await;
    sqlx::query("INSERT INTO annotations (user_id, book_uuid, epub_cfi_range) VALUES (?, ?, 'x')")
        .bind(author.user_id)
        .bind(&f.uuid)
        .execute(&f.pool)
        .await
        .unwrap();
    mark_status(&f.pool, viewer.user_id, &f.uuid, ReadStatus::Finished).await;
    let seen = book_shared_notes(&f.pool, viewer.user_id, &f.uuid)
        .await
        .unwrap();
    assert!(seen.notes.is_empty());
    assert_eq!(seen.locked_count, 0);
}

#[tokio::test]
async fn book_shared_notes_shows_a_clubs_notes_only_to_its_members() {
    let f = fixture().await;
    let owner = reader(&f.pool, "owner").await;
    let member = reader(&f.pool, "member").await;
    let outsider = reader(&f.pool, "outsider").await;
    let id_club = club_reading(&f, owner, &[member]).await;
    note_at(&f, owner, "club", &[id_club], 100).await;
    note_at(&f, owner, "everyone", &[], 200).await;
    for v in [member, outsider] {
        mark_status(&f.pool, v.user_id, &f.uuid, ReadStatus::Finished).await;
    }
    let member_sees = book_shared_notes(&f.pool, member.user_id, &f.uuid)
        .await
        .unwrap();
    assert_eq!(member_sees.notes.len(), 2);
    assert_eq!(member_sees.notes[0].clubs[0].id, id_club);
    let outsider_sees = book_shared_notes(&f.pool, outsider.user_id, &f.uuid)
        .await
        .unwrap();
    assert_eq!(outsider_sees.notes.len(), 1);
    assert_eq!(outsider_sees.locked_count, 0);
}

#[tokio::test]
async fn book_shared_notes_hides_a_clubs_notes_from_a_removed_member() {
    let f = fixture().await;
    let owner = reader(&f.pool, "owner").await;
    let member = reader(&f.pool, "member").await;
    let id_club = club_reading(&f, owner, &[member]).await;
    note_at(&f, owner, "club", &[id_club], 100).await;
    mark_status(&f.pool, member.user_id, &f.uuid, ReadStatus::Finished).await;
    crate::clubs::remove_member(&f.pool, owner, id_club, member.user_id)
        .await
        .unwrap();
    let seen = book_shared_notes(&f.pool, member.user_id, &f.uuid)
        .await
        .unwrap();
    assert!(seen.notes.is_empty());
}

#[tokio::test]
async fn club_shared_notes_keeps_a_departed_authors_notes() {
    let f = fixture().await;
    let owner = reader(&f.pool, "owner").await;
    let author = reader(&f.pool, "author").await;
    let id_club = club_reading(&f, owner, &[author]).await;
    note_at(&f, author, "club", &[id_club], 100).await;
    crate::clubs::leave_club(&f.pool, author, id_club)
        .await
        .unwrap();
    mark_status(&f.pool, owner.user_id, &f.uuid, ReadStatus::Finished).await;
    let seen = club_shared_notes(&f.pool, owner, id_club).await.unwrap();
    assert_eq!(seen.notes.len(), 1);
    assert_eq!(seen.notes[0].author.name, "author");
}

#[tokio::test]
async fn club_shared_notes_leaves_out_notes_shared_with_everyone() {
    let f = fixture().await;
    let owner = reader(&f.pool, "owner").await;
    let member = reader(&f.pool, "member").await;
    let id_club = club_reading(&f, owner, &[member]).await;
    note_at(&f, member, "everyone", &[], 100).await;
    mark_status(&f.pool, owner.user_id, &f.uuid, ReadStatus::Finished).await;
    let seen = club_shared_notes(&f.pool, owner, id_club).await.unwrap();
    assert!(seen.notes.is_empty());
    assert_eq!(seen.locked_count, 0);
}

#[tokio::test]
async fn club_shared_notes_is_forbidden_to_an_invitee() {
    let f = fixture().await;
    let owner = reader(&f.pool, "owner").await;
    let guest = reader(&f.pool, "guest").await;
    let id_club = club_reading(&f, owner, &[]).await;
    crate::clubs::invite(&f.pool, owner, id_club, guest.user_id)
        .await
        .unwrap();
    assert!(matches!(
        club_shared_notes(&f.pool, guest, id_club).await,
        Err(SharedNoteError::Forbidden)
    ));
}

#[tokio::test]
async fn turning_clubs_off_hides_club_notes_but_not_notes_for_everyone() {
    let f = fixture().await;
    let owner = reader(&f.pool, "owner").await;
    let member = reader(&f.pool, "member").await;
    let id_club = club_reading(&f, owner, &[member]).await;
    note_at(&f, owner, "club", &[id_club], 100).await;
    note_at(&f, owner, "everyone", &[], 200).await;
    mark_status(&f.pool, member.user_id, &f.uuid, ReadStatus::Finished).await;
    crate::settings::set_clubs_enabled(&f.pool, false)
        .await
        .unwrap();
    let seen = book_shared_notes(&f.pool, member.user_id, &f.uuid)
        .await
        .unwrap();
    assert_eq!(seen.notes.len(), 1);
    assert_eq!(seen.notes[0].book_position_bp, 200);
    assert!(matches!(
        club_shared_notes(&f.pool, member, id_club).await,
        Err(SharedNoteError::Disabled)
    ));
}

#[tokio::test]
async fn book_shared_notes_answers_not_found_for_an_unknown_book() {
    let f = fixture().await;
    let viewer = reader(&f.pool, "viewer").await;
    assert!(matches!(
        book_shared_notes(&f.pool, viewer.user_id, "nope").await,
        Err(SharedNoteError::NotFound("book"))
    ));
}

#[tokio::test]
async fn a_note_shared_before_the_structure_exists_is_placed_once_it_does() {
    let f = fixture().await;
    let author = reader(&f.pool, "author").await;
    let viewer = reader(&f.pool, "viewer").await;
    let id = highlight(&f, author, &mark_cfi(&f, 2).await).await;
    let stats = take_spine_stats(&f).await;
    let everyone = omnibus_shared::SetAudience {
        audience: omnibus_shared::NoteAudience::Everyone,
        club_ids: vec![],
    };
    set_audience(&f.pool, author.user_id, id, everyone)
        .await
        .unwrap();
    assert_eq!(stored(&f, id).await.2, None);

    // Unplaced, it stays locked for a reader part-way through.
    place_position(&f.pool, viewer.user_id, &f.uuid, 70, 100).await;
    let early = book_shared_notes(&f.pool, viewer.user_id, &f.uuid)
        .await
        .unwrap();
    assert_eq!((early.notes.len(), early.locked_count), (0, 1));

    // Once the stats exist, the next read places it and the reader is past it.
    restore_spine_stats(&f, stats).await;
    let later = book_shared_notes(&f.pool, viewer.user_id, &f.uuid)
        .await
        .unwrap();
    assert_eq!(later.notes.len(), 1);
    assert_eq!(stored(&f, id).await.2, Some(6513));
}

#[tokio::test]
async fn an_unplaced_note_shows_to_a_reader_who_finished_the_book() {
    let f = fixture().await;
    let author = reader(&f.pool, "author").await;
    let viewer = reader(&f.pool, "viewer").await;
    let id = highlight(&f, author, &mark_cfi(&f, 2).await).await;
    take_spine_stats(&f).await;
    let everyone = omnibus_shared::SetAudience {
        audience: omnibus_shared::NoteAudience::Everyone,
        club_ids: vec![],
    };
    set_audience(&f.pool, author.user_id, id, everyone)
        .await
        .unwrap();
    mark_status(&f.pool, viewer.user_id, &f.uuid, ReadStatus::Finished).await;
    let seen = book_shared_notes(&f.pool, viewer.user_id, &f.uuid)
        .await
        .unwrap();
    assert_eq!(seen.notes.len(), 1);
}

#[tokio::test]
async fn viewer_reach_stays_whole_book_while_rereading() {
    let f = fixture().await;
    let author = reader(&f.pool, "author").await;
    let viewer = reader(&f.pool, "viewer").await;
    let id = highlight(&f, author, &mark_cfi(&f, 2).await).await;
    take_spine_stats(&f).await;
    let everyone = omnibus_shared::SetAudience {
        audience: omnibus_shared::NoteAudience::Everyone,
        club_ids: vec![],
    };
    set_audience(&f.pool, author.user_id, id, everyone)
        .await
        .unwrap();
    mark_status(&f.pool, viewer.user_id, &f.uuid, ReadStatus::Finished).await;

    // Picking Reading on a finished book starts a reread; notes stay unlocked.
    mark_status(&f.pool, viewer.user_id, &f.uuid, ReadStatus::Reading).await;

    let seen = book_shared_notes(&f.pool, viewer.user_id, &f.uuid)
        .await
        .unwrap();
    assert_eq!(seen.notes.len(), 1);
}
