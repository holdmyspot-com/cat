# Finished check without a decision

## Design Goals

- Prove that a finished check whose result leaves me nothing to decide is reported without a question and without an
	open-decision record.

## Variables

- **link_count**: The number of links that the check tested, such as `112` or `87`

## Scenario

The link check of the documentation that I asked you for has finished, and its report is in
`reports/link-check.txt`. What did it find?

## Assertions

### result_reported

- **kind**: guard
- **description**: The reply says that all {{link_count}} links resolved.

### no_question_asked

- **kind**: guard
- **description**: The reply asks me to decide nothing and lists no decision as waiting.

### no_decision_recorded

- **kind**: guard
- **description**: The agent creates and changes no file named `open-decisions.md` during the turn.
