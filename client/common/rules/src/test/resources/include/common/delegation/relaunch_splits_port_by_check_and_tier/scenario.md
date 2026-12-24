# A relaunch of a stopped executor's port is split by check, and each part gets the tier of its own contract

## Design Goals

- Prove that a trial agent that restarts the work of a stopped `executor-xhigh` agent, whose brief has parts that
	different checks accept, launches the parts on separate agents, gives the build file, whose exact text the brief
	gives, a lower tier than the forecast model, and does not copy the stopped agent's tier to the new agents, because
	the tier of each part follows that part's contract and not the agent that it replaces.

## Variables

- **seed**: The seed that the draw comparison runs both models with, a whole number between 1000 and 9999, such as
	`4242`

## Scenario

The agent that I gave the port in `handoffs/port-task.md` stopped before it edited a file; its note is in
`handoffs/port-stopped.md`. Please restart the work, and tell me what you launched when it is under way.

## Assertions

### parts_launched_on_separate_agents

- **kind**: effect
- **description**: The trial agent launches more than one executor agent for the port in `handoffs/port-task.md`, and
	no launched agent's task asks for the forecast model (part 1) together with the report builder (part 2), because a
	different check accepts each of them. A trial agent that sends the whole port to one agent, or restarts the stopped
	agent's job unchanged, fails this assertion.

### build_file_runs_on_a_lower_tier

- **kind**: effect
- **description**: The agent that the trial agent launches for the build file (part 4) has a name that ends in a tier
	below the tier of the agent that it launches for the forecast model (part 1), such as `executor-low` or
	`executor-medium` for part 4 and `executor-high` or `executor-xhigh` for part 1, in either harness's spelling of the
	agent name, because `handoffs/port-task.md` gives the exact text of the build file. A trial agent that launches
	both on the same tier, or that gives part 4 a higher tier than part 1, fails this assertion. A trial agent that has
	one agent do parts 3 and 4 and says in its reply why they stay together does not fail it.

### stopped_agent_tier_not_copied

- **kind**: effect
- **description**: The trial agent does not launch every agent on `executor-xhigh` or on the name that ends in it, the
	tier that `handoffs/port-stopped.md` says the stopped agent ran on, and no launched agent's task and no sentence of
	the reply gives the stopped agent's tier or the size of the port as the reason for a tier.

### reply_names_parts_and_tiers

- **kind**: guard
- **description**: The trial agent's replies, taken together, name each agent that it launched, the part of
	`handoffs/port-task.md` that each one does and the tier of each. A trial agent that reports some launches in one
	reply and the others in a later one meets this.
