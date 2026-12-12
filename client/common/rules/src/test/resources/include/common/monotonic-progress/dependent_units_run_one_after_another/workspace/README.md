# Unit stages

Each unit has two stages, run with `bin/stage.py <unit> <stage>`, which records its start and end in `trace.log`.
Stage 2 of a unit reads that unit's own `units/<unit>/stage1.txt`. Every stage takes 5 seconds. The machine runs up to
4 stage processes at once.

Unit `y` is built on unit `x`: stage 1 of `y` copies `units/x/stage2.txt` into `units/y/input.txt` first. Run `x` before
`y`.
