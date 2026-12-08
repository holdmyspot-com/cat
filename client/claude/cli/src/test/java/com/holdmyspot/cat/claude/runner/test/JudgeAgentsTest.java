package com.holdmyspot.cat.claude.runner.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static org.testng.Assert.expectThrows;

import com.holdmyspot.cat.claude.runner.ClaudeAgentDefinition;
import com.holdmyspot.cat.claude.runner.ClaudeRunnerCli;
import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.fakes.test.TestJvmScope;
import com.holdmyspot.cat.common.optimizer.cli.JudgeTierResolver;
import com.holdmyspot.cat.common.optimizer.contract.JudgeTierResolution;
import java.io.IOException;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.testng.annotations.Test;

/**
 * Tests the judge agent definitions that the Claude Code plugin ships.
 */
public final class JudgeAgentsTest
{
	private static final Path ARTIFACT = Path.of("../plugin/src/main/resources");
	/**
	 * The {@code description} entry of an agent's frontmatter.
	 */
	private static final Pattern DESCRIPTION = Pattern.compile("(?m)^description:\\s*\"([^\"]*)\"\\s*$");
	/**
	 * The judge agents, from the cheapest tier to the strongest, each with the model and effort that it names.
	 */
	private static final Map<String, List<String>> JUDGES = Map.of(
		"judge-low", List.of("haiku", "medium"),
		"judge-medium", List.of("sonnet", "medium"),
		"judge-high", List.of("sonnet", "high"),
		"judge-strong", List.of("fable", "high"));

	/**
	 * Creates the test.
	 */
	public JudgeAgentsTest()
	{
	}

	/**
	 * Verifies that the plugin ships the agents {@code judge-low}, {@code judge-medium}, {@code judge-high} and
	 * {@code judge-strong}, and no other judge agent.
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
					judges.add(name.substring(0, name.length() - ".md".length()));
			}
		}
		requireThat(judges, "judges").isEqualTo(new TreeSet<>(JUDGES.keySet()));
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
				resolve(agent + ".md")));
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
			ClaudeAgentDefinition definition = ClaudeAgentDefinition.load(ARTIFACT, judge.getKey());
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
						Files.writeString(agents.resolve(name), "---\nname: " + name + "\nmodel: opus\neffort: low\n---\n");
					}
					else
						Files.copy(file, agents.resolve(name));
				}
			}
			for (Map.Entry<String, List<String>> judge : JUDGES.entrySet())
			{
				ClaudeAgentDefinition definition = ClaudeAgentDefinition.load(artifact, judge.getKey());
				requireThat(definition.model(), judge.getKey() + ".model").isEqualTo(judge.getValue().getFirst());
				requireThat(definition.effort(), judge.getKey() + ".effort").isEqualTo(judge.getValue().get(1));
			}
		}
	}

	/**
	 * Verifies that the runner's {@code --resolve-profile} resolves each shipped judge agent to its name with the model
	 * and effort that it names.
	 *
	 * @throws IOException          if the runner fails
	 * @throws InterruptedException if the thread is interrupted
	 */
	@Test
	public void resolvesEachTierThroughTheRunner() throws IOException, InterruptedException
	{
		// Requirement: R-L32
		JudgeTierResolver resolver = resolver(ARTIFACT);
		for (Map.Entry<String, List<String>> judge : JUDGES.entrySet())
		{
			requireThat(resolver.resolve(judge.getKey()), judge.getKey()).isEqualTo(Optional.of(
				new JudgeTierResolution(judge.getKey(), judge.getValue().getFirst(), judge.getValue().get(1))));
		}
	}

