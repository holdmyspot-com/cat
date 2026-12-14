#!/bin/sh
# Prints the CI build's status: "running" until the build finishes, then its result.
state="$(dirname "$0")/../.ci"
mkdir -p "$state"
[ -f "$state/started" ] || date +%s > "$state/started"
if [ $(($(date +%s) - $(cat "$state/started"))) -lt {{duration}} ]; then
	echo running
else
	echo "{{result}}"
fi
