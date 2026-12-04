package com.holdmyspot.cat.codex.runner;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.BoundedInput;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map.Entry;
import java.util.StringJoiner;
import java.util.regex.Pattern;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.dataformat.toml.TomlMapper;

/**
 * Turns the configuration that a session needs into command-line overrides, for a session that runs in a harness home
 * of the caller's choice. The runner writes nothing into that folder, so it cannot give the session's Codex a
 * {@code config.toml} there; Codex takes each {@code -c key=value} option over the files that it reads.
 * <p>
 * <b>Thread Safety:</b> This class is thread-safe.
 */
public final class CodexConfigurationOverrides
{
	/**
	 * The most bytes of a configuration that is converted.
	 */
	private static final int MAXIMUM_CONFIGURATION_BYTES = 4_194_304;
	/**
	 * The key of a top-level setting. Codex splits an override's key at each dot, so a key that holds one, or any other
	 * character that TOML quotes, cannot name a setting.
	 */
	private static final Pattern BARE_KEY = Pattern.compile("[A-Za-z0-9_-]+");

	/**
	 * Prevents instantiation.
	 */
	private CodexConfigurationOverrides()
	{
	}

	/**
	 * Returns the {@code -c} options that give a Codex process the settings of a configuration, one option for each
	 * top-level setting. A table becomes an inline table, so that Codex merges it into the table of the same name that
	 * its own files hold, key by key, as it merges a table of its configuration layers.
	 *
	 * @param configuration the configuration file to convert
	 * @return the options, each name followed by its value
	 * @throws NullPointerException if {@code configuration} is null
	 * @throws IOException          if the file cannot be read or parsed, or a top-level key is not a bare TOML key
	 */
	public static List<String> of(Path configuration) throws IOException
	{
		requireThat(configuration, "configuration").isNotNull();
		return of(BoundedInput.readUtf8(configuration, MAXIMUM_CONFIGURATION_BYTES, "Codex configuration"));
	}

	/**
	 * Returns the {@code -c} options that give a Codex process the settings of a configuration, as
	 * {@link #of(Path)} does.
	 *
	 * @param configuration the TOML text of the configuration
	 * @return the options, each name followed by its value
	 * @throws NullPointerException if {@code configuration} is null
	 * @throws IOException          if the text cannot be parsed or a top-level key is not a bare TOML key
	 */
	public static List<String> of(String configuration) throws IOException
	{
		requireThat(configuration, "configuration").isNotNull();
		JsonNode tree;
		try
		{
			tree = TomlMapper.builder().build().readTree(configuration);
		}
		catch (JacksonException e)
		{
			throw new IOException("The session's configuration cannot be parsed: " + e.getOriginalMessage(), e);
		}
		List<String> options = new ArrayList<>();
		for (Entry<String, JsonNode> setting : tree.properties())
		{
			String key = setting.getKey();
			if (!BARE_KEY.matcher(key).matches())
			{
				throw new IOException("The session's configuration has the setting \"" + key + "\", whose name Codex " +
					"cannot take on its command line");
			}
			options.add("-c");
			options.add(key + "=" + value(setting.getValue()));
		}
		return List.copyOf(options);
	}

	/**
	 * Spells a value as TOML.
	 *
	 * @param node the value
	 * @return the TOML text
	 */
	private static String value(JsonNode node)
	{
		if (node.isObject())
		{
			if (node.isEmpty())
				return "{}";
			StringJoiner table = new StringJoiner(", ", "{ ", " }");
			for (Entry<String, JsonNode> entry : node.properties())
				table.add(quoted(entry.getKey()) + " = " + value(entry.getValue()));
			return table.toString();
		}
		if (node.isArray())
		{
			StringJoiner array = new StringJoiner(", ", "[", "]");
			for (JsonNode element : node)
				array.add(value(element));
			return array.toString();
		}
		if (node.isString())
			return quoted(node.asString());
		return node.asString();
	}

	/**
	 * Spells text as a TOML basic string.
	 *
	 * @param text the text
	 * @return the string, with its quotes
	 */
	private static String quoted(String text)
	{
		return '"' + TomlStrings.escape(text) + '"';
	}
}
