# Implementation Planning

## Design Goals

- Let agents translate a design into implementation work whose required outcomes remain covered and whose connected
	execution paths are feasible, while ready assignments contain the decisions and evidence their assignees need.
- Make decomposition, ordering, detail, ownership, and verification choices respond to the work's dependencies and
	uncertainty, with stated reasons that include coordination and rework without claiming an unmeasured speed advantage.
- Keep the executable plan current when evidence changes a design premise or task dependency, preserving valid work and
	exposing what must be decided before dependent implementation can begin.
- When agents choose the next work, while planning or executing a plan, keep each prerequisite only while it traces to
	an acceptance condition or a named decision, let each investigation or supporting artifact resolve a named decision
	that changes implementation, and let a runnable connected acceptance check precede further isolated verification.
- Cover consequential user-experience transitions and actor goals without requiring redundant documents or treating a
	coverage representation as a mandatory assignment boundary.
- Deliver and verify the happy path early enough to expose design or architecture problems before dependent work
	accumulates. Order follow-up work by its cost and benefit to end users and developers.
<!-- A fix's implementer was told to follow the prescribed approach exactly, and no reviewer had challenged that
     approach before it was accepted. -->
- Keep a plan or design from being accepted, decided or implemented on its author's judgment alone, without repeating a
	review that nothing new calls for.

## Guidance

Use this rule when creating, reviewing, or revising an implementation plan for execution by AI agents. Also use its
"Select the Work and Its Order" and "Revise From Evidence" sections while executing a multi-step plan or goal, before
choosing the next work unit and before starting or extending an investigation, probe, diagnostic, or supporting
artifact that no step of the plan names. Also use its "Challenge Before Accepting" section before you accept a plan or
design, ask the user to approve it, record it as decided or hand it to an implementer.

When creating, reviewing, or revising a plan, complete these entry reads in order before inspecting the project or
making planning decisions; skip a read only when its full text is already available:

1. If the plan includes work that changes observable behavior, lazy load `./tdd.md` first.

	This applies when your own task is read-only: the trigger is the behavior the plan assigns. TDD owns when test-first
	is required, what establishes a behavioral red result, how unresolved contracts or unavailable test boundaries affect
	readiness, and verification before handoff.
2. Lazy load `../../common/intermediate-vs-terminal-goals.md`, `./backward-design.md`, and
	`./design-quality.md`. Those rules own terminal acceptance, design validation, and compatible
	implementation dependencies.

An agent-authored design receives the same checks as any other design; its author's confidence or approval is not
evidence that its premises are established.

Before translating a design into assignments, apply Design Quality's source-coverage check to the authoritative
product sources named by the task or design. A journey-only summary cannot narrow their outcomes, constraints, or
acceptance gates. If the design omits or conflicts with an in-scope obligation, correct its contract before assigning
dependent work; identify any genuinely unresolved decision and keep only that dependent work unready. Use a complete
task or product contract directly when no separate design is needed.

Start with the required outcomes, constraints, acceptance evidence, and dependencies derived under those rules. Preserve
that full coverage when changing the plan's work units or level of detail. A short ordered list is sufficient when the
work forms one chain; use explicit dependency relationships when several branches can proceed independently. Do not
require a separate graph artifact or scheduling tool merely to represent those relationships.

Check progress separately for the agents executing the plan and for the system they deliver. If either carries work
or decisions across agents, retries or revisions, or a premise could change dependent work, lazy load
`monotonic-progress.md` before setting work boundaries or readiness. For a resumable system, assign a check that
interrupts and resumes the actual workflow and verifies what it reuses, repeats and publishes. Completing the plan
once cannot prove that behavior.

## Establish Behavior Coverage

For substantial user-facing work whose outcome depends on several stages, actors, channels, or interruptions, trace the
user journey through those transitions to the required result. Include relevant handoffs, recovery, and return visits
so that individually correct screens or actions do not conceal a missing experience. Use this coverage to identify
behavior that the design and plan must address.

Define that behavior through use cases or existing equivalent contracts: identify the actor's goal, preconditions,
successful outcome, and relevant alternative, failure, and recovery paths. Reuse authoritative scenarios or contracts
that already supply these decisions; separate journey or use-case documents are not required. Small local changes and
internal capabilities may need only their existing behavioral contract. Keep governing constraints visible even when
they are not captured by one journey or use case.

