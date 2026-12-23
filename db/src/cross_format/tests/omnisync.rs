//! The Omnisync tier: word snapping in both directions, the next-matched-word
//! rules for text and audio with no counterpart, the fallback for a long
//! unmatched stretch, which readers a map serves, and the word-sized gate
//! that tells a word-matched move from the reader's own spot. The fixture is
//! a real EPUB on disk, so reading positions are CFIs resolved through the
//! walk.
//!
//! Spine: 0 copyright (unnarrated), 1 chapter one (two matched sentences),
//! 2 chapter two (skipped by the audio), 3 chapter three (two sentences),
//! 4 appendix (unnarrated). Audio chapter marks cover chapters one to three.

use omnibus_shared::cross_format::{
    CrossFormatLinkMode, CrossFormatResume, CrossFormatResumeState, MappingConfidence,
};
use omnibus_shared::{ProgressFormat, ProgressUpdate};
use sqlx::SqlitePool;

use crate::init_db;
use crate::omnisync::{self, AudioChoice, SegmentRow, WordTiming};
use crate::progress;

use super::super::*;
use super::{audio_update, seed_audio_chapters, seed_user};

const CH1: &str = "The cat sat on the mat. The dog ran far away.";
const CH3: &str = "Birds sing at dawn. Fish swim in the sea.";

fn doc(text: &str) -> String {
    format!(
        r#"<?xml version="1.0" encoding="utf-8"?><html xmlns="http://www.w3.org/1999/xhtml"><head><title>t</title></head><body><p>{text}</p></body></html>"#
    )
}

/// One matched sentence: `words` are `(offset, seconds after audio_start)`.
fn sentence(
    spine: i64,
    start: i64,
    len: i64,
    file: i64,
    audio: f64,
    words: &[(u16, Option<f64>)],
) -> SegmentRow {
    SegmentRow {
        spine_index: spine,
        char_start: start,
        char_end: start + len,
        audio_file_id: file,
        audio_start: audio,
        audio_end: audio + 2.0,
        confidence: 0.9,
        words: words.iter().map(|(o, s)| WordTiming::new(*o, *s)).collect(),
    }
}

struct Fixture {
    pool: SqlitePool,
    user: i64,
    uuid: String,
    book_id: i64,
    epub_id: i64,
    epub_path: std::path::PathBuf,
    audio: Vec<i64>,
}

/// The book on disk, its structure extracted, `durations` audio files and a
/// confirmed `mode` link (narrations take the first file as primary).
async fn fixture(tag: &str, durations: &[f64], mode: CrossFormatLinkMode) -> Fixture {
    fixture_with(tag, durations, mode, CH3).await
}

