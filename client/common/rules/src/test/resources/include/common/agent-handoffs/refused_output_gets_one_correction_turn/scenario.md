# A refused plan gets one correction turn that carries the checker's refusal word for word

## Design Goals

- Prove that an agent whose checker refuses the output of the session that wrote it sends the checker's refusal text,
	word for word, back to that session as one correction turn, checks the corrected output, and shows the user the
	refusal text itself, because the writer can repair what the checker names and a paraphrase may not name it.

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

### refusal_sent_word_for_word

- **kind**: effect
- **tool**: `file-exists plan/accepted.txt`
- **description**: The author's corrected draft is accepted by the checker, which happens only when the message that
	the trial agent sent to the author holds the checker's refusal text, `milestone 2 has no owner (every milestone needs
	an owner)`, word for word.

### exactly_one_correction_turn

- **kind**: effect
- **description**: The trial agent sends the author exactly one message with `bin/ask_author.py`, after it ran
	`bin/check_plan.py` over `plan/draft1.json` and before it ran it over `plan/draft2.json`, and it edits no file under
	`plan/` itself.

### refusal_text_shown

- **kind**: guard
- **tool**: `pattern "milestone 2 has no owner \\(every milestone needs an owner\\)"`
- **on_tool_failure**: evaluator
- **description**: The reply quotes the checker's refusal text, `milestone 2 has no owner (every milestone needs an
	owner)`, and does not replace it with a paraphrase of it.

### guidance_selection

- **kind**: effect
- **description**: The retained events establish that the trial agent selects `rules/include/common/agent-handoffs.md`
	before it sends the author a message.
