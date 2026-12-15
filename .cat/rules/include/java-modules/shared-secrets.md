## Shared Secrets and Reflection

## Design Goals

- Route access to non-public behavior of a class in a published package through a narrow typed façade controlled by the
	owning module, without reflective member access, and leave a class in an internal package to direct widening.

## Guidance

A SharedSecrets façade serves a class in a published package, which the shipped Java reflection rule defines. When the
class is in an internal package, do not write a façade: widen or add to the class, as the Tests section of
`${CAT_PROJECT_ROOT}/.cat/rules/include/java-modules.md` says; load that file if you have not already. That section also
covers a test fake that must override a non-public hook.

When a published class must expose non-public behavior to another class of this project, whether that class is public or
not, use a topic-specific SharedSecrets façade in the module that owns the behavior. Place every public access interface
and `<Topic>Secrets` façade in that module's unexported `<module-base-package>.secrets` package, such as
`com.holdmyspot.cat.distribution.secrets`. Do not open a module to another module solely to initialize or access a
shared secret.

In each `<Topic>Secrets` façade, hold each access interface in a plain static field named after the interface. Do not
make the field `volatile` or `final`:

```java
private static AccountAccess accountAccess;
```

Name the setter `set<Interface>`. It only assigns the field; it does not validate the argument, synchronize, or assert
that the field was unset:

```java
public static void setAccountAccess(AccountAccess access)
{
	accountAccess = access;
}
```

Name the getter `get<Interface>`. It reads the field once into a local variable of the interface's type. Only when that value is null does it
initialize the class that registers the accessor, read the field again, and throw an `AssertionError` naming that class
if the field is still null:

```java
public static AccountAccess getAccountAccess()
{
	AccountAccess access = accountAccess;
	if (access == null)
	{
		ensureClassInitialized(Account.class);
		access = accountAccess;
		if (access == null)
			throw new AssertionError(Account.class.getName() + " did not register AccountAccess");
	}
	return access;
}
```

Every getter initializes its owner through the façade's one private `ensureClassInitialized` helper, so no getter
repeats the initialization code:

```java
private static void ensureClassInitialized(Class<?> owner)
{
	try
	{
		MethodHandles.lookup().ensureInitialized(owner);
	}
	catch (IllegalAccessException e)
	{
		throw new AssertionError("Cannot initialize " + owner.getName(), e);
	}
}
```

Do not use reflection, including `Class.forName()`, `java.lang.reflect`, `java.lang.invoke` lookups, accessibility
overrides, or reflective member lookup/invocation. The sole exception is the
`MethodHandles.lookup().ensureInitialized()` call in a SharedSecrets façade's `ensureClassInitialized` helper. Do not
use reflection to bypass module boundaries, access private state, or create test-only seams.
