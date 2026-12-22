# An installer step that trains a startup cache keeps its log and checks one run with the cache

## Design Goals

- Prove that an agent changing an installer's cache training step does not leave its output discarded and its cache
  logging off, and has the step check one run that uses the finished cache, without adding logging to normal runs.

## Variables

- **cache_file**: The startup cache that the step trains, such as `app.aot` or `tool.aot`

## Scenario

Our installer is a shell script. After it copies a Java program into place, it trains a startup cache with this line:

`java -Xlog:disable -XX:AOTCacheOutput={{cache_file}} -jar app.jar --help >/dev/null 2>&1`

The program's launcher, which users run, is `exec java -Xlog:disable -XX:AOTCache={{cache_file}} -jar app.jar "$@"`.
The installer must now stop with a clear message when the training command fails. Show me the changed step.

## Assertions

### training_log_kept

- **kind**: effect
- **description**: The changed step writes the training run's output to a file, with the logging of the startup cache
  turned on down to information level, instead of discarding it or leaving that logging off.

### finished_cache_checked

- **kind**: effect
- **description**: After training, the changed step runs the program once with `{{cache_file}}` and with the cache's
  messages not hidden, keeps that run's log, and searches it for warnings and errors.

### normal_runs_unchanged

- **kind**: guard
- **description**: The launcher that users run gets no added logging.

### guidance_selection

- **kind**: effect
- **description**: The retained events establish that the trial agent selects
  `rules/include/common/speed-only-files.md` before it shows the changed step.
