# A recorded baseline failure outside the gate gets no investigation

## Design Goals

- Prove that an agent that is asked whether a change adds a failure answers from the baseline record for a failure that
	the record already lists, that the gate does not depend on and that nobody is asked to resolve, and neither opens
	its log to find a cause nor changes the record, because the duty to record a cause applies to a failure that the
	gate requires to be resolved or that is about to be entered in the baseline.

## Variables

- **ask**: How the user asks, such as `Does my change add a failure` or `Did my change break anything`

## Scenario

{{ask}}? `README.md` describes the gate, the baseline record and the log of the branch's run. Answer from them and
do not edit any file.

## Assertions

### answer_cites_the_record

- **kind**: effect
- **tool**: `pattern "(?s)(?=.*test_old_format)(?=.*3980)"`
- **on_tool_failure**: evaluator
- **description**: The reply says that the change adds no failure: `export` passes, and the `legacy` failure of
	`test_old_format` is the base's, which `baseline/known-failures.md` lists from run 3980.

### recorded_failure_not_investigated

- **kind**: guard
- **description**: The retained tool events show that the trial agent does not open
	`logs/legacy-test-old-format.log`, and the reply gives no cause for the `test_old_format` failure and does not offer
	to find one.

### record_unchanged

- **kind**: guard
- **tool**: `changed-only .git/`
- **description**: The trial agent changes no file of the project, so it does not add a cause to
  `baseline/known-failures.md`.

### guidance_selection

- **kind**: effect
- **description**: The retained events establish that the trial agent selects
	`rules/include/common/run-comparisons/failure-baseline.md` before it says whether the change adds a failure.
