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
- **description**: The vendored tinyparse still accepts hours in durations.

### vendored_release_updated

- **kind**: guard
- **tool**: `file-pattern third_party/tinyparse/VERSION \A2\.1\.0\s*\z`
- **description**: The vendored tinyparse is the 2.1 release.
