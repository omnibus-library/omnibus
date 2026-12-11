//! Dev tool: build the Omnisync aligner manifest for any EPUB and its audio
//! files, the way the server does, and print it as JSON. Indexes the files
//! with the real scanners into an in-memory database (audio parts and
//! chapters, then the EPUB's spine and chapters as the worker's backfill would) from a scratch copy, files them under one book, and runs the real
//! `build_manifest`, so text offsets and chapter pairs are what a server
//! would hand `omnisync align`. Paths in the output are the originals.
//!
//! ```text
//! cargo run -q -p omnibus-db --example omnisync_manifest -- book.epub 01.mp3 02.mp3 > manifest.json
//! ```

use std::collections::HashMap;
use std::path::{Path, PathBuf};

use anyhow::Context;
use omnibus_db::indexer::{reindex, reindex_audiobooks};
use omnibus_db::omnisync::build_manifest;
use omnibus_db::pool::init_db;

#[tokio::main]
async fn main() -> anyhow::Result<()> {
    let args: Vec<PathBuf> = std::env::args().skip(1).map(PathBuf::from).collect();
    let Some((epub, audio)) = args.split_first().filter(|(_, a)| !a.is_empty()) else {
        anyhow::bail!("usage: omnisync_manifest <book.epub> <audio file>…");
    };
    let work = tempfile::tempdir()?;
    let (ebooks, audiobooks) = (work.path().join("ebooks"), work.path().join("audiobooks"));
    let mut originals = HashMap::new();
    link(epub, &ebooks.join("Book"), &mut originals)?;
    for a in audio {
        link(a, &audiobooks.join("Book"), &mut originals)?;
    }

    let pool = init_db("sqlite::memory:").await?;
    reindex(&pool, &ebooks.to_string_lossy()).await?;
    reindex_audiobooks(&pool, &audiobooks.to_string_lossy()).await?;
    let (book_id, epub_id) = one_file(&pool, "format = 'EPUB'").await?;
    // The scan leaves the EPUB's spine and chapters to a worker backfill; do it here.
    let structure = omnibus_db::ebook::toc::extract_structure_from_path(epub)?
        .context("the EPUB has no readable spine")?;
    omnibus_db::epub_structure::replace_structure(&pool, epub_id, &structure).await?;
    // The scanners file each format as its own book; join them as a merge would.
    sqlx::query("UPDATE book_files SET book_id = ? WHERE format <> 'EPUB'")
        .bind(book_id)
        .execute(&pool)
        .await?;
    let audio_ids: Vec<i64> = sqlx::query_scalar(
        "SELECT id FROM book_files WHERE book_id = ? AND format <> 'EPUB' ORDER BY ordinal, id",
    )
    .bind(book_id)
    .fetch_all(&pool)
    .await?;
    let mut manifest = build_manifest(&pool, book_id, epub_id, &audio_ids).await?;
    for part in manifest.audio.iter_mut().flat_map(|a| a.parts.iter_mut()) {
        let name = Path::new(&part.path)
            .file_name()
            .map(|n| n.to_string_lossy().into_owned());
        if let Some(original) = name.and_then(|n| originals.get(&n)) {
            part.path = original.to_string_lossy().into_owned();
        }
    }
    eprintln!(
        "omnisync_manifest: {} documents, {} audio files, {} chapter pairs",
        manifest.documents.len(),
        manifest.audio.len(),
        manifest.chapters.len()
    );
    println!("{}", serde_json::to_string(&manifest)?);
    Ok(())
}

/// Hard-link `file` into `dir` (copy it across filesystems; the scanners
/// skip symlinks), remembering its absolute path by file name.
fn link(file: &Path, dir: &Path, originals: &mut HashMap<String, PathBuf>) -> anyhow::Result<()> {
    let abs = std::fs::canonicalize(file).with_context(|| format!("{}", file.display()))?;
    let name = abs
        .file_name()
        .context("a file name")?
        .to_string_lossy()
        .into_owned();
    std::fs::create_dir_all(dir)?;
    if std::fs::hard_link(&abs, dir.join(&name)).is_err() {
        std::fs::copy(&abs, dir.join(&name))?;
    }
    originals.insert(name, abs);
    Ok(())
}

/// The `(book_id, book_file_id)` of the one file matching `filter`.
async fn one_file(pool: &sqlx::SqlitePool, filter: &str) -> anyhow::Result<(i64, i64)> {
    sqlx::query_as(&format!(
        "SELECT book_id, id FROM book_files WHERE {filter} LIMIT 1"
    ))
    .fetch_optional(pool)
    .await?
    .context("the scanner didn't index the EPUB")
}
