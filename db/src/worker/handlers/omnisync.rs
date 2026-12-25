//! `Task::OmnisyncAlign`: run the `omnisync` binary for one map as a child
//! process at `nice 10`, relay its progress, store each segment against the
//! audio file it starts in, and finish the map, or fail it on an error, a
//! summary that falls short of the bars (`judge_run`), or the time limit. A removal or the admin
//! switch kills the child, and the task ends failed with what stopped it.
//! The queue runs again once the map is done.

use std::path::Path;
use std::process::Stdio;
use std::sync::Arc;
use std::time::Duration;

use omnibus_shared::omnisync::judge_run;
use omnibus_shared::omnisync::protocol::{AlignEvent, AlignSegment, ManifestAudio};
use tokio::io::{AsyncBufReadExt, BufReader};
use tokio::process::{Child, Command};
use tokio::sync::watch;

use crate::omnisync::{self, MapRow, MapStatus, RunShares, SegmentRow, WordTiming};

use super::super::omnisync_queue::OmnisyncConfig;
use super::super::types::{lock_unpoison, TaskOutcome, Worker};

/// Segments stored per transaction while a run streams them.
const SEGMENT_FLUSH: usize = 500;

/// How a run ended.
enum RunEnd {
    Finished {
        shares: RunShares,
    },
    Failed {
        reason: String,
        shares: Option<RunShares>,
    },
    Cancelled,
}

impl Worker {
    pub(in crate::worker) async fn handle_omnisync_align(
        self: &Arc<Self>,
        map_id: i64,
    ) -> TaskOutcome {
        let cancel = lock_unpoison(&self.omnisync.cancels)
            .get(&map_id)
            .map(watch::Sender::subscribe);
        let config = lock_unpoison(&self.omnisync.config).clone();
        let end = match omnisync::map_by_id(&self.pool, map_id).await {
            Ok(Some(map)) if map.status == MapStatus::Running => {
                self.run_map(&map, &config, cancel).await
            }
            Ok(_) => RunEnd::Cancelled,
            Err(e) => {
                tracing::error!(map_id, error = %e, "omnisync map read failed");
                failed("the server couldn’t read the request")
            }
        };
        lock_unpoison(&self.omnisync.cancels).remove(&map_id);
        let outcome = self.settle(map_id, end).await;
        self.omnisync_wake();
        outcome
    }

    /// Record how the run ended on the map row.
    async fn settle(&self, map_id: i64, end: RunEnd) -> TaskOutcome {
        let stored = match &end {
            RunEnd::Finished { shares } => omnisync::finish(&self.pool, map_id, *shares)
                .await
                .map(|_| ()),
            RunEnd::Failed { reason, shares } => {
                omnisync::fail(&self.pool, map_id, reason, *shares).await
            }
            RunEnd::Cancelled => Ok(()),
        };
        if let Err(e) = stored {
            tracing::error!(map_id, error = %e, "omnisync map result not stored");
            return TaskOutcome::Err("matching failed; see server logs for details".into());
        }
        match end {
            RunEnd::Failed { reason, .. } => TaskOutcome::Err(reason),
            // A stopped match didn't succeed; Recent tasks should say so.
            RunEnd::Cancelled => TaskOutcome::Err(self.stop_reason().await.into()),
            RunEnd::Finished { .. } => TaskOutcome::Ok(None),
        }
    }

