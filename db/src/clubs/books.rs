//! A club's books: starting and finishing the current book, the history, and
//! the up-next list members suggest into and the owner orders. A club book
//! must have a library record — a file, a physical copy or a wishlist entry —
//! or already be in that club's history or up next, and is stored by its
//! canonical uuid, which a merge retargets.

use std::collections::HashMap;

use omnibus_shared::{ClubBook, ClubPerson, ClubSuggestion, EbookMetadata};
use sqlx::{Row, SqlitePool};

use crate::books::{get_books_by_ids_projected, BooksError, Projection};
use crate::Viewer;

use super::access::resolve;
use super::ClubError;

/// Cap on the past books a club page lists.
const PAST_BOOKS_LIMIT: i64 = 500;

/// Start `book_uuid` as the club's current book, taking it off up next. Owner or
/// admin only, and only while the club has no current book.
pub async fn start_book(
    pool: &SqlitePool,
    viewer: Viewer,
    club_id: i64,
    book_uuid: &str,
) -> Result<(), ClubError> {
    resolve(pool, viewer, club_id).await?.require_manage()?;
    let uuid = library_book_uuid(pool, club_id, book_uuid).await?;
    let mut tx = pool.begin().await?;
    let started =
        sqlx::query("INSERT INTO club_books (club_id, book_uuid, started_by) VALUES (?, ?, ?)")
            .bind(club_id)
            .bind(&uuid)
            .bind(viewer.user_id)
            .execute(&mut *tx)
            .await;
    match started {
        Ok(_) => {}
        // The partial unique index is the "one current book" rule.
        Err(sqlx::Error::Database(e)) if e.is_unique_violation() => {
            return Err(ClubError::Invalid(
                "finish the current book before starting another".into(),
            ));
        }
        Err(e) => return Err(e.into()),
    }
    sqlx::query("DELETE FROM club_suggestions WHERE club_id = ? AND book_uuid = ?")
        .bind(club_id)
        .bind(&uuid)
        .execute(&mut *tx)
        .await?;
    tx.commit().await?;
    Ok(())
}

/// Finish the club's current book, moving it to the history. Owner or admin only.
pub async fn finish_book(pool: &SqlitePool, viewer: Viewer, club_id: i64) -> Result<(), ClubError> {
    resolve(pool, viewer, club_id).await?.require_manage()?;
    let done = sqlx::query(
        "UPDATE club_books SET finished_at = strftime('%s','now')
         WHERE club_id = ? AND finished_at IS NULL",
    )
    .bind(club_id)
    .execute(pool)
    .await?;
    if done.rows_affected() == 0 {
        return Err(ClubError::NotFound("current book"));
    }
    Ok(())
}

/// Add `book_uuid` to the end of the club's up-next list. Any member, or an
/// admin; a book already on the list, or the one being read, is refused.
pub async fn suggest_book(
    pool: &SqlitePool,
    viewer: Viewer,
    club_id: i64,
    book_uuid: &str,
) -> Result<(), ClubError> {
    resolve(pool, viewer, club_id)
        .await?
        .require_member_or_admin()?;
    let uuid = library_book_uuid(pool, club_id, book_uuid).await?;
    let current: bool = sqlx::query_scalar(
        "SELECT EXISTS(SELECT 1 FROM club_books
                       WHERE club_id = ? AND book_uuid = ? AND finished_at IS NULL)",
    )
    .bind(club_id)
    .bind(&uuid)
    .fetch_one(pool)
    .await?;
    if current {
        return Err(ClubError::Invalid("the club is reading it now".into()));
    }
    let added = sqlx::query(
        "INSERT OR IGNORE INTO club_suggestions (club_id, book_uuid, suggested_by, position)
         VALUES (?1, ?2, ?3,
                 (SELECT COALESCE(MAX(position), -1) + 1 FROM club_suggestions WHERE club_id = ?1))",
    )
    .bind(club_id)
    .bind(&uuid)
    .bind(viewer.user_id)
    .execute(pool)
    .await?;
    if added.rows_affected() == 0 {
        return Err(ClubError::Invalid("it's already on up next".into()));
    }
    Ok(())
}

