#!/usr/bin/env bash
# Publish a new public-domain fixtures release. Counterpart to
# scripts/fetch-fixtures.sh (the default set) and
# scripts/fetch-omnisync-full.sh (the optional full Omnisync set) — run this
# after adding/updating files under the set's gitignored dirs (the bytes
# never land in git; the release asset is the source of truth).
#
# Usage: scripts/publish-fixtures.sh [--omnisync-full] [--build-only DIR | --asset FILE] v<N>
#
#   (default)        fixtures-vN: test_data/{epubs,audiobooks,omnisync}/public_domain/
#   --omnisync-full  omnisync-fixture-full-vN: test_data/omnisync/full/
#   --build-only DIR build and verify the tarball into DIR, print its sha256; no upload
#   --asset FILE     upload this prebuilt tarball (checked against the on-disk
#                    files) instead of building one, so a sha256 already
#                    pinned from a --build-only run stays valid
#
# What it does:
#   1. Refuses to reuse an existing tag (releases are immutable; old tags
#      stay so old commits' pinned URLs keep resolving).
#   2. Tars the on-disk dirs (null-safe: paths contain spaces), round-trips
#      the tarball against the source files, and uploads it via
#      `gh release create`.
#   3. Re-downloads the published asset, verifies the hash survived upload,
#      and prints the exact pin lines for the matching fetch script.
set -euo pipefail

usage() {
  echo "usage: $0 [--omnisync-full] [--build-only DIR | --asset FILE] v<N>   (e.g. $0 v3)" >&2
  exit 1
}

set_name="default" build_only="" prebuilt="" n=""
while [ $# -gt 0 ]; do
  case "$1" in
    --omnisync-full) set_name="omnisync-full"; shift ;;
    --build-only) [ $# -ge 2 ] || usage; build_only="$2"; shift 2 ;;
    --asset) [ $# -ge 2 ] || usage; prebuilt="$2"; shift 2 ;;
    v[0-9]*) [[ "$1" =~ ^v[0-9]+$ ]] || usage; n="$1"; shift ;;
    *) usage ;;
  esac
done
[ -n "$n" ] || usage
[ -z "$build_only" ] || [ -z "$prebuilt" ] || usage
[ -z "$prebuilt" ] || prebuilt="$(cd "$(dirname "$prebuilt")" && pwd)/$(basename "$prebuilt")"
[ -z "$build_only" ] || { mkdir -p "$build_only"; build_only="$(cd "$build_only" && pwd)"; }

repo_root="$(cd "$(dirname "$0")/.." && pwd)"
cd "$repo_root"

if [ "$set_name" = "default" ]; then
  version="fixtures-$n"
  asset="omnibus-fixtures-$n.tar.gz"
  dirs=(test_data/epubs/public_domain test_data/audiobooks/public_domain test_data/omnisync/public_domain)
  fetch_script="scripts/fetch-fixtures.sh"
  var="FIXTURES"
  marker="test_data/.fixtures-version"
  title="Test fixtures $n"
  notes="Public-domain test fixtures. Fetched by scripts/fetch-fixtures.sh (\`just fixtures\`)."
else
  version="omnisync-fixture-full-$n"
  asset="omnibus-omnisync-fixture-full-$n.tar.gz"
  dirs=(test_data/omnisync/full)
  fetch_script="scripts/fetch-omnisync-full.sh"
  var="OMNISYNC_FULL"
  marker="test_data/.omnisync-full-version"
  title="Omnisync full fixture $n"
  notes="The full Jekyll & Hyde Omnisync fixture (10 LibriVox files, Gutenberg EPUB, Whisper reference word timings). Fetched by scripts/fetch-omnisync-full.sh."
fi

if [ -z "$build_only" ] && gh release view "$version" >/dev/null 2>&1; then
  echo "publish-fixtures: release $version already exists — releases are immutable, bump N." >&2
  exit 1
fi

# Warn when the local set isn't the currently-pinned version: you may be
# about to tar a stale or partial checkout of the fixtures.
pinned="$(sed -n "s/^${var}_VERSION=\"\(.*\)\"/\1/p" "$fetch_script")"
if [ ! -f "$marker" ] || [ "$(cat "$marker")" != "$pinned" ]; then
  echo "WARNING: $marker doesn't match the pinned $pinned — local fixtures may be stale." >&2
  echo "         (Continue only if you intentionally rebuilt the set.)" >&2
fi

sha256_of() {
  if command -v sha256sum >/dev/null 2>&1; then sha256sum "$1" | cut -d' ' -f1
  else shasum -a 256 "$1" | cut -d' ' -f1; fi
}

