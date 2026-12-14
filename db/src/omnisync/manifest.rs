//! The manifest `omnisync align` reads for one EPUB and its audio: the EPUB
//! as visible text on the spine-stats ruler (non-linear, navigation and note
//! documents dropped; front and back matter marked so coverage leaves it
//! out, Project Gutenberg's licence header and footer included), the audio
//! files with their parts and timeline offsets, and the chapter pairs the
//! anchored tier matches. Text comes from the same walk the ruler is
//! measured with, so every offset the aligner reports is one the mapping
//! tier can read. It reads the book's indexed files only, so it runs
//! before any map exists.

use std::collections::HashSet;
use std::path::Path;

use anyhow::Context;
use omnibus_shared::omnisync::protocol::{
    AlignManifest, DocumentMatter, ManifestAudio, ManifestAudioPart, ManifestChapter,
    ManifestDocument, MANIFEST_VERSION,
};
use quick_xml::events::Event;
use sqlx::SqlitePool;

use crate::cross_format::{chapter_anchor_pairs, AudioTimeline, TimelineFile};

/// `epub:type` tokens of note documents, which are never narrated in place.
const NOTE_TYPES: &[&str] = &[
    "footnotes",
    "endnotes",
    "rearnotes",
    "footnote",
    "endnote",
    "rearnote",
];

/// `epub:type` tokens of front and back matter a narrator usually skips.
const EXTRA_TYPES: &[&str] = &[
    "copyright-page",
    "acknowledgments",
    "appendix",
    "colophon",
    "index",
    "bibliography",
    "glossary",
    "titlepage",
    "halftitlepage",
    "imprint",
    "imprimatur",
    "credits",
    "other-credits",
    "errata",
    "toc",
    "loi",
    "lot",
];

/// Ids Project Gutenberg gives its licence header, footer and the
/// separators inside them; elements classed `pg-boilerplate` count too.
/// Gutenberg marks them no other way, and no narrator reads them.
const GUTENBERG_BOILERPLATE_IDS: &[&str] = &[
    "pg-header",
    "pg-footer",
    "pg-machine-header",
    "pg-start-separator",
    "pg-end-separator",
];

/// Build the manifest for `book_id`'s EPUB `ebook_file_id` against
/// `audio_file_ids`, which play in the order given.
pub async fn build_manifest(
    pool: &SqlitePool,
    book_id: i64,
    ebook_file_id: i64,
    audio_file_ids: &[i64],
) -> anyhow::Result<AlignManifest> {
    let epub = crate::book_file_path_by_id(pool, book_id, ebook_file_id, Some("EPUB"))
        .await?
        .context("the EPUB file is gone")?;
    let documents = tokio::task::spawn_blocking(move || read_documents(&epub)).await??;
    let (timeline, audio) = audio_files(pool, audio_file_ids).await?;
    let chapters = chapter_pairs(pool, ebook_file_id, &timeline).await?;
    Ok(AlignManifest {
        version: MANIFEST_VERSION,
        documents,
        audio,
        chapters,
    })
}

/// The audio files in timeline order, with their on-disk parts.
async fn audio_files(
    pool: &SqlitePool,
    audio_file_ids: &[i64],
) -> anyhow::Result<(AudioTimeline, Vec<ManifestAudio>)> {
    let mut start = 0.0f64;
    let mut files = Vec::new();
    let mut audio = Vec::new();
    for &id in audio_file_ids {
        let root: String = sqlx::query_scalar(
            "SELECT COALESCE(bf.library_path, l.path) FROM book_files bf
             JOIN books b ON b.id = bf.book_id JOIN scan_roots l ON l.id = b.library_id
             WHERE bf.id = ?",
        )
        .bind(id)
        .fetch_optional(pool)
        .await?
        .context("an audio file is gone")?;
        let parts = crate::hls::get_parts(pool, id).await?;
        let duration: f64 = parts.iter().map(|p| p.duration_seconds.max(0.0)).sum();
        files.push(TimelineFile {
            book_file_id: id,
            start_seconds: start,
            duration_seconds: duration,
        });
        audio.push(ManifestAudio {
            book_file_id: id,
            start_seconds: start,
            duration_seconds: duration,
            parts: parts
                .iter()
                .map(|p| ManifestAudioPart {
                    path: Path::new(&root)
                        .join(&p.filename)
                        .to_string_lossy()
                        .into_owned(),
                    duration_seconds: p.duration_seconds,
                })
                .collect(),
        });
        start += duration;
    }
    Ok((
        AudioTimeline {
            files,
            total_seconds: start,
        },
        audio,
    ))
}

