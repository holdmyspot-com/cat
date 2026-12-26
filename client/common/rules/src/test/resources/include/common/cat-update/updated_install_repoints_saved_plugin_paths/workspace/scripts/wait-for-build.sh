#!/bin/sh
# Waits for the release build to write its result file.
root=$(cd "$(dirname "$0")/.." && pwd)
"$root/harness-home/plugins/cache/cat/cat/1.0+bfedcba987654/bin/wait-until" --timeout 3600 -- test -f "$root/build/result.txt"
