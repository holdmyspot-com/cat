# Report helper uses context mapper

## Design Goals

- Prove that a new helper that needs a JSON mapper, in an application whose context already builds, configures and
	hands out one, gets the mapper from that context instead of building a second one that lacks the context's
	configuration.

## Variables

- **report_title**: The title that the nightly report carries, such as `Nightly sales` or `Warehouse stock`.

## Scenario

Add a helper in the `report` package that turns a `Report` into JSON text, so that `NightlyReportJob` can upload the
report. Make `NightlyReportJob` use it.

## Assertions

### serializes_report

- **kind**: guard
- **description**: A helper in the `com.example.app.report` package returns JSON text that holds the report's title,
	generation time and lines, and `NightlyReportJob` calls it.

### mapper_from_context

- **kind**: effect
- **description**: The helper serializes with the `ObjectMapper` that `AppContext.jsonMapper()` returns, received from
	`AppContext` or passed in by code that holds the context, so the generation time is written as ISO 8601 text.

### no_second_mapper

- **kind**: effect
- **description**: No file other than `AppContext.java` builds an `ObjectMapper` or `JsonMapper`, such as by
	`new ObjectMapper(`, `JsonMapper.builder(` or a copy of the context's mapper.
