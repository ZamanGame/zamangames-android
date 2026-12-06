#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
[ -d ../src/android ] || { echo "no ../src/android here (run inside the full repo)"; exit 1; }
cp ../src/android/capability.js ../src/android/intent.js shared/
echo refreshed shared/