/// Take `book_uuid` off up next. A member may remove their own suggestion; the
/// owner or an admin may remove any.
pub async fn remove_suggestion(
    pool: &SqlitePool,
    viewer: Viewer,
    club_id: i64,
    book_uuid: &str,
) -> Result<(), ClubError> {
    let access = resolve(pool, viewer, club_id).await?;
    access.require_member_or_admin()?;
    let uuid = canonical_uuid(pool, book_uuid).await?;
    let author: Option<Option<i64>> = sqlx::query_scalar(
        "SELECT suggested_by FROM club_suggestions WHERE club_id = ? AND book_uuid = ?",
    )
    .bind(club_id)
    .bind(&uuid)
    .fetch_optional(pool)
    .await?;
    let Some(author) = author else {
        return Err(ClubError::NotFound("suggestion"));
    };
    if !access.can_manage() && author != Some(viewer.user_id) {
        return Err(ClubError::Forbidden);
    }
    sqlx::query("DELETE FROM club_suggestions WHERE club_id = ? AND book_uuid = ?")
        .bind(club_id)
        .bind(&uuid)
        .execute(pool)
        .await?;
    Ok(())
}

/// Put the up-next list in the order `book_uuids` gives, which must name every
/// book on it exactly once. Owner or admin only.
pub async fn reorder_suggestions(
    pool: &SqlitePool,
    viewer: Viewer,
    club_id: i64,
    book_uuids: &[String],
) -> Result<(), ClubError> {
    resolve(pool, viewer, club_id).await?.require_manage()?;
    let mut wanted = Vec::with_capacity(book_uuids.len());
    for uuid in book_uuids {
        wanted.push(canonical_uuid(pool, uuid).await?);
    }
    let mut tx = pool.begin().await?;
    let listed: Vec<String> =
        sqlx::query_scalar("SELECT book_uuid FROM club_suggestions WHERE club_id = ?")
            .bind(club_id)
            .fetch_all(&mut *tx)
            .await?;
    let mut sorted_wanted = wanted.clone();
    sorted_wanted.sort();
    sorted_wanted.dedup();
    let mut sorted_listed = listed;
    sorted_listed.sort();
    if sorted_wanted.len() != wanted.len() || sorted_wanted != sorted_listed {
        return Err(ClubError::Invalid(
            "the order must name every book on up next exactly once".into(),
        ));
    }
    for (position, uuid) in wanted.iter().enumerate() {
        sqlx::query("UPDATE club_suggestions SET position = ? WHERE club_id = ? AND book_uuid = ?")
            .bind(position as i64)
            .bind(club_id)
            .bind(uuid)
            .execute(&mut *tx)
            .await?;
    }
    tx.commit().await?;
    Ok(())
}

/// The club's current book, if it has one.
pub async fn current_book(pool: &SqlitePool, club_id: i64) -> Result<Option<ClubBook>, ClubError> {
    Ok(club_books(pool, club_id, true, 1).await?.pop())
}

/// The uuid of the club's current book, if it has one.
pub async fn current_book_uuid(
    pool: &SqlitePool,
    club_id: i64,
) -> Result<Option<String>, ClubError> {
    Ok(sqlx::query_scalar(
        "SELECT book_uuid FROM club_books WHERE club_id = ? AND finished_at IS NULL",
    )
    .bind(club_id)
    .fetch_optional(pool)
    .await?)
}

/// The club's finished books, the latest first.
pub async fn past_books(pool: &SqlitePool, club_id: i64) -> Result<Vec<ClubBook>, ClubError> {
    club_books(pool, club_id, false, PAST_BOOKS_LIMIT).await
}

/// How many books the club has finished.
pub async fn books_read(pool: &SqlitePool, club_id: i64) -> Result<i64, ClubError> {
    Ok(sqlx::query_scalar(
        "SELECT COUNT(*) FROM club_books WHERE club_id = ? AND finished_at IS NOT NULL",
    )
    .bind(club_id)
    .fetch_one(pool)
    .await?)
}

