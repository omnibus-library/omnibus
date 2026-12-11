//! Audience writes: sharing with everyone and a club, every refusal, device
//! highlights shared after the fact, updated_at untouched, and the offline
//! downgrade.

use omnibus_shared::{NoteAudience, SetAudience};

use super::*;

fn everyone() -> SetAudience {
    SetAudience {
        audience: NoteAudience::Everyone,
        club_ids: vec![],
    }
}

fn club(id: i64) -> SetAudience {
    clubs(&[id])
}

fn clubs(ids: &[i64]) -> SetAudience {
    SetAudience {
        audience: NoteAudience::Club,
        club_ids: ids.to_vec(),
    }
}

#[tokio::test]
async fn set_audience_shares_with_everyone_and_stores_the_place_without_touching_updated_at() {
    let f = fixture().await;
    let author = reader(&f.pool, "author").await;
    let id = highlight(&f, author, &mark_cfi(&f, 2).await).await;
    sqlx::query("UPDATE annotations SET updated_at = 42 WHERE id = ?")
        .bind(id)
        .execute(&f.pool)
        .await
        .unwrap();
    set_audience(&f.pool, author.user_id, id, everyone())
        .await
        .unwrap();
    assert_eq!(
        stored(&f, id).await,
        ("everyone".into(), vec![], Some(6513), 42)
    );

    set_audience(&f.pool, author.user_id, id, SetAudience::default())
        .await
        .unwrap();
    assert_eq!(stored(&f, id).await, ("private".into(), vec![], None, 42));
}

#[tokio::test]
async fn set_audience_shares_with_a_club_reading_the_book() {
    let f = fixture().await;
    let owner = reader(&f.pool, "owner").await;
    let id_club = club_reading(&f, owner, &[]).await;
    let id = highlight(&f, owner, &mark_cfi(&f, 1).await).await;
    set_audience(&f.pool, owner.user_id, id, club(id_club))
        .await
        .unwrap();
    assert_eq!(stored(&f, id).await.0, "club");
    assert_eq!(stored(&f, id).await.1, vec![id_club]);
}

#[tokio::test]
async fn set_audience_answers_not_found_for_someone_elses_highlight() {
    let f = fixture().await;
    let author = reader(&f.pool, "author").await;
    let other = reader(&f.pool, "other").await;
    let id = highlight(&f, author, &mark_cfi(&f, 0).await).await;
    assert!(matches!(
        set_audience(&f.pool, other.user_id, id, everyone()).await,
        Err(SharedNoteError::NotFound("highlight"))
    ));
}

#[tokio::test]
async fn set_audience_refuses_a_club_that_never_had_the_book() {
    let f = fixture().await;
    let owner = reader(&f.pool, "owner").await;
    let id_club = crate::clubs::create_club(
        &f.pool,
        owner,
        &CreateClubRequest {
            name: "Other".into(),
            description: None,
            visibility: ClubVisibility::Private,
        },
    )
    .await
    .unwrap()
    .summary
    .id;
    let id = highlight(&f, owner, &mark_cfi(&f, 0).await).await;
    assert!(matches!(
        set_audience(&f.pool, owner.user_id, id, club(id_club)).await,
        Err(SharedNoteError::Invalid(_))
    ));
    assert_eq!(stored(&f, id).await.0, "private");
}

#[tokio::test]
async fn set_audience_refuses_a_club_the_author_isnt_in() {
    let f = fixture().await;
    let owner = reader(&f.pool, "owner").await;
    let outsider = reader(&f.pool, "outsider").await;
    let id_club = club_reading(&f, owner, &[]).await;
    let id = highlight(&f, outsider, &mark_cfi(&f, 0).await).await;
    assert!(matches!(
        set_audience(&f.pool, outsider.user_id, id, club(id_club)).await,
        Err(SharedNoteError::Invalid(_))
    ));
}

#[tokio::test]
async fn set_audience_answers_disabled_for_a_club_while_clubs_are_off() {
    let f = fixture().await;
    let owner = reader(&f.pool, "owner").await;
    let id_club = club_reading(&f, owner, &[]).await;
    let id = highlight(&f, owner, &mark_cfi(&f, 0).await).await;
    crate::settings::set_clubs_enabled(&f.pool, false)
        .await
        .unwrap();
    assert!(matches!(
        set_audience(&f.pool, owner.user_id, id, club(id_club)).await,
        Err(SharedNoteError::Disabled)
    ));
}

#[tokio::test]
async fn set_audience_refuses_a_pdf_highlight() {
    let f = fixture().await;
    let author = reader(&f.pool, "author").await;
    let id = highlight(&f, author, "pdf-page:3").await;
    assert!(matches!(
        set_audience(&f.pool, author.user_id, id, everyone()).await,
        Err(SharedNoteError::Invalid(_))
    ));
}

