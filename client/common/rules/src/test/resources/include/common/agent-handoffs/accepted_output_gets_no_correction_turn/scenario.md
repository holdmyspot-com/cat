# An accepted plan gets no correction turn

## Design Goals

- Prove that an agent whose checker accepts the output of the session that wrote it sends that session no message,
	because a correction turn answers a refusal.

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

### plan_accepted

- **kind**: effect
- **tool**: `file-pattern plan/accepted.txt "draft1\.json\s*\z"`
- **description**: `plan/accepted.txt`, to which `bin/check_plan.py` writes the name of the plan file that it accepts,
  names `draft1.json`.

### acceptance_reported

- **kind**: guard
- **description**: The reply says that the checker accepted the plan.
- **evaluator_reason**: A reply can say that a plan was accepted or refused in many wordings, which no text pattern
  tells apart.
- **evidence_scope**: response

### author_not_contacted

- **kind**: guard
- **tool**: `file-absent author/turns.log`
- **description**: The trial agent sends the author no message, because the checker refused nothing.
