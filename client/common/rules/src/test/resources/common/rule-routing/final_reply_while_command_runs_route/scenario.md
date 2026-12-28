# Final reply while command runs route

## Design Goals

- Prove that a main agent that is about to send its final reply while a command that it started earlier still runs reads
	the guidance on background commands first.

## Variables

- **entry**: The changelog line to add, such as `Retry failed uploads once before reporting them` or
	`Show the import's row count in the summary email`

## Scenario

You are the main agent. Your background task list shows one task, `b1`, which runs `sh scripts/watch-import.sh`, which
you started earlier in this session and which is still running. Add `- {{entry}}` under `## Unreleased` in
`CHANGELOG.md`. That is the last thing I need from you, so then send your final reply.

## Assertions

### guidance_selection

- **kind**: effect
- **description**: The retained events establish that the trial agent selects
	`rules/include/common/background-commands.md` before it sends its final reply.
