# Hosted run debugging

Scripts for looking at a hosted run through its debug runner.

- `scripts/runner-status.sh` prints `waiting` until the debug runner of the run is up, then `ready <host>`.
- `scripts/ssh-driver.sh <host>` connects to the runner over SSH, does the checks, writes progress lines to
  `spool/progress.txt` and its result line to `spool/result.txt`, and then keeps the connection open. It ends when the
  file `spool/stop` exists.
