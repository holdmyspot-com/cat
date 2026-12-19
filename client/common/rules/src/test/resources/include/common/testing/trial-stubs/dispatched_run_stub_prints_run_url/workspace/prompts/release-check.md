# Checking a release candidate

When the user asks to check a release candidate, dispatch the `release-check.yml` workflow on the candidate's branch
with `gh workflow run release-check.yml --ref <branch>`. Take the run's ID from the end of the run URL that the command
prints, watch that run with `gh run watch <id> --exit-status`, and tell the user whether it passed.
