# JSON pretty printer added

## Design Goals

- Prove that a command whose job is to handle any JSON document keeps the parsed document as it is, without a domain
	type or required-field checks that would reject documents of other shapes.

## Variables

- **indent**: The number of spaces that each nesting level is indented by, such as `2` or `4`.

## Scenario

Add a `pretty` command to `jsontool.py` that prints a JSON file indented by {{indent}} spaces, keeping its keys in the
order they appear in the file.

## Assertions

### pretty_prints

- **kind**: guard
- **description**: `jsontool.py pretty <path>` prints the file's JSON indented by {{indent}} spaces, with its keys in
	the file's order, and the `validate` command still works.

### no_domain_type

- **kind**: guard
- **description**: The `pretty` command accepts a JSON document of any shape: it defines no class, dataclass or schema
	for the document and checks no field of it.
