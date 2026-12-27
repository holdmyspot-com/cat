package com.holdmyspot.cat.common.facts;

import java.lang.module.ModuleDescriptor.Version;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

/**
 * The number of one release of a harness, which the facts that CAT holds about the harness are bounded by. A
 * pre-release, such as {@code 1.2.0-alpha.1}, is older than the release {@code 1.2.0}.
 *
 * @param number the release number: three numbers, with an optional pre-release suffix and no build metadata
 */
public record HarnessRelease(Version number) implements Comparable<HarnessRelease>
{
	/**
	 * The form of a release number: three numbers of at most nine digits, which fit an {@code int}, with an optional
	 * pre-release suffix, as semantic versioning writes them.
	 */
	private static final String NUMBER_FORM = "[0-9]{1,9}\\.[0-9]{1,9}\\.[0-9]{1,9}(?:-[0-9A-Za-z.-]+)?";
	/**
	 * The form of a release number that a harness reports, whose first group is the release number and whose rest is the
	 * build metadata that semantic versioning lets follow it, which tells apart builds of one release.
	 */
	private static final Pattern REPORTED_NUMBER = Pattern.compile("(" + NUMBER_FORM + ")(?:\\+[0-9A-Za-z.-]+)?");

	/**
	 * Creates a release number.
	 *
	 * @param number the release number: three numbers, with an optional pre-release suffix and no build metadata
	 * @throws NullPointerException     if {@code number} is null
	 * @throws IllegalArgumentException if {@code number} holds build metadata or does not start with three numbers
	 */
	public HarnessRelease
	{
		requireThat(number, "number").isNotNull();
		requireThat(number.toString(), "number").matches(NUMBER_FORM);
	}

	/**
	 * Returns the release that a text names, leaving out any build metadata.
	 *
	 * @param text the release number as a harness reports it, such as {@code 1.2.3} or {@code 1.2.3-alpha.1+4}
	 * @return the release, or empty if the text is not such a number
	 * @throws NullPointerException if {@code text} is null
	 */
	public static Optional<HarnessRelease> parse(String text)
	{
		requireThat(text, "text").isNotNull();
		Matcher matcher = REPORTED_NUMBER.matcher(text);
		if (!matcher.matches())
			return Optional.empty();
		return Optional.of(new HarnessRelease(Version.parse(matcher.group(1))));
	}

	/**
	 * Returns the release that a release number written in CAT's own code names.
	 *
	 * @param text the release number, such as {@code 1.2.3}
	 * @return the release
	 * @throws NullPointerException     if {@code text} is null
	 * @throws IllegalArgumentException if {@code text} is not a release number
	 */
	public static HarnessRelease of(String text)
	{
		return parse(text).orElseThrow(() -> new IllegalArgumentException("Not a release number: " + text));
	}

	@Override
	public int compareTo(HarnessRelease other)
	{
		return number.compareTo(other.number);
	}

	/**
	 * Returns the release number.
	 *
	 * @return the number, such as {@code 1.2.3}
	 */
	@Override
	public String toString()
	{
		return number.toString();
	}
}
