//! The model install, against a local fixture server, never the network.

use omnibus_shared::omnisync::OmnisyncModelStatus;
use sha2::{Digest, Sha256};
use wiremock::matchers::{method, path};
use wiremock::{Mock, MockServer, ResponseTemplate};

use crate::init_db;
use crate::omnisync::*;

fn sha(bytes: &[u8]) -> String {
    Sha256::digest(bytes)
        .iter()
        .map(|b| format!("{b:02x}"))
        .collect()
}

fn bundle(base_url: &str, model_sha: String) -> ModelBundle {
    ModelBundle {
        id: "test-model-v1".into(),
        base_url: base_url.into(),
        files: vec![
            ("model.onnx".into(), model_sha),
            ("tokens.tsv".into(), sha(b"<blk>\t0\n")),
        ],
    }
}

async fn serve(server: &MockServer, name: &str, body: &[u8]) {
    Mock::given(method("GET"))
        .and(path(format!("/{name}")))
        .respond_with(ResponseTemplate::new(200).set_body_bytes(body.to_vec()))
        .mount(server)
        .await;
}

#[tokio::test]
async fn install_downloads_and_verifies_every_file() {
    let pool = init_db("sqlite::memory:").await.unwrap();
    let server = MockServer::start().await;
    serve(&server, "model.onnx", b"weights").await;
    serve(&server, "tokens.tsv", b"<blk>\t0\n").await;
    let dir = tempfile::tempdir().unwrap();
    let b = bundle(&server.uri(), sha(b"weights"));

    install_model(&pool, &reqwest::Client::new(), &b, dir.path())
        .await
        .unwrap();

    let state = model_state(&pool).await.unwrap();
    assert_eq!(state.status, OmnisyncModelStatus::Installed);
    assert_eq!(state.id.as_deref(), Some("test-model-v1"));
    assert!(bundle_installed(&dir.path().join("test-model-v1"), &b).await);
}

#[tokio::test]
async fn install_rejects_bundle_with_wrong_hash() {
    let pool = init_db("sqlite::memory:").await.unwrap();
    let server = MockServer::start().await;
    serve(&server, "model.onnx", b"tampered").await;
    serve(&server, "tokens.tsv", b"<blk>\t0\n").await;
    let dir = tempfile::tempdir().unwrap();
    let b = bundle(&server.uri(), sha(b"weights"));

    let result = install_model(&pool, &reqwest::Client::new(), &b, dir.path()).await;

    assert!(result.is_err());
    let state = model_state(&pool).await.unwrap();
    assert_eq!(state.status, OmnisyncModelStatus::Failed);
    assert!(state.error.unwrap().contains("checksum"));
    assert!(!dir.path().join("test-model-v1/model.onnx").exists());
}

#[tokio::test]
async fn install_accepts_preplaced_bundle() {
    let pool = init_db("sqlite::memory:").await.unwrap();
    // No routes mounted: any request would fail the install.
    let server = MockServer::start().await;
    let dir = tempfile::tempdir().unwrap();
    let model_dir = dir.path().join("test-model-v1");
    std::fs::create_dir_all(&model_dir).unwrap();
    std::fs::write(model_dir.join("model.onnx"), b"weights").unwrap();
    std::fs::write(model_dir.join("tokens.tsv"), b"<blk>\t0\n").unwrap();
    let b = bundle(&server.uri(), sha(b"weights"));

    install_model(&pool, &reqwest::Client::new(), &b, dir.path())
        .await
        .unwrap();

    assert_eq!(
        model_state(&pool).await.unwrap().status,
        OmnisyncModelStatus::Installed
    );
    assert!(server.received_requests().await.unwrap().is_empty());
}

#[tokio::test]
async fn retry_after_failed_install_downloads_again() {
    let pool = init_db("sqlite::memory:").await.unwrap();
    let dir = tempfile::tempdir().unwrap();
    let broken = MockServer::start().await;
    serve(&broken, "model.onnx", b"tampered").await;
    serve(&broken, "tokens.tsv", b"<blk>\t0\n").await;
    let first = bundle(&broken.uri(), sha(b"weights"));
    assert!(
        install_model(&pool, &reqwest::Client::new(), &first, dir.path())
            .await
            .is_err()
    );
    let fixed = MockServer::start().await;
    serve(&fixed, "model.onnx", b"weights").await;
    serve(&fixed, "tokens.tsv", b"<blk>\t0\n").await;
    let second = bundle(&fixed.uri(), sha(b"weights"));

    install_model(&pool, &reqwest::Client::new(), &second, dir.path())
        .await
        .unwrap();

    let state = model_state(&pool).await.unwrap();
    assert_eq!(state.status, OmnisyncModelStatus::Installed);
    assert_eq!(state.error, None);
    assert!(bundle_installed(&dir.path().join("test-model-v1"), &second).await);
    assert!(!fixed.received_requests().await.unwrap().is_empty());
}

#[tokio::test]
async fn record_install_failure_marks_the_model_failed_without_the_cause() {
    let pool = init_db("sqlite::memory:").await.unwrap();
    let b = bundle("http://127.0.0.1:1", sha(b"weights"));
    let cause = anyhow::anyhow!("dns error: no such host 127.0.0.1:1");

    record_install_failure(&pool, &b, &cause).await.unwrap();

    let state = model_state(&pool).await.unwrap();
    assert_eq!(state.status, OmnisyncModelStatus::Failed);
    assert_eq!(state.progress, None);
    let error = state.error.unwrap();
    assert!(error.contains("couldn’t be downloaded"), "{error}");
    assert!(error.contains("reach GitHub"), "{error}");
    assert!(!error.contains("127.0.0.1"), "{error}");
}