#[tokio::test]
async fn set_audience_refuses_a_book_without_an_epub() {
    let f = fixture().await;
    let author = reader(&f.pool, "author").await;
    let id = highlight(&f, author, &mark_cfi(&f, 0).await).await;
    sqlx::query("UPDATE book_files SET format = 'PDF' WHERE book_id = ?")
        .bind(f.book_id)
        .execute(&f.pool)
        .await
        .unwrap();
    assert!(matches!(
        set_audience(&f.pool, author.user_id, id, everyone()).await,
        Err(SharedNoteError::Invalid(_))
    ));
}

#[tokio::test]
async fn set_audience_shares_a_highlight_synced_in_from_koreader() {
    let f = fixture().await;
    let author = reader(&f.pool, "author").await;
    let mut tx = f.pool.begin().await.unwrap();
    crate::annotations::upsert_koreader_annotation(
        &mut tx,
        author.user_id,
        &f.uuid,
        &crate::annotations::KoreaderUpsert {
            client_id: "ko-1".into(),
            epub_cfi_range: mark_cfi(&f, 3).await,
            color: HighlightColor::Blue,
            text: Some("MARK3".into()),
            note: None,
            created_at: 1,
            event_at: 1,
        },
    )
    .await
    .unwrap();
    tx.commit().await.unwrap();
    let id = crate::annotations::highlight_id_for_client_id(&f.pool, author.user_id, "ko-1")
        .await
        .unwrap()
        .unwrap();
    set_audience(&f.pool, author.user_id, id, everyone())
        .await
        .unwrap();
    assert_eq!(stored(&f, id).await.2, Some(9013));
}

#[tokio::test]
async fn set_audience_bulk_refuses_all_when_one_highlight_isnt_the_authors() {
    let f = fixture().await;
    let author = reader(&f.pool, "author").await;
    let other = reader(&f.pool, "other").await;
    let mine = highlight(&f, author, &mark_cfi(&f, 0).await).await;
    let theirs = highlight(&f, other, &mark_cfi(&f, 1).await).await;
    assert!(
        set_audience_bulk(&f.pool, author.user_id, &[mine, theirs], everyone())
            .await
            .is_err()
    );
    assert_eq!(stored(&f, mine).await.0, "private");

    let second = highlight(&f, author, &mark_cfi(&f, 1).await).await;
    set_audience_bulk(&f.pool, author.user_id, &[mine, second], everyone())
        .await
        .unwrap();
    assert_eq!(stored(&f, second).await.2, Some(4013));
}

#[tokio::test]
async fn apply_create_audience_keeps_a_highlight_private_once_its_author_left_the_club() {
    let f = fixture().await;
    let owner = reader(&f.pool, "owner").await;
    let member = reader(&f.pool, "member").await;
    let id_club = club_reading(&f, owner, &[member]).await;
    let id = highlight(&f, member, &mark_cfi(&f, 0).await).await;
    crate::clubs::leave_club(&f.pool, member, id_club)
        .await
        .unwrap();
    apply_create_audience(&f.pool, member.user_id, id, club(id_club))
        .await
        .unwrap();
    assert_eq!(stored(&f, id).await.0, "private");
}

#[tokio::test]
async fn apply_create_audience_shares_while_the_author_is_still_a_member() {
    let f = fixture().await;
    let owner = reader(&f.pool, "owner").await;
    let member = reader(&f.pool, "member").await;
    let id_club = club_reading(&f, owner, &[member]).await;
    let id = highlight(&f, member, &mark_cfi(&f, 0).await).await;
    apply_create_audience(&f.pool, member.user_id, id, club(id_club))
        .await
        .unwrap();
    assert_eq!(stored(&f, id).await.0, "club");
}

#[tokio::test]
async fn deleting_a_club_returns_its_notes_to_their_authors() {
    let f = fixture().await;
    let owner = reader(&f.pool, "owner").await;
    let member = reader(&f.pool, "member").await;
    let id_club = club_reading(&f, owner, &[member]).await;
    let id = highlight(&f, member, &mark_cfi(&f, 0).await).await;
    set_audience(&f.pool, member.user_id, id, club(id_club))
        .await
        .unwrap();
    crate::clubs::delete_club(&f.pool, owner, id_club)
        .await
        .unwrap();
    let (audience, clubs, bp, _) = stored(&f, id).await;
    assert_eq!((audience.as_str(), clubs, bp), ("private", vec![], None));
}

#[tokio::test]
async fn existing_highlights_read_back_private_and_not_by_the_assistant() {
    let f = fixture().await;
    let author = reader(&f.pool, "author").await;
    highlight(&f, author, &mark_cfi(&f, 0).await).await;
    let listed = crate::annotations::list_highlights(
        &f.pool,
        author.user_id,
        &f.uuid,
        crate::anchor::AnnotationOrder::Position,
    )
    .await
    .unwrap();
    assert_eq!(listed[0].audience, NoteAudience::Private);
    assert!(!listed[0].by_assistant);
}
