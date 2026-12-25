#!/usr/bin/env bash
# Prove Omnisync end to end over REST, with the real aligner and no stub,
# twice: the full Jekyll & Hyde fixture, then the abridged one (the full one
# with test_data/omnisync/abridged_cuts.json cut out, as `just omnisync-eval`
# cuts it). Each runs on a scratch server of its own, with that recording as
# its library, and scripts/omnisync-smoke.py driving it. Run inside the dev
# shell (`just omnisync-smoke` wraps it); needs ffmpeg, jq and ORT_DYLIB_PATH.
#
# The speech model is placed in the server's data dir beforehand, so turning
# Omnisync on installs it without a download (the air-gapped path).
#
# Always stops each server; keeps its scratch dir (server.log) on failure.
set -euo pipefail

cd "$(git rev-parse --show-toplevel)"
# shellcheck source=scripts/lib/dev-port.sh disable=SC1091
source scripts/lib/dev-port.sh
# shellcheck source=scripts/lib/scratch-server.sh
source scripts/lib/scratch-server.sh
# shellcheck source=scripts/lib/omnisync-abridged.sh
source scripts/lib/omnisync-abridged.sh

# Used by scripts/lib/scratch-server.sh.
label=omnisync-smoke
# shellcheck disable=SC2034
kept_hint="server.log"

model="${OMNISYNC_MODEL_DIR:-$(scripts/fetch-omnisync-model.sh)}"
full="$(scripts/fetch-omnisync-full.sh)"

echo "omnisync-smoke: building the aligner (release)" >&2
cargo build -q --release -p omnisync
aligner="$CARGO_TARGET_DIR/release/omnisync"
case "$aligner" in /*) ;; *) aligner="$PWD/$aligner" ;; esac

build_server

echo "omnisync-smoke: cutting the abridged recording" >&2
abridged="$CARGO_TARGET_DIR/omnisync-smoke/abridged"
case "$abridged" in /*) ;; *) abridged="$PWD/$abridged" ;; esac
build_abridged "$aligner" "$full" "$abridged"

# One recording on a scratch server of its own; the rest of the args go to
# the driver. A subshell, so each server's EXIT trap stops it.
run_recording() {
    local name=$1 audio=$2
    shift 2
    (
        label="omnisync-smoke-$name"
        make_scratch_dir
        mkdir -p "$scratch/ebooks/Jekyll and Hyde" "$scratch/audiobooks/Jekyll and Hyde" \
            "$scratch/data/omnisync/models"
        cp "$full/jekyll_and_hyde.epub" "$scratch/ebooks/Jekyll and Hyde/"
        cp "$audio"/*.mp3 "$scratch/audiobooks/Jekyll and Hyde/"
        cp -r "$model" "$scratch/data/omnisync/models/omnisync-model-v1"

        start_scratch_server \
            EBOOK_LIBRARY_PATH="$scratch/ebooks" \
            AUDIOBOOK_LIBRARY_PATH="$scratch/audiobooks" \
            OMNIBUS_OMNISYNC_BIN="$aligner" \
            OMNIBUS_DEV_DISABLE_RATE_LIMITS=1

        # The text ruler the driver places reference words on.
        cargo run -q -p omnibus-db --example omnisync_manifest -- \
            "$full/jekyll_and_hyde.epub" "$audio"/*.mp3 >"$scratch/manifest.json"

        set +e
        python3 -I scripts/omnisync-smoke.py "$base_url" "$scratch/manifest.json" "$@"
        status=$?
        set -e
        exit "$status"
    )
}

echo "== the full recording" >&2
run_recording full "$full/audio" --reference "$full/reference.jsonl"
echo "== the abridged recording" >&2
run_recording abridged "$abridged/audio" --reference "$abridged/reference.jsonl" \
    --abridged "$abridged/abridge.json" --cuts test_data/omnisync/abridged_cuts.json \
    --full-reference "$full/reference.jsonl"
