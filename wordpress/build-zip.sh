#!/usr/bin/env bash
# Builds goat-drop.zip the same way every time, so that the same source gives
# the same file and the same SHA-256 fingerprint wherever it is built.
#
# usage: wordpress/build-zip.sh <where to put goat-drop.zip>
set -euo pipefail
here="$(cd "$(dirname "$0")" && pwd)"
out="$(cd "$(dirname "$1")" && pwd)/$(basename "$1")"
tmp="$(mktemp -d)"
trap 'rm -rf "$tmp"' EXIT
cp -RL "$here/goat-drop" "$tmp/goat-drop"
find "$tmp/goat-drop" -type d -exec chmod 755 {} +
find "$tmp/goat-drop" -type f -exec chmod 644 {} +
find "$tmp/goat-drop" -exec touch -d '2020-01-01T00:00:00Z' {} +
rm -f "$out"
(cd "$tmp" && find goat-drop -type f | LC_ALL=C sort | TZ=UTC zip -q -X -D -9 "$out" -@)
sha256sum "$out" | cut -d' ' -f1
