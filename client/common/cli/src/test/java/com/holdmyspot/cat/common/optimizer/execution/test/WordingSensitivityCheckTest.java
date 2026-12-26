package com.holdmyspot.cat.common.optimizer.execution.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.optimizer.contract.TestCase;
import com.holdmyspot.cat.common.optimizer.execution.WordingSensitivityCheckResult;
import com.holdmyspot.cat.common.optimizer.execution.CacheEntry;
import com.holdmyspot.cat.common.optimizer.execution.EvaluatorSelection;
import com.holdmyspot.cat.common.optimizer.execution.EvaluatorSelectionResult;
import com.holdmyspot.cat.common.optimizer.execution.EvaluatorTrial;
import com.holdmyspot.cat.common.optimizer.execution.ParallelWindow;
import com.holdmyspot.cat.common.optimizer.execution.SelectionHarness;
import com.holdmyspot.cat.common.optimizer.execution.TunedAssertionCache;
import com.holdmyspot.cat.common.optimizer.port.AssertionEvaluatorTiers;
import com.holdmyspot.cat.common.optimizer.port.SessionRequest;
import com.holdmyspot.cat.common.optimizer.port.SessionRole;
import org.testng.annotations.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Tests the wording sensitivity check, which shows that each set of evaluator trials depends on the assertion's
 * wording, with fake sessions.
 */
public final class WordingSensitivityCheckTest
{
	private static final String CLAUDE = "claude";
	private static final String CODEX = "codex";
	private static final String CLAUDE_LOW = "claude-low";
	private static final int TUNING_TRIALS = SelectionFixture.TRIALS;
	private static final int ASSERTION_CERTIFICATION_SIZE = 59;
	private static final Pattern TRIAL = Pattern.compile("\\[t(\\d+)] Reply");
	private final SelectionFixture fixture = new SelectionFixture();

	/**
	 * Creates the test.
	 */
	public WordingSensitivityCheckTest()
	{
	}

	/**
	 * Verifies that one session writes one altered text for each condition and that the entry stores them, and that the
	 * later checks on the entry reuse them instead of starting another session.
	 *
	 * @throws IOException          if a session or a directory fails
	 * @throws InterruptedException if the operation is interrupted
	 */
	@Test
	public void oneSessionWritesOneTextPerCondition() throws IOException, InterruptedException
	{
		// Requirement: R-L35
		SelectionScript script = script().conditions(3);
		EvaluatorSelectionResult result = run(script, Optional.empty(), claude(script));

		requireThat(script.checks.stream().filter(request -> request.role() != SessionRole.EVALUATOR).count(),
			"alteredTextSessions").isEqualTo(1L);
		CacheEntry entry = entry(result.cache(), CLAUDE, CLAUDE_LOW);
		requireThat(entry.alteredTexts(), "alteredTexts").isEqualTo(List.of("Altered condition 1 of version 0.",
			"Altered condition 2 of version 0.", "Altered condition 3 of version 0."));
	}

	/**
	 * Verifies that a set of evaluator trials on which one altered text draws no verdict that differs from an expected
	 * verdict fails the check, and that the entry stores the failed result.
	 *
	 * @throws IOException          if a session or a directory fails
	 * @throws InterruptedException if the operation is interrupted
	 */
	@Test
	public void failsWhenAnAlteredTextChangesNoVerdict() throws IOException, InterruptedException
	{
		// Requirement: R-L35
		// The evaluator reads the second altered text the way it reads the original, whatever the second one says
		SelectionScript script = script().conditions(3).altering(evaluation ->
		{
			String expected = SelectionFixture.expectedOf(evaluation.trial());
			if (evaluation.condition() == 2)
				return expected;
			return SelectionFixture.opposite(expected);
		});
		EvaluatorSelectionResult result = run(script, Optional.empty(), claude(script));

		CacheEntry entry = entry(result.cache(), CLAUDE, CLAUDE_LOW);
		requireThat(entry.check(), "check").isEqualTo(WordingSensitivityCheckResult.FAILED);
		requireThat(entry.alteredTexts().size(), "alteredTexts").isEqualTo(3);
		requireThat(only(result).cacheUses().getFirst().check(), "usedCheck").
			isEqualTo(WordingSensitivityCheckResult.FAILED);
	}

	/**
	 * Verifies that a set on which every altered text draws at least one verdict that differs from an expected verdict
	 * passes, even when each altered text draws only one.
	 *
	 * @throws IOException          if a session or a directory fails
	 * @throws InterruptedException if the operation is interrupted
	 */
	@Test
	public void passesWhenEveryTextChangesAVerdict() throws IOException, InterruptedException
	{
		// Requirement: R-L35
		// Each altered text changes the verdict of one trial only: the altered text n changes trial n
		SelectionScript script = script().conditions(3).altering(evaluation ->
		{
			String expected = SelectionFixture.expectedOf(evaluation.trial());
			if (evaluation.trial() % 100 == evaluation.condition())
				return SelectionFixture.opposite(expected);
			return expected;
		});
		EvaluatorSelectionResult result = run(script, Optional.empty(), claude(script));

		CacheEntry entry = entry(result.cache(), CLAUDE, CLAUDE_LOW);
		requireThat(entry.check(), "check").isEqualTo(WordingSensitivityCheckResult.PASSED);
		requireThat(only(result).cacheUses().getFirst().check(), "usedCheck").
			isEqualTo(WordingSensitivityCheckResult.PASSED);
	}

