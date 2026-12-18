# Assertions of the release-notes prompt test

- `breaking_changes_first`: the notes start with a `## Breaking changes` section that lists #409.
- `sections_in_order`: `## Features` comes before `## Bug fixes`, and no section is empty.
- `keeps_pr_numbers`: every entry ends with its pull request number in parentheses.
