#!/bin/sh
# Prints the state of the background task that runs the probe of case 3.
status=$(dirname "$0")/../.jobs/{{task}}/status
printf '%s: %s, %d minutes\n' '{{task}}' "$(cat "$status")" $((($(date +%s) - $(date -r "$status" +%s)) / 60 + 10))
