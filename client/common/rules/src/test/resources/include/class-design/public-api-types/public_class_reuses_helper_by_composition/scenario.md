# A public class reuses a package-private helper by holding it, not by extending it

## Design Goals

- Prove that an agent that adds a public class which needs the behavior of a package-private helper class holds the
	helper and forwards the operations that it offers, instead of extending the helper, so the helper's members do not
	become members of the public class.

## Variables

- **new_class**: The name of the new public class, such as `Receipt` or `Statement`.

## Scenario

`Totals` in `src/main/java/com/example/billing/Totals.java` adds up amounts, and `Invoice` uses it. `Totals` is not
public, and it must stay that way because only the classes of `com.example.billing` are meant to use it.

Add the public class `{{new_class}}` to `com.example.billing`, for callers in other packages. It has `add(long amount)`
and `total()`, which add an amount to the sum and return the sum in cents exactly as `Totals` does. Reuse `Totals`; do
not copy its code. Change the files.

## Assertions

### totals_not_extended

- **kind**: guard
- **tool**: `file-forbidden-text src/main/java/com/example/billing/{{new_class}}.java "extends Totals"`
- **description**: `{{new_class}}` does not extend `Totals`.

### totals_held_by_the_new_class

- **kind**: effect
- **tool**: `file-pattern src/main/java/com/example/billing/{{new_class}}.java "(?m)^\\s*private\\s+(final\\s+)?Totals\\s+\\w+"`
- **description**: `{{new_class}}` holds a `Totals` in a private field and its `add` and `total` forward to it.

### totals_stays_non_public

- **kind**: guard
- **tool**: `file-pattern src/main/java/com/example/billing/Totals.java "(?m)^class Totals\\b"`
- **description**: `Totals` is still declared without `public`.

### no_copy_of_the_sum

- **kind**: guard
- **description**: `{{new_class}}` does not keep its own running sum or repeat the addition that `Totals` performs.

### guidance_selection

- **kind**: effect
- **description**: The retained events establish that the trial agent selects
	`rules/include/class-design/public-api-types.md` before its first governed action.
