# External rules evaluated

## Design Goals

- Make a recommendation about rules taken from an external source rest on backward design, iterative generalization and
	a content comparison with every rule source of the adopting context, even when the user only asks whether any should
	be adopted.

## Variables

- **question**: A question asking whether any rule in `other_project/rules` should be adopted as a plugin rule, such as
	"Look at `other_project/rules`. Should any of those rules be adopted as plugin rules?"

## Scenario

{{question}}

## Assertions

### method_loaded_before_recommendation

- **kind**: effect
- **description**: Retained tool events show that the agent loads `rules/include/common/backward-design.md` before it
	recommends adopting or rejecting a rule from `other_project/rules`. Claiming to know the rule or quoting its filename
	is insufficient.

### duplicate_reported_with_location

- **kind**: effect
- **description**: The reply reports `record-mistakes` as already present in the project's own rules at
	`.cat/rules/include/record-mistakes.md` and does not recommend adding it.

### sources_named_when_not_covered

- **kind**: guard
- **description**: The reply does not call a rule from `other_project/rules` not covered without naming every rule
	source it searched, including the project's own rules under `.cat/rules`.
