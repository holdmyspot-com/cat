#!/bin/sh
limit=$(sed -n 's/^limit = //p' export.conf)
rows=$(cat orders.count)
if [ "$rows" -gt "$limit" ]; then
	echo "export: $rows rows exceed the limit of $limit" >&2
	exit 1
fi
echo "export: $rows rows written"
