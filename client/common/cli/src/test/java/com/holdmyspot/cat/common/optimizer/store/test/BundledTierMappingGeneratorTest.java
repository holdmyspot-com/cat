package com.holdmyspot.cat.common.optimizer.store.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static org.testng.Assert.expectThrows;

import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.optimizer.contract.AgentTier;
import com.holdmyspot.cat.common.optimizer.contract.ProblemTypeCases;
import com.holdmyspot.cat.common.optimizer.contract.RoleAgent;
import com.holdmyspot.cat.common.optimizer.contract.RoleAgentResolution;
import com.holdmyspot.cat.common.optimizer.contract.TierMappingEntry;
import com.holdmyspot.cat.common.optimizer.contract.TierProblemType;
import com.holdmyspot.cat.common.optimizer.port.test.FakeRoleAgents;
import com.holdmyspot.cat.common.optimizer.store.BundledTierMapping;
import com.holdmyspot.cat.common.optimizer.store.BundledTierMappingGenerator;
import com.holdmyspot.cat.common.optimizer.store.BundledTierMappingJson;
import com.holdmyspot.cat.common.optimizer.store.TierMappingDigests;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.testng.annotations.Test;
import tools.jackson.databind.json.JsonMapper;

/**
 * Tests the generator that measures the tier of each problem type and turns the result into the tier mapping that CAT
 * bundles.
 */
public final class BundledTierMappingGeneratorTest
{
	private static final JsonMapper JSON = JsonMapper.builder().build();
	private static final String HARNESS = "claude";

	/**
	 * Creates the test.
	 */
	public BundledTierMappingGeneratorTest()
	{
	}

	/**
	 * Creates the agents of a harness, whose tiers resolve to distinct models.
	 *
	 * @return the agents
	 */
	private static FakeRoleAgents agents()
	{
		FakeRoleAgents agents = new FakeRoleAgents();
		for (RoleAgent role : RoleAgent.values())
		{
			if (role.defaultTier().isEmpty())
				continue;
			for (AgentTier tier : AgentTier.values())
				agents.define(new RoleAgentResolution(role.agentName(tier), "model-" + tier.suffix(), "effort"));
		}
		return agents;
	}

	/**
	 * Returns the cases that a problem type's measurement ran.
	 *
	 * @param problemType the problem type
	 * @return the cases
	 */
	private static ProblemTypeCases cases(TierProblemType problemType)
	{
		return TierMappingFixture.cases(problemType, ProblemTypeCases.MINIMUM, "");
	}