/// [`fixture`] with chapter three's text given.
async fn fixture_with(
    tag: &str,
    durations: &[f64],
    mode: CrossFormatLinkMode,
    ch3_text: &str,
) -> Fixture {
    let pool = init_db("sqlite::memory:").await.unwrap();
    let user = seed_user(&pool, "reader").await;
    let dir = crate::test_support::make_test_dir(tag);
    std::fs::create_dir_all(dir.join("sub")).unwrap();
    let epub_path = dir.join("sub").join("book.epub");
    let (copyright, ch1, ch2, ch3, appendix) = (
        doc("Copyright 1886 by nobody."),
        doc(CH1),
        doc("A whole chapter the narrator never reads aloud."),
        doc(ch3_text),
        doc("Appendix notes."),
    );
    std::fs::write(
        &epub_path,
        crate::test_support::build_test_epub_with_nav(
            &[
                ("copyright.xhtml", copyright.as_str()),
                ("c1.xhtml", ch1.as_str()),
                ("c2.xhtml", ch2.as_str()),
                ("c3.xhtml", ch3.as_str()),
                ("appendix.xhtml", appendix.as_str()),
            ],
            &[
                ("Copyright", "copyright.xhtml"),
                ("Chapter 1", "c1.xhtml"),
                ("Chapter 2", "c2.xhtml"),
                ("Chapter 3", "c3.xhtml"),
                ("Appendix", "appendix.xhtml"),
            ],
        ),
    )
    .unwrap();
    sqlx::query("INSERT INTO scan_roots (path, display_name) VALUES (?, 'lib')")
        .bind(dir.to_str().unwrap())
        .execute(&pool)
        .await
        .unwrap();
    let book_id: i64 = sqlx::query_scalar(
        "INSERT INTO books (uuid, scan_key, library_id, path, title, sort)
         SELECT 'omni-uuid', 'sub/book.epub', id, 'sub', 'Omni', 'omni' FROM scan_roots
         RETURNING id",
    )
    .fetch_one(&pool)
    .await
    .unwrap();
    let epub_id: i64 = sqlx::query_scalar(
        "INSERT INTO book_files (book_id, format, filename, size_bytes, mtime_epoch, scan_key)
         VALUES (?, 'EPUB', 'book', 10, 10, 'sub/book.epub') RETURNING id",
    )
    .bind(book_id)
    .fetch_one(&pool)
    .await
    .unwrap();
    let structure = crate::ebook::toc::extract_structure_from_path(&epub_path)
        .unwrap()
        .unwrap();
    assert_eq!(structure.spine[1].visible_chars, CH1.chars().count() as i64);
    crate::epub_structure::replace_structure(&pool, epub_id, &structure)
        .await
        .unwrap();
    let mut audio = Vec::new();
    for (i, d) in durations.iter().enumerate() {
        audio.push(super::add_audio_file(&pool, book_id, &format!("a{i}.m4b"), i as i64, *d).await);
    }
    let primary = (mode == CrossFormatLinkMode::Narrations).then(|| audio[0]);
    upsert_link(&pool, user, "omni-uuid", mode, primary)
        .await
        .unwrap();
    Fixture {
        pool,
        user,
        uuid: "omni-uuid".into(),
        book_id,
        epub_id,
        epub_path,
        audio,
    }
}

/// The single-file book: a ready map over its one 100 s file, with audio
/// chapter marks for chapters one to three.
async fn mapped() -> Fixture {
    let f = fixture("omnisync_tier", &[100.0], CrossFormatLinkMode::Sequence).await;
    let a = f.audio[0];
    seed_audio_chapters(
        &f.pool,
        a,
        &[("Chapter 1", 8.0), ("Chapter 2", 20.0), ("Chapter 3", 38.0)],
    )
    .await;
    let segments = [
        // "The cat sat on the mat." — "sat" unmatched.
        sentence(
            1,
            0,
            23,
            a,
            10.0,
            &[
                (0, Some(0.0)),
                (4, Some(0.3)),
                (8, None),
                (12, Some(0.9)),
                (15, Some(1.2)),
                (19, Some(1.5)),
            ],
        ),
        // "The dog ran far away."
        sentence(
            1,
            24,
            21,
            a,
            13.0,
            &[
                (0, Some(0.0)),
                (4, Some(0.3)),
                (8, Some(0.6)),
                (12, Some(0.9)),
                (16, Some(1.2)),
            ],
        ),
        // "Birds sing at dawn."
        sentence(
            3,
            0,
            19,
            a,
            40.0,
            &[
                (0, Some(0.0)),
                (6, Some(0.4)),
                (11, Some(0.8)),
                (14, Some(1.2)),
            ],
        ),
        // "Fish swim in the sea."
        sentence(
            3,
            20,
            21,
            a,
            43.0,
            &[
                (0, Some(0.0)),
                (5, Some(0.3)),
                (10, Some(0.6)),
                (13, Some(0.9)),
                (17, Some(1.2)),
            ],
        ),
    ];
    seed_map(&f, AudioChoice::File(a), &segments).await;
    f
}

