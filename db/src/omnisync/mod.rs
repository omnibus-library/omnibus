//! Omnisync: word-level maps between one of a book's EPUB files and one of
//! its audio sources. The map store and request queue (`store`), pair
//! validation (`pair`), which map a reader's position may use (`select`),
//! the status the web shows (`status`), the admin switch and model
//! (`settings`, `model`), and the manifest the aligner reads (`manifest`).
//! The mapping tier itself lives with the other tiers in `cross_format`.

mod manifest;
mod model;
mod pair;
mod select;
mod settings;
mod status;
mod store;
mod words;

#[cfg(test)]
mod tests;

pub use manifest::{build_manifest, read_documents};
pub use model::{
    bundle_installed, install_model, models_dir, pinned_bundle, record_install_failure,
    ModelBundle, MODEL_ATTRIBUTION,
};
pub use pair::{is_english, pair_choices, resolve_pair, FileChoice, PairChoices, ResolvedPair};
pub use select::{applicable_map, map_is_stale};
pub use settings::{
    generation_available, model_state, omnisync_enabled, set_model_state, set_omnisync_enabled,
    ModelState,
};
pub use status::{admin_view, book_status, cancel_request, choices, remove_map, request_map};
pub(crate) use store::segment_from_row as segment_row;
pub use store::{
    cancel_for_book, drop_pending, enqueue, fail, finish, insert_segments, map_by_id,
    maps_for_book, mark_running, next_queued, queue_overview, ready_map, remove_for_book,
    requeue_running, segment_count, set_progress, AudioChoice, MapRow, MapStatus, QueueOverview,
    RunShares, SegmentRow,
};
pub use words::{pack_words, unpack_words, WordTiming, WORDS_VERSION};

/// Failures from the Omnisync map store, pair validation and status reads.
#[derive(Debug, thiserror::Error)]
pub enum OmnisyncError {
    #[error("book not found")]
    BookNotFound,
    /// A requested file isn't one of the book's EPUB or audio files.
    #[error("{0}")]
    NotOnBook(String),
    #[error("the book needs both an EPUB and an audiobook")]
    MissingFormat,
    #[error("only English books can be matched for now")]
    UnsupportedLanguage,
    #[error("Omnisync is off or its model isn’t installed")]
    Unavailable,
    #[error("{0}")]
    Words(String),
    #[error(transparent)]
    Sqlx(#[from] sqlx::Error),
}

impl From<crate::books::BooksError> for OmnisyncError {
    fn from(e: crate::books::BooksError) -> Self {
        match e {
            crate::books::BooksError::Db(inner) => OmnisyncError::Sqlx(inner),
            other => OmnisyncError::Sqlx(sqlx::Error::Decode(other.to_string().into())),
        }
    }
}

impl From<crate::settings::SettingsError> for OmnisyncError {
    fn from(e: crate::settings::SettingsError) -> Self {
        match e {
            crate::settings::SettingsError::Db(inner) => OmnisyncError::Sqlx(inner),
            other => OmnisyncError::Sqlx(sqlx::Error::Decode(other.to_string().into())),
        }
    }
}
