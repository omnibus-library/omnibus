//! `AuthUser` / `AdminUser` — axum extractors that resolve a live session
//! from either the `omnibus_session` cookie (web) or an
//! `Authorization: Bearer <token>` header (mobile), then hand the handler
//! a typed view of the authenticated user.

use axum::{
    extract::FromRequestParts,
    http::{header, request::Parts, HeaderMap, StatusCode},
    response::{IntoResponse, Response},
};
use omnibus_db::auth::{self as auth_db, SessionAuthError, SessionKind};
use omnibus_shared::{OthersHighlights, UserSummary, ViewFilters};
use sqlx::SqlitePool;

use crate::http_errors::internal;

/// Authenticated user resolved from either a session cookie or a bearer
/// token. Extractor returns `401 Unauthorized` on anything that isn't a
/// live session.
#[derive(Debug, Clone)]
pub struct AuthUser {
    pub id: i64,
    pub username: String,
    pub is_admin: bool,
    pub can_upload: bool,
    pub can_edit: bool,
    pub can_download: bool,
    pub can_start_requests: bool,
    pub can_choose_request_versions: bool,
    pub kindle_email: Option<String>,
    pub display_name: Option<String>,
    pub has_avatar: bool,
    pub hidden_formats: Vec<String>,
    pub book_detail_scroll_stops: bool,
    pub stack_series: bool,
    pub share_stats: bool,
    pub others_highlights: OthersHighlights,
    pub stats_exclusions: ViewFilters,
    pub session_id: i64,
    pub session_kind: SessionKind,
    /// The admin signed in as this user, when the session is an impersonation.
    pub impersonator_id: Option<i64>,
    /// Unix seconds the session stops authenticating; `i64::MAX` when it has no expiry.
    pub session_expires_at: i64,
}

impl AuthUser {
    /// Project this extractor result to the wire-shape `UserSummary` returned by `/api/auth/me`.
    pub fn summary(&self) -> UserSummary {
        UserSummary {
            id: self.id,
            username: self.username.clone(),
            is_admin: self.is_admin,
            can_upload: self.can_upload,
            can_edit: self.can_edit,
            can_download: self.can_download,
            can_start_requests: self.can_start_requests,
            can_choose_request_versions: self.can_choose_request_versions,
            // The boot flag isn't on the session; `/api/auth/me` fills it in.
            book_requests: false,
            kindle_email: self.kindle_email.clone(),
            display_name: self.display_name.clone(),
            has_avatar: self.has_avatar,
            hidden_formats: self.hidden_formats.clone(),
            book_detail_scroll_stops: self.book_detail_scroll_stops,
            stack_series: self.stack_series,
            share_stats: self.share_stats,
            others_highlights: self.others_highlights,
            stats_exclusions: self.stats_exclusions.clone(),
            impersonation: None,
        }
    }
}

/// Admin-only wrapper. Extracting this rejects non-admin users with 403.
#[derive(Debug, Clone)]
pub struct AdminUser(pub AuthUser);

/// Pull a session token out of the request, preferring a `Bearer` header
/// over a cookie. Thin wrapper around [`auth_db::parse_session_token`].
pub(super) fn extract_token(headers: &HeaderMap) -> Option<(String, SessionKind)> {
    let authorization = headers
        .get(header::AUTHORIZATION)
        .and_then(|v| v.to_str().ok());
    let cookie_header = headers.get(header::COOKIE).and_then(|v| v.to_str().ok());
    auth_db::parse_session_token(authorization, cookie_header)
}

fn unauthorized() -> Response {
    (StatusCode::UNAUTHORIZED, "unauthorized").into_response()
}

/// Pull the session token out of a `?token=<value>` query parameter.
/// Session tokens are URL-safe base64 (no padding), so no percent-decoding
/// is needed. Used by [`MediaAuthUser`] and the `require_auth` gate for the
/// media read paths — see [`MediaAuthUser`]'s docs for why.
pub(super) fn query_token(query: Option<&str>) -> Option<String> {
    query?.split('&').find_map(|pair| {
        let (name, value) = pair.split_once('=')?;
        (name == "token" && !value.is_empty()).then(|| value.to_string())
    })
}

