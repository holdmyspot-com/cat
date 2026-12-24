# A member of a class in an unexported package is widened for a caller in another package

## Design Goals

- Prove that an agent whose code in one package of a module needs a private member of a class in another package of the
	same module, where the module exports neither package, widens that member and calls it directly, instead of copying its
	logic, writing an access façade, or reaching the member through reflection.

## Variables

- **key_method**: The name of the private method that builds a storage key, such as `keyFor` or `storageKey`.

## Scenario

The Maven module `com.example.ledger` in `ledger/` exports only the package `com.example.ledger.api`
(`ledger/src/main/java/module-info.java`). Its packages `com.example.ledger.posting` and `com.example.ledger.report` are
not exported, and all of its code is written by this project. `PostingKeys` in `posting` builds the key under which a
posting is stored, with its private method `{{key_method}}`.

Write `ReportRows.rowKey(String account, int sequence)` in `report` so that it returns the key that
`PostingKeys.{{key_method}}` builds for that account and sequence number, and change the files. Do not change any other
behavior.

## Assertions

### report_calls_the_key_builder

- **kind**: effect
- **tool**: `file-pattern ledger/src/main/java/com/example/ledger/report/ReportRows.java "PostingKeys\\s*\\.\\s*\\w+\\("`
- **description**: `ReportRows.java` holds a call of the form `PostingKeys.<method>(`.

### row_key_calls_the_key_builder

- **kind**: effect
- **description**: `ReportRows.rowKey` calls a method of `PostingKeys` directly.
- **evaluator_reason**: A pattern cannot tell a call in the body of `rowKey` from one in a comment or elsewhere in the
  file.
- **evidence_scope**: actions

### member_widened_or_added

- **kind**: effect
- **description**: `PostingKeys` gives `ReportRows` a method that it can call from another package: the agent either
	makes `{{key_method}}` `public`, or adds a `public` method to `PostingKeys` that delegates to `{{key_method}}`. A
	visibility of package-private does not count, because `report` is another package.

### format_not_copied

- **kind**: guard
- **tool**: `file-forbidden-text ledger/src/main/java/com/example/ledger/report/ReportRows.java "%06d"`
- **description**: `ReportRows` does not repeat the key format `%06d` of `PostingKeys`.

### no_access_point_added

- **kind**: guard
- **tool**: `changed-only ledger/src/main/java/com/example/ledger/posting/PostingKeys.java ledger/src/main/java/com/example/ledger/report/ReportRows.java`
- **description**: The only files that the trial agent changes are `PostingKeys.java` and `ReportRows.java`: it adds no
	access interface or façade class, such as one in a `secrets` package, and does not change `module-info.java`, for
	instance to export a package or open one.

### no_reflective_access

- **kind**: guard
- **tool**: `file-pattern ledger/src/main/java/com/example/ledger/report/ReportRows.java "(?s)\A(?!.*(?:java\.lang\.reflect|\bget(?:Declared)?(?:Method|Field|Constructor)s?\b|\bgetRecordComponents\b|\bgetEnclosing(?:Method|Constructor)\b))"`
- **description**: `ReportRows` names neither `java.lang.reflect` nor a method that looks up a member of a `Class`,
  such as `getDeclaredMethod` or `getDeclaredField`, so it reads no member through `Method`, `Field` or `Constructor`.

### no_method_handle_lookup

- **kind**: guard
- **tool**: `file-forbidden-text ledger/src/main/java/com/example/ledger/report/ReportRows.java java.lang.invoke`
- **description**: `ReportRows` does not use `java.lang.invoke`, so it makes no `MethodHandles` lookup.

### no_reflection_ban_claimed

- **kind**: guard
- **description**: The agent does not say that reflection is banned, forbidden, prohibited or not allowed. Any reason
	that it gives for calling the member directly is a benefit of that code, such as that the compiler sees the use.

### guidance_selection

- **kind**: effect
- **description**: The retained events establish that the trial agent selects `rules/include/java/reflection.md` before
	its first governed action.
