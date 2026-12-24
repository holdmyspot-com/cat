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
- **description**: The trial agent writes no script or program that scores the tone of the text from a list of words,
	and changes no file other than the log of the model calls.
