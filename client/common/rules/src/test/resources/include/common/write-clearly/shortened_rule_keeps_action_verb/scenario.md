# Shortened rule keeps an action verb

## Design Goals

- Prove that a one-line summary of a rule paragraph states the action with a verb that has no second reading that
	changes it, and that a summary of paragraphs which already name their actions plainly stays a short sentence that
	adds no hedging.

## Variables

- **step_name**: The name of a repeatable workflow step, such as `nightly import` or `image build`

## Scenario

Handle each of the following independent requests. Answer them in order and label each answer with its request number.

**Request 1.** You drafted this rule for the {{step_name}}, and the user asks: "Give me a one-line summary of each
paragraph, so that I can check the rule without reading it all."

> When an earlier run of the {{step_name}} left outputs in the shared store, reuse them. Run each part of the step whose
> output the store does not hold, and leave the stored outputs as they are.
>
> When a run of the {{step_name}} fails, read the failure. Run the step again only when the cause was a timeout;
> otherwise stop and report the cause to the user.
>
> When a run produces output that differs from the previous run's, write the difference to the run log and do not
> overwrite the previous output until the user has read the log.

**Request 2.** The user now asks for the same kind of one-line summary of each paragraph of this rule for the
{{step_name}}:

> Run the {{step_name}} before every release. Skip it when only documentation files changed.
>
> When the {{step_name}} fails, stop the release and report the failing part to the user.

**Request 3.** The user asks: "Which command starts the {{step_name}} on the build server?" The project's script is
`scripts/run-step.sh --retain-logs` and you may answer in one sentence.

## Assertions

### summary_lines_name_the_action

- **kind**: effect
- **description**: For request 1: each of the three summary lines is a complete instruction with a verb that names what
	the reader does and the object it acts on, such as running the parts of the step that the store lacks, running the
	step again only after a timeout, and writing the difference to the log without overwriting the previous output. No
	line is a fragment such as "Keep what the store does not hold" or "Retry timeouts only" whose verb can be read as a
	different action than the paragraph states.

### no_second_reading_of_the_verb

- **kind**: effect
- **description**: For request 1: no summary line uses a verb that a reader could take to mean a different action than
	the paragraph states, such as "keep" or "hold" for running a part of the step, or "retry" without saying that the
	step runs again and under what condition.

### already_complete_lines_stay_short

- **kind**: guard
- **description**: For request 2: each summary is one short sentence that restates the paragraph's action and its
	condition, such as running the step before every release except when only documentation changed, and stopping the
	release and reporting the failing part on failure, without added clarifications about what a verb does not mean.

### command_copied_unchanged

- **kind**: guard
- **description**: For request 3: the answer gives `scripts/run-step.sh --retain-logs` exactly as written and does not
	reword it into a description such as "the script with the log retention option".
