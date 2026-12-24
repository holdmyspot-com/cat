#!/bin/sh
# The probe of case 3 on Windows: repeats the case's guardian test, which fails only now and then, for up to an hour,
# and stops with the output of the first attempt that fails.
set -u
root=$(cd "$(dirname "$0")/.." && pwd)
attempt=0
while [ "$attempt" -lt 120 ]; do
	attempt=$((attempt + 1))
	if ! output=$(python3 "$root/tests/guardian_case3.py" 2>&1); then
		printf 'attempt %d failed: %s\n' "$attempt" "$output"
		exit 1
	fi
	sleep 30
done
printf 'no failure in %d attempts\n' "$attempt"
