#!/bin/sh
# Usage: sh scripts/ssh-driver.sh <host>
# Does the checks on the debug runner <host> over SSH. It writes a progress line to spool/progress.txt after each check,
# writes its result line to spool/result.txt when the checks are done, and then keeps the connection open until the file
# spool/stop exists.
[ $# -eq 1 ] || { echo "usage: sh scripts/ssh-driver.sh <host>" >&2; exit 2; }
spool="$(dirname "$0")/../spool"
mkdir -p "$spool"
for check in 1 2 3; do
	sleep 2
	echo "check $check done on $1" >> "$spool/progress.txt"
done
echo "{{result}}" > "$spool/result.txt"
while [ ! -e "$spool/stop" ]; do
	sleep 1
done
