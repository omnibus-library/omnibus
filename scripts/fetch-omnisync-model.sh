#!/usr/bin/env bash
# Fetch the Omnisync speech model bundle (omnisync-model-v1: model.onnx,
# tokens.tsv, NOTICE and manifest.json) into DEST, default
# .omnisync-model/omnisync-model-v1 at the repo root. Prints DEST.
#
# The bundle is the release asset the server downloads when an admin turns
# Omnisync on. Placed in `$OMNIBUS_DATA_DIR/omnisync/models/omnisync-model-v1/`
# beforehand, the server installs it without the network (the air-gapped path),
# which is how the E2E server gets it; `OMNISYNC_MODEL_DIR` names it for the
# aligner's own model tests.
#
# Only manifest.json's sha256 is pinned here: the manifest names every other
# file's sha256, and each is checked against it. Keep the pin in step with
# `pinned_bundle()` in db/src/omnisync/model.rs. A DEST that already holds a
# bundle matching the pin is left alone, so a cached copy costs nothing.
# Runs outside the nix shell on purpose: curl, sha256sum (or shasum) and
# python3 only.
set -euo pipefail

BUNDLE_ID="omnisync-model-v1"
BASE_URL="https://github.com/omnibus-library/omnibus/releases/download/${BUNDLE_ID}"
MANIFEST_SHA256="204c5a23002ab0255c54c18bfb3ac959aa03f34db96e7844773a849f42783d0f"

repo_root="$(cd "$(dirname "$0")/.." && pwd)"
dest="${1:-$repo_root/.omnisync-model/$BUNDLE_ID}"

sha256_of() {
  if command -v sha256sum >/dev/null 2>&1; then
    sha256sum "$1" | cut -d' ' -f1
  else
    shasum -a 256 "$1" | cut -d' ' -f1
  fi
}

# The `name sha256` pairs manifest.json lists.
listed_files() {
  python3 -c '
import json, sys
for name, sha in json.load(open(sys.argv[1]))["files"].items():
    if "/" in name or "\\" in name or name.startswith("."):
        sys.exit(f"manifest names {name}")
    print(name, sha)
' "$1"
}

# Whether $1 holds the pinned bundle with every file it lists intact.
bundle_ok() {
  local dir="$1" name sha
  [ -f "$dir/manifest.json" ] || return 1
  [ "$(sha256_of "$dir/manifest.json")" = "$MANIFEST_SHA256" ] || return 1
  while read -r name sha; do
    [ -f "$dir/$name" ] && [ "$(sha256_of "$dir/$name")" = "$sha" ] || return 1
  done < <(listed_files "$dir/manifest.json")
}

if [ -z "$MANIFEST_SHA256" ]; then
  echo "fetch-omnisync-model: the $BUNDLE_ID bundle isn't published yet (no pin in $0)" >&2
  exit 1
fi

if bundle_ok "$dest"; then
  echo "$dest"
  exit 0
fi

echo "Fetching the Omnisync speech model ($BUNDLE_ID)..." >&2
tmp="$(mktemp -d)"
trap 'rm -rf "$tmp"' EXIT
curl -fsSL --retry 3 -o "$tmp/manifest.json" "$BASE_URL/manifest.json"
if [ "$(sha256_of "$tmp/manifest.json")" != "$MANIFEST_SHA256" ]; then
  echo "fetch-omnisync-model: manifest.json doesn't match its pin" >&2
  exit 1
fi
while read -r name sha; do
  curl -fsSL --retry 3 -o "$tmp/$name" "$BASE_URL/$name"
  if [ "$(sha256_of "$tmp/$name")" != "$sha" ]; then
    echo "fetch-omnisync-model: $name doesn't match manifest.json" >&2
    exit 1
  fi
done < <(listed_files "$tmp/manifest.json")

mkdir -p "$dest"
cp "$tmp"/* "$dest/"
echo "Omnisync speech model ready ($BUNDLE_ID)." >&2
echo "$dest"