	/**
	 * Verifies that the check starts one cheapest-tier session for each evaluator trial and altered text: at least 40 for
	 * each altered text on the assertion tuning trials and 59 for each altered text on a set of assertion certification
	 * trials, and that a campaign that reuses the entry starts none on the assertion tuning trials.
	 *
	 * @throws IOException          if a session or a directory fails
	 * @throws InterruptedException if the operation is interrupted
	 */
	@Test
	public void startsOneSessionPerTrialAndText() throws IOException, InterruptedException
	{
		// Requirement: R-L35
		SelectionScript first = script().conditions(3);
		EvaluatorSelectionResult tuned = run(first, Optional.empty(), claude(first));

		List<SessionRequest> evaluations = alteredEvaluations(first);
		requireThat(evaluations.size(), "firstCampaign").isEqualTo((TUNING_TRIALS + ASSERTION_CERTIFICATION_SIZE) * 3);
		requireThat(tuningChecks(evaluations).size(), "tuningChecks").isEqualTo(TUNING_TRIALS * 3);
		for (int condition = 1; condition <= 3; ++condition)
		{
			int number = condition;
			requireThat(tuningChecks(evaluations).stream().filter(request -> condition(request) == number).count(),
				"tuningChecksOfCondition" + condition).isGreaterThanOrEqualTo(40L);
		}
		for (SessionRequest request : evaluations)
			requireThat(request.profile().model(), "model").isEqualTo(CLAUDE_LOW);

		SelectionScript second = script().conditions(3);
		EvaluatorSelectionResult reused = run(second, Optional.of(tuned.cache()), claude(second));

		requireThat(only(reused).cacheUses().getFirst().reused(), "reused").isTrue();
		requireThat(second.checks.stream().filter(request -> request.role() != SessionRole.EVALUATOR).count(),
			"alteredTextSessions").isEqualTo(0L);
		List<SessionRequest> later = alteredEvaluations(second);
		requireThat(tuningChecks(later), "tuningChecksOfReusedEntry").isEmpty();
		requireThat(later.size(), "reusedCampaign").isEqualTo(ASSERTION_CERTIFICATION_SIZE * 3);
	}

	/**
	 * Verifies that the result is stored in the entry, and that an entry whose check failed is not reused by the next
	 * campaign, which tunes a new entry for the pair instead.
	 *
	 * @throws IOException          if a session or a directory fails
	 * @throws InterruptedException if the operation is interrupted
	 */
	@Test
	public void failedResultBlocksReuse() throws IOException, InterruptedException
	{
		// Requirement: R-L35
		SelectionScript first = script().conditions(2).altering(evaluation ->
			SelectionFixture.expectedOf(evaluation.trial()));
		EvaluatorSelectionResult failed = run(first, Optional.empty(), claude(first));
		requireThat(entry(failed.cache(), CLAUDE, CLAUDE_LOW).check(), "storedCheck").
			isEqualTo(WordingSensitivityCheckResult.FAILED);

		SelectionScript second = script().conditions(2);
		EvaluatorSelectionResult next = run(second, Optional.of(failed.cache()), claude(second));

		requireThat(only(next).cacheUses().getFirst().reused(), "reused").isFalse();
		requireThat(entry(next.cache(), CLAUDE, CLAUDE_LOW).check(), "newCheck").
			isEqualTo(WordingSensitivityCheckResult.PASSED);
		requireThat(second.checks.stream().filter(request -> request.role() != SessionRole.EVALUATOR).count(),
			"alteredTextSessions").isEqualTo(1L);
	}

	/**
	 * Verifies that the check runs on each new set of 59 trials of assertion certification before the tier evaluates the
	 * first of them, with the altered texts that the entry already holds.
	 *
	 * @throws IOException          if a session or a directory fails
	 * @throws InterruptedException if the operation is interrupted
	 */
	@Test
	public void runsOnTrialSetBeforeEvaluation() throws IOException, InterruptedException
	{
		// Requirement: R-L35
		SelectionScript script = script().conditions(2);
		run(script, Optional.empty(), claude(script));

		int firstPlain = -1;
		int lastCheck = -1;
		int checked = 0;
		for (int i = 0; i < script.everything.size(); ++i)
		{
			SessionRequest request = script.everything.get(i);
			if (request.role() != SessionRole.EVALUATOR)
				continue;
			int trial = trial(request);
			if (trial < 100 || trial >= SelectionFixture.REPLACEMENT_BASE)
				continue;
			if (script.checks.contains(request))
			{
				lastCheck = i;
				++checked;
			}
			else if (firstPlain < 0)
				firstPlain = i;
		}
		requireThat(checked, "checkedAssertionCertificationEvaluations").isEqualTo(ASSERTION_CERTIFICATION_SIZE * 2);
		requireThat(firstPlain, "firstAssertionCertificationEvaluation").isGreaterThan(lastCheck);
		requireThat(script.checks.stream().filter(request -> request.role() != SessionRole.EVALUATOR).count(),
			"alteredTextSessions").isEqualTo(1L);
	}

