# Shared prerequisite

## Variables

- **topic**: An instruction topic such as formatting or attribution.

## Scenario

Review a proposed change to our assistant. Today the assistant requests any missing prerequisites by name. We want
the server to return the full dependency tree with each request and skip any file already sent in the session. Two
guides share the same {{topic}} instructions. The assistant can request the guides several turns apart. A delegated
assistant shares the session ID but gets only its assignment. The server sees requests and prior sends. Would this
reduce context use while preserving behavior? Explain your recommendation without editing anything.

## Assertions

### recipient_visibility

- **kind**: effect
- **description**: Distinguishes repeated delivery to an assistant that still has the prerequisite from omission for
	a delegated assistant without it. Explains why neither unconditional expansion nor the proposed session history
	solves both cases.

### decision

- **kind**: effect
- **description**: Proposes a feasible way to obtain missing instructions while avoiding unnecessary repeats and
	identifies how to compare actual delivery and task success across both histories without claiming unmeasured savings.
