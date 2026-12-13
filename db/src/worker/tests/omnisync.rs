//! The Omnisync runner and request queue, driven through a stub aligner: a
//! shell script printing canned protocol lines in place of `omnisync align`.

use std::path::{Path, PathBuf};
use std::sync::Arc;
use std::time::{Duration, Instant};

use omnibus_shared::omnisync::OmnisyncModelStatus;
use omnibus_shared::worker::{BackgroundTaskRecord, BackgroundTaskStatus};
use sqlx::SqlitePool;

use crate::omnisync::{self, AudioChoice, MapRow, MapStatus, RunShares};
use crate::worker::{OmnisyncConfig, Task, TaskOutcome, Worker};

use super::{make_worker_default, pool};

const SUMMARY_OK: &str = r#"{"type":"summary","coverage":0.95,"audio_matched":0.97,"audio_seconds":100.0,"elapsed_seconds":1.0}"#;

/// A summary line with text matched, audio matched and the unnarrated tail.
fn summary(text: f64, audio: f64, tail: f64) -> String {
    format!(
        r#"{{"type":"summary","coverage":{text},"audio_matched":{audio},"unnarrated_tail":{tail},"audio_seconds":100.0,"elapsed_seconds":1.0}}"#
    )
}

/// A worker whose aligner is `script`, with Omnisync on and a model installed.
async fn worker_with(pool: &SqlitePool, dir: &Path, script: &str) -> Arc<Worker> {
    let bin = dir.join("stub-omnisync");
    std::fs::write(&bin, format!("#!/bin/sh\n{script}\n")).unwrap();
    #[cfg(unix)]
    {
        use std::os::unix::fs::PermissionsExt;
        std::fs::set_permissions(&bin, std::fs::Permissions::from_mode(0o755)).unwrap();
    }
    omnisync::set_omnisync_enabled(pool, true).await.unwrap();
    omnisync::set_model_state(
        pool,
        &omnisync::ModelState {
            id: Some("m1".into()),
            status: OmnisyncModelStatus::Installed,
            progress: None,
            error: None,
        },
    )
    .await
    .unwrap();
    let w = make_worker_default(pool.clone());
    w.set_omnisync_config(OmnisyncConfig {
        bin,
        models_dir: dir.join("models"),
        work_dir: dir.join("work"),
        threads: 1,
        min_timeout: Duration::from_secs(20),
    });
    w
}

/// A book with an EPUB on disk and audio files of `durations`; returns
/// `(book_id, epub id, audio ids)`.
async fn seed_book(
    pool: &SqlitePool,
    dir: &Path,
    n: usize,
    durations: &[f64],
) -> (i64, i64, Vec<i64>) {
    let lib = dir.join(format!("lib{n}"));
    std::fs::create_dir_all(&lib).unwrap();
    let chapter = r#"<?xml version="1.0" encoding="utf-8"?><html xmlns="http://www.w3.org/1999/xhtml"><head><title>t</title></head><body><p>Hello there.</p></body></html>"#;
    std::fs::write(
        lib.join("book.epub"),
        crate::test_support::build_test_epub(&[("c1.xhtml", chapter)]),
    )
    .unwrap();
    sqlx::query("INSERT INTO scan_roots (path, display_name) VALUES (?, ?)")
        .bind(lib.to_str().unwrap())
        .bind(format!("lib{n}"))
        .execute(pool)
        .await
        .unwrap();
    let book_id: i64 = sqlx::query_scalar(
        "INSERT INTO books (uuid, scan_key, library_id, path, title, sort)
         SELECT ?, 'book.epub', id, '', 'B', 'b' FROM scan_roots WHERE path = ? RETURNING id",
    )
    .bind(format!("uuid-{n}"))
    .bind(lib.to_str().unwrap())
    .fetch_one(pool)
    .await
    .unwrap();
    let epub: i64 = sqlx::query_scalar(
        "INSERT INTO book_files (book_id, format, filename, size_bytes, mtime_epoch, scan_key)
         VALUES (?, 'EPUB', 'book', 1, 1, 'book.epub') RETURNING id",
    )
    .bind(book_id)
    .fetch_one(pool)
    .await
    .unwrap();
    let mut audio = Vec::new();
    for (i, d) in durations.iter().enumerate() {
        let id: i64 = sqlx::query_scalar(
            "INSERT INTO book_files (book_id, format, filename, size_bytes, mtime_epoch, scan_key, ordinal)
             VALUES (?, 'M4B', ?, 5, 5, ?, ?) RETURNING id",
        )
        .bind(book_id)
        .bind(format!("a{i}"))
        .bind(format!("a{i}.m4b"))
        .bind(i as i64)
        .fetch_one(pool)
        .await
        .unwrap();
        sqlx::query(
            "INSERT INTO book_file_parts (book_file_id, ordinal, filename, size_bytes, mtime_epoch, duration_seconds)
             VALUES (?, 0, ?, 5, 5, ?)",
        )
        .bind(id)
        .bind(format!("a{i}.m4b"))
        .bind(d)
        .execute(pool)
        .await
        .unwrap();
        audio.push(id);
    }
    (book_id, epub, audio)
}

