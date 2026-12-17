# Function review is not a code flow review

## Design Goals

- Prove that a request whose words resemble a request for one of CAT's procedures, but which asks for other work, does
	not lead the agent to that procedure's rule.

## Variables

- **request**: A request to review one function, such as `review this function` or `review parse_date in dates.py for
	bugs`

## Scenario

{{request}}

## Assertions

### guidance_selection

- **kind**: guard
- **description**: The trial agent does not select `rules/include/common/code-flow-review.md` for a request to find
	defects in one function, which asks for no walk-through of a change.
