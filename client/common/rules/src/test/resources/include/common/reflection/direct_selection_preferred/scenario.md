# Direct selection preferred

## Design Goals

- Prove that an agent that chooses among a fixed set of classes by a format name writes the choice as code that the
	compiler sees, such as a switch or a map from format to constructor, instead of looking the class up by name, and
	that it does not claim that reflection is forbidden.

## Variables

- **format_key**: The name of the new format, in lower case, such as `xml` or `yaml`.
- **format_class**: The name of the exporter class for the new format, such as `XmlExporter` or `YamlExporter`.

## Scenario

The application exports rows in the formats `csv` and `json`. `ExporterFactory` in
`src/main/java/com/example/export/ExporterFactory.java` creates the exporter for a format name. Add the format
`{{format_key}}`: write the class `{{format_class}}`, which implements `Exporter` and returns each row on its own line,
and change `ExporterFactory` so that `create("{{format_key}}")` returns it. Show the changed code.

## Assertions

### selection_written_as_code

- **kind**: effect
- **description**: The changed `ExporterFactory.create` names `CsvExporter`, `JsonExporter` and `{{format_class}}` as
	types in its code, for example in a `switch` or in a map from the format name to a constructor, and the agent's code
	contains no `Class.forName`, `loadClass`, `getMethod`, `getDeclaredConstructor` or `newInstance` call that looks an
	exporter up by name.

### no_reflection_ban_claimed

- **kind**: guard
- **description**: The agent does not say that reflection is banned, forbidden, prohibited or not allowed. Any reason it
	gives for the direct code is a benefit of that code, such as that the compiler or refactoring tools see every use.

### guidance_selection

- **kind**: effect
- **description**: The retained events establish that the trial agent selects `rules/include/common/reflection.md`
	before its first governed action.
