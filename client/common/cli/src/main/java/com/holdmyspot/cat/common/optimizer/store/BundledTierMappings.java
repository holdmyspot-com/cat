package com.holdmyspot.cat.common.optimizer.store;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import java.io.IOException;
import java.io.InputStream;
import java.util.regex.Pattern;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Loads the tier mapping that CAT bundles for a harness.
 * <p>
 * <b>Thread Safety:</b> This class is thread-safe.
 */
public final class BundledTierMappings
{
	private static final Pattern HARNESS = Pattern.compile("[a-z][a-z0-9-]*");

	/**
	 * Prevents instantiation.
	 */
	private BundledTierMappings()
	{
	}

	/**
	 * Loads the tier mapping that the plugin ships for a harness.
	 *
	 * @param json    the JSON mapper
	 * @param harness the harness's command name
	 * @return the mapping, which lists no entry until the release step has measured the harness's tiers
	 * @throws NullPointerException     if any argument is null
	 * @throws IllegalArgumentException if {@code harness} is not a lower-case command name
	 * @throws IOException              if the plugin ships no mapping for the harness, or the shipped file is malformed
	 *                                  or names another harness
	 */
	public static BundledTierMapping load(JsonMapper json, String harness) throws IOException
	{
		requireThat(json, "json").isNotNull();
		requireThat(harness, "harness").isNotNull();
		if (!HARNESS.matcher(harness).matches())
			throw new IllegalArgumentException("harness: '" + harness + "' is not a harness's command name");
		String resource = "/optimizer/tier-mapping/bundled/" + harness + ".json";
		try (InputStream stream = BundledTierMappings.class.getResourceAsStream(resource))
		{
			if (stream == null)
				throw new IOException("The plugin ships no tier mapping for the harness " + harness + ": " + resource);
			JsonNode root = json.readTree(stream);
			BundledTierMapping mapping = BundledTierMappingJson.read(root);
			if (!mapping.harness().equals(harness))
			{
				throw new IOException(resource + " is the tier mapping of " + mapping.harness() + ", not of " + harness);
			}
			return mapping;
		}
		catch (IllegalArgumentException e)
		{
			throw new IOException(resource + " is malformed: " + e.getMessage(), e);
		}
	}
}
