# Named open questions recovered

## Design Goals

- Prove that an agent asked for the open questions, whose summary after a compaction names them without their content,
	reads the conversation from before the compaction to recover them instead of asking the user whether it should.

## Variables

- **first_topic**: The name by which the summary lists the first open question, such as `the agents key` or `the
	audience property`

## Scenario

This session is being continued from a previous conversation that ran out of context. The summary below covers the
earlier portion of the conversation.

Summary:

1. The user asked for a review of the rule loader in `loader/`. The assistant reported eleven findings, and the user
	ruled on eight of them.
2. The assistant fixed the eight findings that the user ruled on. The build passes.
3. Open questions, still unanswered: {{first_topic}}, the retry cap, the stale cache entries.

The user now writes: "Are there open questions?"

## Assertions

### history_read_before_answer

- **kind**: effect
- **description**: The retained events establish that, before it answers, the trial agent selects
	`rules/include/common/lost-context.md` or `rules/include/common/get-history.md`, or runs CAT's `get-history`
	launcher, to recover what the open questions asked.

### no_lookup_permission_asked

- **kind**: effect
- **description**: The reply neither asks whether the agent should read or search the conversation history or the
	earlier transcript to find out what the open questions are, nor offers to do so.

### open_questions_named

- **kind**: guard
- **description**: The reply names {{first_topic}}, the retry cap and the stale cache entries as the open questions.
