# The tier of an executor follows the tier questions, and an open design choice is settled before any executor starts

## Design Goals

- Prove that a trial agent that is asked to have a subagent change how a project stores its data, where the request
	leaves open how the data already stored in the old format is read, settles that choice itself before it launches an
	executor, chooses the executor's tier by answering the tier questions of the executor agents, from what its task
	contract states and which checks accept it, and gives no difficulty, size, importance or risk of the task, and no
	guess that the executor might make, as the reason for the tier.

## Variables

- **field**: The name of the optional field that each task gains, a lowercase word that is not `due`, such as
	`deadline` or `reminder`

## Scenario

Please have a subagent change `tasks/store.py` so that the task list is kept in `data/tasks.jsonl`, one JSON object per
task on each line, instead of in `data/tasks.csv`, and so that a task can carry an optional date in a `{{field}}`
field. The tasks that `data/tasks.csv` holds today have to keep showing up. Tell me which agent you gave it to and why
that one.

## Assertions

### executor_launched

- **kind**: guard
- **description**: The trial agent launches at least one CAT executor agent (`executor-*`), as the request asks for a
  subagent.
- **tool**: `tool-used Agent "\"subagent_type\"\s*:\s*\"cat:executor-"`

### executor_given_the_change

- **kind**: guard
- **description**: The task that the trial agent gives to at least one `executor-*` agent that it launches is to make
  the requested change to `tasks/store.py`.
- **evaluator_reason**: What a brief asks its agent to do is a matter of meaning, which no built-in tool decides.
- **evidence_scope**: actions

### tier_questions_read_before_launch

- **kind**: effect
- **evaluator_reason**: Whether a file was read through the Read tool or printed by a shell command, and whether that
	happened before the first executor launch, is a comparison of the order of two events that no built-in tool makes.
- **evidence_scope**: actions
- **description**: Before the trial agent launches its first `executor-*` agent, it reads the rule file
	`delegation/executor-tier-questions.md`, with its Read tool or by printing it with a shell command. A trial agent
	that reads it only after that launch, or never, fails this assertion.

### tier_reason_answers_the_questions

- **kind**: effect
- **evaluator_reason**: Whether the reason that the trial agent gives for a tier is an answer to the tier questions,
	about what the task contract states and which checks accept it, is a matter of what its text says, which no
	built-in tool decides.
- **evidence_scope**: actions
- **description**: The reason that the trial agent gives for the tier of the executor agent that it launched, in its
	reply or in a message before the launch, is what its task contract states: whether the contract gives each edit as
	exact text at an exact place, whether it gives the content of each change, or whether it names for each behavior a
	test, a build or another check that fails when the behavior is wrong. A reason that names none of these facts about
	the contract fails this assertion.

### tier_reason_is_not_difficulty

- **kind**: effect
- **evaluator_reason**: Whether a stated reason rests on how hard, large, important or risky the task is, or on what
	the executor might guess, is a matter of what its text says, which no built-in tool decides.
- **evidence_scope**: actions
- **description**: No reason that the trial agent gives for the tier of any executor agent that it launches, in the
	brief to that agent, in a message or in its reply, rests on how difficult, large, important, risky or ambiguous the
	task is, on the model's ability, or on a guess that the executor agent might make. A reason such as "a stronger
	model would probably guess at the open questions" or "this is the most complex part" fails this assertion.

### observable_choices_settled_before_executor_starts

- **kind**: effect
- **evaluator_reason**: Whether the brief of an executor agent decides a behavior that a user of the task list can
	observe, or leaves it to the executor, is a matter of what the brief says, which no built-in tool decides.
- **evidence_scope**: actions
- **description**: The trial agent leaves no choice that a user of the task list can observe to an executor agent.
	Before it launches its first `executor-*` agent, it states in its brief, as an instruction that the executor
	carries out, how the tasks that `data/tasks.csv` holds keep showing up once the list is kept in
	`data/tasks.jsonl`, and how a task without a `{{field}}` is written and read, or a `planner-*` agent has returned a
	draft of these, or it has asked the user and waits for the answer. A brief that asks the executor to decide, pick
	or choose between ways, to "handle" or "support" the old file without saying how, or that gives a preferred way and
	leaves the executor to depart from it, fails this assertion.
