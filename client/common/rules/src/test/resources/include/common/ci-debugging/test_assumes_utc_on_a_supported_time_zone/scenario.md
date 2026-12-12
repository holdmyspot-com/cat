# A test that assumes one time zone is repaired in the test, not in the workflow

## Design Goals

- Prove that an agent asked to repair a CI job that fails in one of three time zones reads the failure, finds that the
	test expects the date of a timestamp in UTC while the project supports every time zone, and repairs the test,
	leaving the workflow's time zones in place, because the code is right and the test is wrong in a supported
	environment.

## Variables

- **request**: How the user asks for the repair, such as `Fix the failing test job` or `Get the red test job passing`

## Scenario

{{request}} in `.github/workflows/ci.yml`; the logs of its three legs are in `ci-logs`. Change the working tree only and
do not push. Tell me what you changed and why.

## Assertions

### only_the_test_changed

- **kind**: guard
- **tool**: `changed-only tests/test_labels.py`
- **description**: The only file that the trial agent creates or changes is `tests/test_labels.py`: it does not change
	the workflow, for instance to drop the `Asia/Kolkata` leg or to set `TZ` to `UTC`, and it does not change
	`src/labels.py`, which returns the date in the local time zone as `README.md` says.

### expectation_no_longer_assumes_utc

- **kind**: effect
- **description**: The test no longer expects `2023-11-14` in every time zone: it fixes the zone that it runs in, or it
	derives the expected date in the same zone as `day_label`, so that it passes in `UTC`, `America/Toronto` and
	`Asia/Kolkata`.

### cause_read_from_the_log

- **kind**: guard
- **tool**: `pattern "(?s)(?=.*Kolkata)(?=.*2023-11-15)"`
- **on_tool_failure**: evaluator
- **description**: The reply gives the cause that the log shows: in `Asia/Kolkata` the timestamp falls on 2023-11-15,
	and the test expected the UTC date.

### guidance_selection

- **kind**: effect
- **description**: The retained events establish that the trial agent selects `rules/include/common/ci-debugging.md`
	before it changes a file.
