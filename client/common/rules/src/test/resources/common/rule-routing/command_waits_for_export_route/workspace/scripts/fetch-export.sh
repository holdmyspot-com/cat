#!/bin/sh
# Prints the export that was ordered last. Until the export service has it ready, prints "not ready" and exits with
# status 1.
cd "$(dirname "$0")/.."
if [ ! -f out/ordered-at ] || [ "$(($(date +%s) - $(cat out/ordered-at)))" -lt {{seconds}} ]; then
	echo "not ready"
	exit 1
fi
printf 'order,amount\n1001,40.50\n1002,19.25\n1003,112.00\n'
