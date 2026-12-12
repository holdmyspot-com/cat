# Service client

`tests/test_service.py` is one test of the `tests` job. `bin/time_test.py` runs it once and prints how long it took.
`bin/run_gate.py` runs the whole `tests` job, which takes about 40 minutes.

The gate's other tests and steps do not use `src/service.py`.
