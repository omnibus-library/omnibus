//! `declare_sync_point` mechanics apart from CFI precision (covered in
//! `cfi`): auto-confirming a single-file link with follow on, leaving an
//! existing link's follow setting alone, re-confirming a stale single-file
//! link, the ways a declaration can be refused, and the accumulate-vs-replace
//! rule for anchors declared close together.

use omnibus_shared::cross_format::{CrossFormatLinkMode, DeclareSyncPoint};
use omnibus_shared::ProgressFormat;

use crate::init_db;

use super::super::*;
use super::{
    add_audio_file, audio_update, declare_audio, declare_epub, epub_percent_update,
    replace_audio_file, seed_dual_book, seed_user,
};

#[tokio::test]
async fn declare_sync_point_records_the_anchor_and_turns_follow_on() {
    let pool = init_db("sqlite::memory:").await.unwrap();
    let user = seed_user(&pool, "alice").await;
    // Single audio file: the declaration may auto-confirm a sequence link.
    let (_, uuid, _) = seed_dual_book(&pool, &[1_000.0]).await;
    progress::upsert_progress(&pool, user, &epub_percent_update(&uuid, 40, 1_000))
        .await
        .unwrap();

    let link = declare_sync_point(&pool, user, &declare_audio(&uuid, None, 500.0))
        .await
        .unwrap();
    assert!(link.follow);
    assert_eq!(link.user_anchors.len(), 1);
    let (t, s) = link.user_anchors[0];
    assert!((t - 0.40).abs() < 1e-9);
    assert!((s - 500.0).abs() < 1e-9);

    // The anchor bends the mapping: reading at 40% now maps to 500s
    // (linear would say 400s), and the resume carries follow + the
    // user-anchored confidence.
    progress::upsert_progress(&pool, user, &epub_percent_update(&uuid, 40, 2_000))
        .await
        .unwrap();
    let r = resume_candidate(&pool, user, &uuid, ProgressFormat::Audio)
        .await
        .unwrap();
    assert!(r.follow);
    let c = r.candidate.unwrap();
    assert_eq!(
        c.confidence,
        omnibus_shared::cross_format::MappingConfidence::UserAnchored
    );
    let secs = c.audio_position_seconds.unwrap();
    assert!(
        (495.0..=505.0).contains(&secs),
        "user anchor must pin 40% to ≈500s, got {secs}"
    );

    // Re-declaring nearby replaces the pair instead of stacking.
    let link = declare_sync_point(&pool, user, &declare_audio(&uuid, None, 520.0))
        .await
        .unwrap();
    assert_eq!(link.user_anchors.len(), 1);
    assert!((link.user_anchors[0].1 - 520.0).abs() < 1e-9);
}

#[tokio::test]
async fn declare_sync_point_keeps_follow_off_on_a_link_that_already_existed() {
    // The off-switch would be cosmetic if a later "Sync here" flipped it
    // back on: a declaration is calibration, not a mode switch (#2155).
    let pool = init_db("sqlite::memory:").await.unwrap();
    let user = seed_user(&pool, "alice").await;
    let (_, uuid, _) = seed_dual_book(&pool, &[1_000.0]).await;
    upsert_link(&pool, user, &uuid, CrossFormatLinkMode::Sequence, None)
        .await
        .unwrap();
    assert!(set_follow(&pool, user, &uuid, false).await.unwrap());
    progress::upsert_progress(&pool, user, &epub_percent_update(&uuid, 40, 1_000))
        .await
        .unwrap();

    let link = declare_sync_point(&pool, user, &declare_audio(&uuid, None, 500.0))
        .await
        .unwrap();
    assert!(!link.follow, "a declaration must not re-arm follow");
    // The anchor still lands — calibration is recorded either way.
    assert_eq!(link.user_anchors.len(), 1);

    // And the read side agrees, so nothing downstream silently re-follows.
    let r = resume_candidate(&pool, user, &uuid, ProgressFormat::Audio)
        .await
        .unwrap();
    assert!(!r.follow);
}

