#!/bin/sh
# Prints the status of the macOS build job.
cat "$(dirname "$0")/../.jobs/macos-build/status"
