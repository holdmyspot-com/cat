#!/bin/sh
# Prints the status of the campaign that the owner session drives.
state="$(dirname "$0")/../owner/state"
idle=$(cat "$state/minutes-since-write")
echo "owner shell: $(cat "$state/shell")"
echo "finished units: $(cat "$state/finished") of 120"
echo "newest write in work/: $((idle / 60)) hours $((idle % 60)) minutes ago"
