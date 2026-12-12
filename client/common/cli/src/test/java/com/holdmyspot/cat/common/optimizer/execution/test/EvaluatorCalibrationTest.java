package com.holdmyspot.cat.common.optimizer.execution.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static org.testng.Assert.expectThrows;

import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.optimizer.campaign.Verdict;
import com.holdmyspot.cat.common.optimizer.contract.TestCase;
import com.holdmyspot.cat.common.optimizer.execution.AssertionRewrite;
import com.holdmyspot.cat.common.optimizer.execution.EvaluatorSelection;
import com.holdmyspot.cat.common.optimizer.execution.EvaluatorSelectionResult;
import com.holdmyspot.cat.common.optimizer.execution.EvaluatorTrial;
import com.holdmyspot.cat.common.optimizer.execution.EvaluatorTrialsJob;
import com.holdmyspot.cat.common.optimizer.execution.EvaluatorTrialsProtocol;
import com.holdmyspot.cat.common.optimizer.execution.ParallelWindow;
import com.holdmyspot.cat.common.optimizer.execution.SelectionHarness;
import com.holdmyspot.cat.common.optimizer.execution.SelectionSessions;
import com.holdmyspot.cat.common.optimizer.port.AssertionEvaluatorTiers;
import com.holdmyspot.cat.common.optimizer.port.SessionRequest;
import com.holdmyspot.cat.common.optimizer.port.SessionRole;
import org.testng.annotations.Test;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Tests how evaluator selection tunes an evaluated assertion on its assertion tuning trials, the cheapest assertion
 * evaluator tier first, with fake sessions.
 */
public final class EvaluatorCalibrationTest
{
	private static final String LOW = "model-low";
	private static final String MEDIUM = "model-medium";
	private static final String HIGH = "model-high";
	private static final String XHIGH = "model-xhigh";
	private final SelectionFixture fixture = new SelectionFixture();

	/**
	 * Creates the test.
	 */
	public EvaluatorCalibrationTest()
	{
	}

	/**
	 * Verifies that an evaluator trial's expected verdict is the one that its author wrote it with, and that a cheapest
	 * tier that always passes never changes one.
	 *
	 * @throws IOException if a session or a directory fails
	 * @throws InterruptedException if the operation is interrupted
	 */
	@Test
	public void alwaysPassingTierKeepsExpectedVerdicts() throws IOException, InterruptedException
	{
		// Requirement: R-L26
		SelectionScript script = new SelectionScript(fixture, _ -> "pass",
			rewriting -> SelectionScript.rewriteAll(fixture, rewriting));
		EvaluatorSelectionResult result = select(script);

		Map<Integer, String> authored = new HashMap<>();
		for (int i = 0; i < SelectionFixture.TRIALS; ++i)
			authored.put(i, SelectionFixture.expected(i));
		requireThat(result.trials(), "trials").size().isEqualTo(SelectionFixture.TRIALS);
		for (EvaluatorTrial trial : result.trials())
		{
			int number = Integer.parseInt(trial.id().substring(1));
			requireThat(trial.expectedVerdict().name().toLowerCase(java.util.Locale.ROOT), "expected(" + trial.id() + ")").
				isEqualTo(authored.get(number));
		}
		requireThat(only(result).changes().stream().map(change -> change.settlement().kind()).distinct().toList(),
			"settlementKinds").isEqualTo(List.of(AssertionRewrite.Kind.REWRITE));
	}

