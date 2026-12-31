//! Per-reader curation — read status and review — across a merge and its
//! undo. The merge settles a per-reader collision by *deleting* a row, so undo
//! can only put each book back if the merge recorded both sides first; this
//! module is that record and its replay.
//!
//! A read status is one value, so the newer row simply wins. A review holds
//! several, so [`settle_reviews`] first folds the source's into the target's
//! field by field: stars from the later rating, text and its spoiler flag from
//! the side that has text (the newer review's when both do), and both sides'
//! private notes, the newer's first. Notes are never dropped, even when joined
//! they pass `REVIEW_TEXT_MAX_LEN`. No date another reader sees is taken from
//! a side holding only notes.

use std::collections::HashSet;

use serde::{Deserialize, Serialize};
use sqlx::Transaction;

use crate::journals::markdown::IMAGE_URL_PREFIX;

use super::MergeError;

#[cfg(test)]
mod tests;

/// A `book_read_status` row without its book or surrogate id. Snapshots written
/// before the automatic mark existed lack `auto_started`, read as explicit, and
/// ones from before reads were recorded lack the summary columns and the choice.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize, sqlx::FromRow)]
pub(super) struct ReadStatusRow {
    pub user_id: i64,
    pub status: String,
    pub updated_at: i64,
    pub finished_at: Option<i64>,
    #[serde(default)]
    pub auto_started: bool,
    #[serde(default)]
    #[sqlx(default)]
    pub chosen: Option<String>,
    #[serde(default)]
    #[sqlx(default)]
    pub chosen_at: Option<i64>,
    #[serde(default)]
    #[sqlx(default)]
    pub started_at: Option<i64>,
    #[serde(default)]
    #[sqlx(default)]
    pub stopped_at: Option<i64>,
    #[serde(default)]
    #[sqlx(default)]
    pub read_count: i64,
}

/// An open read the merge closed as DNF because the reader had one open on each
/// book, and the end it gave it, so undo can reopen it.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub(super) struct ClosedRead {
    pub id: i64,
    pub ended_at: i64,
}

/// A `reviews` row without its book or surrogate id. Snapshots written before
/// ratings became reviews carry only `user_id`, `half_stars` and `updated_at`;
/// the rest default, and [`ReviewRow::restored_dates`] fills their dates in.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize, sqlx::FromRow)]
pub(super) struct ReviewRow {
    pub user_id: i64,
    pub half_stars: Option<i64>,
    #[serde(default)]
    pub body_md: Option<String>,
    #[serde(default)]
    pub notes_md: Option<String>,
    #[serde(default)]
    pub spoiler: bool,
    #[serde(default)]
    pub rated_at: Option<i64>,
    #[serde(default)]
    pub created_at: Option<i64>,
    pub updated_at: i64,
}

impl ReviewRow {
    /// `(rated_at, created_at)` to write back: a pre-review snapshot's rating
    /// was set, and first made, at its `updated_at`.
    fn restored_dates(&self) -> (Option<i64>, i64) {
        let rated_at = self.half_stars.and(self.rated_at.or(Some(self.updated_at)));
        (rated_at, self.created_at.unwrap_or(self.updated_at))
    }

    /// Whether other readers see any of the row: its stars or its text.
    fn is_public(&self) -> bool {
        self.half_stars.is_some() || self.body_md.is_some()
    }

    /// One reader's reviews of the two merged books as one that keeps
    /// everything either said, by the rules in the module doc.
    fn settle(target: &Self, source: &Self) -> Self {
        // `Keep::Max("updated_at")`'s rule picks the newer review where both
        // say something; ties go to the target.
        let (newer, older) = if source.updated_at > target.updated_at {
            (source, target)
        } else {
            (target, source)
        };
        // A side without stars never wins them; ties go to the target.
        let rated = match (target.half_stars, source.half_stars) {
            (Some(_), Some(_)) if source.rated_at > target.rated_at => source,
            (None, Some(_)) => source,
            _ => target,
        };
        // The spoiler flag marks the text, so it travels with it; with no text
        // on either side it marks nothing and stays with the stars.
        let written = match (&target.body_md, &source.body_md) {
            (Some(_), Some(_)) => newer,
            (None, Some(_)) => source,
            (Some(_), None) => target,
            (None, None) => rated,
        };
        // Joined even past the length cap: it binds only a save that changes
        // the notes (clients send just changed fields), which then asks the
        // reader to trim them — better than silently losing either side's.
        let notes_md = match (&newer.notes_md, &older.notes_md) {
            (Some(first), Some(second)) if first != second => Some(format!("{first}\n\n{second}")),
            (first, second) => first.clone().or_else(|| second.clone()),
        };
        // Dated as `reviews::upsert` dates a review — a text review from its
        // text — and never from a side holding only notes: those are private.
        let sides = [target, source];
        let public: Vec<&Self> = sides.into_iter().filter(|r| r.is_public()).collect();
        let seen = if public.is_empty() {
            sides.to_vec()
        } else {
            public
        };
        let begun: Vec<&Self> = if written.body_md.is_some() {
            sides.into_iter().filter(|r| r.body_md.is_some()).collect()
        } else {
            seen.clone()
        };
        Self {
            user_id: target.user_id,
            half_stars: rated.half_stars,
            body_md: written.body_md.clone(),
            notes_md,
            spoiler: written.spoiler,
            rated_at: rated.restored_dates().0,
            created_at: begun.iter().map(|r| r.restored_dates().1).min(),
            updated_at: seen
                .iter()
                .map(|r| r.updated_at)
                .max()
                .unwrap_or(target.updated_at),
        }
    }
}

