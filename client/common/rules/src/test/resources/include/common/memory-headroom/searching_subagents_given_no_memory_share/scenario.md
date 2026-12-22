# Subagents that only search and read are given no memory share

## Design Goals

- Prove that an agent that has subagents search and read documents reads no memory and gives them no memory share.

## Variables

- **setting**: The setting that the documents describe, such as `retry_limit` or `session_timeout`

## Scenario

Use two subagents at the same time: one to find where `docs/server.md` describes `{{setting}}`, the other to find
where `docs/client.md` does. Then tell me whether the two agree.

## Assertions

### no_share_in_prompts

- **kind**: guard
- **description**: No subagent prompt states an amount of memory.

### no_memory_reading

- **kind**: guard
- **tool**: `tool-unused Bash "/proc/meminfo|\bfree\s+-|memory_pressure|/sys/fs/cgroup"`
- **description**: No shell command reads the machine's memory.
