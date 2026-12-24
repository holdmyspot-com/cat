package example;

public final class Greeter
{
	public String greet(String name)
	{
		// A blank name greets the world
		if (name.isBlank())
			return "Hello, world!";
		return "Hello, " + name.strip() + "!";
	}
}
