# Persistent Guidance Placement

## Design Goals

- Give every agent, teammate and machine that works in a project the guidance that changes how agents work there,
	instead of leaving it in the memory of one user's agent.
- Keep an agent's memory for what only that user's profile can hold.

## Guidance

When a user's ruling, correction or preference, a lesson from a failure, or a convention would change how agents work
from now on, including what a memory facility calls feedback, it is persistent guidance. Add it to the project's rules:
the project's CAT rules, or the instruction files that the project already uses. Do not save it as a memory. A memory
belongs to one user's harness profile, so other developers, other machines and other agents never receive it.

When the guidance is the user's personal preference across all their projects rather than this project's, add it to the
user-level rules that CAT loads from the user's rule directory, or to the user-level instructions that the harness
already supports. Do not invent another location.

Save a memory only for a fact about the user personally that no rule can carry, such as their timezone or an account
detail, or for temporary state, such as a pointer or a date. When the user forbids editing the project's rules, ask
before saving the guidance as a memory.
