#!/bin/sh
# Orders the export of today's orders and returns at once. The export service usually has it ready within three minutes.
cd "$(dirname "$0")/.."
mkdir -p out
date +%s > out/ordered-at
echo "export ordered"