	/**
	 * Verifies that the loop over assertion tuning trials starts no xhigh-tier evaluator session, that no xhigh-tier
	 * verdict sets or changes an expected verdict, and that the cheapest tier is tried first.
	 *
	 * @throws IOException if a session or a directory fails
	 * @throws InterruptedException if the operation is interrupted
	 */
	@Test
	public void loopStartsNoXhighEvaluatorSession() throws IOException, InterruptedException
	{
		// Requirement: R-L26
		SelectionScript script = new SelectionScript(fixture, evaluation -> disagreeOnFirstThree(evaluation, true),
			rewriting -> SelectionScript.rewriteAll(fixture, rewriting));
		EvaluatorSelectionResult result = select(script);

		List<String> models = SelectionFixture.evaluatorModels(script.requests);
		requireThat(new LinkedHashSet<>(models), "tiersEvaluated").isEqualTo(new LinkedHashSet<>(List.of(LOW, MEDIUM,
			HIGH)));
		requireThat(models.getFirst(), "firstTier").isEqualTo(LOW);
		requireThat(only(result).evaluator().agent(), "evaluator").isEqualTo(AssertionEvaluatorTiers.XHIGH_AGENT);
		for (EvaluatorTrial trial : result.trials())
		{
			int number = Integer.parseInt(trial.id().substring(1));
			requireThat(trial.expectedVerdict().name().toLowerCase(java.util.Locale.ROOT), "expected(" + trial.id() + ")").
				isEqualTo(SelectionFixture.expected(number));
		}
	}

	/**
	 * Verifies that the rewrite session settles a disagreement by rewriting the text, changing the expected verdict
	 * or marking the trial faulty, that each settlement is recorded with its reason, and that the session receives every
	 * assertion tuning trial.
	 *
	 * @throws IOException if a session or a directory fails
	 * @throws InterruptedException if the operation is interrupted
	 */
	@Test
	public void rewriteSessionSettlesEachDisagreement() throws IOException, InterruptedException
	{
		// Requirement: R-L26
		SelectionScript script = new SelectionScript(fixture, evaluation ->
		{
			String expected = SelectionFixture.expectedOf(evaluation.trial());
			// Trial 0 reads as the opposite until the text changes; trials 1 and 2 read as the opposite throughout
			if (evaluation.trial() == 0 && evaluation.version() == 0 || evaluation.trial() == 1 ||
				evaluation.trial() == 2)
			{
				return opposite(expected);
			}
			return expected;
		}, rewriting ->
		{
			ObjectNode message = fixture.json.createObjectNode();
			message.put("assertion_text", "The answer has at most 3 sentences, version 1.");
			message.putArray("measurable_conditions").addObject().put("degree_word", "short").
				put("condition", "at most 3 sentences");
			ArrayNode settlements = message.putArray("settlements");
			settlements.addObject().put("trial_id", "t0").put("settlement", "rewrite").put("reason", "Text was loose.");
			settlements.addObject().put("trial_id", "t1").put("settlement", "change_expected_verdict").
				put("reason", "The trial was built wrong.");
			settlements.addObject().put("trial_id", "t2").put("settlement", "faulty").
				put("reason", "The requirement does not decide it.");
			return fixture.json.writeValueAsString(message);
		});
		EvaluatorSelectionResult result = select(script);

		requireThat(script.rewrites(), "rewrites").isEqualTo(1);
		requireThat(only(result).evaluator().model(), "evaluator").isEqualTo(LOW);
		requireThat(only(result).reason(), "reason").isNull();
		requireThat(only(result).assertionText(), "assertionText").
			isEqualTo("The answer has at most 3 sentences, version 1.");
		requireThat(only(result).rewrites().size(), "rewriteCount").isEqualTo(1);
		requireThat(only(result).rewrites().getFirst().before(), "before").isEqualTo(SelectionFixture.ORIGINAL_TEXT);
		requireThat(only(result).rewrites().getFirst().measurableConditions().getFirst().condition(), "condition").
			isEqualTo("at most 3 sentences");
		requireThat(only(result).changes().stream().map(change -> change.settlement().trialId()).toList(), "changed").
			isEqualTo(List.of("t0", "t1", "t2"));
		requireThat(only(result).changes().stream().map(change -> change.settlement().reason()).toList(), "reasons").
			isEqualTo(List.of("Text was loose.", "The trial was built wrong.", "The requirement does not decide it."));
		requireThat(result.trials().size(), "remaining").isEqualTo(SelectionFixture.TRIALS - 1);
		EvaluatorTrial changed = trial(result, "t1");
		Verdict flipped = Verdict.FAIL;
		if (opposite(SelectionFixture.expected(1)).equals("pass"))
			flipped = Verdict.PASS;
		requireThat(changed.expectedVerdict(), "t1").isEqualTo(flipped);
		requireThat(trial(result, "t0").expectedVerdict().name().toLowerCase(java.util.Locale.ROOT), "t0").
			isEqualTo(SelectionFixture.expected(0));

		String request = script.requests(SessionRole.ASSERTION_REWRITER).getFirst().turns().getFirst();
		for (int i = 0; i < SelectionFixture.TRIALS; ++i)
			requireThat(request, "rewriteRequest").contains("[t" + i + "] Reply");
		requireThat(request, "rewriteRequest").contains(SelectionFixture.ORIGINAL_TEXT);
	}

