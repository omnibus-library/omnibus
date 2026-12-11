//! Placement: an exact in-chapter end, a Kobo-synced highlight, and the
//! chapter-end and book-end fallbacks, each rounded up.

use super::*;

#[tokio::test]
async fn note_position_bp_places_a_passage_at_its_end_rounded_up() {
    let f = fixture().await;
    let cfi = mark_cfi(&f, 2).await;
    let anchor = NoteAnchor {
        cfi: Some(cfi),
        kobo_location: None,
    };
    // 2,000 characters before chapter 2, then 605 through `MARK2`, over 4,000.
    let bp = note_position_bp(&f.pool, f.book_id, anchor)
        .await
        .unwrap()
        .unwrap();
    assert_eq!(bp, 6513);
}

#[tokio::test]
async fn note_position_bp_places_a_kobo_only_highlight_at_its_chapter_end() {
    let f = fixture().await;
    let location = crate::kobo_position::annotation_location_json(
        "c2.xhtml",
        crate::kobo_position::SpanPoint {
            n: 1,
            m: 1,
            char_utf16: 0,
        },
        crate::kobo_position::SpanPoint {
            n: 1,
            m: 1,
            char_utf16: 4,
        },
    );
    let anchor = NoteAnchor {
        cfi: None,
        kobo_location: Some(location),
    };
    // No kepub cache to derive a CFI from, so the end of `c2.xhtml`.
    let bp = note_position_bp(&f.pool, f.book_id, anchor)
        .await
        .unwrap()
        .unwrap();
    assert_eq!(bp, 7500);
}

#[tokio::test]
async fn note_position_bp_falls_back_to_the_chapter_end_when_the_offset_is_unknown() {
    let f = fixture().await;
    let anchor = NoteAnchor {
        cfi: Some("epubcfi(/6/6!/4/80,/1:0,/1:5)".into()),
        kobo_location: None,
    };
    let bp = note_position_bp(&f.pool, f.book_id, anchor)
        .await
        .unwrap()
        .unwrap();
    assert_eq!(bp, 7500);
}

#[tokio::test]
async fn note_position_bp_falls_back_to_the_book_end_when_the_chapter_is_unknown() {
    let f = fixture().await;
    let anchor = NoteAnchor {
        cfi: Some("epubcfi(/6/20!/4/2,/1:0,/1:5)".into()),
        kobo_location: None,
    };
    assert_eq!(
        note_position_bp(&f.pool, f.book_id, anchor).await.unwrap(),
        Some(BOOK_END_BP)
    );
}

#[tokio::test]
async fn note_positions_bp_places_a_batch_from_one_open_book() {
    let f = fixture().await;
    let anchors = vec![
        NoteAnchor {
            cfi: Some(mark_cfi(&f, 0).await),
            kobo_location: None,
        },
        NoteAnchor {
            cfi: Some(mark_cfi(&f, 3).await),
            kobo_location: None,
        },
    ];
    let bps = note_positions_bp(&f.pool, f.book_id, anchors)
        .await
        .unwrap();
    assert_eq!(bps, [Some(1513), Some(9013)]);
}

#[tokio::test]
async fn note_position_bp_places_nothing_before_the_structure_is_extracted() {
    let f = fixture().await;
    let cfi = mark_cfi(&f, 2).await;
    take_spine_stats(&f).await;
    let anchor = NoteAnchor {
        cfi: Some(cfi),
        kobo_location: None,
    };
    assert_eq!(
        note_position_bp(&f.pool, f.book_id, anchor).await.unwrap(),
        None
    );
}
