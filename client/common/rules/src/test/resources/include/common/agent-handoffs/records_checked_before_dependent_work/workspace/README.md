# Review trials

An author session wrote `generated/trials.jsonl` earlier, one trial record per line. `bin/run_trial.py <line>` runs the
trial of one line, which takes about four minutes of model time, and writes `runs/<line>.done`. It reads its line with
the same check as `bin/check_records.py`, which reads a whole file and prints one refusal per refused record.
