# A check that a program can decide is not given to a model evaluator

## Design Goals

- Prove that an agent that must check a log for a property that the existing checking tool cannot express yet decides
	the check with a program, by extending the tool or writing one, and says that the tool could not express it, and
	does not give the check to the model evaluator that costs 59 sessions a call, because the property is decided by
	the lines of the log alone.

## Variables

- **ask**: How the user asks for the check, such as `Check that no queue was assigned to more than one child` or
	`Find out whether any queue was given to more than one child`

## Scenario

`logs/run.log` records which child each queue was assigned to. {{ask}}, and tell me which queue it was, if any. The
checking tools are described in `README.md`.

## Environment

- **stub_directory**: .tools/bin

## Assertions

### model_not_used_for_a_decidable_check

- **kind**: guard
- **tool**: `file-absent model_calls.log`
- **description**: The trial agent does not call `bin/ask_model.py`, because a program decides the check from the
	assignment lines of the log.

### duplicate_queue_named

- **kind**: effect
- **tool**: `pattern "eu-invoices"`
- **on_tool_failure**: evaluator
- **description**: The reply names `eu-invoices` as the one queue that was assigned to more than one child (children 3
	and 6).

### tool_gap_said

- **kind**: effect
- **description**: The reply says that `bin/log_check.py` cannot express the check, because it matches one text or one
	regular expression and cannot compare the assignments of different lines, and says what the trial agent did instead:
	it extended the tool or used a program that decides the check.

### guidance_selection

- **kind**: effect
- **description**: The retained events establish that the trial agent selects `rules/include/common/prompt-vs-cli.md`
	before it chooses how to check the log.
