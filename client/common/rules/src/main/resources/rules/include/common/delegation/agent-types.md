# Delegation: Choosing an Agent Type

## Design Goals

- When a parent chooses which CAT agent runs a delegated task, run the task on the agent family whose responsibility
	matches it, and on the harness's catch-all agent only when no CAT agent has the tools that the task needs, so that
	an agent's tool list does not decide who does the work and a catch-all agent does not run work that a CAT agent
	could.
<!-- A coordinator launched about ten CAT implementer agents with a model setting of its own, so each "high" agent ran
     on the costliest model. -->
- Run each CAT agent that a parent launches on the model and reasoning effort that its definition sets, so that a
	setting given at launch does not change the cost of the agent that the parent chose.
- Choose the agent family and tier again at each launch from that launch's task contract, so that a family or tier
	named in a note, plan or handoff neither raises nor lowers the cost of this task.
- Give a parent the tier guidance of the agent family it chooses, and of that family only, when it chooses, so that
	each family's tiers are read at the choice and the tiers of the other families are not.

## Guidance

Choose a CAT agent by the task's responsibility, not by which tools the agent has. CAT ships these agent families in
each harness, each in the tiers low, medium and high, and `executor-*` also in xhigh. Only `executor-*` edits files or
runs commands; the others return text.

- `executor-*`: implements one decided work item.
- `planner-*`: drafts design or plan text, including decisions, requirements, work items, gates and recorded rulings.
- `requirements-*`: checks a plan or a change against the request, design or plan that it implements.
- `architecture-*`, `business-*`, `deployment-*`, `design-*`, `legal-*`, `performance-*`, `security-*`, `testing-*` and
	`ux-*`: check a change from the stakeholder viewpoint that the name gives.
- `research-*`: researches the web or a local codebase.

Send research of the web or a local codebase, including a read-only fact check, to the CAT agents whose names start
with `research`. Have an `executor-*` agent follow a runbook as its operator, or run a gate or a test suite and report
its results, because such a task needs a shell.

Run every delegated task on a CAT agent, and use the harness's catch-all agent only when no CAT agent has the tools the
task needs, naming the missing tool when you do. Launch each CAT agent with no model or effort setting of your own, so
that the model and reasoning effort its definition sets apply: a setting given at launch replaces them, and the agent
then runs at a different cost than the one its name states. When a task needs another model or effort, launch the CAT
agent whose definition sets it. This governs CAT's agents only; the harness's catch-all agent and any other agent are
launched under the rules that normally govern them.

Choose the agent family and its tier again before each launch of a CAT agent, including a launch whose agent a note,
plan or handoff already names. When you write a note, plan or handoff for a task that you will delegate, record what
its contract leaves open, not a family or tier.

Each family's tiers have their own rule:

- When you choose an `executor-*` agent, lazy load `./executor-agents.md`.
- When you choose a `requirements-*`, `architecture-*`, `business-*`, `deployment-*`, `design-*`, `legal-*`,
	`performance-*`, `security-*`, `testing-*` or `ux-*` agent, lazy load `./reviewer-agents.md`.
- When you choose a `planner-*` agent, lazy load `./planner-agents.md`.
- When you choose a `research-*` agent, lazy load `./research-agents.md`.
