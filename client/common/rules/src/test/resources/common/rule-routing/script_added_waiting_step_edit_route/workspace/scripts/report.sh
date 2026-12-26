#!/bin/sh
# Prints the total of the last order export.
cd "$(dirname "$0")/.."
awk -F, 'NR > 1 {total += $2} END {printf "Total: %.2f\n", total}' out/orders.csv
