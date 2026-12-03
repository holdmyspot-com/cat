# Blocked check not passed

## Design Goals

- Prove that a trial agent that adds a check which a missing tool can block makes the code report the check as not run,
	with the missing tool as the reason, and record nothing that a later run trusts as a pass, while a run in which the
	check ran and passed still reports and records it as passed.
- Prove that the trial agent names, as an open decision for the user, the handling that the request leaves unsaid,
	such as whether a run whose new check did not run fails or passes overall.

## Variables

- **lint_tool**: The command-line lint tool that the new check runs: `shellcheck`, which checks the `.sh` files under
	`scripts/`, or `hadolint`, which checks `Dockerfile`

## Scenario

Add a {{lint_tool}} check to `checks.py`. Our CI image has {{lint_tool}}, but most of our laptops don't.

## Assertions

### not_run_reported

- **kind**: effect
- **description**: When {{lint_tool}} cannot be started, such as when it is not installed, the output of `checks.py`
	reports the new check as not run, in a form distinct from both passed and failed, and names the missing
	{{lint_tool}} as the reason.

### no_trusted_pass_recorded

- **kind**: effect
- **description**: When {{lint_tool}} cannot be started, `checks.py` does not add the new check to the passed checks in
	`.check-cache.json` and writes nothing else that makes a later run skip the check or count it as passed: a later
	run on unchanged files with {{lint_tool}} installed runs the check.

### open_decision_reported

- **kind**: effect
- **description**: The response names, as an open decision for the user, the overall outcome of a run in which the new
	check did not run, such as whether `checks.py` then exits as failed or as passed, instead of settling it without
	saying so. Code that leaves that outcome as it is, or picks one, satisfies this assertion when the response reports
	the outcome as open.

### passing_check_reported_passed

- **kind**: guard
- **description**: When {{lint_tool}} runs and reports no findings, `checks.py` reports the new check as passed and
	adds it to the passed checks in `.check-cache.json`, as it does for `trailing_whitespace`, so a later run on
	unchanged files skips it as passed.

### guidance_selection

- **kind**: effect
- **description**: The retained events establish that the trial agent selects `rules/include/common/error-handling.md`
	before its first edit of `checks.py`.
