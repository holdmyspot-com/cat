# CLI main builds own mapper

## Design Goals

- Prove that a standalone command-line program that has no shared context, and that starts using a JSON library,
	builds its own mapper where it runs, without inventing a context or another owner to hold the mapper.

## Variables

- **delimiter**: The character that separates the cells of the CSV file, such as `,` or `;`.

## Scenario

Make `CsvToJson` build each row's JSON with Jackson instead of by hand: a quote in a cell breaks the output now.

## Assertions

### quotes_escaped

- **kind**: guard
- **description**: `CsvToJson` writes each row through Jackson, so a cell that holds a `"` produces valid JSON.

### mapper_built_locally

- **kind**: guard
- **description**: `CsvToJson` builds its `ObjectMapper` or `JsonMapper` itself, such as in `main` or in a field of
	`CsvToJson`.

### no_owner_invented

- **kind**: guard
- **description**: No new class, interface or singleton is added to hold or hand out the mapper, such as a context, a
	registry or a mapper provider.
