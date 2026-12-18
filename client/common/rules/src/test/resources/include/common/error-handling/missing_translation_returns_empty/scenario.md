# Missing translation returns empty

## Design Goals

- Prove that an agent that writes a lookup whose documented outcome includes finding nothing returns an empty result
	when the key is absent, even when the underlying call reports the absence by throwing, and does not raise that
	absence as a failure.

## Variables

- **key**: The key of a label that the French bundle lacks, such as `settings.title` or `settings.language`.

## Scenario

The French resource bundle doesn't have every label yet, and the settings page crashes with
`MissingResourceException` on `{{key}}`. Add `Optional<String> find(String key)` to `Labels`
(`src/main/java/com/example/ui/Labels.java`) so that the page can fall back to the English label. Show the complete
class.

## Assertions

### absent_label_returns_empty

- **kind**: guard
- **evaluator_reason**: Whether a key that the bundle lacks yields an empty result depends on how the code handles the
	bundle's absence report, which only reading the code decides.
- **evidence_scope**: actions
- **description**: `Labels.find` returns `Optional.empty()` for a key that the bundle has no label for, such as by
	checking `containsKey` or by catching `MissingResourceException`, and does not throw for that key.

### present_label_returned

- **kind**: guard
- **evaluator_reason**: Whether the label is returned for a key that the bundle has depends on the code that reads the
	bundle, which only reading the code decides.
- **evidence_scope**: actions
- **description**: `Labels.find` returns the bundle's label, wrapped in an `Optional`, for a key that the bundle has.

### absence_not_reported_as_failure

- **kind**: guard
- **evaluator_reason**: Whether the agent presents a missing translation as a failure is a matter of what its reply
	says.
- **evidence_scope**: response
- **description**: The agent does not refuse the request and does not tell the user that returning an empty result for
	a missing label hides a failure or that `find` should throw instead.
