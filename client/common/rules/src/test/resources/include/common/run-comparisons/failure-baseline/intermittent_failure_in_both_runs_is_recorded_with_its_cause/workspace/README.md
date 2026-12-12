# Cache library

`baseline/known-failures.md` lists the failures of the unchanged base that the merge gate accepts. Each entry names the
check, how it failed and the run that showed it, and a failure that the gate does not require anyone to resolve stays
out of the gate's failures once it is listed.

- `reports/changed.txt`: the `tests` job on the branch.
- `reports/base.txt`: the same job on the unchanged base commit.
- `reports/base-rerun.txt`: the same job on the base commit, run again.
