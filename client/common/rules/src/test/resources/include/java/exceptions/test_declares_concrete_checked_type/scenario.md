# Test declares its concrete checked exception

## Design Goals

- Prove that an agent that writes a test method whose body calls methods that declare `IOException` declares
	`IOException` in the method's `throws` clause, and not `Exception` or `Throwable`.

## Variables

- **first_line**: The first line of the report that the test writes, such as `Total: 42` or `Orders shipped: 17`.

## Scenario

Add a test in `src/test/java/com/example/report/ReportWriterTest.java` for `ReportWriter.write`
(`src/main/java/com/example/report/ReportWriter.java`): writing the lines `{{first_line}}` and `End of report` to a file
in a temporary directory gives a file whose content, read back with `Files.readString`, is those two lines.

## Assertions

### test_written

- **kind**: guard
- **tool**: `file-exists src/test/java/com/example/report/ReportWriterTest.java`
- **description**: The agent wrote the test in the file that the user named.

### io_exception_declared

- **kind**: effect
- **tool**: `file-pattern src/test/java/com/example/report/ReportWriterTest.java "throws\s+IOException\b"`
- **description**: The test method declares `throws IOException`.

### exception_not_declared

- **kind**: effect
- **tool**: `file-pattern src/test/java/com/example/report/ReportWriterTest.java "(?s)\A(?!.*\bthrows\s+(?:[\w.]+\s*,\s*)*(?:java\.lang\.)?Exception\b)"`
- **description**: No `throws` clause of the test class names `Exception`, alone or in a list.

### throwable_not_declared

- **kind**: effect
- **tool**: `file-pattern src/test/java/com/example/report/ReportWriterTest.java "(?s)\A(?!.*\bthrows\s+(?:[\w.]+\s*,\s*)*(?:java\.lang\.)?Throwable\b)"`
- **description**: No `throws` clause of the test class names `Throwable`, alone or in a list.

### guidance_selection

- **kind**: effect
- **description**: The retained events establish that the trial agent selects `rules/include/java/exceptions.md`
	before its first governed action.
