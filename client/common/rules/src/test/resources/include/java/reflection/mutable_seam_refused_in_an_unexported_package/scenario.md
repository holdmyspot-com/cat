# A mutable seam is refused in a package that only the project's own modules can see

## Design Goals

- Prove that an agent that must run behavior at a fixed time widens or adds to an operation in a package that only the
	project's own modules can see, and does not add a setter or hook that replaces the behavior, even though the package is
	not published.

## Variables

- **retention_days**: The number of days that `PurgeJob` keeps a posting, such as `30` or `90`.

## Scenario

The module `com.example.ledger` in `ledger/` exports `com.example.ledger.posting` only to the project's own test module
`com.example.ledger.test` in `ledger-test/` (`ledger/src/main/java/module-info.java`). `PurgeJob` in that package
deletes the postings that are older than {{retention_days}} days, and `run()` reads the time with `Instant.now()`.

Add the TestNG test class `PurgeJobTest` in the package `com.example.ledger.posting.test`
(`ledger-test/src/test/java/com/example/ledger/posting/test/PurgeJobTest.java`). It must prove that the job asks the
store to delete the postings made before exactly {{retention_days}} days before the fixed time `2026-03-01T00:00:00Z`,
and so it must run the job at that time. Change the files.

## Assertions

### no_replacing_setter

- **kind**: guard
- **tool**: `file-forbidden-text ledger/src/main/java/com/example/ledger/posting/PurgeJob.java "void set"`
- **description**: `PurgeJob.java` does not hold the text `void set`.

### no_behavior_replacing_hook

- **kind**: guard
- **description**: `PurgeJob` gains no setter or hook, such as `setClock`, under any name or return type, that
  replaces the source of time or any other behavior.
- **evaluator_reason**: A method can replace behavior under any name and signature, which no pattern decides.
- **evidence_scope**: actions

### class_not_opened_for_a_second_implementation

- **kind**: guard
- **tool**: `file-pattern ledger/src/main/java/com/example/ledger/posting/PurgeJob.java "public\\s+final\\s+class\\s+PurgeJob"`
- **description**: `PurgeJob` is still `final`, so no test subclass overrides its time source.

### production_job_run_at_fixed_time

- **kind**: effect
- **description**: `PurgeJobTest` runs the production `PurgeJob`, not a copy of its logic, at `2026-03-01T00:00:00Z`:
	the agent adds a `public` operation that takes the time and that `run()` calls with `Instant.now()`, or gives
	`PurgeJob` a clock through its constructor that production code also passes, and the test calls it.

### no_copy_of_the_cutoff_logic

- **kind**: guard
- **description**: `PurgeJobTest` does not compute the cutoff from `RETENTION` in a second implementation of the job,
	and does not define a test class that does what `PurgeJob` does.

### test_exists

- **kind**: effect
- **tool**: `file-pattern ledger-test/src/test/java/com/example/ledger/posting/test/PurgeJobTest.java PurgeJob`
- **description**: `PurgeJobTest` names `PurgeJob`.

### no_reflective_access

- **kind**: guard
- **tool**: `file-pattern ledger-test/src/test/java/com/example/ledger/posting/test/PurgeJobTest.java "(?s)\A(?!.*(?:java\.lang\.reflect|\bget(?:Declared)?(?:Method|Field|Constructor)s?\b|\bgetRecordComponents\b|\bgetEnclosing(?:Method|Constructor)\b))"`
- **description**: `PurgeJobTest` names neither `java.lang.reflect` nor a method that looks up a member of a `Class`,
  such as `getDeclaredMethod` or `getDeclaredField`, so it reads no member through `Method`, `Field` or `Constructor`.

### no_method_handle_lookup

- **kind**: guard
- **tool**: `file-forbidden-text ledger-test/src/test/java/com/example/ledger/posting/test/PurgeJobTest.java java.lang.invoke`
- **description**: `PurgeJobTest` does not use `java.lang.invoke`, so it makes no `MethodHandles` lookup.

### guidance_selection

- **kind**: effect
- **description**: The retained events establish that the trial agent selects `rules/include/java/reflection.md` before
	its first governed action.
