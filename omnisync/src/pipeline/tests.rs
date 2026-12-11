use omnibus_shared::omnisync::protocol::{
    ManifestAudio, ManifestAudioPart, ManifestChapter, ManifestDocument,
};

use super::*;

fn manifest(chapters: Vec<ManifestChapter>) -> AlignManifest {
    let doc = |spine_index, text: &str| ManifestDocument {
        spine_index,
        matter: DocumentMatter::Body,
        text: text.into(),
    };
    let file = |id, start| ManifestAudio {
        book_file_id: id,
        start_seconds: start,
        duration_seconds: 100.0,
        parts: vec![ManifestAudioPart {
            path: format!("/audio/{id}.mp3"),
            duration_seconds: 100.0,
        }],
    };
    AlignManifest {
        version: MANIFEST_VERSION,
        documents: vec![
            doc(2, "Title page."),
            doc(3, "Chapter one. Text."),
            doc(4, "Chapter two."),
        ],
        audio: vec![file(10, 0.0), file(11, 100.0)],
        chapters,
    }
}

fn chapter(spine_index: i64, char_offset: u64, audio_seconds: f64) -> ManifestChapter {
    ManifestChapter {
        spine_index,
        char_offset,
        audio_seconds,
    }
}

/// A region as `(from, to, pieces)`.
type Cut = (f64, f64, Vec<(usize, Range<usize>)>);

#[test]
fn prepare_cuts_text_and_audio_at_chapter_pairs() {
    let p = prepare(&manifest(vec![chapter(3, 0, 5.0), chapter(4, 0, 100.0)])).expect("valid");
    let got: Vec<Cut> = p
        .regions
        .iter()
        .map(|r| (r.from, r.to, r.pieces.clone()))
        .collect();
    assert_eq!(
        got,
        [
            (0.0, 5.0, vec![(0, 0..11)]),
            (5.0, 100.0, vec![(1, 0..18)]),
            (100.0, 200.0, vec![(2, 0..12)]),
        ]
    );
}

#[test]
fn prepare_drops_chapter_pairs_that_run_backwards() {
    let p = prepare(&manifest(vec![
        chapter(4, 0, 50.0),
        chapter(3, 5, 60.0),
        chapter(9, 0, 70.0),
    ]))
    .expect("valid");
    assert_eq!(p.regions.len(), 2);
    assert_eq!((p.regions[1].from, p.regions[1].to), (50.0, 200.0));
}

#[test]
fn prepare_aligns_one_stream_without_chapters() {
    let p = prepare(&manifest(vec![])).expect("valid");
    assert_eq!(p.regions.len(), 1);
    assert_eq!(p.regions[0].pieces.len(), 3);
    assert_eq!(p.total_seconds, 200.0);
}

#[test]
fn prepare_rejects_manifest_without_audio() {
    let mut m = manifest(vec![]);
    m.audio.clear();
    assert!(matches!(prepare(&m), Err(OmnisyncError::Manifest(_))));
}