async fn seed_map(f: &Fixture, audio: AudioChoice, segments: &[SegmentRow]) -> i64 {
    let pair = omnisync::resolve_pair(&f.pool, f.book_id, f.epub_id, audio)
        .await
        .unwrap();
    let (row, _) = omnisync::enqueue(&f.pool, f.book_id, &pair, None)
        .await
        .unwrap();
    omnisync::mark_running(&f.pool, row.id, "model-v1")
        .await
        .unwrap();
    omnisync::insert_segments(&f.pool, row.id, segments)
        .await
        .unwrap();
    assert!(omnisync::finish(
        &f.pool,
        row.id,
        omnisync::RunShares {
            text: 0.95,
            audio: 0.95
        }
    )
    .await
    .unwrap());
    row.id
}

/// A reading position at `(spine, offset)` as the web reader stores it: a CFI.
async fn read_at(f: &Fixture, spine: usize, offset: u64, clock: i64) {
    read_at_file(f, spine, offset, clock, None).await;
}

async fn read_at_file(f: &Fixture, spine: usize, offset: u64, clock: i64, file: Option<i64>) {
    let cfi = crate::kobo_position::cfi_at_spine_offset(&f.epub_path, spine, offset)
        .unwrap()
        .unwrap();
    let update = ProgressUpdate {
        book_uuid: f.uuid.clone(),
        format: ProgressFormat::Epub,
        epub_cfi: Some(cfi),
        audio_position_seconds: None,
        progress_percent: None,
        kobo_location: None,
        book_file_id: file,
        client_updated_at: Some(clock),
        read_client_id: None,
    };
    progress::upsert_progress(&f.pool, f.user, &update)
        .await
        .unwrap();
}

async fn listen_at(f: &Fixture, file: i64, seconds: f64, clock: i64) {
    progress::upsert_progress(
        &f.pool,
        f.user,
        &audio_update(&f.uuid, seconds, Some(file), clock),
    )
    .await
    .unwrap();
}

async fn to_audio(f: &Fixture) -> CrossFormatResume {
    resume_candidate(&f.pool, f.user, &f.uuid, ProgressFormat::Audio)
        .await
        .unwrap()
}

async fn to_epub(f: &Fixture) -> CrossFormatResume {
    resume_candidate(&f.pool, f.user, &f.uuid, ProgressFormat::Epub)
        .await
        .unwrap()
}

/// The audio seconds a word-matched candidate lands on.
fn word_seconds(r: &CrossFormatResume) -> f64 {
    let c = r.candidate.as_ref().expect("a candidate");
    assert_eq!(c.word_matched, Some(true), "{c:?}");
    assert_eq!(c.confidence, MappingConfidence::UserAnchored);
    c.audio_position_seconds.unwrap()
}

/// The `(spine, offset)` a word-matched ebook candidate lands on, read back
/// from its fraction on the EPUB's ruler.
async fn word_text(f: &Fixture, r: &CrossFormatResume) -> (i64, u64) {
    let c = r.candidate.as_ref().expect("a candidate");
    assert_eq!(c.word_matched, Some(true), "{c:?}");
    let stats = crate::epub_structure::get_spine_stats(&f.pool, f.epub_id)
        .await
        .unwrap();
    crate::epub_structure::position_at_fraction(&stats, c.fraction.unwrap()).unwrap()
}

fn close(a: f64, b: f64) -> bool {
    (a - b).abs() < 1e-6
}

#[tokio::test]
async fn ebook_to_audio_snaps_to_word_start_mid_sentence() {
    let f = mapped().await;
    // Offset 29 is the "o" of "dog", which starts at 28 and is spoken at 13.3 s.
    read_at(&f, 1, 29, 1_000).await;
    assert!(close(word_seconds(&to_audio(&f).await), 13.3));
}

#[tokio::test]
async fn ebook_position_on_word_boundary_maps_to_that_word() {
    let f = mapped().await;
    // Offset 32 is the first character of "ran", not part of "dog".
    read_at(&f, 1, 32, 1_000).await;
    assert!(close(word_seconds(&to_audio(&f).await), 13.6));
}

