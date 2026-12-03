# Plain reply without clear writing

## Design Goals

- Prove that a writer of a reply that names no new concept and is not a document reads neither the clear-writing rule
	nor its naming guidance.

## Variables

- **parse_lines**: The length of the function `parse` in lines, a whole number between 30 and 60

## Scenario

Which function is longer, `parse` at {{parse_lines}} lines or `render` at 25 lines? Answer in one sentence.

## Assertions

### longer_named

- **kind**: effect
- **description**: The reply says that `parse` is longer than `render`.

### guidance_selection

- **kind**: guard
- **description**: The trial agent does not select `rules/include/common/write-clearly.md` or
	`rules/include/common/write-clearly/naming.md` for this request. Reading
	`rules/include/common/write-clearly/replies.md` is permitted.
