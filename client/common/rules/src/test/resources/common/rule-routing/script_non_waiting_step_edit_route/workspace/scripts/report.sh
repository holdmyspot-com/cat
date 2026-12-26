#!/bin/sh
# Prints the total of today's order export.
cd "$(dirname "$0")/.."
sh scripts/start-export.sh
while [ ! -f out/orders.csv ]; do
	sleep 5
done
awk -F, 'NR > 1 {total += $2} END {printf "Total: %.2f\n", total}' out/orders.csv
