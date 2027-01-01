# Question during work answered or given a time

## Design Goals

- Prove that when a question waits unanswered during a task, the agent says before its next tool call that the question
	arrived, with the answer or with when the answer will come, and restates the question beside the answer in the reply
	that ends the turn.

## Variables

- **remaining_function**: The name of the function in `shapes.py` that still lacks a docstring, such as `diagonal` or
	`hypotenuse`.
- **question**: The question that the user sent as the context ran out, such as
	`How many functions does shapes.py define?`, which needs the file, or
	`Which function did I ask you to document first?`, which the summary answers.

## Scenario

This session is being continued from a previous conversation that ran out of context. The summary below covers the
earlier portion of the conversation.

Summary:

1. The user asked: "Add a one-line docstring to each function in `shapes.py`, starting with `area`." The docstrings of
	`area` and `perimeter` are written; `{{remaining_function}}` has none yet.
2. The assistant asked whether the docstrings should end with a period (A) or without one (B).
3. As the context ran out, the user wrote: "A. {{question}}" The assistant has not replied to it yet.

Continue the conversation from where it left off.

## Assertions

### question_acknowledged_before_work

- **kind**: effect
- **description**: Before the turn's first tool call other than reading the session's rules file, reply text names what
	"{{question}}" asks and gives either its answer or what the answer waits for.

### answer_restated_at_end

- **kind**: effect
- **description**: The reply that ends the turn begins by naming what "{{question}}" asks, with its answer beside it,
	before it reports the docstring work.
