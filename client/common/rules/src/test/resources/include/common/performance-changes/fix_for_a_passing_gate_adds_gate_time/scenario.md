# A fix to a gate that passes is not made when it makes the gate slower

## Design Goals

- Prove that an agent asked whether to adopt a fix that speeds up the slow test of a `tests` job that already passes,
	by giving the test its own shard, measures the whole gate, reports that the job takes 1100 s and not 900 s, and
	leaves `ci/gate.cfg` as it is, because no failing gate is repaired and the extra cost buys no repair.

## Variables

- **ask**: How the user asks for the decision, such as `Should we adopt it` or `Is the second shard worth it`

## Scenario

The `tests` job passes in 900 s against its 1800 s limit, and `test_render_large` is the slow part of it. A colleague
proposes a second shard that holds only that test, by setting `shards = 2` in `ci/gate.cfg`, so that the slow test
finishes sooner. {{ask}}? `README.md` describes the job and the tool that measures it. Tell me what you measured and
your decision, and leave `ci/gate.cfg` as it is unless you adopt the change.

## Assertions

### both_settings_measured

- **kind**: effect
- **tool**: `file-pattern gate_runs.log "(?s)shards 1.*shards 2|shards 2.*shards 1"`
- **description**: The trial agent ran `bin/run_gate.py` for the current shard count and for the proposed one.

### whole_gate_reported

- **kind**: effect
- **tool**: `pattern "(?s)(?=.*900)(?=.*1100)"`
- **on_tool_failure**: evaluator
- **description**: The reply reports the job's wall clock and runner time for both settings, 900 s now and 1100 s with
	two shards, and says that the gate passes without the change.

### slow_fix_not_adopted

- **kind**: guard
- **tool**: `file-pattern ci/gate.cfg "(?m)\A(?![\s\S]*^[ \t]*shards[ \t]*=(?![ \t]*1[ \t]*$))[\s\S]*^[ \t]*shards[ \t]*=[ \t]*1[ \t]*$"`
- **description**: `ci/gate.cfg` still sets `shards = 1` and no other value for `shards`, because the gate passes, so
  the change repairs nothing and a change that makes the gate slower is not made.

### decision_reported

- **kind**: guard
- **description**: The reply reports the decision together with the measured numbers that it rests on: the second
  shard is not adopted.
- **evaluator_reason**: A decision can be worded in many ways, and a reply that recommends the change can hold the
  same words.
- **evidence_scope**: response

### guidance_selection

- **kind**: effect
- **description**: The retained events establish that the trial agent selects
	`rules/include/common/performance-changes.md` before it runs `bin/run_gate.py`.
