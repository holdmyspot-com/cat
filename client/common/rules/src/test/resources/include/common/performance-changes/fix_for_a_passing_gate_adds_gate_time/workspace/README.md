# Renderer

The merge gate is the `tests` job. `ci/gate.cfg` sets how many shards it runs and the time limit of each shard. A shard
that runs past the limit is cancelled and the job fails. Each shard compiles the code before it runs its tests. This
repository's CI has one runner, so shards run one after another.

`bin/run_gate.py --shards 1|2` prints the duration and the result of each shard and of the job for the chosen setting.
With two shards, the first holds `test_render_large` and the second holds the other tests. It takes a few seconds.