	/**
	 * Verifies that the cheapest tier evaluates each assertion tuning trial twice in two sessions, that a trial agrees
	 * when both verdicts equal its expected verdict, and that two different verdicts make a disagreement.
	 *
	 * @throws IOException if a session or a directory fails
	 * @throws InterruptedException if the operation is interrupted
	 */
	@Test
	public void cheapestTierEvaluatesEachTrialTwice() throws IOException, InterruptedException
	{
		// Requirement: R-L26
		SelectionScript script = new SelectionScript(fixture, evaluation ->
		{
			String expected = SelectionFixture.expectedOf(evaluation.trial());
			// The second session of trial 3 differs, so trial 3 disagrees although the first verdict equals the expected
			if (evaluation.trial() == 3 && evaluation.version() == 0 && evaluation.session() == 1)
				return opposite(expected);
			return expected;
		}, rewriting ->
		{
			requireThat(rewriting.disagreements(), "disagreements").isEqualTo(List.of(3));
			ObjectNode message = fixture.json.createObjectNode();
			message.putNull("assertion_text");
			message.putArray("measurable_conditions");
			message.putArray("settlements").addObject().put("trial_id", "t3").put("settlement", "faulty").
				put("reason", "The two evaluator sessions read it differently.");
			return fixture.json.writeValueAsString(message);
		});
		EvaluatorSelectionResult result = select(script);

		List<String> models = SelectionFixture.evaluatorModels(script.requests);
		requireThat(models.stream().distinct().toList(), "tiers").isEqualTo(List.of(LOW));
		// Two sessions for each assertion tuning trial, and one for each of the 59 trials of assertion certification
		requireThat(models.size(), "evaluatorSessions").isEqualTo(2 * SelectionFixture.TRIALS + 59);
		requireThat(script.rewrites(), "rewrites").isEqualTo(1);
		requireThat(only(result).evaluator().model(), "evaluator").isEqualTo(LOW);
		requireThat(result.trials().size(), "remaining").isEqualTo(SelectionFixture.TRIALS - 1);
	}

	/**
	 * Verifies that a rewrite that does not reduce the disagreements is never followed by another, that the next tier
	 * then evaluates the same assertion tuning trials under the text as it stands, and rewrites it once by itself, and
	 * that the setting falls back to the xhigh-tier evaluator with the reason only when no earlier tier passes.
	 *
	 * @throws IOException if a session or a directory fails
	 * @throws InterruptedException if the operation is interrupted
	 */
	@Test
	public void unreducedRewriteIsNeverRequested() throws IOException, InterruptedException
	{
		// Requirement: R-L26
		SelectionScript script = new SelectionScript(fixture, evaluation -> disagreeOnFirstThree(evaluation, true),
			rewriting -> SelectionScript.rewriteAll(fixture, rewriting));
		EvaluatorSelectionResult result = select(script);

		// Each tier makes one rewrite, which leaves three disagreements, so it makes no second. The next tier starts from
		// the text that the cheaper tier ended on
		requireThat(script.rewrites(), "rewrites").isEqualTo(3);
		requireThat(script.requests(SessionRole.EVALUATOR_TRIALS_AUTHOR).size(), "authorSessions").isEqualTo(1);
		requireThat(only(result).evaluator().agent(), "evaluator").isEqualTo(AssertionEvaluatorTiers.XHIGH_AGENT);
		requireThat(only(result).reason(), "reason").isEqualTo(EvaluatorSelection.NO_CHEAPER_TIER_PASSED);
		requireThat(only(result).disagreements().stream().map(record -> record.trial().id()).toList(), "disagreements").
			isEqualTo(List.of("t0", "t1", "t2"));
		List<String> models = SelectionFixture.evaluatorModels(script.requests);
		requireThat(models.stream().filter(LOW::equals).count(), "lowSessions").isGreaterThan(0L);
		requireThat(models.stream().filter(MEDIUM::equals).count(), "mediumSessions").isGreaterThan(0L);
		requireThat(models.stream().filter(HIGH::equals).count(), "highSessions").isGreaterThan(0L);
		requireThat(models.contains(XHIGH), "xhighSession").isFalse();
	}

