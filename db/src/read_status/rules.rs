//! The manual transitions — choosing a status, finishing — and the summary
//! rewrite every entry point ends with. Each runs in the caller's
//! `BEGIN IMMEDIATE` transaction on a canonical uuid, so the one-open-read
//! index can only trip on a logic error, never a race.
//!
//! `book_read_status` is a cache of [`derive`] plus the reader's last Unread /
//! Want to read; [`rewrite_summary_tx`] is its only writer outside merge
//! curation, so the stored status can't drift from the reads.

use omnibus_shared::{ReadOrigin, ReadOutcome, ReadStatus, ReadStatusRecord, ReadingStatus};
use sqlx::{Row, Sqlite, Transaction};

use super::attempts::{self, Attempt, NewRead};
use super::derive::{derive, latest_closed};

/// The summary row as it stood before a write.
#[derive(Debug, Clone, PartialEq, Eq)]
pub struct Prior {
    pub status: ReadingStatus,
    pub updated_at: i64,
    pub auto_started: bool,
    pub chosen: Option<(ReadingStatus, i64)>,
}

/// The summary row for `(user, book)`, `None` when the reader never touched it.
pub async fn load_prior(
    tx: &mut Transaction<'_, Sqlite>,
    user_id: i64,
    book_uuid: &str,
) -> Result<Option<Prior>, sqlx::Error> {
    let Some(row) = sqlx::query(
        "SELECT status, updated_at, auto_started, chosen, chosen_at FROM book_read_status
          WHERE user_id = ? AND book_uuid = ?",
    )
    .bind(user_id)
    .bind(book_uuid)
    .fetch_optional(&mut **tx)
    .await?
    else {
        return Ok(None);
    };
    let chosen: Option<String> = row.try_get("chosen")?;
    let chosen_at: Option<i64> = row.try_get("chosen_at")?;
    Ok(Some(Prior {
        status: ReadingStatus::from_db(&row.try_get::<String, _>("status")?),
        updated_at: row.try_get("updated_at")?,
        auto_started: row.try_get("auto_started")?,
        chosen: chosen
            .zip(chosen_at)
            .map(|(c, at)| (ReadingStatus::from_db(&c), at)),
    }))
}

/// What a rewrite does with the reader's last Unread / Want to read.
#[derive(Debug, Clone, Copy)]
pub enum ChosenRule {
    /// Store it as given.
    Keep(Option<(ReadingStatus, i64)>),
    /// Store it unless it would still win the derivation, which an explicit
    /// Finished or DNF has to override: "Finished, Unread, Finished" ends finished.
    /// A choice older than the latest close loses anyway, so it survives for a later
    /// delete to fall back on.
    ClearIfWinning(Option<(ReadingStatus, i64)>),
}

/// Work the status out again from the reads and rewrite `(user, book)`'s summary row.
/// `explicit` marks a status someone chose (stamps `updated_at` with `at`, clamped to
/// now, and clears `auto_started`); otherwise `updated_at` moves only when the status
/// changes, which is what carries a change to Kobo and KOReader.
pub async fn rewrite_summary_tx(
    tx: &mut Transaction<'_, Sqlite>,
    user_id: i64,
    book_uuid: &str,
    prior: Option<&Prior>,
    chosen: ChosenRule,
    at: i64,
    explicit: bool,
) -> Result<ReadStatusRecord, sqlx::Error> {
    let reads = attempts::load_reads(tx, user_id, book_uuid).await?;
    let facts: Vec<_> = reads.iter().map(Attempt::fact).collect();
    let chosen = match chosen {
        ChosenRule::Keep(c) => c,
        ChosenRule::ClearIfWinning(c) => c.filter(|(s, _)| derive(&facts, c) != *s),
    };
    let status = derive(&facts, chosen);
    let now = crate::auth::now_unix();
    let changed = prior.is_none_or(|p| p.status != status);
    let updated_at = match prior {
        Some(p) if !explicit && !changed => p.updated_at,
        // Never backwards, or a stale newest-wins write could slip past a newer one.
        Some(p) => p.updated_at.max(at.min(now)),
        None => at.min(now),
    };
    let auto_started = match prior {
        _ if explicit => false,
        None => true,
        Some(p) => p.auto_started,
    };
    let summary = Summary::of(&reads, status);
    write_summary(
        tx,
        user_id,
        book_uuid,
        &summary,
        updated_at,
        auto_started,
        chosen,
    )
    .await?;

    let was_unstarted =
        prior.is_none_or(|p| matches!(p.status, ReadingStatus::Unread | ReadingStatus::WantToRead));
    if was_unstarted && status.is_open() {
        crate::series_progress::unhide_series_of_book_tx(tx, user_id, book_uuid, updated_at)
            .await?;
    }
    // An explicit write dated before now, which a Kobo that synced since would read as
    // already seen.
    if explicit && updated_at < now {
        crate::kobo::delta::reannounce_state_since(tx, user_id, book_uuid, updated_at).await?;
    }
    crate::stats::invalidate_user(user_id);
    Ok(ReadStatusRecord {
        book_uuid: book_uuid.to_owned(),
        status: ReadStatus::from(status),
        reading_status: status,
        updated_at,
        updated_at_iso: None,
        finished_at: summary.finished_at,
        started_at: summary.started_at,
        stopped_at: summary.stopped_at,
        read_count: summary.read_count,
        has_finished_read: summary.has_finished_read,
        chosen: chosen.map(|(c, _)| c),
        chosen_at: chosen.map(|(_, t)| t),
    }
    .with_iso())
}

