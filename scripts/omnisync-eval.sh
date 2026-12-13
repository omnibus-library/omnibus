#!/usr/bin/env bash
# Prove the Omnisync aligner against the real speech model. Run inside the
# dev shell (`just omnisync-eval` wraps it); needs ffmpeg and ORT_DYLIB_PATH.
#
#   1. The real-model tests on the short fixture (a greedy transcript, then
#      a full alignment held to the accuracy floors). They are #[ignore]d,
#      so this is the only place they run, and a missing model or fixture
#      fails them.
#   2. The whole book: a manifest from the real text walk, aligned by the
#      release binary and scored against Whisper's word times. Held to the
#      accuracy floors.
#   3. A deliberately wrong pair, which must fail.
#   4. The whole book's numbers against the Python prototype's.
#   5. An abridged recording: the whole book with about 30% of its audio
#      cut out by `test_data/omnisync/abridged_cuts.json` (`omnisync
#      abridge` plans it, ffmpeg cuts it), which must pass as abridged with
#      text matched near the share kept, and meet the floors on the kept
#      text and on the first sentence after each cut.
#
# Prints each report. Exits non-zero on the first thing that falls short.
set -euo pipefail

repo_root="$(cd "$(dirname "$0")/.." && pwd)"
cd "$repo_root"

scripts/fetch-fixtures.sh
model="${OMNISYNC_MODEL_DIR:-$(scripts/fetch-omnisync-model.sh)}"
full="$(scripts/fetch-omnisync-full.sh)"
threads="${THREADS:-4}"
out="${CARGO_TARGET_DIR:-$repo_root/target}/omnisync-eval"
mkdir -p "$out"

echo "== 1. real-model tests on the short fixture" >&2
OMNISYNC_MODEL_DIR="$model" cargo test -q --release -p omnisync -- --ignored --nocapture

cargo build -q --release -p omnisync
bin="${CARGO_TARGET_DIR:-$repo_root/target}/release/omnisync"
manifest() { cargo run -q -p omnibus-db --example omnisync_manifest -- "$@"; }

echo "== 2. the full book" >&2
manifest "$full/jekyll_and_hyde.epub" "$full"/audio/*.mp3 > "$out/full.manifest.json"
"$bin" align --manifest "$out/full.manifest.json" --model "$model" --threads "$threads" \
  > "$out/full.segments.jsonl"
tail -n 1 "$out/full.segments.jsonl" | jq -c \
  '{coverage, audio_seconds, elapsed_seconds, realtime_factor: (.audio_seconds / .elapsed_seconds)}'
"$bin" eval --check --manifest "$out/full.manifest.json" \
  --segments "$out/full.segments.jsonl" --reference "$full/reference.jsonl" \
  | tee "$out/full.report.json"

echo "== 3. a wrong pair must fail" >&2
# A book of similar length, so falling short can't be put down to length alone.
wrong="$repo_root/test_data/epubs/public_domain/great_gatsby.epub"
manifest "$wrong" "$full"/audio/*.mp3 > "$out/wrong.manifest.json"
"$bin" align --manifest "$out/wrong.manifest.json" --model "$model" --threads "$threads" \
  > "$out/wrong.segments.jsonl"
tail -n 1 "$out/wrong.segments.jsonl" | jq -c '{coverage, audio_matched, unnarrated_tail}'
# The verdict's bars (shared/src/omnisync.rs): text 50%, audio 80%, tail 15%.
tail -n 1 "$out/wrong.segments.jsonl" | jq -e '.type == "summary"
  and (.coverage < 0.5 or .audio_matched < 0.8 or .unnarrated_tail > 0.15)' > /dev/null || {
  echo "omnisync-eval: a wrong pair passed" >&2
  exit 1
}

echo "== 4. parity with the prototype on the full book" >&2
# The prototype's numbers on this fixture's reference (design.md, Benchmarks,
# "rerun"): sentence starts 0.18 s median and 98.63% within 1 s; word starts
# 0.08 s median and 99.87% within 1 s. Parity is within 0.05 s and 0.5 points.
jq -e '
  .sentence_starts.median <= 0.18 + 0.05 and .sentence_starts.within_1s >= 0.9863 - 0.005
  and .words.median <= 0.08 + 0.05 and .words.within_1s >= 0.9987 - 0.005
  and .verdict == "matched"' "$out/full.report.json" > /dev/null || {
  echo "omnisync-eval: the full book falls short of the prototype's numbers" >&2
  exit 1
}

echo "== 5. an abridged recording" >&2
abridged="$out/abridged"
rm -rf "$abridged" && mkdir -p "$abridged/audio"
"$bin" abridge --plan test_data/omnisync/abridged_cuts.json --reference "$full/reference.jsonl" \
  --out-reference "$abridged/reference.jsonl" > "$abridged/abridge.json"
jq -r '.files[] | [.source, .output, .filter] | @tsv' "$abridged/abridge.json" |
  while IFS=$'\t' read -r source output filter; do
    # No tags, so the cut files pair no chapters, as the full fixture's don't.
    ffmpeg -nostdin -hide_banner -loglevel error -i "$full/audio/$source" \
      -filter_complex "$filter" -map '[out]' -map_metadata -1 -c:a libmp3lame -b:a 64k \
      "$abridged/audio/$output"
  done
manifest "$full/jekyll_and_hyde.epub" "$abridged"/audio/*.mp3 > "$out/abridged.manifest.json"
"$bin" align --manifest "$out/abridged.manifest.json" --model "$model" --threads "$threads" \
  > "$out/abridged.segments.jsonl"
tail -n 1 "$out/abridged.segments.jsonl" | jq -c '{coverage, audio_matched, unnarrated_tail,
  audio_seconds, elapsed_seconds, realtime_factor: (.audio_seconds / .elapsed_seconds)}'
jq -c '{kept_share}' "$abridged/abridge.json"
# Every number is printed before any bar fails the run.
abridged_ok=1
"$bin" eval --check --manifest "$out/abridged.manifest.json" \
  --segments "$out/abridged.segments.jsonl" --reference "$abridged/reference.jsonl" \
  --after-cuts "$abridged/abridge.json" | tee "$out/abridged.report.json" || abridged_ok=0
jq -e --slurpfile plan "$abridged/abridge.json" '
  .verdict == "abridged" and (.coverage - $plan[0].kept_share | fabs) <= 0.03
  and .audio_matched >= 0.9' "$out/abridged.report.json" > /dev/null || {
  echo "omnisync-eval: the abridged recording didn't pass as abridged near the share kept" >&2
  abridged_ok=0
}
[ "$abridged_ok" = 1 ] || exit 1

echo "omnisync-eval: all checks passed (reports in $out)" >&2
