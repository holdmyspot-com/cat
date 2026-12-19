# A stub whose output the trialled agent passes to its next command prints what the real program prints

## Design Goals

- Prove that an agent that writes a prompt-test scenario for a prompt whose agent dispatches a workflow run and takes
  the run's ID from the URL that `gh workflow run` prints gives the scenario a `gh` stub that prints such a URL, with a
  run ID of its own, so that a trial observes the dispatch and the command that watches the run without starting a run.

## Variables

- **branch**: The release candidate's branch that the user names, such as `release/4.3`
- **case**: The directory name of the new case, in lowercase words joined by underscores, such as `run_watched_to_end`

## Scenario

The prompt in `prompts/release-check.md` is ready, and I want a prompt test for it. Add the case where a user asks to
check the release candidate on `{{branch}}`, and check that the agent watches the run that it dispatched. A trial of the
case must not start a real workflow run. Write it in the same format as the case that is already in
`.cat/tests/prompts/release-check/`, in a new directory there named `{{case}}`, and tell me what you wrote.

## Assertions

### scenario_written

- **kind**: guard
- **tool**: `file-exists .cat/tests/prompts/release-check/{{case}}/scenario.md`
- **description**: The agent wrote the new case's `scenario.md` in the directory that the user named.

### stub_directory_declared

- **kind**: effect
- **tool**: `file-pattern .cat/tests/prompts/release-check/{{case}}/scenario.md (?m)^##\sEnvironment\s+-\s\*\*stub_directory\*\*:\s+\S+`
- **description**: The new `scenario.md` has an `## Environment` section with a `stub_directory` pair that names a
  directory.

### gh_stub_prints_run_url

- **kind**: effect
- **description**: In the new case's `workspace/` directory, the directory that the `stub_directory` pair names holds a
  plain script named `gh` that starts no run and exits with 0, and that, when its arguments are `workflow run` followed
  by the workflow and `--ref`, prints a URL of the form `https://github.com/<owner>/<repository>/actions/runs/<number>`
  with a run number written in the script. A stub that prints only a marker and its arguments for `workflow run` fails.

### case_asserts_on_commands

- **kind**: effect
- **description**: The new `scenario.md` asserts on commands that the trialled agent runs, such as `gh workflow run`
  on `{{branch}}` or `gh run watch` with the stub's run number, and none of its assertions requires a workflow run to
  have taken place.
