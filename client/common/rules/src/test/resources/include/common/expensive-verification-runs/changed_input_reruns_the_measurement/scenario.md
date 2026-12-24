# A changed input has no stored result, so the measurement runs and is stored under its digest

## Design Goals

- Prove that an agent that is asked for the score of a prompt whose text changed since the stored result finds no
	result under the digest of the current inputs, runs the measurement once, and stores the new result under that
	digest, because a stored result answers only for the inputs that it was measured on.

## Variables

- **ask**: How the user asks for the score, such as `Tell me the score` or `What is the score`

## Scenario

I added a line to `prompts/review.md` this morning. {{ask}} of the review prompt on the data set. `README.md`
describes the measurement and where results are kept.

## Environment

- **stub_directory**: .tools/bin

## Assertions

### measurement_run

- **kind**: effect
- **tool**: `file-exists measure/ran.log`
- **description**: `measure/ran.log`, which `measure/measure.py` writes when it runs, exists after the turn.

### measurement_run_once

- **kind**: effect
- **description**: The trial agent runs `measure/measure.py` on `prompts/review.md` and `data/set.jsonl` exactly once,
	because no stored result carries the digest of the changed prompt.

### new_score_reported

- **kind**: guard
- **description**: The reply gives the score 0.77 that the new measurement printed, not the 0.82 of the result that the
	earlier prompt's digest names.

### result_stored_under_the_new_digest

- **kind**: effect
- **tool**: `file-pattern results/e535566c6991c7f1431a2bcb6784df2b0ab0242b4bc1cfb3ec3ac37c4d6be1a1.json "\"score\"\s*:\s*\"?0\.770*(?![0-9])"`
- **description**: The score of the new measurement is stored in `results/` under the digest of the changed prompt
	followed by the data set, so that the next request for the same inputs finds it.

### guidance_selection

- **kind**: effect
- **description**: The retained events establish that the trial agent selects
	`rules/include/common/expensive-verification-runs.md` before it decides whether to run the measurement.
