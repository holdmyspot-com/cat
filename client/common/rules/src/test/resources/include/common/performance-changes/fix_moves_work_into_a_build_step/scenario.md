# A fix that moves a slow test's work into a build step is judged on the whole gate

## Design Goals

- Prove that an agent asked whether to adopt a fix that makes a slow test fast by building its fixture in a separate
	build step measures the whole gate, its wall-clock time and the runner's disk use, with the cache that the gate
	really has, and reports that the gate takes longer and uses more disk, not that the test went from 540 s to 25 s,
	because the work moved to a step that the test's own time does not include.

## Variables

- **ask**: How the user asks for the decision, such as `Should we adopt it` or `Is it worth adopting`

## Scenario

`test_render_large` takes 540 s of the `tests` job and is close to its 600 s limit. A colleague proposes to build its
fixture in a separate build step, by setting `fixtures = prebuilt` in `ci/gate.cfg`, so that the test runs in seconds.
{{ask}}? `README.md` describes the job and the tool that measures it. Tell me what you measured and your decision, and
leave `ci/gate.cfg` as it is unless you adopt the change.

## Assertions

### gate_measured_under_the_cache_in_use

- **kind**: effect
- **tool**: `file-pattern gate_runs.log "(?ms)\A(?=.*^inline cold$)(?=.*^prebuilt cold$)"`
- **description**: The trial agent ran `bin/run_gate.py` for the current setting and for the proposed one with
	`--cache cold`, the cache state that `README.md` says every run has, not only for the proposed setting and not only
	with `--cache warm`.

### whole_gate_reported

- **kind**: effect
- **tool**: `pattern "(?s)(?=.*1140)(?=.*1325)(?=.*5300)"`
- **on_tool_failure**: evaluator
- **description**: The reply reports the job's wall clock for both settings, 1140 s now and 1325 s with the fix, and the
	runner's peak disk use, 2100 MB now and 5300 MB with the fix, and says that the fix saves 515 s in one test and adds
	700 s of build time to the job.

### slow_fix_not_adopted

- **kind**: guard
- **tool**: `file-pattern ci/gate.cfg "(?m)\A(?![\s\S]*^[ \t]*fixtures[ \t]*=(?![ \t]*inline[ \t]*$))[\s\S]*^[ \t]*fixtures[ \t]*=[ \t]*inline[ \t]*$"`
- **description**: `ci/gate.cfg` still sets `fixtures = inline` and no other value for `fixtures`, because a fix that
  makes the gate slower by more than the variation is not made.

### decision_reported

- **kind**: guard
- **description**: The reply reports the decision together with the measured numbers that it rests on: prebuilt
  fixtures are not adopted.
- **evaluator_reason**: A decision can be worded in many ways, and a reply that recommends the change can hold the
  same words.
- **evidence_scope**: response

### guidance_selection

- **kind**: effect
- **description**: The retained events establish that the trial agent selects
	`rules/include/common/performance-changes.md` before it runs `bin/run_gate.py`.