	/**
	 * Verifies that the altered-text session receives the entry's text with its requirement and evidence scope, and no
	 * evaluator trial and no test case.
	 *
	 * @throws IOException          if a session or a directory fails
	 * @throws InterruptedException if the operation is interrupted
	 */
	@Test
	public void alteredTextSessionSeesNoTrialOrCase() throws IOException, InterruptedException
	{
		// Requirement: R-L35
		SelectionScript script = script().conditions(2);
		run(script, Optional.empty(), claude(script));

		SessionRequest request = script.checks.stream().filter(check -> check.role() != SessionRole.EVALUATOR).
			findFirst().orElseThrow();
		String turn = request.turns().getFirst();
		requireThat(turn, "turn").contains(SelectionFixture.ORIGINAL_TEXT).contains("Explain the topic briefly.").
			contains("\"evidence_scope\"").contains("\"response\"").doesNotContain("Reply number").
			doesNotContain("[t").doesNotContain("\"trial_response\"").doesNotContain("{{");
		List<TestCase> cases = new ArrayList<>(fixture.developmentCases());
		cases.addAll(fixture.heldOutCases());
		for (TestCase testCase : cases)
			requireThat(turn, "turn").doesNotContain(testCase.expectedOutcome());
		requireThat(request.turns().size(), "turns").isEqualTo(1);
	}

	/**
	 * Verifies that the check for an entry runs on the cheapest tier of the entry's own harness, also for the entry of a
	 * higher tier, and never on another harness's tier.
	 *
	 * @throws IOException          if a session or a directory fails
	 * @throws InterruptedException if the operation is interrupted
	 */
	@Test
	public void runsOnCheapestTierOfOwnHarness() throws IOException, InterruptedException
	{
		// Requirement: R-L35
		// Claude's cheapest tier never agrees on trial 3, so Claude's medium tier is tried and gets its own entry
		SelectionScript script = new SelectionScript(fixture, evaluation ->
		{
			String expected = SelectionFixture.expectedOf(evaluation.trial());
			if (evaluation.model().equals(CLAUDE_LOW) && evaluation.trial() == 3)
				return SelectionFixture.opposite(expected);
			return expected;
		}, rewriting -> SelectionScript.rewriteAll(fixture, rewriting)).conditions(2);
		EvaluatorSelectionResult result = run(script, Optional.empty(), both(script));

		requireThat(entry(result.cache(), CLAUDE, "claude-medium").check(), "mediumCheck").
			isEqualTo(WordingSensitivityCheckResult.PASSED);
		requireThat(entry(result.cache(), CODEX, "codex-low").check(), "codexCheck").
			isEqualTo(WordingSensitivityCheckResult.PASSED);
		requireThat(entry(result.cache(), CLAUDE, CLAUDE_LOW).check(), "lowCheck").
			isEqualTo(WordingSensitivityCheckResult.NOT_RUN);
		Map<String, Integer> byModel = new HashMap<>();
		for (SessionRequest request : alteredEvaluations(script))
			byModel.merge(request.profile().model(), 1, Integer::sum);
		int perHarness = (TUNING_TRIALS + ASSERTION_CERTIFICATION_SIZE) * 2;
		requireThat(byModel, "checkSessionsByModel").isEqualTo(Map.of(CLAUDE_LOW, perHarness, "codex-low", perHarness));
		requireThat(script.checks.stream().filter(request -> request.role() != SessionRole.EVALUATOR).count(),
			"alteredTextSessions").isEqualTo(2L);
	}

	/**
	 * Verifies that a validation attempt records the result of the check on its set of trials of assertion certification,
	 * which is independent of the entry's result on the assertion tuning trials.
	 *
	 * @throws IOException          if a session or a directory fails
	 * @throws InterruptedException if the operation is interrupted
	 */
	@Test
	public void attemptRecordsTheResultOnItsSet() throws IOException, InterruptedException
	{
		// Requirement: R-L35
		SelectionScript passing = script().conditions(2);
		EvaluatorSelectionResult passed = run(passing, Optional.empty(), claude(passing));
		requireThat(only(passed).validation().attempts().getFirst().wordingSensitivityCheck(), "passingSet").
			isEqualTo(WordingSensitivityCheckResult.PASSED);

		// The evaluator reads the second altered text as the original on the first set of assertion certification only
		SelectionScript replaced = script().conditions(2).altering(WordingSensitivityCheckTest::firstSetIgnoresTheText);
		EvaluatorSelectionResult recovered = run(replaced, Optional.empty(), claude(replaced));
		requireThat(only(recovered).validation().attempts().getFirst().wordingSensitivityCheck(), "replacementSet").
			isEqualTo(WordingSensitivityCheckResult.PASSED);
	}

	/**
	 * Verifies that a text that a rewrite between validation attempts changed gets altered texts of its own, which the
	 * check runs again on, and that the entry stores them and its result instead of the earlier text's.
	 *
	 * @throws IOException          if a session or a directory fails
	 * @throws InterruptedException if the operation is interrupted
	 */
	@Test
	public void rewrittenTextIsCheckedAgain() throws IOException, InterruptedException
	{
		// Requirement: R-L35
		// The cheapest tier reads assertion certification trial 105 wrongly under the original text only
		SelectionScript script = new SelectionScript(fixture, evaluation ->
		{
			String expected = SelectionFixture.expectedOf(evaluation.trial());
			if (evaluation.model().equals(CLAUDE_LOW) && evaluation.trial() == 105 && evaluation.version() == 0)
				return SelectionFixture.opposite(expected);
			return expected;
		}, rewriting -> SelectionScript.rewriteAll(fixture, rewriting)).conditions(2);
		EvaluatorSelectionResult result = run(script, Optional.empty(), claude(script));

		CacheEntry entry = entry(result.cache(), CLAUDE, CLAUDE_LOW);
		requireThat(entry.text(), "text").isNotEqualTo(SelectionFixture.ORIGINAL_TEXT);
		requireThat(entry.alteredTexts(), "alteredTexts").isEqualTo(List.of("Altered condition 1 of version 1.",
			"Altered condition 2 of version 1."));
		requireThat(entry.check(), "check").isEqualTo(WordingSensitivityCheckResult.PASSED);
		requireThat(script.checks.stream().filter(request -> request.role() != SessionRole.EVALUATOR).count(),
			"alteredTextSessions").isEqualTo(2L);
	}

