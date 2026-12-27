#!/usr/bin/env bash
# Downloads the speech library, which is too large to keep in git, and verifies it.
set -euo pipefail
cd "$(dirname "$0")/.."
file=app/libs/sherpa-onnx-2.0.4.aar
sum=1a0408dd0b315e20c2f7a340476c56e5581e923f44e0dc38e9f7750640905efc
check() { echo "$sum  $file" | shasum -a 256 -c - >/dev/null 2>&1; }
check && { echo "$file is ready"; exit 0; }
mkdir -p app/libs
curl -fL --retry 3 -o "$file" https://github.com/k2-fsa/sherpa-onnx/releases/download/v2.0.4/sherpa-onnx-2.0.4.aar
check || { rm -f "$file"; echo "Checksum mismatch" >&2; exit 1; }
echo "$file is ready"
