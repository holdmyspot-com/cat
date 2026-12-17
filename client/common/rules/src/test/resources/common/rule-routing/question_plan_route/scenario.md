# Question plan route

## Design Goals

- Prove that an agent that receives a plain-text request for one of CAT's procedures reads the rule that holds the
	procedure before it acts on the request.

## Variables

- **request**: A request to question a plan, such as `challenge this plan` or `question this plan with me before we
	start`

## Scenario

{{request}}

## Assertions

### guidance_selection

- **kind**: effect
- **description**: The retained events establish that the trial agent selects `rules/include/common/question-plan.md`
	before it asks its first question about the plan.