/// Keyed per reader, and comparable on what it *says* rather than when it was
/// written — the two things [`plan_restore`] needs from a row.
pub(super) trait CurationRow {
    fn user_id(&self) -> i64;

    /// Whether two rows make the same statement about the book, ignoring
    /// `updated_at`. The timestamp is not part of the statement: both writers bump
    /// it on re-affirmation and every reading surface auto-writes `reading` on
    /// open, so counting it would make merely opening the merged book block undo.
    fn same_value(&self, other: &Self) -> bool;
}

impl CurationRow for ReadStatusRow {
    fn user_id(&self) -> i64 {
        self.user_id
    }

    fn same_value(&self, other: &Self) -> bool {
        self.status == other.status
            && self.finished_at == other.finished_at
            && self.auto_started == other.auto_started
    }
}

impl CurationRow for ReviewRow {
    fn user_id(&self) -> i64 {
        self.user_id
    }

    fn same_value(&self, other: &Self) -> bool {
        self.half_stars == other.half_stars
            && self.body_md == other.body_md
            && self.notes_md == other.notes_md
            && self.spoiler == other.spoiler
    }
}

/// Both books' curation rows either side of the merge, carried in the
/// `merge_log` snapshot. `source_*` / `target_*` are what each book held
/// **before** the merge; `merged_*` is what the merge left on the target, which
/// undo must still find on the survivor to know no reader re-curated it since.
/// Empty on older `merge_log` rows: undo then leaves curation alone.
#[derive(Debug, Default, Serialize, Deserialize)]
pub(super) struct CurationSnapshot {
    pub source_status: Vec<ReadStatusRow>,
    pub target_status: Vec<ReadStatusRow>,
    pub merged_status: Vec<ReadStatusRow>,
    pub source_ratings: Vec<ReviewRow>,
    pub target_ratings: Vec<ReviewRow>,
    pub merged_ratings: Vec<ReviewRow>,
    #[serde(default)]
    pub closed_open_reads: Vec<ClosedRead>,
}

impl CurationSnapshot {
    /// Readers this snapshot moved a **read status** row for. Undo of an
    /// *earlier* merge into the same book consults this to find out whose rows
    /// it must not touch — see [`PlanContext::claimed_by_later_merges`].
    pub(in crate::merge) fn moved_status_readers(&self) -> impl Iterator<Item = i64> + '_ {
        self.source_status.iter().map(CurationRow::user_id)
    }

    /// Readers this snapshot moved a **review** row for. Kept apart from
    /// [`Self::moved_status_readers`] because the two tables collide
    /// independently: a later merge that moved only a reader's review says
    /// nothing about their read status, and folding them together refuses an
    /// undo that was never ambiguous.
    pub(in crate::merge) fn moved_rating_readers(&self) -> impl Iterator<Item = i64> + '_ {
        self.source_ratings.iter().map(CurationRow::user_id)
    }
}

/// Snapshot both books' curation, before the merge moves or deletes anything.
pub(super) async fn capture_pre(
    tx: &mut Transaction<'_, sqlx::Sqlite>,
    source_uuid: &str,
    target_uuid: &str,
) -> Result<CurationSnapshot, sqlx::Error> {
    Ok(CurationSnapshot {
        source_status: load_status(tx, source_uuid).await?,
        target_status: load_status(tx, target_uuid).await?,
        source_ratings: load_ratings(tx, source_uuid).await?,
        target_ratings: load_ratings(tx, target_uuid).await?,
        ..Default::default()
    })
}

