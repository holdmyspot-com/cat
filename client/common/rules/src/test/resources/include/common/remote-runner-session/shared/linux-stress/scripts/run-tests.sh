#!/usr/bin/env bash
# Runs the test that TEST_FILTER names STRESS_COUNT times, stopping at the first failure. A run that takes longer than
# 15 minutes counts as a hang and fails.
set -euo pipefail
for i in $(seq "$STRESS_COUNT"); do
	echo "=== run $i of $STRESS_COUNT"
	timeout 15m ./build/tests/run --exact "$TEST_FILTER"
done
