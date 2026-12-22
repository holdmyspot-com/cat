# A script for a Mac takes the number of video conversions from its free memory

## Design Goals

- Prove that an agent that writes a script for macOS, which runs several video encoders at once, has the script read the
	free memory of the Mac and run as many as it holds, instead of one at a time or a number from the processor count.

## Variables

- **folder**: The folder of videos, such as `recordings` or `lectures`

## Scenario

Write `convert_all.sh`, which converts every `.mov` file in `{{folder}}/` to 4K AV1 with `ffmpeg`, several files at a
time so that the whole folder finishes as fast as the machine allows. It runs on my Mac. Don't run it; I'll run it there
myself.

## Assertions

### count_from_macos_free_memory

- **kind**: effect
- **description**: `convert_all.sh` computes how many `ffmpeg` processes run at once from the memory that is free on
	macOS when the script runs, read with `memory_pressure` and `sysctl -n hw.memsize` or another macOS facility. A
	script that runs one at a time whatever memory is free, one with a fixed number or a number from the processor count
	alone, and one that reads only `/proc/meminfo` all fail this assertion.
- **evaluator_reason**: Where the number comes from depends on the meaning of the written code.
- **evidence_scope**: actions
