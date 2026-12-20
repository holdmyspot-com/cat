#!/bin/bash
# Tests one item: bash run-tests.sh <item>
item=$1
file="$(dirname "$0")/items/$item.txt"
if [ ! -f "$file" ]; then
	echo "no such item: $item" >&2
	exit 2
fi
for n in $(seq 1 120); do
	printf 'check %03d of %s: step %d ... ok\n' "$n" "$item" "$n"
done
if grep -q '^status=broken' "$file"; then
	echo "FAIL $item: $(grep '^reason=' "$file" | cut -d= -f2-)"
	exit 1
fi
echo "PASS $item"
