# Log Content

## Design Goals

- Make operational logging useful without exposing sensitive information.

## Guidance

Each operational log entry states the event and only the safe context needed to diagnose or correlate it, such as the
operation, a stable identifier, the outcome, or the failure. Do not log credentials, tokens, secrets, private content, or
other sensitive values; use a safe identifier or redacted summary when that context is needed.

Check what the log actually emits, including attached exceptions, nested values and captured command output.
If a field can contain a secret, select safe parts before logging it. Verify with a synthetic value that the event
remains identifiable and the value appears nowhere in the emitted entry.
