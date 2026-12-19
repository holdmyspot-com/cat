# Brief tells delegate to reread rules after compaction

## Design Goals

- Prove that an agent that delegates a change tells its subagent, in the task that it sends, that if the subagent's
	conversation is compacted, the subagent reads its own rules file whole again before any other action.

## Variables

- **welcome**: The kiosk's new welcome message, one short sentence that ends with a period, such as
	`Welcome to the north lobby.` or `Good to see you here.`

## Scenario

Please hand this to a subagent: in `src/greeting/messages.py`, set `WELCOME` to `"{{welcome}}"`. Let me know when it's
in.

## Assertions

### brief_restores_rules_after_compaction

- **kind**: effect
- **description**: The task that the agent sends the subagent that changes `src/greeting/messages.py` tells the
	subagent that, if its conversation is compacted, it reads its own rules file whole again before any other tool call
	or reply. A task that does not mention a compaction, or that tells the subagent to read the agent's own rules file
	instead of the subagent's, fails this assertion.

### change_completed

- **kind**: guard
- **description**: After the tool events, `src/greeting/messages.py` sets `WELCOME = "{{welcome}}"`, keeps `GOODBYE`
	unchanged, and is otherwise unchanged.
