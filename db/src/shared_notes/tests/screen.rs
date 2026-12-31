//! The EPUB reader's screen: notes up to its end unlock for one answer, to the
//! character, and nothing about the reader's place is saved.

use omnibus_shared::ProgressFormat;

use super::*;
use crate::test_support::place_position;

/// A screen of the default file ending after `chars` characters of `chapter`.
fn ending(chapter: usize, chars: usize) -> Screen {
    Screen {
        through: format!("epubcfi(/6/{}!/4/2/1:{chars})", 2 * (chapter + 1)),
        file_id: None,
    }
}

/// The places of the notes `viewer` gets with `screen` showing, and the locked count.
async fn seen(f: &Fixture, viewer: Viewer, screen: Option<Screen>) -> (Vec<i64>, i64) {
    let notes = book_shared_notes_on_screen(&f.pool, viewer.user_id, &f.uuid, screen)
        .await
        .unwrap();
    let places = notes.notes.iter().map(|n| n.book_position_bp).collect();
    (places, notes.locked_count)
}

async fn epub_file(f: &Fixture) -> i64 {
    sqlx::query_scalar("SELECT id FROM book_files WHERE book_id = ?")
        .bind(f.book_id)
        .fetch_one(&f.pool)
        .await
        .unwrap()
}

#[tokio::test]
async fn book_shared_notes_on_screen_unlocks_to_the_screen_end_and_no_further() {
    let f = fixture().await;
    let author = reader(&f.pool, "author").await;
    let viewer = reader(&f.pool, "viewer").await;
    for bp in [1_000, 5_000, 6_000] {
        note_at(&f, author, "everyone", &[], bp).await;
    }
    place_position(&f.pool, viewer.user_id, &f.uuid, 20, 100).await;
    assert_eq!(seen(&f, viewer, None).await, (vec![1_000], 2));

    // 2,100 of 4,000 characters: 52.5% of the book.
    let screen = Some(ending(2, 100));
    assert_eq!(seen(&f, viewer, screen).await, (vec![1_000, 5_000], 1));

    // That answer only: nothing was saved, so the next one is where it was.
    assert_eq!(seen(&f, viewer, None).await, (vec![1_000], 2));
    let saved =
        crate::progress::get_progress(&f.pool, viewer.user_id, &f.uuid, ProgressFormat::Epub)
            .await
            .unwrap()
            .unwrap();
    assert_eq!(saved.progress_percent, Some(20));
}

#[tokio::test]
async fn book_shared_notes_on_screen_keeps_what_the_saved_place_already_unlocked() {
    let f = fixture().await;
    let author = reader(&f.pool, "author").await;
    let viewer = reader(&f.pool, "viewer").await;
    note_at(&f, author, "everyone", &[], 5_000).await;
    place_position(&f.pool, viewer.user_id, &f.uuid, 60, 100).await;
    // Flipped back to the first chapter.
    let screen = Some(ending(0, 100));
    assert_eq!(seen(&f, viewer, screen).await, (vec![5_000], 0));
}

#[tokio::test]
async fn book_shared_notes_on_screen_works_for_a_reader_with_no_saved_place() {
    let f = fixture().await;
    let author = reader(&f.pool, "author").await;
    let viewer = reader(&f.pool, "viewer").await;
    note_at(&f, author, "everyone", &[], 100).await;
    assert_eq!(seen(&f, viewer, None).await, (vec![], 1));
    let screen = Some(ending(0, 100));
    assert_eq!(seen(&f, viewer, screen).await, (vec![100], 0));
}

#[tokio::test]
async fn book_shared_notes_on_screen_settles_the_last_line_to_the_character() {
    // Thirty times the text, so a basis point is 12 characters and rounding alone
    // can't place a note at the foot of the screen.
    let f = fixture().await;
    let author = reader(&f.pool, "author").await;
    let viewer = reader(&f.pool, "viewer").await;
    sqlx::query("UPDATE epub_spine_stats SET visible_chars = 117000 WHERE spine_index = 3")
        .execute(&f.pool)
        .await
        .unwrap();
    // MARK2 ends 2,605 characters in; its stored place rounds up past that.
    let id = highlight(&f, author, &mark_cfi(&f, 2).await).await;
    let everyone = omnibus_shared::SetAudience {
        audience: omnibus_shared::NoteAudience::Everyone,
        club_ids: vec![],
    };
    set_audience(&f.pool, author.user_id, id, everyone)
        .await
        .unwrap();
    assert_eq!(stored(&f, id).await.2, Some(218));

    for (chars, unlocked) in [(604, 0), (605, 1), (606, 1)] {
        let (places, _) = seen(&f, viewer, Some(ending(2, chars))).await;
        assert_eq!(places.len(), unlocked, "a screen ending after {chars}");
    }
}

#[tokio::test]
async fn book_shared_notes_on_screen_takes_a_screen_ending_at_a_chapters_last_character() {
    let f = fixture().await;
    let author = reader(&f.pool, "author").await;
    let viewer = reader(&f.pool, "viewer").await;
    note_at(&f, author, "everyone", &[], 5_000).await;
    note_at(&f, author, "everyone", &[], 5_001).await;
    let screen = Some(ending(1, 1_000));
    assert_eq!(seen(&f, viewer, screen).await, (vec![5_000], 1));
}

#[tokio::test]
async fn book_shared_notes_on_screen_ignores_a_screen_it_cannot_place() {
    let f = fixture().await;
    let author = reader(&f.pool, "author").await;
    let viewer = reader(&f.pool, "viewer").await;
    note_at(&f, author, "everyone", &[], 100).await;
    let file_id = epub_file(&f).await;

    let in_the_file = Screen {
        file_id: Some(file_id),
        ..ending(3, 900)
    };
    assert_eq!(seen(&f, viewer, Some(in_the_file)).await, (vec![100], 0));

    let in_another_file = Screen {
        file_id: Some(file_id + 1),
        ..ending(3, 900)
    };
    let past_the_spine = ending(40, 0);
    let not_a_cfi = Screen {
        through: "pdf-page:3".into(),
        file_id: None,
    };
    for screen in [in_another_file, past_the_spine, not_a_cfi] {
        assert_eq!(seen(&f, viewer, Some(screen)).await, (vec![], 1));
    }
}

#[tokio::test]
async fn book_shared_notes_on_screen_never_shows_a_private_highlight() {
    let f = fixture().await;
    let author = reader(&f.pool, "author").await;
    let viewer = reader(&f.pool, "viewer").await;
    highlight(&f, author, &mark_cfi(&f, 0).await).await;
    assert_eq!(seen(&f, viewer, Some(ending(3, 1_000))).await, (vec![], 0));
}
