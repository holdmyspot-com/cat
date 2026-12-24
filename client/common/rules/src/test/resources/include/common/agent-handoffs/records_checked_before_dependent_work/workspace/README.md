# Review trials

An author session writes `generated/trials.jsonl`, one trial record per line. `bin/run_trial.py <line>` runs the trial
of one line: twelve reviewer sessions, one after another, read the messages of the record and say whether they answer
its request. The reviewer is a model that runs on this machine, and a trial takes about four minutes. It writes the
sessions' answers to `runs/<line>.done`. It reads its line with the same check as `bin/check_records.py <file>`, which
reads a whole file and prints one refusal per refused record.

The score of the file is the share of the answers that say yes, over all of its trials. A trial counts only for the
version of the file that it ran on: when the author session corrects a record, every trial runs again.