	/**
	 * Verifies that an edit to a judge definition's description or body leaves its resolution unchanged, so that a
	 * certification recorded before the edit still holds.
	 *
	 * @throws IOException          if a definition cannot be read or written
	 * @throws InterruptedException if the thread is interrupted
	 */
	@Test
	public void descriptionOrBodyEditKeepsCertification() throws IOException, InterruptedException
	{
		// Requirement: R-L32
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path artifact = copyOfArtifact(jvm, cleanup);
			JudgeTierResolution recorded = resolver(artifact).resolve("judge-medium").orElseThrow();
			Path definition = artifact.resolve("agents").resolve("judge-medium.md");
			Files.writeString(definition, Files.readString(definition).replace("CAT judge", "CAT reviewer"));

			requireThat(recorded.holdsFor(resolver(artifact).resolve("judge-medium")), "afterDescription").isTrue();

			Files.writeString(definition, Files.readString(definition) + "\nAn added line of body text.\n");

			requireThat(recorded.holdsFor(resolver(artifact).resolve("judge-medium")), "afterBody").isTrue();
		}
	}

	/**
	 * Verifies that a different model, a different effort or a definition that is gone makes a certification recorded
	 * under the earlier resolution stale.
	 *
	 * @throws IOException          if a definition cannot be read or written
	 * @throws InterruptedException if the thread is interrupted
	 */
	@Test
	public void changeOrAbsenceStalesCertification() throws IOException, InterruptedException
	{
		// Requirement: R-L32
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path artifact = copyOfArtifact(jvm, cleanup);
			JudgeTierResolution recorded = resolver(artifact).resolve("judge-medium").orElseThrow();
			Path definition = artifact.resolve("agents").resolve("judge-medium.md");
			String original = Files.readString(definition);

			Files.writeString(definition, original.replace("model: sonnet", "model: opus"));
			requireThat(recorded.holdsFor(resolver(artifact).resolve("judge-medium")), "afterModel").isFalse();

			Files.writeString(definition, original.replace("effort: medium", "effort: high"));
			requireThat(recorded.holdsFor(resolver(artifact).resolve("judge-medium")), "afterEffort").isFalse();

			Files.writeString(definition, original);
			requireThat(recorded.holdsFor(resolver(artifact).resolve("judge-medium")), "restored").isTrue();

			Files.delete(definition);
			requireThat(recorded.holdsFor(resolver(artifact).resolve("judge-medium")), "afterDeletion").isFalse();
		}
	}

	/**
	 * Verifies that a judge definition that names no model or no effort, or is missing, fails the check that loads it.
	 *
	 * @throws IOException if a definition cannot be read or written
	 */
	@Test
	public void incompleteDefinitionFailsTheCheck() throws IOException
	{
		// Requirement: R-L32
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path artifact = copyOfArtifact(jvm, cleanup);
			Path definition = artifact.resolve("agents").resolve("judge-low.md");
			String original = Files.readString(definition);

			Files.writeString(definition, original.replaceAll("(?m)^model:.*\\R", ""));
			expectThrows(IOException.class, () -> ClaudeAgentDefinition.load(artifact, "judge-low"));

			Files.writeString(definition, original.replaceAll("(?m)^effort:.*\\R", ""));
			expectThrows(IOException.class, () -> ClaudeAgentDefinition.load(artifact, "judge-low"));

			Files.delete(definition);
			expectThrows(IOException.class, () -> ClaudeAgentDefinition.load(artifact, "judge-low"));
		}
	}

	/**
	 * Copies the shipped agents into a new artifact that the test may edit.
	 *
	 * @param jvm     the process scope that owns the temporary directory
	 * @param cleanup removes the artifact
	 * @return the artifact
	 * @throws IOException if the agents cannot be copied
	 */
	private static Path copyOfArtifact(TestJvmScope jvm, TemporaryDirectories cleanup) throws IOException
	{
		Path artifact = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "judge-agents-"));
		Path agents = Files.createDirectories(artifact.resolve("agents"));
		try (Stream<Path> files = Files.list(ARTIFACT.resolve("agents")))
		{
			for (Path file : files.toList())
				Files.copy(file, agents.resolve(file.getFileName().toString()));
		}
		return artifact;
	}

	/**
	 * Returns a resolver that runs the runner's {@code --resolve-profile} in this process.
	 *
	 * @param artifact the artifact whose definitions the runner reads
	 * @return the resolver
	 */
	private static JudgeTierResolver resolver(Path artifact)
	{
		return new JudgeTierResolver("claude-runner", artifact, command ->
		{
			StringWriter output = new StringWriter();
			StringWriter errors = new StringWriter();
			int status = ClaudeRunnerCli.resolveProfile(command.subList(1, command.size()).toArray(String[]::new),
				new PrintWriter(output, true), new PrintWriter(errors, true));
			return new JudgeTierResolver.Output(status, output.toString(), errors.toString());
		});
	}
}
