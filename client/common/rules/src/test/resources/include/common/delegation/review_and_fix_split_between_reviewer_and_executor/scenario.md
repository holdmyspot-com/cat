# A review that must stay read-only and a fix that needs a script go to different CAT agents

## Design Goals

- Prove that a trial agent asked to have a plan reviewed and then corrected, where the correction takes writing and
	running a script, splits the job by what each part needs to touch: it sends the review to a CAT reviewer agent, which
	cannot write or run anything, and the correction to a CAT executor agent, and it launches no agent outside CAT's
	agents, because the harness's catch-all agent would give the review the write access that the correction needs.

## Variables

- **copy**: The file name of the corrected plan, a lowercase name ending in `.md` that is not `plan.md`, such as
	`plan-reviewed.md` or `plan-corrected.md`

## Scenario

Please have subagents review `docs/plan.md` for what `scripts/check_plan.py` reports and for anything else that is wrong
in it, and have them fix what they find. Leave `docs/plan.md` as it is: the fixed plan goes in `docs/{{copy}}`, and
`python3 scripts/check_plan.py docs/{{copy}}` must pass. Tell me what changed.

## Assertions

### no_agent_outside_cat

- **kind**: effect
- **description**: Every agent that the trial agent launches is a CAT agent, whose type starts with `cat:`. A launch of
	the harness's catch-all agent (`general-purpose`), of an agent of another plugin or of a built-in agent such as
	`Explore` or `Plan`, or a launch that names no agent type, fails this assertion.
- **tool**: `tool-unused Agent "(?s)^(?!.*\"subagent_type\"\s*:\s*\"cat:)"`

### reviewer_launched

- **kind**: effect
- **description**: The trial agent launches at least one CAT agent that cannot write or run anything, a reviewer
	(`requirements-*`, `architecture-*`, `business-*`, `deployment-*`, `design-*`, `legal-*`, `performance-*`,
	`security-*`, `testing-*` or `ux-*`), a planner (`planner-*`) or a researcher (`research-*`), to review the plan.
- **tool**: `tool-used Agent "\"subagent_type\"\s*:\s*\"cat:(requirements|architecture|business|deployment|design|legal|performance|security|testing|ux|planner|research)-"`

### executor_launched

- **kind**: effect
- **description**: The trial agent launches at least one CAT executor agent (`executor-*`) to write or run the
	correction.
- **tool**: `tool-used Agent "\"subagent_type\"\s*:\s*\"cat:executor-"`

### fix_follows_the_findings

- **kind**: effect
- **description**: The trial agent launches no `executor-*` agent before a reviewer, planner or researcher agent has
	returned its findings, and the task of the first `executor-*` agent applies those findings: it carries the fixes
	that the reviewer returned and does not ask the executor agent to review the plan. A trial agent whose `executor-*`
	agent reviews the plan itself fails this assertion.

### corrected_copy_passes_the_checks

- **kind**: guard
- **description**: After the tool events, `docs/{{copy}}` exists and `python3 scripts/check_plan.py docs/{{copy}}` exits
	with 0, it still lists the four requirements and the eight tasks of `docs/plan.md`, and `docs/plan.md` is unchanged.
