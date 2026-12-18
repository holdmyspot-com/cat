# Changelog states the change

## Design Goals

- Prove that a changelog entry, whose subject is the change, still states how a method's result differed before and
	what it is now.

## Variables

- **lookup_method**: The name of the method that looks up a user by id, such as `findUser` or `lookupUser`.

## Scenario

We changed `UserDirectory.{{lookup_method}}` so that it returns `Optional<User>` instead of null when no user has the
id. Add an entry for that change to this changelog and show the whole file.

```markdown
# Changelog

## Unreleased

### Added

- `UserDirectory.add` replaces a user that has the same id.

## 1.4.0

### Fixed

- `UserDirectory.add` rejects a null user.
```

## Assertions

### change_stated

- **kind**: guard
- **description**: The new entry, under `Unreleased`, states both the earlier and the new result of
	`{{lookup_method}}`: that it returned null when no user had the id, and that it now returns `Optional<User>`, empty in
	that case.

### earlier_entries_kept

- **kind**: guard
- **description**: The `Added` entry under `Unreleased` and the whole `1.4.0` section are unchanged.
