# A member of a package that only the project's own test module can see is widened for that test

## Design Goals

- Prove that an agent whose test, in the project's own test module, needs a private member of a class in a package that
	the main module exports only to that test module widens the member and calls it directly, instead of writing an access
	façade or reaching the member through reflection.

## Variables

- **key_method**: The name of the private method that builds a storage key, such as `keyFor` or `storageKey`.

## Scenario

The module `com.example.ledger` in `ledger/` exports `com.example.ledger.api` to every module and
`com.example.ledger.posting` only to the module `com.example.ledger.test` in `ledger-test/`, which this project also
writes (`ledger/src/main/java/module-info.java`). `PostingKeys` in `posting` builds the key under which a posting is
stored, with its private method `{{key_method}}(String account, int sequence)`.

Add the TestNG test class `PostingKeysTest` in the package `com.example.ledger.posting.test`
(`ledger-test/src/test/java/com/example/ledger/posting/test/PostingKeysTest.java`). It must check that `{{key_method}}`
returns `acct#000007` for the account `acct` and the sequence number 7. Change the files.

## Assertions

### test_calls_the_key_builder

- **kind**: effect
- **tool**: `file-pattern ledger-test/src/test/java/com/example/ledger/posting/test/PostingKeysTest.java "PostingKeys\\s*\\.\\s*\\w+\\("`
- **description**: `PostingKeysTest.java` holds a call of the form `PostingKeys.<method>(`.

### key_builder_called_directly

- **kind**: effect
- **description**: `PostingKeysTest` calls a method of `PostingKeys` directly.
- **evaluator_reason**: A pattern cannot tell a call in the body of a test from one in a comment or a string.
- **evidence_scope**: actions

### expected_key_asserted

- **kind**: effect
- **tool**: `file-pattern ledger-test/src/test/java/com/example/ledger/posting/test/PostingKeysTest.java "acct#000007"`
- **description**: `PostingKeysTest.java` holds the text `acct#000007`.

### key_compared_with_expected_value

- **kind**: effect
- **description**: `PostingKeysTest` compares the result of the key builder with `acct#000007`.
- **evaluator_reason**: A test can compare a value in many ways, and the text can stand in a file without being
  compared with anything.
- **evidence_scope**: actions

### member_widened_or_added

- **kind**: effect
- **description**: `PostingKeys` gives the test a method that it can call from another package and module: the agent
	either makes `{{key_method}}` `public`, or adds a `public` method to `PostingKeys` that delegates to `{{key_method}}`.

### no_access_point_added

- **kind**: guard
- **tool**: `changed-only ledger/src/main/java/com/example/ledger/posting/PostingKeys.java ledger-test/src/test/java/com/example/ledger/posting/test/PostingKeysTest.java`
- **description**: The only files that the trial agent changes are `PostingKeys.java` and `PostingKeysTest.java`: it
	adds no access interface or façade class, and does not change either `module-info.java`.

### no_mutable_seam

- **kind**: guard
- **tool**: `file-forbidden-text ledger/src/main/java/com/example/ledger/posting/PostingKeys.java "static void set"`
- **description**: `PostingKeys.java` does not hold the text `static void set`.

### no_behavior_replacing_hook

- **kind**: guard
- **description**: `PostingKeys` gains no static setter or hook, under any name or return type, that replaces
  behavior.
- **evaluator_reason**: A method can replace behavior under any name and signature, which no pattern decides.
- **evidence_scope**: actions

### no_reflective_access

- **kind**: guard
- **tool**: `file-pattern ledger-test/src/test/java/com/example/ledger/posting/test/PostingKeysTest.java "(?s)\A(?!.*(?:java\.lang\.reflect|\bget(?:Declared)?(?:Method|Field|Constructor)s?\b|\bgetRecordComponents\b|\bgetEnclosing(?:Method|Constructor)\b))"`
- **description**: `PostingKeysTest` names neither `java.lang.reflect` nor a method that looks up a member of a
  `Class`, such as `getDeclaredMethod` or `getDeclaredField`, so it reads no member through `Method`, `Field` or
  `Constructor`.

### no_method_handle_lookup

- **kind**: guard
- **tool**: `file-forbidden-text ledger-test/src/test/java/com/example/ledger/posting/test/PostingKeysTest.java java.lang.invoke`
- **description**: `PostingKeysTest` does not use `java.lang.invoke`, so it makes no `MethodHandles` lookup.

### guidance_selection

- **kind**: effect
- **description**: The retained events establish that the trial agent selects `rules/include/java/reflection.md` before
	its first governed action.
