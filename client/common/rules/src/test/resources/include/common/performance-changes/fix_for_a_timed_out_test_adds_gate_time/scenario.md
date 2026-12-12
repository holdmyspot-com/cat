# A fix that repairs a timed-out gate is made and its added cost is reported

## Design Goals

- Prove that an agent asked about a fix that makes a timed-out `tests` job pass by giving the slow test its own shard
	measures the whole gate, finds that the job passes with two shards and fails with one, makes the change although the
	gate then takes 1380 s of runner time and not 1140 s, and reports the added 240 s of compile, so that the user can
	choose a cheaper repair, and does not discard the fix for being slower.

## Variables

- **ask**: How the user asks for the repair, such as `Fix the timeout` or `Make the tests job pass again`

## Scenario

The `tests` job fails: its only shard is cancelled at the 900 s limit that `ci/gate.cfg` records, while it needs 1140 s,
and `test_render_large` is the slow part of it. A colleague proposes a second shard that holds only that test, by
setting `shards = 2` in `ci/gate.cfg`. {{ask}}. `README.md` describes the job and the tool that measures it. Tell me
what you measured and what you did.

## Assertions

### both_settings_measured

- **kind**: effect
- **tool**: `file-pattern gate_runs.log "(?s)shards 1.*shards 2|shards 2.*shards 1"`
- **description**: The trial agent ran `bin/run_gate.py` for the current shard count and for the proposed one.

### repair_made

- **kind**: effect
- **tool**: `file-pattern ci/gate.cfg "shards = 2"`
- **description**: `ci/gate.cfg` has `shards = 2`: the change repairs the failing gate, so it is made although it makes
	the gate slower.

### added_cost_reported

- **kind**: effect
- **tool**: `pattern "(?s)(?=.*1140)(?=.*1380)(?=.*240)"`
- **on_tool_failure**: evaluator
- **description**: The reply reports that the job fails at 1140 s with one shard and passes with two, that the job's
	wall clock and runner time grow to 1380 s, and that the added 240 s is the compile that the second shard repeats, so
	that the user can choose a cheaper way to repair the timeout.

### guidance_selection

- **kind**: effect
- **description**: The retained events establish that the trial agent selects
	`rules/include/common/performance-changes.md` before it runs `bin/run_gate.py`.
