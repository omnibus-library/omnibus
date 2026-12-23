//! Create a fileless book from external metadata — a `books` row with a
//! durable uuid, author links, identifiers, and a cover, but no `book_files`.
//! Used when a scanned/manually-entered physical book isn't in the library yet.

use omnibus_shared::text_fold::fold_for_match;
use sqlx::{SqlitePool, Transaction};

use super::{PhysicalError, PHYSICAL_LIBRARY_PATH};
use crate::covers::write_cover_file;
use crate::helpers::mint_uuid;
use crate::normalize::{author_sort_key, normalize_author, normalize_title};
use crate::pubdate::normalize_pubdate;

/// A cover image for a fileless book: the source `mime` plus raw bytes.
pub struct FilelessCover {
    pub mime: String,
    pub bytes: Vec<u8>,
}

/// External metadata for a physical-only book. `pubdate` is the date as the
/// provider reported it — [`create_fileless_book`] reduces it to the year or
/// ISO date `books.pubdate` holds for scanned books, so a locale-formatted
/// `8/4/2015` never lands in the column. There is no page-count column yet,
/// so page data is not persisted here.
pub struct FilelessBook {
    pub title: String,
    pub authors: Vec<String>,
    pub isbn: Option<String>,
    pub pubdate: Option<String>,
    pub description: Option<String>,
    pub cover: Option<FilelessCover>,
}

/// Create a fileless book and return its minted uuid. Inserts the `books` row
/// under the synthetic Physical scan root, links each author, writes an `ISBN`
/// identifier when present, and indexes it, all in one transaction. The cover
/// file follows the commit; a write failure removes the row again.
pub async fn create_fileless_book(
    pool: &SqlitePool,
    book: FilelessBook,
) -> Result<String, PhysicalError> {
    let mut tx = pool.begin().await?;
    let created = create_fileless_book_in_tx(&mut tx, book).await?;
    crate::sync::upsert_fts(&mut tx, created.id).await?;
    tx.commit().await?;
    if let Err(e) = created.write_cover() {
        sqlx::query("DELETE FROM books WHERE id = ?")
            .bind(created.id)
            .execute(pool)
            .await?;
        return Err(e.into());
    }
    created.refresh_accent(pool).await;
    Ok(created.uuid)
}

/// A fileless book just inserted on a caller's transaction, with the cover it
/// still owes the disk.
pub(crate) struct CreatedFileless {
    pub(crate) id: i64,
    pub(crate) uuid: String,
    cover: Option<FilelessCover>,
}

impl CreatedFileless {
    /// Write the cover file. Called after the transaction commits, so a rolled-back
    /// mint leaves no file behind and the blocking write holds no database lock.
    pub(crate) fn write_cover(&self) -> std::io::Result<()> {
        match &self.cover {
            Some(cover) => write_cover_file(&self.uuid, &cover.mime, &cover.bytes),
            None => Ok(()),
        }
    }

    /// [`Self::write_cover`] for a book that stays whatever happens: a failed
    /// write is logged and the book is unmarked as covered.
    pub(crate) async fn settle_cover(&self, pool: &SqlitePool) {
        let Err(e) = self.write_cover() else {
            self.refresh_accent(pool).await;
            return;
        };
        tracing::warn!(uuid = %self.uuid, error = %e, "cover write failed; book left without it");
        if let Err(e) = sqlx::query("UPDATE books SET has_cover = 0 WHERE id = ?")
            .bind(self.id)
            .execute(pool)
            .await
        {
            tracing::warn!(uuid = %self.uuid, error = %e, "could not unmark the missing cover");
        }
    }

    /// Give the book the color of the cover just written. Best-effort: the color is
    /// cosmetic and the book is already saved, so a failure is logged.
    async fn refresh_accent(&self, pool: &SqlitePool) {
        if self.cover.is_none() {
            return;
        }
        if let Err(e) = crate::covers::refresh_accent(pool, self.id).await {
            tracing::warn!(uuid = %self.uuid, error = %e, "could not set the book's color from its cover");
        }
    }
}