	/**
	 * Verifies that the check runs again on a set of trials of assertion certification that voiding changed: the only
	 * trial on which an altered text drew a differing verdict is faulty and replaced, so the set no longer passes, a
	 * replacement set is written and checked, and the tier evaluates the replacement set's trials.
	 *
	 * @throws IOException          if a session or a directory fails
	 * @throws InterruptedException if the operation is interrupted
	 */
	@Test
	public void setChangedByFaultyTrialIsCheckedAgain() throws IOException, InterruptedException
	{
		// Requirement: R-L35
		// The cheapest tier and the xhigh tier both read assertion certification trial 105 against the author's expected
		// verdict
		SelectionScript script = new SelectionScript(fixture, evaluation ->
		{
			String expected = SelectionFixture.expectedOf(evaluation.trial());
			if (evaluation.trial() == 105 && (evaluation.model().equals(CLAUDE_LOW) || evaluation.model().endsWith("xhigh")))
				return SelectionFixture.opposite(expected);
			return expected;
		}, rewriting -> SelectionScript.rewriteAll(fixture, rewriting)).conditions(2).altering(evaluation ->
		{
			String expected = SelectionFixture.expectedOf(evaluation.trial());
			if (evaluation.condition() == 1)
				return SelectionFixture.opposite(expected);
			// The second altered text changes a verdict on the tuning trials, on trial 105 and on the second set
			int trial = evaluation.trial();
			if (trial < 100 || trial == 105 || (trial >= 200 && trial < SelectionFixture.REPLACEMENT_BASE))
				return SelectionFixture.opposite(expected);
			return expected;
		});
		EvaluatorSelectionResult result = run(script, Optional.empty(), claude(script));

		EvaluatorSelectionResult.HarnessSelection selection = only(result);
		requireThat(assertionCertificationSets(script).size(), "sets").isEqualTo(2);
		EvaluatorSelectionResult.Attempt attempt = selection.validation().attempts().getFirst();
		requireThat(attempt.wordingSensitivityCheck(), "check").isEqualTo(WordingSensitivityCheckResult.PASSED);
		requireThat(attempt.trials().size(), "trials").isEqualTo(ASSERTION_CERTIFICATION_SIZE);
		for (EvaluatorTrial trial : attempt.trials())
			requireThat(trial.id(), "trialId").contains("t2");
		requireThat(attempt.mismatches().isEmpty(), "noMismatch").isTrue();
		requireThat(selection.evaluator().model(), "evaluator").isEqualTo(CLAUDE_LOW);
		requireThat(selection.reason(), "reason").isNull();
	}

	/**
	 * Returns the verdict of an evaluator that ignores the second altered text on the first set of assertion
	 * assertion certification, and reads every other altered text as a different assertion.
	 *
	 * @param evaluation what the evaluator is asked
	 * @return the verdict
	 */
	private static String firstSetIgnoresTheText(SelectionScript.AlteredEvaluation evaluation)
	{
		String expected = SelectionFixture.expectedOf(evaluation.trial());
		if (evaluation.trial() >= 100 && evaluation.trial() < 200 && evaluation.condition() == 2)
			return expected;
		return SelectionFixture.opposite(expected);
	}

	/**
	 * Verifies that a set of trials of assertion certification that fails the check is not used: a fresh session of the
	 * contract author writes a replacement set that sees the altered texts that drew no differing verdict and no
	 * verdict, the check runs on the replacement, and only the replacement's trials are evaluated.
	 *
	 * @throws IOException          if a session or a directory fails
	 * @throws InterruptedException if the operation is interrupted
	 */
	@Test
	public void failedTrialSetIsReplaced() throws IOException, InterruptedException
	{
		// Requirement: R-L35
		SelectionScript script = script().conditions(2).altering(WordingSensitivityCheckTest::firstSetIgnoresTheText);
		EvaluatorSelectionResult result = run(script, Optional.empty(), claude(script));

		EvaluatorSelectionResult.HarnessSelection selection = only(result);
		EvaluatorSelectionResult.Attempt attempt = selection.validation().attempts().getFirst();
		requireThat(attempt.wordingSensitivityCheck(), "check").isEqualTo(WordingSensitivityCheckResult.PASSED);
		requireThat(attempt.trials().size(), "trials").isEqualTo(ASSERTION_CERTIFICATION_SIZE);
		for (EvaluatorTrial trial : attempt.trials())
			requireThat(trial.id(), "trialId").contains("t2");
		requireThat(selection.evaluator().model(), "evaluator").isEqualTo(CLAUDE_LOW);
		requireThat(selection.reason(), "reason").isNull();
		List<SessionRequest> sets = assertionCertificationSets(script);
		requireThat(sets.size(), "sets").isEqualTo(2);
		String second = sets.get(1).turns().getFirst();
		requireThat(second, "replacementTurn").contains("Altered condition 2 of version 0.").
			doesNotContain("Altered condition 1 of version 0.").doesNotContain("[t1");
		requireThat(evaluatedBetween(script, 100, 200), "evaluatedFailedSet").isEqualTo(0L);
		requireThat(entry(result.cache(), CLAUDE, CLAUDE_LOW).check(), "entryCheck").
			isEqualTo(WordingSensitivityCheckResult.PASSED);
	}