/// The summary columns that follow from the reads and the derived status.
struct Summary {
    status: ReadingStatus,
    finished_at: Option<i64>,
    started_at: Option<i64>,
    stopped_at: Option<i64>,
    read_count: i64,
    has_finished_read: bool,
}

impl Summary {
    fn of(reads: &[Attempt], status: ReadingStatus) -> Self {
        let latest_end = |outcome: ReadOutcome| {
            let facts: Vec<_> = reads
                .iter()
                .filter(|r| r.outcome == outcome)
                .map(Attempt::fact)
                .collect();
            latest_closed(&facts).and_then(|r| r.ended_at)
        };
        Self {
            status,
            finished_at: (status == ReadingStatus::Finished)
                .then(|| latest_end(ReadOutcome::Finished))
                .flatten(),
            started_at: status
                .is_open()
                .then(|| reads.iter().find(|r| r.outcome == ReadOutcome::Open))
                .flatten()
                .and_then(|r| r.started_at),
            stopped_at: (status == ReadingStatus::Dnf)
                .then(|| latest_end(ReadOutcome::Dnf))
                .flatten(),
            read_count: i64::try_from(reads.len()).unwrap_or(i64::MAX),
            has_finished_read: reads.iter().any(|r| r.outcome == ReadOutcome::Finished),
        }
    }
}

