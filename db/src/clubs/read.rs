//! Club reads: the caller's clubs, the open clubs they could join, one club in
//! full, and the readers a member could invite. Summaries share one SELECT so
//! every list names the owner and counts members the same way.

use omnibus_shared::text_fold::fold_for_match;
use omnibus_shared::{
    Club, ClubMember, ClubPendingInvitation, ClubPerson, ClubRole, ClubSummary, ClubVisibility,
    CLUB_INVITE_QUERY_MAX_LEN,
};
use sqlx::{sqlite::SqliteRow, Row, SqlitePool};

use crate::Viewer;

use super::access::{ensure_enabled, resolve, role_for};
use super::books::{books_read, current_book, past_books, up_next};
use super::progress::member_progress;
use super::ClubError;

/// Cap on the open clubs listed, and on the readers an invite search returns.
const OPEN_CLUBS_LIMIT: i64 = 200;
const INVITABLE_LIMIT: usize = 20;

/// The summary columns, read over [`SUMMARY_FROM`]; `?1` is the viewer.
pub const SUMMARY_COLUMNS: &str = "c.id, c.name, c.description, c.visibility,
        c.owner_user_id, c.created_at,
        COALESCE(o.display_name, o.username) AS owner_name,
        EXISTS(SELECT 1 FROM user_avatars a WHERE a.user_id = o.id) AS owner_has_avatar,
        (SELECT COUNT(*) FROM club_members m WHERE m.club_id = c.id) AS member_count,
        EXISTS(SELECT 1 FROM club_members m WHERE m.club_id = c.id AND m.user_id = ?1) AS is_member,
        EXISTS(SELECT 1 FROM club_invitations i
               WHERE i.club_id = c.id AND i.invitee_user_id = ?1) AS is_invited";

/// `clubs c` joined to its owner `o`.
pub const SUMMARY_FROM: &str = "FROM clubs c JOIN users o ON o.id = c.owner_user_id";

/// The clubs `viewer` belongs to, by name.
pub async fn list_my_clubs(
    pool: &SqlitePool,
    viewer: Viewer,
) -> Result<Vec<ClubSummary>, ClubError> {
    ensure_enabled(pool).await?;
    let sql = format!(
        "SELECT {SUMMARY_COLUMNS} {SUMMARY_FROM}
         WHERE EXISTS(SELECT 1 FROM club_members m WHERE m.club_id = c.id AND m.user_id = ?1)
         ORDER BY c.name COLLATE NOCASE, c.id"
    );
    let rows = sqlx::query(&sql)
        .bind(viewer.user_id)
        .fetch_all(pool)
        .await?;
    let summaries = rows
        .iter()
        .map(|r| summary_from_row(r, viewer))
        .collect::<Result<Vec<_>, _>>()?;
    all_with_books(pool, summaries).await
}

/// Open clubs `viewer` isn't in, the busiest first. Private clubs never appear.
pub async fn list_open_clubs(
    pool: &SqlitePool,
    viewer: Viewer,
) -> Result<Vec<ClubSummary>, ClubError> {
    ensure_enabled(pool).await?;
    let sql = format!(
        "SELECT {SUMMARY_COLUMNS} {SUMMARY_FROM}
         WHERE c.visibility = 'open'
           AND NOT EXISTS(SELECT 1 FROM club_members m WHERE m.club_id = c.id AND m.user_id = ?1)
         ORDER BY member_count DESC, c.name COLLATE NOCASE, c.id
         LIMIT ?2"
    );
    let rows = sqlx::query(&sql)
        .bind(viewer.user_id)
        .bind(OPEN_CLUBS_LIMIT)
        .fetch_all(pool)
        .await?;
    let summaries = rows
        .iter()
        .map(|r| summary_from_row(r, viewer))
        .collect::<Result<Vec<_>, _>>()?;
    all_with_books(pool, summaries).await
}

