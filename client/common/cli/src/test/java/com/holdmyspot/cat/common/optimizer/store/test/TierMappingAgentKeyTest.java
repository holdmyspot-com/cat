package com.holdmyspot.cat.common.optimizer.store.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static org.testng.Assert.expectThrows;

import com.holdmyspot.cat.common.fakes.test.Yielding;
import com.holdmyspot.cat.common.optimizer.contract.AgentTier;
import com.holdmyspot.cat.common.optimizer.contract.ProblemTypeCases;
import com.holdmyspot.cat.common.optimizer.contract.RoleAgentResolution;
import com.holdmyspot.cat.common.optimizer.contract.TierMappingEntry;
import com.holdmyspot.cat.common.optimizer.contract.TierProblemType;
import com.holdmyspot.cat.common.optimizer.port.test.FakeRoleAgents;
import com.holdmyspot.cat.common.optimizer.store.TierMapping;
import com.holdmyspot.cat.common.optimizer.store.TierMappingJson;
import com.holdmyspot.cat.common.TemporaryDirectories;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;
import org.testng.annotations.Test;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * Tests that a stored tier mapping entry and its problem type cases name the agent whose problem type they belong to,
 * so that the key of an entry is the agent and the problem type, and the harness.
 */
public final class TierMappingAgentKeyTest
{
	private static final JsonMapper JSON = JsonMapper.builder().build();
	private static final String HARNESS = "claude";

	/**
	 * Creates the test.
	 */
	public TierMappingAgentKeyTest()
	{
	}

	/**
	 * Builds an entry that passed at {@link AgentTier#MEDIUM}.
	 *
	 * @param problemType the problem type
	 * @return the entry
	 * @throws IOException if an agent cannot be resolved
	 */
	private static TierMappingEntry entry(TierProblemType problemType) throws IOException
	{
		FakeRoleAgents agents = new FakeRoleAgents();
		for (AgentTier tier : AgentTier.values())
		{
			agents.define(new RoleAgentResolution(problemType.role().agentName(tier), "model-" + tier.suffix(),
				"effort-" + tier.suffix()));
		}
		return TierMappingFixture.passedEntry(HARNESS, TierMappingFixture.cases(problemType, 6, ""), AgentTier.MEDIUM,
			agents);
	}

	/**
	 * A stored entry names the agent that decides its problem type, in snake_case.
	 *
	 * @throws IOException if the entry cannot be built
	 */
	@Test
	public void entryNamesItsAgent() throws IOException
	{
		// Requirement: R-E28
		ObjectNode linter = TierMappingJson.writeEntry(JSON, entry(TierProblemType.RESPONSE_DEPENDS_ON_ACTIONS));
		ObjectNode classifier = TierMappingJson.writeEntry(JSON, entry(TierProblemType.BLOCKING));

		requireThat(linter.path("agent").asString(), "linterAgent").isEqualTo("assertion_linter");
		requireThat(classifier.path("agent").asString(), "classifierAgent").isEqualTo("trial_failure_classifier");
	}

	/**
	 * The problem type cases of a problem type name the agent that decides it.
	 */
	@Test
	public void casesNameTheirAgent()
	{
		// Requirement: R-E28
		ProblemTypeCases cases = TierMappingFixture.cases(TierProblemType.SELF_RECOVERING, 6, "");

		ObjectNode document = TierMappingJson.writeCases(JSON, cases);

		requireThat(document.path("agent").asString(), "agent").isEqualTo("trial_failure_classifier");
		requireThat(TierMappingJson.readCases(document), "roundTrip").isEqualTo(cases);
	}

	/**
	 * A document whose agent is not the agent of its problem type is refused, because the same problem type label would
	 * otherwise read as an entry of another agent.
	 *
	 * @throws IOException if the entry cannot be built
	 */
	@Test
	public void entryOfAnotherAgentIsRefused() throws IOException
	{
		// Requirement: R-E28
		ObjectNode document = TierMappingJson.writeEntry(JSON, entry(TierProblemType.BLOCKING));
		document.put("agent", "assertion_linter");

		IllegalArgumentException thrown = expectThrows(IllegalArgumentException.class, () ->
			TierMappingJson.readEntry(document));

		requireThat(thrown.getMessage(), "message").contains("agent").contains("assertion_linter").
			contains("blocking");
	}

	/**
	 * An entry without an agent is refused: the agent is part of the key.
	 *
	 * @throws IOException if the entry cannot be built
	 */
	@Test
	public void entryWithoutAgentIsRefused() throws IOException
	{
		// Requirement: R-E28
		ObjectNode document = TierMappingJson.writeEntry(JSON, entry(TierProblemType.BLOCKING));
		document.remove("agent");

		expectThrows(IllegalArgumentException.class, () -> TierMappingJson.readEntry(document));
	}

	/**
	 * Problem type cases of another agent are refused.
	 */
	@Test
	public void casesOfAnotherAgentAreRefused()
	{
		// Requirement: R-E28
		ObjectNode document = TierMappingJson.writeCases(JSON, TierMappingFixture.cases(TierProblemType.BLOCKING, 6,
			""));
		document.put("agent", "assertion_linter");

		IllegalArgumentException thrown = expectThrows(IllegalArgumentException.class, () ->
			TierMappingJson.readCases(document));

		requireThat(thrown.getMessage(), "message").contains("agent").contains("assertion_linter").
			contains("blocking");
	}

	/**
	 * A stored entry sits in the folder of its agent, and a file that names another agent than its folder is refused when
	 * the mapping reads it.
	 *
	 * @throws IOException if the test directory cannot be used
	 */
	@Test
	public void entryIsKeyedByAgentFolder() throws IOException
	{
		// Requirement: R-E28
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path directory = cleanup.add(Files.createTempDirectory("tier-mapping"));
			TierMapping mapping = new TierMapping(JSON, Yielding.fileReplacer(), directory);
			TierMappingEntry entry = entry(TierProblemType.BLOCKING);

			mapping.writeEntry(entry);

			Path file = directory.resolve("trial_failure_classifier").resolve("blocking").resolve(HARNESS + ".json");
			requireThat(file, "file").isRegularFile();
			requireThat(mapping.readEntry(TierProblemType.BLOCKING, HARNESS), "read").isEqualTo(Optional.of(entry));
		}
	}
}
