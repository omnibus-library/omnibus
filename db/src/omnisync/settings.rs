//! Omnisync's admin state in the `settings` key/value table: the on/off
//! switch (off when no row exists) and the speech model's install state,
//! which the model installer writes as it downloads and verifies.

use omnibus_shared::omnisync::OmnisyncModelStatus;
use sqlx::SqlitePool;

use super::OmnisyncError;

const ENABLED_KEY: &str = "omnisync_enabled";
const MODEL_ID_KEY: &str = "omnisync_model_id";
const MODEL_STATUS_KEY: &str = "omnisync_model_status";
const MODEL_PROGRESS_KEY: &str = "omnisync_model_progress";
const MODEL_ERROR_KEY: &str = "omnisync_model_error";

/// The speech model's install state.
#[derive(Debug, Clone, PartialEq)]
pub struct ModelState {
    /// The installed (or installing) bundle's id.
    pub id: Option<String>,
    pub status: OmnisyncModelStatus,
    pub progress: Option<f64>,
    pub error: Option<String>,
}

async fn get(pool: &SqlitePool, key: &str) -> Result<Option<String>, OmnisyncError> {
    Ok(
        sqlx::query_scalar("SELECT value FROM settings WHERE key = ?")
            .bind(key)
            .fetch_optional(pool)
            .await?,
    )
}

async fn put(pool: &SqlitePool, key: &str, value: Option<&str>) -> Result<(), OmnisyncError> {
    match value {
        Some(v) => {
            sqlx::query(
                "INSERT INTO settings (key, value) VALUES (?, ?)
                 ON CONFLICT(key) DO UPDATE SET value = excluded.value",
            )
            .bind(key)
            .bind(v)
            .execute(pool)
            .await?;
        }
        None => {
            sqlx::query("DELETE FROM settings WHERE key = ?")
                .bind(key)
                .execute(pool)
                .await?;
        }
    }
    Ok(())
}

/// Whether an admin has turned Omnisync on. Off by default.
pub async fn omnisync_enabled(pool: &SqlitePool) -> Result<bool, OmnisyncError> {
    Ok(get(pool, ENABLED_KEY).await?.as_deref() == Some("1"))
}

/// Turn Omnisync on or off. Only the switch: the caller drops the queue and
/// starts the model install.
pub async fn set_omnisync_enabled(pool: &SqlitePool, enabled: bool) -> Result<(), OmnisyncError> {
    put(pool, ENABLED_KEY, Some(if enabled { "1" } else { "0" })).await
}

/// The model's recorded install state; `Missing` before any install.
pub async fn model_state(pool: &SqlitePool) -> Result<ModelState, OmnisyncError> {
    let status = match get(pool, MODEL_STATUS_KEY).await?.as_deref() {
        Some("downloading") => OmnisyncModelStatus::Downloading,
        Some("installed") => OmnisyncModelStatus::Installed,
        Some("failed") => OmnisyncModelStatus::Failed,
        _ => OmnisyncModelStatus::Missing,
    };
    Ok(ModelState {
        id: get(pool, MODEL_ID_KEY).await?,
        status,
        progress: get(pool, MODEL_PROGRESS_KEY)
            .await?
            .and_then(|p| p.parse().ok()),
        error: get(pool, MODEL_ERROR_KEY).await?,
    })
}

/// Record the model's install state.
pub async fn set_model_state(pool: &SqlitePool, state: &ModelState) -> Result<(), OmnisyncError> {
    let status = match state.status {
        OmnisyncModelStatus::Missing => None,
        OmnisyncModelStatus::Downloading => Some("downloading"),
        OmnisyncModelStatus::Installed => Some("installed"),
        OmnisyncModelStatus::Failed => Some("failed"),
    };
    put(pool, MODEL_STATUS_KEY, status).await?;
    put(pool, MODEL_ID_KEY, state.id.as_deref()).await?;
    put(
        pool,
        MODEL_PROGRESS_KEY,
        state.progress.map(|p| p.to_string()).as_deref(),
    )
    .await?;
    put(pool, MODEL_ERROR_KEY, state.error.as_deref()).await
}

/// Whether maps may be requested: Omnisync is on and its model installed.
pub async fn generation_available(pool: &SqlitePool) -> Result<bool, OmnisyncError> {
    Ok(omnisync_enabled(pool).await?
        && model_state(pool).await?.status == OmnisyncModelStatus::Installed)
}
