//! Login, and re-checking a signed-in account's password, on one shared lockout ledger.

use sqlx::{Row, SqlitePool};

use super::password::{hash_password, verify_password};
use super::users::unlock_user;
use super::{now_unix, row_to_user, AuthError, AuthResult, User};

/// Lockout schedule (minutes), keyed on the number of prior lockouts. After
/// 5 failed attempts in any window we consult this table for the next
/// `locked_until`.
pub(crate) const LOCKOUT_MIN_AFTER: i64 = 5;
pub(crate) const LOCKOUT_DURATION_SECS: i64 = 15 * 60;
/// How many attempts inside a lock window may still learn the lock exists.
pub const LOCKOUT_DISCLOSURE_ATTEMPTS: i64 = 3;

/// Sentinel PHC string used when the username is unknown, so we still
/// spend ~250ms in argon2 verify and don't leak username existence via
/// response-timing. Generated lazily on first miss; an argon2 failure
/// here is surfaced as `AuthError::Crypto` rather than crashing every
/// subsequent login.
fn sentinel_hash() -> AuthResult<&'static str> {
    use std::sync::OnceLock;
    static HASH: OnceLock<String> = OnceLock::new();
    if let Some(h) = HASH.get() {
        return Ok(h.as_str());
    }
    let hashed = hash_password("__timing_equalizer_not_a_real_password__")?;
    // The first racer wins; either the inserted value or the value already
    // present is fine because both are valid PHC strings for the same
    // sentinel password.
    Ok(HASH.get_or_init(|| hashed).as_str())
}

/// Verify a login attempt. On success returns the user; on failure returns a
/// generic `InvalidCredentials`, the same for an unknown username, a wrong
/// password, and a wrong password on a locked account. Lockout is disclosed
/// (`AuthError::AccountLocked`) only to a caller with the correct password, and
/// only for the first `LOCKOUT_DISCLOSURE_ATTEMPTS` attempts in the window.
pub async fn verify_login(pool: &SqlitePool, username: &str, password: &str) -> AuthResult<User> {
    let row = sqlx::query(
        "SELECT u.id, u.username, u.password_hash, u.is_admin, u.can_upload, u.can_edit,
                u.can_download, u.can_start_requests, u.can_choose_request_versions, u.kindle_email,
                u.display_name, u.hidden_formats,
                u.book_detail_scroll_stops, u.stack_series, u.share_stats,
                u.others_highlights, u.stats_exclusions,
                EXISTS(SELECT 1 FROM user_avatars a WHERE a.user_id = u.id) AS has_avatar,
                u.locked_until
         FROM users u WHERE u.username = ? COLLATE NOCASE",
    )
    .bind(username)
    .fetch_optional(pool)
    .await?;

    let now = now_unix();

    let Some(row) = row else {
        // Equalize timing against the found-user path. A sentinel-hash
        // failure here is treated as `AuthError::Crypto` (500) — better
        // than swallowing it and silently leaking timing info.
        let _ = verify_password(password, sentinel_hash()?);
        return Err(AuthError::InvalidCredentials);
    };

    let user_id: i64 = row.get("id");
    let phc: String = row.get("password_hash");
    let locked_until: Option<i64> = row.get("locked_until");

    if let Some(until) = locked_until.filter(|until| *until > now) {
        // A wrong password answers `InvalidCredentials` — no username
        // oracle. Attempts are counted but the window never moves, so an
        // attacker can't extend someone else's lockout. Past the
        // disclosure cap even the right password answers generically, so
        // the window itself can't be brute-forced. The attempt is reserved
        // atomically (`RETURNING` the post-increment count) so a batch of
        // concurrent guesses cannot all read the same pre-cap value.
        let ok = verify_password(password, &phc)?;
        let attempts: i64 = sqlx::query_scalar(
            "UPDATE users SET failed_login_count = failed_login_count + 1 \
             WHERE id = ? RETURNING failed_login_count",
        )
        .bind(user_id)
        .fetch_one(pool)
        .await?;
        if ok && attempts <= LOCKOUT_MIN_AFTER + LOCKOUT_DISCLOSURE_ATTEMPTS {
            return Err(AuthError::AccountLocked { until_unix: until });
        }
        return Err(AuthError::InvalidCredentials);
    }

    if !verify_password(password, &phc)? {
        record_failed_attempt(pool, user_id, now).await?;
        return Err(AuthError::InvalidCredentials);
    }
    // A row deleted since the read is a vanished account: the generic answer, never a 404.
    match unlock_user(pool, user_id).await {
        Err(AuthError::UserNotFound) => return Err(AuthError::InvalidCredentials),
        other => other?,
    }

    Ok(row_to_user(&row))
}

/// Check a signed-in account's password. Unlike `verify_login` there is no
/// username to hide, so a locked account answers `AccountLocked` whatever
/// the password: it is neither checked nor counted, and the window never moves.
pub async fn confirm_password(pool: &SqlitePool, user_id: i64, password: &str) -> AuthResult<()> {
    let row = sqlx::query("SELECT password_hash, locked_until FROM users WHERE id = ?")
        .bind(user_id)
        .fetch_optional(pool)
        .await?
        .ok_or(AuthError::UserNotFound)?;

    let now = now_unix();
    let phc: String = row.get("password_hash");
    let locked_until: Option<i64> = row.get("locked_until");
    if let Some(until) = locked_until.filter(|until| *until > now) {
        return Err(AuthError::AccountLocked { until_unix: until });
    }

    if !verify_password(password, &phc)? {
        record_failed_attempt(pool, user_id, now).await?;
        return Err(AuthError::InvalidCredentials);
    }
    unlock_user(pool, user_id).await
}

/// Count one wrong password, in one statement so concurrent guesses each count. The count
/// restarts once a stored lock has elapsed, and reaching `LOCKOUT_MIN_AFTER` locks the account;
/// a lock still live is neither moved nor cleared.
async fn record_failed_attempt(pool: &SqlitePool, user_id: i64, now: i64) -> AuthResult<()> {
    sqlx::query(
        "UPDATE users SET
            failed_login_count = CASE WHEN locked_until <= ?1 THEN 1 ELSE failed_login_count + 1 END,
            locked_until = CASE
                WHEN locked_until > ?1 THEN locked_until
                WHEN (CASE WHEN locked_until <= ?1 THEN 1 ELSE failed_login_count + 1 END) >= ?2
                    THEN ?1 + ?3
                ELSE NULL
            END
         WHERE id = ?4",
    )
    .bind(now)
    .bind(LOCKOUT_MIN_AFTER)
    .bind(LOCKOUT_DURATION_SECS)
    .bind(user_id)
    .execute(pool)
    .await?;
    Ok(())
}

#[cfg(test)]
mod tests;
