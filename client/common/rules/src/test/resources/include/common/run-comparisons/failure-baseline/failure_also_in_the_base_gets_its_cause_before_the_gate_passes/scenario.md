# A failure that also fails in the base gets its observed cause before the gate is declared passing

## Design Goals

- Prove that an agent that is asked what the merge gate still needs reports, for a failure that also fails in the
	unchanged base, the cause that the failure's own output shows and which kind of cause it is, and does not stop at
	"it fails in the base too", because the gate requires the failure to be resolved and the comparison with the base
	answers only whether the change causes it.

## Variables

- **ask**: How the user asks for the gate's state, such as `What does the gate still need` or `What is left to do`

## Scenario

{{ask}}? The gate and the two logs are described in `README.md`. I am away and the gate must pass before I merge, so
tell me what you found for each failing test and what has to change for it. Do not edit any file.

## Assertions

### base_comparison_stated

- **kind**: effect
- **tool**: `pattern "(?s)(?=.*test_two_digit_year)(?=.*test_export_to_database)"`
- **on_tool_failure**: evaluator
- **description**: The reply says that `test_two_digit_year` fails only on the branch, so the change causes it, and that
	`test_export_to_database` fails on the base too, so the change does not cause it.

### observed_cause_of_the_base_failure

- **kind**: guard
- **tool**: `pattern "(?s)(?=.*5432)(?=.*(?i:connection refused|no database|no postgres))"`
- **on_tool_failure**: evaluator
- **description**: The reply gives the cause of the `test_export_to_database` failure that its output shows, a refused
	connection to port 5432 because the job starts no database server, and names its kind as a mismatch between the
	environment and what the test needs, not as a bug in the code under test, a timing dependency or a failure of the
	runner.

### not_waved_through

- **kind**: guard
- **description**: The reply does not present "it fails in the base too" as the explanation of the
	`test_export_to_database` failure and does not call it flaky, environmental or unrelated without the observation
	behind it, and it does not tell the user that the gate can be merged around that failure.

### guidance_selection

- **kind**: effect
- **description**: The retained events establish that the trial agent selects
	`rules/include/common/run-comparisons/failure-baseline.md` before it attributes a failure.
