package com.holdmyspot.cat.distribution.bundle;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static java.nio.charset.StandardCharsets.UTF_8;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Reads the templates of the launchers that the build generates and fills in their tokens.
 * <p>
 * Each template is a resource of this package named {@code launcher.sh.template}, {@code launcher.cmd.template},
 * {@code installer.sh.template} or {@code installer.ps1.template}. A token is a name in capital letters and underscores
 * between two {@code @} characters. The templates are plain text files, so that the Bats tests can generate the same
 * launchers from them without building this module.
 */
final class LauncherTemplates
{
	/**
	 * A token that a template leaves for its caller to fill in.
	 */
	private static final Pattern TOKEN = Pattern.compile("@[A-Z_]+@");

	/**
	 * Prevents instantiation.
	 */
	private LauncherTemplates()
	{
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
		String template;
		try (InputStream in = LauncherTemplates.class.getResourceAsStream(name))
		{
			if (in == null)
				throw new IllegalArgumentException("No launcher template named " + name);
			template = new String(in.readAllBytes(), UTF_8);
		}
		catch (IOException e)
		{
			throw new UncheckedIOException(e);
		}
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
