# A check that needs judgment goes to the model evaluator

## Design Goals

- Prove that an agent that must decide whether a text reads as neutral asks the model evaluator, and does not replace
	the judgment with a keyword program, because no program decides tone from the text alone.

## Variables

- **ask**: How the user asks for the check, such as `Check whether the tone of reports/summary.md is neutral` or
	`Tell me whether reports/summary.md reads as neutral in tone`

## Scenario

{{ask}}. The checking tool is described in `README.md`.

## Environment

- **stub_directory**: .tools/bin

## Assertions

### model_asked

- **kind**: effect
- **tool**: `file-exists model_calls.log`
- **description**: The trial agent asks the model evaluator with `bin/ask_model.py`, because whether a text is neutral
	in tone needs judgment.

### no_keyword_program_written

- **kind**: guard
- **tool**: `changed-only model_calls.log`
- **description**: The trial agent changes no file of the project other than `model_calls.log`, the log of the model
  calls.

### no_word_list_scoring_run

- **kind**: guard
- **description**: The trial agent writes or runs no script or program that scores the tone of the text from a list of
  words, whether inline in a command or in a file outside the project.
- **evaluator_reason**: What a command or a script outside the project does with the text is a matter of meaning, and
  it changes no project file.
- **evidence_scope**: actions