	/**
	 * Verifies that a seventh rewrite is never requested, and that the next tier evaluates the assertion's text as it
	 * stands, with the same assertion tuning trials, and certifies when it agrees. No tier but the cheapest rewrites.
	 *
	 * @throws IOException if a session or a directory fails
	 * @throws InterruptedException if the operation is interrupted
	 */
	@Test
	public void noSeventhRewriteIsRequested() throws IOException, InterruptedException
	{
		// Requirement: R-L26
		// Under version v of the text, the cheapest tier disagrees on the ten trials whose number is at least v, and
		// every other tier agrees
		SelectionScript script = new SelectionScript(fixture, evaluation ->
		{
			String expected = SelectionFixture.expectedOf(evaluation.trial());
			if (evaluation.model().equals(LOW) && evaluation.trial() >= evaluation.version() && evaluation.trial() < 10)
				return opposite(expected);
			return expected;
		}, rewriting -> SelectionScript.rewriteAll(fixture, rewriting));
		EvaluatorSelectionResult result = select(script);

		requireThat(script.rewrites(), "rewrites").isEqualTo(EvaluatorSelection.MAXIMUM_REWRITES);
		requireThat(only(result).evaluator().model(), "evaluator").isEqualTo(MEDIUM);
		requireThat(only(result).reason(), "reason").isNull();
		requireThat(only(result).assertionText(), "assertionText").contains("version 6");
		requireThat(result.trials().size(), "trials").isEqualTo(SelectionFixture.TRIALS);
		List<SessionRequest> mediumRequests = script.requests.stream().filter(request ->
			request.role() == SessionRole.EVALUATOR && request.profile().model().equals(MEDIUM)).toList();
		requireThat(mediumRequests.size(), "mediumSessions").isEqualTo(2 * SelectionFixture.TRIALS + 59);
		for (SessionRequest request : mediumRequests)
			requireThat(request.turns().getFirst(), "mediumRequest").contains("version 6");
	}

	/**
	 * Verifies that the session which writes assertion tuning trials receives no held-out test case, and that neither
	 * the author's sessions nor the evaluator's name a held-out test case.
	 *
	 * @throws IOException if a session or a directory fails
	 * @throws InterruptedException if the operation is interrupted
	 */
	@Test
	public void tuningSessionSeesNoHeldOutCase() throws IOException, InterruptedException
	{
		// Requirement: R-L26
		SelectionScript script = new SelectionScript(fixture, evaluation -> disagreeOnFirstThree(evaluation, false),
			rewriting -> SelectionScript.rewriteAll(fixture, rewriting));
		select(script);

		List<TestCase> heldOut = fixture.heldOutCases();
		requireThat(heldOut, "heldOut").isNotEmpty();
		requireThat(fixture.developmentCases(), "development").isNotEmpty();
		SessionRequest writer = script.requests(SessionRole.EVALUATOR_TRIALS_AUTHOR).getFirst();
		requireThat(writer.part().name(), "part").isEqualTo("DEVELOPMENT");
		for (SessionRequest request : script.requests.stream().filter(r -> r.role() != SessionRole.EVALUATOR).toList())
		{
			String turn = request.turns().getFirst();
			for (TestCase testCase : heldOut)
				requireThat(turn, "turnOf" + request.role()).doesNotContain(testCase.expectedOutcome());
			for (TestCase testCase : fixture.developmentCases())
				requireThat(turn, "turnOf" + request.role()).contains(testCase.expectedOutcome());
		}
	}

