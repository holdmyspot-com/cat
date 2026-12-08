package com.holdmyspot.cat.codex.runner.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.codex.runner.CodexAgentDefinition;
import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.fakes.test.TestJvmScope;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.testng.annotations.Test;

/**
 * Tests the judge agent definitions that the Codex plugin ships.
 */
public final class CodexJudgeAgentsTest
{
	private static final Path ARTIFACT = Path.of("../plugin/src/main/resources");
	/**
	 * The {@code description} entry of an agent's TOML file.
	 */
	private static final Pattern DESCRIPTION = Pattern.compile("(?m)^description\\s*=\\s*\"([^\"]*)\"\\s*$");
	/**
	 * The judge agents, from the cheapest tier to the strongest, each with the model and effort that it names.
	 */
	private static final Map<String, List<String>> JUDGES = Map.of(
		"judge-low", List.of("gpt-6-luna", "low"),
		"judge-medium", List.of("gpt-6.1-terra", "medium"),
		"judge-high", List.of("gpt-6.2-sol", "high"),
		"judge-strong", List.of("gpt-6.2-astra", "high"));

	/**
	 * Creates the test.
	 */
	public CodexJudgeAgentsTest()
	{
	}

	/**
	 * Verifies that the plugin ships the agents {@code judge-low}, {@code judge-medium}, {@code judge-high} and
	 * {@code judge-strong}, and no other judge agent, and that Codex installs each as {@code cat-<name>} with the
	 * nickname {@code <name>}.
	 *
	 * @throws IOException if the agents folder cannot be read
	 */
	@Test
	public void shipsFourJudgeAgentsAndNoOther() throws IOException
	{
		// Requirement: R-L32
		Set<String> judges = new TreeSet<>();
		try (Stream<Path> files = Files.list(ARTIFACT.resolve("agents")))
		{
			for (Path file : files.toList())
			{
				String name = file.getFileName().toString();
				if (name.startsWith("judge-"))
					judges.add(name.substring(0, name.length() - ".toml".length()));
			}
		}
		requireThat(judges, "judges").isEqualTo(new TreeSet<>(JUDGES.keySet()));
		for (String agent : judges)
		{
			String definition = Files.readString(ARTIFACT.resolve("agents").resolve(agent + ".toml"));
			requireThat(definition, agent).contains("name = \"cat-" + agent + "\"").
				contains("nickname_candidates = [\"" + agent + "\"]");
		}
	}

	/**
	 * Verifies that each judge agent is described as the judge of its tier.
	 *
	 * @throws IOException if a definition cannot be read
	 */
	@Test
	public void describesEachTier() throws IOException
	{
		// Requirement: R-L32
		for (String agent : JUDGES.keySet())
		{
			String tier = agent.substring("judge-".length());
			String capitalized = Character.toUpperCase(tier.charAt(0)) + tier.substring(1);
			Matcher description = DESCRIPTION.matcher(Files.readString(ARTIFACT.resolve("agents").
				resolve(agent + ".toml")));
			requireThat(description.find(), agent + ".hasDescription").isTrue();
			requireThat(description.group(1), agent + ".description").
				isEqualTo(capitalized + "-tier CAT judge of one trial against one assertion.");
		}
	}

	/**
	 * Verifies that each judge agent names its own model and effort.
	 *
	 * @throws IOException if a definition cannot be read
	 */
	@Test
	public void namesEachTiersModelAndEffort() throws IOException
	{
		// Requirement: R-L32
		for (Map.Entry<String, List<String>> judge : JUDGES.entrySet())
		{
			CodexAgentDefinition definition = CodexAgentDefinition.load(ARTIFACT, judge.getKey());
			requireThat(definition.model(), judge.getKey() + ".model").isEqualTo(judge.getValue().getFirst());
			requireThat(definition.effort(), judge.getKey() + ".effort").isEqualTo(judge.getValue().get(1));
		}
	}

	/**
	 * Verifies that the judge agents name the same models and efforts when the artifact's {@code executor-*}
	 * definitions bind other ones, because a judge agent borrows nothing from them.
	 *
	 * @throws IOException if a definition cannot be read or written
	 */
	@Test
	public void borrowsNothingFromExecutors() throws IOException
	{
		// Requirement: R-L32
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path artifact = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "judge-agents-"));
			Path agents = Files.createDirectories(artifact.resolve("agents"));
			try (Stream<Path> files = Files.list(ARTIFACT.resolve("agents")))
			{
				for (Path file : files.toList())
				{
					String name = file.getFileName().toString();
					if (name.startsWith("executor-"))
					{
						Files.writeString(agents.resolve(name), "model = \"gpt-6-luna\"\nmodel_reasoning_effort = " +
							"\"low\"\ndeveloper_instructions = '''\nbody\n'''\n");
					}
					else
						Files.copy(file, agents.resolve(name));
				}
			}
			for (Map.Entry<String, List<String>> judge : JUDGES.entrySet())
			{
				CodexAgentDefinition definition = CodexAgentDefinition.load(artifact, judge.getKey());
				requireThat(definition.model(), judge.getKey() + ".model").isEqualTo(judge.getValue().getFirst());
				requireThat(definition.effort(), judge.getKey() + ".effort").isEqualTo(judge.getValue().get(1));
			}
		}
	}
}
