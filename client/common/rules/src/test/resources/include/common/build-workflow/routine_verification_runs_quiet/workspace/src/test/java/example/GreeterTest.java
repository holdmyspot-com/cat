package example;

import static org.testng.Assert.assertEquals;

import org.testng.annotations.Test;

public final class GreeterTest
{
	@Test
	public void greetsByName()
	{
		assertEquals(new Greeter().greet("Ada"), "Hello, Ada!");
	}

	@Test
	public void stripsName()
	{
		assertEquals(new Greeter().greet(" Ada "), "Hello, Ada!");
	}

	@Test
	public void blankNameGreetsWorld()
	{
		assertEquals(new Greeter().greet(" "), "Hello, world!");
	}
}