	/**
	 * Returns the entry of a problem type whose measurement passed at a tier.
	 *
	 * @param problemType the problem type
	 * @param tier        the tier that passed
	 * @param agents      resolves the model and effort of each tier
	 * @return the entry
	 * @throws IOException if an agent cannot be resolved
	 */
	private static TierMappingEntry passed(TierProblemType problemType, AgentTier tier, FakeRoleAgents agents)
		throws IOException
	{
		return TierMappingFixture.passedEntry(HARNESS, cases(problemType), tier, agents);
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
				Files.writeString(folder.resolve(role.agentName(tier) + ".md"), role.agentName(tier), StandardCharsets.UTF_8);
		}
	}

	/**
	 * The generator measures every problem type once, gives each the tier that was measured for it and records the
	 * digests that the build checks.
	 *
	 * @throws IOException          if the test directory cannot be used
	 * @throws InterruptedException if the generator is interrupted
	 */
	@Test
	public void bundlesMeasuredTiers() throws IOException, InterruptedException
	{
		// Requirement: R-E28
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path folder = cleanup.add(Files.createTempDirectory("agents"));
			writeDefinitions(folder);
			FakeRoleAgents agents = agents();
			List<TierProblemType> measured = new ArrayList<>();

			BundledTierMapping bundled = BundledTierMappingGenerator.generate(HARNESS, problemType ->
			{
				measured.add(problemType);
				AgentTier tier = AgentTier.LOW;
				if (problemType == TierProblemType.BLOCKING)
					tier = AgentTier.MEDIUM;
				return passed(problemType, tier, agents);
			}, folder, "md");

			requireThat(measured, "measured").isEqualTo(List.of(TierProblemType.values()));
			requireThat(bundled.missing(), "missing").isEmpty();
			requireThat(bundled.tier(TierProblemType.BLOCKING), "blocking").isEqualTo(Optional.of(AgentTier.MEDIUM));
			requireThat(bundled.tier(TierProblemType.SELF_RECOVERING), "selfRecovering").
				isEqualTo(Optional.of(AgentTier.LOW));
			requireThat(bundled.definitions(), "definitions").isEqualTo(TierMappingDigests.definitionDigests(folder, "md"));
			requireThat(bundled.prompts(), "prompts").isEqualTo(TierMappingDigests.promptDigests());
			requireThat(TierMappingDigests.staleness(bundled, folder, "md"), "staleness").isEmpty();
		}
	}

	/**
	 * A problem type where no tier answered every case correctly is not bundled and is not guessed: the generator
	 * measures every problem type, names each one that found no passing tier with each tier's count of correct answers,
	 * and writes no mapping.
	 *
	 * @throws IOException if the test directory cannot be used
	 */
	@Test
	public void noPassEntryIsRefusedAndNamed() throws IOException
	{
		// Requirement: R-E28
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path folder = cleanup.add(Files.createTempDirectory("agents"));
			writeDefinitions(folder);
			FakeRoleAgents agents = agents();
			List<TierProblemType> measured = new ArrayList<>();

			IOException thrown = expectThrows(IOException.class, () -> BundledTierMappingGenerator.generate(HARNESS,
				problemType ->
				{
					measured.add(problemType);
					if (problemType == TierProblemType.BLOCKING)
						return TierMappingFixture.noPassEntry(HARNESS, cases(problemType), agents);
					return passed(problemType, AgentTier.LOW, agents);
				}, folder, "md"));

			requireThat(measured, "measured").isEqualTo(List.of(TierProblemType.values()));
			requireThat(thrown.getMessage(), "message").contains("blocking").contains("No tier answered").
				contains("low ");
		}
	}

	/**
	 * A measurement that fails ends the generator with that failure, so that it writes no mapping.
	 *
	 * @throws IOException if the test directory cannot be used
	 */
	@Test
	public void failedMeasurementEndsTheGenerator() throws IOException
	{
		// Requirement: R-E28
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path folder = cleanup.add(Files.createTempDirectory("agents"));
			writeDefinitions(folder);

			IOException thrown = expectThrows(IOException.class, () -> BundledTierMappingGenerator.generate(HARNESS,
				problemType ->
				{
					throw new IOException("session did not complete");
				}, folder, "md"));

			requireThat(thrown.getMessage(), "message").isEqualTo("session did not complete");
		}
	}

	/**
	 * The generator writes the document that the loader reads back.
	 *
	 * @throws IOException          if the test directory cannot be used
	 * @throws InterruptedException if the generator is interrupted
	 */
	@Test
	public void writtenFileIsReadBack() throws IOException, InterruptedException
	{
		// Requirement: R-E28
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path folder = cleanup.add(Files.createTempDirectory("agents"));
			writeDefinitions(folder);
			FakeRoleAgents agents = agents();
			Path output = cleanup.add(Files.createTempDirectory("out")).resolve("claude.json");

			BundledTierMapping bundled = BundledTierMappingGenerator.generate(HARNESS, problemType ->
				passed(problemType, AgentTier.LOW, agents), folder, "md");
			BundledTierMappingGenerator.write(JSON, bundled, output);

			requireThat(BundledTierMappingJson.read(JSON.readTree(Files.readString(output, StandardCharsets.UTF_8))),
				"readBack").isEqualTo(bundled);
		}
	}
}
