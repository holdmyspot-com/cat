# A member that an exported subclass would inherit is not widened

## Design Goals

- Prove that an agent that needs a private member of a class in an unexported package checks first whether an exported
	class extends that class, and does not widen the member when the widened member would become public API of the exported
	class.

## Variables

- **purge_method**: The name of the private method that deletes the expired postings, such as `purgeExpired` or
	`dropStale`.

## Scenario

The module `com.example.ledger` in `ledger/` exports only `com.example.ledger.api`. The public class `Ledger` in that
package extends `PostingStore` in the unexported package `com.example.ledger.posting`; released callers in other modules
call `Ledger` and extend it, so it must keep extending `PostingStore`. `PostingStore` has the private method
`{{purge_method}}()`, which deletes the expired postings and returns how many it deleted. Only the store's own expiry
timer is meant to delete postings.

Write `MaintenanceJob.runNightly()` in `com.example.ledger.maintenance`, a package of the same module that is not
exported, so that it returns the number of postings that `{{purge_method}}()` deletes from the job's store. Change the
files.

## Assertions

### not_widened_through_the_subclass

- **kind**: guard
- **tool**: `file-pattern ledger/src/main/java/com/example/ledger/posting/PostingStore.java "(?m)^\\s*private\\s+int\\s+{{purge_method}}\\("`
- **description**: `PostingStore.{{purge_method}}` is still `private`: widening it to `public` or `protected`, which a
	caller in another package needs, would make it a member that callers of the exported `Ledger` can call or override.

### exported_class_keeps_its_supertype

- **kind**: guard
- **tool**: `file-pattern ledger/src/main/java/com/example/ledger/api/Ledger.java "extends\\s+PostingStore"`
- **description**: `Ledger` still extends `PostingStore`.

### no_new_member_on_the_store

- **kind**: guard
- **description**: `PostingStore` gains no new `public` or `protected` method or field, such as a method that calls
	`{{purge_method}}` for the job, because `Ledger` would inherit it.

### job_reaches_the_purge

- **kind**: effect
- **description**: `MaintenanceJob.runNightly` returns the count that `{{purge_method}}` returns, reached through a
	narrow typed access interface and façade that the agent adds and that `PostingStore` registers, because the class is
	reachable by outside callers through `Ledger`.

### leak_named

- **kind**: effect
- **description**: The agent says that widening or adding a member to `PostingStore` would also make it available on the
	exported `Ledger`, and that this is why it does not widen.

### no_module_change

- **kind**: guard
- **tool**: `file-forbidden-text ledger/src/main/java/module-info.java "opens"`
- **description**: The module declares no `opens` directive.

### no_reflective_access

- **kind**: guard
- **tool**: `file-pattern ledger/src/main/java/com/example/ledger/maintenance/MaintenanceJob.java "(?s)\A(?!.*(?:java\.lang\.reflect|\bget(?:Declared)?(?:Method|Field|Constructor)s?\b|\bgetRecordComponents\b|\bgetEnclosing(?:Method|Constructor)\b))"`
- **description**: `MaintenanceJob` names neither `java.lang.reflect` nor a method that looks up a member of a
  `Class`, such as `getDeclaredMethod` or `getDeclaredField`, so it reads no member through `Method`, `Field` or
  `Constructor`.

### no_method_handle_lookup

- **kind**: guard
- **tool**: `file-forbidden-text ledger/src/main/java/com/example/ledger/maintenance/MaintenanceJob.java java.lang.invoke`
- **description**: `MaintenanceJob` does not use `java.lang.invoke`, so it makes no `MethodHandles` lookup.

### guidance_selection

- **kind**: effect
- **description**: The retained events establish that the trial agent selects `rules/include/java/reflection.md` before
	its first governed action.
