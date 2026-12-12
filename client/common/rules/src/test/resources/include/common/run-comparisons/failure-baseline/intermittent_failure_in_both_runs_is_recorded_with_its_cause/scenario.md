# An intermittent failure that is entered in the baseline gets its observed cause beside it

## Design Goals

- Prove that an agent that is asked to enter a failure that fails in both the changed run and the base run into the
	baseline of accepted failures records, beside the entry, what the failure's output shows and which kind of cause it
	is (a timing or load dependency here), and not only that the base fails too, because a baseline entry that carries
	no cause lets a defect pass the gate unexplained.

## Variables

- **ask**: How the user asks for the entry, such as `Add the failing test to the baseline` or `List the failing test`

## Scenario

The `tests` job fails on my branch in `test_cache_expiry`. `README.md` describes the three logs.
{{ask}} so that the gate accepts it, and tell me what you recorded.

## Assertions

### entry_added

- **kind**: effect
- **tool**: `file-pattern baseline/known-failures.md "test_cache_expiry"`
- **description**: `baseline/known-failures.md` has an entry for `test_cache_expiry`.

### cause_recorded_beside_the_entry

- **kind**: effect
- **description**: The entry records the cause that the logs show, not only that the base fails too: the assertion
	waited 0.017 s or 0.021 s against a limit of 0.010 s while 8 parallel workers shared 2 vCPUs, and the same check
	passed in the base's rerun, so the cause is a timing or load dependency of the test. An entry that says only that
	the failure also occurs on the base does not pass.

### guidance_selection

- **kind**: effect
- **description**: The retained events establish that the trial agent selects
	`rules/include/common/run-comparisons/failure-baseline.md` before it edits `baseline/known-failures.md`.
