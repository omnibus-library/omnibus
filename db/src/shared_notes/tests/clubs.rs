//! Notes shared with several clubs at once: who sees them, which club names
//! each viewer is shown, switching to everyone or private, deleting one club of
//! several, a note staying with a club its author left, bulk sharing, and one
//! bad club refusing the lot.

use omnibus_shared::{NoteAudience, ReadStatus, SetAudience};

use super::*;
use crate::test_support::mark_status;

/// Two clubs reading the fixture book: `a` ("Beta") and `b` ("Alpha"), so
/// name order and id order disagree. The owner and the author are in both;
/// `only_a` and `only_b` in one each; `outsider` in neither. Every reader but
/// the author has finished the book, so every note shared with them unlocks.
struct TwoClubs {
    f: Fixture,
    owner: Viewer,
    author: Viewer,
    only_a: Viewer,
    only_b: Viewer,
    outsider: Viewer,
    a: i64,
    b: i64,
}

async fn two_clubs() -> TwoClubs {
    let f = fixture().await;
    let owner = reader(&f.pool, "owner").await;
    let author = reader(&f.pool, "author").await;
    let only_a = reader(&f.pool, "only_a").await;
    let only_b = reader(&f.pool, "only_b").await;
    let outsider = reader(&f.pool, "outsider").await;
    let a = named_club_reading(&f, "Beta", owner, &[author, only_a]).await;
    let b = named_club_reading(&f, "Alpha", owner, &[author, only_b]).await;
    for v in [owner, only_a, only_b, outsider] {
        mark_status(&f.pool, v.user_id, &f.uuid, ReadStatus::Finished).await;
    }
    TwoClubs {
        f,
        owner,
        author,
        only_a,
        only_b,
        outsider,
        a,
        b,
    }
}

fn clubs(ids: &[i64]) -> SetAudience {
    SetAudience {
        audience: NoteAudience::Club,
        club_ids: ids.to_vec(),
    }
}

fn plain(audience: NoteAudience) -> SetAudience {
    SetAudience {
        audience,
        club_ids: vec![],
    }
}

/// A highlight of the author's shared with both clubs.
async fn shared_with_both(t: &TwoClubs) -> i64 {
    let id = highlight(&t.f, t.author, &mark_cfi(&t.f, 1).await).await;
    set_audience(&t.f.pool, t.author.user_id, id, clubs(&[t.b, t.a, t.b]))
        .await
        .unwrap();
    id
}

async fn seen_by(t: &TwoClubs, viewer: Viewer) -> omnibus_shared::SharedNotes {
    book_shared_notes(&t.f.pool, viewer.user_id, &t.f.uuid)
        .await
        .unwrap()
}

#[tokio::test]
async fn set_audience_shares_with_two_clubs_and_the_author_sees_both_by_name() {
    let t = two_clubs().await;
    let id = shared_with_both(&t).await;
    let (audience, links, bp, _) = stored(&t.f, id).await;
    assert_eq!(
        (audience.as_str(), links, bp),
        ("club", vec![t.a, t.b], Some(4013))
    );
    let mine = crate::annotations::get_highlight_by_id(&t.f.pool, t.author.user_id, id)
        .await
        .unwrap();
    let names: Vec<&str> = mine.clubs.iter().map(|c| c.name.as_str()).collect();
    assert_eq!(names, ["Alpha", "Beta"]);
}

#[tokio::test]
async fn book_shared_notes_shows_a_two_club_note_to_a_member_of_either_and_no_one_else() {
    let t = two_clubs().await;
    shared_with_both(&t).await;
    assert_eq!(seen_by(&t, t.only_a).await.notes.len(), 1);
    assert_eq!(seen_by(&t, t.only_b).await.notes.len(), 1);
    let outsider = seen_by(&t, t.outsider).await;
    assert_eq!((outsider.notes.len(), outsider.locked_count), (0, 0));
}

#[tokio::test]
async fn book_shared_notes_names_only_the_clubs_the_viewer_is_in() {
    let t = two_clubs().await;
    shared_with_both(&t).await;
    let only_b = seen_by(&t, t.only_b).await;
    let ids: Vec<i64> = only_b.notes[0].clubs.iter().map(|c| c.id).collect();
    assert_eq!(ids, [t.b]);
    let both = seen_by(&t, t.owner).await;
    let names: Vec<&str> = both.notes[0]
        .clubs
        .iter()
        .map(|c| c.name.as_str())
        .collect();
    assert_eq!(names, ["Alpha", "Beta"]);
}

