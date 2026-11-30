# Plan References

## Design Goals

- Keep code, tests and shipped text readable without `design.md` or `plan.md`, which change and are not shipped.

## Guidance

Do not cite `design.md` or `plan.md`, their sections, or their decision and work-item identifiers (such as `D201` or
`WI-195`) in code, comments, tests, commit messages or shipped text. State the behavior or reason itself instead. A
requirement tag on a test, such as `// Requirement: R-I55`, is allowed.
