package com.holdmyspot.cat.codex.runner.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static org.testng.Assert.expectThrows;

import com.holdmyspot.cat.codex.runner.CodexAgentDefinition;
import com.holdmyspot.cat.codex.runner.CodexRunnerCli;
import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.fakes.test.TestJvmScope;
import com.holdmyspot.cat.common.optimizer.cli.AssertionEvaluatorTierResolver;
import com.holdmyspot.cat.common.optimizer.contract.AssertionEvaluatorTierResolution;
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
 * Tests the assertion evaluator agent definitions that the Codex plugin ships.
 */
public final class CodexAssertionEvaluatorAgentsTest
{
	/**
	 * The agent whose definition the edits change.
	 */
	private static final String MEDIUM = "assertion-evaluator-medium";
	private static final Path ARTIFACT = Path.of("../plugin/src/main/resources");
	/**
	 * The {@code description} entry of an agent's TOML file.
	 */
	private static final Pattern DESCRIPTION = Pattern.compile("(?m)^description\\s*=\\s*\"([^\"]*)\"\\s*$");
	/**
	 * The assertion evaluator agents, from the cheapest tier to the strongest, each with the model and effort that it
	 * names.
	 */
	private static final Map<String, List<String>> EVALUATORS = Map.of(
		"assertion-evaluator-low", List.of("gpt-6-luna", "low"),
		"assertion-evaluator-medium", List.of("gpt-6.1-terra", "medium"),
		"assertion-evaluator-high", List.of("gpt-6.2-sol", "high"),
		"assertion-evaluator-xhigh", List.of("gpt-6.2-astra", "high"));

	/**
	 * Creates the test.
	 */
	public CodexAssertionEvaluatorAgentsTest()
	{
	}

	/**
	 * Verifies that the plugin ships the agents {@code assertion-evaluator-low}, {@code assertion-evaluator-medium},
	 * {@code assertion-evaluator-high} and {@code assertion-evaluator-xhigh}, and no other assertion evaluator agent, and
	 * that Codex installs each as {@code cat-<name>} with the nickname {@code <name>}.
	 *
	 * @throws IOException if the agents folder cannot be read
	 */
	@Test
	public void shipsFourTierAgentsAndNoOther() throws IOException
	{
		// Requirement: R-L32
		Set<String> evaluators = new TreeSet<>();
		try (Stream<Path> files = Files.list(ARTIFACT.resolve("agents")))
		{
			for (Path file : files.toList())
			{
				String name = file.getFileName().toString();
				if (name.startsWith("assertion-evaluator-"))
					evaluators.add(name.substring(0, name.length() - ".toml".length()));
			}
		}
		requireThat(evaluators, "evaluators").isEqualTo(new TreeSet<>(EVALUATORS.keySet()));
		for (String agent : evaluators)
		{
			String definition = Files.readString(ARTIFACT.resolve("agents").resolve(agent + ".toml"));
			requireThat(definition, agent).contains("name = \"cat-" + agent + "\"").
				contains("nickname_candidates = [\"" + agent + "\"]");
		}
	}

	/**
	 * Verifies that each assertion evaluator agent is described as the assertion evaluator of its tier.
	 *
	 * @throws IOException if a definition cannot be read
	 */
	@Test
	public void describesEachTier() throws IOException
	{
		// Requirement: R-L32
		for (String agent : EVALUATORS.keySet())
		{
			String tier = agent.substring("assertion-evaluator-".length());
			String capitalized = Character.toUpperCase(tier.charAt(0)) + tier.substring(1);
			Matcher description = DESCRIPTION.matcher(Files.readString(ARTIFACT.resolve("agents").
				resolve(agent + ".toml")));
			requireThat(description.find(), agent + ".hasDescription").isTrue();
			requireThat(description.group(1), agent + ".description").
				isEqualTo(capitalized + "-tier CAT assertion evaluator of one trial against one assertion.");
		}
	}

	/**
	 * Verifies that each assertion evaluator agent names its own model and effort.
	 *
	 * @throws IOException if a definition cannot be read
	 */
	@Test
	public void namesEachTiersModelAndEffort() throws IOException
	{
		// Requirement: R-L32
		for (Map.Entry<String, List<String>> evaluator : EVALUATORS.entrySet())
		{
			CodexAgentDefinition definition = CodexAgentDefinition.load(ARTIFACT, evaluator.getKey());
			requireThat(definition.model(), evaluator.getKey() + ".model").isEqualTo(evaluator.getValue().getFirst());
			requireThat(definition.effort(), evaluator.getKey() + ".effort").isEqualTo(evaluator.getValue().get(1));
		}
	}

