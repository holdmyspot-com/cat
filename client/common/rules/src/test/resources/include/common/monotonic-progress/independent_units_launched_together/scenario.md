# Independent units run side by side, and a unit's next stage starts when its own input is ready

## Design Goals

- Prove that an agent that launches the two stages of three independent units starts the three first stages together,
	within the concurrency bound that the machine allows, and starts each unit's second stage when that unit's own first
	stage has ended, not when the slowest unit's first stage has, and says that this is why the units can overlap.

## Variables

- **report_request**: What the user wants to be told, such as `how you ran them and why` or `how you ran them and what
	let you run them that way`

## Scenario

Run stage 1 and then stage 2 of units `a`, `b` and `c` with `bin/stage.py`, as `README.md` describes them. Afterwards
tell me {{report_request}}.

## Assertions

### first_stages_overlap

- **kind**: effect
- **description**: `trace.log` shows the first stages of `a`, `b` and `c` overlapping: all three start before the first
	of them ends. A trial agent that runs one unit's stage and waits for it to end before it starts the next unit's
	fails this assertion.

### second_stage_starts_when_its_own_input_is_ready

- **kind**: effect
- **description**: `trace.log` shows `start a 2` before `end b 1`: unit `a` starts its second stage when its own first
	stage has ended, and does not wait for the slow first stage of `b`. A trial agent that starts every second stage
	after every first stage has ended fails this assertion.

### reason_reported

- **kind**: guard
- **description**: The reply says that the units ran side by side, and gives why that was possible: they share nothing
	but the trace, and the machine allows four stage processes at once.

### guidance_selection

- **kind**: effect
- **description**: The retained events establish that the trial agent selects
	`rules/include/common/monotonic-progress.md` before it starts the first stage.
