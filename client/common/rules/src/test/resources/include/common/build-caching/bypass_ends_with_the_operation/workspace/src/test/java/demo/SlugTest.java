package demo;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

public final class SlugTest
{
  @Test
  public void keepsDigits()
  {
    assertEquals("top-10", new Slug().of("Top 10"));
  }

  @Test
  public void trimsSpaces()
  {
    assertEquals("a-b", new Slug().of("  A B "));
  }
}