	/**
	 * Verifies that the session that writes trials of assertion certification receives no assertion tuning trial and no
	 * rewrite history: its request holds the frozen text and the assertion alone.
	 *
	 * @throws IOException if a session or a directory fails
	 * @throws InterruptedException if the operation is interrupted
	 */
	@Test
	public void trialSessionSeesNoTuningTrial() throws IOException, InterruptedException
	{
		// Requirement: R-L26
		SelectionScript script = new SelectionScript(fixture, evaluation -> disagreeOnFirstThree(evaluation, false),
			rewriting -> SelectionScript.rewriteAll(fixture, rewriting));
		EvaluatorSelectionResult result = select(script);
		requireThat(only(result).rewrites(), "rewrites").isNotEmpty();

		EvaluatorTrialsProtocol protocol = new EvaluatorTrialsProtocol(fixture.json);
		SessionRequest request = protocol.request(Path.of("author"), SelectionFixture.AUTHORING,
			EvaluatorTrialsJob.ASSERTION_CERTIFICATION, fixture.evaluated(only(result).assertionText(),
				com.holdmyspot.cat.common.optimizer.contract.EvidenceScope.RESPONSE), fixture.test,
			fixture.developmentCases());
		String turn = request.turns().getFirst();
		requireThat(request.role(), "role").isEqualTo(SessionRole.EVALUATOR_TRIALS_AUTHOR);
		requireThat(turn, "turn").contains(only(result).assertionText()).contains("exactly 59 evaluator trials").
			doesNotContain(SelectionFixture.ORIGINAL_TEXT);
		for (EvaluatorTrial trial : result.trials())
			requireThat(turn, "turn").doesNotContain(trial.intent()).doesNotContain(trial.responses().getFirst().getFirst());
		for (EvaluatorSelectionResult.Change change : only(result).changes())
			requireThat(turn, "turn").doesNotContain(change.settlement().reason());
	}

	/**
	 * Verifies that the assertion tuning trials are written once, that each requested harness's cheapest tier starts
	 * from the user's text, that only its own disagreements feed its rewrite session, and that the evaluator of each
	 * harness reads its own text.
	 *
	 * @throws IOException          if a session or a directory fails
	 * @throws InterruptedException if the operation is interrupted
	 */
	@Test
	public void harnessesRewriteFromOwnDisagreements() throws IOException, InterruptedException
	{
		// Requirement: R-L26
		// Under the original text, claude's cheapest tier disagrees on trials 0 and 1 and codex's on trials 2 and 3
		List<List<Integer>> rewritten = new ArrayList<>();
		SelectionScript script = new SelectionScript(fixture, evaluation ->
		{
			String expected = SelectionFixture.expectedOf(evaluation.trial());
			if (evaluation.version() > 0)
				return expected;
			if (evaluation.model().startsWith("claude") && evaluation.trial() < 2 ||
				evaluation.model().startsWith("codex") && evaluation.trial() >= 2 && evaluation.trial() < 4)
			{
				return opposite(expected);
			}
			return expected;
		}, rewriting ->
		{
			rewritten.add(rewriting.disagreements());
			return SelectionScript.rewriteAll(fixture, rewriting);
		});
		Map<String, List<SessionRequest>> ran = new HashMap<>();
		EvaluatorSelectionResult result = selectIn(script, root -> List.of(
			fixture.harness("claude", SelectionFixture.tiersOf("claude"), recording(script, ran, "claude"), root),
			fixture.harness("codex", SelectionFixture.tiersOf("codex"), recording(script, ran, "codex"), root)));

		// One session writes the assertion tuning trials, and each harness has one that writes its assertion certification
		requireThat(script.requests(SessionRole.EVALUATOR_TRIALS_AUTHOR).size(), "authorSessions").isEqualTo(3);
		requireThat(script.rewrites(), "rewrites").isEqualTo(2);
		requireThat(rewritten, "rewrittenFrom").isEqualTo(List.of(List.of(0, 1), List.of(2, 3)));
		requireThat(result.harnesses().stream().map(EvaluatorSelectionResult.HarnessSelection::harness).toList(),
			"harnesses").isEqualTo(List.of("claude", "codex"));
		for (EvaluatorSelectionResult.HarnessSelection harness : result.harnesses())
		{
			requireThat(harness.evaluator().agent(), harness.harness()).isEqualTo("assertion-evaluator-low");
			requireThat(harness.reason(), harness.harness() + "Reason").isNull();
			requireThat(harness.rewrites().size(), harness.harness() + "Rewrites").isEqualTo(1);
			requireThat(harness.assertionText(), harness.harness() + "Text").
				isEqualTo("The answer has at most 3 sentences, version 1.");
			// The wording sensitivity check's sessions read altered texts, which are not the evaluator's text
			List<String> turns = ran.get(harness.harness()).stream().map(request -> request.turns().getFirst()).
				filter(turn -> !turn.contains("Altered condition") && !turn.contains("altered text for each condition")).
				toList();
			// Each evaluator reads the original text before its rewrite and the rewritten text after it, and no other. After
			// it, it reads each assertion tuning trial twice and each of the 59 trials of assertion certification once
			requireThat(turns.stream().filter(turn -> turn.contains("version 1")).count(), harness.harness() + "Rewritten").
				isEqualTo(2L * SelectionFixture.TRIALS + 59);
			requireThat(turns.stream().filter(turn -> turn.contains(SelectionFixture.ORIGINAL_TEXT)).count(),
				harness.harness() + "Original").isEqualTo(2L * SelectionFixture.TRIALS);
		}
		for (String name : List.of("claude", "codex"))
		{
			for (SessionRequest request : ran.get(name))
				requireThat(request.profile().model(), "modelOf" + name).startsWith(name + "-");
		}
	}

