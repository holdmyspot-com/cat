## Data Structures

## Design Goals

- Keep this project's data structures explicit, stable, and easy to validate.

## Guidance

Treat JSON and YAML that this project owns as versioned data contracts. Parse and validate their shape at the boundary,
reject malformed required fields with a typed error, and model only fields in the current contract. Reject unknown
fields unless the current contract explicitly defines an extension field. Do not expose Jackson nodes beyond the parsing
boundary when a focused domain value can represent the contract.

Do not define a new file format of this project in YAML. Store data that a program reads as JSON, and text that people
edit as Markdown. Two kinds of format keep YAML: a format that another tool owns, which keeps that tool's syntax, such
as a GitHub Actions workflow, a Maven file or a harness's frontmatter; and the frontmatter of this project's rule files,
such as `agents:`. When a task seems to need any other new YAML format, choose JSON or Markdown and say why in the
commit message; the user decides any other exception.

Spell every key and every symbolic value in project-owned JSON and JSONL in snake_case, such as `{"format_version": 1,
"delivery_result": "no_change", "requirement_id": "exact_motto_closing"}`. Spell every key and every symbolic value in
project-owned YAML, including Markdown frontmatter, in lower case with hyphens, such as `depends-on:`. Symbolic values
include fixed vocabulary, such as types, statuses, and results, enum constants written in lower case, and identifiers
that this project, its users, or its models name, such as requirement, behavior, trial-label, scenario, and category
identifiers. Name a file or directory that carries such an identifier with the same snake_case spelling. A regression
scenario's case name, which is its file or directory name, and each assertion identifier under its `## Assertions`
heading are such identifiers. Free text, such as messages, paths, and prompts, keeps its content. A value in an
established external format, such as a timestamp, UUID, hash, version, or model name, keeps that format. A composite
identifier, such as the trial cell `direct_factual_answers@gpt-6-luna/low` or a campaign identifier made of a timestamp
and a random suffix, spells each project-named part in snake_case and keeps its delimiters. JSON or YAML whose format
another tool owns, such as a harness settings file, a protocol message, or a harness's skill or agent frontmatter, keeps
that owner's spelling.

Write a key-value pair in project-owned Markdown, outside its YAML frontmatter, as a list item whose bold key is
followed by a colon and the value:

```markdown
- **key**: value
```

Give a key several values either as nested list items or as code spans separated by commas:

```markdown
- **key**:
	- value1
	- value2
- **key**: `value 1`, `value2`
```
