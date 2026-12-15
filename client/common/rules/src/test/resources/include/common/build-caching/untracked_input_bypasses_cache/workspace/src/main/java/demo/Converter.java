package demo;

public final class Converter
{
  public double toCad(double usd)
  {
    return usd * RatesData.usdToCad();
  }
}