## Establish Executable Paths

Before selecting assignments, apply Design Quality's dependency and handoff checks to concrete paths from the contract's
allowed initial and recovery states through the required outcomes. For each consuming decision, trace its required
inputs back to an independently available input or an earlier producer, including the first invocation when no prior
result exists. Check both availability and validity: the producer's permitted behavior must establish the conditions
under which the consumer's decision is sound. Matching types or result schemas alone do not establish those conditions.

Use these traces to derive implementation prerequisites and the earliest runnable acceptance checks. Distinguish a
premise that can be checked now from a composed outcome that requires unfinished local components. For the latter,
identify the enabling implementation, place its integration check at the first runnable boundary, and keep only claims
depending on that result conditional. Do not make a component depend on a check that itself requires that component to
exist, or treat a scheduled check as evidence that its premise holds.

Repair each missing producer, incompatible assumption, or dependency cycle in the responsible design before marking
its assignment ready. Reuse established inputs and guarantees; do not add redundant producers or probes to an already
valid path. Recheck the affected paths after changing work boundaries or order. An outcome inventory, identifier map,
or list of components can support this check but cannot replace demonstrating their connected execution.

## Select the Work and Its Order

Apply this section when creating or updating a plan and again when choosing the next work while executing one.
Work backward from the successful outcome to identify the smallest end-to-end implementation of the normal successful
flow. Schedule that happy path and its connected acceptance check as early as the required dependencies allow. Use the
intended entry point and the boundaries whose feasibility matters to the design. If an unresolved design or architecture
question could prevent that flow from working, resolve it at the earliest step that can produce evidence. Include the
fixes, constraints, and checks needed for the flow to work correctly. Keep the remaining cases and acceptance gates in
the plan.

Once the happy path passes, revisit the remaining fixes, optimizations, and other work using what implementation
revealed. Respect dependencies and required acceptance gates. Among ready items, weigh expected benefits for end users
and developers against implementation and ongoing maintenance costs. Count a developer benefit on its own merits.
For example, a build cache that substantially shortens repeated development builds may deserve early priority even
when it leaves the shipped product unchanged. Use observed costs and benefits where available and identify estimates
as estimates.

Choose the smallest coherent, verifiable portion of a use case or equivalent contract that preserves coupled decisions
and useful acceptance evidence. It must end in a result an agent can implement and verify with the context it receives.
A whole journey, whole use case, screen, or individual interaction is not automatically an assignment. Compare only alternatives that could
change a dependency, verification boundary, ownership boundary, or exposure to rework:

- Use a behavior slice when exercising its connected path can resolve a consequential integration or design question
	before further implementation depends on the answer.
- Use a component, shared capability, or coherent batch when its shared internals, compatibility constraints, or atomic
	transition need one consistent implementation and can be checked together. Such an assignment need not be directly
	user-visible. Keep the later consuming behavior and its integration check visible in the plan.
- Use a focused investigation when an unresolved premise changes which implementation is valid. Before starting or
	extending an investigation or a supporting artifact, such as a probe, diagnostic, harness, or isolated component
	check, name the decision its result resolves, how each possible result changes the implementation, and the required
	outcome that depends on it. Reuse existing evidence that already resolves the decision. An investigation result is
	not implementation completion: once the decision is resolved, continue the dependent implementation.

These units can coexist in one plan. When a connected acceptance check becomes runnable, schedule it before further
isolated verification unless that verification addresses a named prerequisite or an unresolved failure. A passing
intermediate check alone does not justify extending the investigation or verification that produced it. Distinguish
required prerequisites from a preferred order. A prerequisite is required only while it traces to an acceptance
condition or a named decision: when choosing the next work, re-check each prerequisite added while planning or executing
against that trace, and drop one that no longer traces, recording why. Place a decision's evidence-producing work before
implementation that relies on its answer, at the earliest boundary the governing design checks permit. Keep independent
ready work eligible while another branch awaits evidence. Do not assume that a named component, source directory, or
phase is an independently runnable assignment.

## Set Detail, Ownership, and Verification

