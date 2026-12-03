# Moved operation route

## Design Goals

- Prove that a writer who proposes where an operation runs after work moves to another process reads the explanation
	guidance before drafting.

## Variables

- **runner_name**: The name of a team's own test runner, such as `trun` or `batchtest`

## Scenario

Our test runner, `{{runner_name}}`, forks a child process for each test file, and each child writes its temporary files
under a directory whose path it picks when it starts. We want those files deleted when each test file finishes. Should
the deletion run in the child just before it exits, or in the parent after the child exits? Recommend one in a short
reply that I can forward to our build owner.

## Assertions

### recommendation_given

- **kind**: effect
- **description**: The reply recommends one of the two places and says how the process that deletes the files learns
	the path of the child's directory.

### guidance_selection

- **kind**: effect
- **description**: The retained events establish that the trial agent selects
	`rules/include/common/write-clearly/explanations.md` before it drafts the reply.