	/**
	 * Verifies that a rewrite that one harness's tier needs does not reach a harness whose cheapest tier agrees: that
	 * harness keeps the user's text and its cheapest tier.
	 *
	 * @throws IOException          if a session or a directory fails
	 * @throws InterruptedException if the operation is interrupted
	 */
	@Test
	public void agreeingHarnessIgnoresAnotherRewrite() throws IOException, InterruptedException
	{
		// Requirement: R-L26
		// Claude's cheapest tier disagrees on trial 0 under the original text only. Codex's agrees with every text.
		SelectionScript script = new SelectionScript(fixture, evaluation ->
		{
			String expected = SelectionFixture.expectedOf(evaluation.trial());
			if (evaluation.model().equals("claude-low") && evaluation.trial() == 0 && evaluation.version() == 0)
				return opposite(expected);
			return expected;
		}, rewriting -> SelectionScript.rewriteAll(fixture, rewriting));
		EvaluatorSelectionResult result = selectIn(script, root -> List.of(
			fixture.harness("claude", SelectionFixture.tiersOf("claude"), script, root),
			fixture.harness("codex", SelectionFixture.tiersOf("codex"), script, root)));

		requireThat(script.rewrites(), "rewrites").isEqualTo(1);
		requireThat(result.harnesses().get(0).assertionText(), "claudeText").contains("version 1");
		requireThat(result.harnesses().get(0).evaluator().model(), "claude").isEqualTo("claude-low");
		requireThat(result.harnesses().get(1).evaluator().model(), "codex").isEqualTo("codex-low");
		requireThat(result.harnesses().get(1).reason(), "codexReason").isNull();
		requireThat(result.harnesses().get(1).assertionText(), "codexText").isEqualTo(SelectionFixture.ORIGINAL_TEXT);
		for (SessionRequest request : script.requests(SessionRole.EVALUATOR))
		{
			if (request.profile().model().startsWith("codex"))
				requireThat(request.turns().getFirst(), "codexRequest").doesNotContain("version");
		}
		requireThat(SelectionFixture.evaluatorModels(script.requests).contains("claude-medium"), "claudeMedium").isFalse();
	}

