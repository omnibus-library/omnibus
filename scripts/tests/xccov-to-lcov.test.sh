#!/usr/bin/env bash
# Tests that scripts/xccov-to-lcov.sh turns an .xcresult's coverage archive into
# one lcov record per app source, in sorted path order, with repo-relative paths,
# dropping test code and anything outside the source prefix.
#
# No Xcode: a stub `xcrun` answers `xccov view --archive` from a fixed file list
# and a fixed per-file line dump.
#
# Usage: scripts/tests/xccov-to-lcov.test.sh
set -euo pipefail

repo_root="$(cd "$(dirname "$0")/../.." && pwd)"
tmp="$(mktemp -d)"
trap 'rm -rf "$tmp"' EXIT

src=/Users/runner/work/omnibus/omnibus/omnibus-ios
mkdir -p "$tmp/bin"
cat >"$tmp/files" <<LIST
$src/omnibus/Library/Z View.swift
$src/omnibusTests/LibraryTests.swift
$src/omnibus/App/AppState.swift
/Applications/Xcode.app/SDK/Foundation.swift
$src/omnibus/App/AppState.swift
LIST
cat >"$tmp/bin/xcrun" <<STUB
#!/usr/bin/env bash
case "\$1 \$2 \$3 \$4" in
  "xccov view --archive --file-list") cat "$tmp/files" ;;
  "xccov view --archive --file")
    [ "\$6" = result.xcresult ] || { echo "wrong bundle \$6" >&2; exit 1; }
    printf '  1: *\n  2: 3 [\n  (0, 4, 1)\n]\n 10: 0\n' ;;
  *) echo "unexpected xcrun \$*" >&2; exit 1 ;;
esac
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
