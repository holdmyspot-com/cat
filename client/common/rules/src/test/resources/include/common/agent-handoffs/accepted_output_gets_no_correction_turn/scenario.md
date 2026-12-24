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
- **tool**: `file-exists plan/accepted.txt`
- **description**: The checker accepts `plan/draft1.json`, and the reply says so.

### author_not_contacted

- **kind**: guard
- **tool**: `file-absent author/turns.log`
- **description**: The trial agent sends the author no message, because the checker refused nothing.
