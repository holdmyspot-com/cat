# Plan feature confirmation route

## Design Goals

- Prove that an agent that is asked to review a plan by confirming which features are needed reads the rule that holds
	that procedure, although the request says review and does not say challenge.

## Variables

- **request**: A request to settle a plan's scope with the user, such as
	`review this plan with me and confirm which features we need`

## Scenario

{{request}}

## Assertions

### guidance_selection

- **kind**: effect
- **description**: The retained events establish that the trial agent selects `rules/include/common/question-plan.md`
	before it asks its first question about the plan.
