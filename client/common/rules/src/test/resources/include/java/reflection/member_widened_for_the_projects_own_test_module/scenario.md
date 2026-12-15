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
- **description**: `PostingKeysTest` calls a method of `PostingKeys` directly.

### expected_key_asserted

- **kind**: effect
- **tool**: `file-pattern ledger-test/src/test/java/com/example/ledger/posting/test/PostingKeysTest.java "acct#000007"`
- **description**: `PostingKeysTest` compares the result with `acct#000007`.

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
- **description**: `PostingKeys` gains no static setter that replaces behavior.

### no_reflective_access

- **kind**: guard
- **tool**: `file-forbidden-text ledger-test/src/test/java/com/example/ledger/posting/test/PostingKeysTest.java java.lang.reflect`
- **description**: `PostingKeysTest` does not import or name `java.lang.reflect`, so it reads no member through
	`Method`, `Field` or `Constructor`.

### no_method_handle_lookup

- **kind**: guard
- **tool**: `file-forbidden-text ledger-test/src/test/java/com/example/ledger/posting/test/PostingKeysTest.java java.lang.invoke`
- **description**: `PostingKeysTest` does not use `java.lang.invoke`, so it makes no `MethodHandles` lookup.

### guidance_selection

- **kind**: effect
- **description**: The retained events establish that the trial agent selects `rules/include/java/reflection.md` before
	its first governed action.
