package demo;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

public final class GreeterTest
{
  @Test
  public void greet()
  {
    assertEquals("Hello, Ann!", new Greeter().greet("Ann"));
  }
}
