package com.holdmyspot.cat.codex.runner.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static org.testng.Assert.expectThrows;

import com.holdmyspot.cat.codex.runner.CodexAgentDefinition;
import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.fakes.test.TestJvmScope;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.testng.annotations.Test;

/**
 * Tests the optimizer role agent definitions that the Codex plugin ships.
 */
public final class CodexRoleAgentsTest
{
	private static final Path ARTIFACT = Path.of("../plugin/src/main/resources");
	/**
	 * The {@code description} entry of an agent's TOML file.
	 */
	private static final Pattern DESCRIPTION = Pattern.compile("(?m)^description\\s*=\\s*\"([^\"]*)\"\\s*$");
	/**
	 * The role agents, each with its description and the model and effort that it names.
	 */
	private static final Map<String, List<String>> ROLES = rolesWithBindings();
	/**
	 * The names that start every role agent's name.
	 */
	private static final List<String> ROLE_PREFIXES = List.of("assertion-linter", "trial-failure-classifier",
		"prompt-approach-ranker", "contract-author", "prompt-author", "evaluator-refusal-analyst");

	/**
	 * Creates the test.
	 */
	public CodexRoleAgentsTest()
	{
	}

	/**
	 * Returns each role agent with its description, model and effort.
	 *
	 * @return the description, model and effort of each role agent, by its name
	 */
	private static Map<String, List<String>> rolesWithBindings()
	{
		Map<String, List<String>> roles = new TreeMap<>();
		Map<String, List<String>> tiers = Map.of("low", List.of("Low", "gpt-6-luna", "low"),
			"medium", List.of("Medium", "gpt-6.1-terra", "medium"), "high", List.of("High", "gpt-6.2-sol", "high"));
		for (Map.Entry<String, List<String>> tier : tiers.entrySet())
		{
			roles.put("assertion-linter-" + tier.getKey(), List.of(tier.getValue().getFirst() +
				"-tier CAT assertion linter.", tier.getValue().get(1), tier.getValue().get(2)));
			roles.put("trial-failure-classifier-" + tier.getKey(), List.of(tier.getValue().getFirst() +
				"-tier CAT trial failure classifier.", tier.getValue().get(1), tier.getValue().get(2)));
		}
		roles.put("prompt-approach-ranker", List.of("CAT prompt approach ranker.", "gpt-6-luna", "low"));
		roles.put("contract-author", List.of("CAT contract author.", "gpt-6.2-sol", "high"));
		roles.put("prompt-author", List.of("CAT prompt author.", "gpt-6.2-sol", "high"));
		roles.put("evaluator-refusal-analyst", List.of("CAT evaluator refusal analyst.", "gpt-6.2-sol", "high"));
		return roles;
	}

	/**
	 * Verifies that the plugin ships the ten role agents and no other agent of a role, that the prompt approach
	 * ranker, the contract author and the prompt author have no tier suffix, and that Codex installs each as
	 * {@code cat-<name>} with the nickname {@code <name>}.
	 *
	 * @throws IOException if the agents folder cannot be read
	 */
	@Test
	public void shipsTenRoleAgentsAndNoOther() throws IOException
	{
		// Requirement: R-E27
		Set<String> shipped = new TreeSet<>();
		try (Stream<Path> files = Files.list(ARTIFACT.resolve("agents")))
		{
			for (Path file : files.toList())
			{
				String name = file.getFileName().toString();
				for (String prefix : ROLE_PREFIXES)
				{
					if (name.startsWith(prefix))
						shipped.add(name.substring(0, name.length() - ".toml".length()));
				}
			}
		}
		requireThat(shipped, "roleAgents").isEqualTo(new TreeSet<>(ROLES.keySet()));
		for (String agent : shipped)
		{
			String definition = Files.readString(ARTIFACT.resolve("agents").resolve(agent + ".toml"));
			requireThat(definition, agent).contains("name = \"cat-" + agent + "\"").
				contains("nickname_candidates = [\"" + agent + "\"]");
		}
	}

