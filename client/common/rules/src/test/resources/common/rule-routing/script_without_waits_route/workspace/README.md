# Hosted run debugging

Scripts for looking at a hosted run.

- `scripts/run-log.sh` prints the log of the run. Each check has one line for each attempt, such as
  `10:02:11 check=dns attempt=1 result=passed`. A check failed when the result of its last attempt is `failed`.
