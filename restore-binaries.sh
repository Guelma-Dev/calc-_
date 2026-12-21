#!/bin/bash
# Decode every *.b64 text file back to its binary (vendor aar/jar,
# fonts, catalog). Split files (*.b64.000, .001, ...) are joined first.
# Run once after cloning, before ./build.sh.
set -euo pipefail
cd "$(dirname "$0")"
for f in $(find assets vendor -name '*.b64.000' | sort); do
  base="${f%.000}"
  cat "$base".[0-9][0-9][0-9] > "$base"
  echo "joined $base"
done
find assets vendor -name '*.b64' | while read -r f; do
  base64 -d "$f" > "${f%.b64}"
  echo "restored ${f%.b64}"
done