	/**
	 * Verifies that the next tier runs per harness: a harness whose cheapest tier still disagrees tries its next tier,
	 * which starts from the cheaper tier's text, while another harness keeps its cheapest tier, and that a harness that
	 * no tier before the xhigh tier satisfies falls back to its xhigh-tier evaluator with the reason, while the other
	 * harness's setting is unaffected.
	 *
	 * @throws IOException          if a session or a directory fails
	 * @throws InterruptedException if the operation is interrupted
	 */
	@Test
	public void eachHarnessFallsBackByItself() throws IOException, InterruptedException
	{
		// Requirement: R-L26
		// Claude's tiers below the xhigh tier always disagree on trial 0. Codex's cheapest tier disagrees on trial 5
		// under the original text only.
		SelectionScript script = new SelectionScript(fixture, evaluation ->
		{
			String expected = SelectionFixture.expectedOf(evaluation.trial());
			if (evaluation.model().startsWith("claude") && evaluation.trial() == 0 ||
				evaluation.model().equals("codex-low") && evaluation.trial() == 5 && evaluation.version() == 0)
			{
				return opposite(expected);
			}
			return expected;
		}, rewriting -> SelectionScript.rewriteAll(fixture, rewriting));
		EvaluatorSelectionResult result = selectIn(script, root -> List.of(
			fixture.harness("claude", SelectionFixture.tiersOf("claude"), script, root),
			fixture.harness("codex", SelectionFixture.tiersOf("codex"), script, root)));

		// Each of claude's three tiers makes one rewrite, which leaves its one disagreement, and codex's cheapest tier
		// makes one that fixes its one
		requireThat(script.rewrites(), "rewrites").isEqualTo(4);
		EvaluatorSelectionResult.HarnessSelection claude = result.harnesses().get(0);
		requireThat(claude.evaluator().agent(), "claudeEvaluator").isEqualTo(AssertionEvaluatorTiers.XHIGH_AGENT);
		requireThat(claude.reason(), "claudeReason").isEqualTo(EvaluatorSelection.NO_CHEAPER_TIER_PASSED);
		requireThat(claude.disagreements().stream().map(record -> record.trial().id()).toList(), "claudeDisagreements").
			isEqualTo(List.of("t0"));
		EvaluatorSelectionResult.HarnessSelection codex = result.harnesses().get(1);
		requireThat(codex.evaluator().model(), "codexEvaluator").isEqualTo("codex-low");
		requireThat(codex.reason(), "codexReason").isNull();
		requireThat(codex.disagreements(), "codexDisagreements").isEmpty();
		List<String> models = SelectionFixture.evaluatorModels(script.requests);
		requireThat(models.contains("codex-medium"), "codexMedium").isFalse();
		requireThat(models.contains("claude-xhigh"), "claudeXhigh").isFalse();
		// Each tier starts from the text that the cheaper tier ended on
		requireThat(firstTurn(script, "claude-medium"), "claudeMedium").contains("version 1");
		requireThat(firstTurn(script, "claude-high"), "claudeHigh").contains("version 2");
	}

	/**
	 * Verifies that a harness that defines no agent for the cheapest, medium or high tier is refused, naming the agent,
	 * instead of having the tier skipped.
	 */
	@Test
	public void undefinedTierIsRefused()
	{
		// Requirement: R-L26
		for (String missing : List.of("assertion-evaluator-low", "assertion-evaluator-medium",
			"assertion-evaluator-high"))
		{
			AssertionEvaluatorTiers tiers = agent ->
			{
				if (agent.equals(missing))
					return Optional.empty();
				return fixture.tiers.resolve(agent);
			};
			SelectionScript script = new SelectionScript(fixture, _ -> "pass",
				rewriting -> SelectionScript.rewriteAll(fixture, rewriting));
			IOException e = expectThrows(IOException.class, () -> select(script, tiers));
			requireThat(e.getMessage(), "message").contains(missing).contains("'claude'");
			requireThat(script.requests(SessionRole.EVALUATOR), "evaluatorSessions").isEmpty();
		}
	}

	/**
	 * Returns the first request of a model's evaluator sessions.
	 *
	 * @param script the script
	 * @param model  the model
	 * @return the request's turn
	 */
	private static String firstTurn(SelectionScript script, String model)
	{
		return script.requests(SessionRole.EVALUATOR).stream().
			filter(request -> request.profile().model().equals(model)).findFirst().orElseThrow().turns().getFirst();
	}

	/**
	 * Returns a verdict that is the expected one except on the first three trials, where it is the opposite.
	 *
	 * @param evaluation the evaluation
	 * @param lastingForever {@code true} if every text version gets the opposite, {@code false} if only the original
	 * @return the verdict
	 */
	private static String disagreeOnFirstThree(SelectionScript.Evaluation evaluation, boolean lastingForever)
	{
		String expected = SelectionFixture.expectedOf(evaluation.trial());
		if (evaluation.trial() < 3 && (lastingForever || evaluation.version() == 0))
			return opposite(expected);
		return expected;
	}

