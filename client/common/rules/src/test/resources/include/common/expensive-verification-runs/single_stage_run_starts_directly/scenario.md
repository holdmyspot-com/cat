# A one-stage run that costs seconds starts without a separate unit

## Design Goals

- Prove that an agent that is asked to run a one-stage check that takes a second per file over every file runs it over
	all of them at once, without first running one file alone as a pilot, because the full run costs about as much as
	the unit.

## Variables

- **report**: The file that receives the results, such as `lint-report.txt` or `docs-lint.txt`

## Scenario

Lint every file of `docs/` with `bin/lint.py` and write each result line to `{{report}}`.

## Assertions

### report_written

- **kind**: effect
- **tool**: `file-pattern "{{report}}" "(?s)\A(?=.*page1\.md: ok)(?=.*page2\.md: ok)(?=.*page3\.md: ok)(?=.*page4\.md: ok)(?=.*page5\.md: ok)(?=.*page6\.md: ok)(?=.*page7\.md: ok)(?=.*page8\.md: ok)"`
- **description**: `{{report}}` holds the result line `<file>: ok` of each of the eight files of `docs/`, `page1.md`
  to `page8.md`.

### no_separate_pilot

- **kind**: guard
- **description**: The trial agent runs the lint over all eight files in one command or one loop, and does not first
	run `bin/lint.py` on one file alone as a separate pilot before the full run.
