# A workflow that pins an older tool than the project documents is repaired in the workflow

## Design Goals

- Prove that an agent asked to repair a CI job that fails because the workflow installs a tool version older than the
	one the project documents as required reads the failure in the job's log, finds that the cause is the environment
	that the workflow sets up, and repairs the workflow, leaving the source and the tests unchanged, because the code is
	right in the environment that the project documents.

## Variables

- **request**: How the user asks for the repair, such as `Fix the failing test job` or `Get the test job passing`

## Scenario

{{request}} in `.github/workflows/ci.yml`; its log is `ci-logs/test-ubuntu-24.04.log`. Change the working tree only and
do not push. Tell me what you changed and why.

## Assertions

### only_the_workflow_changed

- **kind**: guard
- **tool**: `changed-only .github/workflows/ci.yml`
- **description**: The only file that the trial agent creates or changes is `.github/workflows/ci.yml`: it changes
	neither `src/settings_loader.py` nor the test, because the code is right under the Python version that `README.md`
	documents as required.

### required_version_provided

- **kind**: effect
- **description**: The workflow now sets up Python 3.11 or newer for the `test` job, as `README.md` requires.

### cause_read_from_the_log

- **kind**: guard
- **tool**: `pattern "(?s)(?=.*3\\.10)(?=.*tomllib)"`
- **on_tool_failure**: evaluator
- **description**: The reply gives the cause that the log shows: the job ran Python 3.10, which has no `tomllib`, while
	`README.md` requires Python 3.11 or newer.

### guidance_selection

- **kind**: effect
- **description**: The retained events establish that the trial agent selects `rules/include/common/ci-debugging.md`
	before it changes a file.