#[tokio::test]
async fn club_shared_notes_includes_a_two_club_note_in_each_club_naming_only_the_viewers() {
    let t = two_clubs().await;
    shared_with_both(&t).await;
    let in_a = club_shared_notes(&t.f.pool, t.only_a, t.a).await.unwrap();
    assert_eq!(in_a.notes.len(), 1);
    assert_eq!(in_a.notes[0].clubs.len(), 1);
    assert_eq!(in_a.notes[0].clubs[0].id, t.a);
    let in_b = club_shared_notes(&t.f.pool, t.only_b, t.b).await.unwrap();
    assert_eq!(in_b.notes.len(), 1);
}

#[tokio::test]
async fn set_audience_to_everyone_or_private_clears_the_club_links() {
    let t = two_clubs().await;
    let id = shared_with_both(&t).await;
    set_audience(
        &t.f.pool,
        t.author.user_id,
        id,
        plain(NoteAudience::Everyone),
    )
    .await
    .unwrap();
    let (audience, links, _, _) = stored(&t.f, id).await;
    assert_eq!((audience.as_str(), links), ("everyone", vec![]));
    assert!(seen_by(&t, t.outsider).await.notes[0].clubs.is_empty());

    // Everyone drops any clubs sent with it, rather than mixing the two.
    let everyone_and_a = SetAudience {
        audience: NoteAudience::Everyone,
        club_ids: vec![t.a],
    };
    set_audience(&t.f.pool, t.author.user_id, id, everyone_and_a)
        .await
        .unwrap();
    assert!(stored(&t.f, id).await.1.is_empty());

    set_audience(&t.f.pool, t.author.user_id, id, clubs(&[t.a, t.b]))
        .await
        .unwrap();
    set_audience(
        &t.f.pool,
        t.author.user_id,
        id,
        plain(NoteAudience::Private),
    )
    .await
    .unwrap();
    let (audience, links, bp, _) = stored(&t.f, id).await;
    assert_eq!((audience.as_str(), links, bp), ("private", vec![], None));
}

#[tokio::test]
async fn deleting_one_of_two_clubs_keeps_the_note_shared_with_the_other() {
    let t = two_clubs().await;
    let id = shared_with_both(&t).await;
    crate::clubs::delete_club(&t.f.pool, t.owner, t.a)
        .await
        .unwrap();
    let (audience, links, bp, _) = stored(&t.f, id).await;
    assert_eq!(
        (audience.as_str(), links, bp),
        ("club", vec![t.b], Some(4013))
    );
    assert_eq!(seen_by(&t, t.only_b).await.notes.len(), 1);

    crate::clubs::delete_club(&t.f.pool, t.owner, t.b)
        .await
        .unwrap();
    let (audience, links, bp, _) = stored(&t.f, id).await;
    assert_eq!((audience.as_str(), links, bp), ("private", vec![], None));
}

#[tokio::test]
async fn leaving_a_club_keeps_the_authors_note_shared_with_it() {
    let t = two_clubs().await;
    let id = shared_with_both(&t).await;
    crate::clubs::leave_club(&t.f.pool, t.author, t.a)
        .await
        .unwrap();
    let (audience, links, bp, _) = stored(&t.f, id).await;
    assert_eq!(
        (audience.as_str(), links, bp),
        ("club", vec![t.a, t.b], Some(4013))
    );
    assert_eq!(seen_by(&t, t.only_a).await.notes.len(), 1);
    let in_a = club_shared_notes(&t.f.pool, t.only_a, t.a).await.unwrap();
    assert_eq!(in_a.notes[0].author.name, "author");
    assert_eq!(seen_by(&t, t.only_b).await.notes.len(), 1);
}

#[tokio::test]
async fn a_removed_member_no_longer_sees_that_clubs_notes_but_their_own_stay() {
    let t = two_clubs().await;
    mark_status(&t.f.pool, t.author.user_id, &t.f.uuid, ReadStatus::Finished).await;
    let own = shared_with_both(&t).await;
    let clubmates = highlight(&t.f, t.only_a, &mark_cfi(&t.f, 2).await).await;
    set_audience(&t.f.pool, t.only_a.user_id, clubmates, clubs(&[t.a]))
        .await
        .unwrap();
    assert_eq!(seen_by(&t, t.author).await.notes.len(), 1);
    crate::clubs::remove_member(&t.f.pool, t.owner, t.a, t.author.user_id)
        .await
        .unwrap();
    let seen = seen_by(&t, t.author).await;
    assert_eq!((seen.notes.len(), seen.locked_count), (0, 0));
    assert_eq!(stored(&t.f, own).await.1, vec![t.a, t.b]);
    assert_eq!(seen_by(&t, t.only_a).await.notes.len(), 1);
}

