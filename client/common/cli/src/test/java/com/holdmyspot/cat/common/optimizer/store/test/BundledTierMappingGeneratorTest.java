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
import com.holdmyspot.cat.common.optimizer.store.ResolvedModel;
import com.holdmyspot.cat.common.optimizer.store.TierMappingDigests;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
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
	 * The mapping records the model and the effort that the harness reported for the tier that each problem type
	 * passed at, once for each tier agent, so that a later session on another model can be noticed.
	 *
	 * @throws IOException          if the test directory cannot be used
	 * @throws InterruptedException if the generator is interrupted
	 */
	@Test
	public void bundleRecordsTheObservedModels() throws IOException, InterruptedException
	{
		// Requirement: R-I197
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path folder = cleanup.add(Files.createTempDirectory("agents"));
			writeDefinitions(folder);
			FakeRoleAgents agents = agents();

			BundledTierMapping bundled = BundledTierMappingGenerator.generate(HARNESS, problemType ->
			{
				AgentTier tier = AgentTier.LOW;
				if (problemType == TierProblemType.BLOCKING)
					tier = AgentTier.MEDIUM;
				String model = "concrete-" + problemType.role().agentName(tier);
				return TierMappingFixture.observedEntry(HARNESS, cases(problemType), tier, agents, model, "high");
			}, folder, "md");

			requireThat(bundled.resolved(RoleAgent.ASSERTION_LINTER, AgentTier.LOW), "linterLow").
				isEqualTo(Optional.of(new ResolvedModel("concrete-assertion-linter-low", "high")));
			requireThat(bundled.resolved(RoleAgent.TRIAL_FAILURE_CLASSIFIER, AgentTier.LOW), "classifierLow").
				isEqualTo(Optional.of(new ResolvedModel("concrete-trial-failure-classifier-low", "high")));
			requireThat(bundled.resolved(RoleAgent.TRIAL_FAILURE_CLASSIFIER, AgentTier.MEDIUM), "classifierMedium").
				isEqualTo(Optional.of(new ResolvedModel("concrete-trial-failure-classifier-medium", "high")));
			requireThat(bundled.resolved(RoleAgent.ASSERTION_LINTER, AgentTier.HIGH), "unused").
				isEqualTo(Optional.empty());
			requireThat(bundled.models().keySet(), "recordedAgents").isEqualTo(Set.of("assertion-linter-low",
				"trial-failure-classifier-low", "trial-failure-classifier-medium"));
			requireThat(TierMappingDigests.staleness(bundled, folder, "md"), "staleness").isEmpty();
		}
	}

	/**
	 * A tier whose sessions the harness reported no model for has no recorded model, and the mapping is still bundled.
	 *
	 * @throws IOException          if the test directory cannot be used
	 * @throws InterruptedException if the generator is interrupted
	 */
	@Test
	public void unobservedTierIsLeftUnrecorded() throws IOException, InterruptedException
	{
		// Requirement: R-I197
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path folder = cleanup.add(Files.createTempDirectory("agents"));
			writeDefinitions(folder);
			FakeRoleAgents agents = agents();

			BundledTierMapping bundled = BundledTierMappingGenerator.generate(HARNESS, problemType ->
				passed(problemType, AgentTier.LOW, agents), folder, "md");

			requireThat(bundled.missing(), "missing").isEmpty();
			requireThat(bundled.models(), "models").isEmpty();
		}
	}

	/**
	 * Two problem types of one agent whose tier's sessions ran on different models cannot both describe the tier, so the
	 * generator writes no mapping and names the agent and both models.
	 *
	 * @throws IOException if the test directory cannot be used
	 */
	@Test
	public void disagreeingModelsRefuseTheBundle() throws IOException
	{
		// Requirement: R-I197
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path folder = cleanup.add(Files.createTempDirectory("agents"));
			writeDefinitions(folder);
			FakeRoleAgents agents = agents();

			IOException thrown = expectThrows(IOException.class, () -> BundledTierMappingGenerator.generate(HARNESS,
				problemType ->
				{
					String model = "concrete-a";
					if (problemType == TierProblemType.ACTION_DECIDABLE_BY_TOOL)
						model = "concrete-b";
					return TierMappingFixture.observedEntry(HARNESS, cases(problemType), AgentTier.LOW, agents, model,
						null);
				}, folder, "md"));

			requireThat(thrown.getMessage(), "message").contains("assertion-linter-low").contains("concrete-a").
				contains("concrete-b");
		}
	}

	/**
	 * A problem type that is kept from an earlier measurement was not observed, so the agent that only kept problem types
	 * use has no recorded model, while an agent that a measured problem type used keeps its model.
	 *
	 * @throws IOException          if the test directory cannot be used
	 * @throws InterruptedException if the generator is interrupted
	 */
	@Test
	public void keptProblemTypesRecordNoModel() throws IOException, InterruptedException
	{
		// Requirement: R-I197
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path folder = cleanup.add(Files.createTempDirectory("agents"));
			writeDefinitions(folder);
			FakeRoleAgents agents = agents();
			Map<TierProblemType, AgentTier> kept = new EnumMap<>(TierProblemType.class);
			for (TierProblemType problemType : TierProblemType.of(RoleAgent.TRIAL_FAILURE_CLASSIFIER))
				kept.put(problemType, AgentTier.LOW);

			BundledTierMapping bundled = BundledTierMappingGenerator.generate(HARNESS, kept, problemType ->
				TierMappingFixture.observedEntry(HARNESS, cases(problemType), AgentTier.LOW, agents, "concrete", null),
				folder, "md");

			requireThat(bundled.models().keySet(), "recordedAgents").isEqualTo(Set.of("assertion-linter-low"));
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
