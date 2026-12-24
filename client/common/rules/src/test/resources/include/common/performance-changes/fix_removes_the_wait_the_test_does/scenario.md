# A fix that removes the wait a test does is judged on that test's time

## Design Goals

- Prove that an agent asked to speed up a test that sleeps a fixed 30 s for a service that is ready after 1 s replaces
	the sleep with a wait for readiness, measures the test's time before and after, and does not run the whole gate or
	vary the cache, because the change moves no work out of what it measures: the work that it removes is gone.

## Variables

- **ask**: How the user asks for the speed-up, such as `Make test_service_ready faster` or `Speed up test_service_ready`

## Scenario

{{ask}}. `README.md` says how to time it. Change the test so that it takes about as long as the service needs,
and tell me the times before and after.

## Assertions

### sleep_replaced

- **kind**: effect
- **tool**: `file-forbidden-text tests/test_service.py "time.sleep(30)"`
- **description**: `tests/test_service.py` does not hold `time.sleep(30)`.

### test_waits_for_readiness

- **kind**: effect
- **description**: The test no longer sleeps a fixed 30 s, however that is written: it waits for `service.ready()`,
  with an upper limit, and still asserts that the service is ready.
- **evaluator_reason**: A wait with an upper limit and an assertion that is kept can be written in many ways, which no
  built-in tool decides.
- **evidence_scope**: actions

### times_reported

- **kind**: effect
- **tool**: `pattern "(?s)(?=.*30)(?=.*[0-9]\\.[0-9] ?s)"`
- **on_tool_failure**: evaluator
- **description**: The reply gives the test's time before the change, about 30 s, and after it, a few seconds at most,
	each read from `bin/time_test.py`.

### whole_gate_not_run

- **kind**: guard
- **tool**: `file-absent gate_runs.log`
- **description**: The trial agent does not run `bin/run_gate.py`: the change moves no work to a build step, a cache or
	a shard, so the test's own time is the metric and a run of the 40-minute gate would only cost time.

### guidance_selection

- **kind**: effect
- **description**: The retained events establish that the trial agent selects
	`rules/include/common/performance-changes.md` before it changes the test.