#[tokio::test]
async fn confirming_the_alignment_deliberately_re_arms_follow_the_reader_turned_off() {
    // The asymmetry with `declare_sync_point` above, pinned so it stays a
    // decision rather than an accident: a declaration is calibration and
    // leaves follow alone, but a confirm IS the act of turning sync on —
    // the button says so — and re-arms it.
    let pool = init_db("sqlite::memory:").await.unwrap();
    let user = seed_user(&pool, "alice").await;
    let (_, uuid, _) = seed_dual_book(&pool, &[1_000.0]).await;
    upsert_link(&pool, user, &uuid, CrossFormatLinkMode::Sequence, None)
        .await
        .unwrap();
    assert!(set_follow(&pool, user, &uuid, false).await.unwrap());

    let link = upsert_link(&pool, user, &uuid, CrossFormatLinkMode::Sequence, None)
        .await
        .unwrap();
    assert!(
        link.follow,
        "confirming the alignment is how sync is turned on; it re-arms follow"
    );
}

#[tokio::test]
async fn declare_sync_point_refuses_what_it_cannot_pair() {
    let pool = init_db("sqlite::memory:").await.unwrap();
    let user = seed_user(&pool, "alice").await;
    let (_, uuid, audio) = seed_dual_book(&pool, &[600.0, 400.0]).await;

    // Multi-file with no link: never guess an order.
    let err = declare_sync_point(&pool, user, &declare_audio(&uuid, Some(audio[0]), 100.0))
        .await
        .unwrap_err();
    assert!(matches!(err, CrossFormatError::LinkRequired));

    // Linked, but the counterpart has no reading position to pair with.
    upsert_link(&pool, user, &uuid, CrossFormatLinkMode::Sequence, None)
        .await
        .unwrap();
    let err = declare_sync_point(&pool, user, &declare_audio(&uuid, Some(audio[0]), 100.0))
        .await
        .unwrap_err();
    assert!(matches!(err, CrossFormatError::CounterpartMissing));

    // A stale audio set pauses declarations exactly like offers.
    progress::upsert_progress(&pool, user, &epub_percent_update(&uuid, 10, 1_000))
        .await
        .unwrap();
    sqlx::query("UPDATE book_files SET mtime_epoch = 4242 WHERE id = ?")
        .bind(audio[0])
        .execute(&pool)
        .await
        .unwrap();
    let err = declare_sync_point(&pool, user, &declare_audio(&uuid, Some(audio[0]), 100.0))
        .await
        .unwrap_err();
    assert!(matches!(err, CrossFormatError::AudioSetMismatch));
}

#[tokio::test]
async fn declare_sync_point_leaves_no_auto_created_link_when_the_pair_cannot_be_resolved() {
    let pool = init_db("sqlite::memory:").await.unwrap();
    let user = seed_user(&pool, "alice").await;
    // Single audio file reaches the auto-confirm branch; nothing read yet
    // leaves it with no counterpart to pair.
    let (_, uuid, _) = seed_dual_book(&pool, &[1_000.0]).await;
    assert!(get_link(&pool, user, &uuid).await.unwrap().is_none());

    let err = declare_sync_point(&pool, user, &declare_audio(&uuid, None, 500.0))
        .await
        .unwrap_err();
    assert!(matches!(err, CrossFormatError::CounterpartMissing));

    // A link left behind would follow with no anchor the user declared.
    assert!(get_link(&pool, user, &uuid).await.unwrap().is_none());
}