async fn write_summary(
    tx: &mut Transaction<'_, Sqlite>,
    user_id: i64,
    book_uuid: &str,
    s: &Summary,
    updated_at: i64,
    auto_started: bool,
    chosen: Option<(ReadingStatus, i64)>,
) -> Result<(), sqlx::Error> {
    sqlx::query(
        "INSERT INTO book_read_status
             (user_id, book_uuid, status, updated_at, finished_at, auto_started, chosen,
              chosen_at, started_at, stopped_at, read_count)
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
    .bind(user_id)
    .bind(book_uuid)
    .bind(s.status.as_str())
    .bind(updated_at)
    .bind(s.finished_at)
    .bind(auto_started)
    .bind(chosen.map(|(c, _)| c.as_str()))
    .bind(chosen.map(|(_, t)| t))
    .bind(s.started_at)
    .bind(s.stopped_at)
    .bind(s.read_count)
    .execute(&mut **tx)
    .await?;
    Ok(())
}

/// Apply the reader's choice of `status` for canonical `book_uuid` at `at` (unix
/// seconds, already clamped to now) and return the new summary. `handle` may name a
/// read this choice opens or records; a spent handle records no read, and the rest
/// of the choice still applies.
pub async fn choose_tx(
    tx: &mut Transaction<'_, Sqlite>,
    user_id: i64,
    book_uuid: &str,
    status: ReadingStatus,
    at: i64,
    handle: Option<&str>,
    origin: ReadOrigin,
) -> Result<ReadStatusRecord, sqlx::Error> {
    let prior = load_prior(tx, user_id, book_uuid).await?;
    let chosen = prior.as_ref().and_then(|p| p.chosen);
    let reads = attempts::load_reads(tx, user_id, book_uuid).await?;
    let open = reads.iter().find(|r| r.outcome == ReadOutcome::Open);
    // A choice dated before the open read began (an offline device catching up) is
    // not about that read: it neither closes nor removes it.
    let stale = open.is_some_and(|r| r.started_at.is_some_and(|start| at < start));
    let rule = match status {
        // A device's finish from before the read began is a read of its own, recorded
        // ahead of the open one, which stays open.
        ReadingStatus::Finished if stale => {
            let finish = PastFinish {
                started_at: None,
                ended_at: at,
                new_read: false,
            };
            record_past_finish(tx, user_id, book_uuid, &reads, &finish, handle, origin).await?;
            ChosenRule::Keep(chosen)
        }
        _ if stale => ChosenRule::Keep(stale_choice(status, chosen, at)),
        ReadingStatus::Reading | ReadingStatus::Rereading => {
            if open.is_none() {
                let opened = NewRead {
                    started_at: Some(at),
                    ended_at: None,
                    outcome: ReadOutcome::Open,
                    furthest_percent: None,
                    last_activity_at: None,
                    client_id: None,
                    origin,
                };
                record_with_handle(tx, user_id, book_uuid, opened, handle).await?;
            }
            // An open read outranks the choice; it stays for a delete to fall back on.
            ChosenRule::Keep(chosen)
        }
        ReadingStatus::Finished => {
            apply_finish(tx, user_id, book_uuid, &reads, at, handle, origin).await?;
            crate::progress::rebaseline_sittings_tx(tx, user_id, book_uuid).await?;
            ChosenRule::ClearIfWinning(chosen)
        }
        ReadingStatus::Dnf => {
            apply_dnf(tx, user_id, book_uuid, &reads, at, handle, origin).await?;
            crate::progress::rebaseline_sittings_tx(tx, user_id, book_uuid).await?;
            ChosenRule::ClearIfWinning(chosen)
        }
        ReadingStatus::Unread | ReadingStatus::WantToRead => {
            if let Some(open) = open {
                switch_away(tx, user_id, open, ReadOutcome::Dnf, at).await?;
                crate::progress::rebaseline_sittings_tx(tx, user_id, book_uuid).await?;
            }
            ChosenRule::Keep(Some((status, at)))
        }
    };
    rewrite_summary_tx(tx, user_id, book_uuid, prior.as_ref(), rule, at, true).await
}

/// A finish the open read doesn't account for: a device's finish dated before the
/// open read began, or one a device's own evidence shows ended a read of its own.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub struct PastFinish {
    /// When that read began, if the evidence says; unknown otherwise.
    pub started_at: Option<i64>,
    pub ended_at: i64,
    /// The device evidenced a read since the latest finish, so that finish doesn't
    /// already stand for this one.
    pub new_read: bool,
}

/// Record `finish` as a finished read of its own, leaving every other read as it is,
/// unless a finished read already covers its end. A spent `handle` records nothing.
pub async fn record_past_finish(
    tx: &mut Transaction<'_, Sqlite>,
    user_id: i64,
    book_uuid: &str,
    reads: &[Attempt],
    finish: &PastFinish,
    handle: Option<&str>,
    origin: ReadOrigin,
) -> Result<(), sqlx::Error> {
    if finish_covered(reads, finish) {
        return Ok(());
    }
    let finished = NewRead {
        started_at: finish.started_at.filter(|&s| s <= finish.ended_at),
        ended_at: Some(finish.ended_at),
        outcome: ReadOutcome::Finished,
        furthest_percent: None,
        last_activity_at: None,
        client_id: None,
        origin,
    };
    record_with_handle(tx, user_id, book_uuid, finished, handle).await
}

/// Whether a finished read already stands for `finish`: one whose span holds its end
/// (an unknown start begins where the read before it ended), or, without evidence
/// of a new read, the latest read ending at or before it, as a re-sent finish is.
pub fn finish_covered(reads: &[Attempt], finish: &PastFinish) -> bool {
    let at = finish.ended_at;
    let closed = || reads.iter().filter(|r| r.outcome != ReadOutcome::Open);
    let inside = closed()
        .filter(|r| r.ended_at.is_some_and(|end| end >= at))
        .min_by_key(|r| (r.ended_at, r.id))
        .is_some_and(|r| {
            r.outcome == ReadOutcome::Finished && r.started_at.is_none_or(|start| start <= at)
        });
    if inside || finish.new_read {
        return inside;
    }
    let before: Vec<_> = closed()
        .filter(|r| r.ended_at.is_none_or(|end| end <= at))
        .map(Attempt::fact)
        .collect();
    latest_closed(&before).is_some_and(|r| r.outcome == ReadOutcome::Finished)
}

/// The choice a stale `status` leaves stored: an Unread or Want to read is kept when
/// it is the newer one, though the open read outranks it; anything else changes nothing.
fn stale_choice(
    status: ReadingStatus,
    chosen: Option<(ReadingStatus, i64)>,
    at: i64,
) -> Option<(ReadingStatus, i64)> {
    match status {
        ReadingStatus::Unread | ReadingStatus::WantToRead => {
            chosen.into_iter().chain([(status, at)]).max_by_key(|c| c.1)
        }
        _ => chosen,
    }
}

