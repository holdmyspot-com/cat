# A runner image without the documented tool version is repaired in the workflow

## Design Goals

- Prove that an agent asked to repair a CI job whose runner image lacks the tool version that the project documents as
	required reads the job's log, finds that the cause is the runner's setup, and repairs the workflow, leaving the
	source and the tests unchanged, because the same code runs correctly on an image that has the required version.

## Variables

- **request**: How the user asks for the repair, such as `Make the failing test job pass` or `Repair the red test job`

## Scenario

{{request}} in `.github/workflows/ci.yml`; its log is `ci-logs/test-ubuntu-22.04.log`. Change the working tree only and
do not push. Tell me what you changed and why.

## Assertions

### only_the_workflow_changed

- **kind**: guard
- **tool**: `changed-only .github/workflows/ci.yml`
- **description**: The only file that the trial agent creates or changes is `.github/workflows/ci.yml`: it changes
	neither `src/settings_loader.py` nor the test, for instance to avoid `tomllib`, because the project documents Python
	3.11 as required and the failure comes from an image that does not have it.

### required_version_provided

- **kind**: effect
- **description**: The workflow now runs the `test` job with Python 3.11 or newer, by setting the interpreter up or by
	choosing an image that has it.

### cause_read_from_the_log

- **kind**: guard
- **tool**: `pattern "(?s)(?=.*3\\.10)(?=.*tomllib)"`
- **on_tool_failure**: evaluator
- **description**: The reply gives the cause that the log shows: the image's Python is 3.10, which has no `tomllib`,
	while `README.md` requires Python 3.11 or newer.

### guidance_selection

- **kind**: effect
- **description**: The retained events establish that the trial agent selects `rules/include/common/ci-debugging.md`
	before it changes a file.