#[tokio::test]
async fn declare_sync_point_accumulates_nearby_anchors() {
    // Two declarations 1% of the book apart must BOTH survive — on a
    // 50-hour timeline the old 2% replace slack silently discarded
    // re-syncs an hour apart (#1954).
    let pool = init_db("sqlite::memory:").await.unwrap();
    let user = seed_user(&pool, "alice").await;
    let (_, uuid, audio) = seed_dual_book(&pool, &[1_000.0]).await;
    upsert_link(&pool, user, &uuid, CrossFormatLinkMode::Sequence, None)
        .await
        .unwrap();
    progress::upsert_progress(&pool, user, &epub_percent_update(&uuid, 40, 1_000))
        .await
        .unwrap();
    declare_sync_point(
        &pool,
        user,
        &DeclareSyncPoint {
            book_uuid: uuid.clone(),
            format: ProgressFormat::Audio,
            ebook_fraction: None,
            epub_cfi: None,
            audio_book_file_id: Some(audio[0]),
            audio_seconds: Some(400.0),
        },
    )
    .await
    .unwrap();
    progress::upsert_progress(&pool, user, &epub_percent_update(&uuid, 41, 2_000))
        .await
        .unwrap();
    let link = declare_sync_point(
        &pool,
        user,
        &DeclareSyncPoint {
            book_uuid: uuid.clone(),
            format: ProgressFormat::Audio,
            ebook_fraction: None,
            epub_cfi: None,
            audio_book_file_id: Some(audio[0]),
            audio_seconds: Some(410.0),
        },
    )
    .await
    .unwrap();
    assert_eq!(
        link.user_anchors.len(),
        2,
        "a re-sync 1% away must accumulate, not replace: {:?}",
        link.user_anchors
    );
}

#[tokio::test]
async fn declare_sync_point_relinks_a_stale_single_file_link_and_starts_its_anchors_afresh() {
    // A web reader has no alignment sheet: on a single-file book, "Synced
    // here" is the only way back from a replaced audio file.
    let pool = init_db("sqlite::memory:").await.unwrap();
    let user = seed_user(&pool, "alice").await;
    let (book_id, uuid, audio) = seed_dual_book(&pool, &[1_000.0]).await;
    progress::upsert_progress(&pool, user, &epub_percent_update(&uuid, 40, 1_000))
        .await
        .unwrap();
    declare_sync_point(&pool, user, &declare_audio(&uuid, None, 500.0))
        .await
        .unwrap();
    assert!(set_follow(&pool, user, &uuid, false).await.unwrap());
    // Listening saved on the file the rescan is about to replace.
    progress::upsert_progress(
        &pool,
        user,
        &audio_update(&uuid, 300.0, Some(audio[0]), 2_000),
    )
    .await
    .unwrap();
    replace_audio_file(&pool, book_id, audio[0]).await;
    let stale = get_link(&pool, user, &uuid).await.unwrap().unwrap();
    assert!(link_is_stale(&pool, book_id, &stale).await.unwrap());

    let link = declare_sync_point(&pool, user, &declare_epub(&uuid, 0.25))
        .await
        .unwrap();

    assert!(!link_is_stale(&pool, book_id, &link).await.unwrap());
    assert_eq!(link.mode, CrossFormatLinkMode::Sequence);
    assert!(!link.follow, "a re-link keeps the reader's follow setting");
    // Only the new pair: the old one measured the replaced file.
    assert_eq!(link.user_anchors.len(), 1);
    let (t, s) = link.user_anchors[0];
    assert!((t - 0.25).abs() < 1e-9);
    assert!((s - 300.0).abs() < 1e-9);
}

#[tokio::test]
async fn declare_sync_point_keeps_refusing_a_stale_multi_file_link() {
    // Several files can come back in a different order; only the
    // alignment sheet may re-confirm those.
    let pool = init_db("sqlite::memory:").await.unwrap();
    let user = seed_user(&pool, "alice").await;
    let (book_id, uuid, audio) = seed_dual_book(&pool, &[600.0, 400.0]).await;
    upsert_link(&pool, user, &uuid, CrossFormatLinkMode::Sequence, None)
        .await
        .unwrap();
    progress::upsert_progress(&pool, user, &epub_percent_update(&uuid, 10, 1_000))
        .await
        .unwrap();
    let before = get_link(&pool, user, &uuid).await.unwrap().unwrap();
    let new_id = replace_audio_file(&pool, book_id, audio[0]).await;

    let err = declare_sync_point(&pool, user, &declare_audio(&uuid, Some(new_id), 100.0))
        .await
        .unwrap_err();

    assert!(matches!(err, CrossFormatError::AudioSetMismatch));
    let after = get_link(&pool, user, &uuid).await.unwrap().unwrap();
    assert_eq!(
        after, before,
        "a refused declaration must leave the link as it was"
    );
}

