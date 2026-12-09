package com.holdmyspot.cat.common.optimizer.store.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static org.testng.Assert.expectThrows;

import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.fakes.test.Yielding;
import com.holdmyspot.cat.common.optimizer.contract.AgentTier;
import com.holdmyspot.cat.common.optimizer.contract.ProblemTypeCases;
import com.holdmyspot.cat.common.optimizer.contract.RoleAgent;
import com.holdmyspot.cat.common.optimizer.contract.RoleAgentResolution;
import com.holdmyspot.cat.common.optimizer.contract.TierProblemType;
import com.holdmyspot.cat.common.optimizer.port.test.FakeRoleAgents;
import com.holdmyspot.cat.common.optimizer.store.BundledTierMapping;
import com.holdmyspot.cat.common.optimizer.store.BundledTierMappingGenerator;
import com.holdmyspot.cat.common.optimizer.store.BundledTierMappingJson;
import com.holdmyspot.cat.common.optimizer.store.TierMapping;
import com.holdmyspot.cat.common.optimizer.store.TierMappingDigests;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import org.testng.annotations.Test;
import tools.jackson.databind.json.JsonMapper;

/**
 * Tests the generator that turns the tiers that a live measurement stored locally into the tier mapping that CAT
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
	 * The generator gives each problem type the tier that was measured for it and records the digests that the build
	 * checks.
	 *
	 * @throws IOException if the test directory cannot be used
	 */
	@Test
	public void bundlesMeasuredTiers() throws IOException
	{
		// Requirement: R-E28
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			TierMapping local = new TierMapping(JSON, Yielding.fileReplacer(), cleanup.add(Files.createTempDirectory(
				"tiers")));
			Path folder = cleanup.add(Files.createTempDirectory("agents"));
			writeDefinitions(folder);
			FakeRoleAgents agents = agents();
			TierMappingFixture.seed(local, HARNESS, agents, TierProblemType.BLOCKING, AgentTier.MEDIUM);
			for (TierProblemType problemType : TierProblemType.values())
			{
				if (problemType != TierProblemType.BLOCKING)
					TierMappingFixture.seed(local, HARNESS, agents, problemType, AgentTier.LOW);
			}

			BundledTierMapping bundled = BundledTierMappingGenerator.generate(HARNESS, local, folder, "md");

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
	 * A problem type that has no stored entry is not guessed: the generator names it and writes nothing.
	 *
	 * @throws IOException if the test directory cannot be used
	 */
	@Test
	public void missingEntryIsNamed() throws IOException
	{
		// Requirement: R-E28
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			TierMapping local = new TierMapping(JSON, Yielding.fileReplacer(), cleanup.add(Files.createTempDirectory(
				"tiers")));
			Path folder = cleanup.add(Files.createTempDirectory("agents"));
			writeDefinitions(folder);
			FakeRoleAgents agents = agents();
			for (TierProblemType problemType : TierProblemType.values())
			{
				if (problemType != TierProblemType.ACTION_DECIDABLE_BY_TOOL)
					TierMappingFixture.seed(local, HARNESS, agents, problemType, AgentTier.LOW);
			}

			IOException thrown = expectThrows(IOException.class, () ->
				BundledTierMappingGenerator.generate(HARNESS, local, folder, "md"));

			requireThat(thrown.getMessage(), "message").contains("action_decidable_by_tool");
		}
	}

	/**
	 * An entry of another harness is not an entry of this one.
	 *
	 * @throws IOException if the test directory cannot be used
	 */
	@Test
	public void entryOfAnotherHarnessIsMissing() throws IOException
	{
		// Requirement: R-E28
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			TierMapping local = new TierMapping(JSON, Yielding.fileReplacer(), cleanup.add(Files.createTempDirectory(
				"tiers")));
			Path folder = cleanup.add(Files.createTempDirectory("agents"));
			writeDefinitions(folder);
			FakeRoleAgents agents = agents();
			for (TierProblemType problemType : TierProblemType.values())
				TierMappingFixture.seed(local, "codex", agents, problemType, AgentTier.LOW);

			IOException thrown = expectThrows(IOException.class, () ->
				BundledTierMappingGenerator.generate(HARNESS, local, folder, "md"));

			requireThat(thrown.getMessage(), "message").contains("response_depends_on_actions");
		}
	}

	/**
	 * A problem type where no tier answered every case correctly is not bundled, because the campaign must tell the user
	 * so and that notice needs the measurement.
	 *
	 * @throws IOException if the test directory cannot be used
	 */
	@Test
	public void noPassEntryIsRefused() throws IOException
	{
		// Requirement: R-E28
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			TierMapping local = new TierMapping(JSON, Yielding.fileReplacer(), cleanup.add(Files.createTempDirectory(
				"tiers")));
			Path folder = cleanup.add(Files.createTempDirectory("agents"));
			writeDefinitions(folder);
			FakeRoleAgents agents = agents();
			for (TierProblemType problemType : TierProblemType.values())
				TierMappingFixture.seed(local, HARNESS, agents, problemType, AgentTier.LOW);
			ProblemTypeCases cases = TierMappingFixture.cases(TierProblemType.BLOCKING, ProblemTypeCases.MINIMUM, "");
			local.writeCases(cases);
			local.writeEntry(TierMappingFixture.noPassEntry(HARNESS, cases, agents));

			IOException thrown = expectThrows(IOException.class, () ->
				BundledTierMappingGenerator.generate(HARNESS, local, folder, "md"));

			requireThat(thrown.getMessage(), "message").contains("blocking").contains("no tier");
		}
	}

	/**
	 * The generator writes the document that the loader reads back.
	 *
	 * @throws IOException if the test directory cannot be used
	 */
	@Test
	public void writtenFileIsReadBack() throws IOException
	{
		// Requirement: R-E28
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			TierMapping local = new TierMapping(JSON, Yielding.fileReplacer(), cleanup.add(Files.createTempDirectory(
				"tiers")));
			Path folder = cleanup.add(Files.createTempDirectory("agents"));
			writeDefinitions(folder);
			FakeRoleAgents agents = agents();
			TierMappingFixture.seed(local, HARNESS, agents);
			Path output = cleanup.add(Files.createTempDirectory("out")).resolve("claude.json");

			BundledTierMapping bundled = BundledTierMappingGenerator.generate(HARNESS, local, folder, "md");
			BundledTierMappingGenerator.write(JSON, bundled, output);

			requireThat(BundledTierMappingJson.read(JSON.readTree(Files.readString(output, StandardCharsets.UTF_8))),
				"readBack").isEqualTo(bundled);
		}
	}

	/**
	 * The command reads the local tier mapping, writes the bundled file and reports it.
	 *
	 * @throws IOException if the test directory cannot be used
	 */
	@Test
	public void commandWritesBundledFile() throws IOException
	{
		// Requirement: R-E28
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path directory = cleanup.add(Files.createTempDirectory("tiers"));
			TierMapping local = new TierMapping(JSON, Yielding.fileReplacer(), directory);
			Path folder = cleanup.add(Files.createTempDirectory("agents"));
			writeDefinitions(folder);
			TierMappingFixture.seed(local, HARNESS, agents());
			Path output = cleanup.add(Files.createTempDirectory("out")).resolve("claude.json");
			ByteArrayOutputStream bytes = new ByteArrayOutputStream();

			int status = BundledTierMappingGenerator.run(List.of(HARNESS, directory.toString(), folder.toString(), "md",
				output.toString()), new PrintStream(bytes, true, StandardCharsets.UTF_8));

			requireThat(status, "status").isEqualTo(0);
			requireThat(BundledTierMappingJson.read(JSON.readTree(Files.readString(output, StandardCharsets.UTF_8))).
				missing(), "missing").isEmpty();
			requireThat(bytes.toString(StandardCharsets.UTF_8), "report").contains(output.toString());
		}
	}

	/**
	 * The command writes nothing and exits with 1 when a problem type has no measured entry.
	 *
	 * @throws IOException if the test directory cannot be used
	 */
	@Test
	public void commandWritesNothingWithoutEntries() throws IOException
	{
		// Requirement: R-E28
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path directory = cleanup.add(Files.createTempDirectory("tiers"));
			Path folder = cleanup.add(Files.createTempDirectory("agents"));
			writeDefinitions(folder);
			Path output = cleanup.add(Files.createTempDirectory("out")).resolve("claude.json");
			ByteArrayOutputStream bytes = new ByteArrayOutputStream();

			int status = BundledTierMappingGenerator.run(List.of(HARNESS, directory.toString(), folder.toString(), "md",
				output.toString()), new PrintStream(bytes, true, StandardCharsets.UTF_8));

			requireThat(status, "status").isEqualTo(1);
			requireThat(Files.exists(output), "exists").isFalse();
			requireThat(bytes.toString(StandardCharsets.UTF_8), "report").contains("blocking");
		}
	}

	/**
	 * The command refuses the wrong number of arguments and prints how to call it.
	 */
	@Test
	public void commandRefusesWrongArguments()
	{
		// Requirement: R-E28
		ByteArrayOutputStream bytes = new ByteArrayOutputStream();

		int status = BundledTierMappingGenerator.run(List.of(HARNESS), new PrintStream(bytes, true,
			StandardCharsets.UTF_8));

		requireThat(status, "status").isEqualTo(2);
		requireThat(bytes.toString(StandardCharsets.UTF_8), "usage").contains("Usage");
	}
}