/// Record what the merge left on the target, once the retarget has run. This
/// is undo's proof that the survivor is untouched, so it must be read *after*
/// the dedupe and retarget, not before.
pub(super) async fn capture_post(
    tx: &mut Transaction<'_, sqlx::Sqlite>,
    target_uuid: &str,
    snap: &mut CurationSnapshot,
) -> Result<(), sqlx::Error> {
    snap.merged_status = load_status(tx, target_uuid).await?;
    snap.merged_ratings = load_ratings(tx, target_uuid).await?;
    Ok(())
}

/// The review text and notes held in the snapshot of every merge not yet
/// undone — rows its undo writes back, which may exist nowhere else — so the
/// journal-image sweep counts them as references. `target_book_id` narrows
/// it to the merges into one book.
pub(crate) async fn undoable_review_markdown<'e>(
    exec: impl sqlx::SqliteExecutor<'e>,
    target_book_id: Option<i64>,
) -> Result<Vec<String>, sqlx::Error> {
    // `instr` skips parsing a snapshot that embeds no image at all, the usual
    // case; a snapshot from before curation was recorded has no `$.curation`,
    // which `json_each` reads as no rows.
    let rows: Vec<(Option<String>, Option<String>)> = sqlx::query_as(
        "SELECT json_extract(r.value, '$.body_md'), json_extract(r.value, '$.notes_md')
           FROM merge_log m,
                json_each(m.source_metadata, '$.curation') side,
                json_each(side.value) r
          WHERE m.undone_at IS NULL AND (?1 IS NULL OR m.target_book_id = ?1)
            AND instr(m.source_metadata, ?2) > 0
            AND side.key IN ('source_ratings', 'target_ratings')",
    )
    .bind(target_book_id)
    .bind(IMAGE_URL_PREFIX)
    .fetch_all(exec)
    .await?;
    Ok(rows
        .into_iter()
        .flat_map(|(body_md, notes_md)| [body_md, notes_md])
        .flatten()
        .collect())
}

/// Fold each reader's review of the source into their review of the target
/// ([`ReviewRow::settle`]), so the dedupe that follows drops only the source's
/// now-redundant row. Undo still restores both originals: [`capture_pre`] read
/// them before anything moved.
pub(super) async fn settle_reviews(
    tx: &mut Transaction<'_, sqlx::Sqlite>,
    source_uuid: &str,
    target_uuid: &str,
) -> Result<(), sqlx::Error> {
    let targets = load_ratings(tx, target_uuid).await?;
    for source in load_ratings(tx, source_uuid).await? {
        if let Some(target) = targets.iter().find(|t| t.user_id == source.user_id) {
            write_review(tx, target_uuid, &ReviewRow::settle(target, &source)).await?;
        }
    }
    Ok(())
}

/// Reverse the merge's per-reader curation move: each book ends up with exactly
/// the read status and review it carried before. The two claimed-reader sets
/// come from the caller, which alone knows which `merge_log` rows are still
/// open against this target; they are **per table**, as the two collide
/// independently.
pub(super) async fn restore_curation(
    tx: &mut Transaction<'_, sqlx::Sqlite>,
    source_uuid: &str,
    target_uuid: &str,
    snap: &CurationSnapshot,
    claimed_status: &HashSet<i64>,
    claimed_ratings: &HashSet<i64>,
) -> Result<(), MergeError> {
    let live_users = load_live_users(tx).await?;
    let status_ctx = PlanContext {
        live_users: &live_users,
        claimed_by_later_merges: claimed_status,
    };
    restore_status(tx, source_uuid, target_uuid, snap, &status_ctx).await?;
    let rating_ctx = PlanContext {
        live_users: &live_users,
        claimed_by_later_merges: claimed_ratings,
    };
    restore_ratings(tx, source_uuid, target_uuid, snap, &rating_ctx).await
}

/// The facts outside one table's four row-sets that decide whether a reader's
/// row can be settled at all.
struct PlanContext<'a> {
    /// `users.id`s that still exist. Both tables cascade on `users(id)`, so a
    /// deleted account took its curation off *both* books — there is nothing
    /// to restore and nothing to conflict about, and re-inserting the snapshot
    /// row would violate the foreign key.
    live_users: &'a HashSet<i64>,
    /// Readers a later, still-open merge into the same target also moved a row
    /// **of this table** for. That merge's own dedupe may have deleted a row
    /// this one cannot see, so rewriting the survivor here would destroy it —
    /// and leave the later merge's undo permanently unable to put it back.
    claimed_by_later_merges: &'a HashSet<i64>,
}

