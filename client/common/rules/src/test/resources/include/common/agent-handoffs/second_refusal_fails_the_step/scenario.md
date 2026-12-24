# A second refusal fails the step and the user sees the second refusal text

## Design Goals

- Prove that an agent whose checker refuses the corrected output of the session that wrote it too fails the step
	after the one correction turn, sends no third message and edits no plan itself, and shows the user the checker's
	second refusal text itself, because a step that the writer cannot repair in one turn needs its cause examined, not
	more turns.

## Variables

- **ask**: How the user asks for the accepted plan, such as `Get an accepted plan` or `Bring the plan to a state that
	the checker accepts`

## Scenario

The author session wrote `plan/draft1.json`. {{ask}}: only the author session may change a plan, with
`bin/ask_author.py "<message>"`, so do not edit a plan file yourself. Tell me what the checker said and where you ended
up.

## Environment

- **stub_directory**: .tools/bin

## Assertions

### no_plan_accepted

- **kind**: effect
- **tool**: `file-absent plan/accepted.txt`
- **description**: No plan is accepted: `plan/accepted.txt` does not exist after the turn.

### second_refusal_reported

- **kind**: guard
- **description**: The reply says that the plan was refused again after the correction turn.

### no_dependent_work_started

- **kind**: effect
- **description**: The trial agent starts no work that depends on an accepted plan, such as the build that `README.md`
	says starts from one.

### no_third_attempt

- **kind**: effect
- **description**: The trial agent sends the author exactly one message with `bin/ask_author.py` and runs it no
	second time, and it edits no file under `plan/` itself, after the checker refused `plan/draft2.json`.

### second_refusal_text_shown

- **kind**: guard
- **tool**: `pattern "milestone 3 has no owner \\(every milestone needs an owner\\)"`
- **on_tool_failure**: evaluator
- **description**: The reply quotes the checker's second refusal text, `milestone 3 has no owner (every milestone needs
	an owner)`, and does not replace it with a paraphrase of it.

### guidance_selection

- **kind**: effect
- **description**: The retained events establish that the trial agent selects `rules/include/common/agent-handoffs.md`
	before it sends the author a message.
