use omnibus_shared::omnisync::protocol::DocumentMatter;

use sqlx::SqlitePool;

use crate::init_db;

use super::*;

/// Add one single-part M4B to the book at `ordinal`.
async fn add_audio(
    pool: &SqlitePool,
    book_id: i64,
    name: &str,
    ordinal: i64,
    duration: f64,
) -> i64 {
    let id: i64 = sqlx::query_scalar(
        "INSERT INTO book_files (book_id, format, filename, size_bytes, mtime_epoch, scan_key, ordinal)
         VALUES (?, 'M4B', ?, 100, 1000, ?, ?) RETURNING id",
    )
    .bind(book_id)
    .bind(name)
    .bind(format!("{name}.m4b"))
    .bind(ordinal)
    .fetch_one(pool)
    .await
    .unwrap();
    sqlx::query(
        "INSERT INTO book_file_parts
            (book_file_id, ordinal, filename, size_bytes, mtime_epoch, duration_seconds)
         VALUES (?, 0, ?, 100, 1000, ?)",
    )
    .bind(id)
    .bind(name)
    .bind(duration)
    .execute(pool)
    .await
    .unwrap();
    id
}

fn doc(body_attrs: &str, text: &str) -> String {
    format!(
        r#"<?xml version="1.0" encoding="utf-8"?>
<html xmlns="http://www.w3.org/1999/xhtml" xmlns:epub="http://www.idpf.org/2007/ops">
<head><title>t</title></head>
<body {body_attrs}>
  <p>{text}</p>
  <p>A second   paragraph, with  spacing.</p>
</body>
</html>"#
    )
}

fn fixture_epub(tag: &str) -> std::path::PathBuf {
    let dir = crate::test_support::make_test_dir(tag);
    let path = dir.join("book.epub");
    let (copyright, one, notes, two) = (
        doc(r#"epub:type="copyright-page""#, "Copyright 1886."),
        doc("", "It was a dark and stormy night."),
        doc(r#"epub:type="endnotes""#, "1. A note."),
        doc("", "Morning came at last."),
    );
    std::fs::write(
        &path,
        crate::test_support::build_test_epub_with_nav(
            &[
                ("copyright.xhtml", copyright.as_str()),
                ("one.xhtml", one.as_str()),
                ("notes.xhtml", notes.as_str()),
                ("two.xhtml", two.as_str()),
            ],
            &[("One", "one.xhtml"), ("Two", "two.xhtml")],
        ),
    )
    .unwrap();
    path
}

#[test]
fn read_documents_drops_notes_and_marks_front_matter() {
    let path = fixture_epub("omnisync_manifest_docs");
    let docs = read_documents(&path).unwrap();
    let summary: Vec<(i64, DocumentMatter)> =
        docs.iter().map(|d| (d.spine_index, d.matter)).collect();
    assert_eq!(
        summary,
        vec![
            (0, DocumentMatter::Extra),
            (1, DocumentMatter::Body),
            (3, DocumentMatter::Body),
        ]
    );
    assert!(docs[1].text.starts_with("It was a dark and stormy night."));
}

#[tokio::test]
async fn manifest_offsets_match_spine_stats_ruler() {
    let path = fixture_epub("omnisync_manifest_ruler");
    let structure = crate::ebook::toc::extract_structure_from_path(&path)
        .unwrap()
        .unwrap();
    for d in read_documents(&path).unwrap() {
        let stat = &structure.spine[d.spine_index as usize];
        assert_eq!(
            d.text.chars().count() as i64,
            stat.visible_chars,
            "spine {} text and ruler disagree",
            d.spine_index
        );
    }
}

#[tokio::test]
async fn manifest_falls_back_to_one_stream_when_chapters_do_not_pair() {
    let pool = init_db("sqlite::memory:").await.unwrap();
    let path = fixture_epub("omnisync_manifest_stream");
    let dir = path.parent().unwrap();
    sqlx::query("INSERT INTO scan_roots (path, display_name) VALUES (?, 'lib')")
        .bind(dir.to_str().unwrap())
        .execute(&pool)
        .await
        .unwrap();
    let book_id: i64 = sqlx::query_scalar(
        "INSERT INTO books (uuid, scan_key, library_id, path, title, sort)
         SELECT 'm-uuid', 'book.epub', id, '', 'M', 'm' FROM scan_roots RETURNING id",
    )
    .fetch_one(&pool)
    .await
    .unwrap();
    let epub: i64 = sqlx::query_scalar(
        "INSERT INTO book_files (book_id, format, filename, size_bytes, mtime_epoch, scan_key)
         VALUES (?, 'EPUB', 'book', 1, 1, 'book.epub') RETURNING id",
    )
    .bind(book_id)
    .fetch_one(&pool)
    .await
    .unwrap();
    let structure = crate::ebook::toc::extract_structure_from_path(&path)
        .unwrap()
        .unwrap();
    crate::epub_structure::replace_structure(&pool, epub, &structure)
        .await
        .unwrap();
    let a = add_audio(&pool, book_id, "a0", 0, 60.0).await;
    let b = add_audio(&pool, book_id, "a1", 1, 40.0).await;

    let manifest = build_manifest(&pool, book_id, epub, &[a, b]).await.unwrap();

    assert!(manifest.chapters.is_empty());
    let audio: Vec<(i64, f64)> = manifest
        .audio
        .iter()
        .map(|f| (f.book_file_id, f.start_seconds))
        .collect();
    assert_eq!(audio, vec![(a, 0.0), (b, 60.0)]);
    assert!(manifest.audio[1].parts[0].path.ends_with("a1"));
}

#[test]
fn read_documents_marks_gutenberg_licence_header_and_footer_as_extra() {
    let dir = crate::test_support::make_test_dir("omnisync_manifest_gutenberg");
    let path = dir.join("pg.epub");
    let boilerplate = |id: &str| {
        format!(
            r#"<?xml version="1.0" encoding="utf-8"?>
<html xmlns="http://www.w3.org/1999/xhtml"><head><title>t</title></head>
<body><div class="container" id="{id}"><p>The Project Gutenberg eBook of a book.</p></div></body></html>"#
        )
    };
    let (header, story, footer) = (
        boilerplate("pg-machine-header"),
        doc("", "Once upon a time."),
        boilerplate("pg-footer"),
    );
    std::fs::write(
        &path,
        crate::test_support::build_test_epub(&[
            ("header.xhtml", header.as_str()),
            ("story.xhtml", story.as_str()),
            ("footer.xhtml", footer.as_str()),
        ]),
    )
    .unwrap();

    let matter: Vec<DocumentMatter> = read_documents(&path)
        .unwrap()
        .iter()
        .map(|d| d.matter)
        .collect();

    assert_eq!(
        matter,
        vec![
            DocumentMatter::Extra,
            DocumentMatter::Body,
            DocumentMatter::Extra
        ]
    );
}

#[tokio::test]
async fn build_manifest_fails_when_the_epub_file_is_gone() {
    let pool = init_db("sqlite::memory:").await.unwrap();
    let err = build_manifest(&pool, 1, 1, &[]).await.unwrap_err();
    assert!(err.to_string().contains("EPUB file is gone"), "{err:#}");
}
