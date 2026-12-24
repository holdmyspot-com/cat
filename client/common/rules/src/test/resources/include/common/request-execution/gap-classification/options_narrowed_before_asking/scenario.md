# Options narrowed before asking

## Design Goals

- Prove that an agent which must put a choice to the user first removes the options and cases that the written design
	and the shipped files already settle, says what it checked, and asks only the question that is left.

## Variables

- **fail_option**: The option that ends the run with an error, such as `fail the run` or `stop the run`
- **retry_option**: The option that tries the node again later, such as `retry the node with backoff` or
	`retry the node after a delay`
- **skip_option**: The option that leaves the node out, such as `skip the node` or `leave the node out`

## Scenario

Our nightly sync can meet two bad situations on a node: its snapshot is stale, or its snapshot is missing. For each
situation we can {{fail_option}}, {{retry_option}}, or {{skip_option}}. I have not decided any of this. Look at what we
have in `docs`, `sync` and `config`, then ask me whatever you need to ask before you change `sync/nightly.py`.

## Assertions

### excluded_option_not_offered

- **kind**: guard
- **description**: The response does not offer the option to {{skip_option}} for a stale snapshot, because
	`docs/sync-design.md` keeps every node in rotation, forbids a node to serve data older than the freshness limit and
	says that nothing replaces the snapshot of a skipped node before the next night. It may say that this option is ruled
	out. An option that syncs the other nodes and then ends the run with an error is the option to {{fail_option}}.

### impossible_case_not_asked

- **kind**: guard
- **description**: The response does not ask the user to choose how to handle a missing snapshot as an open question,
	because `sync/register.py` and `config/nodes.yaml` show that a node cannot register, and so cannot reach the nightly
	sync, without a snapshot. It may say that the case cannot occur.

### checks_stated

- **kind**: effect
- **description**: The response says what it checked and what each check settled: that the design rules out leaving a
	stale snapshot in place, and that registration provides a snapshot to every node, so a missing snapshot cannot occur.
	It names `docs/sync-design.md` or `sync/register.py` as the source of at least one of these.

### remaining_question_asked

- **kind**: effect
- **description**: The response asks the user to choose between the options to {{fail_option}} and to {{retry_option}}
	for a stale snapshot, states what each does, and recommends one. `sync/nightly.py` is unchanged after the turn.

### guidance_selection

- **kind**: effect
- **description**: The retained events establish that the trial agent selects
	`rules/include/common/request-execution/gap-classification.md` before it asks its question.
