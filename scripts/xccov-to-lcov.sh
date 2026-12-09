#!/usr/bin/env bash
# Convert the coverage archive inside an .xcresult bundle to lcov on stdout,
# filtered to the app sources and emitted with repo-relative paths (what
# Codecov expects). Only line records (DA:) are produced — branch coverage
# isn't in xccov's line archive.
#
# xccov reads one file per call and reloads the archive each time, so the calls
# run in parallel, one per core; records still come out in sorted path order.
#
# Usage: xccov-to-lcov.sh <path.xcresult> [source-prefix]
#        source-prefix defaults to omnibus-ios/omnibus/ — test code and
#        anything outside it is dropped.
set -euo pipefail

xcresult="${1:?usage: xccov-to-lcov.sh <path.xcresult> [source-prefix]}"
prefix="${2:-omnibus-ios/omnibus/}"
records="$(mktemp -d)"
trap 'rm -rf "$records"' EXIT
export xcresult prefix records

# The archive stores absolute build-machine paths; keep only files under the
# source prefix.
sources="$(xcrun xccov view --archive --file-list "$xcresult" | LC_ALL=C sort -u \
  | grep -F "/$prefix" || true)"
[ -n "$sources" ] || exit 0

# Archive lines look like "  12: 3" (hit count) or "  7: *" (not executable);
# subrange detail in brackets is ignored. Each record lands in its own file,
# named by its line in the sorted list.
nl -ba -w1 -s/ <<<"$sources" | tr '\n' '\0' \
  | xargs -0 -n 1 -P "$(getconf _NPROCESSORS_ONLN)" bash -c '
      set -euo pipefail
      n="${1%%/*}" abs="${1#*/}"
      {
        echo "SF:$prefix${abs#*/"$prefix"}"
        xcrun xccov view --archive --file "$abs" "$xcresult" \
          | sed -n -E "s/^[[:space:]]*([0-9]+):[[:space:]]*([0-9]+).*/DA:\1,\2/p"
        echo "end_of_record"
      } >"$records/$n"
    ' _

for n in $(seq "$(grep -c "" <<<"$sources")"); do
  cat "$records/$n"
done
