package com.holdmyspot.cat.common.optimizer.cli.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.optimizer.campaign.Harness;
import com.holdmyspot.cat.common.optimizer.cli.PromptOptimizerCli;
import com.holdmyspot.cat.common.optimizer.contract.AgentTier;
import com.holdmyspot.cat.common.optimizer.contract.Part;
import com.holdmyspot.cat.common.optimizer.contract.ProblemTypeCase;
import com.holdmyspot.cat.common.optimizer.contract.ProblemTypeCases;
import com.holdmyspot.cat.common.optimizer.contract.RoleAgent;
import com.holdmyspot.cat.common.optimizer.contract.RoleAgentResolution;
import com.holdmyspot.cat.common.optimizer.contract.TierProblemType;
import com.holdmyspot.cat.common.optimizer.contract.TrialProfile;
import com.holdmyspot.cat.common.optimizer.execution.ProblemTypeCaseAuthor;
import com.holdmyspot.cat.common.optimizer.execution.ProblemTypeProbe;
import com.holdmyspot.cat.common.optimizer.execution.TierMeasurement;
import com.holdmyspot.cat.common.optimizer.port.SessionRequest;
import com.holdmyspot.cat.common.optimizer.port.SessionResult;
import com.holdmyspot.cat.common.optimizer.port.SessionRole;
import com.holdmyspot.cat.common.optimizer.port.TokenUsage;
import com.holdmyspot.cat.common.optimizer.port.test.FakeSessionPort;
import com.holdmyspot.cat.common.optimizer.store.BundledTierMapping;
import com.holdmyspot.cat.common.optimizer.store.BundledTierMappingJson;
import com.holdmyspot.cat.common.optimizer.store.TierMappingDigests;
import com.holdmyspot.cat.common.optimizer.store.test.TierMappingFixture;
import com.holdmyspot.cat.common.runner.AuthenticationEvidence;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import org.testng.annotations.DataProvider;
import org.testng.annotations.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Tests the release command that measures the tier of each problem type of one harness on live sessions and writes that
 * harness's bundled tier mapping.
 */
public final class TierMappingReleaseTest
{
	private static final String COMMAND = "generate-tier-mapping";
	private static final String CONFIRMATION = "--confirm-live-calls";
	private static final JsonMapper JSON = JsonMapper.builder().build();
	/**
	 * The tokens that each session of a script reports.
	 */
	private static final TokenUsage USAGE = new TokenUsage(100, 40, 10, 5);

	/**
	 * Creates the test.
	 */
	public TierMappingReleaseTest()
	{
	}

	/**
	 * The result of one run of the command.
	 *
	 * @param exit   the exit code
	 * @param report the JSON that the command printed
	 */
	private record Run(int exit, JsonNode report)
	{
	}

	/**
	 * Runs the command in a scope.
	 *
	 * @param scope     the command's scope
	 * @param arguments the command's arguments
	 * @return the exit code and the report
	 */
	private static Run run(TestOptimizerCommandScope<FakeSessionPort> scope, String... arguments)
	{
		ByteArrayOutputStream bytes = new ByteArrayOutputStream();
		int exit;
		try (PrintStream out = new PrintStream(bytes, true, StandardCharsets.UTF_8))
		{
			exit = PromptOptimizerCli.run(arguments, _ -> scope, ZoneOffset.UTC, out);
		}
		return new Run(exit, JSON.readTree(bytes.toString(StandardCharsets.UTF_8)));
	}

