//! Public links to one reader's review. A link is a random token naming one
//! `reviews` row, and whoever holds it can read that review's stars and text,
//! never its notes, along with who wrote it. One link per review: sharing again
//! hands back the same token, so the reader can copy it as often as they like.
//!
//! A link lasts until the reader stops sharing, deletes the review, or leaves
//! it holding only notes; the first two go through here or the foreign key's
//! cascade, the last through [`unshare_in`] from `update_review`. Whether a link
//! resolves at all is the server's call, which serves them only while an admin
//! has set a public URL.

use base64::engine::{general_purpose::URL_SAFE_NO_PAD, Engine as _};
use sqlx::{Row, SqlitePool};

use crate::journals::markdown;
use crate::resolve_canonical_book_uuid;

#[cfg(test)]
mod tests;

/// Failure space for sharing a review.
#[derive(Debug, thiserror::Error)]
pub enum ShareError {
    #[error("book not found")]
    BookNotFound,
    #[error("your review has no stars or text to share")]
    NothingToShare,
    #[error(transparent)]
    Sqlx(#[from] sqlx::Error),
}

impl From<super::ReviewError> for ShareError {
    fn from(e: super::ReviewError) -> Self {
        match e {
            super::ReviewError::BookNotFound => Self::BookNotFound,
            super::ReviewError::Sqlx(inner) => Self::Sqlx(inner),
        }
    }
}

/// A shared review as the public page shows it: no notes, no reader id.
#[derive(Debug, Clone, PartialEq)]
pub struct SharedReview {
    /// The reviewer's display name, or their username when they have none.
    pub reviewer: String,
    /// The book the review is of, as it is now (a merge moves the review with it).
    pub book_uuid: String,
    /// The rating in half stars, from 1 to 10. `None` for a review with no stars.
    pub half_stars: Option<i64>,
    pub body_md: Option<String>,
    pub body_html: Option<String>,
    pub spoiler: bool,
    /// When the stars, text or spoiler flag last changed, in Unix seconds.
    pub updated_at: i64,
}

/// A fresh link token: 16 bytes from the OS CSPRNG, base64url without padding.
pub fn new_token() -> Result<String, getrandom::Error> {
    let mut bytes = [0u8; 16];
    getrandom::fill(&mut bytes)?;
    Ok(URL_SAFE_NO_PAD.encode(bytes))
}

/// The token of the reader's link to their review of a book, or `None` when they
/// haven't shared it (or the book is unknown).
pub async fn get_share_token(
    pool: &SqlitePool,
    user_id: i64,
    book_uuid: &str,
) -> Result<Option<String>, ShareError> {
    let Some(canonical) = resolve_canonical_book_uuid(pool, book_uuid)
        .await
        .map_err(super::ReviewError::from)?
    else {
        return Ok(None);
    };
    Ok(sqlx::query_scalar(
        "SELECT s.token FROM review_shares s JOIN reviews r ON r.id = s.review_id
          WHERE r.user_id = ? AND r.book_uuid = ?",
    )
    .bind(user_id)
    .bind(&canonical)
    .fetch_optional(pool)
    .await?)
}

/// Share the reader's review of a book and return its link's token: the one it
/// already has, else `fresh`, which the caller mints with [`new_token`].
/// Errors with `NothingToShare` when they have no review with stars or text.
pub async fn share_review(
    pool: &SqlitePool,
    user_id: i64,
    book_uuid: &str,
    fresh: &str,
) -> Result<String, ShareError> {
    let canonical = resolve_canonical_book_uuid(pool, book_uuid)
        .await
        .map_err(super::ReviewError::from)?
        .ok_or(ShareError::BookNotFound)?;
    // BEGIN IMMEDIATE, as `update_review` does, so a concurrent edit can't empty the
    // review between the check and the insert.
    let mut tx = pool.begin_with("BEGIN IMMEDIATE").await?;
    let review_id: Option<i64> = sqlx::query_scalar(
        "SELECT id FROM reviews
          WHERE user_id = ? AND book_uuid = ?
            AND (half_stars IS NOT NULL OR body_md IS NOT NULL)",
    )
    .bind(user_id)
    .bind(&canonical)
    .fetch_optional(&mut *tx)
    .await?;
    let review_id = review_id.ok_or(ShareError::NothingToShare)?;
    sqlx::query(
        "INSERT INTO review_shares (review_id, token) VALUES (?, ?)
         ON CONFLICT(review_id) DO NOTHING",
    )
    .bind(review_id)
    .bind(fresh)
    .execute(&mut *tx)
    .await?;
    let token = sqlx::query_scalar("SELECT token FROM review_shares WHERE review_id = ?")
        .bind(review_id)
        .fetch_one(&mut *tx)
        .await?;
    tx.commit().await?;
    Ok(token)
}

/// Stop sharing the reader's review of a book: its link stops working for good,
/// and sharing again mints a new one. A no-op when it isn't shared.
pub async fn unshare_review(
    pool: &SqlitePool,
    user_id: i64,
    book_uuid: &str,
) -> Result<(), ShareError> {
    let Some(canonical) = resolve_canonical_book_uuid(pool, book_uuid)
        .await
        .map_err(super::ReviewError::from)?
    else {
        return Ok(());
    };
    let mut conn = pool.acquire().await?;
    unshare_in(&mut conn, user_id, &canonical).await?;
    Ok(())
}

/// Drop the link of the reader's review of `canonical`, on a connection the caller
/// may hold a transaction on.
pub(super) async fn unshare_in(
    conn: &mut sqlx::SqliteConnection,
    user_id: i64,
    canonical: &str,
) -> Result<(), sqlx::Error> {
    sqlx::query(
        "DELETE FROM review_shares
          WHERE review_id = (SELECT id FROM reviews WHERE user_id = ? AND book_uuid = ?)",
    )
    .bind(user_id)
    .bind(canonical)
    .execute(conn)
    .await?;
    Ok(())
}

/// The review a link token names, or `None` for a token that names nothing: never
/// minted, stopped, or of a review that has lost its stars and text or whose book
/// is gone. The page answers every one of those the same way.
pub async fn load_shared_review(
    pool: &SqlitePool,
    token: &str,
) -> Result<Option<SharedReview>, ShareError> {
    let row = sqlx::query(
        "SELECT r.book_uuid, COALESCE(u.display_name, u.username) AS reviewer,
                r.half_stars, r.body_md, r.spoiler, r.updated_at
           FROM review_shares s
           JOIN reviews r ON r.id = s.review_id
           JOIN users u ON u.id = r.user_id
          WHERE s.token = ?
            AND (r.half_stars IS NOT NULL OR r.body_md IS NOT NULL)
            AND EXISTS (SELECT 1 FROM books b WHERE b.uuid = r.book_uuid)",
    )
    .bind(token)
    .fetch_optional(pool)
    .await?;
    let Some(row) = row else {
        return Ok(None);
    };
    let body_md: Option<String> = row.try_get("body_md")?;
    Ok(Some(SharedReview {
        reviewer: row.try_get("reviewer")?,
        book_uuid: row.try_get("book_uuid")?,
        half_stars: row.try_get("half_stars")?,
        body_html: body_md.as_deref().map(markdown::render),
        body_md,
        spoiler: row.try_get("spoiler")?,
        updated_at: row.try_get("updated_at")?,
    }))
}