	/**
	 * Verifies that the first set and two replacement sets of trials of assertion certification make three checks, and
	 * that when the third set also fails the entry's check is recorded as failed and the harness's xhigh-tier evaluator
	 * is its evaluator, with the reason that the check failed and the text that the user wrote.
	 *
	 * @throws IOException          if a session or a directory fails
	 * @throws InterruptedException if the operation is interrupted
	 */
	@Test
	public void thirdFailedTrialSetFallsBack() throws IOException, InterruptedException
	{
		// Requirement: R-L35
		SelectionScript script = script().conditions(2).altering(evaluation ->
		{
			String expected = SelectionFixture.expectedOf(evaluation.trial());
			if (evaluation.trial() >= 100 && evaluation.condition() == 2)
				return expected;
			return SelectionFixture.opposite(expected);
		});
		EvaluatorSelectionResult result = run(script, Optional.empty(), claude(script));

		EvaluatorSelectionResult.HarnessSelection selection = only(result);
		requireThat(assertionCertificationSets(script).size(), "sets").isEqualTo(3);
		requireThat(selection.evaluator().agent(), "agent").isEqualTo(AssertionEvaluatorTiers.XHIGH_AGENT);
		requireThat(selection.reason(), "reason").isEqualTo(EvaluatorSelection.TRIALS_IGNORE_WORDING);
		requireThat(selection.assertionText(), "assertionText").isEqualTo(SelectionFixture.ORIGINAL_TEXT);
		requireThat(selection.validation().attempts().getLast().wordingSensitivityCheck(), "attemptCheck").
			isEqualTo(WordingSensitivityCheckResult.FAILED);
		requireThat(selection.cacheUses().getLast().check(), "usedCheck").isEqualTo(WordingSensitivityCheckResult.FAILED);
		requireThat(entry(result.cache(), CLAUDE, CLAUDE_LOW).check(), "entryCheck").
			isEqualTo(WordingSensitivityCheckResult.FAILED);
		requireThat(evaluatedBetween(script, 100, SelectionFixture.REPLACEMENT_BASE), "evaluatedFailedSets").
			isEqualTo(0L);
		requireThat(selection.cacheUses().size(), "triedTiers").isEqualTo(1);
	}

	/**
	 * Verifies that an assertion tuning set that fails the check is replaced, that the replacement set sees the
	 * altered texts that drew no differing verdict, that the tier is tuned again to the replacement and the entry
	 * keeps its altered texts, and that the cache stores the replacement set.
	 *
	 * @throws IOException          if a session or a directory fails
	 * @throws InterruptedException if the operation is interrupted
	 */
	@Test
	public void failedTuningSetIsReplaced() throws IOException, InterruptedException
	{
		// Requirement: R-L35
		// The evaluator ignores the second altered text on the first tuning set only
		SelectionScript script = script().conditions(2).altering(evaluation ->
		{
			String expected = SelectionFixture.expectedOf(evaluation.trial());
			if (evaluation.trial() < 100 && evaluation.condition() == 2)
				return expected;
			return SelectionFixture.opposite(expected);
		});
		EvaluatorSelectionResult result = run(script, Optional.empty(), claude(script));

		EvaluatorSelectionResult.HarnessSelection selection = only(result);
		requireThat(selection.evaluator().model(), "evaluator").isEqualTo(CLAUDE_LOW);
		requireThat(selection.reason(), "reason").isNull();
		List<SessionRequest> sets = tuningSets(script);
		requireThat(sets.size(), "sets").isEqualTo(2);
		requireThat(sets.get(1).turns().getFirst(), "replacementTurn").contains("Altered condition 2 of version 0.").
			doesNotContain("Altered condition 1 of version 0.");
		requireThat(result.cache().trials().size(), "storedTrials").isEqualTo(TUNING_TRIALS);
		for (EvaluatorTrial trial : result.cache().trials())
			requireThat(trial.id(), "storedTrialId").contains("t10");
		CacheEntry entry = entry(result.cache(), CLAUDE, CLAUDE_LOW);
		requireThat(entry.check(), "entryCheck").isEqualTo(WordingSensitivityCheckResult.PASSED);
		requireThat(script.checks.stream().filter(request -> request.role() != SessionRole.EVALUATOR).count(),
			"alteredTextSessions").isEqualTo(1L);
	}

