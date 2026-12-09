package com.holdmyspot.cat.common.optimizer.store;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.FileReplacer;
import com.holdmyspot.cat.common.Platform;
import com.holdmyspot.cat.common.optimizer.contract.AgentTier;
import com.holdmyspot.cat.common.optimizer.contract.TierMappingEntry;
import com.holdmyspot.cat.common.optimizer.contract.TierProblemType;

import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import tools.jackson.databind.json.JsonMapper;

/**
 * Turns the tiers that a live measurement stored locally into the tier mapping that CAT bundles for a harness.
 * <p>
 * The generator measures nothing and invents no value. It reads the entries that campaigns measured on a login and
 * stored in the local tier mapping, and refuses to bundle a problem type that has no entry or whose entry found no
 * passing tier. The release step runs it after the measurement, once for each harness.
 * <p>
 * <b>Thread Safety:</b> This class is thread-safe.
 */
public final class BundledTierMappingGenerator
{
	private static final String USAGE = "Usage: BundledTierMappingGenerator <harness> <tier mapping directory> " +
		"<agents folder> <definition extension> <output file>";

	/**
	 * Prevents instantiation.
	 */
	private BundledTierMappingGenerator()
	{
	}

	/**
	 * Builds the bundled mapping of a harness from the entries that were measured for it.
	 *
	 * @param harness      the harness's command name
	 * @param local        the local tier mapping that holds the measured entries
	 * @param agentsFolder the plugin's agents folder, whose definitions the entries were measured with
	 * @param extension    the extension of the harness's agent definitions, without the dot
	 * @return the mapping
	 * @throws NullPointerException if any argument is null
	 * @throws IOException          if a problem type has no entry for the harness or no tier of its entry passed, or a
	 *                              definition or an entry cannot be read
	 */
	public static BundledTierMapping generate(String harness, TierMapping local, Path agentsFolder, String extension)
		throws IOException
	{
		requireThat(harness, "harness").isNotBlank();
		requireThat(local, "local").isNotNull();
		requireThat(agentsFolder, "agentsFolder").isNotNull();
		requireThat(extension, "extension").isNotBlank();
		Map<TierProblemType, AgentTier> tiers = new EnumMap<>(TierProblemType.class);
		List<String> missing = new ArrayList<>();
		List<String> failed = new ArrayList<>();
		for (TierProblemType problemType : TierProblemType.values())
		{
			Optional<TierMappingEntry> entry = local.readEntry(problemType, harness);
			if (entry.isEmpty())
				missing.add(problemType.label());
			else if (!entry.get().passed())
				failed.add(problemType.label());
			else
				tiers.put(problemType, entry.get().tier());
		}
		if (!missing.isEmpty() || !failed.isEmpty())
		{
			List<String> message = new ArrayList<>();
			message.add("The tier mapping of " + harness + " cannot be bundled.");
			if (!missing.isEmpty())
				message.add("No measured entry: " + String.join(", ", missing) + ".");
			if (!failed.isEmpty())
			{
				message.add("Found no tier that answered every problem type case correctly: " +
					String.join(", ", failed) + ".");
			}
			throw new IOException(String.join(" ", message));
		}
		return new BundledTierMapping(harness, tiers, TierMappingDigests.definitionDigests(agentsFolder, extension),
			TierMappingDigests.promptDigests());
	}

	/**
	 * Writes a bundled mapping.
	 *
	 * @param json    the JSON mapper
	 * @param mapping the mapping
	 * @param output  the file to write, which is replaced if it exists
	 * @throws NullPointerException if any argument is null
	 * @throws IOException          if the file cannot be written
	 */
	public static void write(JsonMapper json, BundledTierMapping mapping, Path output) throws IOException
	{
		requireThat(json, "json").isNotNull();
		requireThat(mapping, "mapping").isNotNull();
		requireThat(output, "output").isNotNull();
		String text = json.writerWithDefaultPrettyPrinter().writeValueAsString(BundledTierMappingJson.write(json,
			mapping));
		Files.writeString(output, text + "\n", StandardCharsets.UTF_8);
	}

	/**
	 * Generates the bundled mapping of a harness from the entries that campaigns measured on a login.
	 *
	 * @param args the harness's command name, the local tier mapping directory, the plugin's agents folder, the
	 *             extension of the agent definitions and the file to write
	 * @param out  receives the result
	 * @return 0 if the file was written, 1 if the mapping cannot be bundled, 2 for invalid arguments
	 * @throws NullPointerException if any argument is null
	 */
	public static int run(List<String> args, PrintStream out)
	{
		requireThat(args, "args").isNotNull();
		requireThat(out, "out").isNotNull();
		if (args.size() != 5)
		{
			out.println(USAGE);
			return 2;
		}
		JsonMapper json = JsonMapper.builder().build();
		try
		{
			// The generator only reads the local tier mapping, so the replacer is never used
			TierMapping local = new TierMapping(json, FileReplacer.withoutForcing(Platform.current(), Thread::yield,
				Clock.systemUTC()), Path.of(args.get(1)));
			BundledTierMapping mapping = generate(args.get(0), local, Path.of(args.get(2)), args.get(3));
			write(json, mapping, Path.of(args.get(4)));
			out.println("Wrote " + args.get(4) + " with " + mapping.tiers().size() + " entries.");
			return 0;
		}
		catch (IOException e)
		{
			out.println(e.getMessage());
			return 1;
		}
	}

	/**
	 * Runs the generator.
	 *
	 * @param args see {@link #run(List, PrintStream)}
	 */
	public static void main(String[] args)
	{
		System.exit(run(List.of(args), System.out));
	}
}
