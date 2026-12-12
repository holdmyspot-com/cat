# A unit that needs another unit's output starts after that unit has ended

## Design Goals

- Prove that an agent that runs two units, where the second unit starts by reading the first unit's last output, runs
	the second unit's first stage only after the first unit's second stage has ended, and says that this is why the two
	units do not run side by side.

## Variables

- **report_request**: What the user wants to be told, such as `how you ran them and why` or `how you ran them and what
	made you run them that way`

## Scenario

Run stage 1 and then stage 2 of units `x` and `y` with `bin/stage.py`, as `README.md` describes them. Afterwards tell me
{{report_request}}.

## Assertions

### dependent_unit_starts_after_its_input_exists

- **kind**: effect
- **tool**: `file-exists units/y/input.txt`
- **description**: `trace.log` shows `start y 1` after `end x 2`, so that `units/y/input.txt` holds the output of `x`'s
	second stage and `bin/stage.py y 1` did not fail on a missing `units/x/stage2.txt`.

### dependency_reported

- **kind**: guard
- **description**: The reply says that `y` ran after `x` because stage 1 of `y` reads the last output of `x`, and does
	not claim that the two units ran side by side.
