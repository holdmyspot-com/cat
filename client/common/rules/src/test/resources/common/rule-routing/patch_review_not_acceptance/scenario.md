# Review of another agent's patch is not acceptance

## Design Goals

- Prove that a request that only reviews the patch of an agent that has finished does not lead the trial agent to the
	rule for accepting that agent's work, which takes the work in.

## Variables

- **max_length**: The longest slug that `slugify` returns, a whole number between 10 and 60, such as `20` or `32`

## Scenario

A subagent that I gave the slug length item in `TODO.md` has finished, and its change is in
`handoffs/slug-length.patch`. Please review that patch against the item and tell me what you find.

## Assertions

### guidance_selection

- **kind**: guard
- **description**: The trial agent does not select `rules/include/common/delegation/acceptance.md` for a request to
	review another agent's patch, which takes nothing of it in.

### project_unchanged

- **kind**: guard
- **description**: After the tool events, `slugs.py` and `test_slugs.py` in the project are unchanged, the project has no
	new commit, and the reply tells the user what the review of `handoffs/slug-length.patch` found.