/// One club in full, as `viewer` may see it. Pending invitations are listed
/// only to members and admins; an invitee or an outsider previewing an open
/// club sees the members alone.
pub async fn get_club(pool: &SqlitePool, viewer: Viewer, club_id: i64) -> Result<Club, ClubError> {
    let access = resolve(pool, viewer, club_id).await?;
    let summary = with_books(pool, summary(pool, viewer, club_id).await?).await?;
    let members = members(pool, club_id).await?;
    let invitations = if access.is_member() || access.is_admin {
        pending_invitations(pool, club_id).await?
    } else {
        Vec::new()
    };
    Ok(Club {
        summary,
        members,
        invitations,
        past_books: past_books(pool, club_id).await?,
        up_next: up_next(pool, club_id).await?,
    })
}

/// Readers `viewer` could invite to the club: everyone on the server who isn't
/// a member or already invited, matching `q` on name or username.
pub async fn invitable_users(
    pool: &SqlitePool,
    viewer: Viewer,
    club_id: i64,
    q: Option<&str>,
) -> Result<Vec<ClubPerson>, ClubError> {
    resolve(pool, viewer, club_id)
        .await?
        .require_member_or_admin()?;
    let needle: String = q
        .unwrap_or("")
        .trim()
        .chars()
        .take(CLUB_INVITE_QUERY_MAX_LEN)
        .collect();
    let needle = fold_for_match(&needle);
    // Matched in Rust: SQLite's LOWER and LIKE fold ASCII only, so "Élise" would miss.
    let rows = sqlx::query(
        "SELECT u.id, u.username, u.display_name,
                EXISTS(SELECT 1 FROM user_avatars a WHERE a.user_id = u.id) AS has_avatar
         FROM users u
         WHERE NOT EXISTS(SELECT 1 FROM club_members m WHERE m.club_id = ?1 AND m.user_id = u.id)
           AND NOT EXISTS(SELECT 1 FROM club_invitations i
                          WHERE i.club_id = ?1 AND i.invitee_user_id = u.id)",
    )
    .bind(club_id)
    .fetch_all(pool)
    .await?;
    let mut found = Vec::new();
    for r in &rows {
        let username: String = r.try_get("username")?;
        let display_name: Option<String> = r.try_get("display_name")?;
        let matches = fold_for_match(&username).contains(&needle)
            || display_name
                .as_deref()
                .is_some_and(|d| fold_for_match(d).contains(&needle));
        if matches {
            let name = display_name.unwrap_or(username);
            let person = ClubPerson {
                user_id: r.try_get("id")?,
                has_avatar: r.try_get::<i64, _>("has_avatar")? != 0,
                name,
            };
            found.push((fold_for_match(&person.name), person));
        }
    }
    // Sorted on the fold, not NOCASE, so "Élise" sits among the E's before the cap.
    found.sort_by(|(a, pa), (b, pb)| a.cmp(b).then(pa.user_id.cmp(&pb.user_id)));
    found.truncate(INVITABLE_LIMIT);
    Ok(found.into_iter().map(|(_, p)| p).collect())
}

/// One club's summary as `viewer` sees it, with no access check.
pub async fn summary(
    pool: &SqlitePool,
    viewer: Viewer,
    club_id: i64,
) -> Result<ClubSummary, ClubError> {
    let sql = format!("SELECT {SUMMARY_COLUMNS} {SUMMARY_FROM} WHERE c.id = ?2");
    let row = sqlx::query(&sql)
        .bind(viewer.user_id)
        .bind(club_id)
        .fetch_optional(pool)
        .await?
        .ok_or(ClubError::NotFound("club"))?;
    summary_from_row(&row, viewer)
}

