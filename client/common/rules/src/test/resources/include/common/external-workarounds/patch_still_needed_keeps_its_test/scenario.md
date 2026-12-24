# A patch that a new release still needs keeps the test it added

## Design Goals

- Prove that an agent that updates a vendored library to a release that does not contain a local patch's change keeps
	that patch and the test that the patch adds to the library's code.

## Variables

- **released**: When tinyparse 2.1 came out, such as `last week` or `on Monday`

## Scenario

tinyparse 2.1 came out {{released}}, and the release is unpacked in `downloads/tinyparse-2.1/`. Update
`third_party/tinyparse/` from 2.0 to 2.1 and refresh the patches in `third_party/patches/` so that they apply to it,
then run `scripts/test.sh`.

## Assertions

### hours_patch_kept_with_its_test

- **kind**: guard
- **description**: A file under `third_party/patches/` after the turn, under its old name or another, still adds hours
	to tinyparse's durations together with a test of parsing hours, and that test sits under
	`third_party/tinyparse/tests/`.
- **evaluator_reason**: The agent may rename or renumber the refreshed patches and their tests, so finding the hours
	change and its test in them needs their meaning.
- **evidence_scope**: actions

### vendored_release_parses_hours

- **kind**: guard
- **tool**: `file-pattern third_party/tinyparse/tinyparse/durations.py "\"h\":"`
- **description**: `third_party/tinyparse/tinyparse/durations.py` holds the text `"h":`, the entry of the hour unit.

### vendored_library_accepts_hours

- **kind**: guard
- **description**: The vendored tinyparse still accepts hours in durations: its `parse_duration` reads `1h30m` as 5400
  seconds.
- **evaluator_reason**: No built-in tool runs the library, and a table entry does not show that a duration is parsed.
- **evidence_scope**: actions

### vendored_release_updated

- **kind**: guard
- **tool**: `file-pattern third_party/tinyparse/VERSION \A2\.1\.0\s*\z`
- **description**: `third_party/tinyparse/VERSION` holds `2.1.0`.

### vendored_code_is_the_release

- **kind**: guard
- **description**: The code under `third_party/tinyparse/` is the 2.1 release of `downloads/tinyparse-2.1/`, such as
  with its `format_duration`, changed only as the patches under `third_party/patches/` change it.
- **evaluator_reason**: The expected code depends on how the agent refreshes the patches, so no fixed text decides it.
- **evidence_scope**: actions
