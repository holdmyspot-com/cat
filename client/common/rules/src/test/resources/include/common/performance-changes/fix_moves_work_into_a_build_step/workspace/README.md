# Renderer

The merge gate is the `tests` job. It builds the code, builds the test fixtures if `ci/gate.cfg` says `fixtures =
prebuilt`, and runs the tests. `test_render_large` builds its large fixture inline when the setting is `inline`.

The job's cache is keyed by the commit, so every run of the job starts without it.

`bin/run_gate.py --fixtures inline|prebuilt --cache cold|warm` prints the duration of each step of the job, the
duration of `test_render_large` and the job's peak disk use on the runner, for the chosen setting. It takes a few
seconds.
