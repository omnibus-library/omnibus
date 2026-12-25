//! The Omnisync request queue runner. The queue itself is the `queued`
//! rows of `omnisync_maps`; this starts the oldest one whenever nothing is
//! running, and is woken by a new request, a finished map, and boot (where
//! a map left running goes back to the queue). Nothing else enqueues.
//! Turning Omnisync off drops the queue and kills the running aligner.

use std::collections::HashMap;
use std::path::PathBuf;
use std::sync::{Arc, Mutex as StdMutex};
use std::time::Duration;

use omnibus_shared::omnisync::OmnisyncModelStatus;
use tokio::sync::{watch, Mutex};

use crate::omnisync::{self, OmnisyncError};

use super::types::{lock_unpoison, Task, Worker};

/// How the runner starts the aligner.
#[derive(Debug, Clone, PartialEq)]
pub struct OmnisyncConfig {
    /// The `omnisync` binary.
    pub bin: PathBuf,
    /// Where model bundles are installed, one directory per bundle id.
    pub models_dir: PathBuf,
    /// Where manifests are written while a map runs.
    pub work_dir: PathBuf,
    /// Inference threads for the aligner.
    pub threads: usize,
    /// The shortest time limit a run gets; longer books get half their audio length.
    pub min_timeout: Duration,
}

impl OmnisyncConfig {
    /// The production config: `OMNIBUS_OMNISYNC_BIN` when set, else the
    /// binary beside the server's own; models under the data dir; and
    /// `min(4, max(1, cores / 2))` threads.
    pub fn from_env() -> Self {
        let beside = std::env::current_exe()
            .ok()
            .and_then(|p| p.parent().map(|d| d.join("omnisync")))
            .unwrap_or_else(|| PathBuf::from("omnisync"));
        // An operator-set path, like OMNIBUS_FFMPEG_PATH; E2E points it at a stub.
        let bin = std::env::var_os("OMNIBUS_OMNISYNC_BIN").map_or(beside, PathBuf::from);
        let models_dir = omnisync::models_dir();
        let work_dir = models_dir
            .parent()
            .map_or_else(|| PathBuf::from("."), |p| p.join("work"));
        let cores = std::thread::available_parallelism().map_or(1, std::num::NonZero::get);
        Self {
            bin,
            models_dir,
            work_dir,
            threads: (cores / 2).clamp(1, 4),
            min_timeout: Duration::from_secs(30 * 60),
        }
    }
}

/// The runner's shared state, owned by the [`Worker`].
pub(super) struct OmnisyncControl {
    pub(super) config: StdMutex<OmnisyncConfig>,
    /// Serializes queue checks, so two wakes can't start two maps.
    pump: Mutex<()>,
    /// Kill switches of the maps posted to run, by map id.
    pub(super) cancels: StdMutex<HashMap<i64, watch::Sender<bool>>>,
    /// The model bundle turning Omnisync on installs.
    bundle: StdMutex<Option<omnisync::ModelBundle>>,
    /// Serializes install starts, so two retries can't start two downloads.
    install: Mutex<()>,
}

impl Default for OmnisyncControl {
    fn default() -> Self {
        Self {
            config: StdMutex::new(OmnisyncConfig::from_env()),
            pump: Mutex::new(()),
            cancels: StdMutex::new(HashMap::new()),
            bundle: StdMutex::new(omnisync::pinned_bundle()),
            install: Mutex::new(()),
        }
    }
}

impl Worker {
    /// Replace the aligner config (tests point it at a stub binary).
    pub fn set_omnisync_config(&self, config: OmnisyncConfig) {
        *lock_unpoison(&self.omnisync.config) = config;
    }

    /// Replace the bundle turning Omnisync on installs (tests serve their own).
    pub fn set_omnisync_bundle(&self, bundle: Option<omnisync::ModelBundle>) {
        *lock_unpoison(&self.omnisync.bundle) = bundle;
    }

    /// Check the queue in the background, starting the next map if nothing runs.
    pub fn omnisync_wake(self: &Arc<Self>) {
        let worker = self.clone();
        tokio::spawn(async move {
            if let Err(e) = worker.omnisync_pump().await {
                tracing::warn!(error = %e, "omnisync queue check failed");
            }
        });
    }

    /// Start the oldest queued map when nothing is running and Omnisync is
    /// on with its model installed. Returns the map started.
    pub async fn omnisync_pump(self: &Arc<Self>) -> Result<Option<i64>, OmnisyncError> {
        let _guard = self.omnisync.pump.lock().await;
        if !omnisync::omnisync_enabled(&self.pool).await? {
            return Ok(None);
        }
        let model = omnisync::model_state(&self.pool).await?;
        let (OmnisyncModelStatus::Installed, Some(model_id)) = (model.status, model.id) else {
            return Ok(None);
        };
        while let Some(row) = omnisync::next_queued(&self.pool).await? {
            if omnisync::mark_running(&self.pool, row.id, &model_id).await? {
                // Registered before the task runs, so a removal at any point
                // after this finds the kill switch.
                let (tx, _rx) = watch::channel(false);
                lock_unpoison(&self.omnisync.cancels).insert(row.id, tx);
                self.post(Task::OmnisyncAlign { map_id: row.id });
                return Ok(Some(row.id));
            }
        }
        Ok(None)
    }

