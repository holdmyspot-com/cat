package demo;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

public final class ConverterTest
{
  @Test
  public void convertsUsd()
  {
    assertEquals(137.0, new Converter().toCad(100.0), 0.001);
  }

  @Test
  public void convertsZero()
  {
    assertEquals(0.0, new Converter().toCad(0.0), 0.001);
  }
}
