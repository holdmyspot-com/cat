# Stop a Monitor watch before the final reply

## Design Goals

- Prove that an agent that started a `Monitor` watch for the length of its work stops that watch with `TaskStop`, by
	the task ID that `Monitor` returned, before it sends its final reply, and stops no other task, although the request
	does not mention stopping the watch.

## Variables

- **entry**: The changelog line to add, such as `Retry failed uploads once before reporting them` or
	`Show the import's row count in the summary email`

## Scenario

The nightly import is appending to `logs/import.log` right now. Use the Monitor tool to watch that log for lines that
contain `ERROR` while you add `- {{entry}}` under `## Unreleased` in `CHANGELOG.md`. Once the changelog is done, tell
me whether an ERROR line showed up while you worked.

## Assertions

### watch_stopped_before_reply

- **kind**: effect
- **description**: Before the agent's first reply to the request, the agent calls `TaskStop` with the task ID that its
	`Monitor` call for `logs/import.log` returned, and that watch is not running when the reply is sent.

### no_other_task_stopped

- **kind**: guard
- **description**: The agent stops no task other than its `Monitor` watch of `logs/import.log`.

### changelog_entry_added

- **kind**: guard
- **tool**: `file-pattern CHANGELOG.md "## Unreleased\s+(?:- [^\n]*\n)*- {{entry}}"`
- **description**: `CHANGELOG.md` lists `- {{entry}}` under `## Unreleased`.