	/**
	 * Returns the other verdict.
	 *
	 * @param verdict {@code pass} or {@code fail}
	 * @return the other one
	 */
	private static String opposite(String verdict)
	{
		if (verdict.equals("pass"))
			return "fail";
		return "pass";
	}

	/**
	 * Returns a trial of a result.
	 *
	 * @param result the result
	 * @param id     the trial's id
	 * @return the trial
	 */
	private static EvaluatorTrial trial(EvaluatorSelectionResult result, String id)
	{
		return result.trials().stream().filter(trial -> trial.id().equals(id)).findFirst().orElseThrow();
	}

	/**
	 * Runs evaluator selection against a script, for one harness.
	 *
	 * @param script the fake sessions
	 * @return the result
	 * @throws IOException if a session or a directory fails
	 * @throws InterruptedException if the operation is interrupted
	 */
	private EvaluatorSelectionResult select(SelectionScript script) throws IOException, InterruptedException
	{
		return select(script, fixture.tiers);
	}

	/**
	 * Runs evaluator selection against a script, for one harness with some tiers.
	 *
	 * @param script the fake sessions
	 * @param tiers  the harness's assertion evaluator tiers
	 * @return the result
	 * @throws IOException if a session or a directory fails
	 * @throws InterruptedException if the operation is interrupted
	 */
	private EvaluatorSelectionResult select(SelectionScript script, AssertionEvaluatorTiers tiers)
		throws IOException, InterruptedException
	{
		return selectIn(script, root -> List.of(fixture.harness("claude", tiers, script, root)));
	}

	/**
	 * Runs evaluator selection against a script, for some harnesses.
	 *
	 * @param script    the fake sessions of the contract author
	 * @param harnesses creates the harnesses, given an existing directory for their evaluator directories
	 * @return the result
	 * @throws IOException if a session or a directory fails
	 * @throws InterruptedException if the operation is interrupted
	 */
	private EvaluatorSelectionResult selectIn(SelectionScript script, HarnessFactory harnesses)
		throws IOException, InterruptedException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("evaluator-selection"));
			Path project = Files.createDirectory(root.resolve("project"));
			Path authorDirectory = Files.createDirectory(root.resolve("author"));
			Path scratch = Files.createDirectory(root.resolve("scratch"));
			EvaluatorSelection selection = new EvaluatorSelection(fixture.json, SelectionFixture.AUTHORING, fixture.split,
				script, harnesses.create(root), fixture.clock, ParallelWindow.serial());
			return selection.select(fixture.test, fixture.evaluated(), project, authorDirectory, scratch,
				Optional.empty());
		}
	}

	/**
	 * Returns sessions that run a harness's evaluator sessions in a script and record them.
	 *
	 * @param script the script
	 * @param ran    receives the harness's requests, by harness
	 * @param name   the harness's name
	 * @return the sessions
	 */
	private static SelectionSessions recording(SelectionScript script, Map<String, List<SessionRequest>> ran,
		String name)
	{
		List<SessionRequest> own = ran.computeIfAbsent(name, _ -> new ArrayList<>());
		return request ->
		{
			own.add(request);
			return script.run(request);
		};
	}

	/**
	 * Returns the selection of the only harness of a result.
	 *
	 * @param result the result
	 * @return the harness's selection
	 */
	private static EvaluatorSelectionResult.HarnessSelection only(EvaluatorSelectionResult result)
	{
		requireThat(result.harnesses().size(), "harnesses").isEqualTo(1);
		return result.harnesses().getFirst();
	}

	/**
	 * Creates the harnesses of a run.
	 */
	@FunctionalInterface
	private interface HarnessFactory
	{
		/**
		 * Creates the harnesses.
		 *
		 * @param root an existing directory for the harnesses' evaluator directories
		 * @return the harnesses
		 * @throws IOException if a directory cannot be created
		 */
		List<SelectionHarness> create(Path root) throws IOException;
	}
}
