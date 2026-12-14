//! The speech model install: download a bundle's files into
//! `$OMNIBUS_DATA_DIR/omnisync/models/<id>/`, check each against a sha256
//! pinned in code, and record progress and failures in settings for the
//! admin card. A bundle an admin unpacked there by hand (an air-gapped
//! server) passes the same check and installs without touching the network.

use std::path::{Path, PathBuf};

use anyhow::Context;
use omnibus_shared::omnisync::OmnisyncModelStatus;
use sha2::{Digest, Sha256};
use sqlx::SqlitePool;
use tokio::io::AsyncWriteExt;

use super::settings::{set_model_state, ModelState};
use super::OmnisyncError;

/// The credit the model's CC-BY-4.0 licence asks for.
pub const MODEL_ATTRIBUTION: &str =
    "Speech model: NVIDIA NeMo stt_en_conformer_ctc_small, licensed CC BY 4.0.";

/// A model bundle: where its files live and what each must hash to.
#[derive(Debug, Clone, PartialEq)]
pub struct ModelBundle {
    pub id: String,
    /// The URL each file name is appended to.
    pub base_url: String,
    /// `(file name, lowercase hex sha256)`.
    pub files: Vec<(String, String)>,
}

/// The release every bundle file is downloaded from.
const BUNDLE_BASE_URL: &str =
    "https://github.com/omnibus-library/omnibus/releases/download/omnisync-model-v1";

/// The bundle this build installs, with the sha256 of each file. Keep it in
/// step with `MANIFEST_SHA256` in `scripts/fetch-omnisync-model.sh`.
pub fn pinned_bundle() -> Option<ModelBundle> {
    let files = [
        (
            "model.onnx",
            "441328b21c76594232602e7bb10aad195809502093b39b16ebeba06ef86e0b17",
        ),
        (
            "tokens.tsv",
            "6f60783511c89fd965b31fb8a6ba09c5401d66c00bdc0691f595240b98e5d869",
        ),
        (
            "NOTICE",
            "a9d9c64552519097555127edbe1953bf60490a2ac6334897cbf73a9bb6cc2d6b",
        ),
        (
            "manifest.json",
            "204c5a23002ab0255c54c18bfb3ac959aa03f34db96e7844773a849f42783d0f",
        ),
    ];
    Some(ModelBundle {
        id: "omnisync-model-v1".into(),
        base_url: BUNDLE_BASE_URL.into(),
        files: files
            .iter()
            .map(|(name, sha)| ((*name).to_string(), (*sha).to_string()))
            .collect(),
    })
}

/// Where model bundles are installed.
pub fn models_dir() -> PathBuf {
    let base = std::env::var("OMNIBUS_DATA_DIR").unwrap_or_else(|_| "./data".into());
    Path::new(&base).join("omnisync").join("models")
}

/// Whether every file of `bundle` sits in `dir` with its pinned hash.
pub async fn bundle_installed(dir: &Path, bundle: &ModelBundle) -> bool {
    for (name, sha) in &bundle.files {
        match file_sha256(&dir.join(name)).await {
            Ok(actual) if &actual == sha => {}
            _ => return false,
        }
    }
    true
}

/// Install `bundle` under `models_dir`, recording progress and the outcome
/// in settings. Files already present with the right hash are kept.
pub async fn install_model(
    pool: &SqlitePool,
    client: &reqwest::Client,
    bundle: &ModelBundle,
    models_dir: &Path,
) -> anyhow::Result<()> {
    let result = download_bundle(pool, client, bundle, models_dir).await;
    match &result {
        Ok(()) => {
            let installed = ModelState {
                id: Some(bundle.id.clone()),
                status: OmnisyncModelStatus::Installed,
                progress: None,
                error: None,
            };
            set_model_state(pool, &installed).await?;
        }
        Err(e) => record_install_failure(pool, bundle, e).await?,
    }
    result
}

/// Record `bundle`'s install as failed by `e`, in the admin card's wording.
pub async fn record_install_failure(
    pool: &SqlitePool,
    bundle: &ModelBundle,
    e: &anyhow::Error,
) -> Result<(), OmnisyncError> {
    tracing::warn!(error = %format!("{e:#}"), "omnisync model install failed");
    let failed = ModelState {
        id: Some(bundle.id.clone()),
        status: OmnisyncModelStatus::Failed,
        progress: None,
        error: Some(plain_error(e)),
    };
    set_model_state(pool, &failed).await
}

/// The admin card's wording for an install failure: what went wrong, never
/// a path or a URL.
fn plain_error(e: &anyhow::Error) -> String {
    if e.chain().any(|c| c.to_string().contains("checksum")) {
        "The model download didn't match its checksum.".into()
    } else {
        "The model couldn't be downloaded. Check the server can reach GitHub, or install it by hand."
            .into()
    }
}

async fn download_bundle(
    pool: &SqlitePool,
    client: &reqwest::Client,
    bundle: &ModelBundle,
    models_dir: &Path,
) -> anyhow::Result<()> {
    let dir = models_dir.join(&bundle.id);
    tokio::fs::create_dir_all(&dir)
        .await
        .with_context(|| format!("create {}", dir.display()))?;
    let count = bundle.files.len().max(1) as f64;
    for (i, (name, sha)) in bundle.files.iter().enumerate() {
        let progress = ModelState {
            id: Some(bundle.id.clone()),
            status: OmnisyncModelStatus::Downloading,
            progress: Some(i as f64 / count),
            error: None,
        };
        set_model_state(pool, &progress).await?;
        let target = dir.join(name);
        if file_sha256(&target).await.ok().as_ref() == Some(sha) {
            continue;
        }
        let partial = dir.join(format!("{name}.part"));
        let fetched = fetch(client, &format!("{}/{name}", bundle.base_url), &partial).await;
        let fetched = match fetched {
            Ok(actual) if &actual == sha => Ok(()),
            Ok(_) => Err(anyhow::anyhow!("{name} failed its checksum")),
            Err(e) => Err(e),
        };
        if let Err(e) = fetched {
            let _ = tokio::fs::remove_file(&partial).await;
            return Err(e);
        }
        tokio::fs::rename(&partial, &target)
            .await
            .with_context(|| format!("move {name} into place"))?;
    }
    Ok(())
}

/// Stream `url` into `path`, returning the body's sha256.
async fn fetch(client: &reqwest::Client, url: &str, path: &Path) -> anyhow::Result<String> {
    let mut response = client
        .get(url)
        .send()
        .await
        .with_context(|| format!("request {url}"))?
        .error_for_status()?;
    let mut file = tokio::fs::File::create(path)
        .await
        .with_context(|| format!("create {}", path.display()))?;
    let mut hasher = Sha256::new();
    while let Some(chunk) = response.chunk().await? {
        hasher.update(&chunk);
        file.write_all(&chunk).await?;
    }
    file.flush().await?;
    Ok(hex(&hasher.finalize()))
}

async fn file_sha256(path: &Path) -> anyhow::Result<String> {
    let path = path.to_path_buf();
    tokio::task::spawn_blocking(move || -> anyhow::Result<String> {
        let mut file = std::fs::File::open(&path)?;
        let mut hasher = Sha256::new();
        std::io::copy(&mut file, &mut hasher)?;
        Ok(hex(&hasher.finalize()))
    })
    .await?
}

fn hex(bytes: &[u8]) -> String {
    bytes.iter().map(|b| format!("{b:02x}")).collect()
}
