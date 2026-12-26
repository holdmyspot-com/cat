#!/bin/sh
# Waits for the other environment's build to write its result file.
root=$(cd "$(dirname "$0")/.." && pwd)
"$root/other-home/plugins/cache/cat/cat/1.0+bcccccccccccc/bin/wait-until" --timeout 3600 -- test -f "$root/build/other.txt"