	/**
	 * The command makes live model calls, so it refuses to start without the confirmation flag, before it starts a
	 * session, and names the flag.
	 *
	 * @throws IOException if the test directory cannot be used
	 */
	@Test
	public void refusesWithoutConfirmation() throws IOException
	{
		// Requirement: R-E28
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path project = cleanup.add(Files.createTempDirectory("tier-release-"));
			Path output = project.resolve("claude.json");
			try (TestOptimizerCommandScope<FakeSessionPort> scope = TestOptimizerCommandScope.of(Harness.CLAUDE, project))
			{
				FakeSessionPort sessions = scope.sessions();

				Run run = run(scope, COMMAND, "claude", output.toString());

				requireThat(run.exit(), "exit").isEqualTo(2);
				requireThat(run.report().path("message").asString(), "message").contains(CONFIRMATION).
					contains("live");
				requireThat(sessions.sessions(), "sessions").isEmpty();
				requireThat(Files.exists(output), "outputExists").isFalse();
			}
		}
	}

	/**
	 * The command refuses a harness argument that is not the harness of the launcher that runs it, before it starts a
	 * session, because the sessions would run on the launcher's harness and not on the one that the file is for.
	 *
	 * @throws IOException if the test directory cannot be used
	 */
	@Test
	public void refusesOtherHarness() throws IOException
	{
		// Requirement: R-E28
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path project = cleanup.add(Files.createTempDirectory("tier-release-"));
			Path output = project.resolve("codex.json");
			try (TestOptimizerCommandScope<FakeSessionPort> scope = TestOptimizerCommandScope.of(Harness.CLAUDE, project))
			{
				FakeSessionPort sessions = scope.sessions();

				Run run = run(scope, COMMAND, "codex", output.toString(), CONFIRMATION);

				requireThat(run.exit(), "exit").isEqualTo(2);
				requireThat(run.report().path("message").asString(), "message").contains("codex").contains("claude");
				requireThat(sessions.sessions(), "sessions").isEmpty();
				requireThat(Files.exists(output), "outputExists").isFalse();
			}
		}
	}

	/**
	 * The command refuses a wrong number of arguments, an unknown option, an unknown harness and an output file whose
	 * folder does not exist, each as invalid input that names the usage and starts no session.
	 *
	 * @throws IOException if the test directory cannot be used
	 */
	@Test
	public void refusesInvalidArguments() throws IOException
	{
		// Requirement: R-E28
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path project = cleanup.add(Files.createTempDirectory("tier-release-"));
			Path output = project.resolve("claude.json");
			Path orphan = project.resolve("missing-folder").resolve("claude.json");
			String[][] invalid =
				{
					{COMMAND},
					{COMMAND, "claude", CONFIRMATION},
					{COMMAND, "claude", output.toString(), "extra", CONFIRMATION},
					{COMMAND, "claude", output.toString(), CONFIRMATION, "--verbose"},
					{COMMAND, "other", output.toString(), CONFIRMATION},
					{COMMAND, "claude", orphan.toString(), CONFIRMATION}
				};
			for (String[] arguments : invalid)
			{
				try (TestOptimizerCommandScope<FakeSessionPort> scope = TestOptimizerCommandScope.of(Harness.CLAUDE,
					project))
				{
					FakeSessionPort sessions = scope.sessions();

					Run run = run(scope, arguments);

					requireThat(run.exit(), "exit").isEqualTo(2);
					requireThat(run.report().path("status").asString(), "status").isEqualTo("invalid_input");
					requireThat(sessions.sessions(), "sessions").isEmpty();
				}
			}
			requireThat(Files.exists(output), "outputExists").isFalse();
		}
	}

	/**
	 * Returns the names that a Claude credential's evidence gives to an API key, to the bearer token that a proxy takes
	 * in its place and to a helper that prints one.
	 *
	 * @return one row for each name
	 */
	@DataProvider
	public Object[][] claudeApiKeyParts()
	{
		return new Object[][]
			{
				{"ANTHROPIC_API_KEY"},
				{"ANTHROPIC_AUTH_TOKEN"},
				{"apiKeyHelper"}
			};
	}

	/**
	 * A Claude session whose credential is the Claude API key, a bearer token or a helper that prints one is refused
	 * before any session starts, and the refusal names the credential and prints no value.
	 *
	 * @param part the name that the evidence gives the credential
	 * @throws IOException if the test directory cannot be used
	 */
	@Test(dataProvider = "claudeApiKeyParts")
	public void refusesTheClaudeApiKey(String part) throws IOException
	{
		// Requirement: R-E28
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path project = cleanup.add(Files.createTempDirectory("tier-release-"));
			Path output = project.resolve("claude.json");
			try (TestOptimizerCommandScope<FakeSessionPort> scope = TestOptimizerCommandScope.of(Harness.CLAUDE, project))
			{
				FakeSessionPort sessions = scope.sessions();
				sessions.supplyAuthentication(new AuthenticationEvidence(project.toAbsolutePath(), List.of(part)));

				Run run = run(scope, COMMAND, "claude", output.toString(), CONFIRMATION);

				requireThat(run.exit(), "exit").isEqualTo(1);
				requireThat(run.report().path("status").asString(), "status").isEqualTo("refused");
				requireThat(run.report().path("message").asString(), "message").contains(part).contains("API key");
				requireThat(sessions.sessions(), "sessions").isEmpty();
				requireThat(Files.exists(output), "outputExists").isFalse();
			}
		}
	}

	/**
	 * A Claude session whose credential the command cannot see is refused, because the command cannot show that it avoids
	 * the Claude API key.
	 *
	 * @throws IOException if the test directory cannot be used
	 */
	@Test
	public void refusesAnUnseenClaudeCredential() throws IOException
	{
		// Requirement: R-E28
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path project = cleanup.add(Files.createTempDirectory("tier-release-"));
			try (TestOptimizerCommandScope<FakeSessionPort> scope = TestOptimizerCommandScope.of(Harness.CLAUDE, project))
			{
				FakeSessionPort sessions = scope.sessions();

				Run run = run(scope, COMMAND, "claude", project.resolve("claude.json").toString(), CONFIRMATION);

				requireThat(run.exit(), "exit").isEqualTo(1);
				requireThat(run.report().path("message").asString(), "message").contains("Claude API key");
				requireThat(sessions.sessions(), "sessions").isEmpty();
			}
		}
	}

	/**
	 * The command refuses before it starts a session when the session that runs it may not start sessions: a nested
	 * session whose limits allow no more, and a host session that no request server serves.
	 *
	 * @throws IOException if the test directory cannot be used
	 */
	@Test
	public void refusesWhereSessionsCannotStart() throws IOException
	{
		// Requirement: R-E28
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path project = cleanup.add(Files.createTempDirectory("tier-release-"));
			Path output = project.resolve("claude.json");
			try (TestOptimizerCommandScope<FakeSessionPort> nested = TestOptimizerCommandScope.of(Harness.CLAUDE, project);
				TestOptimizerCommandScope<FakeSessionPort> unserved = TestOptimizerCommandScope.of(Harness.CLAUDE, project))
			{
				FakeSessionPort nestedSessions = nested.sessions();
				nested.nestedQuotaRefusal = "The nested session allows no further session.";
				FakeSessionPort unservedSessions = unserved.sessions();
				unserved.refuseLaunches("No request server serves this session.");

				Run nestedRun = run(nested, COMMAND, "claude", output.toString(), CONFIRMATION);
				Run unservedRun = run(unserved, COMMAND, "claude", output.toString(), CONFIRMATION);

				requireThat(nestedRun.exit(), "nestedExit").isEqualTo(2);
				requireThat(nestedRun.report().path("message").asString(), "nestedMessage").
					contains("allows no further session");
				requireThat(unservedRun.exit(), "unservedExit").isEqualTo(1);
				requireThat(unservedRun.report().path("message").asString(), "unservedMessage").
					contains("No request server");
				requireThat(nestedSessions.sessions(), "nestedSessions").isEmpty();
				requireThat(unservedSessions.sessions(), "unservedSessions").isEmpty();
				requireThat(Files.exists(output), "outputExists").isFalse();
			}
		}
	}

	/**
	 * When every problem type finds a tier, the command writes the harness's bundled file, which loads and is complete,
	 * records the digests of the plugin's agent definitions, and reports each pair that it measured, the number of
	 * sessions and the sum of their token usage.
	 *
	 * @throws IOException if the test directory cannot be used
	 */
	@Test
	public void writesTheCompleteMapping() throws IOException
	{
		// Requirement: R-E28
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path project = cleanup.add(Files.createTempDirectory("tier-release-"));
			Path agents = cleanup.add(Files.createTempDirectory(project, "agents-"));
			writeDefinitions(agents, "md");
			Path output = project.resolve("claude.json");
			Map<TierProblemType, AgentTier> passesAt = new EnumMap<>(TierProblemType.class);
			for (TierProblemType problemType : TierProblemType.values())
				passesAt.put(problemType, AgentTier.LOW);
			passesAt.put(TierProblemType.ASSERTION_NEEDS_DECOMPOSITION, AgentTier.MEDIUM);
			passesAt.put(TierProblemType.BLOCKING, AgentTier.HIGH);
			try (TestOptimizerCommandScope<FakeSessionPort> scope = TestOptimizerCommandScope.of(Harness.CLAUDE, project))
			{
				FakeSessionPort sessions = scope.sessions();
				script(scope, sessions, passesAt);
				scope.agentsFolder(agents);
				sessions.supplyAuthentication(new AuthenticationEvidence(project.toAbsolutePath(),
					List.of("CLAUDE_CODE_OAUTH_TOKEN")));

				Run run = run(scope, COMMAND, "claude", output.toString(), CONFIRMATION);

				requireThat(run.exit(), "exit").isEqualTo(0);
				BundledTierMapping mapping = BundledTierMappingJson.read(JSON.readTree(Files.readString(output)));
				requireThat(mapping.harness(), "harness").isEqualTo("claude");
				requireThat(mapping.missing(), "missing").isEmpty();
				requireThat(mapping.tiers(), "tiers").isEqualTo(passesAt);
				requireThat(mapping.definitions(), "definitions").
					isEqualTo(TierMappingDigests.definitionDigests(agents, "md"));
				requireThat(mapping.prompts(), "prompts").isEqualTo(TierMappingDigests.promptDigests());
				JsonNode pairs = run.report().path("pairs");
				requireThat(pairs.size(), "pairs").isEqualTo(TierProblemType.values().length);
				for (JsonNode pair : pairs)
				{
					TierProblemType problemType = problemType(pair.path("problem_type").asString());
					requireThat(pair.path("agent").asString(), "agent").isEqualTo(problemType.role().label());
					requireThat(pair.path("passed").asBoolean(), "passed").isTrue();
					requireThat(pair.path("tier").asString(), "tier").isEqualTo(passesAt.get(problemType).suffix());
				}
				int started = sessions.sessions().size();
				requireThat(run.report().path("sessions").asInt(), "sessions").isEqualTo(started);
				JsonNode tokens = run.report().path("tokens");
				requireThat(tokens.path("input").asLong(), "input").isEqualTo(USAGE.input() * started);
				requireThat(tokens.path("cached_input").asLong(), "cachedInput").isEqualTo(USAGE.cachedInput() * started);
				requireThat(tokens.path("output").asLong(), "output").isEqualTo(USAGE.output() * started);
				requireThat(tokens.path("reasoning_output").asLong(), "reasoningOutput").
					isEqualTo(USAGE.reasoningOutput() * started);
				requireThat(tokens.path("sessions_without_usage").asInt(), "withoutUsage").isEqualTo(0);
				requireThat(run.report().path("authentication").path("parts").get(0).asString(), "part").
					isEqualTo("CLAUDE_CODE_OAUTH_TOKEN");
			}
		}
	}

	/**
	 * When one problem type has no tier that answers every problem type case correctly, the command writes nothing,
	 * leaves a file that already exists as it is, names the problem type and each tier's count, and still reports every
	 * pair that it measured and the cost of the sessions that ran.
	 *
	 * @throws IOException if the test directory cannot be used
	 */
	@Test
	public void writesNothingWhenAProblemTypeHasNoTier() throws IOException
	{
		// Requirement: R-E28
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path project = cleanup.add(Files.createTempDirectory("tier-release-"));
			Path agents = cleanup.add(Files.createTempDirectory(project, "agents-"));
			writeDefinitions(agents, "md");
			Path output = project.resolve("claude.json");
			Files.writeString(output, "earlier file");
			Map<TierProblemType, AgentTier> passesAt = new EnumMap<>(TierProblemType.class);
			for (TierProblemType problemType : TierProblemType.values())
				passesAt.put(problemType, AgentTier.LOW);
			TierProblemType failing = TierProblemType.SELF_RECOVERING;
			passesAt.remove(failing);
			try (TestOptimizerCommandScope<FakeSessionPort> scope = TestOptimizerCommandScope.of(Harness.CLAUDE, project))
			{
				FakeSessionPort sessions = scope.sessions();
				script(scope, sessions, passesAt);
				scope.agentsFolder(agents);
				sessions.supplyAuthentication(new AuthenticationEvidence(project.toAbsolutePath(),
					List.of("CLAUDE_CODE_OAUTH_TOKEN")));

				Run run = run(scope, COMMAND, "claude", output.toString(), CONFIRMATION);

				requireThat(run.exit(), "exit").isEqualTo(1);
				requireThat(Files.readString(output), "output").isEqualTo("earlier file");
				requireThat(run.report().path("message").asString(), "message").
					contains("No tier answered every problem type case of " + failing.label()).contains("low 5 of 6");
				JsonNode pairs = run.report().path("pairs");
				requireThat(pairs.size(), "pairs").isEqualTo(TierProblemType.values().length);
				for (JsonNode pair : pairs)
				{
					requireThat(pair.path("passed").asBoolean(), "passed").
						isEqualTo(!pair.path("problem_type").asString().equals(failing.label()));
				}
				requireThat(run.report().path("sessions").asInt(), "sessions").isEqualTo(sessions.sessions().size());
				requireThat(run.report().path("tokens").path("input").asLong(), "input").
					isEqualTo(USAGE.input() * sessions.sessions().size());
			}
		}
	}

	/**
	 * When every problem type finds a tier, the command also writes the evidence file beside the mapping, which holds for
	 * each problem type the cases that each round ran and, for each tier that ran, its answer to each case and whether
	 * the answer was correct, and nothing else: no credential and no session transcript. The report names the file.
	 *
	 * @throws IOException if the test directory cannot be used
	 */
	@Test
	public void writesTheEvidenceOfTheMeasurement() throws IOException
	{
		// Requirement: R-E28
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path project = cleanup.add(Files.createTempDirectory("tier-release-"));
			Path agents = cleanup.add(Files.createTempDirectory(project, "agents-"));
			writeDefinitions(agents, "md");
			Path output = project.resolve("claude.json");
			Map<TierProblemType, AgentTier> passesAt = new EnumMap<>(TierProblemType.class);
			for (TierProblemType problemType : TierProblemType.values())
				passesAt.put(problemType, AgentTier.LOW);
			passesAt.put(TierProblemType.BLOCKING, AgentTier.MEDIUM);
			try (TestOptimizerCommandScope<FakeSessionPort> scope = TestOptimizerCommandScope.of(Harness.CLAUDE, project))
			{
				FakeSessionPort sessions = scope.sessions();
				script(scope, sessions, passesAt);
				scope.agentsFolder(agents);
				sessions.supplyAuthentication(new AuthenticationEvidence(project.toAbsolutePath(),
					List.of("CLAUDE_CODE_OAUTH_TOKEN")));

				Run run = run(scope, COMMAND, "claude", output.toString(), CONFIRMATION);

				requireThat(run.exit(), "exit").isEqualTo(0);
				Path evidenceFile = evidenceFile(output);
				requireThat(run.report().path("evidence_file").asString(), "evidenceFile").
					isEqualTo(evidenceFile.toString());
				String text = Files.readString(evidenceFile);
				requireThat(text, "text").doesNotContain("CLAUDE_CODE_OAUTH_TOKEN");
				JsonNode evidence = JSON.readTree(text);
				requireThat(new ArrayList<>(evidence.propertyNames()), "fields").
					isEqualTo(List.of("harness", "problem_types"));
				requireThat(evidence.path("harness").asString(), "harness").isEqualTo("claude");
				requireThat(evidence.path("problem_types").size(), "problemTypes").
					isEqualTo(TierProblemType.values().length);
				JsonNode blocking = problemTypeEvidence(evidence, TierProblemType.BLOCKING);
				requireThat(blocking.path("agent").asString(), "agent").
					isEqualTo(TierProblemType.BLOCKING.role().label());
				requireThat(blocking.path("passed").asBoolean(), "passed").isTrue();
				requireThat(blocking.path("tier").asString(), "tier").isEqualTo("medium");
				requireThat(blocking.path("rounds").size(), "rounds").isEqualTo(1);
				JsonNode round = blocking.path("rounds").get(0);
				JsonNode cases = round.path("cases");
				requireThat(cases.size(), "cases").isEqualTo(6);
				JsonNode first = cases.get(0);
				requireThat(first.path("id").asString(), "id").isEqualTo("case-1");
				requireThat(first.path("correct_answer").asString(), "correctAnswer").
					isEqualTo(TierProblemType.BLOCKING.label());
				requireThat(first.path("input").size(), "input").isEqualTo(TierProblemType.BLOCKING.inputNames().size());
				requireThat(first.path("input").path(TierProblemType.BLOCKING.inputNames().iterator().next()).asString(),
					"inputText").contains("case-1");
				JsonNode tiers = round.path("tiers");
				requireThat(tiers.size(), "tiers").isEqualTo(2);
				JsonNode low = tiers.get(0);
				requireThat(low.path("tier").asString(), "lowTier").isEqualTo("low");
				requireThat(low.path("model").asString(), "model").isEqualTo("model-low");
				requireThat(low.path("effort").asString(), "effort").isEqualTo("effort-low");
				JsonNode lowFirst = low.path("answers").get(0);
				requireThat(lowFirst.path("case_id").asString(), "caseId").isEqualTo("case-1");
				requireThat(lowFirst.path("correct_answer").asString(), "expected").
					isEqualTo(TierProblemType.BLOCKING.label());
				requireThat(lowFirst.path("answer").asString(), "answer").
					isEqualTo(TierProblemType.BLOCKING.otherAnswer());
				requireThat(lowFirst.path("correct").asBoolean(), "correct").isFalse();
				requireThat(low.path("answers").size(), "answers").isEqualTo(6);
				JsonNode medium = tiers.get(1);
				requireThat(medium.path("tier").asString(), "mediumTier").isEqualTo("medium");
				for (JsonNode answer : medium.path("answers"))
					requireThat(answer.path("correct").asBoolean(), "mediumCorrect").isTrue();
				JsonNode linter = problemTypeEvidence(evidence, TierProblemType.SELF_RECOVERING);
				requireThat(linter.path("rounds").get(0).path("tiers").size(), "tiersAtLow").isEqualTo(1);
			}
		}
	}

	/**
	 * When a problem type has no tier that answers every problem type case correctly, the command writes the evidence
	 * file anyway, beside the mapping that it does not write. The evidence holds the cases of both rounds, so that the
	 * first round's void case and its replacement can both be read, with every tier's answer to each case, and the
	 * report names the file.
	 *
	 * @throws IOException if the test directory cannot be used
	 */
	@Test
	public void writesEvidenceOfARefusedMapping() throws IOException
	{
		// Requirement: R-E28
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path project = cleanup.add(Files.createTempDirectory("tier-release-"));
			Path agents = cleanup.add(Files.createTempDirectory(project, "agents-"));
			writeDefinitions(agents, "md");
			Path output = project.resolve("claude.json");
			Map<TierProblemType, AgentTier> passesAt = new EnumMap<>(TierProblemType.class);
			for (TierProblemType problemType : TierProblemType.values())
				passesAt.put(problemType, AgentTier.LOW);
			TierProblemType failing = TierProblemType.SELF_RECOVERING;
			passesAt.remove(failing);
			try (TestOptimizerCommandScope<FakeSessionPort> scope = TestOptimizerCommandScope.of(Harness.CLAUDE, project))
			{
				FakeSessionPort sessions = scope.sessions();
				script(scope, sessions, passesAt);
				scope.agentsFolder(agents);
				sessions.supplyAuthentication(new AuthenticationEvidence(project.toAbsolutePath(),
					List.of("CLAUDE_CODE_OAUTH_TOKEN")));

				Run run = run(scope, COMMAND, "claude", output.toString(), CONFIRMATION);

				requireThat(run.exit(), "exit").isEqualTo(1);
				requireThat(Files.exists(output), "outputExists").isFalse();
				Path evidenceFile = evidenceFile(output);
				requireThat(run.report().path("evidence_file").asString(), "evidenceFile").
					isEqualTo(evidenceFile.toString());
				JsonNode evidence = JSON.readTree(Files.readString(evidenceFile));
				requireThat(evidence.path("problem_types").size(), "problemTypes").
					isEqualTo(TierProblemType.values().length);
				JsonNode problemType = problemTypeEvidence(evidence, failing);
				requireThat(problemType.path("passed").asBoolean(), "passed").isFalse();
				requireThat(problemType.path("tier").asString(), "tier").isEqualTo("high");
				JsonNode rounds = problemType.path("rounds");
				requireThat(rounds.size(), "rounds").isEqualTo(2);
				JsonNode firstRound = rounds.get(0);
				requireThat(firstRound.path("cases").get(0).path("id").asString(), "voidCase").isEqualTo("case-1");
				requireThat(firstRound.path("tiers").size(), "firstRoundTiers").isEqualTo(3);
				JsonNode secondRound = rounds.get(1);
				JsonNode replacement = secondRound.path("cases").get(0);
				requireThat(replacement.path("id").asString(), "replacementId").isEqualTo("case-1-r1");
				requireThat(replacement.path("correct_answer").asString(), "replacementAnswer").
					isEqualTo(failing.label());
				requireThat(replacement.path("input").path(failing.inputNames().iterator().next()).asString(),
					"replacementText").contains("replacement");
				requireThat(secondRound.path("cases").size(), "secondRoundCases").isEqualTo(6);
				requireThat(secondRound.path("tiers").size(), "secondRoundTiers").isEqualTo(3);
				for (JsonNode tier : secondRound.path("tiers"))
				{
					JsonNode answers = tier.path("answers");
					requireThat(answers.get(0).path("case_id").asString(), "caseId").isEqualTo("case-1-r1");
					requireThat(answers.get(0).path("answer").asString(), "answer").isEqualTo(failing.otherAnswer());
					requireThat(answers.get(0).path("correct").asBoolean(), "correct").isFalse();
					requireThat(answers.get(1).path("correct").asBoolean(), "secondCorrect").isTrue();
				}
			}
		}
	}

	/**
	 * When the measurement stops before it finishes a problem type, the command replaces the evidence file of an earlier
	 * run, so that no file beside the output describes a run other than the latest one. The evidence names the
	 * problem types that finished, which is none here.
	 *
	 * @throws IOException if the test directory cannot be used
	 */
	@Test
	public void replacesEarlierEvidence() throws IOException
	{
		// Requirement: R-E28
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path project = cleanup.add(Files.createTempDirectory("tier-release-"));
			Path agents = cleanup.add(Files.createTempDirectory(project, "agents-"));
			writeDefinitions(agents, "md");
			Path output = project.resolve("claude.json");
			Path evidenceFile = evidenceFile(output);
			Files.writeString(evidenceFile, "earlier evidence");
			try (TestOptimizerCommandScope<FakeSessionPort> scope = TestOptimizerCommandScope.of(Harness.CLAUDE, project))
			{
				FakeSessionPort sessions = scope.sessions();
				scope.agentsFolder(agents);
				sessions.supplyAuthentication(new AuthenticationEvidence(project.toAbsolutePath(),
					List.of("CLAUDE_CODE_OAUTH_TOKEN")));
				sessions.onStart(session -> session.end(new SessionResult.Failed("The fake session ended.", List.of())));

				Run run = run(scope, COMMAND, "claude", output.toString(), CONFIRMATION);

				requireThat(run.exit(), "exit").isEqualTo(1);
				requireThat(Files.exists(output), "outputExists").isFalse();
				requireThat(run.report().path("evidence_file").asString(), "evidenceFile").
					isEqualTo(evidenceFile.toString());
				JsonNode evidence = JSON.readTree(Files.readString(evidenceFile));
				requireThat(evidence.path("harness").asString(), "harness").isEqualTo("claude");
				requireThat(evidence.path("problem_types").size(), "problemTypes").isEqualTo(0);
			}
		}
	}

	/**
	 * A command that refuses before it starts a session measures nothing, so it writes no evidence file and names none
	 * in its report.
	 *
	 * @throws IOException if the test directory cannot be used
	 */
	@Test
	public void writesNoEvidenceWhenItRefuses() throws IOException
	{
		// Requirement: R-E28
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path project = cleanup.add(Files.createTempDirectory("tier-release-"));
			Path output = project.resolve("claude.json");
			Path evidenceFile = evidenceFile(output);
			Run unconfirmed;
			try (TestOptimizerCommandScope<FakeSessionPort> scope = TestOptimizerCommandScope.of(Harness.CLAUDE, project))
			{
				unconfirmed = run(scope, COMMAND, "claude", output.toString());
			}
			Run apiKey;
			try (TestOptimizerCommandScope<FakeSessionPort> scope = TestOptimizerCommandScope.of(Harness.CLAUDE, project))
			{
				scope.sessions().supplyAuthentication(new AuthenticationEvidence(project.toAbsolutePath(),
					List.of("ANTHROPIC_API_KEY")));
				apiKey = run(scope, COMMAND, "claude", output.toString(), CONFIRMATION);
			}

			requireThat(unconfirmed.exit(), "unconfirmedExit").isEqualTo(2);
			requireThat(apiKey.exit(), "apiKeyExit").isEqualTo(1);
			requireThat(Files.exists(evidenceFile), "evidenceExists").isFalse();
			requireThat(apiKey.report().has("evidence_file"), "reportNamesEvidence").isFalse();
		}
	}

	/**
	 * On Codex the command runs on the login path that Codex sessions already resolve, whatever names its evidence gives,
	 * and records the digests of the {@code toml} definitions of the Codex plugin.
	 *
	 * @throws IOException if the test directory cannot be used
	 */
	@Test
	public void usesTheCodexLogin() throws IOException
	{
		// Requirement: R-E28
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path project = cleanup.add(Files.createTempDirectory("tier-release-"));
			Path agents = cleanup.add(Files.createTempDirectory(project, "agents-"));
			writeDefinitions(agents, "toml");
			Path output = project.resolve("codex.json");
			Map<TierProblemType, AgentTier> passesAt = new EnumMap<>(TierProblemType.class);
			for (TierProblemType problemType : TierProblemType.values())
				passesAt.put(problemType, AgentTier.MEDIUM);
			try (TestOptimizerCommandScope<FakeSessionPort> scope = TestOptimizerCommandScope.of(Harness.CODEX, project))
			{
				FakeSessionPort sessions = scope.sessions();
				script(scope, sessions, passesAt);
				scope.agentsFolder(agents);
				sessions.supplyAuthentication(new AuthenticationEvidence(project.toAbsolutePath(),
					List.of("auth.json")));

				Run run = run(scope, COMMAND, "codex", output.toString(), CONFIRMATION);

				requireThat(run.exit(), "exit").isEqualTo(0);
				BundledTierMapping mapping = BundledTierMappingJson.read(JSON.readTree(Files.readString(output)));
				requireThat(mapping.harness(), "harness").isEqualTo("codex");
				requireThat(mapping.missing(), "missing").isEmpty();
				requireThat(mapping.definitions(), "definitions").
					isEqualTo(TierMappingDigests.definitionDigests(agents, "toml"));
			}
		}
	}

	/**
	 * The command takes the source home of its sessions' login from {@code --home}, as a campaign does, and does not
	 * refuse the option as one that a command without sessions would refuse.
	 *
	 * @throws IOException if the test directory cannot be used
	 */
	@Test
	public void acceptsTheHomeOption() throws IOException
	{
		// Requirement: R-E28
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path project = cleanup.add(Files.createTempDirectory("tier-release-"));
			Path home = cleanup.add(Files.createTempDirectory(project, "source-home-"));
			Path agents = cleanup.add(Files.createTempDirectory(project, "agents-"));
			writeDefinitions(agents, "md");
			Path output = project.resolve("claude.json");
			Map<TierProblemType, AgentTier> passesAt = new EnumMap<>(TierProblemType.class);
			for (TierProblemType problemType : TierProblemType.values())
				passesAt.put(problemType, AgentTier.LOW);
			try (TestOptimizerCommandScope<FakeSessionPort> scope = TestOptimizerCommandScope.of(Harness.CLAUDE, project))
			{
				FakeSessionPort sessions = scope.sessions();
				script(scope, sessions, passesAt);
				scope.agentsFolder(agents);
				sessions.supplyAuthentication(new AuthenticationEvidence(home.toAbsolutePath(),
					List.of("CLAUDE_CODE_OAUTH_TOKEN")));

				Run run = run(scope, COMMAND, "claude", output.toString(), "--home", home.toString(), CONFIRMATION);

				requireThat(run.exit(), "exit").isEqualTo(0);
				requireThat(Files.isRegularFile(output), "outputExists").isTrue();
			}
		}
	}

	/**
	 * Without a replacement of the measurement, the command's contract author writes the problem type cases in a live
	 * session of its own role, under the profile of the contract author agent, and a session that does not complete stops
	 * the command without a file and with the cost of that session reported.
	 *
	 * @throws IOException if the test directory cannot be used
	 */
	@Test
	public void startsTheContractAuthorLive() throws IOException
	{
		// Requirement: R-E28
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path project = cleanup.add(Files.createTempDirectory("tier-release-"));
			Path agents = cleanup.add(Files.createTempDirectory(project, "agents-"));
			writeDefinitions(agents, "md");
			Path output = project.resolve("claude.json");
			try (TestOptimizerCommandScope<FakeSessionPort> scope = TestOptimizerCommandScope.of(Harness.CLAUDE, project))
			{
				FakeSessionPort sessions = scope.sessions();
				scope.agentsFolder(agents);
				TrialProfile author = scope.roleAgents().resolve(RoleAgent.CONTRACT_AUTHOR).profile();
				sessions.supplyAuthentication(new AuthenticationEvidence(project.toAbsolutePath(),
					List.of("CLAUDE_CODE_OAUTH_TOKEN")));
				sessions.onStart(session -> session.end(new SessionResult.Failed("The fake session ended.", List.of())));

				Run run = run(scope, COMMAND, "claude", output.toString(), CONFIRMATION);

				requireThat(run.exit(), "exit").isEqualTo(1);
				requireThat(Files.exists(output), "outputExists").isFalse();
				requireThat(sessions.sessions(), "sessions").size().isEqualTo(1);
				SessionRequest request = sessions.sessions().getFirst().request();
				requireThat(request.role(), "role").isEqualTo(SessionRole.MADE_UP_TRIALS_AUTHOR);
				requireThat(request.profile(), "profile").isEqualTo(author);
				requireThat(run.report().path("message").asString(), "message").contains("contract author session");
				requireThat(run.report().path("sessions").asInt(), "sessionCount").isEqualTo(1);
				requireThat(run.report().path("tokens").path("sessions_without_usage").asInt(), "withoutUsage").
					isEqualTo(1);
			}
		}
	}

	/**
	 * Returns the evidence file that the command writes beside an output file.
	 *
	 * @param output the output file
	 * @return the file, which carries the output file's name and the suffix {@code .evidence.json}
	 */
	private static Path evidenceFile(Path output)
	{
		return output.resolveSibling(output.getFileName() + ".evidence.json");
	}

	/**
	 * Returns the evidence of one problem type.
	 *
	 * @param evidence    the evidence document
	 * @param problemType the problem type
	 * @return the problem type's evidence
	 */
	private static JsonNode problemTypeEvidence(JsonNode evidence, TierProblemType problemType)
	{
		for (JsonNode candidate : evidence.path("problem_types"))
		{
			if (candidate.path("problem_type").asString().equals(problemType.label()))
				return candidate;
		}
		throw new AssertionError("The evidence has no problem type " + problemType.label());
	}

	/**
	 * Returns the problem type that a label names.
	 *
	 * @param label the label
	 * @return the problem type
	 */
	private static TierProblemType problemType(String label)
	{
		return List.of(TierProblemType.values()).stream().filter(candidate -> candidate.label().equals(label)).
			findFirst().orElseThrow();
	}

	/**
	 * Writes the definition file of every tier of every agent that has tiers.
	 *
	 * @param folder    the agents folder
	 * @param extension the extension of the definitions, without the dot
	 * @throws IOException if a file cannot be written
	 */
	private static void writeDefinitions(Path folder, String extension) throws IOException
	{
		for (RoleAgent role : RoleAgent.values())
		{
			if (role.defaultTier().isEmpty())
				continue;
			for (AgentTier tier : AgentTier.values())
			{
				Files.writeString(folder.resolve(role.agentName(tier) + "." + extension), role.agentName(tier),
					StandardCharsets.UTF_8);
			}
		}
	}

	/**
	 * Makes the sessions of a scope answer problem type cases as tiers of given strength would, and the contract author
	 * and the probes of its measurement that fake. Each tier answers the first case wrongly below the tier that its
	 * problem type passes at, and a problem type that passes at no tier gets that wrong answer from every tier.
	 *
	 * @param scope    the scope
	 * @param sessions the scope's session port
	 * @param passesAt the lowest tier that answers every case of a problem type correctly, if there is one
	 * @throws IOException if the agents cannot be defined
	 */
	private static void script(TestOptimizerCommandScope<FakeSessionPort> scope, FakeSessionPort sessions,
		Map<TierProblemType, AgentTier> passesAt) throws IOException
	{
		for (RoleAgent role : RoleAgent.values())
		{
			if (role.defaultTier().isEmpty())
				continue;
			for (AgentTier tier : AgentTier.values())
			{
				scope.roleAgents().define(new RoleAgentResolution(role.agentName(tier), "model-" + tier.suffix(),
					"effort-" + tier.suffix()));
			}
		}
		scope.tierMeasurements((tierSessions, _) -> new TierMeasurement(scope.roleAgents(), tierSessions,
			new ScriptedAuthor(), ScriptedProbe::new));
		sessions.onStart(session ->
		{
			SessionRequest request = session.request();
			String[] turn = request.turns().getFirst().split("\\|");
			TierProblemType problemType = problemType(turn[0]);
			AgentTier tier = List.of(AgentTier.values()).stream().
				filter(candidate -> request.profile().model().equals("model-" + candidate.suffix())).findFirst().
				orElseThrow();
			String answer = correctAnswer(problemType, turn[1]);
			AgentTier passing = passesAt.get(problemType);
			boolean firstCase = turn[1].split("-")[1].equals("1");
			if (firstCase && (passing == null || tier.compareTo(passing) < 0))
				answer = wrongAnswer(problemType, turn[1]);
			Path none = Path.of("none");
			session.end(new SessionResult.Completed(none, List.of(List.of(answer)), none, none,
				request.profile().model(), null, USAGE, List.of(), "none", List.of()));
		});
	}

	/**
	 * Returns the correct answer of a case that {@link ScriptedAuthor} writes: the problem type for the first three cases
	 * and the other answer for the rest, and the same for a replacement of a case.
	 *
	 * @param problemType the problem type
	 * @param caseId      the case's identifier
	 * @return the answer
	 */
	private static String correctAnswer(TierProblemType problemType, String caseId)
	{
		if (Integer.parseInt(caseId.split("-")[1]) <= 3)
			return problemType.label();
		return problemType.otherAnswer();
	}

	/**
	 * Returns the wrong answer of a case.
	 *
	 * @param problemType the problem type
	 * @param caseId      the case's identifier
	 * @return the answer that is not the correct one
	 */
	private static String wrongAnswer(TierProblemType problemType, String caseId)
	{
		if (correctAnswer(problemType, caseId).equals(problemType.label()))
			return problemType.otherAnswer();
		return problemType.label();
	}

	/**
	 * A contract author that writes six cases and a replacement for each void case.
	 */
	private static final class ScriptedAuthor implements ProblemTypeCaseAuthor
	{
		@Override
		public ProblemTypeCases write(TierProblemType problemType)
		{
			return TierMappingFixture.cases(problemType, 6, "");
		}

		@Override
		public List<ProblemTypeCase> replace(TierProblemType problemType, List<ProblemTypeCase> voided)
		{
			List<ProblemTypeCase> replacements = new ArrayList<>();
			for (ProblemTypeCase original : voided)
			{
				replacements.add(TierMappingFixture.problemTypeCase(problemType, original.id() + "-r1",
					original.correctAnswer(), "replacement"));
			}
			return replacements;
		}
	}

	/**
	 * A probe that asks a case by naming it in the turn and reads the session's final message as the answer.
	 */
	private static final class ScriptedProbe implements ProblemTypeProbe
	{
		private final TierProblemType problemType;

		/**
		 * Creates a probe.
		 *
		 * @param problemType the problem type
		 */
		ScriptedProbe(TierProblemType problemType)
		{
			this.problemType = problemType;
		}

		@Override
		public SessionRequest request(TrialProfile profile, ProblemTypeCase problemTypeCase)
		{
			SessionRole role = SessionRole.TRIAL_FAILURE_CLASSIFIER;
			Part part = Part.DEVELOPMENT;
			if (problemType.role() == RoleAgent.ASSERTION_LINTER)
			{
				role = SessionRole.EVALUATOR;
				part = Part.HELD_OUT;
			}
			return new SessionRequest(role, part, Path.of("probe"),
				List.of(problemType.label() + "|" + problemTypeCase.id()), List.of(), Duration.ofMinutes(1), profile);
		}

		@Override
		public String answer(SessionResult.Completed result)
		{
			return result.responses().getLast().getLast();
		}
	}
}
