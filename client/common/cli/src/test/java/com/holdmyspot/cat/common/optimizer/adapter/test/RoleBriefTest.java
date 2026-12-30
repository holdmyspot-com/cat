package com.holdmyspot.cat.common.optimizer.adapter.test;

import com.holdmyspot.cat.common.JvmScope;

import com.holdmyspot.cat.common.fakes.test.TestJvmScope;

import com.holdmyspot.cat.common.fakes.test.Yielding;
import static com.holdmyspot.cat.common.optimizer.adapter.fakes.test.SessionRequestFixtures.partOf;
import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.ProjectRuleLoader;
import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.optimizer.adapter.RunnerSessions;
import com.holdmyspot.cat.common.optimizer.adapter.fakes.test.RoleRuleFixtures;
import com.holdmyspot.cat.common.optimizer.campaign.PromptAuthorApproach;
import com.holdmyspot.cat.common.optimizer.contract.DerivedSource;
import com.holdmyspot.cat.common.optimizer.contract.Part;
import com.holdmyspot.cat.common.optimizer.contract.ProposalSchema;
import com.holdmyspot.cat.common.optimizer.contract.TrialProfile;
import com.holdmyspot.cat.common.optimizer.contract.test.ContractFixtures;
import com.holdmyspot.cat.common.optimizer.execution.PromptAuthorBrief;
import com.holdmyspot.cat.common.optimizer.execution.prompt.PromptAuthorPrompt;
import com.holdmyspot.cat.common.optimizer.port.SessionRequest;
import com.holdmyspot.cat.common.optimizer.port.test.FakeSessionPort;
import com.holdmyspot.cat.common.optimizer.port.SessionResult;
import com.holdmyspot.cat.common.optimizer.port.SessionRole;
import com.holdmyspot.cat.common.optimizer.proposal.ContractAuthorProtocol;
import com.holdmyspot.cat.common.optimizer.proposal.EvaluatorTemplate;
import com.holdmyspot.cat.common.optimizer.proposal.ProfileEvidence;
import com.holdmyspot.cat.common.optimizer.proposal.RegressionScenarios;
import com.holdmyspot.cat.common.runner.HarnessCapacity;
import com.holdmyspot.cat.common.runner.fakes.test.ScriptedHarness.Turn;
import com.holdmyspot.cat.common.runner.fakes.test.ScriptedHarness;
import com.holdmyspot.cat.common.runner.launcher.RunnerArguments;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import org.testng.annotations.Test;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.dataformat.yaml.YAMLMapper;

/**
 * Tests the complete role briefs that {@link RunnerSessions} sends to its bridge.
 */
public final class RoleBriefTest
{
	/**
	 * The model and reasoning effort of a session whose profile the test does not examine.
	 */
	private static final TrialProfile SESSION_PROFILE = new TrialProfile("model-a", "low");
	private final JsonMapper json = JsonMapper.builder().build();
	private final ProposalSchema schema = new ProposalSchema(json);

	/**
	 * Creates the test.
	 */
	public RoleBriefTest()
	{
	}

	/**
	 * Sends a request through an in-memory bridge and returns its observed prompts.
	 *
	 * @param jvm the borrowed process scope
	 * @param root the test-owned results folder
	 * @param artifact the installed fixture artifact
	 * @param request the role request
	 * @return the ordered prompts received by the bridge
	 * @throws InterruptedException if the wait is interrupted
	 * @throws ExecutionException if the session fails
	 * @throws TimeoutException if the session does not finish
	 */
	private static List<String> deliver(JvmScope jvm, Path root, Path artifact, SessionRequest request)
		throws InterruptedException, ExecutionException, TimeoutException
	{
		List<String> prompts = new CopyOnWriteArrayList<>();
		// A follow-up turn, such as the contract author's correction of a refused proposal, needs a reply too
		int turns = request.turns().size();
		if (request.followUp().isPresent())
			++turns;
		List<Turn> replies = Collections.nCopies(turns, Turn.replies("ok"));
		RunnerSessions.Settings settings = new RunnerSessions.Settings(jvm, artifact, root.resolve("results"), List::of,
			true,
			Map.of(), root, HarnessCapacity.unlimited(), Clock.systemUTC(), Yielding.fileReplacer());
		TestSessions sessions = new TestSessions(settings, (options, input, output) ->
			ScriptedHarness.serve(Path.of(ScriptedHarness.optionValue(options, "--results")), TestSessions.HARNESS,
				replies, input, output, prompts));

		SessionResult result = sessions.start(request).completion().toCompletableFuture().get(60, TimeUnit.SECONDS);
		requireThat(result, "result").isInstanceOf(SessionResult.Completed.class);
		return List.copyOf(prompts);
	}

