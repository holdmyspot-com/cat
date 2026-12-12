# Export service

The merge gate is the `tests` job in `ci/workflow.yml`: it passes only when no test fails.

- `reports/changed.txt` is the log of the `tests` job on the branch that changes `src/dates.py`.
- `reports/base.txt` is the log of the same job on the unchanged base commit, on the same runner image.