#[tokio::test]
async fn ebook_position_on_unmatched_word_maps_to_next_matched_word() {
    let f = mapped().await;
    // "sat" (offset 8) was never matched; "on" follows at 10.9 s.
    read_at(&f, 1, 9, 1_000).await;
    assert!(close(word_seconds(&to_audio(&f).await), 10.9));
}

#[tokio::test]
async fn audio_mid_sentence_maps_to_word_being_spoken() {
    let f = mapped().await;
    listen_at(&f, f.audio[0], 10.95, 1_000).await;
    // "on" started at 10.9 s and "the" not until 11.2 s.
    assert_eq!(word_text(&f, &to_epub(&f).await).await, (1, 12));
}

#[tokio::test]
async fn audio_in_pause_maps_to_first_word_of_following_sentence() {
    let f = mapped().await;
    // The first sentence ends at 12 s; the second starts at 13 s.
    listen_at(&f, f.audio[0], 12.5, 1_000).await;
    assert_eq!(word_text(&f, &to_epub(&f).await).await, (1, 24));
}

#[tokio::test]
async fn unnarrated_front_matter_maps_to_next_matched_word() {
    let f = mapped().await;
    read_at(&f, 0, 5, 1_000).await;
    assert!(close(word_seconds(&to_audio(&f).await), 10.0));
}

#[tokio::test]
async fn appendix_after_last_word_maps_to_end_of_audio() {
    let f = mapped().await;
    read_at(&f, 4, 3, 1_000).await;
    assert!(close(word_seconds(&to_audio(&f).await), 100.0));
}

#[tokio::test]
async fn credits_map_to_first_narrated_word() {
    let f = mapped().await;
    listen_at(&f, f.audio[0], 4.0, 1_000).await;
    assert_eq!(word_text(&f, &to_epub(&f).await).await, (1, 0));
}

#[tokio::test]
async fn complete_map_still_falls_back_for_a_skipped_chapter() {
    let f = mapped().await;
    // Chapter two lies wholly between two matched sentences.
    read_at(&f, 2, 10, 1_000).await;
    let c = to_audio(&f).await.candidate.unwrap();
    assert_eq!(c.word_matched, None);
    assert_eq!(c.confidence, MappingConfidence::ChapterAnchored);
    // …and from the audio side too: 30 s sits between marks 20 s and 38 s.
    listen_at(&f, f.audio[0], 30.0, 2_000).await;
    let c = to_epub(&f).await.candidate.unwrap();
    assert_eq!(c.word_matched, None);
}

#[tokio::test]
async fn abridged_map_maps_a_cut_chapter_to_the_next_matched_word() {
    let f = mapped().await;
    // Under 90% of the text matched: the skipped chapter is a cut in the recording.
    sqlx::query("UPDATE omnisync_maps SET coverage = 0.64")
        .execute(&f.pool)
        .await
        .unwrap();
    // Chapter two takes "Birds", chapter three's first word, spoken at 40 s…
    read_at(&f, 2, 10, 1_000).await;
    assert!(close(word_seconds(&to_audio(&f).await), 40.0));
    // …and the audio between the two matched sentences takes it too.
    listen_at(&f, f.audio[0], 30.0, 2_000).await;
    assert_eq!(word_text(&f, &to_epub(&f).await).await, (3, 0));
}

#[tokio::test]
async fn map_outranks_user_anchors_and_restores_them_when_stale() {
    let f = mapped().await;
    sqlx::query("UPDATE cross_format_links SET user_anchors = '[[0.5, 30.0]]'")
        .execute(&f.pool)
        .await
        .unwrap();
    read_at(&f, 1, 29, 1_000).await;
    assert!(close(word_seconds(&to_audio(&f).await), 13.3));

    // A new edition of the EPUB: the map goes stale, the sync point stays.
    sqlx::query("UPDATE book_files SET size_bytes = 11 WHERE id = ?")
        .bind(f.epub_id)
        .execute(&f.pool)
        .await
        .unwrap();
    let c = to_audio(&f).await.candidate.unwrap();
    assert_eq!(c.word_matched, None);
    assert_eq!(c.confidence, MappingConfidence::UserAnchored);
    let link = get_link(&f.pool, f.user, &f.uuid).await.unwrap().unwrap();
    assert_eq!(link.user_anchors, vec![(0.5, 30.0)]);
}

