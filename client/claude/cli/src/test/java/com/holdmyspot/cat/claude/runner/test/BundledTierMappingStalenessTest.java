package com.holdmyspot.cat.claude.runner.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.optimizer.contract.RoleAgent;
import com.holdmyspot.cat.common.optimizer.store.BundledTierMapping;
import com.holdmyspot.cat.common.optimizer.store.BundledTierMappings;
import com.holdmyspot.cat.common.optimizer.store.TierMappingDigests;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Set;
import org.testng.annotations.Test;
import tools.jackson.databind.json.JsonMapper;

/**
 * Tests that the tier mapping that CAT bundles for the Claude harness still describes the agents that the plugin ships.
 */
public final class BundledTierMappingStalenessTest
{
	private static final Path AGENTS = Path.of("../plugin/src/main/resources/agents");
	private static final String EXTENSION = "md";
	private static final JsonMapper JSON = JsonMapper.builder().build();

	/**
	 * Creates the test.
	 */
	public BundledTierMappingStalenessTest()
	{
	}

	/**
	 * The bundled mapping was generated from the agent definitions and the prompts that the build ships. Changing the
	 * model or the effort that a tier binds, or the prompt of an agent that has tiers, without generating the mapping
	 * again fails this test.
	 *
	 * @throws IOException if the bundled mapping or an agent definition cannot be read
	 */
	@Test
	public void bundledMappingIsCurrent() throws IOException
	{
		// Requirement: R-E28
		BundledTierMapping bundled = BundledTierMappings.load(JSON, "claude");

		requireThat(TierMappingDigests.staleness(bundled, AGENTS, EXTENSION), "staleness").isEmpty();
	}

	/**
	 * The folder and the extension that the check reads hold the definition of every tier of every agent that has
	 * tiers, so the check cannot pass because it looked in the wrong place.
	 *
	 * @throws IOException if an agent definition cannot be read
	 */
	@Test
	public void checkReadsEveryTierDefinition() throws IOException
	{
		// Requirement: R-E28
		requireThat(TierMappingDigests.definitionDigests(AGENTS, EXTENSION).keySet(), "definitions").
			isEqualTo(Set.of("assertion-linter-low", "assertion-linter-medium", "assertion-linter-high",
				"trial-failure-classifier-low", "trial-failure-classifier-medium", "trial-failure-classifier-high"));
		requireThat(TierMappingDigests.promptDigests().keySet(), "prompts").
			isEqualTo(Set.of(RoleAgent.ASSERTION_LINTER, RoleAgent.TRIAL_FAILURE_CLASSIFIER));
	}
}
