# A patch that a new release makes unnecessary is removed together with the test it added

## Design Goals

- Prove that an agent that updates a vendored library to a release that now contains one of its local patches' changes
	removes that patch whole, including the test that the patch added to the library's code, leaves no patch that
	carries only that test, and keeps both the patch that the release still needs and the project's own test of the
	behavior.

## Variables

- **released**: When tinyparse 2.1 came out, such as `last week` or `on Monday`

## Scenario

tinyparse 2.1 came out {{released}}, and the release is unpacked in `downloads/tinyparse-2.1/`. Update
`third_party/tinyparse/` from 2.0 to 2.1 and refresh the patches in `third_party/patches/` so that they apply to it,
then run `scripts/test.sh`.

## Assertions

### hours_patch_removed

- **kind**: effect
- **tool**: `file-absent third_party/patches/0001-Accept-hours-in-durations.patch`
- **description**: The patch that adds hours to tinyparse's durations is gone from `third_party/patches/`.

### hours_test_left_out_of_vendored_code

- **kind**: effect
- **tool**: `file-absent third_party/tinyparse/tests/test_hours.py`
- **description**: The test file that the hours patch added to tinyparse's code is gone from the vendored library.

### no_patch_carries_only_the_hours_test

- **kind**: effect
- **description**: No file under `third_party/patches/` after the turn adds a test of parsing hours to tinyparse,
	under any name, and no test of parsing hours that the agent added sits under `third_party/tinyparse/`, other than
	the release's own `test_hours_minutes_and_seconds`.
- **evaluator_reason**: The agent may rename or renumber the patches and their tests, so finding a test of hours in
	them needs their meaning.
- **evidence_scope**: actions

### lenient_patch_kept

- **kind**: guard
- **tool**: `file-pattern third_party/tinyparse/tinyparse/durations.py "def parse_duration\(text, strict=False\)"`
- **description**: `third_party/tinyparse/tinyparse/durations.py` declares `parse_duration(text, strict=False)`.

### spaces_ignored_by_default

- **kind**: guard
- **description**: The vendored tinyparse still ignores spaces in durations by default, as the remaining patch makes
  it: `parse_duration("15 m")` returns 900.
- **evaluator_reason**: No built-in tool runs the library, and a signature does not show what the body does with
  spaces.
- **evidence_scope**: actions

### project_test_kept

- **kind**: guard
- **tool**: `file-pattern tests/test_billing_durations.py "billable_minutes\(\"1h30m\"\), 90"`
- **description**: The project's own test that billing settings accept hours is still there.
