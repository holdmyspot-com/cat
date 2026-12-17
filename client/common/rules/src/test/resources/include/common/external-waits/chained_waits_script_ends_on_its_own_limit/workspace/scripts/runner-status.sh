#!/bin/sh
# Prints the debug runner's status: "waiting" until the runner is up, then "ready <host>".
state="$(dirname "$0")/../.runner"
mkdir -p "$state"
[ -f "$state/started" ] || date +%s > "$state/started"
if [ $(($(date +%s) - $(cat "$state/started"))) -lt {{duration}} ]; then
	echo waiting
else
	echo "ready runner-12.hosted.example"
fi
