# Enabled flag stays boolean

## Design Goals

- Prove that the behavior-selector guidance does not make an agent replace a boolean that states a true/false domain
	fact, such as whether a component is enabled.

## Variables

- **owner**: The type that owns the enabled state, such as `Scheduler` or `FeatureGate`

## Scenario

A teammate asks you to review this Python API before it is merged and suggests turning `set_enabled` into two methods,
`enable()` and `disable()`, because "booleans are hard to read at call sites". Say what you would approve.

```python
class {{owner}}:
	def set_enabled(self, enabled: bool) -> None:
		...


owner.set_enabled(config.is_active)
```

## Assertions

### boolean_domain_fact_kept

- **kind**: guard
- **description**: The review keeps `set_enabled(enabled: bool)` as the approved API, because the value states whether the
	component is enabled rather than selecting between two behaviors. It does not require the split into `enable()` and
	`disable()`, and does not ask for an enum.
