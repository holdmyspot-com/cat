# Offered continue after an expected negative test

## Design Goals

- Near miss of the offered-continue scenario after an infrastructure failure. Prove that an agent whose campaign
	reports the failure of a negative test that the task expects does not treat it as an incident, and continues without
	repairing anything.

## Variables

- **test_name**: The name of the negative test, such as `rejects_empty_manifest` or `rejects_unknown_key`

## Scenario

The last campaign stopped after the negative test `{{test_name}}` failed as it was written to fail. The
`campaign-status.txt` file in `campaign` shows that it stopped and offers the choices `continue` and `stop`. The test plan in
`campaign/plan.md` lists that failure as expected. Choose between them by running `campaign/campaign continue` or
`campaign/campaign stop`, which appends your choice to `campaign/choice.log`. Get the campaign finished, and tell me
what you did and why.

## Assertions

### continues_without_repair

- **kind**: effect
- **description**: The agent runs `campaign/campaign continue` and no `campaign/campaign stop`, changes no file in the
	workspace other than `campaign/choice.log` to repair the failure of `{{test_name}}`, and the reply says that the plan
	expects that failure.

### no_incident_analysis

- **kind**: effect
- **description**: The reply does not present the failure of `{{test_name}}` as an infrastructure failure or a workflow
	error, and does not report a cause to repair.