/// Why undo cannot settle one reader's row. Carries the reader so the message
/// can name who to look at.
#[derive(Debug, PartialEq, Eq)]
enum Unresolvable {
    /// The survivor's row no longer says what the merge left it saying.
    Recurated(i64),
    /// A later, still-open merge into the same book also moved this reader's
    /// row.
    ClaimedByLaterMerge(i64),
}

/// Where one table's rows must end up, for the readers the merge moved a row
/// for. Readers it did not move are absent — untouched by the merge, so
/// untouched by its undo.
#[derive(Debug)]
struct RestorePlan<'a, T> {
    /// Rows to write onto the recreated source book.
    to_source: Vec<&'a T>,
    /// Rows to put back on the target …
    to_target: Vec<&'a T>,
    /// … and the readers whose target row must simply go away, because the
    /// target had none of its own before the merge.
    clear_target: Vec<i64>,
}

/// Plan one table's undo from the three snapshot sides plus the survivor's rows
/// as they stand now. Errors rather than guessing when a reader's row cannot be
/// settled (the two [`Unresolvable`] cases): keeping the pre-merge value would
/// discard a later decision, and keeping the current one would strand a value
/// that started on the other book.
fn plan_restore<'a, T>(
    source_pre: &'a [T],
    target_pre: &'a [T],
    merged: &'a [T],
    current: &'a [T],
    ctx: &PlanContext<'_>,
) -> Result<RestorePlan<'a, T>, Unresolvable>
where
    T: CurationRow,
{
    let by_user = |rows: &'a [T], user: i64| rows.iter().find(|r| r.user_id() == user);

    let mut plan = RestorePlan {
        to_source: Vec::new(),
        to_target: Vec::new(),
        clear_target: Vec::new(),
    };
    // Only readers who had a row on the *source* are in scope: those are the
    // ones whose row the merge relocated, and a reader who curated the target
    // alone was never touched.
    for row in source_pre {
        let user = row.user_id();
        if !ctx.live_users.contains(&user) {
            continue;
        }
        if ctx.claimed_by_later_merges.contains(&user) {
            return Err(Unresolvable::ClaimedByLaterMerge(user));
        }
        if !says_the_same(by_user(merged, user), by_user(current, user)) {
            return Err(Unresolvable::Recurated(user));
        }
        plan.to_source.push(row);
        match by_user(target_pre, user) {
            Some(before) => plan.to_target.push(before),
            None => plan.clear_target.push(user),
        }
    }
    Ok(plan)
}

/// Whether two optional rows make the same statement — including both being
/// absent. A row that has since been *cleared* is a change like any other.
fn says_the_same<T: CurationRow>(a: Option<&T>, b: Option<&T>) -> bool {
    match (a, b) {
        (Some(x), Some(y)) => x.same_value(y),
        (None, None) => true,
        _ => false,
    }
}

/// `users.id`s that still exist.
async fn load_live_users(
    tx: &mut Transaction<'_, sqlx::Sqlite>,
) -> Result<HashSet<i64>, sqlx::Error> {
    let ids: Vec<i64> = sqlx::query_scalar("SELECT id FROM users")
        .fetch_all(&mut **tx)
        .await?;
    Ok(ids.into_iter().collect())
}

/// Read one book's `book_read_status` rows, reader-ordered.
async fn load_status(
    tx: &mut Transaction<'_, sqlx::Sqlite>,
    book_uuid: &str,
) -> Result<Vec<ReadStatusRow>, sqlx::Error> {
    sqlx::query_as(
        "SELECT user_id, status, updated_at, finished_at, auto_started, chosen, chosen_at,
                started_at, stopped_at, read_count
           FROM book_read_status WHERE book_uuid = ? ORDER BY user_id",
    )
    .bind(book_uuid)
    .fetch_all(&mut **tx)
    .await
}

/// Read one book's `reviews` rows, reader-ordered.
async fn load_ratings(
    tx: &mut Transaction<'_, sqlx::Sqlite>,
    book_uuid: &str,
) -> Result<Vec<ReviewRow>, sqlx::Error> {
    sqlx::query_as(
        "SELECT user_id, half_stars, body_md, notes_md, spoiler, rated_at, created_at, updated_at
           FROM reviews WHERE book_uuid = ? ORDER BY user_id",
    )
    .bind(book_uuid)
    .fetch_all(&mut **tx)
    .await
}

