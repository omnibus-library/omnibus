//! Club invitations: a member invites a reader, the reader accepts or
//! declines, and the inviter or the club's owner can cancel one still
//! waiting. An invitation never makes anyone a member on its own.

use omnibus_shared::{ClubInvitation, ClubPerson};
use sqlx::{Row, SqlitePool};

use crate::Viewer;

use super::access::{ensure_enabled, resolve};
use super::read::{summary_from_row, with_books, SUMMARY_COLUMNS, SUMMARY_FROM};
use super::write::{add_member, is_member};
use super::ClubError;

/// Invite `invitee_id` to a club. Any member, or an admin, may invite; a reader
/// already in the club or already invited is refused.
pub async fn invite(
    pool: &SqlitePool,
    viewer: Viewer,
    club_id: i64,
    invitee_id: i64,
) -> Result<(), ClubError> {
    resolve(pool, viewer, club_id)
        .await?
        .require_member_or_admin()?;
    let exists: bool = sqlx::query_scalar("SELECT EXISTS(SELECT 1 FROM users WHERE id = ?)")
        .bind(invitee_id)
        .fetch_one(pool)
        .await?;
    if !exists {
        return Err(ClubError::NotFound("reader"));
    }
    if is_member(pool, club_id, invitee_id).await? {
        return Err(ClubError::Invalid("they're already in this club".into()));
    }
    let inserted = sqlx::query(
        "INSERT OR IGNORE INTO club_invitations (club_id, invitee_user_id, inviter_user_id)
         VALUES (?, ?, ?)",
    )
    .bind(club_id)
    .bind(invitee_id)
    .bind(viewer.user_id)
    .execute(pool)
    .await?;
    if inserted.rows_affected() == 0 {
        return Err(ClubError::Invalid("they're already invited".into()));
    }
    Ok(())
}

/// Withdraw the invitation `invitee_id` hasn't answered. Its inviter, the
/// owner or an admin may.
pub async fn cancel_invitation(
    pool: &SqlitePool,
    viewer: Viewer,
    club_id: i64,
    invitee_id: i64,
) -> Result<(), ClubError> {
    let access = resolve(pool, viewer, club_id).await?;
    access.require_member_or_admin()?;
    let inviter: Option<Option<i64>> = sqlx::query_scalar(
        "SELECT inviter_user_id FROM club_invitations WHERE club_id = ? AND invitee_user_id = ?",
    )
    .bind(club_id)
    .bind(invitee_id)
    .fetch_optional(pool)
    .await?;
    let Some(inviter) = inviter else {
        return Err(ClubError::NotFound("invitation"));
    };
    if !access.can_manage() && inviter != Some(viewer.user_id) {
        return Err(ClubError::Forbidden);
    }
    delete_invitation(pool, club_id, invitee_id).await
}

/// The invitations waiting for `viewer`'s answer, newest first.
pub async fn my_invitations(
    pool: &SqlitePool,
    viewer: Viewer,
) -> Result<Vec<ClubInvitation>, ClubError> {
    ensure_enabled(pool).await?;
    let sql = format!(
        "SELECT {SUMMARY_COLUMNS}, ci.created_at AS invited_at, inv.id AS inviter_id,
                COALESCE(inv.display_name, inv.username) AS inviter_name,
                EXISTS(SELECT 1 FROM user_avatars a WHERE a.user_id = inv.id) AS inviter_has_avatar
         {SUMMARY_FROM}
         JOIN club_invitations ci ON ci.club_id = c.id AND ci.invitee_user_id = ?1
         LEFT JOIN users inv ON inv.id = ci.inviter_user_id
         ORDER BY ci.created_at DESC, ci.id DESC"
    );
    let rows = sqlx::query(&sql)
        .bind(viewer.user_id)
        .fetch_all(pool)
        .await?;
    let invitations = rows
        .iter()
        .map(|r| {
            let inviter_id: Option<i64> = r.try_get("inviter_id")?;
            let invited_by = match inviter_id {
                Some(user_id) => Some(ClubPerson {
                    user_id,
                    name: r.try_get("inviter_name")?,
                    has_avatar: r.try_get::<i64, _>("inviter_has_avatar")? != 0,
                }),
                None => None,
            };
            Ok(ClubInvitation {
                club: summary_from_row(r, viewer)?,
                invited_by,
                invited_at: r.try_get("invited_at")?,
            })
        })
        .collect::<Result<Vec<_>, ClubError>>()?;
    let mut out = Vec::with_capacity(invitations.len());
    for mut invitation in invitations {
        invitation.club = with_books(pool, invitation.club).await?;
        out.push(invitation);
    }
    Ok(out)
}

/// Accept (join) or decline (drop) `viewer`'s invitation to a club.
pub async fn answer_invitation(
    pool: &SqlitePool,
    viewer: Viewer,
    club_id: i64,
    accept: bool,
) -> Result<(), ClubError> {
    ensure_enabled(pool).await?;
    let invited: bool = sqlx::query_scalar(
        "SELECT EXISTS(SELECT 1 FROM club_invitations WHERE club_id = ? AND invitee_user_id = ?)",
    )
    .bind(club_id)
    .bind(viewer.user_id)
    .fetch_one(pool)
    .await?;
    if !invited {
        return Err(ClubError::NotFound("invitation"));
    }
    if accept {
        add_member(pool, club_id, viewer.user_id).await
    } else {
        delete_invitation(pool, club_id, viewer.user_id).await
    }
}

async fn delete_invitation(
    pool: &SqlitePool,
    club_id: i64,
    invitee_id: i64,
) -> Result<(), ClubError> {
    sqlx::query("DELETE FROM club_invitations WHERE club_id = ? AND invitee_user_id = ?")
        .bind(club_id)
        .bind(invitee_id)
        .execute(pool)
        .await?;
    Ok(())
}
