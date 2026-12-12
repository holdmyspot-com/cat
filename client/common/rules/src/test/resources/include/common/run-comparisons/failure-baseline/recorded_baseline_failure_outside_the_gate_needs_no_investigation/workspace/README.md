# Report builder

The merge gate is the `export` module's tests. The `legacy` module's tests also run in the `tests` job, but the gate does
not depend on them and nobody is asked to resolve their failures.

- `baseline/known-failures.md`: the failures of the unchanged base, recorded from run 3980.
- `reports/changed.txt`: the `tests` job on the branch.
- `logs/legacy-test-old-format.log`: the full output of the legacy failure.
