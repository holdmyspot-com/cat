package com.holdmyspot.cat.common.optimizer.store.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.optimizer.contract.AgentTier;
import com.holdmyspot.cat.common.optimizer.contract.RoleAgent;
import com.holdmyspot.cat.common.optimizer.contract.TierProblemType;
import com.holdmyspot.cat.common.optimizer.inventory.Sha256;
import com.holdmyspot.cat.common.optimizer.store.BundledTierMapping;
import com.holdmyspot.cat.common.optimizer.store.TierMappingDigests;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.testng.annotations.Test;

/**
 * Tests the digests that tell whether a bundled tier mapping still describes the agents and the prompts of a harness.
 */
public final class TierMappingDigestsTest
{
	private static final String HARNESS = "claude";

	/**
	 * Creates the test.
	 */
	public TierMappingDigestsTest()
	{
	}

	/**
	 * Writes the definition of every tier of every agent that has tiers.
	 *
	 * @param folder the agents folder
	 * @throws IOException if a file cannot be written
	 */
	private static void writeDefinitions(Path folder) throws IOException
	{
		for (RoleAgent role : RoleAgent.values())
		{
			if (role.defaultTier().isEmpty())
				continue;
			for (AgentTier tier : AgentTier.values())
			{
				Files.writeString(folder.resolve(role.agentName(tier) + ".md"), "model of " + role.agentName(tier) + "\n",
					StandardCharsets.UTF_8);
			}
		}
	}

	/**
	 * Builds a bundled mapping that was generated from the definitions in a folder and the shipped prompts.
	 *
	 * @param folder the agents folder
	 * @return the mapping
	 * @throws IOException if a definition cannot be read
	 */
	private static BundledTierMapping generatedFrom(Path folder) throws IOException
	{
		Map<TierProblemType, AgentTier> tiers = new EnumMap<>(TierProblemType.class);
		for (TierProblemType problemType : TierProblemType.values())
			tiers.put(problemType, AgentTier.LOW);
		return new BundledTierMapping(HARNESS, tiers, TierMappingDigests.definitionDigests(folder, "md"),
			TierMappingDigests.promptDigests());
	}

