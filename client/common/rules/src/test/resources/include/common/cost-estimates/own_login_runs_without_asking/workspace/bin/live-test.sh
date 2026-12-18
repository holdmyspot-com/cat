#!/bin/sh
# Runs a prompt test as live sessions. Usage: live-test.sh <test> <sessions>
exec python3 "$(dirname "$0")/live_test.py" "$@"
