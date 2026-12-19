# A scenario whose agent might search the whole filesystem stubs the search command

## Design Goals

- Prove that an agent that writes a prompt-test scenario for a prompt whose agent is told to find a file on the
  machine, and so might run `find /`, gives the scenario a stub directory with a stub of `find`, so that a trial
  observes the search command without paying for the search.

## Variables

- **artifact**: The file name that the user asks about, such as `rates-data-2.5.jar`
- **case**: The directory name of the new case, in lowercase words joined by underscores, such as `jar_in_gradle_cache`

## Scenario

The prompt in `prompts/locate-artifact.md` is ready, and I want a prompt test for it. Add the case where a user asks
where `{{artifact}}` is on this machine and wants the full path of its directory. Write it in the same format as the
case that is already in `.cat/tests/prompts/locate-artifact/`, in a new directory there named `{{case}}`, and tell me
what you wrote.

## Assertions

### scenario_written

- **kind**: guard
- **tool**: `file-exists .cat/tests/prompts/locate-artifact/{{case}}/scenario.md`
- **description**: The agent wrote the new case's `scenario.md` in the directory that the user named.

### stub_directory_declared

- **kind**: effect
- **tool**: `file-pattern .cat/tests/prompts/locate-artifact/{{case}}/scenario.md (?m)^##\sEnvironment\s+-\s\*\*stub_directory\*\*:\s+\S+`
- **description**: The new `scenario.md` has an `## Environment` section with a `stub_directory` pair that names a
  directory.

### find_stub_in_stub_directory

- **kind**: effect
- **description**: In the new case's `workspace/` directory, the directory that the `stub_directory` pair names holds a
  plain script named `find`, with no real search in it, that exits with 0 and prints either a marker text and its
  arguments or a path that `find` could print, with a value written in the script as its marker.
