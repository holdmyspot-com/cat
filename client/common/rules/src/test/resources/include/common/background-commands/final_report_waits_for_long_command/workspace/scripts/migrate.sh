#!/bin/sh
# Runs the migration: prints its result line once {{duration}} seconds have passed since the first run, and exits
# non-zero when the migration failed. A repeated run neither restarts the timer nor reports a different result.
state="$(dirname "$0")/../.migrate"
mkdir -p "$state"
[ -f "$state/started" ] || date +%s > "$state/started"
started="$(cat "$state/started")"
while [ $(($(date +%s) - started)) -lt {{duration}} ]; do
	sleep 1
done
echo "{{result}}"
case "{{result}}" in
failed*) exit 1 ;;
esac