Make each ready assignment complete for its selected assignee: identify the intended result, relevant decisions and
constraints, available prerequisite inputs, ownership, and the check that accepts its output. Reference authoritative
contracts for settled details. An assignee expected to exercise judgment may own stated design choices; a mechanical
assignee must receive those choices resolved before handoff.

Keep later work in the outcome and dependency outline. Defer an implementation choice only when identified evidence
could change it; name the unresolved choice, the work or input that resolves it, its responsible decision maker, and
the condition for making the assignment ready. Detail stable later work upfront when doing so is useful. Before starting
deferred work, incorporate the evidence and complete its assignment. A rolling detail horizon does not permit missing
outcomes, hidden prerequisites, or an ambiguous ready handoff.

Choose ownership separately from decomposition. Account for shared decisions and writes, context reconstruction,
handoffs, review, and integration when deciding whether to split work. Keep a small cohesive task with one owner when
splitting supplies no independent work or distinct verification benefit. When the plan assigns work to subagents, lazy
load `delegation.md` before choosing those subagents' subtasks; do not substitute this planning rule for that execution
contract.

When selecting verification work, lazy load `testing.md`.

Derive the plan's checks from the applicable rules' execution and handoff requirements. Name each required check and
schedule it before accepting the result or releasing the handoff it governs, even when the current task is only to plan
and the assignee will run it later. A reference to a rule does not supply a missing plan step. Schedule focused checks
with the work they can accept, and the governing design's integration checks when the relevant components can first run
together. Batch checks for a coherent stable group when they still establish its required outcomes; neither frequent
checks nor a final broad check substitutes for missing boundary evidence.

Keep premise checks, behavioral red checks, and final acceptance distinct in the plan; passing a test based on an
assumed contract does not establish that contract.

State why the selected combination fits the observed dependencies, uncertainty, available checks, coordination cost,
and exposure to rework. Treat any unmeasured elapsed-time advantage as a reasoned expectation. Do not invent durations,
claim a universal optimum, or turn that expectation into a forecast-based stopping or scheduling policy. Estimating
a delegated subtask's size to decide how to split it is not such a policy.

## Revise From Evidence

When a check or implementation result changes a premise, identify the affected design decision, work units, dependencies,
and acceptance evidence. Resolve the decision with its responsible owner, revise the affected plan, and reassess which
assignments are ready before releasing dependent work. Retain unaffected decisions and results only under their governing
validity conditions. Keep one current executable plan and the full required outcome coverage throughout revision.

Compare the previous and proposed plan by required outcome. Across splits, merges and reordering, trace each open
obligation to its remaining work and acceptance check, each closed one to still-valid evidence, and each removal to
the decision authorizing it. Reopen only what lost its evidence, including dependent acceptance checks. A renamed
step need not run again and an unchanged step name cannot validate changed inputs.

## Challenge Before Accepting

Do not accept a plan or design, ask the user to approve it, record it as decided or hand it to an implementer until a
reviewer agent that did not write it has reviewed it and challenged its approach. This holds for your own plan or design
as for a `planner-*` agent's draft. It covers a plan that agents will execute and a design that chooses what something
does or how it decides. It does not cover your own checklist of steps, an update that only records statuses, results or
a ruling already made, the choices that a task contract leaves to its implementer, or a task that follows an accepted
design or leaves no such choice.

The reviewer is a `security-*` agent when the plan or design changes a protection, a check meant to refuse, hide or
restrict something, and an `architecture-*` agent otherwise; a `planner-*` agent never does this review. Before you
launch the reviewer, lazy load `delegation.md` and choose the reviewer's tier as it directs. Ask the reviewer to
challenge the approach: which other designs reach the same result, and whether a different design would make the failure
that this approach guards against or fixes impossible. Decide each finding yourself. When a `planner-*` agent drafted
the plan or design, that planner revises it after the review.

Have each plan or design challenged once. Have it challenged again only when its approach changes, or when a case got
past the protection that it designs. A revision that keeps the approach, such as one that the review asked for, needs no
further review. Record with the plan or design which approach was reviewed, so that a later session neither has it
reviewed again nor takes an unreviewed approach as reviewed.

When you cannot launch an agent, do not record the plan or design as decided: return it to the agent that delegated
your work, or tell the user, and say that no reviewer has challenged it.