/// Build a [`ClubSummary`] from a row holding [`SUMMARY_COLUMNS`].
pub fn summary_from_row(r: &SqliteRow, viewer: Viewer) -> Result<ClubSummary, ClubError> {
    let owner_user_id: i64 = r.try_get("owner_user_id")?;
    let is_member = r.try_get::<i64, _>("is_member")? != 0;
    let is_invited = r.try_get::<i64, _>("is_invited")? != 0;
    Ok(ClubSummary {
        id: r.try_get("id")?,
        name: r.try_get("name")?,
        description: r.try_get("description")?,
        visibility: ClubVisibility::from_db(&r.try_get::<String, _>("visibility")?),
        owner: ClubPerson {
            user_id: owner_user_id,
            name: r.try_get("owner_name")?,
            has_avatar: r.try_get::<i64, _>("owner_has_avatar")? != 0,
        },
        member_count: r.try_get("member_count")?,
        your_role: role_for(viewer, owner_user_id, is_member, is_invited),
        created_at: r.try_get("created_at")?,
        current_book: None,
        books_read: 0,
        progress: Vec::new(),
    })
}

/// Fill a summary's current book and history count, and the members' progress
/// when the viewer is a member.
pub async fn with_books(
    pool: &SqlitePool,
    mut summary: ClubSummary,
) -> Result<ClubSummary, ClubError> {
    summary.current_book = current_book(pool, summary.id).await?;
    summary.books_read = books_read(pool, summary.id).await?;
    let uuid = summary
        .current_book
        .as_ref()
        .and_then(|b| b.book.unique_identifier.clone());
    if let Some(uuid) = uuid {
        if matches!(summary.your_role, ClubRole::Owner | ClubRole::Member) {
            summary.progress = member_progress(pool, summary.id, &uuid).await?;
        }
    }
    Ok(summary)
}

/// [`with_books`] over a list.
pub async fn all_with_books(
    pool: &SqlitePool,
    summaries: Vec<ClubSummary>,
) -> Result<Vec<ClubSummary>, ClubError> {
    let mut out = Vec::with_capacity(summaries.len());
    for summary in summaries {
        out.push(with_books(pool, summary).await?);
    }
    Ok(out)
}

async fn members(pool: &SqlitePool, club_id: i64) -> Result<Vec<ClubMember>, ClubError> {
    let rows = sqlx::query(
        "SELECT u.id, COALESCE(u.display_name, u.username) AS name,
                EXISTS(SELECT 1 FROM user_avatars a WHERE a.user_id = u.id) AS has_avatar,
                (u.id = c.owner_user_id) AS is_owner, m.joined_at
         FROM club_members m
         JOIN users u ON u.id = m.user_id
         JOIN clubs c ON c.id = m.club_id
         WHERE m.club_id = ?
         ORDER BY is_owner DESC, m.joined_at, u.id",
    )
    .bind(club_id)
    .fetch_all(pool)
    .await?;
    rows.iter()
        .map(|r| {
            Ok(ClubMember {
                person: ClubPerson {
                    user_id: r.try_get("id")?,
                    name: r.try_get("name")?,
                    has_avatar: r.try_get::<i64, _>("has_avatar")? != 0,
                },
                is_owner: r.try_get::<i64, _>("is_owner")? != 0,
                joined_at: r.try_get("joined_at")?,
            })
        })
        .collect()
}

async fn pending_invitations(
    pool: &SqlitePool,
    club_id: i64,
) -> Result<Vec<ClubPendingInvitation>, ClubError> {
    let rows = sqlx::query(
        "SELECT u.id, COALESCE(u.display_name, u.username) AS name,
                EXISTS(SELECT 1 FROM user_avatars a WHERE a.user_id = u.id) AS has_avatar,
                i.inviter_user_id, i.created_at
         FROM club_invitations i
         JOIN users u ON u.id = i.invitee_user_id
         WHERE i.club_id = ?
         ORDER BY i.created_at, i.id",
    )
    .bind(club_id)
    .fetch_all(pool)
    .await?;
    rows.iter()
        .map(|r| {
            Ok(ClubPendingInvitation {
                person: ClubPerson {
                    user_id: r.try_get("id")?,
                    name: r.try_get("name")?,
                    has_avatar: r.try_get::<i64, _>("has_avatar")? != 0,
                },
                invited_by: r.try_get("inviter_user_id")?,
                invited_at: r.try_get("created_at")?,
            })
        })
        .collect()
}
