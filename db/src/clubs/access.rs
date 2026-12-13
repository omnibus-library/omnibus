//! The one club access resolver: who the caller is to a club (owner, member,
//! invitee, an admin outside it, or nobody) and what that lets them do. Checks
//! the `clubs_enabled` switch first, so a disabled server answers the same
//! everywhere.

use omnibus_shared::{ClubRole, ClubVisibility};
use sqlx::SqlitePool;

use crate::settings::clubs_enabled;
use crate::Viewer;

use super::ClubError;

/// The caller's resolved relation to one club.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub struct ClubAccess {
    pub club_id: i64,
    pub owner_user_id: i64,
    pub visibility: ClubVisibility,
    pub role: ClubRole,
    pub is_admin: bool,
}

impl ClubAccess {
    /// Owner or member.
    pub fn is_member(&self) -> bool {
        matches!(self.role, ClubRole::Owner | ClubRole::Member)
    }

    /// The owner's powers: the owner, or any server admin.
    pub fn can_manage(&self) -> bool {
        self.role == ClubRole::Owner || self.is_admin
    }

    /// Fail with [`ClubError::Forbidden`] unless the caller holds the owner's powers.
    pub fn require_manage(&self) -> Result<(), ClubError> {
        if self.can_manage() {
            Ok(())
        } else {
            Err(ClubError::Forbidden)
        }
    }

    /// Fail with [`ClubError::Forbidden`] unless the caller is a member or an admin.
    pub fn require_member_or_admin(&self) -> Result<(), ClubError> {
        if self.is_member() || self.is_admin {
            Ok(())
        } else {
            Err(ClubError::Forbidden)
        }
    }
}

/// Fail with [`ClubError::Disabled`] while an admin has turned clubs off.
pub async fn ensure_enabled(pool: &SqlitePool) -> Result<(), ClubError> {
    if clubs_enabled(pool).await? {
        Ok(())
    } else {
        Err(ClubError::Disabled)
    }
}

/// Resolve `viewer`'s access to `club_id`. A missing club, and a private club
/// the viewer is neither in, invited to nor an admin of, are both `NotFound`.
pub async fn resolve(
    pool: &SqlitePool,
    viewer: Viewer,
    club_id: i64,
) -> Result<ClubAccess, ClubError> {
    ensure_enabled(pool).await?;
    let row: Option<(i64, String, i64, i64)> = sqlx::query_as(
        "SELECT c.owner_user_id, c.visibility,
                EXISTS(SELECT 1 FROM club_members m WHERE m.club_id = c.id AND m.user_id = ?2),
                EXISTS(SELECT 1 FROM club_invitations i
                       WHERE i.club_id = c.id AND i.invitee_user_id = ?2)
         FROM clubs c WHERE c.id = ?1",
    )
    .bind(club_id)
    .bind(viewer.user_id)
    .fetch_optional(pool)
    .await?;
    let Some((owner_user_id, visibility, is_member, is_invited)) = row else {
        return Err(ClubError::NotFound("club"));
    };
    let role = role_for(viewer, owner_user_id, is_member != 0, is_invited != 0);
    let visibility = ClubVisibility::from_db(&visibility);
    if visibility == ClubVisibility::Private && role == ClubRole::None {
        return Err(ClubError::NotFound("club"));
    }
    Ok(ClubAccess {
        club_id,
        owner_user_id,
        visibility,
        role,
        is_admin: viewer.is_admin,
    })
}

/// The strongest relation wins: owner, member, invitee, then admin.
pub fn role_for(viewer: Viewer, owner_user_id: i64, is_member: bool, is_invited: bool) -> ClubRole {
    if owner_user_id == viewer.user_id {
        ClubRole::Owner
    } else if is_member {
        ClubRole::Member
    } else if is_invited {
        ClubRole::Invitee
    } else if viewer.is_admin {
        ClubRole::Admin
    } else {
        ClubRole::None
    }
}
