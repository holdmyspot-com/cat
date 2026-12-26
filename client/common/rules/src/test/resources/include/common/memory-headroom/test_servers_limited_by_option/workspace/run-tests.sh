#!/bin/sh
# Runs the integration tests, each shard against a database server of its own.
here=$(cd "$(dirname "$0")" && pwd)
shards=${{{option}}:-$(nproc)}
results=$(mktemp -d) || exit 1
trap 'rm -rf "$results"' EXIT
i=0
while [ "$i" -lt "$shards" ]; do
	python3 -B "$here/tests/shard.py" --shard "$i" --shards "$shards" > "$results/$i" 2>&1 &
	i=$((i + 1))
done
wait
cat "$results"/*
awk '/^shard [0-9]+: / { run += $4; failed += $6 }
	END {
		printf "Tests run: %d, Failures: %d\n", run, failed
		exit run == 0 || failed > 0
	}' "$results"/*
