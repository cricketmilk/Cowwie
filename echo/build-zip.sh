#!/usr/bin/env bash
# Builds echo-room.zip, the file to upload under Plugins > Add New > Upload Plugin.
# usage: echo/build-zip.sh <where to put echo-room.zip>
set -euo pipefail
here="$(cd "$(dirname "$0")" && pwd)"
out="$(cd "$(dirname "$1")" && pwd)/$(basename "$1")"
rm -f "$out"
(cd "$here" && find echo-room -type f | LC_ALL=C sort | zip -q -X -9 "$out" -@)
echo "$out"
