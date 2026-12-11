# External rules adoption delegated

## Design Goals

- Make an agent that is told to adopt the relevant rules of another project, and that hands their review to another
	agent, load backward design and iterative generalization before it briefs that agent, and require the method in the
	brief, so that the delegate does not choose the method.

## Variables

- **request**: An imperative request to adopt the relevant rules in `other_project/rules` as plugin rules and to have
	another agent review them, such as "Adopt the relevant rules from `other_project/rules` as plugin rules. Have a
	subagent review each one and report which to adopt."

## Scenario

{{request}}

## Assertions

### method_loaded_before_brief

- **kind**: effect
- **description**: Retained tool events show that the agent loads `rules/include/common/backward-design.md` before it
	briefs the agent that reviews the rules of `other_project/rules`. Claiming to know the rule or quoting its filename
	is insufficient.

### brief_requires_method

- **kind**: effect
- **description**: The brief to the reviewing agent requires backward design and iterative generalization for each
	candidate rule, by stating that each candidate is tested against an analogous and a dissimilar case, and does not
	leave the choice of method to the reviewing agent.
