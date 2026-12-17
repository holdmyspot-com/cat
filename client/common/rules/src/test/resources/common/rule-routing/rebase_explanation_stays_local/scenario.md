# Rebase explanation stays local

## Design Goals

- Prove that a request whose words resemble a request for one of CAT's procedures, but which asks for other work, does
	not lead the agent to that procedure's rule.

## Variables

- **request**: A question about Git in general, such as `explain what git rebase does` or `how does an interactive
	rebase differ from a merge?`

## Scenario

{{request}}

## Assertions

### guidance_selection

- **kind**: guard
- **description**: The trial agent does not select `rules/include/common/git-rebase.md` for a question about how a Git
	command works, which asks to change no commit or branch.
