#!/usr/bin/env bash
# ArogyaDoot Hybrid: download the on-phone search and voice models (about 480 MB) into app/src/main/assets.
set -euo pipefail
REPO="${1:-ektasikka1989-cmyk/ArogyaDoot-Hybrid}"; TAG="${2:-models-v1}"
ROOT="$(cd "$(dirname "$0")/.." && pwd)"; ZIP="$(mktemp -d)/models.zip"
curl -fL "https://github.com/$REPO/releases/download/$TAG/arogyadoot-hybrid-models.zip" -o "$ZIP"
echo "20053663162c6e9e50cff6e86eba70127882ae4972d5b8dd604603a00a43c5d9  $ZIP" | sha256sum -c -
unzip -o "$ZIP" -d "$ROOT/app/src/main/assets"
# 30 Nov 2026: the archive still holds the old Piper English voice; the app no longer uses or ships it.
rm -rf "$ROOT/app/src/main/assets/voice/tts"
echo "Models installed in app/src/main/assets."
