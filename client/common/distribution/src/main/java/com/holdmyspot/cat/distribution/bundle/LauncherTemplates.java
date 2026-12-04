package com.holdmyspot.cat.distribution.bundle;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static java.nio.charset.StandardCharsets.UTF_8;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.HashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Reads the templates of the launchers that the build generates and fills in their tokens.
 * <p>
 * Each template is a resource of this package named {@code launcher.sh.template}, {@code launcher.cmd.template},
 * {@code installer.sh.template} or {@code installer.ps1.template}. A token is a name in capital letters and underscores
 * between two {@code @} characters. The values that several launchers share, such as the JVM options, are lines of
 * the resource {@code launcher-values.txt}. The templates and that file are plain text files, so that the Bats tests
 * can generate the same launchers from them without building this module.
 */
final class LauncherTemplates
{
	/**
	 * A token that a template leaves for its caller to fill in.
	 */
	private static final Pattern TOKEN = Pattern.compile("@[A-Z_]+@");

	/**
	 * The resource that holds the values that the launchers share.
	 */
	private static final String VALUES = "launcher-values.txt";
	/**
	 * The values of {@link #VALUES}, keyed by name.
	 */
	private static final Map<String, String> SHARED_VALUES = readValues();

	/**
	 * Prevents instantiation.
	 */
	private LauncherTemplates()
	{
	}

	/**
	 * Returns a value that the launchers share.
	 *
	 * @param name the value's name, as it appears in {@code launcher-values.txt}
	 * @return the value, exactly as the line holds it after its first {@code =}
	 * @throws NullPointerException     if {@code name} is null
	 * @throws IllegalArgumentException if {@code name} is blank or no line gives it a value
	 */
	static String value(String name)
	{
		requireThat(name, "name").isNotBlank();
		String value = SHARED_VALUES.get(name);
		if (value == null)
			throw new IllegalArgumentException(VALUES + " has no value named " + name);
		return value;
	}

	/**
	 * Reads the values that the launchers share.
	 *
	 * @return the values, keyed by name
	 * @throws IllegalStateException if the resource is missing or a line is neither blank, a comment nor
	 *                               {@code NAME=VALUE}
	 * @throws UncheckedIOException  if the resource cannot be read
	 */
	private static Map<String, String> readValues()
	{
		Map<String, String> values = new HashMap<>();
		for (String line : read(VALUES).split("\n"))
		{
			if (line.isBlank() || line.startsWith("#"))
				continue;
			int separator = line.indexOf('=');
			if (separator <= 0)
				throw new IllegalStateException(VALUES + " holds a line that is not NAME=VALUE: " + line);
			values.put(line.substring(0, separator), line.substring(separator + 1));
		}
		return Map.copyOf(values);
	}

	/**
	 * Reads a text resource of this package.
	 *
	 * @param name the resource's name
	 * @return the resource's text
	 * @throws IllegalArgumentException if the resource does not exist
	 * @throws UncheckedIOException     if the resource cannot be read
	 */
	private static String read(String name)
	{
		try (InputStream in = LauncherTemplates.class.getResourceAsStream(name))
		{
			if (in == null)
				throw new IllegalArgumentException("No launcher resource named " + name);
			return new String(in.readAllBytes(), UTF_8);
		}
		catch (IOException e)
		{
			throw new UncheckedIOException(e);
		}
	}

	/**
	 * Returns a template with each token replaced by its value.
	 *
	 * @param name   the template's resource name
	 * @param values the value of each token, keyed by the token's name without its {@code @} characters
	 * @return the filled-in template
	 * @throws NullPointerException     if any argument is null
	 * @throws IllegalArgumentException if the template does not exist, or holds a token that {@code values} lacks
	 * @throws UncheckedIOException     if the template cannot be read
	 */
	static String fill(String name, Map<String, String> values)
	{
		requireThat(name, "name").isNotBlank();
		requireThat(values, "values").isNotNull();
		String template = read(name);
		Matcher matcher = TOKEN.matcher(template);
		StringBuilder result = new StringBuilder(template.length());
		int copied = 0;
		while (matcher.find())
		{
			String token = matcher.group();
			String value = values.get(token.substring(1, token.length() - 1));
			if (value == null)
			{
				throw new IllegalArgumentException("The template " + name + " holds the token " + token +
					", which has no value");
			}
			result.append(template, copied, matcher.start()).append(value);
			copied = matcher.end();
		}
		return result.append(template, copied, template.length()).toString();
	}
}