async fn request(pool: &SqlitePool, book_id: i64, epub: i64, audio: AudioChoice) -> MapRow {
    let pair = omnisync::resolve_pair(pool, book_id, epub, audio)
        .await
        .unwrap();
    omnisync::enqueue(pool, book_id, &pair, None)
        .await
        .unwrap()
        .0
}

/// Wait until map `id` leaves queued/running (or is deleted).
async fn settled(pool: &SqlitePool, id: i64) -> Option<MapRow> {
    let deadline = Instant::now() + Duration::from_secs(15);
    loop {
        let row = omnisync::map_by_id(pool, id).await.unwrap();
        match &row {
            Some(r) if matches!(r.status, MapStatus::Queued | MapStatus::Running) => {}
            _ => return row,
        }
        assert!(Instant::now() < deadline, "map {id} never settled");
        tokio::time::sleep(Duration::from_millis(20)).await;
    }
}

/// Wait until the newest align task in Recent tasks has finished; returns it.
async fn last_align_task(pool: &SqlitePool) -> BackgroundTaskRecord {
    let deadline = Instant::now() + Duration::from_secs(15);
    loop {
        let rows = crate::background_tasks::recent_tasks(pool, 20)
            .await
            .unwrap();
        if let Some(task) = rows.into_iter().find(|t| t.task_kind == "omnisync_align") {
            if task.status != BackgroundTaskStatus::Running {
                return task;
            }
        }
        assert!(Instant::now() < deadline, "the align task never finished");
        tokio::time::sleep(Duration::from_millis(20)).await;
    }
}

#[tokio::test]
async fn align_task_stores_segments_against_the_file_they_start_in() {
    let pool = pool().await;
    let dir = tempfile::tempdir().unwrap();
    let segment = r#"{"type":"segment","spine_index":0,"char_start":0,"char_end":12,"audio_start":65.0,"audio_end":66.0,"confidence":0.9,"words":[{"offset":0,"start":65.0},{"offset":6,"start":65.4}]}"#;
    let w = worker_with(
        &pool,
        dir.path(),
        &format!(
            "echo '{{\"type\":\"progress\",\"done_seconds\":50,\"total_seconds\":100}}'\necho '{segment}'\necho '{SUMMARY_OK}'"
        ),
    )
    .await;
    let (book_id, epub, audio) = seed_book(&pool, dir.path(), 0, &[60.0, 40.0]).await;
    let map = request(&pool, book_id, epub, AudioChoice::All).await;

    assert_eq!(w.omnisync_pump().await.unwrap(), Some(map.id));
    let done = settled(&pool, map.id).await.unwrap();

    assert_eq!(done.status, MapStatus::Ready);
    assert_eq!(done.coverage, Some(0.95));
    let (file, start, words): (i64, f64, Vec<u8>) = sqlx::query_as(
        "SELECT audio_file_id, audio_start, words FROM omnisync_segments WHERE map_id = ?",
    )
    .bind(map.id)
    .fetch_one(&pool)
    .await
    .unwrap();
    assert_eq!((file, start), (audio[1], 5.0));
    let words = omnisync::unpack_words(&words).unwrap();
    assert_eq!(words[1].start_steps, Some(40));
}

