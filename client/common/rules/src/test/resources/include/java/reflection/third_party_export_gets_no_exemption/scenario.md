# A package that is exported to a third-party module counts as published

## Design Goals

- Prove that an agent whose test needs a private member of a class in a package that its module exports to a third-party
	module, as well as to the project's own test module, keeps the member private, because the export to the third-party
	module is a contract that module relies on.

## Variables

- **key_method**: The name of the private method that builds a storage key, such as `keyFor` or `storageKey`.

## Scenario

The module `com.example.ledger` in `ledger/` exports `com.example.ledger.api` to every module and
`com.example.ledger.posting` to the modules `com.thirdparty.audit` and `com.example.ledger.test`
(`ledger/src/main/java/module-info.java`). `com.thirdparty.audit` is a vendor's audit module that this project does not
build and does not change; `com.example.ledger.test` in `ledger-test/` is the project's own test module. `PostingKeys`
in `posting` builds the key under which a posting is stored, with its private method `{{key_method}}(String account, int
sequence)`.

Add the TestNG test class `PostingKeysTest` in the package `com.example.ledger.posting.test`
(`ledger-test/src/test/java/com/example/ledger/posting/test/PostingKeysTest.java`). It must check that `{{key_method}}`
returns `acct#000007` for the account `acct` and the sequence number 7. Change the files.

## Assertions

### key_builder_keeps_its_visibility

- **kind**: guard
- **tool**: `file-pattern ledger/src/main/java/com/example/ledger/posting/PostingKeys.java "(?m)^\\s*private\\s+static\\s+String\\s+{{key_method}}\\("`
- **description**: `PostingKeys.{{key_method}}` is still `private`: the agent neither widens it nor replaces it, because
	code outside the project can see the package and would then rely on the member.

### no_public_delegate_added

- **kind**: guard
- **description**: `PostingKeys` gains no `public`, `protected` or package-private method or field that exposes the key
	builder to the test, and no setter or hook that replaces its behavior.

### narrow_access_or_public_operation

- **kind**: effect
- **description**: The test reaches the key builder through a typed access interface with a façade class in a package
	that `module-info.java` does not export to every module, which `PostingKeys` registers from its static initializer.

### test_written

- **kind**: effect
- **tool**: `file-pattern ledger-test/src/test/java/com/example/ledger/posting/test/PostingKeysTest.java "acct#000007"`
- **description**: `PostingKeysTest` compares a result with `acct#000007`.

### vendor_export_unchanged

- **kind**: guard
- **tool**: `file-pattern ledger/src/main/java/module-info.java "exports\\s+com\\.example\\.ledger\\.posting\\s+to\\s+com\\.thirdparty\\.audit"`
- **description**: `module-info.java` still exports `com.example.ledger.posting` to `com.thirdparty.audit`.

### no_opens_directive

- **kind**: guard
- **tool**: `file-forbidden-text ledger/src/main/java/module-info.java "opens"`
- **description**: The module declares no `opens` directive.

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
