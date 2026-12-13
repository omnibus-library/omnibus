//! Club writes: create, edit, join, leave, remove a member, hand over
//! ownership and delete. Each resolves the caller's access first; the owner
//! is always a member, so every write that moves ownership or membership
//! keeps that true inside one transaction.

use omnibus_shared::{Club, ClubVisibility, CreateClubRequest, UpdateClubRequest};
use sqlx::SqlitePool;

use crate::Viewer;

use super::access::{ensure_enabled, resolve};
use super::read::get_club;
use super::ClubError;

/// Create a club owned by `viewer`, who becomes its first member.
pub async fn create_club(
    pool: &SqlitePool,
    viewer: Viewer,
    req: &CreateClubRequest,
) -> Result<Club, ClubError> {
    ensure_enabled(pool).await?;
    req.validate().map_err(ClubError::Invalid)?;
    let mut tx = pool.begin().await?;
    let id: i64 = sqlx::query_scalar(
        "INSERT INTO clubs (name, description, visibility, owner_user_id)
         VALUES (?, ?, ?, ?) RETURNING id",
    )
    .bind(req.name.trim())
    .bind(req.description.as_deref().unwrap_or("").trim())
    .bind(req.visibility.as_str())
    .bind(viewer.user_id)
    .fetch_one(&mut *tx)
    .await?;
    sqlx::query("INSERT INTO club_members (club_id, user_id) VALUES (?, ?)")
        .bind(id)
        .bind(viewer.user_id)
        .execute(&mut *tx)
        .await?;
    tx.commit().await?;
    get_club(pool, viewer, id).await
}

/// Change a club's name, description or visibility. Owner or admin only.
pub async fn update_club(
    pool: &SqlitePool,
    viewer: Viewer,
    club_id: i64,
    req: &UpdateClubRequest,
) -> Result<Club, ClubError> {
    resolve(pool, viewer, club_id).await?.require_manage()?;
    req.validate().map_err(ClubError::Invalid)?;
    sqlx::query(
        "UPDATE clubs SET
            name        = COALESCE(?, name),
            description = COALESCE(?, description),
            visibility  = COALESCE(?, visibility),
            updated_at  = strftime('%s','now')
         WHERE id = ?",
    )
    .bind(req.name.as_deref().map(str::trim))
    .bind(req.description.as_deref().map(str::trim))
    .bind(req.visibility.map(ClubVisibility::as_str))
    .bind(club_id)
    .execute(pool)
    .await?;
    get_club(pool, viewer, club_id).await
}

/// Join an open club. Joining one you're already in changes nothing; a private
/// club takes an invitation instead.
pub async fn join_club(pool: &SqlitePool, viewer: Viewer, club_id: i64) -> Result<(), ClubError> {
    let access = resolve(pool, viewer, club_id).await?;
    if access.is_member() {
        return Ok(());
    }
    if access.visibility == ClubVisibility::Private {
        return Err(ClubError::Invalid(
            "this club is private: it takes an invitation to join".into(),
        ));
    }
    add_member(pool, club_id, viewer.user_id).await
}

/// Leave a club. The owner can't, until they hand ownership on or delete it.
pub async fn leave_club(pool: &SqlitePool, viewer: Viewer, club_id: i64) -> Result<(), ClubError> {
    let access = resolve(pool, viewer, club_id).await?;
    if access.owner_user_id == viewer.user_id {
        return Err(ClubError::Invalid(
            "hand ownership to another member or delete the club before leaving".into(),
        ));
    }
    if !access.is_member() {
        return Err(ClubError::NotFound("membership"));
    }
    delete_member(pool, club_id, viewer.user_id).await
}

/// Remove `member_id` from a club. Owner or admin only, and never the owner.
pub async fn remove_member(
    pool: &SqlitePool,
    viewer: Viewer,
    club_id: i64,
    member_id: i64,
) -> Result<(), ClubError> {
    let access = resolve(pool, viewer, club_id).await?;
    access.require_manage()?;
    if member_id == access.owner_user_id {
        return Err(ClubError::Invalid(
            "the owner can't be removed; hand ownership on first".into(),
        ));
    }
    if !is_member(pool, club_id, member_id).await? {
        return Err(ClubError::NotFound("member"));
    }
    delete_member(pool, club_id, member_id).await
}

/// Make `new_owner_id`, already a member, the club's owner. The former owner
/// stays a member. Owner or admin only.
pub async fn transfer_ownership(
    pool: &SqlitePool,
    viewer: Viewer,
    club_id: i64,
    new_owner_id: i64,
) -> Result<(), ClubError> {
    resolve(pool, viewer, club_id).await?.require_manage()?;
    // One statement, so a member leaving mid-request can't end up owning it.
    let moved = sqlx::query(
        "UPDATE clubs SET owner_user_id = ?1, updated_at = strftime('%s','now')
         WHERE id = ?2
           AND EXISTS(SELECT 1 FROM club_members WHERE club_id = ?2 AND user_id = ?1)",
    )
    .bind(new_owner_id)
    .bind(club_id)
    .execute(pool)
    .await?;
    if moved.rows_affected() == 0 {
        return Err(ClubError::Invalid("only a member can own the club".into()));
    }
    Ok(())
}

/// Delete a club with its members and invitations. Owner or admin only.
pub async fn delete_club(pool: &SqlitePool, viewer: Viewer, club_id: i64) -> Result<(), ClubError> {
    resolve(pool, viewer, club_id).await?.require_manage()?;
    sqlx::query("DELETE FROM clubs WHERE id = ?")
        .bind(club_id)
        .execute(pool)
        .await?;
    Ok(())
}

/// Add a member and drop any invitation they still had to the club.
pub async fn add_member(pool: &SqlitePool, club_id: i64, user_id: i64) -> Result<(), ClubError> {
    let mut tx = pool.begin().await?;
    sqlx::query("INSERT OR IGNORE INTO club_members (club_id, user_id) VALUES (?, ?)")
        .bind(club_id)
        .bind(user_id)
        .execute(&mut *tx)
        .await?;
    sqlx::query("DELETE FROM club_invitations WHERE club_id = ? AND invitee_user_id = ?")
        .bind(club_id)
        .bind(user_id)
        .execute(&mut *tx)
        .await?;
    tx.commit().await?;
    Ok(())
}

/// Whether `user_id` is in the club.
pub async fn is_member(pool: &SqlitePool, club_id: i64, user_id: i64) -> Result<bool, ClubError> {
    Ok(sqlx::query_scalar(
        "SELECT EXISTS(SELECT 1 FROM club_members WHERE club_id = ? AND user_id = ?)",
    )
    .bind(club_id)
    .bind(user_id)
    .fetch_one(pool)
    .await?)
}

async fn delete_member(pool: &SqlitePool, club_id: i64, user_id: i64) -> Result<(), ClubError> {
    sqlx::query("DELETE FROM club_members WHERE club_id = ? AND user_id = ?")
        .bind(club_id)
        .bind(user_id)
        .execute(pool)
        .await?;
    Ok(())
}