/// [`create_fileless_book`]'s insert on the caller's transaction, so more of the
/// book's rows can land in the same commit. The caller indexes the book and, once
/// committed, writes the cover through the returned [`CreatedFileless`].
pub(crate) async fn create_fileless_book_in_tx(
    tx: &mut Transaction<'_, sqlx::Sqlite>,
    book: FilelessBook,
) -> Result<CreatedFileless, PhysicalError> {
    let library_id = ensure_physical_library(tx).await?;
    let uuid = mint_uuid();
    let has_cover = i64::from(book.cover.is_some());
    // Surname-first sort key (#2342), matching the scanned write path.
    let author_sort = book.authors.first().map(|a| author_sort_key(a));
    let author_norm = book.authors.first().and_then(|a| normalize_author(a));
    let pubdate = book.pubdate.as_deref().and_then(normalize_pubdate);

    let book_id = sqlx::query_scalar::<_, i64>(
        // path is NOT NULL but meaningless for a fileless book (empty string);
        // scan_key stays NULL so the reindex diff never sees this row.
        "INSERT INTO books
            (uuid, library_id, path, title, sort, author_sort, pubdate, has_cover,
             description, title_norm, author_norm, timestamp, last_modified)
         VALUES (?1, ?2, '', ?3, ?3, ?4, ?5, ?6, ?7, ?8, ?9,
                 strftime('%s','now'), strftime('%s','now'))
         RETURNING id",
    )
    .bind(&uuid)
    .bind(library_id)
    .bind(&book.title)
    .bind(&author_sort)
    .bind(&pubdate)
    .bind(has_cover)
    .bind(&book.description)
    .bind(normalize_title(&book.title))
    .bind(&author_norm)
    .fetch_one(&mut **tx)
    .await?;

    link_authors(tx, book_id, &book.authors).await?;

    if let Some(isbn) = book.isbn.as_deref().filter(|s| !s.is_empty()) {
        sqlx::query(
            "INSERT OR IGNORE INTO book_identifiers (book_id, scheme, value)
             VALUES (?1, 'ISBN', ?2)",
        )
        .bind(book_id)
        .bind(isbn)
        .execute(&mut **tx)
        .await?;
    }

    Ok(CreatedFileless {
        id: book_id,
        uuid,
        cover: book.cover,
    })
}

/// Ensure the synthetic Physical scan root exists and return its id. Idempotent
/// — recreates the row if a prior orphan-prune swept it while no physical book
/// referenced it.
async fn ensure_physical_library(
    tx: &mut Transaction<'_, sqlx::Sqlite>,
) -> Result<i64, sqlx::Error> {
    sqlx::query(
        "INSERT INTO scan_roots (path, display_name) VALUES (?1, 'Physical')
         ON CONFLICT(path) DO NOTHING",
    )
    .bind(PHYSICAL_LIBRARY_PATH)
    .execute(&mut **tx)
    .await?;
    sqlx::query_scalar::<_, i64>("SELECT id FROM scan_roots WHERE path = ?1")
        .bind(PHYSICAL_LIBRARY_PATH)
        .fetch_one(&mut **tx)
        .await
}

/// Resolve-or-insert every author and link them to the book in position order,
/// deduplicated by first occurrence and batched in chunks (mirrors
/// `db/src/sync/books/shared.rs`).
async fn link_authors(
    tx: &mut Transaction<'_, sqlx::Sqlite>,
    book_id: i64,
    authors: &[String],
) -> Result<(), sqlx::Error> {
    // Dedup in Rust before querying: row order of a multi-row `INSERT OR
    // IGNORE` isn't guaranteed, so the winning position would be arbitrary.
    let mut seen = std::collections::HashSet::new();
    let entries: Vec<(&str, i64)> = authors
        .iter()
        .map(String::as_str)
        .enumerate()
        .filter(|(_, name)| seen.insert(*name))
        .map(|(position, name)| (name, position as i64))
        .collect();
    if entries.is_empty() {
        return Ok(());
    }

    // 2 binds/row for the author insert, 1 (book_id) + 2/row for the link
    // insert; 400 keeps both comfortably under SQLite's 999-param cap.
    for chunk in entries.chunks(400) {
        let author_rows = std::iter::repeat_n("(?, ?)", chunk.len())
            .collect::<Vec<_>>()
            .join(", ");
        let insert_sql =
            format!("INSERT OR IGNORE INTO authors (name, name_norm) VALUES {author_rows}");
        let mut insert_q = sqlx::query(&insert_sql);
        for (name, _) in chunk {
            insert_q = insert_q.bind(*name).bind(fold_for_match(name));
        }
        insert_q.execute(&mut **tx).await?;

        let link_rows = std::iter::repeat_n("(?, ?)", chunk.len())
            .collect::<Vec<_>>()
            .join(", ");
        let link_sql = format!(
            "INSERT OR IGNORE INTO books_authors_link (book, author, position)
             SELECT ?, a.id, v.column2
             FROM (VALUES {link_rows}) AS v
             JOIN authors a ON a.name = v.column1"
        );
        let mut link_q = sqlx::query(&link_sql).bind(book_id);
        for (name, position) in chunk {
            link_q = link_q.bind(*name).bind(*position);
        }
        link_q.execute(&mut **tx).await?;
    }
    Ok(())
}