	/**
	 * Verifies that the assertion evaluator agents name the same models and efforts when the artifact's {@code
	 * executor-*} definitions bind other ones, because an assertion evaluator agent borrows nothing from them.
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
			Path artifact = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "assertion-evaluator-agents-"));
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
			for (Map.Entry<String, List<String>> evaluator : EVALUATORS.entrySet())
			{
				CodexAgentDefinition definition = CodexAgentDefinition.load(artifact, evaluator.getKey());
				requireThat(definition.model(), evaluator.getKey() + ".model").isEqualTo(evaluator.getValue().getFirst());
				requireThat(definition.effort(), evaluator.getKey() + ".effort").isEqualTo(evaluator.getValue().get(1));
			}
		}
	}

	/**
	 * Verifies that the runner's {@code --resolve-profile} resolves each shipped assertion evaluator agent to its name
	 * with the model and effort that it names.
	 *
	 * @throws IOException          if the runner fails
	 * @throws InterruptedException if the thread is interrupted
	 */
	@Test
	public void resolvesEachTierThroughTheRunner() throws IOException, InterruptedException
	{
		// Requirement: R-L32
		AssertionEvaluatorTierResolver resolver = resolver(ARTIFACT);
		for (Map.Entry<String, List<String>> evaluator : EVALUATORS.entrySet())
		{
			requireThat(resolver.resolve(evaluator.getKey()), evaluator.getKey()).isEqualTo(Optional.of(
				new AssertionEvaluatorTierResolution(evaluator.getKey(), evaluator.getValue().getFirst(),
					evaluator.getValue().get(1))));
		}
	}

	/**
	 * Verifies that an edit to an assertion evaluator definition's description or body leaves its resolution unchanged,
	 * so that an evaluator setting recorded before the edit still holds.
	 *
	 * @throws IOException          if a definition cannot be read or written
	 * @throws InterruptedException if the thread is interrupted
	 */
	@Test
	public void descriptionOrBodyEditKeepsSetting() throws IOException, InterruptedException
	{
		// Requirement: R-L32
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path artifact = copyOfArtifact(jvm, cleanup);
			AssertionEvaluatorTierResolution recorded = resolver(artifact).resolve(MEDIUM).orElseThrow();
			Path definition = artifact.resolve("agents").resolve("assertion-evaluator-medium.toml");
			Files.writeString(definition, Files.readString(definition).replace("CAT assertion evaluator", "CAT reviewer"));

			requireThat(recorded.holdsFor(resolver(artifact).resolve(MEDIUM)), "afterDescription").isTrue();

			Files.writeString(definition, Files.readString(definition).
				replace("Assertion evaluator tier:", "An added line of body text.\nAssertion evaluator tier:"));

			requireThat(recorded.holdsFor(resolver(artifact).resolve(MEDIUM)), "afterBody").isTrue();
		}
	}

	/**
	 * Verifies that a different model, a different effort or a definition that is gone makes an evaluator setting
	 * recorded under the earlier resolution stale.
	 *
	 * @throws IOException          if a definition cannot be read or written
	 * @throws InterruptedException if the thread is interrupted
	 */
	@Test
	public void changeOrAbsenceStalesEvaluatorSetting() throws IOException, InterruptedException
	{
		// Requirement: R-L32
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path artifact = copyOfArtifact(jvm, cleanup);
			AssertionEvaluatorTierResolution recorded = resolver(artifact).resolve(MEDIUM).orElseThrow();
			Path definition = artifact.resolve("agents").resolve("assertion-evaluator-medium.toml");
			String original = Files.readString(definition);

			Files.writeString(definition, original.replace("gpt-6.1-terra", "gpt-6.2-sol"));
			requireThat(recorded.holdsFor(resolver(artifact).resolve(MEDIUM)), "afterModel").isFalse();

			Files.writeString(definition, original.
				replace("model_reasoning_effort = \"medium\"", "model_reasoning_effort = \"high\""));
			requireThat(recorded.holdsFor(resolver(artifact).resolve(MEDIUM)), "afterEffort").isFalse();

			Files.writeString(definition, original);
			requireThat(recorded.holdsFor(resolver(artifact).resolve(MEDIUM)), "restored").isTrue();

			Files.delete(definition);
			requireThat(recorded.holdsFor(resolver(artifact).resolve(MEDIUM)), "afterDeletion").isFalse();
		}
	}

	/**
	 * Verifies that an assertion evaluator definition that names no model or no effort, or is missing, fails the check
	 * that loads it.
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
			Path definition = artifact.resolve("agents").resolve("assertion-evaluator-low.toml");
			String original = Files.readString(definition);

			Files.writeString(definition, original.replaceAll("(?m)^model = .*\\R", ""));
			expectThrows(IOException.class, () -> CodexAgentDefinition.load(artifact, "assertion-evaluator-low"));

			Files.writeString(definition, original.replaceAll("(?m)^model_reasoning_effort = .*\\R", ""));
			expectThrows(IOException.class, () -> CodexAgentDefinition.load(artifact, "assertion-evaluator-low"));

			Files.delete(definition);
			expectThrows(IOException.class, () -> CodexAgentDefinition.load(artifact, "assertion-evaluator-low"));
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
		Path artifact = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "assertion-evaluator-agents-"));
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
	private static AssertionEvaluatorTierResolver resolver(Path artifact)
	{
		return new AssertionEvaluatorTierResolver("codex-runner", artifact, command ->
		{
			StringWriter output = new StringWriter();
			StringWriter errors = new StringWriter();
			int status = CodexRunnerCli.resolveProfile(command.subList(1, command.size()).toArray(String[]::new),
				new PrintWriter(output, true), new PrintWriter(errors, true));
			return new AssertionEvaluatorTierResolver.Output(status, output.toString(), errors.toString());
		});
	}
}