    /// Why a run was stopped. Turning Omnisync off writes the switch before
    /// it stops the run, so a switch still on means an admin cancelled it.
    async fn stop_reason(&self) -> &'static str {
        match omnisync::omnisync_enabled(&self.pool).await {
            Ok(true) => "cancelled by an admin",
            Ok(false) => "stopped when Omnisync was turned off",
            Err(_) => "stopped before it finished",
        }
    }

    async fn run_map(
        &self,
        map: &MapRow,
        config: &OmnisyncConfig,
        cancel: Option<watch::Receiver<bool>>,
    ) -> RunEnd {
        let manifest = match omnisync::build_manifest(
            &self.pool,
            map.book_id,
            map.ebook_file_id,
            &map.audio_file_ids,
        )
        .await
        {
            Ok(m) => m,
            Err(e) => {
                tracing::error!(map_id = map.id, error = %format!("{e:#}"), "omnisync manifest failed");
                return failed("the book’s files couldn’t be read");
            }
        };
        let manifest_path = config.work_dir.join(format!("map-{}.json", map.id));
        let written = async {
            tokio::fs::create_dir_all(&config.work_dir).await?;
            tokio::fs::write(&manifest_path, serde_json::to_vec(&manifest)?).await?;
            anyhow::Ok(())
        };
        if let Err(e) = written.await {
            tracing::error!(map_id = map.id, error = %e, "omnisync manifest not written");
            return failed("the server couldn’t prepare the request");
        }
        let model_dir = config
            .models_dir
            .join(map.model_id.as_deref().unwrap_or_default());
        let end = match spawn_aligner(config, &manifest_path, &model_dir) {
            Ok(child) => {
                let timeout = config
                    .min_timeout
                    .max(Duration::from_secs_f64((map.audio_seconds / 2.0).max(0.0)));
                self.drive(map, &manifest.audio, child, timeout, cancel)
                    .await
            }
            Err(e) => {
                tracing::error!(map_id = map.id, error = %e, "omnisync aligner didn't start");
                failed("the matcher couldn’t start")
            }
        };
        let _ = tokio::fs::remove_file(&manifest_path).await;
        end
    }

    /// Read the child's lines until it exits, is cancelled or runs out of time.
    async fn drive(
        &self,
        map: &MapRow,
        audio: &[ManifestAudio],
        mut child: Child,
        timeout: Duration,
        cancel: Option<watch::Receiver<bool>>,
    ) -> RunEnd {
        let Some(stdout) = child.stdout.take() else {
            return failed("the matcher couldn’t start");
        };
        let mut lines = BufReader::new(stdout).lines();
        let mut cancel = cancel.unwrap_or_else(|| watch::channel(false).1);
        let deadline = tokio::time::sleep(timeout);
        tokio::pin!(deadline);
        let mut run = RunState::default();
        loop {
            tokio::select! {
                line = lines.next_line() => match line {
                    Ok(Some(line)) => {
                        if let Err(e) = self.take_line(map, audio, &line, &mut run).await {
                            tracing::error!(map_id = map.id, error = %e, "omnisync segment not stored");
                            let _ = child.kill().await;
                            return failed("the server couldn’t store the result");
                        }
                    }
                    _ => break,
                },
                changed = cancel.changed() => {
                    if changed.is_err() || *cancel.borrow() {
                        let _ = child.kill().await;
                        return RunEnd::Cancelled;
                    }
                }
                () = &mut deadline => {
                    let _ = child.kill().await;
                    return failed("matching took longer than its time limit");
                }
            }
        }
        let status = child.wait().await;
        if let Err(e) = self.flush(map.id, &mut run.pending).await {
            tracing::error!(map_id = map.id, error = %e, "omnisync segments not stored");
            return failed("the server couldn’t store the result");
        }
        match (status.map(|s| s.success()), run.error, run.summary) {
            (Ok(true), None, Some(summary)) => summary.judge(),
            (_, Some(message), _) => failed(&message),
            _ => failed("the matcher stopped unexpectedly"),
        }
    }

    async fn take_line(
        &self,
        map: &MapRow,
        audio: &[ManifestAudio],
        line: &str,
        run: &mut RunState,
    ) -> Result<(), omnisync::OmnisyncError> {
        let Ok(event) = serde_json::from_str::<AlignEvent>(line) else {
            tracing::debug!(map_id = map.id, line, "omnisync: unrecognised line");
            return Ok(());
        };
        match event {
            AlignEvent::Progress {
                done_seconds,
                total_seconds,
            } if total_seconds > 0.0 => {
                let p = (done_seconds / total_seconds).clamp(0.0, 1.0);
                if p - run.progress >= 0.01 {
                    run.progress = p;
                    omnisync::set_progress(&self.pool, map.id, p).await?;
                }
            }
            AlignEvent::Progress { .. } => {}
            AlignEvent::Segment(segment) => {
                if let Some(row) = per_file_segment(audio, &segment) {
                    run.pending.push(row);
                }
                if run.pending.len() >= SEGMENT_FLUSH {
                    self.flush(map.id, &mut run.pending).await?;
                }
            }
            AlignEvent::Summary {
                coverage,
                audio_matched,
                unnarrated_tail,
                ..
            } => {
                run.summary = Some(Summary {
                    shares: RunShares {
                        text: coverage,
                        audio: audio_matched,
                    },
                    unnarrated_tail,
                });
            }
            AlignEvent::Error { message } => {
                // The binary words these for readers; cap the length anyway.
                run.error = Some(message.chars().take(200).collect());
            }
        }
        Ok(())
    }

    async fn flush(
        &self,
        map_id: i64,
        pending: &mut Vec<SegmentRow>,
    ) -> Result<(), omnisync::OmnisyncError> {
        if !pending.is_empty() {
            omnisync::insert_segments(&self.pool, map_id, pending).await?;
            pending.clear();
        }
        Ok(())
    }
}