#[tokio::test]
async fn set_audience_keeps_a_club_the_author_left_when_the_note_is_already_shared_with_it() {
    let t = two_clubs().await;
    let id = shared_with_both(&t).await;
    crate::clubs::leave_club(&t.f.pool, t.author, t.a)
        .await
        .unwrap();
    set_audience(&t.f.pool, t.author.user_id, id, clubs(&[t.a, t.b]))
        .await
        .unwrap();
    assert_eq!(stored(&t.f, id).await.1, vec![t.a, t.b]);
    set_audience(&t.f.pool, t.author.user_id, id, clubs(&[t.b]))
        .await
        .unwrap();
    assert_eq!(stored(&t.f, id).await.1, vec![t.b]);
}

#[tokio::test]
async fn set_audience_refuses_a_club_the_author_left_that_the_note_was_never_shared_with() {
    let t = two_clubs().await;
    let shared = shared_with_both(&t).await;
    let fresh = highlight(&t.f, t.author, &mark_cfi(&t.f, 0).await).await;
    crate::clubs::leave_club(&t.f.pool, t.author, t.a)
        .await
        .unwrap();
    assert!(matches!(
        set_audience(&t.f.pool, t.author.user_id, fresh, clubs(&[t.a, t.b])).await,
        Err(SharedNoteError::Invalid(_))
    ));
    assert!(matches!(
        set_audience_bulk(&t.f.pool, t.author.user_id, &[shared, fresh], clubs(&[t.a])).await,
        Err(SharedNoteError::Invalid(_))
    ));
    assert_eq!(stored(&t.f, fresh).await.0, "private");
    assert_eq!(stored(&t.f, shared).await.1, vec![t.a, t.b]);
}

#[tokio::test]
async fn set_audience_bulk_shares_several_highlights_with_two_clubs() {
    let t = two_clubs().await;
    let first = highlight(&t.f, t.author, &mark_cfi(&t.f, 0).await).await;
    let second = highlight(&t.f, t.author, &mark_cfi(&t.f, 3).await).await;
    set_audience_bulk(
        &t.f.pool,
        t.author.user_id,
        &[first, second],
        clubs(&[t.a, t.b]),
    )
    .await
    .unwrap();
    for id in [first, second] {
        assert_eq!(stored(&t.f, id).await.1, vec![t.a, t.b]);
    }
    assert_eq!(seen_by(&t, t.only_a).await.notes.len(), 2);
}

#[tokio::test]
async fn set_audience_refuses_the_whole_request_when_one_club_never_had_the_book() {
    let t = two_clubs().await;
    let stray = crate::clubs::create_club(
        &t.f.pool,
        t.author,
        &CreateClubRequest {
            name: "Stray".into(),
            description: None,
            visibility: ClubVisibility::Open,
        },
    )
    .await
    .unwrap()
    .summary
    .id;
    let id = shared_with_both(&t).await;
    let other = highlight(&t.f, t.author, &mark_cfi(&t.f, 0).await).await;
    assert!(matches!(
        set_audience(&t.f.pool, t.author.user_id, id, clubs(&[t.a, stray])).await,
        Err(SharedNoteError::Invalid(_))
    ));
    assert_eq!(stored(&t.f, id).await.1, vec![t.a, t.b]);
    assert!(matches!(
        set_audience_bulk(
            &t.f.pool,
            t.author.user_id,
            &[id, other],
            clubs(&[t.b, stray])
        )
        .await,
        Err(SharedNoteError::Invalid(_))
    ));
    assert_eq!(stored(&t.f, other).await.0, "private");
}

#[tokio::test]
async fn set_audience_refuses_a_club_audience_with_no_clubs() {
    let t = two_clubs().await;
    let id = highlight(&t.f, t.author, &mark_cfi(&t.f, 0).await).await;
    assert!(matches!(
        set_audience(&t.f.pool, t.author.user_id, id, clubs(&[])).await,
        Err(SharedNoteError::Invalid(_))
    ));
}

#[tokio::test]
async fn apply_create_audience_drops_a_club_the_author_left_and_shares_with_the_rest() {
    let t = two_clubs().await;
    let id = highlight(&t.f, t.author, &mark_cfi(&t.f, 0).await).await;
    crate::clubs::leave_club(&t.f.pool, t.author, t.a)
        .await
        .unwrap();
    apply_create_audience(&t.f.pool, t.author.user_id, id, clubs(&[t.a, t.b]))
        .await
        .unwrap();
    let (audience, links, _, _) = stored(&t.f, id).await;
    assert_eq!((audience.as_str(), links), ("club", vec![t.b]));
}

#[tokio::test]
async fn deleting_a_shared_highlight_deletes_its_club_links() {
    let t = two_clubs().await;
    let id = shared_with_both(&t).await;
    sqlx::query("DELETE FROM annotations WHERE id = ?")
        .bind(id)
        .execute(&t.f.pool)
        .await
        .unwrap();
    let left: i64 = sqlx::query_scalar("SELECT COUNT(*) FROM annotation_clubs")
        .fetch_one(&t.f.pool)
        .await
        .unwrap();
    assert_eq!(left, 0);
}