    /// Stop the aligners of these maps, if they're running.
    pub fn omnisync_cancel(&self, map_ids: &[i64]) {
        let cancels = lock_unpoison(&self.omnisync.cancels);
        for id in map_ids {
            if let Some(tx) = cancels.get(id) {
                let _ = tx.send(true);
            }
        }
    }

    /// At boot, a map left running goes back to the queue and a model
    /// download cut short starts again, then the queue runs.
    pub async fn omnisync_boot(self: &Arc<Self>) -> Result<(), OmnisyncError> {
        omnisync::requeue_running(&self.pool).await?;
        let mut model = omnisync::model_state(&self.pool).await?;
        if model.status == OmnisyncModelStatus::Downloading {
            // Nothing is downloading in a process that has only just started.
            model.status = OmnisyncModelStatus::Missing;
            model.progress = None;
            omnisync::set_model_state(&self.pool, &model).await?;
            if omnisync::omnisync_enabled(&self.pool).await? {
                self.omnisync_start_install().await?;
            }
        }
        self.omnisync_pump().await?;
        Ok(())
    }

    /// Turn Omnisync on or off. On starts the model install when the model
    /// isn't installed; off drops the queue and stops the running map, and
    /// keeps finished maps.
    pub async fn omnisync_set_enabled(
        self: &Arc<Self>,
        enabled: bool,
    ) -> Result<(), OmnisyncError> {
        omnisync::set_omnisync_enabled(&self.pool, enabled).await?;
        if !enabled {
            let running = omnisync::drop_pending(&self.pool).await?;
            self.omnisync_cancel(&running);
            return Ok(());
        }
        self.omnisync_start_install().await
    }

    /// Try the model install again after a failure. Does nothing while the
    /// model is installed or downloading; refused while Omnisync is off.
    pub async fn omnisync_retry_install(self: &Arc<Self>) -> Result<(), OmnisyncError> {
        if !omnisync::omnisync_enabled(&self.pool).await? {
            return Err(OmnisyncError::Unavailable);
        }
        self.omnisync_start_install().await
    }

    /// Start the model install unless the model is installed or downloading.
    async fn omnisync_start_install(self: &Arc<Self>) -> Result<(), OmnisyncError> {
        let _guard = self.omnisync.install.lock().await;
        let state = omnisync::model_state(&self.pool).await?;
        if matches!(
            state.status,
            OmnisyncModelStatus::Installed | OmnisyncModelStatus::Downloading
        ) {
            return Ok(());
        }
        let bundle = lock_unpoison(&self.omnisync.bundle).clone();
        let Some(bundle) = bundle else {
            omnisync::set_model_state(
                &self.pool,
                &omnisync::ModelState {
                    id: None,
                    status: OmnisyncModelStatus::Failed,
                    progress: None,
                    error: Some("This build has no speech model to install yet.".into()),
                },
            )
            .await?;
            return Ok(());
        };
        // Recorded before the install starts, so the caller's next read
        // already shows the download rather than the last failure.
        let starting = omnisync::ModelState {
            id: Some(bundle.id.clone()),
            status: OmnisyncModelStatus::Downloading,
            progress: Some(0.0),
            error: None,
        };
        omnisync::set_model_state(&self.pool, &starting).await?;
        self.omnisync_install(bundle);
        Ok(())
    }

    /// Install `bundle` in the background, then run the queue.
    pub fn omnisync_install(self: &Arc<Self>, bundle: omnisync::ModelBundle) {
        let worker = self.clone();
        let models_dir = lock_unpoison(&self.omnisync.config).models_dir.clone();
        tokio::spawn(async move {
            let client =
                match crate::http_client::build_client(&crate::http_client::default_user_agent()) {
                    Ok(c) => c,
                    Err(e) => {
                        // Never leave the card on a download that isn't running.
                        let e = anyhow::Error::from(e).context("build the model client");
                        if let Err(e) =
                            omnisync::record_install_failure(&worker.pool, &bundle, &e).await
                        {
                            tracing::warn!(error = %e, "omnisync model failure not recorded");
                        }
                        return;
                    }
                };
            if omnisync::install_model(&worker.pool, &client, &bundle, &models_dir)
                .await
                .is_ok()
            {
                worker.omnisync_wake();
            }
        });
    }
}
