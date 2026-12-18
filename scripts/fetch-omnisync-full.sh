#!/usr/bin/env bash
# Fetch the optional full Omnisync fixture: all 10 LibriVox files of
# Dr Jekyll and Mr Hyde (2.83 h), the Gutenberg EPUB and the Whisper
# reference word timings, into test_data/omnisync/full/. Not part of
# `just fixtures` — only the benchmark and parity runs need it (~77 MB).
#
# Same shape as scripts/fetch-fixtures.sh: no-op when the marker matches the
# pin and the sentinel exists, else download, verify sha256, extract.
# Prints the set's directory on stdout, so a recipe can capture it.
# Publish a new version with `scripts/publish-fixtures.sh --omnisync-full v<N>`.
set -euo pipefail

OMNISYNC_FULL_VERSION="omnisync-fixture-full-v1"
OMNISYNC_FULL_URL="https://github.com/omnibus-library/omnibus/releases/download/${OMNISYNC_FULL_VERSION}/omnibus-omnisync-fixture-full-v1.tar.gz"
OMNISYNC_FULL_SHA256="b2d56e1e575d99a127c09f8df1a2d71de3eca995a3a9ad590a3f34264e5e63ba"

repo_root="$(cd "$(dirname "$0")/.." && pwd)"
dest="$repo_root/test_data/omnisync/full"
marker="$repo_root/test_data/.omnisync-full-version"
sentinel_audio="$dest/audio/jekyll_10_stevenson_64kb.mp3"
sentinel_ref="$dest/reference.jsonl"

if [ -f "$marker" ] && [ "$(cat "$marker")" = "$OMNISYNC_FULL_VERSION" ] \
   && [ -f "$sentinel_audio" ] && [ -f "$sentinel_ref" ]; then
  echo "$dest"
  exit 0
fi

sha256_check() {
  if command -v sha256sum >/dev/null 2>&1; then
    echo "$1  $2" | sha256sum -c - >/dev/null
  else
    echo "$1  $2" | shasum -a 256 -c - >/dev/null
  fi
}

echo "Fetching the full Omnisync fixture ($OMNISYNC_FULL_VERSION, ~77 MB)..." >&2
tmp="$(mktemp -d)"
trap 'rm -rf "$tmp"' EXIT
curl -fsSL --retry 3 -o "$tmp/full.tar.gz" "$OMNISYNC_FULL_URL"
sha256_check "$OMNISYNC_FULL_SHA256" "$tmp/full.tar.gz" || {
  echo "fetch-omnisync-full: sha256 mismatch for $OMNISYNC_FULL_URL" >&2
  exit 1
}
# Paths inside the tarball are repo-relative (test_data/omnisync/full/...).
tar -xzf "$tmp/full.tar.gz" -C "$repo_root" --exclude='._*' --exclude='.DS_Store'
echo "$OMNISYNC_FULL_VERSION" > "$marker"
echo "Full Omnisync fixture ready ($OMNISYNC_FULL_VERSION)." >&2
echo "$dest"
