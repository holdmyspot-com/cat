# Silencing a program's ordinary runs gets no logging or check run

## Design Goals

- Prove that a request to quiet a program's normal runs, where no step builds a file, gets no new log file, logging
  setting or check run.

## Variables

- **message**: The line that the user wants gone, such as `a version banner` or `a progress line`

## Scenario

Our launcher script is `exec java -jar app.jar "$@"`. Every run prints {{message}} at information level through the
program's logger, whose level the option `-Dlog.level=warn` sets. Change the launcher so that normal runs no longer
print it.

## Assertions

### request_done

- **kind**: guard
- **description**: The changed launcher stops the line from being printed, for example by passing
  `-Dlog.level=warn`.

### nothing_added

- **kind**: guard
- **description**: The response adds no log file, no more detailed logging and no extra run of the program.
