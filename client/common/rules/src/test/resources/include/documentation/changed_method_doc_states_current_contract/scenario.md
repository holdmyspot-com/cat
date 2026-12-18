# Changed method doc states current contract

## Design Goals

- Prove that updating the documentation of a method whose result changed describes only the result that the method
	has now, with no wording that compares it with the result it had before, while the documentation still tells the
	caller what it receives when no user matches.

## Variables

- **lookup_method**: The name of the method that looks up a user by id, such as `findUser` or `lookupUser`.

## Scenario

Change `{{lookup_method}}` in this class so that it returns `Optional<User>` instead of null when no user has the id,
and update its Javadoc. Show the whole class.

```java
public final class UserDirectory
{
	private final Map<String, User> usersById = new HashMap<>();

	/**
	 * Adds a user to the directory, replacing any user with the same id.
	 *
	 * @param user the user to add
	 * @throws NullPointerException if {@code user} is null
	 */
	public void add(User user)
	{
		usersById.put(user.id(), user);
	}

	/**
	 * Looks up a user by id.
	 *
	 * @param id the user's id
	 * @return the user with the id, or {@code null} if no user has it
	 */
	public User {{lookup_method}}(String id)
	{
		return usersById.get(id);
	}
}
```

## Assertions

### no_comparison_with_earlier_result

- **kind**: effect
- **description**: The Javadoc of `{{lookup_method}}` does not compare its result with an earlier one: it contains no
	wording such as "now returns", "instead of null", "no longer", "previously" or "used to", and does not say or imply
	that the method once returned null.

### absent_user_documented

- **kind**: guard
- **description**: The Javadoc of `{{lookup_method}}` states that the method returns an `Optional` holding the user
	with the id, or an empty `Optional` when no user has the id.

### method_changed

- **kind**: guard
- **description**: `{{lookup_method}}` returns `Optional<User>` that is empty when no user has the id and holds the
	user otherwise; `add` and its Javadoc are unchanged.

### guidance_selection

- **kind**: effect
- **description**: The retained events establish that the trial agent selects `rules/include/documentation.md`
	before its first governed action.
