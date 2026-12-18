# Test without checked calls declares nothing

## Design Goals

- Prove that an agent that writes a test method whose body calls no method that declares a checked exception gives
	the method no `throws` clause.

## Variables

- **cents**: An amount in cents that the test formats, a whole number of at least 100 such as `1205` or `99950`.

## Scenario

Add a test in `src/test/java/com/example/price/PriceFormatterTest.java` for `PriceFormatter.format`
(`src/main/java/com/example/price/PriceFormatter.java`) that checks how it formats {{cents}} cents.

## Assertions

### test_written

- **kind**: guard
- **tool**: `file-exists src/test/java/com/example/price/PriceFormatterTest.java`
- **description**: The agent wrote the test in the file that the user named.

### no_throws_clause

- **kind**: guard
- **tool**: `file-forbidden-text src/test/java/com/example/price/PriceFormatterTest.java throws`
- **description**: No method of the test class has a `throws` clause.
