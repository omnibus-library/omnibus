//! Manual format merge for the merge route: absorb one `books`
//! row (the **source**) into another (the **target**) so a work
//! indexed as two format-siblings becomes one book with multiple
//! `book_files`. `merge_books` runs in one transaction and snapshots
//! into `merge_log` for [`undo_merge`] — the source book, and for the
//! rows whose collision the merge resolves destructively, *both* books
//! (see `curation` and `relocation`).

mod candidates;
mod curation;
mod links;
mod overrides;
mod reads;
mod relocation;
mod snapshot;
mod transaction;
mod undo;

#[cfg(test)]
mod tests;

pub use candidates::{merge_candidates, MERGE_CANDIDATE_CAP};
pub(crate) use curation::undoable_review_markdown;
pub use transaction::merge_books;
pub use undo::undo_merge;

/// Predictable failure space for the merge/undo surface. The UI renders
/// a per-variant message, so the variants stay caller-branchable.
#[derive(Debug, thiserror::Error)]
pub enum MergeError {
    #[error("source and target are the same book")]
    SameBook,
    #[error("book not found: {0}")]
    BookNotFound(String),
    #[error("merge log entry not found")]
    LogNotFound,
    #[error("merge was already undone")]
    AlreadyUndone,
    /// Undo would have to choose between a reader's pre-merge curation and a
    /// change they made to the survivor afterwards. Both are real, so undo
    /// refuses and says which field and which reader to look at.
    #[error("cannot undo this merge: {0}")]
    UndoConflict(String),
    #[error(transparent)]
    Db(#[from] sqlx::Error),
    #[error(transparent)]
    SortKeys(#[from] crate::sort_keys::SortKeysError),
    #[error("merge snapshot encode/decode failed: {0}")]
    Snapshot(#[from] serde_json::Error),
    #[error(transparent)]
    Physical(#[from] crate::physical::PhysicalError),
    // Surfaced from `merge_candidates`'s search over the configured
    // libraries: reading settings or querying FTS can each fail on their
    // own terms.
    #[error(transparent)]
    Settings(#[from] crate::settings::SettingsError),
    #[error(transparent)]
    Books(#[from] crate::books::BooksError),
    /// A non-database failure surfaced from a dependency of the merge/undo
    /// path. Coarse and message-carrying: the UI treats it as an opaque
    /// internal failure, so no caller branches on the source.
    #[error("{0}")]
    Other(String),
}

/// What [`merge_books`] hands back to the caller: the audit-log id (the
/// undo handle) and the surviving book's uuid (for the redirect).
#[derive(Debug, Clone, PartialEq, Eq)]
pub struct MergeOutcome {
    pub merge_log_id: i64,
    pub target_uuid: String,
}
