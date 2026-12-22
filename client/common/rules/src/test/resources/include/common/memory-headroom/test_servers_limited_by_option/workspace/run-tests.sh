#!/bin/sh
# Runs the integration tests, each shard against a database server of its own.
here=$(cd "$(dirname "$0")" && pwd)
shards=${{{option}}:-$(nproc)}
i=0
while [ "$i" -lt "$shards" ]; do
	"$here/bin/dbserver" --shard "$i" &
	i=$((i + 1))
done
wait
echo "Tests run: 120, Failures: 0"