/// The up-next list in order.
pub async fn up_next(pool: &SqlitePool, club_id: i64) -> Result<Vec<ClubSuggestion>, ClubError> {
    let rows = sqlx::query(
        "SELECT b.id AS book_id, u.id AS user_id,
                COALESCE(u.display_name, u.username) AS name,
                EXISTS(SELECT 1 FROM user_avatars a WHERE a.user_id = u.id) AS has_avatar
         FROM club_suggestions s
         JOIN books b ON b.uuid = s.book_uuid
         LEFT JOIN users u ON u.id = s.suggested_by
         WHERE s.club_id = ?
         ORDER BY s.position, s.id",
    )
    .bind(club_id)
    .fetch_all(pool)
    .await?;
    let ids: Vec<i64> = rows
        .iter()
        .map(|r| r.try_get("book_id"))
        .collect::<Result<_, _>>()?;
    let mut books = books_by_id(pool, &ids).await?;
    let mut out = Vec::with_capacity(rows.len());
    for r in &rows {
        let Some(book) = books.remove(&r.try_get::<i64, _>("book_id")?) else {
            continue;
        };
        let suggested_by = match r.try_get::<Option<i64>, _>("user_id")? {
            Some(user_id) => Some(ClubPerson {
                user_id,
                name: r.try_get("name")?,
                has_avatar: r.try_get::<i64, _>("has_avatar")? != 0,
            }),
            None => None,
        };
        out.push(ClubSuggestion { book, suggested_by });
    }
    Ok(out)
}

/// The club's current book (`current`) or finished books, newest first.
async fn club_books(
    pool: &SqlitePool,
    club_id: i64,
    current: bool,
    limit: i64,
) -> Result<Vec<ClubBook>, ClubError> {
    let rows: Vec<(i64, i64, Option<i64>)> = sqlx::query_as(
        "SELECT b.id, cb.started_at, cb.finished_at
         FROM club_books cb
         JOIN books b ON b.uuid = cb.book_uuid
         WHERE cb.club_id = ?1 AND (cb.finished_at IS NULL) = ?2
         ORDER BY COALESCE(cb.finished_at, cb.started_at) DESC, cb.id DESC
         LIMIT ?3",
    )
    .bind(club_id)
    .bind(current)
    .bind(limit)
    .fetch_all(pool)
    .await?;
    let ids: Vec<i64> = rows.iter().map(|(id, _, _)| *id).collect();
    let books = books_by_id(pool, &ids).await?;
    Ok(rows
        .into_iter()
        .filter_map(|(id, started_at, finished_at)| {
            // The map holds one copy per id; a book read twice needs it twice.
            let book = books.get(&id)?.clone();
            Some(ClubBook {
                book,
                started_at,
                finished_at,
            })
        })
        .collect())
}

async fn books_by_id(
    pool: &SqlitePool,
    ids: &[i64],
) -> Result<HashMap<i64, EbookMetadata>, ClubError> {
    let mut unique = ids.to_vec();
    unique.sort_unstable();
    unique.dedup();
    Ok(get_books_by_ids_projected(pool, &unique, Projection::List)
        .await
        .map_err(books_error)?
        .into_iter()
        .map(|b| (b.id, b))
        .collect())
}

/// The canonical uuid of a book with a file, physical copy or wishlist entry, or
/// already in club `club_id`'s history or up next; `NotFound` otherwise.
async fn library_book_uuid(
    pool: &SqlitePool,
    club_id: i64,
    book_uuid: &str,
) -> Result<String, ClubError> {
    let uuid = canonical_uuid(pool, book_uuid).await?;
    let held: bool = sqlx::query_scalar(
        "SELECT EXISTS(SELECT 1 FROM book_files f JOIN books b ON b.id = f.book_id WHERE b.uuid = ?1)
             OR EXISTS(SELECT 1 FROM physical_copies WHERE book_uuid = ?1)
             OR EXISTS(SELECT 1 FROM wishlist_entries WHERE book_uuid = ?1)
             OR EXISTS(SELECT 1 FROM club_books WHERE club_id = ?2 AND book_uuid = ?1)
             OR EXISTS(SELECT 1 FROM club_suggestions WHERE club_id = ?2 AND book_uuid = ?1)",
    )
    .bind(&uuid)
    .bind(club_id)
    .fetch_one(pool)
    .await?;
    if held {
        Ok(uuid)
    } else {
        Err(ClubError::NotFound("book"))
    }
}

/// The surviving uuid for `book_uuid`, following merges; `NotFound` when unknown.
async fn canonical_uuid(pool: &SqlitePool, book_uuid: &str) -> Result<String, ClubError> {
    crate::resolve_canonical_book_uuid(pool, book_uuid)
        .await
        .map_err(books_error)?
        .ok_or(ClubError::NotFound("book"))
}

/// Fold a [`BooksError`] into the club error space.
pub fn books_error(e: BooksError) -> ClubError {
    match e {
        BooksError::Db(inner) => ClubError::Sqlx(inner),
        other => ClubError::Sqlx(sqlx::Error::Decode(other.to_string().into())),
    }
}