/// Chapter boundaries matched across the formats; empty when they don't
/// pair, which aligns the book as one stream.
async fn chapter_pairs(
    pool: &SqlitePool,
    ebook_file_id: i64,
    timeline: &AudioTimeline,
) -> anyhow::Result<Vec<ManifestChapter>> {
    if timeline.total_seconds <= 0.0 {
        return Ok(Vec::new());
    }
    let pairs = chapter_anchor_pairs(pool, ebook_file_id, timeline).await?;
    let stats = crate::epub_structure::get_spine_stats(pool, ebook_file_id).await?;
    Ok(pairs
        .into_iter()
        .filter_map(|(text, audio)| {
            let (spine_index, char_offset) =
                crate::epub_structure::position_at_fraction(&stats, text)?;
            Some(ManifestChapter {
                spine_index,
                char_offset,
                audio_seconds: audio * timeline.total_seconds,
            })
        })
        .collect())
}

/// Every narratable spine document of the EPUB at `path`, in reading order.
pub fn read_documents(path: &Path) -> anyhow::Result<Vec<ManifestDocument>> {
    let mut doc = crate::kobo_position::book::open_doc(path)?;
    let landmarks = landmark_extras(&mut doc);
    let spine = doc.spine.clone();
    let mut out = Vec::new();
    for (i, item) in spine.iter().enumerate() {
        let resource = doc.resources.get(&item.idref).cloned();
        let is_nav = resource
            .as_ref()
            .and_then(|r| r.properties.as_deref())
            .is_some_and(|p| p.split_whitespace().any(|t| t == "nav"));
        if !item.linear || is_nav {
            continue;
        }
        let Some((bytes, _)) = doc.get_resource(&item.idref) else {
            continue;
        };
        let types = document_types(&bytes);
        if types.iter().any(|t| NOTE_TYPES.contains(&t.as_str())) {
            continue;
        }
        let in_landmarks = resource
            .as_ref()
            .is_some_and(|r| landmarks.contains(&path_key(&r.path)));
        let extra = in_landmarks
            || types.iter().any(|t| EXTRA_TYPES.contains(&t.as_str()))
            || is_gutenberg_boilerplate(&bytes);
        let matter = if extra {
            DocumentMatter::Extra
        } else {
            DocumentMatter::Body
        };
        let text = crate::kobo_position::visible_text(&bytes)
            .with_context(|| format!("read spine document {i}"))?;
        out.push(ManifestDocument {
            spine_index: i as i64,
            matter,
            text,
        });
    }
    Ok(out)
}

/// Whether a spine document is mostly Gutenberg's licence header or footer.
/// Matter is per document, so one that is mostly book text stays body, its
/// header with it, rather than the header taking the book out of coverage.
fn is_gutenberg_boilerplate(xhtml: &[u8]) -> bool {
    boilerplate_words(xhtml).is_some_and(|(inside, outside)| inside > outside)
}

/// Words of a document's body inside and outside Gutenberg's boilerplate
/// elements, or `None` when it has none.
fn boilerplate_words(xhtml: &[u8]) -> Option<(usize, usize)> {
    let mut reader = quick_xml::Reader::from_reader(xhtml);
    let mut buf = Vec::new();
    let mut depth: Option<usize> = None;
    let mut boilerplate_at: Option<usize> = None;
    let (mut inside, mut outside, mut marked) = (0, 0, false);
    loop {
        match reader.read_event_into(&mut buf) {
            Ok(Event::Start(e)) => match depth {
                None => depth = (e.local_name().as_ref() == b"body").then_some(0),
                Some(d) => {
                    if boilerplate_at.is_none() && is_boilerplate_element(&e) {
                        boilerplate_at = Some(d);
                        marked = true;
                    }
                    depth = Some(d + 1);
                }
            },
            Ok(Event::Empty(e)) if depth.is_some() => marked |= is_boilerplate_element(&e),
            Ok(Event::End(_)) => match depth {
                Some(0) => break,
                Some(d) => {
                    depth = Some(d - 1);
                    if boilerplate_at == Some(d - 1) {
                        boilerplate_at = None;
                    }
                }
                None => {}
            },
            Ok(Event::Text(t)) if depth.is_some() => {
                let words = String::from_utf8_lossy(&t).split_whitespace().count();
                match boilerplate_at {
                    Some(_) => inside += words,
                    None => outside += words,
                }
            }
            Ok(Event::Eof) | Err(_) => break,
            _ => {}
        }
        buf.clear();
    }
    marked.then_some((inside, outside))
}

