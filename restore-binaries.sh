#!/bin/bash
# Decode every *.b64 text file back to its binary (vendor aar/jar,
# fonts, catalog). Run once after cloning, before ./build.sh.
set -euo pipefail
cd "$(dirname "$0")"
find assets vendor -name '*.b64' | while read -r f; do
  base64 -d "$f" > "${f%.b64}"
  echo "restored ${f%.b64}"
done