#[derive(Default)]
struct RunState {
    progress: f64,
    pending: Vec<SegmentRow>,
    summary: Option<Summary>,
    error: Option<String>,
}

/// A finished run's shares, as its summary line gives them.
#[derive(Clone, Copy)]
struct Summary {
    shares: RunShares,
    unnarrated_tail: f64,
}

impl Summary {
    /// A pass at any fit is used, abridged included; a shortfall fails with its reason.
    fn judge(self) -> RunEnd {
        match judge_run(self.shares.text, self.shares.audio, self.unnarrated_tail) {
            Ok(_) => RunEnd::Finished {
                shares: self.shares,
            },
            Err(reason) => RunEnd::Failed {
                reason,
                shares: Some(self.shares),
            },
        }
    }
}

fn failed(reason: &str) -> RunEnd {
    RunEnd::Failed {
        reason: reason.to_string(),
        shares: None,
    }
}

/// Start the aligner under `nice -n 10`, or directly where `nice` is missing.
fn spawn_aligner(
    config: &OmnisyncConfig,
    manifest: &Path,
    model_dir: &Path,
) -> std::io::Result<Child> {
    let threads = config.threads.to_string();
    let args = [
        "align".as_ref(),
        "--manifest".as_ref(),
        manifest.as_os_str(),
        "--model".as_ref(),
        model_dir.as_os_str(),
        "--threads".as_ref(),
        threads.as_ref(),
    ];
    let build = |nice: bool| {
        let mut cmd = if nice {
            let mut c = Command::new("nice");
            c.args(["-n", "10"]).arg(&config.bin);
            c
        } else {
            Command::new(&config.bin)
        };
        cmd.args(args)
            .stdin(Stdio::null())
            .stdout(Stdio::piped())
            .stderr(Stdio::inherit())
            .kill_on_drop(true);
        cmd
    };
    match build(true).spawn() {
        Err(e) if e.kind() == std::io::ErrorKind::NotFound => build(false).spawn(),
        other => other,
    }
}

/// A timeline segment as stored: its start in seconds into the file it
/// starts in, and each word's start from that. `None` for a segment outside
/// the map's audio or with no matched word.
pub(in crate::worker) fn per_file_segment(
    audio: &[ManifestAudio],
    s: &AlignSegment,
) -> Option<SegmentRow> {
    let file = audio
        .iter()
        .rev()
        .find(|f| s.audio_start >= f.start_seconds)?;
    if !s.words.iter().any(|w| w.start.is_some()) {
        return None;
    }
    let words = s
        .words
        .iter()
        .map(|w| {
            WordTiming::new(
                u16::try_from(w.offset).unwrap_or(u16::MAX),
                w.start.map(|t| t - s.audio_start),
            )
        })
        .collect();
    Some(SegmentRow {
        spine_index: s.spine_index,
        char_start: s.char_start as i64,
        char_end: s.char_end as i64,
        audio_file_id: file.book_file_id,
        audio_start: s.audio_start - file.start_seconds,
        audio_end: s.audio_end - file.start_seconds,
        confidence: s.confidence,
        words,
    })
}
