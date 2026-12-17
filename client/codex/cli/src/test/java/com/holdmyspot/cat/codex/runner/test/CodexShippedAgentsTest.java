package com.holdmyspot.cat.codex.runner.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.codex.runner.CodexAgentDefinition;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Stream;
import org.testng.annotations.Test;

/**
 * Tests the Codex agent definitions that the plugin ships.
 */
public final class CodexShippedAgentsTest
{
	private static final Path ARTIFACT = Path.of("../plugin/src/main/resources");
	/**
	 * The agent tiers, from the weakest to the strongest.
	 */
	private static final List<String> TIERS = List.of("low", "medium", "high", "xhigh");
	/**
	 * The optimizer roles that have one agent each, with no tier suffix, and the model that each agent selects.
	 */
	private static final Map<String, String> SINGLE_TIER_MODELS = Map.of("prompt-approach-ranker", "gpt-6-luna",
		"contract-author", "gpt-6.2-sol", "prompt-author", "gpt-6.2-sol", "evaluator-refusal-analyst", "gpt-6.2-sol");

	/**
	 * Creates the test.
	 */
	public CodexShippedAgentsTest()
	{
	}

	/**
	 * Verifies that the strongest shipped tier of every agent role selects {@code gpt-6.2-sol}, except
	 * {@code executor-xhigh} and {@code assertion-evaluator-xhigh}, which select {@code gpt-6.3-astra}. The optimizer's
	 * roles that have one agent and no tier suffix are left out; another test checks them.
	 *
	 * @throws IOException if an agent definition cannot be read
	 */
	@Test
	public void strongestTiersSelectTopModels() throws IOException
	{
		Map<String, String> strongest = new TreeMap<>();
		try (Stream<Path> files = Files.list(ARTIFACT.resolve("agents")))
		{
			for (Path file : files.toList())
			{
				String name = file.getFileName().toString();
				if (!name.endsWith(".toml"))
					continue;
				String agent = name.substring(0, name.length() - ".toml".length());
				if (SINGLE_TIER_MODELS.containsKey(agent))
					continue;
				int separator = agent.lastIndexOf('-');
				String role = agent.substring(0, separator);
				String tier = agent.substring(separator + 1);
				requireThat(TIERS, "TIERS").contains(tier);
				strongest.merge(role, agent, (current, candidate) ->
				{
					String currentTier = current.substring(current.lastIndexOf('-') + 1);
					if (TIERS.indexOf(tier) > TIERS.indexOf(currentTier))
						return candidate;
					return current;
				});
			}
		}
		requireThat(strongest, "strongest").isNotEmpty();

		Map<String, String> models = new TreeMap<>();
		Map<String, String> expected = new TreeMap<>();
		for (String agent : strongest.values())
		{
			models.put(agent, CodexAgentDefinition.load(ARTIFACT, agent).model());
			if (agent.equals("executor-xhigh") || agent.equals("assertion-evaluator-xhigh"))
				expected.put(agent, "gpt-6.3-astra");
			else
				expected.put(agent, "gpt-6.2-sol");
		}
		requireThat(models, "models").isEqualTo(expected);
	}

	/**
	 * Verifies that the optimizer roles that have one agent and no tier suffix select their model: the prompt approach
	 * ranker the cheapest model, and the contract author and the prompt author the model that the high tier selects.
	 *
	 * @throws IOException if an agent definition cannot be read
	 */
	@Test
	public void singleTierRoleAgentsSelectTheirModels() throws IOException
	{
		// Requirement: R-E27
		Map<String, String> models = new TreeMap<>();
		for (String agent : SINGLE_TIER_MODELS.keySet())
			models.put(agent, CodexAgentDefinition.load(ARTIFACT, agent).model());
		requireThat(models, "models").isEqualTo(new TreeMap<>(SINGLE_TIER_MODELS));
	}
}