/// Finish canonical `book_uuid` at `at`: what a client's `finished`, a Kobo
/// `Finished` and a KOReader `complete` all mean. Closes the open read as finished,
/// or records one when none is open and the latest read didn't already finish.
pub async fn finish_tx(
    tx: &mut Transaction<'_, Sqlite>,
    user_id: i64,
    book_uuid: &str,
    at: i64,
    handle: Option<&str>,
    origin: ReadOrigin,
) -> Result<ReadStatusRecord, sqlx::Error> {
    choose_tx(
        tx,
        user_id,
        book_uuid,
        ReadingStatus::Finished,
        at,
        handle,
        origin,
    )
    .await
}

/// Close the open read with `outcome`, or remove it when nothing was read in it.
async fn switch_away(
    tx: &mut Transaction<'_, Sqlite>,
    user_id: i64,
    open: &Attempt,
    outcome: ReadOutcome,
    at: i64,
) -> Result<bool, sqlx::Error> {
    if open.last_activity_at.is_none() {
        attempts::remove_empty_read(tx, user_id, open, at).await?;
        return Ok(false);
    }
    attempts::close_read(tx, open, outcome, at).await?;
    Ok(true)
}

/// The Finished row of the choice table.
async fn apply_finish(
    tx: &mut Transaction<'_, Sqlite>,
    user_id: i64,
    book_uuid: &str,
    reads: &[Attempt],
    at: i64,
    handle: Option<&str>,
    origin: ReadOrigin,
) -> Result<(), sqlx::Error> {
    let mut handle = handle;
    if let Some(open) = reads.iter().find(|r| r.outcome == ReadOutcome::Open) {
        if switch_away(tx, user_id, open, ReadOutcome::Finished, at).await? {
            return Ok(());
        }
        // The removed read's handle is tombstoned now: a finish sent with that same
        // handle records with none, and the tombstone keeps a late start from opening
        // anything. A fresh handle still names the finish, so it stays deletable.
        if handle.is_some() && handle == open.client_id.as_deref() {
            handle = None;
        }
    }
    let closed: Vec<_> = reads
        .iter()
        .filter(|r| r.outcome != ReadOutcome::Open)
        .map(Attempt::fact)
        .collect();
    if latest_closed(&closed).is_some_and(|r| r.outcome == ReadOutcome::Finished) {
        return Ok(());
    }
    let finished = NewRead {
        started_at: None,
        ended_at: Some(at),
        outcome: ReadOutcome::Finished,
        furthest_percent: None,
        last_activity_at: None,
        client_id: None,
        origin,
    };
    record_with_handle(tx, user_id, book_uuid, finished, handle).await
}

/// The DNF row of the choice table: an empty open read is closed, not removed.
async fn apply_dnf(
    tx: &mut Transaction<'_, Sqlite>,
    user_id: i64,
    book_uuid: &str,
    reads: &[Attempt],
    at: i64,
    handle: Option<&str>,
    origin: ReadOrigin,
) -> Result<(), sqlx::Error> {
    if let Some(open) = reads.iter().find(|r| r.outcome == ReadOutcome::Open) {
        return attempts::close_read(tx, open, ReadOutcome::Dnf, at).await;
    }
    let facts: Vec<_> = reads.iter().map(Attempt::fact).collect();
    if latest_closed(&facts).is_some_and(|r| r.outcome == ReadOutcome::Dnf) {
        return Ok(());
    }
    let stopped = NewRead {
        started_at: None,
        ended_at: Some(at),
        outcome: ReadOutcome::Dnf,
        furthest_percent: None,
        last_activity_at: None,
        client_id: None,
        origin,
    };
    record_with_handle(tx, user_id, book_uuid, stopped, handle).await
}

/// Insert `read` carrying `handle`, unless the handle is spent, which records nothing.
pub async fn record_with_handle(
    tx: &mut Transaction<'_, Sqlite>,
    user_id: i64,
    book_uuid: &str,
    read: NewRead<'_>,
    handle: Option<&str>,
) -> Result<(), sqlx::Error> {
    let Some(client_id) = attempts::handle_use(tx, user_id, handle).await?.store() else {
        return Ok(());
    };
    let read = NewRead { client_id, ..read };
    attempts::insert_read(tx, user_id, book_uuid, &read).await?;
    Ok(())
}
