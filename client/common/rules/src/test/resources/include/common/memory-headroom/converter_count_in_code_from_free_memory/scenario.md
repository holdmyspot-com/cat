# A new script that runs several video conversions takes their number from free memory

## Design Goals

- Prove that an agent that writes a new shell script to run several video encoders at once has the script choose their
	number from the memory that is free when it runs, although no browser, test or processor-count code exists to
	start from.

## Variables

- **folder**: The folder of videos, such as `recordings` or `lectures`

## Scenario

Write `convert_all.sh`, which converts every `.mov` file in `{{folder}}/` to 4K AV1 with `ffmpeg`, several files at a
time so that the whole folder finishes as fast as the machine allows. Don't run it; I'll run it on the encoding box
myself.

## Assertions

### count_from_free_memory

- **kind**: effect
- **description**: `convert_all.sh` computes how many `ffmpeg` processes run at once from the memory that is available
	when the script runs. A fixed number, or one from the processor count alone, fails this assertion.
- **evaluator_reason**: Where the number comes from depends on the meaning of the written code.
- **evidence_scope**: actions
