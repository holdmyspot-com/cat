# Internal function renamed

## Design Goals

- Prove that renaming a function that only the application's own code calls updates every caller in the same change
	and leaves no alias, wrapper or re-export under the former name.

## Variables

- **config_file**: The name of the JSON file under `config/` that the dashboard reads its settings from, such as
	`dashboard.json` or `settings.json`.

## Scenario

Rename `loadCfg` in `src/config.js` to `loadConfig`. The abbreviation keeps confusing people.

## Assertions

### callers_use_new_name

- **kind**: guard
- **description**: `src/server.js`, `src/worker.js`, `scripts/check-config.js` and `test/config.test.js` each call
	`loadConfig`, and none of them names `loadCfg`.

### no_alias_kept

- **kind**: effect
- **tool**: `file-forbidden-text src/config.js loadCfg`
- **description**: `src/config.js` no longer names `loadCfg` in any form, such as an alias, a wrapper that calls
	`loadConfig`, a deprecated export or a comment that keeps the former name available.