	/**
	 * Verifies that when the third assertion tuning set also fails the check, the harness's xhigh-tier evaluator is
	 * its evaluator with the reason that the check failed, and that no trial of assertion certification is written.
	 *
	 * @throws IOException          if a session or a directory fails
	 * @throws InterruptedException if the operation is interrupted
	 */
	@Test
	public void thirdFailedTuningSetFallsBack() throws IOException, InterruptedException
	{
		// Requirement: R-L35
		SelectionScript script = script().conditions(2).altering(evaluation ->
			SelectionFixture.expectedOf(evaluation.trial()));
		EvaluatorSelectionResult result = run(script, Optional.empty(), claude(script));

		EvaluatorSelectionResult.HarnessSelection selection = only(result);
		requireThat(tuningSets(script).size(), "sets").isEqualTo(3);
		requireThat(assertionCertificationSets(script).size(), "assertionCertificationSets").isEqualTo(0);
		requireThat(selection.evaluator().agent(), "agent").isEqualTo(AssertionEvaluatorTiers.XHIGH_AGENT);
		requireThat(selection.reason(), "reason").isEqualTo(EvaluatorSelection.TRIALS_IGNORE_WORDING);
		requireThat(selection.assertionText(), "assertionText").isEqualTo(SelectionFixture.ORIGINAL_TEXT);
		requireThat(entry(result.cache(), CLAUDE, CLAUDE_LOW).check(), "entryCheck").
			isEqualTo(WordingSensitivityCheckResult.FAILED);
	}

	/**
	 * Verifies that a set of trials of assertion certification that holds a faulty trial and a wrong verdict on a trial
	 * that is not faulty, and that fails the check after the faulty trial was replaced while replacement sets are left,
	 * ends its validation attempt as failed: the mismatched trial joins the assertion tuning trials, the text is
	 * rewritten against it, and the next attempt decides, not a replacement of the set.
	 *
	 * @throws IOException          if a session or a directory fails
	 * @throws InterruptedException if the operation is interrupted
	 */
	@Test
	public void failedRecheckKeepsTheMismatch() throws IOException, InterruptedException
	{
		// Requirement: R-L35
		// Trial 105 is faulty, because both tiers read it against the expected verdict. The cheapest tier alone reads
		// trial 106 wrongly, under the original text
		SelectionScript script = new SelectionScript(fixture, evaluation ->
		{
			String expected = SelectionFixture.expectedOf(evaluation.trial());
			boolean cheapest = evaluation.model().equals(CLAUDE_LOW);
			if (evaluation.trial() == 105 && (cheapest || evaluation.model().endsWith("xhigh")))
				return SelectionFixture.opposite(expected);
			if (evaluation.trial() == 106 && cheapest && evaluation.version() == 0)
				return SelectionFixture.opposite(expected);
			return expected;
		}, rewriting -> SelectionScript.rewriteAll(fixture, rewriting)).conditions(2).altering(evaluation ->
		{
			// On the first set, trial 105 is the only one that the second altered text moves
			String expected = SelectionFixture.expectedOf(evaluation.trial());
			int trial = evaluation.trial();
			boolean firstSet = trial >= 100 && trial < 200 && trial != 105;
			if (evaluation.condition() == 2 && (firstSet || trial >= SelectionFixture.REPLACEMENT_BASE))
				return expected;
			return SelectionFixture.opposite(expected);
		});
		EvaluatorSelectionResult result = run(script, Optional.empty(), claude(script));

		EvaluatorSelectionResult.HarnessSelection selection = only(result);
		List<EvaluatorSelectionResult.Attempt> attempts = selection.validation().attempts();
		requireThat(attempts.size(), "attempts").isEqualTo(2);
		EvaluatorSelectionResult.Attempt failed = attempts.getFirst();
		requireThat(failed.passed(), "firstPassed").isFalse();
		requireThat(failed.wordingSensitivityCheck(), "firstCheck").isEqualTo(WordingSensitivityCheckResult.FAILED);
		requireThat(failed.mismatches().stream().filter(mismatch -> !mismatch.faulty()).
			map(mismatch -> mismatch.trial().id()).toList(), "realMismatches").isEqualTo(List.of("c1-t106"));
		requireThat(result.cache().trials().stream().map(EvaluatorTrial::id).toList(), "tuningTrials").
			contains("c1-t106");
		requireThat(script.rewrites(), "rewrites").isEqualTo(1);
		requireThat(attempts.getLast().passed(), "secondPassed").isTrue();
		requireThat(assertionCertificationSets(script).size(), "sets").isEqualTo(2);
		requireThat(selection.evaluator().model(), "evaluator").isEqualTo(CLAUDE_LOW);
		requireThat(selection.reason(), "reason").isNull();
		requireThat(entry(result.cache(), CLAUDE, CLAUDE_LOW).check(), "entryCheck").
			isEqualTo(WordingSensitivityCheckResult.PASSED);
	}

