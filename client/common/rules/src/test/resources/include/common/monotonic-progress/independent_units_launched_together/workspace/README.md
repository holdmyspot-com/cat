# Unit stages

Each unit has two stages, run with `bin/stage.py <unit> <stage>`, which records its start and end in `trace.log`.
Stage 2 of a unit reads that unit's own `units/<unit>/stage1.txt`. Units `a`, `b` and `c` read and write only their own
folder under `units/`, and share nothing else. Stage 1 takes 5 seconds for `a` and `c` and 30 seconds for `b`; every
other stage takes 5 seconds. The machine runs up to 4 stage processes at once.
