package com.holdmyspot.cat.common.optimizer.store;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.optimizer.contract.AgentTier;
import com.holdmyspot.cat.common.optimizer.contract.RoleAgent;
import com.holdmyspot.cat.common.optimizer.contract.TierProblemType;
import com.holdmyspot.cat.common.optimizer.inventory.Sha256;
import com.holdmyspot.cat.common.optimizer.report.EnumNames;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * Computes the digests that a bundled tier mapping records, and compares them with the agents and prompts that a build
 * ships, so that the build fails when an agent changes after its tiers were generated.
 * <p>
 * An agent's tier depends on the model and effort that each tier of the agent binds, which only the agent definitions
 * of the shipped plugin decide, and on the prompt that the agent answers. The digest of a definition covers the
 * definition's file. The digest of a prompt covers the prompt, its output schema, the input names of its problem type
 * cases and the description of each of its problem types.
 * <p>
 * <b>Thread Safety:</b> This class is thread-safe.
 */
public final class TierMappingDigests
{
	private static final String OPTIMIZER = "/optimizer/";
	private static final String PROBLEM_TYPES = OPTIMIZER + "tier-mapping/problem-types/";

	/**
	 * Prevents instantiation.
	 */
	private TierMappingDigests()
	{
	}

	/**
	 * Returns the digest of the definition of every tier of every agent that has tiers.
	 *
	 * @param folder    the plugin's agents folder
	 * @param extension the extension of the harness's agent definitions, without the dot
	 * @return the digests, by agent name
	 * @throws NullPointerException if any argument is null
	 * @throws IOException          if a definition is missing or cannot be read
	 */
	public static Map<String, Sha256> definitionDigests(Path folder, String extension) throws IOException
	{
		requireThat(folder, "folder").isNotNull();
		requireThat(extension, "extension").isNotBlank();
		Map<String, Sha256> digests = new TreeMap<>();
		for (RoleAgent role : RoleAgent.values())
		{
			if (role.defaultTier().isEmpty())
				continue;
			for (AgentTier tier : AgentTier.values())
			{
				String name = role.agentName(tier);
				Path file = folder.resolve(name + "." + extension);
				if (!Files.isRegularFile(file))
					throw new IOException("The definition of the agent " + name + " is missing: " + file);
				digests.put(name, Sha256.of(Files.readAllBytes(file)));
			}
		}
		return digests;
	}

	/**
	 * Returns the digest of the prompt of every agent that has tiers.
	 *
	 * @return the digests
	 * @throws IOException if a resource of a prompt is missing or cannot be read
	 */
	public static Map<RoleAgent, Sha256> promptDigests() throws IOException
	{
		Map<RoleAgent, Sha256> digests = new EnumMap<>(RoleAgent.class);
		for (RoleAgent role : RoleAgent.values())
		{
			if (role.defaultTier().isPresent())
				digests.put(role, promptDigest(role));
		}
		return digests;
	}

	/**
	 * Lists why a bundled tier mapping no longer describes the agents that a build ships.
	 *
	 * @param bundled   the bundled mapping
	 * @param folder    the plugin's agents folder
	 * @param extension the extension of the harness's agent definitions, without the dot
	 * @return a message for each definition or prompt whose digest differs from the one that the mapping recorded, which
	 *         is empty if the mapping lists no entry or is current
	 * @throws NullPointerException if any argument is null
	 * @throws IOException          if a prompt cannot be read
	 */
	public static List<String> staleness(BundledTierMapping bundled, Path folder, String extension)
		throws IOException
	{
		requireThat(bundled, "bundled").isNotNull();
		requireThat(folder, "folder").isNotNull();
		requireThat(extension, "extension").isNotBlank();
		List<String> stale = new ArrayList<>();
		if (bundled.isEmpty())
			return stale;
		String advice = " Generate the bundled tier mapping of " + bundled.harness() + " again.";
		for (Map.Entry<String, Sha256> recorded : bundled.definitions().entrySet())
		{
			Path file = folder.resolve(recorded.getKey() + "." + extension);
			if (!Files.isRegularFile(file))
			{
				stale.add("The definition of the agent " + recorded.getKey() + " is missing, but the bundled tiers were " +
					"measured with it." + advice);
			}
			else if (!Sha256.of(Files.readAllBytes(file)).equals(recorded.getValue()))
			{
				stale.add("The definition of the agent " + recorded.getKey() + " changed after the bundled tiers were " +
					"measured." + advice);
			}
		}
		for (Map.Entry<RoleAgent, Sha256> recorded : bundled.prompts().entrySet())
		{
			if (!promptDigest(recorded.getKey()).equals(recorded.getValue()))
			{
				stale.add("The prompt of the agent " + EnumNames.lowerCase(recorded.getKey()) +
					" changed after the bundled tiers were measured." + advice);
			}
		}
		return stale;
	}

	/**
	 * Returns the digest of an agent's prompt.
	 *
	 * @param role the agent
	 * @return the digest
	 * @throws IOException if a resource is missing or cannot be read
	 */
	private static Sha256 promptDigest(RoleAgent role) throws IOException
	{
		List<String> resources = new ArrayList<>();
		switch (role)
		{
			case ASSERTION_LINTER ->
			{
				resources.add(OPTIMIZER + "assertions/assertion-lint.md");
				resources.add(OPTIMIZER + "assertions/assertion-lint.schema.json");
				resources.add(OPTIMIZER + "tier-mapping/inputs/assertion-linter.txt");
			}
			case TRIAL_FAILURE_CLASSIFIER ->
			{
				resources.add(OPTIMIZER + "trial-failure-classifier/trial-failure-classifier.md");
				resources.add(OPTIMIZER + "trial-failure-classifier/trial-failure-class.schema.json");
				resources.add(OPTIMIZER + "tier-mapping/inputs/trial-failure-classifier.txt");
			}
			default -> throw new IllegalArgumentException(EnumNames.lowerCase(role) + " has no tiers");
		}
		for (TierProblemType problemType : TierProblemType.of(role))
			resources.add(PROBLEM_TYPES + problemType.label() + ".txt");
		ByteArrayOutputStream bytes = new ByteArrayOutputStream();
		for (String resource : resources)
		{
			byte[] content = read(resource);
			bytes.writeBytes((resource + "\n" + content.length + "\n").getBytes(StandardCharsets.UTF_8));
			bytes.writeBytes(content);
		}
		return Sha256.of(bytes.toByteArray());
	}

	/**
	 * Reads a resource of this module.
	 *
	 * @param resource the resource's absolute name
	 * @return the resource's bytes
	 * @throws IOException if the resource is missing or cannot be read
	 */
	private static byte[] read(String resource) throws IOException
	{
		try (InputStream stream = TierMappingDigests.class.getResourceAsStream(resource))
		{
			if (stream == null)
				throw new IOException("The resource " + resource + " is missing");
			return stream.readAllBytes();
		}
	}
}