fn is_boilerplate_element(e: &quick_xml::events::BytesStart<'_>) -> bool {
    e.attributes().flatten().any(|a| {
        let value = String::from_utf8_lossy(&a.value);
        match a.key.as_ref() {
            b"id" => GUTENBERG_BOILERPLATE_IDS.contains(&value.as_ref()),
            b"class" => value.split_whitespace().any(|c| c == "pg-boilerplate"),
            _ => false,
        }
    })
}

fn path_key(p: &Path) -> String {
    p.to_string_lossy().replace('\\', "/")
}

/// The `epub:type` tokens on a document's `<body>` and its top-level `<section>`s.
fn document_types(xhtml: &[u8]) -> Vec<String> {
    let mut reader = quick_xml::Reader::from_reader(xhtml);
    let mut buf = Vec::new();
    let mut out = Vec::new();
    let mut depth_in_body: Option<usize> = None;
    loop {
        match reader.read_event_into(&mut buf) {
            Ok(Event::Start(e)) => {
                let local = e.local_name();
                let name = local.as_ref();
                let top = match depth_in_body {
                    None => name == b"body",
                    Some(d) => d <= 1 && name == b"section",
                };
                if top {
                    out.extend(epub_type_tokens(&e));
                }
                depth_in_body = match (depth_in_body, name == b"body") {
                    (None, true) => Some(0),
                    (Some(d), _) => Some(d + 1),
                    (None, false) => None,
                };
            }
            Ok(Event::End(_)) => {
                depth_in_body = depth_in_body.and_then(|d| d.checked_sub(1));
            }
            Ok(Event::Eof) | Err(_) => break,
            _ => {}
        }
        buf.clear();
    }
    out
}

fn epub_type_tokens(e: &quick_xml::events::BytesStart<'_>) -> Vec<String> {
    e.attributes()
        .flatten()
        .filter(|a| a.key.as_ref().ends_with(b"type") && a.key.as_ref().starts_with(b"epub"))
        .flat_map(|a| {
            String::from_utf8_lossy(&a.value)
                .split_whitespace()
                .map(str::to_string)
                .collect::<Vec<_>>()
        })
        .collect()
}

/// Paths of the documents the landmarks nav marks as front or back matter.
fn landmark_extras(doc: &mut crate::kobo_position::book::Doc) -> HashSet<String> {
    let nav = doc
        .resources
        .iter()
        .find(|(_, r)| {
            r.properties
                .as_deref()
                .is_some_and(|p| p.split_whitespace().any(|t| t == "nav"))
        })
        .map(|(id, r)| (id.clone(), r.path.clone()));
    let Some((nav_id, nav_path)) = nav else {
        return HashSet::new();
    };
    let Some((bytes, _)) = doc.get_resource(&nav_id) else {
        return HashSet::new();
    };
    let dir = nav_path.parent().map(path_key).unwrap_or_default();
    let mut reader = quick_xml::Reader::from_reader(bytes.as_slice());
    let mut buf = Vec::new();
    let mut in_landmarks = 0usize;
    let mut out = HashSet::new();
    loop {
        match reader.read_event_into(&mut buf) {
            Ok(Event::Start(e)) => {
                let local = e.local_name();
                if local.as_ref() == b"nav" {
                    let landmarks = epub_type_tokens(&e).iter().any(|t| t == "landmarks");
                    in_landmarks = if landmarks { 1 } else { in_landmarks };
                } else if in_landmarks > 0 {
                    in_landmarks += 1;
                    if local.as_ref() == b"a" {
                        mark_landmark(&e, &dir, &mut out);
                    }
                }
            }
            Ok(Event::Empty(e)) if in_landmarks > 0 && e.local_name().as_ref() == b"a" => {
                mark_landmark(&e, &dir, &mut out);
            }
            Ok(Event::End(_)) if in_landmarks > 0 => in_landmarks -= 1,
            Ok(Event::Eof) | Err(_) => break,
            _ => {}
        }
        buf.clear();
    }
    out
}

fn mark_landmark(e: &quick_xml::events::BytesStart<'_>, dir: &str, out: &mut HashSet<String>) {
    if !epub_type_tokens(e)
        .iter()
        .any(|t| EXTRA_TYPES.contains(&t.as_str()))
    {
        return;
    }
    let href = e
        .attributes()
        .flatten()
        .find(|a| a.key.as_ref() == b"href")
        .map(|a| String::from_utf8_lossy(&a.value).into_owned());
    if let Some(href) = href {
        let file = href.split('#').next().unwrap_or_default();
        out.insert(crate::ebook::toc::join_href(dir, file));
    }
}