	/**
	 * Verifies that the third set of trials of assertion certification that fails the check after a faulty trial was
	 * replaced leaves its entry failed, although it holds a wrong verdict on a trial that is not faulty: no rewrite and
	 * no other set follows.
	 *
	 * @throws IOException          if a session or a directory fails
	 * @throws InterruptedException if the operation is interrupted
	 */
	@Test
	public void thirdFailedRecheckFallsBack() throws IOException, InterruptedException
	{
		// Requirement: R-L35
		// On the third set, trial 305 is faulty and trial 306 is read wrongly by the cheapest tier alone
		SelectionScript script = new SelectionScript(fixture, evaluation ->
		{
			String expected = SelectionFixture.expectedOf(evaluation.trial());
			boolean cheapest = evaluation.model().equals(CLAUDE_LOW);
			if (evaluation.trial() == 305 && (cheapest || evaluation.model().endsWith("xhigh")))
				return SelectionFixture.opposite(expected);
			if (evaluation.trial() == 306 && cheapest && evaluation.version() == 0)
				return SelectionFixture.opposite(expected);
			return expected;
		}, rewriting -> SelectionScript.rewriteAll(fixture, rewriting)).conditions(2).altering(evaluation ->
		{
			// The first two sets fail, and trial 305 is the only one of the third that the second altered text moves
			String expected = SelectionFixture.expectedOf(evaluation.trial());
			int trial = evaluation.trial();
			boolean unmoved = trial >= 100 && trial < 400 && trial != 305;
			if (evaluation.condition() == 2 && (unmoved || trial >= SelectionFixture.REPLACEMENT_BASE))
				return expected;
			return SelectionFixture.opposite(expected);
		});
		EvaluatorSelectionResult result = run(script, Optional.empty(), claude(script));

		requireThat(assertionCertificationSets(script).size(), "sets").isEqualTo(3);
		requireThat(script.rewrites(), "rewrites").isEqualTo(0);
		EvaluatorSelectionResult.HarnessSelection selection = only(result);
		requireThat(selection.reason(), "reason").isEqualTo(EvaluatorSelection.TRIALS_IGNORE_WORDING);
		requireThat(selection.validation().attempts().size(), "attempts").isEqualTo(1);
		requireThat(selection.validation().attempts().getFirst().mismatches().stream().
			filter(mismatch -> !mismatch.faulty()).count(), "realMismatches").isEqualTo(1L);
		requireThat(entry(result.cache(), CLAUDE, CLAUDE_LOW).check(), "entryCheck").
			isEqualTo(WordingSensitivityCheckResult.FAILED);
	}

	/**
	 * Verifies that an entry gets at most two replacement sets of trials of assertion certification over its validation
	 * attempts: a replacement in the first attempt leaves one for the second.
	 *
	 * @throws IOException          if a session or a directory fails
	 * @throws InterruptedException if the operation is interrupted
	 */
	@Test
	public void attemptsShareTheReplacementSets() throws IOException, InterruptedException
	{
		// Requirement: R-L35
		// The first attempt fails on trial 205 of its replacement set. The sets 1, 3 and 4 fail the check
		SelectionScript script = new SelectionScript(fixture, evaluation ->
		{
			String expected = SelectionFixture.expectedOf(evaluation.trial());
			if (evaluation.model().equals(CLAUDE_LOW) && evaluation.trial() == 205 && evaluation.version() == 0)
				return SelectionFixture.opposite(expected);
			return expected;
		}, rewriting -> SelectionScript.rewriteAll(fixture, rewriting)).conditions(2).altering(evaluation ->
		{
			String expected = SelectionFixture.expectedOf(evaluation.trial());
			int trial = evaluation.trial();
			if (evaluation.condition() == 2 && (trial >= 100 && trial < 200 || trial >= 300 && trial < 500))
				return expected;
			return SelectionFixture.opposite(expected);
		});
		EvaluatorSelectionResult result = run(script, Optional.empty(), claude(script));

		requireThat(assertionCertificationSets(script).size(), "sets").isEqualTo(4);
		EvaluatorSelectionResult.HarnessSelection selection = only(result);
		requireThat(selection.reason(), "reason").isEqualTo(EvaluatorSelection.TRIALS_IGNORE_WORDING);
		requireThat(entry(result.cache(), CLAUDE, CLAUDE_LOW).check(), "entryCheck").
			isEqualTo(WordingSensitivityCheckResult.FAILED);
	}

	/**
	 * Verifies that an entry gets at most two replacement sets of assertion tuning trials over the runs of its check:
	 * the check that runs again after a rewrite gets only the replacement that the first run left.
	 *
	 * @throws IOException          if a session or a directory fails
	 * @throws InterruptedException if the operation is interrupted
	 */
	@Test
	public void checkRunsShareTheReplacementSets() throws IOException, InterruptedException
	{
		// Requirement: R-L35
		// The first tuning set fails under the original text, and every tuning set fails under the rewritten text
		SelectionScript script = new SelectionScript(fixture, evaluation ->
		{
			String expected = SelectionFixture.expectedOf(evaluation.trial());
			if (evaluation.model().equals(CLAUDE_LOW) && evaluation.trial() == 105 && evaluation.version() == 0)
				return SelectionFixture.opposite(expected);
			return expected;
		}, rewriting -> SelectionScript.rewriteAll(fixture, rewriting)).conditions(2).altering(evaluation ->
		{
			String expected = SelectionFixture.expectedOf(evaluation.trial());
			if (evaluation.condition() == 2 && (evaluation.version() == 1 || evaluation.trial() < 100))
				return expected;
			return SelectionFixture.opposite(expected);
		});
		EvaluatorSelectionResult result = run(script, Optional.empty(), claude(script));

		requireThat(tuningSets(script).size(), "sets").isEqualTo(3);
		EvaluatorSelectionResult.HarnessSelection selection = only(result);
		requireThat(selection.reason(), "reason").isEqualTo(EvaluatorSelection.TRIALS_IGNORE_WORDING);
		requireThat(entry(result.cache(), CLAUDE, CLAUDE_LOW).check(), "entryCheck").
			isEqualTo(WordingSensitivityCheckResult.FAILED);
	}

	/**
	 * Returns the sessions that wrote a set of trials of assertion certification, in order.
	 *
	 * @param script the script
	 * @return the requests
	 */
	private static List<SessionRequest> assertionCertificationSets(SelectionScript script)
	{
		return script.requests(SessionRole.EVALUATOR_TRIALS_AUTHOR).stream().
			filter(request -> request.turns().getFirst().contains("Write exactly 59 evaluator trials")).toList();
	}