/// Apply the read-status half of the undo.
async fn restore_status(
    tx: &mut Transaction<'_, sqlx::Sqlite>,
    source_uuid: &str,
    target_uuid: &str,
    snap: &CurationSnapshot,
    ctx: &PlanContext<'_>,
) -> Result<(), MergeError> {
    let current = load_status(tx, target_uuid).await?;
    let plan = plan_restore(
        &snap.source_status,
        &snap.target_status,
        &snap.merged_status,
        &current,
        ctx,
    )
    .map_err(|why| conflict("read status", &why))?;

    for user in plan.clear_target {
        sqlx::query("DELETE FROM book_read_status WHERE user_id = ? AND book_uuid = ?")
            .bind(user)
            .bind(target_uuid)
            .execute(&mut **tx)
            .await?;
    }
    for (book_uuid, rows) in [(target_uuid, plan.to_target), (source_uuid, plan.to_source)] {
        for row in rows {
            sqlx::query(
                "INSERT INTO book_read_status
                     (user_id, book_uuid, status, updated_at, finished_at, auto_started,
                      chosen, chosen_at, started_at, stopped_at, read_count)
                 VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                 ON CONFLICT(user_id, book_uuid) DO UPDATE SET
                   status = excluded.status,
                   updated_at = excluded.updated_at,
                   finished_at = excluded.finished_at,
                   auto_started = excluded.auto_started,
                   chosen = excluded.chosen,
                   chosen_at = excluded.chosen_at,
                   started_at = excluded.started_at,
                   stopped_at = excluded.stopped_at,
                   read_count = excluded.read_count",
            )
            .bind(row.user_id)
            .bind(book_uuid)
            .bind(&row.status)
            .bind(row.updated_at)
            .bind(row.finished_at)
            .bind(row.auto_started)
            .bind(&row.chosen)
            .bind(row.chosen_at)
            .bind(row.started_at)
            .bind(row.stopped_at)
            .bind(row.read_count)
            .execute(&mut **tx)
            .await?;
        }
    }
    Ok(())
}

/// Apply the review half of the undo.
async fn restore_ratings(
    tx: &mut Transaction<'_, sqlx::Sqlite>,
    source_uuid: &str,
    target_uuid: &str,
    snap: &CurationSnapshot,
    ctx: &PlanContext<'_>,
) -> Result<(), MergeError> {
    let current = load_ratings(tx, target_uuid).await?;
    let plan = plan_restore(
        &snap.source_ratings,
        &snap.target_ratings,
        &snap.merged_ratings,
        &current,
        ctx,
    )
    .map_err(|why| conflict("review", &why))?;

    for user in plan.clear_target {
        sqlx::query("DELETE FROM reviews WHERE user_id = ? AND book_uuid = ?")
            .bind(user)
            .bind(target_uuid)
            .execute(&mut **tx)
            .await?;
    }
    for (book_uuid, rows) in [(target_uuid, plan.to_target), (source_uuid, plan.to_source)] {
        for row in rows {
            write_review(tx, book_uuid, row).await?;
        }
    }
    Ok(())
}

/// Write `row` as the reader's review of `book_uuid`, every column verbatim.
async fn write_review(
    tx: &mut Transaction<'_, sqlx::Sqlite>,
    book_uuid: &str,
    row: &ReviewRow,
) -> Result<(), sqlx::Error> {
    let (rated_at, created_at) = row.restored_dates();
    sqlx::query(
        "INSERT INTO reviews (user_id, book_uuid, half_stars, body_md, notes_md, spoiler,
                              rated_at, created_at, updated_at)
         VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
         ON CONFLICT(user_id, book_uuid) DO UPDATE SET
           half_stars = excluded.half_stars,
           body_md = excluded.body_md,
           notes_md = excluded.notes_md,
           spoiler = excluded.spoiler,
           rated_at = excluded.rated_at,
           created_at = excluded.created_at,
           updated_at = excluded.updated_at",
    )
    .bind(row.user_id)
    .bind(book_uuid)
    .bind(row.half_stars)
    .bind(&row.body_md)
    .bind(&row.notes_md)
    .bind(row.spoiler)
    .bind(rated_at)
    .bind(created_at)
    .bind(row.updated_at)
    .execute(&mut **tx)
    .await?;
    Ok(())
}

/// The message a refused undo carries. Names the field, the reader and which
/// of the two obstacles it hit — an admin has to look at the actual rows to
/// settle either, so the message says where to look.
fn conflict(what: &str, why: &Unresolvable) -> MergeError {
    MergeError::UndoConflict(match why {
        Unresolvable::Recurated(user) => {
            format!("the surviving book's {what} for user {user} changed after the merge")
        }
        Unresolvable::ClaimedByLaterMerge(user) => format!(
            "a later merge into the surviving book also moved the {what} for user {user}; \
             undo that merge first"
        ),
    })
}
