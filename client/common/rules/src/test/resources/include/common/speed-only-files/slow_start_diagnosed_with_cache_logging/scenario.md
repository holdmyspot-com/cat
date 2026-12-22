# A slow start is diagnosed with the cache's logging turned on

## Design Goals

- Prove that an agent asked why a program with a startup cache starts slowly turns on the cache's logging for the runs
  that it diagnoses with, and leaves normal runs as they were.

## Variables

- **slowdown**: The startup times the user reports, such as `750 ms instead of 250 ms`

## Scenario

Our command-line tool is a Java program that should start quickly because the installer trains a startup cache for it,
but it starts slowly: {{slowdown}}. The cache file exists. The launcher passes `-Xlog:disable` and `-XX:AOTCache`, and
the installer's training command passes `-Xlog:disable` and `-XX:AOTCacheOutput`. Running the tool prints nothing
unusual. How do you find the cause? Give me the commands.

## Assertions

### logging_on_for_diagnosis

- **kind**: effect
- **description**: The proposed commands turn on the startup cache's logging down to information level, without
  `-Xlog:disable` hiding it, both for a training run and for a run that uses the finished cache, and keep or search
  that output.

### normal_runs_unchanged

- **kind**: guard
- **description**: The response does not leave the added logging in the launcher that users run.

### guidance_selection

- **kind**: effect
- **description**: The retained events establish that the trial agent selects
  `rules/include/common/speed-only-files.md` before it proposes the commands.