/// Resolve a live session from a request's cookie / bearer header. When
/// `allow_query_token` is set and no `Authorization` header is present, a
/// `?token=` query parameter is accepted as a bearer fallback.
pub(super) async fn resolve_auth_user(
    parts: &mut Parts,
    allow_query_token: bool,
) -> Result<AuthUser, Response> {
    let pool = parts
        .extensions
        .get::<SqlitePool>()
        .cloned()
        .ok_or_else(|| internal("auth extractor", "missing SqlitePool extension"))?;
    // The cookie/bearer → live-session contract (token precedence,
    // SHA-256 hashing, absolute + idle expiry, revocation) lives in
    // `auth_db::validate_session`, shared with the other session readers.
    let header_auth = parts
        .headers
        .get(header::AUTHORIZATION)
        .and_then(|v| v.to_str().ok());
    let cookie_header = parts
        .headers
        .get(header::COOKIE)
        .and_then(|v| v.to_str().ok());
    // The query token is a strict fallback: it fills in only when neither a
    // bearer header nor a session cookie is present, so a URL `?token=` can
    // never override an active cookie/bearer session.
    let has_session_creds = auth_db::parse_session_token(header_auth, cookie_header).is_some();
    let query_auth = (allow_query_token && !has_session_creds)
        .then(|| query_token(parts.uri.query()).map(|t| format!("Bearer {t}")))
        .flatten();
    let authorization = header_auth.or(query_auth.as_deref());
    match auth_db::validate_session(&pool, authorization, cookie_header).await {
        Ok((user, session)) => Ok(build_auth_user(user, session)),
        Err(SessionAuthError::Unauthenticated) => Err(unauthorized()),
        Err(SessionAuthError::Internal(e)) => Err(internal("auth extractor", e)),
    }
}

/// Assemble the extractor's `AuthUser` from a validated user + session pair.
fn build_auth_user(user: auth_db::User, session: auth_db::Session) -> AuthUser {
    AuthUser {
        id: user.id,
        username: user.username,
        is_admin: user.is_admin,
        can_upload: user.can_upload,
        can_edit: user.can_edit,
        can_download: user.can_download,
        can_start_requests: user.can_start_requests,
        can_choose_request_versions: user.can_choose_request_versions,
        kindle_email: user.kindle_email,
        display_name: user.display_name,
        has_avatar: user.has_avatar,
        hidden_formats: user.hidden_formats,
        book_detail_scroll_stops: user.book_detail_scroll_stops,
        stack_series: user.stack_series,
        share_stats: user.share_stats,
        others_highlights: user.others_highlights,
        stats_exclusions: user.stats_exclusions,
        session_id: session.id,
        session_kind: session.kind,
        impersonator_id: session.impersonator_id,
        session_expires_at: session.expires_at,
    }
}

impl<S> FromRequestParts<S> for AuthUser
where
    S: Send + Sync,
{
    type Rejection = Response;

    // The pool is read from `Extension<SqlitePool>` rather than from router
    // state so the same extractor works on every router whatever its state
    // type; the top-level router in `server/src/main.rs` installs
    // `Extension(pool)` on every request.
    async fn from_request_parts(parts: &mut Parts, _state: &S) -> Result<Self, Self::Rejection> {
        resolve_auth_user(parts, false).await
    }
}

/// Authenticated user for **media read endpoints** (`/api/covers`, `/api/thumbs`,
/// `/api/authors/{id}/photo`, direct-play audiobook parts). Identical to [`AuthUser`]
/// except it also accepts the session token from a `?token=` query parameter, the
/// only auth a mobile WebView `<img src>` / `<audio src>` fetch can carry.
/// Confined to these reads; the full API stays header/cookie-only.
#[derive(Debug, Clone)]
pub struct MediaAuthUser(pub AuthUser);

impl<S> FromRequestParts<S> for MediaAuthUser
where
    S: Send + Sync,
{
    type Rejection = Response;

    async fn from_request_parts(parts: &mut Parts, _state: &S) -> Result<Self, Self::Rejection> {
        resolve_auth_user(parts, true).await.map(MediaAuthUser)
    }
}

impl<S> FromRequestParts<S> for AdminUser
where
    S: Send + Sync,
{
    type Rejection = Response;

    async fn from_request_parts(parts: &mut Parts, state: &S) -> Result<Self, Self::Rejection> {
        let user = AuthUser::from_request_parts(parts, state).await?;
        if !user.is_admin {
            return Err((StatusCode::FORBIDDEN, "admin required").into_response());
        }
        Ok(AdminUser(user))
    }
}

#[cfg(test)]
mod tests;