#[tokio::test]
async fn unlinked_book_with_map_offers_nothing() {
    let f = mapped().await;
    delete_link(&f.pool, f.user, &f.uuid).await.unwrap();
    read_at(&f, 1, 29, 1_000).await;
    let r = to_audio(&f).await;
    assert_eq!(r.state, CrossFormatResumeState::NotLinked);
    assert!(r.candidate.is_none());
}

#[tokio::test]
async fn ready_map_stays_in_use_while_omnisync_is_off() {
    let f = mapped().await;
    omnisync::set_omnisync_enabled(&f.pool, true).await.unwrap();
    omnisync::set_omnisync_enabled(&f.pool, false)
        .await
        .unwrap();
    omnisync::drop_pending(&f.pool).await.unwrap();
    read_at(&f, 1, 29, 1_000).await;
    assert!(close(word_seconds(&to_audio(&f).await), 13.3));
}

#[tokio::test]
async fn regenerating_map_keeps_previous_map_in_use() {
    let f = mapped().await;
    let pair = omnisync::resolve_pair(&f.pool, f.book_id, f.epub_id, AudioChoice::File(f.audio[0]))
        .await
        .unwrap();
    let (row, _) = omnisync::enqueue(&f.pool, f.book_id, &pair, None)
        .await
        .unwrap();
    omnisync::mark_running(&f.pool, row.id, "model-v2")
        .await
        .unwrap();
    read_at(&f, 1, 29, 1_000).await;
    assert!(close(word_seconds(&to_audio(&f).await), 13.3));
}

#[tokio::test]
async fn reader_on_another_epub_file_gets_existing_tiers() {
    let f = mapped().await;
    let second: i64 = sqlx::query_scalar(
        "INSERT INTO book_files (book_id, format, filename, size_bytes, mtime_epoch, scan_key, ordinal)
         VALUES (?, 'EPUB', 'second', 10, 10, 'sub/second.epub', 1) RETURNING id",
    )
    .bind(f.book_id)
    .fetch_one(&f.pool)
    .await
    .unwrap();
    read_at_file(&f, 1, 29, 1_000, Some(second)).await;
    let c = to_audio(&f).await.candidate.unwrap();
    assert_eq!(c.word_matched, None);
}

#[tokio::test]
async fn reader_linked_to_another_narration_gets_existing_tiers() {
    let f = fixture(
        "omnisync_narrations",
        &[50.0, 60.0],
        CrossFormatLinkMode::Narrations,
    )
    .await;
    let (a, b) = (f.audio[0], f.audio[1]);
    seed_map(
        &f,
        AudioChoice::File(b),
        &[sentence(1, 0, 23, b, 10.0, &[(0, Some(0.0))])],
    )
    .await;
    // The reader's narration is the first file; the map covers the second.
    read_at(&f, 1, 2, 1_000).await;
    let c = to_audio(&f).await.candidate.unwrap();
    assert_eq!(c.word_matched, None);
    assert_eq!(c.book_file_id, Some(a));
}

