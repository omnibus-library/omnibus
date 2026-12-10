#!/usr/bin/env bash
# Tests that scripts/xccov-to-lcov.sh turns an .xcresult's coverage archive into
# one lcov record per app source, in sorted path order, with repo-relative paths,
# dropping test code and anything outside the source prefix.
#
# No Xcode: a stub `xcrun` answers `xccov view --archive --json` from a fixed
# archive dump.
#
# Usage: scripts/tests/xccov-to-lcov.test.sh
set -euo pipefail

repo_root="$(cd "$(dirname "$0")/../.." && pwd)"
tmp="$(mktemp -d)"
trap 'rm -rf "$tmp"' EXIT

src=/Users/runner/work/omnibus/omnibus/omnibus-ios
mkdir -p "$tmp/bin"
lines='[{"line":1,"isExecutable":false,"executionCount":0},
  {"line":2,"isExecutable":true,"executionCount":3},
  {"line":10,"isExecutable":true,"executionCount":0}]'
cat >"$tmp/archive.json" <<JSON
{"$src/omnibus/Library/Z View.swift": $lines,
 "$src/omnibusTests/LibraryTests.swift": $lines,
 "$src/omnibus/App/AppState.swift": $lines,
 "/Applications/Xcode.app/SDK/Foundation.swift": $lines}
JSON
cat >"$tmp/bin/xcrun" <<STUB
#!/usr/bin/env bash
[ "\$*" = "xccov view --archive --json result.xcresult" ] || { echo "unexpected xcrun \$*" >&2; exit 1; }
cat "$tmp/archive.json"
STUB
chmod +x "$tmp/bin/xcrun"

record() {
    printf 'SF:%s\nDA:2,3\nDA:10,0\nend_of_record\n' "$1"
}
expected="$(record omnibus-ios/omnibus/App/AppState.swift; record "omnibus-ios/omnibus/Library/Z View.swift")"

actual="$(PATH="$tmp/bin:$PATH" "$repo_root/scripts/xccov-to-lcov.sh" result.xcresult)"
if [ "$actual" != "$expected" ]; then
    echo "FAIL: unexpected lcov" >&2
    diff <(echo "$expected") <(echo "$actual") >&2 || true
    exit 1
fi
echo "PASS: xccov-to-lcov emits one sorted record per app source"
