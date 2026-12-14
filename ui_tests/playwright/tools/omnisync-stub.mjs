#!/usr/bin/env node
/**
 * A stand-in for the `omnisync` aligner, for the Omnisync E2E specs. The
 * server runs it as `<bin> align --manifest <path> --model <dir> --threads <n>`
 * when `OMNIBUS_OMNISYNC_BIN` names it, and reads the JSON lines it prints
 * (the protocol in shared/src/omnisync/protocol.rs).
 *
 * It matches no speech. Every word of the manifest's narrated text, title
 * included, gets a start time from a fixed rule, so a spec knows when a word
 * is spoken without running a model: word `i` (counting every
 * whitespace-separated token across the documents, in spine order) starts at
 * LEAD + i × STEP seconds on the map's timeline. Character offsets are the
 * manifest's own, so the server reads every one back on its own ruler.
 * `tests/fixtures/omnisync_books.ts` mirrors the rule.
 *
 * Control, through files in `$OMNISYNC_STUB_DIR` (the specs and the server
 * both get it):
 * - `hold-<stem>`: while it exists, a run whose first audio part is
 *   `<stem>.<ext>` stops at 50% and waits, so a spec sees it running and
 *   other requests queued behind it.
 * - `coverage-<stem>`: a share of the text from 0 to 1 the run reports
 *   instead of 0.97: under 0.5 it fails for matching too little, and under
 *   0.9 it passes as abridged.
 * - `audio-<stem>`: a share of the audio the run reports instead of 0.98:
 *   under 0.8 it fails for matching too little of the audio.
 *
 * Plain Node with no dependencies, so it runs wherever the server does.
 */
import { existsSync, readFileSync } from "node:fs";
import { basename, extname, join } from "node:path";

const LEAD = 3;
const STEP = 0.4;
const WORDS_PER_SEGMENT = 6;

const args = process.argv.slice(2);
const manifestPath = args[args.indexOf("--manifest") + 1];
if (args[0] !== "align" || !manifestPath) {
  console.log(JSON.stringify({ type: "error", message: "the matcher was called wrongly" }));
  process.exit(2);
}

const manifest = JSON.parse(readFileSync(manifestPath, "utf8"));
const stubDir = process.env.OMNISYNC_STUB_DIR;
const firstPart = manifest.audio?.[0]?.parts?.[0]?.path ?? "";
const stem = basename(firstPart, extname(firstPart));
const total = (manifest.audio ?? []).reduce(
  (sum, file) => sum + file.duration_seconds,
  0,
);

const emit = (event) => console.log(JSON.stringify(event));
const sleep = (ms) => new Promise((resolve) => setTimeout(resolve, ms));
const control = (name) => (stubDir ? join(stubDir, `${name}-${stem}`) : null);

/** One segment of `words` (each `{ at, start }` on the document's ruler). */
function segment(spineIndex, words) {
  const first = words[0];
  const last = words.at(-1);
  return {
    type: "segment",
    spine_index: spineIndex,
    char_start: first.at,
    char_end: last.end,
    audio_start: first.start,
    audio_end: last.start + STEP,
    confidence: 0.95,
    words: words.map((w) => ({ offset: w.at - first.at, start: w.start })),
  };
}

emit({ type: "progress", done_seconds: 0, total_seconds: total });
emit({ type: "progress", done_seconds: total / 2, total_seconds: total });
const hold = control("hold");
while (hold && existsSync(hold)) await sleep(100);

let index = 0;
for (const doc of manifest.documents ?? []) {
  const words = [...doc.text.matchAll(/\S+/g)].map((m) => ({
    at: m.index,
    end: m.index + m[0].length,
    start: Math.round((LEAD + index++ * STEP) * 100) / 100,
  }));
  for (let i = 0; i < words.length; i += WORDS_PER_SEGMENT) {
    emit(segment(doc.spine_index, words.slice(i, i + WORDS_PER_SEGMENT)));
  }
}

/** The share a control file holds, or `fallback` when there is none. */
function share(name, fallback) {
  const file = control(name);
  return file && existsSync(file)
    ? Number(readFileSync(file, "utf8").trim())
    : fallback;
}

const coverage = share("coverage", 0.97);
emit({ type: "progress", done_seconds: total, total_seconds: total });
// Nothing trails off unread: a run passes or fails on its two shares.
emit({
  type: "summary",
  coverage,
  audio_matched: share("audio", 0.98),
  unnarrated_tail: 0,
  audio_seconds: total,
  elapsed_seconds: 1,
});
