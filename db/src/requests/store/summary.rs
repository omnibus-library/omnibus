//! How many requests are in each state, for one reader or for everyone, so the Requests
//! widget can draw its pie without listing every request.

use omnibus_shared::{RequestState, RequestSummary};
use sqlx::{QueryBuilder, Row, SqlitePool};

use super::RequestError;

/// How far back a cancellation still counts, in seconds.
const CANCELLED_WINDOW_SECS: i64 = 30 * 24 * 60 * 60;

/// The requests by `user_id`, or every reader's when `None`, counted by state as of `now`
/// (Unix seconds). As in [`super::list`], a request whose book is gone isn't counted.
pub async fn summary(
    pool: &SqlitePool,
    user_id: Option<i64>,
    now: i64,
) -> Result<RequestSummary, RequestError> {
    let mut query = QueryBuilder::new(
        "SELECT q.state, COUNT(*) AS n
           FROM book_requests q
           JOIN books b ON b.uuid = q.book_uuid
          WHERE (q.state != 'cancelled' OR q.updated_at >= ",
    );
    query.push_bind(now - CANCELLED_WINDOW_SECS).push(")");
    // Only when set, so the planner can take the reader index.
    if let Some(user) = user_id {
        query.push(" AND q.user_id = ").push_bind(user);
    }
    let rows = query
        .push(" GROUP BY q.state")
        .build()
        .fetch_all(pool)
        .await?;
    let mut counts = RequestSummary::default();
    for row in &rows {
        let Some(state) = RequestState::from_db(row.try_get("state")?) else {
            continue;
        };
        let n: i64 = row.try_get("n")?;
        match state {
            RequestState::Looking => counts.looking = n,
            RequestState::Choose => counts.choose = n,
            RequestState::Chosen => counts.chosen = n,
            RequestState::OnItsWay => counts.on_its_way = n,
            RequestState::Ready => counts.ready = n,
            RequestState::Stuck => counts.stuck = n,
            RequestState::Cancelled => counts.cancelled = n,
        }
    }
    Ok(counts)
}