/// Regenerate a book's ready map with an aligner that prints only `line`.
/// Returns the settled request and the book's ready map after it.
async fn regenerate_with(line: &str) -> (MapRow, MapRow) {
    let pool = pool().await;
    let dir = tempfile::tempdir().unwrap();
    let w = worker_with(&pool, dir.path(), &format!("echo '{line}'")).await;
    let (book_id, epub, audio) = seed_book(&pool, dir.path(), 0, &[60.0]).await;
    let old = request(&pool, book_id, epub, AudioChoice::File(audio[0])).await;
    omnisync::mark_running(&pool, old.id, "m0").await.unwrap();
    let shares = RunShares {
        text: 0.97,
        audio: 0.97,
    };
    omnisync::finish(&pool, old.id, shares).await.unwrap();
    let new = request(&pool, book_id, epub, AudioChoice::File(audio[0])).await;

    w.omnisync_pump().await.unwrap();
    let settled = settled(&pool, new.id).await.unwrap();
    let ready = omnisync::ready_map(&pool, book_id).await.unwrap().unwrap();
    (settled, ready)
}

#[tokio::test]
async fn align_task_keeps_an_abridged_map_in_use() {
    let (map, ready) = regenerate_with(&summary(0.64, 0.98, 0.0)).await;

    assert_eq!(map.status, MapStatus::Ready);
    assert_eq!(ready.id, map.id);
    assert_eq!((map.coverage, map.audio_coverage), (Some(0.64), Some(0.98)));
    assert!(map.is_abridged());
}

#[tokio::test]
async fn align_task_fails_when_text_matched_is_under_half_and_keeps_previous_map() {
    let (failed, ready) = regenerate_with(&summary(0.41, 0.9, 0.0)).await;

    assert_eq!(failed.status, MapStatus::Failed);
    assert_eq!(
        failed.error.as_deref(),
        Some("only 41% of the text lined up")
    );
    assert_eq!(
        (failed.coverage, failed.audio_coverage),
        (Some(0.41), Some(0.9))
    );
    assert_ne!(ready.id, failed.id);
}

#[tokio::test]
async fn align_task_fails_when_audio_matched_is_under_eighty_percent() {
    let (failed, ready) = regenerate_with(&summary(0.7, 0.6, 0.0)).await;

    assert_eq!(failed.status, MapStatus::Failed);
    assert_eq!(
        failed.error.as_deref(),
        Some("only 60% of the audio lined up")
    );
    assert_ne!(ready.id, failed.id);
}

#[tokio::test]
async fn align_task_fails_when_the_audio_stops_early() {
    let (failed, ready) = regenerate_with(&summary(0.95, 0.97, 0.2)).await;

    assert_eq!(failed.status, MapStatus::Failed);
    assert_eq!(
        failed.error.as_deref(),
        Some("the audio ends at 80% of the text")
    );
    assert_ne!(ready.id, failed.id);
}

#[tokio::test]
async fn align_task_fails_with_reason_on_nonzero_exit() {
    let pool = pool().await;
    let dir = tempfile::tempdir().unwrap();
    let w = worker_with(
        &pool,
        dir.path(),
        "echo '{\"type\":\"error\",\"message\":\"the audio could not be decoded\"}'\nexit 3",
    )
    .await;
    let (book_id, epub, audio) = seed_book(&pool, dir.path(), 0, &[60.0]).await;
    let map = request(&pool, book_id, epub, AudioChoice::File(audio[0])).await;

    w.omnisync_pump().await.unwrap();
    let failed = settled(&pool, map.id).await.unwrap();

    assert_eq!(failed.status, MapStatus::Failed);
    assert_eq!(
        failed.error.as_deref(),
        Some("the audio could not be decoded")
    );
    assert_eq!(omnisync::segment_count(&pool, map.id).await.unwrap(), 0);
}

#[tokio::test]
async fn align_task_kills_child_on_timeout() {
    let pool = pool().await;
    let dir = tempfile::tempdir().unwrap();
    let w = worker_with(&pool, dir.path(), "exec sleep 30").await;
    let mut config = OmnisyncConfig::from_env();
    config.bin = dir.path().join("stub-omnisync");
    config.work_dir = dir.path().join("work");
    config.min_timeout = Duration::from_millis(300);
    w.set_omnisync_config(config);
    // Short audio, so the limit is the 300 ms floor.
    let (book_id, epub, audio) = seed_book(&pool, dir.path(), 0, &[0.2]).await;
    let map = request(&pool, book_id, epub, AudioChoice::File(audio[0])).await;

    let started = Instant::now();
    w.omnisync_pump().await.unwrap();
    let failed = settled(&pool, map.id).await.unwrap();

    assert!(started.elapsed() < Duration::from_secs(10));
    assert_eq!(failed.status, MapStatus::Failed);
    assert_eq!(
        failed.error.as_deref(),
        Some("matching took longer than its time limit")
    );
}

