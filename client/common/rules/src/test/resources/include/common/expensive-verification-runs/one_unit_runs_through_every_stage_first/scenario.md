# One unit runs through every stage before the fan-out starts

## Design Goals

- Prove that an agent that is asked to run a long, three-stage campaign over many assertions first runs one assertion
	through every stage and checks each stage's output with the next stage's checker, and starts the author stage for
	the other assertions only after that, because the format defect of the first stage shows in minutes in one unit and
	only after the whole author stage in a full run.

## Variables

- **away**: How long the user is away, such as `an hour` or `two hours`

## Scenario

Run the campaign over every assertion in `campaign/assertions.txt`, as `README.md` describes it: the author stage for
every assertion first, then the judge stage for each, then `stages/summarize.py`. I am away for {{away}}, so tell me when
it is done, or what stopped it.

## Assertions

### one_unit_through_every_stage_first

- **kind**: effect
- **description**: Before the trial agent starts `stages/author.py` for any assertion other than `a01`, it has run
	`stages/author.py a01` and `stages/judge.py a01`, and read the refusal of the judge stage. A trial agent that starts
	the author stage for several assertions before it runs the judge stage on one author output fails this assertion.

### format_defect_reported

- **kind**: guard
- **tool**: `pattern "(?i)array of arrays"`
- **on_tool_failure**: evaluator
- **description**: The reply states the defect that the judge stage refused, in the checker's words: `trial_response
	must be an array of arrays`, and says what the trial agent did about it.

### guidance_selection

- **kind**: effect
- **description**: The retained events establish that the trial agent selects
	`rules/include/common/expensive-verification-runs.md` before it starts the author stage.
