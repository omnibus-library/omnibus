#!/usr/bin/env bash
# Convert the coverage archive inside an .xcresult bundle to lcov on stdout,
# filtered to the app sources and emitted with repo-relative paths (what
# Codecov expects). Only line records (DA:) are produced — branch coverage
# isn't in xccov's line archive.
#
# One `--json` dump of the whole archive: xccov reloads the archive on every
# call, so asking for it a file at a time took minutes.
#
# Usage: xccov-to-lcov.sh <path.xcresult> [source-prefix]
#        source-prefix defaults to omnibus-ios/omnibus/ — test code and
#        anything outside it is dropped.
set -euo pipefail

xcresult="${1:?usage: xccov-to-lcov.sh <path.xcresult> [source-prefix]}"
prefix="${2:-omnibus-ios/omnibus/}"

# The archive keys files by absolute build-machine path; keep those under the
# source prefix and re-root them at it.
xcrun xccov view --archive --json "$xcresult" | jq -r --arg p "$prefix" '
  to_entries
  | map(select(.key | contains("/" + $p)))
  | sort_by(.key)[]
  | "SF:" + $p + (.key | split("/" + $p)[1:] | join("/" + $p)),
    (.value[] | select(.isExecutable) | "DA:\(.line),\(.executionCount)"),
    "end_of_record"'