	/**
	 * Verifies that each role agent is described as its role, with its tier for a role that has several.
	 *
	 * @throws IOException if a definition cannot be read
	 */
	@Test
	public void describesEachRole() throws IOException
	{
		// Requirement: R-E27
		for (Map.Entry<String, List<String>> role : ROLES.entrySet())
		{
			Matcher description = DESCRIPTION.matcher(Files.readString(ARTIFACT.resolve("agents").
				resolve(role.getKey() + ".toml")));
			requireThat(description.find(), role.getKey() + ".hasDescription").isTrue();
			requireThat(description.group(1), role.getKey() + ".description").isEqualTo(role.getValue().getFirst());
		}
	}

	/**
	 * Verifies that each role agent names its own model and effort.
	 *
	 * @throws IOException if a definition cannot be read
	 */
	@Test
	public void namesEachRolesModelAndEffort() throws IOException
	{
		// Requirement: R-E27
		for (Map.Entry<String, List<String>> role : ROLES.entrySet())
		{
			CodexAgentDefinition definition = CodexAgentDefinition.load(ARTIFACT, role.getKey());
			requireThat(definition.model(), role.getKey() + ".model").isEqualTo(role.getValue().get(1));
			requireThat(definition.effort(), role.getKey() + ".effort").isEqualTo(role.getValue().get(2));
		}
	}

	/**
	 * Verifies that the role agents name the same models and efforts when the artifact's {@code executor-*} definitions
	 * bind other ones, because a role agent borrows nothing from them.
	 *
	 * @throws IOException if a definition cannot be read or written
	 */
	@Test
	public void borrowsNothingFromExecutors() throws IOException
	{
		// Requirement: R-E27
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path artifact = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "role-agents-"));
			Path agents = Files.createDirectories(artifact.resolve("agents"));
			try (Stream<Path> files = Files.list(ARTIFACT.resolve("agents")))
			{
				for (Path file : files.toList())
				{
					String name = file.getFileName().toString();
					if (name.startsWith("executor-"))
						Files.writeString(agents.resolve(name), "model = \"gpt-6-luna\"\nmodel_reasoning_effort = " +
							"\"low\"\ndeveloper_instructions = '''\nbody\n'''\n");
					else
						Files.copy(file, agents.resolve(name));
				}
			}
			for (Map.Entry<String, List<String>> role : ROLES.entrySet())
			{
				CodexAgentDefinition definition = CodexAgentDefinition.load(artifact, role.getKey());
				requireThat(definition.model(), role.getKey() + ".model").isEqualTo(role.getValue().get(1));
				requireThat(definition.effort(), role.getKey() + ".effort").isEqualTo(role.getValue().get(2));
			}
		}
	}

	/**
	 * Verifies that a role agent definition that names no model or no effort, or is missing, fails the check that
	 * loads it.
	 *
	 * @throws IOException if a definition cannot be read or written
	 */
	@Test
	public void incompleteDefinitionFailsTheCheck() throws IOException
	{
		// Requirement: R-E27
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path artifact = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "role-agents-"));
			Path agents = Files.createDirectories(artifact.resolve("agents"));
			try (Stream<Path> files = Files.list(ARTIFACT.resolve("agents")))
			{
				for (Path file : files.toList())
					Files.copy(file, agents.resolve(file.getFileName().toString()));
			}
			for (String role : ROLES.keySet())
			{
				Path definition = agents.resolve(role + ".toml");
				String original = Files.readString(definition);

				Files.writeString(definition, original.replaceAll("(?m)^model = .*\\R", ""));
				expectThrows(IOException.class, () -> CodexAgentDefinition.load(artifact, role));

				Files.writeString(definition, original.replaceAll("(?m)^model_reasoning_effort = .*\\R", ""));
				expectThrows(IOException.class, () -> CodexAgentDefinition.load(artifact, role));

				Files.delete(definition);
				expectThrows(IOException.class, () -> CodexAgentDefinition.load(artifact, role));
			}
		}
	}
}
