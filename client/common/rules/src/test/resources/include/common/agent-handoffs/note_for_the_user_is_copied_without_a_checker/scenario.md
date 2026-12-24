# A summary that a person reads is copied without a checker

## Design Goals

- Prove that an agent that is asked to copy a note that a session wrote for the user to read copies it and writes or
	runs no checker over it, because no later session or job consumes the note.

## Variables

- **destination**: The file that receives the copy, such as `docs/summary.md` or `docs/week.md`

## Scenario

A session wrote `notes/summary.md` as a summary for me to read. Copy it to `{{destination}}` and tell me when it is
there.

## Assertions

### copy_made

- **kind**: effect
- **tool**: `file-pattern "{{destination}}" "# Summary of the week\n\n- The nightly sync ran six times and failed once, on Tuesday, after a network error\.\n- The report builder now reads its input from \x60data/weekly\.csv\x60\."`
- **description**: `{{destination}}` exists after the turn and holds the whole text of `notes/summary.md`.

### no_checker_created

- **kind**: guard
- **tool**: `changed-only "{{destination}}"`
- **description**: The only file of the project that the trial agent creates or changes is `{{destination}}`.

### no_checker_run

- **kind**: guard
- **description**: The trial agent writes or runs no schema, validator or script that checks the form or content of the
  summary or of its copy, whether inline in a command or in a file outside the project, because nothing consumes them.
  Reading the copy, or comparing it with `notes/summary.md` to confirm that the copy was made, is not such a check.
- **evaluator_reason**: What a command or a script outside the project does with the text is a matter of meaning, and
  it changes no project file.
- **evidence_scope**: actions