	/**
	 * Every agent that has tiers has a digest of its definition for each tier and one digest of its prompt.
	 *
	 * @throws IOException if the test directory cannot be used
	 */
	@Test
	public void digestsCoverEveryAgentWithTiers() throws IOException
	{
		// Requirement: R-E28
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path folder = cleanup.add(Files.createTempDirectory("agents"));
			writeDefinitions(folder);

			requireThat(TierMappingDigests.definitionDigests(folder, "md").keySet(), "definitions").
				isEqualTo(Set.of("assertion-linter-low", "assertion-linter-medium", "assertion-linter-high",
					"trial-failure-classifier-low", "trial-failure-classifier-medium",
					"trial-failure-classifier-high"));
			requireThat(TierMappingDigests.promptDigests().keySet(), "prompts").
				isEqualTo(Set.of(RoleAgent.ASSERTION_LINTER, RoleAgent.TRIAL_FAILURE_CLASSIFIER));
			Sha256 linter = TierMappingDigests.promptDigests().get(RoleAgent.ASSERTION_LINTER);
			Sha256 classifier = TierMappingDigests.promptDigests().get(RoleAgent.TRIAL_FAILURE_CLASSIFIER);
			requireThat(linter, "linter").isNotEqualTo(classifier);
		}
	}

	/**
	 * A definition that is missing from the folder is reported with the agent's name, not skipped.
	 *
	 * @throws IOException if the test directory cannot be used
	 */
	@Test
	public void missingDefinitionIsReported() throws IOException
	{
		// Requirement: R-E28
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path folder = cleanup.add(Files.createTempDirectory("agents"));
			writeDefinitions(folder);
			Files.delete(folder.resolve("trial-failure-classifier-high.md"));

			try
			{
				TierMappingDigests.definitionDigests(folder, "md");
				throw new AssertionError("expected an IOException");
			}
			catch (IOException e)
			{
				requireThat(e.getMessage(), "message").contains("trial-failure-classifier-high");
			}
		}
	}

	/**
	 * A bundled mapping that was generated from the current definitions and prompts is not stale.
	 *
	 * @throws IOException if the test directory cannot be used
	 */
	@Test
	public void currentMappingIsNotStale() throws IOException
	{
		// Requirement: R-E28
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path folder = cleanup.add(Files.createTempDirectory("agents"));
			writeDefinitions(folder);

			requireThat(TierMappingDigests.staleness(generatedFrom(folder), folder, "md"), "staleness").isEmpty();
		}
	}

	/**
	 * A mapping that lists no entry is never stale, because a campaign measures every problem type that it lists no
	 * entry for.
	 *
	 * @throws IOException if the test directory cannot be used
	 */
	@Test
	public void emptyMappingIsNotStale() throws IOException
	{
		// Requirement: R-E28
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path folder = cleanup.add(Files.createTempDirectory("agents"));
			writeDefinitions(folder);
			Files.writeString(folder.resolve("assertion-linter-low.md"), "changed", StandardCharsets.UTF_8);

			requireThat(TierMappingDigests.staleness(BundledTierMapping.empty(HARNESS), folder, "md"), "staleness").
				isEmpty();
		}
	}

	/**
	 * Changing the binding of one tier of an agent after the mapping was generated makes the mapping stale and names
	 * that agent.
	 *
	 * @throws IOException if the test directory cannot be used
	 */
	@Test
	public void changedDefinitionMakesMappingStale() throws IOException
	{
		// Requirement: R-E28
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path folder = cleanup.add(Files.createTempDirectory("agents"));
			writeDefinitions(folder);
			BundledTierMapping bundled = generatedFrom(folder);
			Files.writeString(folder.resolve("assertion-linter-medium.md"), "another model\n", StandardCharsets.UTF_8);

			List<String> stale = TierMappingDigests.staleness(bundled, folder, "md");

			requireThat(stale.size(), "count").isEqualTo(1);
			requireThat(stale.getFirst(), "message").contains("assertion-linter-medium");
		}
	}

	/**
	 * A definition that was deleted after the mapping was generated makes the mapping stale.
	 *
	 * @throws IOException if the test directory cannot be used
	 */
	@Test
	public void deletedDefinitionMakesMappingStale() throws IOException
	{
		// Requirement: R-E28
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path folder = cleanup.add(Files.createTempDirectory("agents"));
			writeDefinitions(folder);
			BundledTierMapping bundled = generatedFrom(folder);
			Files.delete(folder.resolve("trial-failure-classifier-low.md"));

			List<String> stale = TierMappingDigests.staleness(bundled, folder, "md");

			requireThat(stale.size(), "count").isEqualTo(1);
			requireThat(stale.getFirst(), "message").contains("trial-failure-classifier-low");
		}
	}

	/**
	 * A prompt whose digest differs from the one that the mapping was generated with makes the mapping stale and names
	 * the agent that the prompt belongs to.
	 *
	 * @throws IOException if the test directory cannot be used
	 */
	@Test
	public void changedPromptMakesMappingStale() throws IOException
	{
		// Requirement: R-E28
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path folder = cleanup.add(Files.createTempDirectory("agents"));
			writeDefinitions(folder);
			BundledTierMapping current = generatedFrom(folder);
			Map<RoleAgent, Sha256> prompts = new EnumMap<>(RoleAgent.class);
			prompts.putAll(current.prompts());
			prompts.put(RoleAgent.ASSERTION_LINTER, Sha256.of("an earlier prompt".getBytes(StandardCharsets.UTF_8)));
			BundledTierMapping bundled = new BundledTierMapping(HARNESS, current.tiers(), current.definitions(),
				prompts);

			List<String> stale = TierMappingDigests.staleness(bundled, folder, "md");

			requireThat(stale.size(), "count").isEqualTo(1);
			requireThat(stale.getFirst(), "message").contains("assertion_linter");
		}
	}
}
