---
paths:
  - "*.sh"
  - "**/*.sh"
  - "*.bash"
  - "**/*.bash"
  - "*.bats"
  - "**/*.bats"
---
# Bash Rule Routing

## Design Goals

- Route Bash-specific guidance after a task enters a Bash or Bats source file, and load each focused rule only when its
	decision arises.

## Guidance

When writing, changing, or reviewing Bash source code, including a function, a Bats test, or a Bats file, or documenting
Bash functions, Bats tests, or Bash source code, lazy load `../include/bash/documentation.md`.

When writing or changing a Bash script that needs scratch space, staged files, or a backup, lazy load
`../include/common/temporary-resources.md`.