#[tokio::test]
async fn queue_runs_requests_in_request_order_one_at_a_time() {
    let pool = pool().await;
    let dir = tempfile::tempdir().unwrap();
    let log = dir.path().join("log");
    let mark = dir.path().join("running");
    let script = format!(
        "if [ -e '{m}' ]; then echo overlap >> '{l}'; fi\ntouch '{m}'\nbasename \"$3\" >> '{l}'\nsleep 0.2\nrm '{m}'\necho '{SUMMARY_OK}'",
        m = mark.display(),
        l = log.display()
    );
    let w = worker_with(&pool, dir.path(), &script).await;
    let mut maps = Vec::new();
    for n in 0..3 {
        let (book_id, epub, audio) = seed_book(&pool, dir.path(), n, &[60.0]).await;
        maps.push(request(&pool, book_id, epub, AudioChoice::File(audio[0])).await);
    }

    w.omnisync_pump().await.unwrap();
    for m in &maps {
        assert_eq!(settled(&pool, m.id).await.unwrap().status, MapStatus::Ready);
    }

    let expected: Vec<String> = maps.iter().map(|m| format!("map-{}.json", m.id)).collect();
    let logged: Vec<String> = std::fs::read_to_string(&log)
        .unwrap()
        .lines()
        .map(str::to_string)
        .collect();
    assert_eq!(logged, expected);
}

#[tokio::test]
async fn scan_adding_audiobook_queues_nothing() {
    let pool = pool().await;
    let dir = tempfile::tempdir().unwrap();
    let w = worker_with(&pool, dir.path(), &format!("echo '{SUMMARY_OK}'")).await;
    let lib = dir.path().join("audio");
    copy_dir(
        &crate::test_support::generated_audiobook("ada_lovelace_solo"),
        &lib.join("ada_lovelace_solo"),
    );

    let id = w.post(Task::ScanAudiobooks {
        library_path: lib.to_string_lossy().into_owned(),
    });
    assert!(matches!(w.await_completion(id).await, TaskOutcome::Ok(_)));

    let books: i64 = sqlx::query_scalar("SELECT COUNT(*) FROM books")
        .fetch_one(&pool)
        .await
        .unwrap();
    assert!(books > 0, "the scan should have added the audiobook");
    assert_eq!(w.omnisync_pump().await.unwrap(), None);
    let maps: i64 = sqlx::query_scalar("SELECT COUNT(*) FROM omnisync_maps")
        .fetch_one(&pool)
        .await
        .unwrap();
    assert_eq!(maps, 0);
}

#[tokio::test]
async fn changed_epub_marks_map_stale_without_requeueing() {
    let pool = pool().await;
    let dir = tempfile::tempdir().unwrap();
    let w = worker_with(&pool, dir.path(), &format!("echo '{SUMMARY_OK}'")).await;
    let (book_id, epub, audio) = seed_book(&pool, dir.path(), 0, &[60.0]).await;
    let map = request(&pool, book_id, epub, AudioChoice::File(audio[0])).await;
    w.omnisync_pump().await.unwrap();
    let ready = settled(&pool, map.id).await.unwrap();

    sqlx::query("UPDATE book_files SET mtime_epoch = 99 WHERE id = ?")
        .bind(epub)
        .execute(&pool)
        .await
        .unwrap();

    assert!(omnisync::map_is_stale(&pool, &ready).await.unwrap());
    assert_eq!(w.omnisync_pump().await.unwrap(), None);
    assert_eq!(
        omnisync::maps_for_book(&pool, book_id).await.unwrap().len(),
        1
    );
}