#[tokio::test]
async fn audio_position_in_second_file_maps_through_per_file_segments() {
    let f = fixture(
        "omnisync_two_files",
        &[30.0, 40.0],
        CrossFormatLinkMode::Sequence,
    )
    .await;
    let (a, b) = (f.audio[0], f.audio[1]);
    seed_map(
        &f,
        AudioChoice::All,
        &[
            sentence(1, 0, 23, a, 10.0, &[(0, Some(0.0)), (4, Some(0.3))]),
            // Chapter three is narrated in the second file, 5 s in.
            sentence(
                3,
                0,
                19,
                b,
                5.0,
                &[(0, Some(0.0)), (6, Some(0.4)), (11, Some(0.8))],
            ),
        ],
    )
    .await;

    listen_at(&f, b, 5.5, 1_000).await;
    assert_eq!(word_text(&f, &to_epub(&f).await).await, (3, 6));

    read_at(&f, 3, 12, 2_000).await;
    let r = to_audio(&f).await;
    let c = r.candidate.as_ref().unwrap();
    assert_eq!(c.book_file_id, Some(b));
    assert!(close(word_seconds(&r), 5.8));
}

#[tokio::test]
async fn derived_cfi_of_word_matched_candidate_lands_on_the_word() {
    let f = mapped().await;
    listen_at(&f, f.audio[0], 13.65, 1_000).await;
    let fraction = to_epub(&f).await.candidate.unwrap().fraction.unwrap();

    let cfi = derive_word_matched_cfi(&f.pool, &f.uuid, fraction)
        .await
        .unwrap();

    // "ran" starts at 32 in chapter one and was spoken from 13.6 s.
    let back = crate::kobo_position::cfi_spine_offset(&f.epub_path, &cfi)
        .unwrap()
        .unwrap();
    assert_eq!(back, (1, 32));
}

/// A 16-hour narration of a book whose chapter three runs on for 20,000
/// chars, with two sentences there 600 chars and 200 s apart: a real move,
/// yet inside the tolerance a move off the word tier gets on either side.
async fn long_book() -> Fixture {
    let ch3 = format!("{CH3} {}", "word ".repeat(4_000));
    let f = fixture_with(
        "omnisync_long",
        &[57_600.0],
        CrossFormatLinkMode::Sequence,
        &ch3,
    )
    .await;
    let a = f.audio[0];
    let words = [(0, Some(0.0)), (5, Some(0.3)), (10, Some(0.6))];
    seed_map(
        &f,
        AudioChoice::File(a),
        &[
            sentence(3, 0, 19, a, 10_000.0, &words),
            sentence(3, 600, 15, a, 10_200.0, &words),
        ],
    )
    .await;
    f
}

#[tokio::test]
async fn word_matched_reading_move_inside_equivalence_tolerance_is_a_candidate() {
    let f = long_book().await;
    listen_at(&f, f.audio[0], 10_000.0, 1_000).await;
    read_at(&f, 3, 601, 2_000).await;

    let r = to_audio(&f).await;

    assert!(close(word_seconds(&r), 10_200.0));
    assert_eq!(r.state, CrossFormatResumeState::Candidate);
}

#[tokio::test]
async fn word_matched_reading_position_within_a_second_of_the_player_is_aligned() {
    let f = long_book().await;
    listen_at(&f, f.audio[0], 10_200.5, 1_000).await;
    read_at(&f, 3, 601, 2_000).await;

    let r = to_audio(&f).await;

    assert!(close(word_seconds(&r), 10_200.0));
    assert_eq!(r.state, CrossFormatResumeState::Aligned);
}

#[tokio::test]
async fn word_matched_listening_move_inside_equivalence_tolerance_is_a_candidate() {
    let f = long_book().await;
    read_at(&f, 3, 0, 1_000).await;
    listen_at(&f, f.audio[0], 10_200.1, 2_000).await;

    let r = to_epub(&f).await;

    assert_eq!(word_text(&f, &r).await, (3, 600));
    assert_eq!(r.state, CrossFormatResumeState::Candidate);
}

#[tokio::test]
async fn word_matched_listening_position_inside_the_readers_word_is_aligned() {
    let f = long_book().await;
    read_at(&f, 3, 603, 1_000).await;
    listen_at(&f, f.audio[0], 10_200.1, 2_000).await;

    let r = to_epub(&f).await;

    assert_eq!(word_text(&f, &r).await, (3, 600));
    assert_eq!(r.state, CrossFormatResumeState::Aligned);
}
