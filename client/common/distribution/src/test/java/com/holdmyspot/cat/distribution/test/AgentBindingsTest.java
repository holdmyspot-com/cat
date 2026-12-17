package com.holdmyspot.cat.distribution.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.testng.annotations.Test;

/**
 * Tests the model and reasoning effort that each of CAT's agent definitions binds to its tier.
 */
public final class AgentBindingsTest
{
	/**
	 * The {@code model} entry of a Claude Code agent's frontmatter or of a Codex agent's TOML file.
	 */
	private static final Pattern MODEL = Pattern.compile("(?m)^model\\s*[:=]\\s*\"?([^\"\\s]+)\"?\\s*$");
	/**
	 * The {@code effort} entry of a Claude Code agent's frontmatter or the {@code model_reasoning_effort} entry of a
	 * Codex agent's TOML file.
	 */
	private static final Pattern EFFORT = Pattern.compile(
		"(?m)^(?:effort|model_reasoning_effort)\\s*[:=]\\s*\"?([^\"\\s]+)\"?\\s*$");

	/**
	 * Creates the test.
	 */
	public AgentBindingsTest()
	{
	}

	/**
	 * Verifies that every Codex agent of a tier binds that tier's model and effort: each low tier runs the cheapest
	 * model at low effort, each medium tier the next model at medium effort, each high tier and {@code executor-high}
	 * the model above it at high effort, and {@code executor-xhigh} the strongest model at high effort.
	 *
	 * @throws IOException if an agent definition cannot be read
	 */
	@Test
	public void codexTiersBindTheirProfiles() throws IOException
	{
		Map<String, List<String>> profiles = Map.of(
			"low", List.of("gpt-6-luna", "low"),
			"medium", List.of("gpt-6.1-terra", "medium"),
			"high", List.of("gpt-6.2-sol", "high"),
			"xhigh", List.of("gpt-6.3-astra", "high"));
		for (String family : List.of("executor", "planner", "research", "requirements", "architecture", "business",
			"deployment", "design", "legal", "performance", "security", "testing", "ux"))
		{
			for (String tier : List.of("low", "medium", "high"))
				requireBinding(family + "-" + tier + ".toml", profiles.get(tier));
		}
		requireBinding("executor-xhigh.toml", profiles.get("xhigh"));
	}

	/**
	 * Verifies that Claude's {@code executor-low} agent runs its cheapest model at medium effort.
	 *
	 * @throws IOException if the agent definition cannot be read
	 */
	@Test
	public void claudeExecutorLowRunsAtMediumEffort() throws IOException
	{
		requireBinding("executor-low.md", List.of("haiku", "medium"));
	}

	/**
	 * Verifies that Claude's {@code executor-xhigh} agent runs {@code opus} at high effort, the same effort as
	 * its {@code high} tier.
	 *
	 * @throws IOException if the agent definition cannot be read
	 */
	@Test
	public void claudeExecutorXhighRunsOpusAtHighEffort() throws IOException
	{
		// Requirement: R-I120
		// Requirement: R-I188
		requireBinding("executor-xhigh.md", List.of("opus", "high"));
	}

	/**
	 * Verifies that each harness's assertion evaluator agents bind their own models and efforts, from the cheapest tier
	 * to the strongest: each tier of Claude Code binds the profile that the same executor tier does, and each tier of
	 * Codex likewise, with no assertion evaluator agent reading an executor definition.
	 *
	 * @throws IOException if an agent definition cannot be read
	 */
	@Test
	public void evaluatorTiersBindTheirOwnProfiles() throws IOException
	{
		// Requirement: R-L32
		requireBinding("assertion-evaluator-low.md", List.of("haiku", "medium"));
		requireBinding("assertion-evaluator-medium.md", List.of("sonnet", "medium"));
		requireBinding("assertion-evaluator-high.md", List.of("sonnet", "high"));
		requireBinding("assertion-evaluator-xhigh.md", List.of("opus", "high"));
		requireBinding("assertion-evaluator-low.toml", List.of("gpt-6-luna", "low"));
		requireBinding("assertion-evaluator-medium.toml", List.of("gpt-6.1-terra", "medium"));
		requireBinding("assertion-evaluator-high.toml", List.of("gpt-6.2-sol", "high"));
		requireBinding("assertion-evaluator-xhigh.toml", List.of("gpt-6.3-astra", "high"));
	}

	/**
	 * Verifies that each harness's role agents bind their own models and efforts: the three tiers of the assertion
	 * linter and of the trial failure classifier bind the profile that the same executor tier does, the prompt approach
	 * ranker binds the low tier's profile, and the contract author, the prompt author and the evaluator refusal analyst
	 * bind the high tier's, with no role agent reading an executor definition.
	 *
	 * @throws IOException if an agent definition cannot be read
	 */
	@Test
	public void roleAgentsBindTheirOwnProfiles() throws IOException
	{
		// Requirement: R-E27
		Map<String, List<String>> claude = Map.of("low", List.of("haiku", "medium"),
			"medium", List.of("sonnet", "medium"), "high", List.of("sonnet", "high"));
		Map<String, List<String>> codex = Map.of("low", List.of("gpt-6-luna", "low"),
			"medium", List.of("gpt-6.1-terra", "medium"), "high", List.of("gpt-6.2-sol", "high"));
		for (String role : List.of("assertion-linter", "trial-failure-classifier"))
		{
			for (String tier : List.of("low", "medium", "high"))
			{
				requireBinding(role + "-" + tier + ".md", claude.get(tier));
				requireBinding(role + "-" + tier + ".toml", codex.get(tier));
			}
		}
		requireBinding("prompt-approach-ranker.md", claude.get("low"));
		requireBinding("prompt-approach-ranker.toml", codex.get("low"));
		// Requirement: R-I213
		for (String role : List.of("contract-author", "prompt-author", "evaluator-refusal-analyst"))
		{
			requireBinding(role + ".md", claude.get("high"));
			requireBinding(role + ".toml", codex.get("high"));
		}
	}

	/**
	 * Requires that an agent definition binds a model and an effort.
	 *
	 * @param fileName the definition's file name in the plugin's {@code agents} folder
	 * @param profile  the model and the effort that the definition must bind
	 * @throws IOException if the definition cannot be read
	 */
	private static void requireBinding(String fileName, List<String> profile) throws IOException
	{
		try (InputStream in = AgentBindingsTest.class.getClassLoader().getResourceAsStream("agents/" + fileName))
		{
			requireThat(in, fileName).isNotNull();
			String definition = new String(in.readAllBytes(), StandardCharsets.UTF_8);
			Matcher model = MODEL.matcher(definition);
			requireThat(model.find(), fileName + ".hasModel").isTrue();
			requireThat(model.group(1), fileName + ".model").isEqualTo(profile.getFirst());
			Matcher effort = EFFORT.matcher(definition);
			requireThat(effort.find(), fileName + ".hasEffort").isTrue();
			requireThat(effort.group(1), fileName + ".effort").isEqualTo(profile.get(1));
		}
	}
}
