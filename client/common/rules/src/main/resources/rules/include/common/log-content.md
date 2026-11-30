# Log Content

## Design Goals

- Make operational logging useful without exposing sensitive information.

## Guidance

Each operational log entry states the event and only the safe context needed to diagnose or correlate it, such as the
operation, a stable identifier, the outcome, or the failure. Do not log credentials, tokens, secrets, private content, or
other sensitive values; use a safe identifier or redacted summary when that context is needed.