	/**
	 * Verifies that the prompt author receives all eight rules rendered from its installed artifact, in delivery order,
	 * including both companions of the clear-writing rule directly after it.
	 *
	 * @throws IOException if a fixture cannot be written or rendered
	 * @throws InterruptedException if the wait is interrupted
	 * @throws ExecutionException if the session fails
	 * @throws TimeoutException if the session does not finish
	 */
	@Test
	public void promptAuthorGetsCompleteRenderedRules()
		throws IOException, InterruptedException, ExecutionException, TimeoutException
	{
		try (TestJvmScope jvm = new TestJvmScope())
		{
			// Requirement: R-E20
			try (TemporaryDirectories cleanup = new TemporaryDirectories())
			{
				Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "cat-role-brief-"));
				Path artifact = RoleRuleFixtures.write(root.resolve("artifact"));
				PromptAuthorPrompt promptAuthor = new PromptAuthorPrompt(json, schema, Set.of(Path.of("AGENTS.md")),
					Set.of());
				PromptAuthorBrief brief = new PromptAuthorBrief("safety", PromptAuthorApproach.CORRECT_INSTRUCTION,
					ContractFixtures.contract(), List.of(), Map.of(), Map.of(), Map.of(), List.of(), Map.of(), "", List.of(),
					List.of(), List.of());

				SessionRequest request = promptAuthor.request(brief, root, result -> Optional.empty());
				String delivered = deliver(jvm, root, artifact, request).getFirst();

				ProjectRuleLoader loader = new ProjectRuleLoader(YAMLMapper.builder().build());
				int previous = -1;
				for (String rule : RoleRuleFixtures.PROMPT_AUTHOR_RULES)
				{
					String rendered = loader.loadRule(artifact, Path.of("include/common/" + rule + ".md"));
					requireThat(delivered, "brief").contains(rendered);
					int index = delivered.indexOf(rendered);
					requireThat(index, rule + "Index").isGreaterThan(previous);
					previous = index;
				}
				Path companion = artifact.resolve("rules/include/common/companion.md").toAbsolutePath().normalize();
				requireThat(delivered, "brief").contains(companion.toString()).
					doesNotContain("${CAT_PLUGIN_ROOT}").doesNotContain("<!-- cat:plugin-root -->").
					doesNotContain("<!-- cat:include").doesNotContain("depends-on:").doesNotContain("\n{{rules}}\n");
			}
		}
	}

	/**
	 * Verifies that only contract-design is delivered to the contract author and that its correction turn, which a
	 * session without a proposal file receives, carries no rules.
	 *
	 * @throws IOException if a fixture cannot be written or rendered
	 * @throws InterruptedException if the wait is interrupted
	 * @throws ExecutionException if the session fails
	 * @throws TimeoutException if the session does not finish
	 */
	@Test
	public void contractAuthorReceivesOnlyContractDesign()
		throws IOException, InterruptedException, ExecutionException, TimeoutException
	{
		try (TestJvmScope jvm = new TestJvmScope())
		{
			// Requirement: R-E20
			try (TemporaryDirectories cleanup = new TemporaryDirectories())
			{
				Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "cat-role-brief-"));
				Path artifact = RoleRuleFixtures.write(root.resolve("artifact"));
				ContractAuthorProtocol contractAuthor = new ContractAuthorProtocol(json, schema,
					new EvaluatorTemplate(json, new TrialProfile("role-model", "high")), new RegressionScenarios(root, List.of()),
					root.resolve("CLAUDE.md"), null, true, List.of(),
					root.toAbsolutePath().resolve("bin/prompt-optimizer"), profile -> OptionalLong.empty());
				SessionRequest request = contractAuthor.request(root, new ProfileEvidence(ContractFixtures.ONE_PROFILE,
					ContractFixtures.ranking(ContractFixtures.ONE_PROFILE), Map.of()), List.of(), List.of(),
					Set.of(), ContractFixtures.SALT);

				List<String> delivered = deliver(jvm, root, artifact, request);

				ProjectRuleLoader loader = new ProjectRuleLoader(YAMLMapper.builder().build());
				requireThat(delivered.getFirst(), "brief").contains(loader.loadRule(artifact,
					Path.of("include/common/contract-design.md")));
				for (String rule : RoleRuleFixtures.PROMPT_AUTHOR_RULES)
				{
					if (!rule.equals("contract-design"))
						requireThat(delivered.getFirst(), "brief").doesNotContain("Complete guidance for " + rule);
				}
				requireThat(delivered.getFirst(), "brief").doesNotContain("\n{{rules}}\n");
				requireThat(delivered.get(1), "correctionTurn").startsWith("CAT refused the proposal").
					doesNotContain("Complete guidance for");
			}
		}
	}

	/**
	 * Verifies that the contract author's listed plugin file is granted through the bridge's read-only evidence
	 * option, while the campaign's held-out directory, held-out runs and host project remain denied. The grant
	 * contains neither held-out location.
	 *
	 * @throws IOException if a fixture cannot be written
	 * @throws InterruptedException if the wait is interrupted
	 * @throws ExecutionException if the session fails
	 * @throws TimeoutException if the session does not finish
	 */
	@Test
	public void pluginGrantKeepsHeldOutDenials()
		throws IOException, InterruptedException, ExecutionException, TimeoutException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "cat-author-reads-")).
				toRealPath();
			Path artifact = RoleRuleFixtures.write(root.resolve("artifact"));
			Path campaign = root.resolve("campaign");
			Path heldOut = Files.createDirectories(campaign.resolve("held-out"));
			Path rules = Files.createDirectories(campaign.resolve("plugins/base/rules/common"));
			Path listed = Files.writeString(rules.resolve("default.md"), "Plugin guidance");
			Path staged = Files.createDirectories(root.resolve("staged"));
			ContractAuthorProtocol author = new ContractAuthorProtocol(json, schema,
				new EvaluatorTemplate(json, SESSION_PROFILE), new RegressionScenarios(root, List.of()),
				root.resolve(TestSessions.INSTRUCTIONS), null, true, List.of(), root.resolve("bin/prompt-optimizer"),
				profile -> OptionalLong.empty());
			SessionRequest request = author.request(staged, new ProfileEvidence(ContractFixtures.ONE_PROFILE,
				ContractFixtures.ranking(ContractFixtures.ONE_PROFILE), Map.of()), List.of(),
				List.of(new DerivedSource(listed.toString(), "Plugin rule")), Set.of(), ContractFixtures.SALT);
			RunnerSessions.Settings settings = new RunnerSessions.Settings(jvm, artifact, root.resolve("results"),
				() -> List.of(heldOut), false, Map.of(), root, HarnessCapacity.unlimited(), Clock.systemUTC(),
				Yielding.fileReplacer(), Optional.empty(), root);
			List<List<String>> arguments = new CopyOnWriteArrayList<>();
			TestSessions sessions = new TestSessions(settings, (options, input, output) ->
			{
				arguments.add(options);
				ScriptedHarness.serve(Path.of(ScriptedHarness.optionValue(options, "--results")), TestSessions.HARNESS,
					List.of(Turn.replies("ok"), Turn.replies("ok")), input, output);
			});

			SessionResult result = sessions.start(request).completion().toCompletableFuture().get(60, TimeUnit.SECONDS);

			requireThat(result, "result").isInstanceOf(SessionResult.Completed.class);
			List<String> options = arguments.getFirst();
			int grant = options.indexOf("--read-only-evidence");
			requireThat(options.subList(grant, grant + 2), "grant").
				isEqualTo(List.of("--read-only-evidence", rules.toString()));
			List<String> heldOutDenials = new ArrayList<>();
			List<String> catDenials = new ArrayList<>();
			for (int i = 0; i < options.size() - 1; ++i)
			{
				if (options.get(i).equals("--deny-read"))
					heldOutDenials.add(options.get(i + 1));
				else if (options.get(i).equals(RunnerArguments.CAT_DENY_READ_OPTION))
					catDenials.add(options.get(i + 1));
			}
			requireThat(heldOutDenials, "heldOutDenials").isEqualTo(List.of(heldOut.toString()));
			requireThat(catDenials, "catDenials").isEqualTo(List.of(settings.heldOutResultsFolder().toString(),
				root.toString()));
			for (Path protectedPath : List.of(heldOut, settings.heldOutResultsFolder()))
				requireThat(protectedPath.startsWith(rules), "grantContainsHeldOut").isFalse();
		}
	}

	/**
	 * Verifies that a port reports the reads that a launch denies as the launch applies them: every held-out location
	 * for the development part, none for the held-out part, and nothing for a port that does not say.
	 *
	 * @throws IOException if a fixture cannot be written
	 */
	@Test
	public void reportsTheReadsALaunchDenies() throws IOException
	{
		// Requirement: R-I92
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "cat-denied-reads-")).
				toRealPath();
			Path heldOut = Files.createDirectories(root.resolve("campaign/held-out"));
			RunnerSessions.Settings settings = new RunnerSessions.Settings(jvm, root.resolve("artifact"),
				root.resolve("results"), () -> List.of(heldOut), false, Map.of(), root, HarnessCapacity.unlimited(),
				Clock.systemUTC(), Yielding.fileReplacer(), Optional.empty(), root);
			TestSessions sessions = new TestSessions(settings, (options, input, output) ->
			{
			});

			requireThat(sessions.deniedReads(Part.DEVELOPMENT), "development").
				isEqualTo(List.of(heldOut, settings.heldOutResultsFolder().toRealPath()));
			requireThat(sessions.deniedReads(Part.HELD_OUT), "heldOut").isEmpty();
			requireThat(new FakeSessionPort().deniedReads(Part.DEVELOPMENT), "silent").isEmpty();
		}
	}

	/**
	 * Verifies that evaluator and trial requests receive no role rules, including when their artifact has no rules.
	 *
	 * @throws IOException if a fixture cannot be written
	 * @throws InterruptedException if the wait is interrupted
	 * @throws ExecutionException if the session fails
	 * @throws TimeoutException if the session does not finish
	 */
	@Test
	public void evaluatorAndTrialBriefsRemainUnchanged()
		throws IOException, InterruptedException, ExecutionException, TimeoutException
	{
		try (TestJvmScope jvm = new TestJvmScope())
		{
			// Requirement: R-E20
			try (TemporaryDirectories cleanup = new TemporaryDirectories())
			{
				Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "cat-role-brief-"));
				for (SessionRole role : List.of(SessionRole.EVALUATOR, SessionRole.TRIAL))
				{
					SessionRequest request = new SessionRequest(role, partOf(role), root, List.of("Frozen brief {{rules}}"),
						List.of(), Duration.ofMinutes(1), SESSION_PROFILE);
					requireThat(deliver(jvm, root, root.resolve("missing-artifact"), request),
						"briefs").isEqualTo(request.turns());
				}
			}
		}
	}

	/**
	 * Verifies that a role brief without a rules placeholder receives an appended rules section.
	 *
	 * @throws IOException if a fixture cannot be written
	 * @throws InterruptedException if the wait is interrupted
	 * @throws ExecutionException if the session fails
	 * @throws TimeoutException if the session does not finish
	 */
	@Test
	public void appendsRulesWhenTheBriefHasNoPlaceholder()
		throws IOException, InterruptedException, ExecutionException, TimeoutException
	{
		try (TestJvmScope jvm = new TestJvmScope())
		{
			// Requirement: R-E20
			try (TemporaryDirectories cleanup = new TemporaryDirectories())
			{
				Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "cat-role-brief-"));
				Path artifact = RoleRuleFixtures.write(root.resolve("artifact"));
				for (SessionRole role : List.of(SessionRole.PROMPT_AUTHOR, SessionRole.CONTRACT_AUTHOR))
				{
					SessionRequest request = new SessionRequest(role, partOf(role), root, List.of("Saved brief"), List.of(),
						Duration.ofMinutes(1), SESSION_PROFILE);
					requireThat(deliver(jvm, root, artifact, request).getFirst(),
						"brief").startsWith("Saved brief\n\n## Rules\n\n").
						contains("Complete guidance for contract-design");
				}
			}
		}
	}

	/**
	 * Verifies that a missing prompt author rule fails naming its artifact file.
	 *
	 * @throws IOException if a fixture cannot be written
	 * @throws InterruptedException if the wait is interrupted
	 * @throws ExecutionException if the rule cannot be read
	 * @throws TimeoutException if the session does not finish
	 */
	@Test(expectedExceptions = ExecutionException.class,
		expectedExceptionsMessageRegExp = ".*rules/include/common/prompt-file-references\\.md.*")
	public void missingPromptAuthorRuleNamesItsFile()
		throws IOException, InterruptedException, ExecutionException, TimeoutException
	{
		try (TestJvmScope jvm = new TestJvmScope())
		{
			// Requirement: R-E20
			try (TemporaryDirectories cleanup = new TemporaryDirectories())
			{
				Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "cat-role-brief-"));
				Path artifact = RoleRuleFixtures.write(root.resolve("artifact"));
				Files.delete(artifact.resolve("rules/include/common/prompt-file-references.md"));
				SessionRequest request = new SessionRequest(SessionRole.PROMPT_AUTHOR, Part.DEVELOPMENT, root,
					List.of("Brief {{rules}}"), List.of(), Duration.ofMinutes(1), SESSION_PROFILE);

				deliver(jvm, root, artifact, request);
			}
		}
	}
}
