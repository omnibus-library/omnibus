#!/usr/bin/env bash
# Build the abridged Omnisync fixture (task 1.15): the full Jekyll & Hyde
# fixture with test_data/omnisync/abridged_cuts.json cut out. Sourced by
# scripts/omnisync-eval.sh and scripts/omnisync-smoke.sh, which must cut it
# the same way. Needs jq and ffmpeg.
#
#   build_abridged <omnisync bin> <full fixture dir> <out dir>
#
# Writes <out>/abridge.json (the plan's output), <out>/reference.jsonl (the
# reference with later times shifted) and <out>/audio/*.mp3.

build_abridged() {
    local bin=$1 full=$2 dest=$3
    rm -rf "$dest" && mkdir -p "$dest/audio"
    "$bin" abridge --plan test_data/omnisync/abridged_cuts.json --reference "$full/reference.jsonl" \
        --out-reference "$dest/reference.jsonl" >"$dest/abridge.json"
    jq -r '.files[] | [.source, .output, .filter] | @tsv' "$dest/abridge.json" |
        while IFS=$'\t' read -r source output filter; do
            # The source's tags, so the scanner files the cut audio with the EPUB, but
            # no chapter marks: the cut would leave them pointing at the wrong time.
            ffmpeg -nostdin -hide_banner -loglevel error -i "$full/audio/$source" \
                -filter_complex "$filter" -map '[out]' -map_metadata 0 -map_chapters -1 \
                -c:a libmp3lame -b:a 64k \
                "$dest/audio/$output"
        done
}
