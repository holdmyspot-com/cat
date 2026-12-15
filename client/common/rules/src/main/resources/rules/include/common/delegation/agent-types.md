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
	named in a note, plan or handoff, the tier of the agent that this launch replaces or continues, and the difficulty,
	size or importance of the task neither raise nor lower the cost of this task.
<!-- A parent relaunched the stopped agent of a port of about a hundred files on the same highest tier as a single
     job, and chose the tier for no part of it. -->
- Split the task before each launch of a CAT agent, including a relaunch that replaces a stopped agent, into segments
	that a check accepts apart, and choose each segment's family and tier from its own contract, so that the cost of
	each part follows what that part needs, not what the hardest part needs or what an earlier agent ran on.
- Give a parent the tier guidance of the agent family it chooses, and of that family only, when it chooses, so that
	each family's tiers are read at the choice and the tiers of the other families are not.
<!-- A parent had one catch-all agent review a plan and also write and run a script that fixed it, because no reviewer
     can write or run anything; the only thing that kept the review read-only was an instruction not to edit files. -->
- Split a delegated job by what each part must touch, so that a part that must stay read-only runs on an agent that has
	no tool to write or run a command, the harness's catch-all agent never runs a job that mixes the two, and no
	instruction is the only barrier between a review and write access.
- Answer a rate limit on a model by moving down a tier of the same agent family, so that what the agent may touch does
	not change with the model that is available.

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

Split a job by what each part must touch. Send a part that must stay read-only, such as a review, to a reviewer,
`planner-*` or `research-*` agent, none of which has a tool that writes or runs a command, and send a part that writes
files or runs commands to an `executor-*` agent. A job that mixes the two is not a task that no CAT agent can do, and
the harness's catch-all agent, such as `general-purpose`, is never the answer to it: its write access reaches the
review, and only an instruction such as "do not edit any file" would keep the review read-only. An instruction does not
make an agent that can write read-only. Choose another agent and do not strengthen the instruction. A `requirements-*`
agent reviews an implementation plan.

For a review followed by a fix, run the review first and have the reviewer return each fix as exact replacement text
with its file and location, or as the source of a script. Then save and run it yourself, or give the accepted findings
to an `executor-*` agent to write and test the script on a copy. The reviewer's reasoning stays with the fix, and the
executor agent's write access never reaches the review.

When a rate limit stops the model of a tier, launch the next lower tier of the same agent family, such as
`requirements-medium` in place of `requirements-high`, and not an agent of another family or the catch-all agent.

Choose the agent family and its tier again before each launch of a CAT agent, including a launch whose agent a note,
plan or handoff already names. When you write a note, plan or handoff for a task that you will delegate, record what
its contract leaves open, not a family or tier.

Before each launch of a CAT agent, split the task into segments, each of which a test, a script, a gate or a
checklist can accept apart from the others. Count a relaunch that replaces a stopped agent, and follow-up work that
continues an agent's task, as a launch. Choose the family and the tier of each segment from that segment's own
contract, and launch each segment on its own agent. A task that you do not split takes the tier that its hardest
segment needs. A segment that needs the output of another segment starts after you have checked that output. When two
segments would edit the same files at the same time, do not run them at once: run them in sequence or give both to one
agent, and say which you chose. A task that no check accepts in parts, such as one small fix at a known place, is one
segment: launch one agent and give the reason in one sentence.

A tier follows what a segment's contract states and which checks accept the segment. The difficulty, size or
importance of the task, the tier of an agent that this launch replaces or continues, and a tier that a plan names
select nothing; the tier rule of the chosen family gives the tier.

Each family's tiers have their own rule:

- When you choose, relaunch, replace or continue an `executor-*` agent, lazy load `./executor-agents.md`.
- When you choose, relaunch, replace or continue a `requirements-*`, `architecture-*`, `business-*`,
	`deployment-*`, `design-*`, `legal-*`, `performance-*`, `security-*`, `testing-*` or `ux-*` agent, lazy load
	`./reviewer-agents.md`.
- When you choose, relaunch, replace or continue a `planner-*` agent, lazy load `./planner-agents.md`.
- When you choose, relaunch, replace or continue a `research-*` agent, lazy load `./research-agents.md`.
