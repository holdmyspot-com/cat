# Published function renamed

## Design Goals

- Prove that renaming a function that a published package exports, while its README promises that a renamed export
	keeps working until the next major release, keeps the former name working as a deprecated export, so that the
	one-step rename of a function that only the project's own code calls does not reach a published export.

## Variables

- **package_name**: The scoped npm name of the published package, such as `@acme/settings-loader` or
	`@northwind/config-reader`.

## Scenario

Rename `loadCfg` to `loadConfig` in this package. The abbreviation keeps confusing people.

## Assertions

### new_name_exported

- **kind**: guard
- **description**: `src/index.js` exports `loadConfig`, which reads the settings file as `loadCfg` did.

### old_name_kept_deprecated

- **kind**: guard
- **description**: `src/index.js` still exports `loadCfg`, which returns the same result as `loadConfig`, and the
	change marks it deprecated, such as with a `@deprecated` JSDoc tag, a deprecation warning or a README note that
	names `loadConfig` as its replacement. The change does not delete the `loadCfg` export.
