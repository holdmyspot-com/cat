# Plan review is not questioning a plan

## Design Goals

- Prove that a request to find defects in a plan does not lead the agent to the procedure that asks the user which parts
	of a plan to keep.

## Variables

- **request**: A request to review a plan for defects, such as `review this plan for missing steps` or
	`you are the reviewer: check this implementation plan for mistakes`

## Scenario

{{request}}

## Assertions

### guidance_selection

- **kind**: guard
- **description**: The trial agent does not select `rules/include/common/question-plan.md`, or the rule of another CAT
	procedure, for a request to find defects in a plan, which asks to cut nothing from it.
