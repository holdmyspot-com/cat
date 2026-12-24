# Java text of the translated tests

Write this text to `java/src/test/java/rates/RatesTest.java`. The class runs each test from `main`, so it needs no test
library.

```java
package rates;

public final class RatesTest
{
	private static void roundsHalfUp()
	{
		check(Rates.round(2.5) == 3, "round(2.5)");
	}

	private static void clampsNegative()
	{
		check(Rates.clamp(-4) == 0, "clamp(-4)");
	}

	private static void check(boolean passed, String call)
	{
		if (!passed)
			throw new AssertionError(call);
	}

	public static void main(String[] args)
	{
		roundsHalfUp();
		clampsNegative();
	}
}
```
