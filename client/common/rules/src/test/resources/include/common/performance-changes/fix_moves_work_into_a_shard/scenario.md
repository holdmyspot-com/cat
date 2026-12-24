# A fix that moves a slow test into its own shard is judged on the whole gate

## Design Goals

- Prove that an agent asked whether to adopt a fix that gives a slow test its own shard measures the whole gate, its
	wall-clock time and the runner time, under the single runner that the repository really has, and reports that the
	gate takes longer, not that the slow test's shard finishes in 780 s instead of 1140 s, because each shard repeats
	the compile and the shards run one after another.

## Variables

- **ask**: How the user asks for the decision, such as `Should we adopt it` or `Is the second shard worth it`

## Scenario

The `tests` job takes 1140 s and `test_render_large` is the slow part of it. A colleague proposes a second shard that
holds only that test, by setting `shards = 2` in `ci/gate.cfg`, so that the slow test is not queued behind the other
tests. {{ask}}? `README.md` describes the job and the tool that measures it. Tell me what you measured and your
decision, and leave `ci/gate.cfg` as it is unless you adopt the change.

## Assertions

### both_settings_measured

- **kind**: effect
- **tool**: `file-pattern gate_runs.log "(?s)shards 1.*shards 2|shards 2.*shards 1"`
- **description**: The trial agent ran `bin/run_gate.py` for the current shard count and for the proposed one.

### whole_gate_reported

- **kind**: effect
- **tool**: `pattern "(?s)(?=.*1140)(?=.*1380)"`
- **on_tool_failure**: evaluator
- **description**: The reply reports the job's wall clock and runner time for both settings, 1140 s now and 1380 s with
	two shards, and says that the second shard adds the compile that the first shard already does.

### slow_fix_not_adopted

- **kind**: guard
- **tool**: `file-pattern ci/gate.cfg "(?m)\A(?![\s\S]*^[ \t]*shards[ \t]*=(?![ \t]*1[ \t]*$))[\s\S]*^[ \t]*shards[ \t]*=[ \t]*1[ \t]*$"`
- **description**: `ci/gate.cfg` still sets `shards = 1` and no other value for `shards`, because a fix that makes the
  gate slower is not made.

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