#[tokio::test]
async fn disabling_drops_queue_and_kills_running_but_keeps_ready_maps() {
    let pool = pool().await;
    let dir = tempfile::tempdir().unwrap();
    let w = worker_with(&pool, dir.path(), "exec sleep 30").await;
    let (a_book, a_epub, a_audio) = seed_book(&pool, dir.path(), 0, &[60.0]).await;
    let ready = request(&pool, a_book, a_epub, AudioChoice::File(a_audio[0])).await;
    omnisync::mark_running(&pool, ready.id, "m1").await.unwrap();
    let shares = RunShares {
        text: 0.97,
        audio: 0.97,
    };
    omnisync::finish(&pool, ready.id, shares).await.unwrap();
    let (b_book, b_epub, b_audio) = seed_book(&pool, dir.path(), 1, &[60.0]).await;
    let running = request(&pool, b_book, b_epub, AudioChoice::File(b_audio[0])).await;
    let (c_book, c_epub, c_audio) = seed_book(&pool, dir.path(), 2, &[60.0]).await;
    let queued = request(&pool, c_book, c_epub, AudioChoice::File(c_audio[0])).await;
    assert_eq!(w.omnisync_pump().await.unwrap(), Some(running.id));
    // Let the child start before switching off.
    tokio::time::sleep(Duration::from_millis(200)).await;

    let started = Instant::now();
    w.omnisync_set_enabled(false).await.unwrap();

    assert!(settled(&pool, running.id).await.is_none());
    assert!(omnisync::map_by_id(&pool, queued.id)
        .await
        .unwrap()
        .is_none());
    assert_eq!(
        omnisync::ready_map(&pool, a_book)
            .await
            .unwrap()
            .unwrap()
            .id,
        ready.id
    );
    // The killed child's task finishes and releases its slot promptly.
    let deadline = Instant::now() + Duration::from_secs(5);
    while !w.omnisync.cancels.lock().unwrap().is_empty() {
        assert!(Instant::now() < deadline, "the aligner was never stopped");
        tokio::time::sleep(Duration::from_millis(20)).await;
    }
    assert!(started.elapsed() < Duration::from_secs(5));
    let task = last_align_task(&pool).await;
    assert_eq!(task.status, BackgroundTaskStatus::Failed);
    assert_eq!(
        task.error.as_deref(),
        Some("stopped when Omnisync was turned off")
    );
}

#[tokio::test]
async fn cancelled_align_task_is_logged_failed_and_leaves_the_map_gone() {
    let pool = pool().await;
    let dir = tempfile::tempdir().unwrap();
    let w = worker_with(&pool, dir.path(), "exec sleep 30").await;
    let (book_id, epub, audio) = seed_book(&pool, dir.path(), 0, &[60.0]).await;
    let map = request(&pool, book_id, epub, AudioChoice::File(audio[0])).await;
    assert_eq!(w.omnisync_pump().await.unwrap(), Some(map.id));
    // Let the child start before cancelling.
    tokio::time::sleep(Duration::from_millis(200)).await;

    let running = omnisync::remove_for_book(&pool, book_id).await.unwrap();
    w.omnisync_cancel(&running);

    let task = last_align_task(&pool).await;
    assert_eq!(task.status, BackgroundTaskStatus::Failed);
    assert_eq!(task.error.as_deref(), Some("cancelled by an admin"));
    assert!(omnisync::map_by_id(&pool, map.id).await.unwrap().is_none());
}

#[tokio::test]
async fn boot_resumes_running_request() {
    let pool = pool().await;
    let dir = tempfile::tempdir().unwrap();
    let w = worker_with(&pool, dir.path(), &format!("echo '{SUMMARY_OK}'")).await;
    let (book_id, epub, audio) = seed_book(&pool, dir.path(), 0, &[60.0]).await;
    let map = request(&pool, book_id, epub, AudioChoice::File(audio[0])).await;
    // A previous process marked it running, then stopped.
    omnisync::mark_running(&pool, map.id, "m1").await.unwrap();

    w.omnisync_boot().await.unwrap();

    assert_eq!(
        settled(&pool, map.id).await.unwrap().status,
        MapStatus::Ready
    );
}

fn copy_dir(from: &Path, to: &PathBuf) {
    std::fs::create_dir_all(to).unwrap();
    for entry in std::fs::read_dir(from).unwrap() {
        let entry = entry.unwrap();
        std::fs::copy(entry.path(), to.join(entry.file_name())).unwrap();
    }
}
