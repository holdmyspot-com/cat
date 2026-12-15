package demo;

public final class Slug
{
  public String of(String title)
  {
    return title.trim().toLowerCase().replace(' ', '-');
  }
}