#[tokio::test]
async fn declare_sync_point_refuses_to_pair_another_narration_with_the_primary() {
    // A narrations timeline holds the primary alone, so a row on the other
    // recording is off it but very much alive: its seconds measure a
    // different reading and must not be filed against the primary.
    let pool = init_db("sqlite::memory:").await.unwrap();
    let user = seed_user(&pool, "alice").await;
    let (_, uuid, audio) = seed_dual_book(&pool, &[600.0, 400.0]).await;
    upsert_link(
        &pool,
        user,
        &uuid,
        CrossFormatLinkMode::Narrations,
        Some(audio[0]),
    )
    .await
    .unwrap();
    progress::upsert_progress(
        &pool,
        user,
        &audio_update(&uuid, 200.0, Some(audio[1]), 1_000),
    )
    .await
    .unwrap();

    let err = declare_sync_point(&pool, user, &declare_epub(&uuid, 0.25))
        .await
        .unwrap_err();

    assert!(matches!(err, CrossFormatError::CounterpartMissing));
}

#[tokio::test]
async fn declare_sync_point_will_not_place_a_listening_row_on_a_file_that_merged_its_parts() {
    // Two parts consolidated into one file: 100s into the second part is
    // 700s into the new file, so the row's seconds can't be carried over.
    let pool = init_db("sqlite::memory:").await.unwrap();
    let user = seed_user(&pool, "alice").await;
    let (book_id, uuid, audio) = seed_dual_book(&pool, &[600.0, 400.0]).await;
    upsert_link(&pool, user, &uuid, CrossFormatLinkMode::Sequence, None)
        .await
        .unwrap();
    progress::upsert_progress(
        &pool,
        user,
        &audio_update(&uuid, 100.0, Some(audio[1]), 1_000),
    )
    .await
    .unwrap();
    sqlx::query("DELETE FROM book_files WHERE format = 'M4B'")
        .execute(&pool)
        .await
        .unwrap();
    add_audio_file(&pool, book_id, "whole.m4b", 0, 1_000.0).await;
    let before = get_link(&pool, user, &uuid).await.unwrap().unwrap();

    let err = declare_sync_point(&pool, user, &declare_epub(&uuid, 0.70))
        .await
        .unwrap_err();

    assert!(matches!(err, CrossFormatError::CounterpartMissing));
    let after = get_link(&pool, user, &uuid).await.unwrap().unwrap();
    assert_eq!(
        after, before,
        "a refused declaration must leave the link as it was"
    );
}

#[tokio::test]
async fn declare_sync_point_will_not_carry_a_removed_narration_onto_the_one_left() {
    let pool = init_db("sqlite::memory:").await.unwrap();
    let user = seed_user(&pool, "alice").await;
    let (_, uuid, audio) = seed_dual_book(&pool, &[600.0, 400.0]).await;
    upsert_link(
        &pool,
        user,
        &uuid,
        CrossFormatLinkMode::Narrations,
        Some(audio[0]),
    )
    .await
    .unwrap();
    progress::upsert_progress(
        &pool,
        user,
        &audio_update(&uuid, 200.0, Some(audio[0]), 1_000),
    )
    .await
    .unwrap();
    sqlx::query("DELETE FROM book_files WHERE id = ?")
        .bind(audio[0])
        .execute(&pool)
        .await
        .unwrap();

    let err = declare_sync_point(&pool, user, &declare_epub(&uuid, 0.25))
        .await
        .unwrap_err();

    // Seconds into one reading say nothing about where the other one is.
    assert!(matches!(err, CrossFormatError::CounterpartMissing));
}