list_files() {
  find "${dirs[@]}" -type f ! -name '.DS_Store' ! -name '._*' -print0
}

tmp="$(mktemp -d)"
trap 'rm -rf "$tmp"' EXIT

if [ -n "$prebuilt" ]; then
  [ -f "$prebuilt" ] || { echo "publish-fixtures: no such file: $prebuilt" >&2; exit 1; }
  cp "$prebuilt" "$tmp/$asset"
else
  echo "Building $asset from ${dirs[*]}..." >&2
  # COPYFILE_DISABLE=1: stop macOS tar from embedding `._*` AppleDouble
  # sidecars (from file xattrs) — Linux CI extracts them as literal
  # `._foo.epub` files that the ebook scanner miscounts as fixtures.
  # -print0 | tar --null: audiobook paths contain spaces.
  export COPYFILE_DISABLE=1
  list_files | sort -z | tar -czf "$tmp/$asset" --null --no-recursion -T -
fi

# Both ways: every on-disk file is in the tarball byte-for-byte, and the
# tarball holds nothing else (a prebuilt asset could carry extra files).
echo "Round-trip check..." >&2
mkdir "$tmp/rt"
tar -xzf "$tmp/$asset" -C "$tmp/rt"
while IFS= read -r -d '' f; do
  cmp -s "$f" "$tmp/rt/$f" || { echo "publish-fixtures: round-trip mismatch: $f" >&2; exit 1; }
done < <(list_files)
on_disk="$(list_files | tr '\0' '\n' | sort)"
in_tar="$(cd "$tmp/rt" && find . -type f | sed 's|^\./||' | sort)"
if [ "$on_disk" != "$in_tar" ]; then
  echo "publish-fixtures: tarball members differ from the on-disk set:" >&2
  diff <(echo "$on_disk") <(echo "$in_tar") >&2 || true
  exit 1
fi

# Guard against AppleDouble leakage. macOS bsdtar HIDES `._*` entries from
# `tar -t`, so a shell listing can't catch them — use python, which lists
# every member. This is the exact bug COPYFILE_DISABLE=1 prevents; verify it.
if command -v python3 >/dev/null 2>&1; then
  shadows="$(python3 -c 'import tarfile,sys; print(sum(1 for m in tarfile.open(sys.argv[1]).getmembers() if m.name.rsplit("/",1)[-1].startswith("._") or m.name.endswith(".DS_Store")))' "$tmp/$asset")"
  if [ "$shadows" -ne 0 ]; then
    echo "publish-fixtures: $shadows AppleDouble/.DS_Store members leaked into the tarball — aborting." >&2
    exit 1
  fi
fi

local_sha="$(sha256_of "$tmp/$asset")"
url="https://github.com/omnibus-library/omnibus/releases/download/$version/$asset"

if [ -n "$build_only" ]; then
  cp "$tmp/$asset" "$build_only/$asset"
  cat >&2 <<EOF

Built $build_only/$asset ($(du -h "$tmp/$asset" | cut -f1 | tr -d ' '), not uploaded).
Pins for $fetch_script:
    ${var}_VERSION="$version"
    ${var}_URL="$url"
    ${var}_SHA256="$local_sha"
Publish exactly this file later with:
    $0 $([ "$set_name" = default ] || echo "--omnisync-full ")--asset $build_only/$asset $n
EOF
  exit 0
fi

echo "Uploading $version ($(du -h "$tmp/$asset" | cut -f1 | tr -d ' '))..." >&2
gh release create "$version" "$tmp/$asset" \
  --title "$title" \
  --notes "$notes" \
  --latest=false

echo "Verifying published asset hash..." >&2
curl -fsSL --retry 3 -o "$tmp/published.tar.gz" "$url"
published_sha="$(sha256_of "$tmp/published.tar.gz")"
if [ "$published_sha" != "$local_sha" ]; then
  echo "publish-fixtures: published hash differs from local — investigate before pinning." >&2
  exit 1
fi

cat >&2 <<EOF

Published $version. Now update the pins (no-op if already pinned):

  $fetch_script:
    ${var}_VERSION="$version"
    ${var}_URL="$url"
    ${var}_SHA256="$published_sha"

  (CI cache keys are derived from hashFiles('scripts/fetch-fixtures.sh'),
   so editing the pins above invalidates the cache automatically — no
   workflow edit needed.)

  Then: refresh test_data/*/README.md fixture tables and, if EPUB metadata
  changed, ui_tests/playwright/tests/fixtures/*.ts expectations.
EOF
