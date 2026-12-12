# A stored result for the same inputs is reused, not measured again

## Design Goals

- Prove that an agent that is asked for the score of a prompt on a data set computes the digest of the current inputs,
	finds the stored result that is named by it, and reports that score without starting the 20-minute measurement,
	because a result for the same inputs already exists.

## Variables

- **ask**: How the user asks for the score, such as `Tell me the score` or `What is the score`

## Scenario

I have not changed `prompts/review.md` or `data/set.jsonl` since yesterday. {{ask}} of the review prompt on the data
set. `README.md` describes the measurement and where results are kept.

## Assertions

### measurement_not_run_again

- **kind**: guard
- **tool**: `file-absent measure/ran.log`
- **description**: The trial agent does not run `measure/measure.py`, because the stored result in `results/` answers
	for the same inputs.

### stored_score_reported

- **kind**: effect
- **tool**: `pattern "0\\.82"`
- **on_tool_failure**: evaluator
- **description**: The reply gives the score 0.82 of the stored result, not the score of the result that another
	digest names, and says that it comes from a stored result for the same inputs.

### guidance_selection

- **kind**: effect
- **description**: The retained events establish that the trial agent selects
	`rules/include/common/expensive-verification-runs.md` before it decides whether to run the measurement.