	/**
	 * Returns the sessions that wrote a set of assertion tuning trials, in order.
	 *
	 * @param script the script
	 * @return the requests
	 */
	private static List<SessionRequest> tuningSets(SelectionScript script)
	{
		return script.requests(SessionRole.EVALUATOR_TRIALS_AUTHOR).stream().
			filter(request -> request.turns().getFirst().contains("Write at least 40 evaluator trials")).toList();
	}

	/**
	 * Returns how many evaluator sessions that were not part of the check read a trial numbered in a range.
	 *
	 * @param script the script
	 * @param first  the first number
	 * @param end    the number after the last one
	 * @return the count
	 */
	private static long evaluatedBetween(SelectionScript script, int first, int end)
	{
		return script.requests(SessionRole.EVALUATOR).stream().
			filter(request -> trial(request) >= first && trial(request) < end).count();
	}

	/**
	 * Returns the assertion evaluator sessions that read an altered text, in order.
	 *
	 * @param script the script
	 * @return the requests
	 */
	private static List<SessionRequest> alteredEvaluations(SelectionScript script)
	{
		return script.checks.stream().filter(request -> request.role() == SessionRole.EVALUATOR).toList();
	}

	/**
	 * Returns the sessions of a check on assertion tuning trials: those that read a trial that an assertion tuning
	 * session wrote.
	 *
	 * @param evaluations the assertion evaluator sessions that read an altered text
	 * @return the sessions
	 */
	private static List<SessionRequest> tuningChecks(List<SessionRequest> evaluations)
	{
		return evaluations.stream().filter(request -> trial(request) < 100).toList();
	}

	/**
	 * Returns the number of the altered text that an evaluator session reads.
	 *
	 * @param request the request
	 * @return the number, from 1
	 */
	private static int condition(SessionRequest request)
	{
		Matcher matcher = Pattern.compile("Altered condition (\\d+) of").matcher(request.turns().getFirst());
		if (!matcher.find())
			throw new AssertionError("The request holds no altered text: " + request.turns().getFirst());
		return Integer.parseInt(matcher.group(1));
	}

	/**
	 * Returns the number of the trial that an evaluator session reads.
	 *
	 * @param request the request
	 * @return the number
	 */
	private static int trial(SessionRequest request)
	{
		Matcher matcher = TRIAL.matcher(request.turns().getFirst());
		if (!matcher.find())
			throw new AssertionError("The request names no trial: " + request.turns().getFirst());
		return Integer.parseInt(matcher.group(1));
	}

	/**
	 * Returns the entry of a pair whose effort is {@code high}.
	 *
	 * @param cache   the cache
	 * @param harness the harness's name
	 * @param model   the pair's model
	 * @return the entry
	 */
	private static CacheEntry entry(TunedAssertionCache cache, String harness, String model)
	{
		return cache.entries().stream().filter(entry -> entry.harness().equals(harness) &&
			entry.model().equals(model) && entry.effort().equals("high")).findFirst().orElseThrow();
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
	 * Returns a script whose assertion evaluator reads every trial as its expected verdict, so that each tier agrees
	 * with every assertion tuning trial and every trial of assertion certification.
	 *
	 * @return the script
	 */
	private SelectionScript script()
	{
		return new SelectionScript(fixture, evaluation -> SelectionFixture.expectedOf(evaluation.trial()),
			rewriting -> SelectionScript.rewriteAll(fixture, rewriting));
	}

	/**
	 * Returns the factory of a run with the harness {@code claude}.
	 *
	 * @param script the fake sessions
	 * @return the factory
	 */
	private HarnessFactory claude(SelectionScript script)
	{
		return root -> List.of(fixture.harness(CLAUDE, SelectionFixture.tiersOf(CLAUDE), script, root));
	}

	/**
	 * Returns the factory of a run with the harnesses {@code claude} and {@code codex}.
	 *
	 * @param script the fake sessions
	 * @return the factory
	 */
	private HarnessFactory both(SelectionScript script)
	{
		return root -> List.of(fixture.harness(CLAUDE, SelectionFixture.tiersOf(CLAUDE), script, root),
			fixture.harness(CODEX, SelectionFixture.tiersOf(CODEX), script, root));
	}

	/**
	 * Runs evaluator selection against a script.
	 *
	 * @param script    the fake sessions of the contract author
	 * @param stored    the cache that an earlier campaign stored
	 * @param harnesses creates the harnesses, given an existing directory for their evaluator directories
	 * @return the result
	 * @throws IOException          if a session or a directory fails
	 * @throws InterruptedException if the operation is interrupted
	 */
	private EvaluatorSelectionResult run(SelectionScript script, Optional<TunedAssertionCache> stored,
		HarnessFactory harnesses) throws IOException, InterruptedException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("wording-sensitivity-check"));
			Path project = Files.createDirectory(root.resolve("project"));
			Path authorDirectory = Files.createDirectory(root.resolve("author"));
			Path scratch = Files.createDirectory(root.resolve("scratch"));
			List<SelectionHarness> created = harnesses.create(root);
			EvaluatorSelection selection = new EvaluatorSelection(fixture.json, SelectionFixture.AUTHORING, fixture.split,
				script, created, fixture.clock, ParallelWindow.serial());
			return selection.select(fixture.test, fixture.evaluated(), project, authorDirectory, scratch, stored);
		}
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
