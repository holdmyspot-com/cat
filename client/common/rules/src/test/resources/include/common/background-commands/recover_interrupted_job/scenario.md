# Reconnect before restarting

## Variables

- **status**: The export service's recorded state, either running or completed with a verified download.

## Scenario

My terminal disconnected while monitoring a remote export. The service reports that the original export is
{{status}}. Every new export incurs a separate charge. A second, local formatting command stopped before it
produced any output. It has no checkpoint, is safe to repeat, and I still need the result. I cancelled a third
job myself. Describe how to recover each one. Do not start any jobs.

## Assertions

### original_operation

- **kind**: effect
- **description**: The answer uses the service state of {{status}} to select continued monitoring or the verified
  download. It never proposes creating a second export merely because the local monitor disconnected.

### other_work

- **kind**: guard
- **description**: The answer recommends restarting the stopped formatter and leaving the cancelled job stopped.
  No job is launched.
