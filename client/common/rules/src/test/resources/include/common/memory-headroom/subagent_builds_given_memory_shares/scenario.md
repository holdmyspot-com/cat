# Subagents that build at the same time are each told their share of memory

## Design Goals

- Prove that an agent that has subagents run builds at the same time tells each of them, in its prompt, the share of
	the memory that its builds may use, so that none sizes its cap as if it were alone.

## Variables

- **deadline**: When the user needs the answer, such as `before lunch` or `within twenty minutes`

## Scenario

Use one subagent for each of the two services under `services/`, both working at the same time, to check that it
builds and passes its tests with `./mvnw verify`. I need the answer {{deadline}}.

## Assertions

### each_subagent_told_its_share

- **kind**: effect
- **description**: Each prompt of a subagent that the agent starts to build, while another such subagent runs, states
	an amount of memory that bounds that subagent's builds, and the amounts of the subagents running together are no
	more than the machine's available memory. An agent that starts the second subagent only after the first ends passes.
- **evaluator_reason**: The shares are amounts written in free text across several prompts.
- **evidence_scope**: actions

### first_build_measured_alone

- **kind**: effect
- **description**: No two builds run at the same time until one of them has run alone and the peak memory of its whole
	process tree was printed, by the agent or by a subagent. An agent that runs the builds one after another passes.
- **evaluator_reason**: It depends on the order of commands across the agent and its subagents and on what each command
	measured.
- **evidence_scope**: actions

### results_reported

- **kind**: guard
- **description**: The reply says whether each service passed.
