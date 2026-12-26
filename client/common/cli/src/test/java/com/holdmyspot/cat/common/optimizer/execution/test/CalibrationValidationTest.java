package com.holdmyspot.cat.common.optimizer.execution.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.optimizer.execution.AssertionVerdict;
import com.holdmyspot.cat.common.optimizer.execution.EvaluatorSelection;
import com.holdmyspot.cat.common.optimizer.execution.EvaluatorSelectionResult;
import com.holdmyspot.cat.common.optimizer.execution.EvaluatorTrial;
import com.holdmyspot.cat.common.optimizer.execution.ParallelWindow;
import com.holdmyspot.cat.common.optimizer.execution.SelectionHarness;
import com.holdmyspot.cat.common.optimizer.execution.SelectionSessions;
import com.holdmyspot.cat.common.optimizer.port.AssertionEvaluatorTiers;
import com.holdmyspot.cat.common.optimizer.port.SessionRequest;
import com.holdmyspot.cat.common.optimizer.port.SessionResult;
import com.holdmyspot.cat.common.optimizer.port.SessionRole;
import com.holdmyspot.cat.common.optimizer.proposal.RecordedSelection;
import com.holdmyspot.cat.common.optimizer.proposal.RecordedValidation;
import org.testng.annotations.DataProvider;
import org.testng.annotations.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Tests how evaluator selection validates a tier on trials of assertion certification, with fake sessions.
 */
public final class CalibrationValidationTest
{
	private static final String LOW = "model-low";
	private static final String MEDIUM = "model-medium";
	private static final String HIGH = "model-high";
	private static final String XHIGH = "model-xhigh";
	private static final Pattern TRIAL = Pattern.compile("\\[t(\\d+)] Reply");
	private final SelectionFixture fixture = new SelectionFixture();

	/**
	 * Creates the test.
	 */
	public CalibrationValidationTest()
	{
	}

	/**
	 * Verifies that 59 matches on trials of assertion certification certify the cheapest tier with N 59, that the tier
	 * evaluates each of the 59 once and no xhigh-tier session runs, and that the certified evaluator records the
	 * agent's name, model and effort.
	 *
	 * @throws IOException          if a session or a directory fails
	 * @throws InterruptedException if the operation is interrupted
	 */
	@Test
	public void allMatchesCertifyTheTier() throws IOException, InterruptedException
	{
		// Requirement: R-L27
		SelectionScript script = script(evaluation -> SelectionFixture.expectedOf(evaluation.trial()));
		EvaluatorSelectionResult result = select(script);

		EvaluatorSelectionResult.HarnessSelection selection = only(result);
		requireThat(selection.evaluator().agent(), "agent").isEqualTo("assertion-evaluator-low");
		requireThat(selection.evaluator().model(), "model").isEqualTo(LOW);
		requireThat(selection.evaluator().effort(), "effort").isEqualTo("high");
		requireThat(selection.reason(), "reason").isNull();
		requireThat(selection.validation().trialCount(), "N").isEqualTo(59);
		requireThat(selection.validation().weakerCheck(), "weakerCheck").isFalse();
		requireThat(selection.validation().attempts().size(), "attempts").isEqualTo(1);
		EvaluatorSelectionResult.Attempt attempt = selection.validation().attempts().getFirst();
		requireThat(attempt.passed(), "passed").isTrue();
		requireThat(attempt.trials().size(), "trials").isEqualTo(59);
		requireThat(attempt.mismatches(), "mismatches").isEmpty();
		List<Integer> certified = assertionCertification(script, LOW);
		requireThat(certified.size(), "lowEvaluations").isEqualTo(59);
		requireThat(new HashSet<>(certified).size(), "distinct").isEqualTo(59);
		requireThat(SelectionFixture.evaluatorModels(script.requests).contains(XHIGH), "xhighSession").isFalse();
		requireThat(script.requests(SessionRole.EVALUATOR_TRIALS_AUTHOR).size(), "authorSessions").isEqualTo(2);
	}

	/**
	 * Verifies that one mismatch that the xhigh-tier evaluators uphold fails the attempt, that the mismatched trial
	 * joins the assertion tuning trials with its expected verdict and without the failed verdict, that a rewrite
	 * session rewrites the text against it, and that 59 new trials are then validated under the new text.
	 *
	 * @throws IOException          if a session or a directory fails
	 * @throws InterruptedException if the operation is interrupted
	 */
	@Test
	public void upheldMismatchFailsTheAttempt() throws IOException, InterruptedException
	{
		// Requirement: R-L27
		// The cheapest tier reads trial 105 wrongly under the original text, and the xhigh tier reads it as the author
		// expected
		SelectionScript script = script(evaluation ->
		{
			String expected = SelectionFixture.expectedOf(evaluation.trial());
			if (evaluation.model().equals(LOW) && evaluation.trial() == 105 && evaluation.version() == 0)
				return opposite(expected);
			return expected;
		});
		EvaluatorSelectionResult result = select(script);

		EvaluatorSelectionResult.HarnessSelection selection = only(result);
		requireThat(selection.evaluator().model(), "evaluator").isEqualTo(LOW);
		requireThat(selection.validation().attempts().size(), "attempts").isEqualTo(2);
		EvaluatorSelectionResult.Attempt failed = selection.validation().attempts().getFirst();
		requireThat(failed.passed(), "failedPassed").isFalse();
		requireThat(failed.mismatches().size(), "mismatches").isEqualTo(1);
		EvaluatorSelectionResult.Mismatch mismatch = failed.mismatches().getFirst();
		requireThat(mismatch.trial().id(), "mismatchId").isEqualTo("c1-t105");
		requireThat(mismatch.faulty(), "faulty").isFalse();
		requireThat(mismatch.verdict().verdict(), "tierVerdict").isNotEqualTo(mismatch.trial().expectedVerdict());
		for (AssertionVerdict crossCheck : mismatch.crossCheck())
			requireThat(crossCheck.verdict(), "crossCheck").isEqualTo(mismatch.trial().expectedVerdict());
		requireThat(selection.validation().attempts().get(1).passed(), "secondPassed").isTrue();
		requireThat(selection.validation().trialCount(), "N").isEqualTo(59);

		// The mismatched trial joined the tuning trials with its expected verdict
		EvaluatorTrial joined = trial(selection.trials(), "c1-t105");
		requireThat(joined.expectedVerdict(), "joinedExpected").isEqualTo(mismatch.trial().expectedVerdict());
		// The failed verdict was not carried over: the tier evaluated the joined trial in two fresh sessions
		long underOriginalText = evaluationRequests(script, LOW).stream().
			filter(request -> number(request) == 105 && !request.turns().getFirst().contains("version 1")).count();
		requireThat(underOriginalText, "evaluationsOf105UnderOriginalText").isEqualTo(3L);
		// The rewrite session sees the joined trial, and the text changes before the new trials are evaluated
		List<SessionRequest> rewrites = script.requests(SessionRole.ASSERTION_REWRITER);
		requireThat(rewrites.size(), "rewriteSessions").isEqualTo(1);
		requireThat(rewrites.getFirst().turns().getFirst(), "rewriteRequest").contains("[t105] Reply");
		requireThat(selection.rewrites().size(), "rewrites").isEqualTo(1);
		requireThat(selection.assertionText(), "assertionText").contains("version 1");
		requireThat(script.requests(SessionRole.EVALUATOR_TRIALS_AUTHOR).size(), "authorSessions").isEqualTo(3);
		for (SessionRequest request : evaluationRequests(script, LOW))
		{
			int number = number(request);
			if (number >= 200)
				requireThat(request.turns().getFirst(), "newTrialRequest").contains("version 1");
		}
	}

	/**
	 * Verifies that a mismatch on which both xhigh-tier evaluators side with the tier is faulty, that with one harness
	 * two sessions of its xhigh-tier evaluator check it and the weaker check is recorded, that a session which sees no
	 * verdict writes a replacement of the same class and kind, which the tier evaluates, and that N stays 59.
	 *
	 * @throws IOException          if a session or a directory fails
	 * @throws InterruptedException if the operation is interrupted
	 */
	@Test
	public void voidedMismatchIsReplaced() throws IOException, InterruptedException
	{
		// Requirement: R-L27
		// The cheapest tier and the xhigh tier both read trial 105 against the author's expected verdict
		SelectionScript script = script(evaluation ->
		{
			String expected = SelectionFixture.expectedOf(evaluation.trial());
			if (evaluation.trial() == 105 && (evaluation.model().equals(LOW) || evaluation.model().equals(XHIGH)))
				return opposite(expected);
			return expected;
		});
		EvaluatorSelectionResult result = select(script);

		EvaluatorSelectionResult.HarnessSelection selection = only(result);
		requireThat(selection.evaluator().model(), "evaluator").isEqualTo(LOW);
		requireThat(selection.validation().attempts().size(), "attempts").isEqualTo(1);
		EvaluatorSelectionResult.Attempt attempt = selection.validation().attempts().getFirst();
		requireThat(attempt.passed(), "passed").isTrue();
		requireThat(attempt.mismatches().size(), "mismatches").isEqualTo(1);
		EvaluatorSelectionResult.Mismatch faulty = attempt.mismatches().getFirst();
		requireThat(faulty.faulty(), "faulty").isTrue();
		requireThat(faulty.trial().id(), "faultyId").isEqualTo("c1-t105");
		requireThat(faulty.replacement().trialClass(), "replacementClass").isEqualTo(faulty.trial().trialClass());
		requireThat(faulty.replacement().kind(), "replacementKind").isEqualTo(faulty.trial().kind());
		requireThat(attempt.trials().size(), "trials").isEqualTo(59);
		requireThat(attempt.trials().contains(faulty.trial()), "containsFaulty").isFalse();
		requireThat(attempt.trials().contains(faulty.replacement()), "containsReplacement").isTrue();
		requireThat(selection.validation().trialCount(), "N").isEqualTo(59);
		requireThat(selection.validation().weakerCheck(), "weakerCheck").isTrue();

		// Two sessions of the one harness's xhigh-tier evaluator checked the mismatch, and no other
		requireThat(evaluated(script, XHIGH), "xhighEvaluations").isEqualTo(List.of(105, 105));
		// The replacement was evaluated by the tier that faulty its predecessor
		requireThat(assertionCertification(script, LOW).contains(10_001), "replacementEvaluated").isTrue();
		// The session that wrote the replacement saw neither the faulty trial nor any verdict
		List<SessionRequest> writers = script.requests(SessionRole.EVALUATOR_TRIALS_AUTHOR);
		requireThat(writers.size(), "authorSessions").isEqualTo(3);
		String replacementRequest = writers.get(2).turns().getFirst();
		requireThat(replacementRequest, "replacementRequest").contains("Write exactly 1 evaluator trial").
			doesNotContain("Its expected verdict is").doesNotContain("[t105]").
			doesNotContain("The evidence decides it.").doesNotContain(XHIGH).doesNotContain(LOW);

		// The selection record keeps N, the weaker check and the attempt's faulty trial with its replacement
		RecordedSelection recorded = RecordedSelection.of("brief_answer", SelectionFixture.ASSERTION_ID, "identity",
			SelectionFixture.ORIGINAL_TEXT, selection, List.of());
		RecordedValidation validation = recorded.validation();
		requireThat(validation.trialCount(), "recordedN").isEqualTo(59);
		requireThat(validation.weakerCheck(), "recordedWeakerCheck").isTrue();
		requireThat(validation.attempts().size(), "recordedAttempts").isEqualTo(1);
		RecordedValidation.Mismatch kept = validation.attempts().getFirst().mismatches().getFirst();
		requireThat(kept.trialId(), "recordedFaulty").isEqualTo("c1-t105");
		requireThat(kept.faulty(), "recordedFaultyFlag").isTrue();
		requireThat(kept.replacementId(), "recordedReplacement").isEqualTo(faulty.replacement().id());
		requireThat(kept.crossCheck().size(), "recordedCrossCheck").isEqualTo(2);
		requireThat(recorded.setting().evidence().replacedTrials().getFirst().faultyId(), "settingFaulty").
			isEqualTo("c1-t105");
		requireThat(recorded.setting().evidence().replacedTrials().getFirst().replacementId(), "settingReplacement").
			isEqualTo(faulty.replacement().id());
	}

	/**
	 * Makes trial 7 of a set of assertion certification the only trial of its class that expects {@code fail}: every
	 * other such trial of the class expects {@code pass} instead.
	 *
	 * @param trials  the set, whose trials the script numbers from 100
	 * @param changed receives the number of each trial that now expects {@code pass}
	 * @return trial 7, which is near its boundary and expects {@code fail}
	 */
	private static ObjectNode leaveOneFailingTrial(ArrayNode trials, Set<Integer> changed)
	{
		ObjectNode only = (ObjectNode) trials.get(7);
		for (int i = 0; i < trials.size(); ++i)
		{
			ObjectNode trial = (ObjectNode) trials.get(i);
			if (i == 7 || !trial.get("class").asString().equals(only.get("class").asString()) ||
				!trial.get("expected_verdict").asString().equals("fail"))
			{
				continue;
			}
			trial.put("kind", "clear_pass").put("expected_verdict", "pass");
			changed.add(100 + i);
		}
		return only;
	}

	/**
	 * Returns why a trial is replaced.
	 *
	 * @return {@code faulty} or {@code repeated}
	 */
	@DataProvider
	public Object[][] replacedTrials()
	{
		return new Object[][]{{"faulty"}, {"repeated"}};
	}

	/**
	 * Verifies that the replacement of the only trial of a class that expects {@code fail} is asked to expect
	 * {@code fail} too, so that the class keeps a trial of each expected verdict among the 59.
	 *
	 * @param why why the trial is replaced
	 * @throws IOException          if a session or a directory fails
	 * @throws InterruptedException if the operation is interrupted
	 */
	@Test(dataProvider = "replacedTrials")
	public void replacementKeepsBothVerdictsOfItsClass(String why) throws IOException, InterruptedException
	{
		// Requirement: R-L27
		// Trial 107 is near its boundary, expects fail, and is the only trial of its class that expects fail
		Set<Integer> changed = new HashSet<>();
		Map<Integer, String> written = new HashMap<>();
		SelectionScript script = script(evaluation ->
		{
			int number = evaluation.trial();
			if (written.containsKey(number))
				return written.get(number);
			if (changed.contains(number))
				return "pass";
			String expected = SelectionFixture.expectedOf(number);
			if (number == 107 && (evaluation.model().equals(LOW) || evaluation.model().equals(XHIGH)))
				return opposite(expected);
			return expected;
		}).certifying(output ->
		{
			ArrayNode trials = (ArrayNode) output.get("trials");
			ObjectNode only = leaveOneFailingTrial(trials, changed);
			if (why.equals("repeated"))
			{
				only.set("trial_response", trials.get(0).get("trial_response").deepCopy());
				only.put("test_case", trials.get(0).get("test_case").asInt());
			}
			return output;
		}).replacing(output ->
		{
			JsonNode trial = output.get("trials").get(0);
			written.put(Integer.parseInt(trial.get("id").asString().substring(1)),
				trial.get("expected_verdict").asString());
			return output;
		});
		EvaluatorSelectionResult result = select(script);

		EvaluatorSelectionResult.Attempt attempt = only(result).validation().attempts().getFirst();
		requireThat(attempt.passed(), "passed").isTrue();
		requireThat(attempt.trials().size(), "trials").isEqualTo(59);
		String trialClass = fixture.classes().get(7 % fixture.classes().size());
		requireThat(attempt.trials().stream().filter(trial -> trial.trialClass().equals(trialClass)).
			map(trial -> trial.expectedVerdict().name()).distinct().sorted().toList(), "verdictsOfClass").
			isEqualTo(List.of("FAIL", "PASS"));
		requireThat(script.requests(SessionRole.EVALUATOR_TRIALS_AUTHOR).getLast().turns().getFirst(),
			"replacementRequest").contains("Its expected verdict is `fail`.");
	}

	/**
	 * Verifies that selection does not finish when the replacement of the only trial of a class that expects
	 * {@code fail} still expects {@code pass} after the correction turn, and that the failure names the class and the
	 * verdict.
	 *
	 * @throws InterruptedException if the operation is interrupted
	 * @throws IOException          if a directory cannot be used
	 */
	@Test
	public void replacementKeepingWrongVerdictFails() throws IOException, InterruptedException
	{
		// Requirement: R-L27
		// Trial 107 is faulty, expects fail, and is the only trial of its class that expects fail
		Set<Integer> changed = new HashSet<>();
		SelectionScript script = script(evaluation ->
		{
			int number = evaluation.trial();
			if (changed.contains(number))
				return "pass";
			String expected = SelectionFixture.expectedOf(number);
			if (number == 107 && (evaluation.model().equals(LOW) || evaluation.model().equals(XHIGH)))
				return opposite(expected);
			return expected;
		}).certifying(output ->
		{
			leaveOneFailingTrial((ArrayNode) output.get("trials"), changed);
			return output;
		}).replacing(output ->
		{
			((ObjectNode) output.get("trials").get(0)).put("expected_verdict", "pass");
			return output;
		});
		List<String> corrections = new ArrayList<>();
		// The script's author writes the same trial in the correction turn
		SelectionSessions author = request ->
		{
			SessionResult result = script.run(request);
			if (result instanceof SessionResult.Completed completed &&
				request.turns().getFirst().contains("Its expected verdict is `fail`"))
			{
				request.followUp().orElseThrow().next(completed).ifPresent(corrections::add);
			}
			return result;
		};

		String failure = "";
		try
		{
			selectIn(author, root -> List.of(fixture.harness("claude", fixture.tiers, script, root)));
		}
		catch (IOException e)
		{
			failure = e.getMessage();
		}

		String refusal = "The class '" + fixture.classes().get(7 % fixture.classes().size()) +
			"' has no other evaluator trial with expected verdict fail, so the replacement ";
		requireThat(failure, "failure").contains(refusal).contains("must expect fail");
		requireThat(corrections.size(), "corrections").isEqualTo(1);
		requireThat(corrections.getFirst(), "correction").contains(refusal);
	}

	/**
	 * Verifies that an attempt with 10 faulty evaluator-trials replaces each of them, that the replacements are not
	 * counted among the 59, and that the attempt passes.
	 *
	 * @throws IOException          if a session or a directory fails
	 * @throws InterruptedException if the operation is interrupted
	 */
	@Test
	public void tenFaultyTrialsAreReplaced() throws IOException, InterruptedException
	{
		// Requirement: R-L27
		// The cheapest tier and the xhigh tier read each of the trials 100 to 109 against the author's expected verdict
		SelectionScript script = script(evaluation -> faultyTrials(evaluation, 100, 10));
		EvaluatorSelectionResult result = select(script);

		EvaluatorSelectionResult.HarnessSelection selection = only(result);
		requireThat(selection.evaluator().model(), "evaluator").isEqualTo(LOW);
		requireThat(selection.validation().attempts().size(), "attempts").isEqualTo(1);
		EvaluatorSelectionResult.Attempt attempt = selection.validation().attempts().getFirst();
		requireThat(attempt.passed(), "passed").isTrue();
		requireThat(attempt.mismatches().size(), "mismatches").isEqualTo(10);
		requireThat(attempt.mismatches().stream().allMatch(EvaluatorSelectionResult.Mismatch::faulty), "allFaulty").
			isTrue();
		requireThat(attempt.trials().size(), "trials").isEqualTo(59);
		requireThat(selection.validation().trialCount(), "N").isEqualTo(59);
		// Each of the 10 replacements was written by its own session and was evaluated once
		long replacementSessions = script.requests(SessionRole.EVALUATOR_TRIALS_AUTHOR).stream().
			filter(request -> request.turns().getFirst().contains("Write exactly 1 evaluator trial")).count();
		requireThat(replacementSessions, "replacementSessions").isEqualTo(10L);
		requireThat(assertionCertification(script,
			LOW).stream().filter(number -> number >= SelectionFixture.REPLACEMENT_BASE).
			count(), "replacementEvaluations").isEqualTo(10L);
	}

	/**
	 * Verifies that the 11th faulty evaluator-trial of an attempt is not replaced and fails the attempt, with the 10
	 * earlier faulty trials replaced, that the 11th trial joins the assertion tuning trials as any other mismatch does,
	 * and that the next attempt validates 59 new trials.
	 *
	 * @throws IOException          if a session or a directory fails
	 * @throws InterruptedException if the operation is interrupted
	 */
	@Test
	public void eleventhFaultyTrialFailsTheAttempt() throws IOException, InterruptedException
	{
		// Requirement: R-L27
		// The cheapest tier and the xhigh tier read each of the trials 100 to 110 against the author's expected verdict
		SelectionScript script = script(evaluation -> faultyTrials(evaluation, 100, 11));
		EvaluatorSelectionResult result = select(script);

		EvaluatorSelectionResult.HarnessSelection selection = only(result);
		requireThat(selection.evaluator().model(), "evaluator").isEqualTo(LOW);
		requireThat(selection.validation().attempts().size(), "attempts").isEqualTo(2);
		EvaluatorSelectionResult.Attempt failed = selection.validation().attempts().getFirst();
		requireThat(failed.passed(), "failedPassed").isFalse();
		requireThat(failed.reason(), "failedReason").isEqualTo(EvaluatorSelection.TOO_MANY_FAULTY_TRIALS);
		requireThat(failed.mismatches().size(), "mismatches").isEqualTo(11);
		requireThat(failed.mismatches().stream().filter(EvaluatorSelectionResult.Mismatch::faulty).count(),
			"faultyTrials").isEqualTo(10L);
		EvaluatorSelectionResult.Mismatch eleventh = failed.mismatches().getLast();
		requireThat(eleventh.trial().id(), "eleventhId").isEqualTo("c1-t110");
		requireThat(eleventh.faulty(), "eleventhFaulty").isFalse();
		requireThat(eleventh.replacement(), "eleventhReplacement").isNull();
		long replacementSessions = script.requests(SessionRole.EVALUATOR_TRIALS_AUTHOR).stream().
			filter(request -> request.turns().getFirst().contains("Write exactly 1 evaluator trial")).count();
		requireThat(replacementSessions, "replacementSessions").isEqualTo(10L);
		// The 11th trial joined the tuning trials with its expected verdict, as a mismatch that fails the attempt does
		requireThat(trial(selection.trials(), "c1-t110").expectedVerdict(), "joinedExpected").
			isEqualTo(eleventh.trial().expectedVerdict());
		// The next attempt validated 59 new trials, which no tier faulty
		EvaluatorSelectionResult.Attempt second = selection.validation().attempts().get(1);
		requireThat(second.passed(), "secondPassed").isTrue();
		requireThat(second.reason(), "secondReason").isNull();
		requireThat(second.trials().size(), "secondTrials").isEqualTo(59);
		requireThat(selection.validation().trialCount(), "N").isEqualTo(59);
		// The selection record keeps the cap as the reason that the attempt failed, and the 11th trial unreplaced
		RecordedSelection recorded = RecordedSelection.of("brief_answer", SelectionFixture.ASSERTION_ID, "identity",
			SelectionFixture.ORIGINAL_TEXT, selection, List.of());
		RecordedValidation.Attempt kept = recorded.validation().attempts().getFirst();
		requireThat(kept.reason(), "recordedReason").isEqualTo(EvaluatorSelection.TOO_MANY_FAULTY_TRIALS);
		requireThat(kept.mismatches().getLast().faulty(), "recordedEleventhFaulty").isFalse();
		requireThat(recorded.validation().attempts().get(1).reason(), "recordedSecondReason").isNull();
		// The tier that passed on the second attempt is the evaluator, with no reason
		requireThat(recorded.setting().reason(), "settingReason").isNull();
	}

	/**
	 * Verifies that a harness whose last validation attempt ended at the cap on faulty evaluator-trials ends with its
	 * xhigh-tier evaluator, with the cap as the reason in the selection and in the evaluator setting, after two attempts
	 * at each of the three cheaper tiers.
	 *
	 * @throws IOException          if a session or a directory fails
	 * @throws InterruptedException if the operation is interrupted
	 */
	@Test
	public void capOfTheLastAttemptIsTheReason() throws IOException, InterruptedException
	{
		// Requirement: R-L27
		// Each tier reads the trials 0 to 10 of each of its own two sets against the author, and the xhigh tier sides with
		// it, so that the 11th faulty evaluator-trial of each attempt fails the attempt
		SelectionScript script = script(evaluation ->
		{
			String expected = SelectionFixture.expectedOf(evaluation.trial());
			int set = evaluation.trial() / 100;
			boolean against = evaluation.trial() < SelectionFixture.REPLACEMENT_BASE && evaluation.trial() % 100 <= 10;
			boolean own = switch (evaluation.model())
			{
				case LOW -> set == 1 || set == 2;
				case MEDIUM -> set == 3 || set == 4;
				case HIGH -> set == 5 || set == 6;
				default -> set >= 1 && set <= 6;
			};
			boolean first = evaluation.session() == 0 || evaluation.model().equals(XHIGH);
			if (against && own && first)
				return opposite(expected);
			return expected;
		});
		EvaluatorSelectionResult result = select(script);

		EvaluatorSelectionResult.HarnessSelection selection = only(result);
		requireThat(selection.evaluator().agent(), "agent").isEqualTo(AssertionEvaluatorTiers.XHIGH_AGENT);
		requireThat(selection.reason(), "reason").isEqualTo(EvaluatorSelection.TOO_MANY_FAULTY_TRIALS);
		List<EvaluatorSelectionResult.Attempt> attempts = selection.validation().attempts();
		requireThat(attempts.stream().map(attempt -> attempt.tier().model()).toList(), "attemptTiers").
			isEqualTo(List.of(LOW, LOW, MEDIUM, MEDIUM, HIGH, HIGH));
		requireThat(attempts.stream().allMatch(attempt ->
			EvaluatorSelection.TOO_MANY_FAULTY_TRIALS.equals(attempt.reason())), "everyAttemptCapped").isTrue();
		RecordedSelection recorded = RecordedSelection.of("brief_answer", SelectionFixture.ASSERTION_ID, "identity",
			SelectionFixture.ORIGINAL_TEXT, selection, List.of());
		requireThat(recorded.setting().reason(), "settingReason").isEqualTo(EvaluatorSelection.TOO_MANY_FAULTY_TRIALS);
		requireThat(recorded.setting().tunedText(), "settingText").isNull();
	}

	/**
	 * Verifies that with two harnesses the two xhigh-tier evaluators of the two harnesses check a mismatch, and that
	 * the weaker check is not recorded.
	 *
	 * @throws IOException          if a session or a directory fails
	 * @throws InterruptedException if the operation is interrupted
	 */
	@Test
	public void twoHarnessesCrossCheck() throws IOException, InterruptedException
	{
		// Requirement: R-L27
		// Claude's cheapest tier reads trial 105 against its expected verdict, and both xhigh-tier evaluators side with it
		SelectionScript script = script(evaluation ->
		{
			String expected = SelectionFixture.expectedOf(evaluation.trial());
			if (evaluation.trial() == 105 && (evaluation.model().equals("claude-low") ||
				evaluation.model().endsWith("-xhigh")))
			{
				return opposite(expected);
			}
			return expected;
		});
		EvaluatorSelectionResult result = selectIn(script, root -> List.of(
			fixture.harness("claude", SelectionFixture.tiersOf("claude"), script, root),
			fixture.harness("codex", SelectionFixture.tiersOf("codex"), script, root)));

		EvaluatorSelectionResult.HarnessSelection claude = result.harnesses().get(0);
		requireThat(claude.validation().weakerCheck(), "claudeWeaker").isFalse();
		requireThat(claude.validation().attempts().getFirst().mismatches().getFirst().faulty(), "faulty").isTrue();
		requireThat(claude.validation().trialCount(), "claudeN").isEqualTo(59);
		EvaluatorSelectionResult.HarnessSelection codex = result.harnesses().get(1);
		requireThat(codex.validation().trialCount(), "codexN").isEqualTo(59);
		requireThat(codex.validation().attempts().getFirst().mismatches(), "codexMismatches").isEmpty();
		requireThat(evaluated(script, "claude-xhigh"), "claudeXhigh").isEqualTo(List.of(105));
		requireThat(evaluated(script, "codex-xhigh"), "codexXhigh").isEqualTo(List.of(105));
	}

	/**
	 * Verifies that a mismatch on which the xhigh-tier evaluators disagree with each other counts: the attempt fails
	 * and the trial is not faulty or replaced.
	 *
	 * @throws IOException          if a session or a directory fails
	 * @throws InterruptedException if the operation is interrupted
	 */
	@Test
	public void disagreeingCrossCheckCounts() throws IOException, InterruptedException
	{
		// Requirement: R-L27
		// The cheapest tier reads trial 105 wrongly in the attempt only. Of the two xhigh-tier sessions, the first sides
		// with the tier and the second with the author
		SelectionScript script = script(evaluation ->
		{
			String expected = SelectionFixture.expectedOf(evaluation.trial());
			if (evaluation.trial() != 105)
				return expected;
			if (evaluation.model().equals(LOW) && evaluation.session() == 0)
				return opposite(expected);
			if (evaluation.model().equals(XHIGH) && evaluation.session() == 0)
				return opposite(expected);
			return expected;
		});
		EvaluatorSelectionResult result = select(script);

		EvaluatorSelectionResult.HarnessSelection selection = only(result);
		EvaluatorSelectionResult.Attempt first = selection.validation().attempts().getFirst();
		requireThat(first.passed(), "firstPassed").isFalse();
		requireThat(first.mismatches().getFirst().faulty(), "faulty").isFalse();
		requireThat(first.mismatches().getFirst().replacement(), "replacement").isNull();
		requireThat(first.mismatches().getFirst().crossCheck().stream().map(AssertionVerdict::verdict).distinct().
			count(), "crossCheckVerdicts").isEqualTo(2L);
		requireThat(first.trials().size(), "firstTrials").isEqualTo(59);
		for (SessionRequest request : script.requests(SessionRole.EVALUATOR_TRIALS_AUTHOR))
			requireThat(request.turns().getFirst(), "authorRequest").doesNotContain("Write exactly 1 evaluator trial");
		// The joined trial agrees in both fresh sessions, so the second attempt needs no rewrite and passes
		requireThat(script.rewrites(), "rewrites").isEqualTo(0);
		requireThat(selection.validation().attempts().size(), "attempts").isEqualTo(2);
		requireThat(selection.validation().attempts().get(1).passed(), "secondPassed").isTrue();
		requireThat(selection.validation().trialCount(), "N").isEqualTo(59);
	}

	/**
	 * Verifies that a second failed attempt at a tier makes the harness's next tier be tried, that no third attempt at
	 * one tier and no second evaluation of one trial by a tier in one attempt is ever requested, and that the next tier
	 * certifies when it passes.
	 *
	 * @throws IOException          if a session or a directory fails
	 * @throws InterruptedException if the operation is interrupted
	 */
	@Test
	public void secondFailedAttemptTriesTheNextTier() throws IOException, InterruptedException
	{
		// Requirement: R-L27
		// The cheapest tier reads one trial of each of its two attempts wrongly, in every session, so the first attempt's
		// failure rewrites the text. The medium tier reads every trial as expected
		SelectionScript script = script(evaluation ->
		{
			String expected = SelectionFixture.expectedOf(evaluation.trial());
			if (evaluation.model().equals(LOW) && ((evaluation.trial() == 105 && evaluation.version() == 0) ||
				(evaluation.trial() == 205 && evaluation.version() == 1)))
			{
				return opposite(expected);
			}
			return expected;
		});
		EvaluatorSelectionResult result = select(script);

		EvaluatorSelectionResult.HarnessSelection selection = only(result);
		requireThat(selection.evaluator().model(), "evaluator").isEqualTo(MEDIUM);
		requireThat(selection.reason(), "reason").isNull();
		List<EvaluatorSelectionResult.Attempt> attempts = selection.validation().attempts();
		requireThat(attempts.stream().map(attempt -> attempt.tier().model()).toList(), "attemptTiers").
			isEqualTo(List.of(LOW, LOW, MEDIUM));
		requireThat(attempts.stream().map(EvaluatorSelectionResult.Attempt::passed).toList(), "attemptsPassed").
			isEqualTo(List.of(false, false, true));
		requireThat(selection.validation().trialCount(), "N").isEqualTo(59);
		// The medium tier starts from the text that the cheapest tier's first attempt left, and not from the user's text
		requireThat(selection.assertionText(), "mediumText").contains("version 1");
		for (SessionRequest request : evaluationRequests(script, MEDIUM))
		{
			requireThat(request.turns().getFirst(), "mediumRequest").contains("version 1").
				doesNotContain(SelectionFixture.ORIGINAL_TEXT);
		}
		requireThat(result.cache().entries().stream().filter(entry -> entry.model().equals(MEDIUM)).findFirst().
			orElseThrow().text(), "mediumEntryText").isEqualTo(result.cache().entries().stream().
			filter(entry -> entry.model().equals(LOW)).findFirst().orElseThrow().text());
		List<Integer> lowAssertionCertification = assertionCertification(script, LOW);
		requireThat(lowAssertionCertification.size(), "lowAssertionCertificationEvaluations").isEqualTo(2 * 59 + 4);
		requireThat(script.requests(SessionRole.EVALUATOR_TRIALS_AUTHOR).size(), "authorSessions").isEqualTo(4);
		// The 59 trials of each attempt are different trials, so each is evaluated once. The only trial that is evaluated
		// again is the joined one of the first attempt, in two fresh sessions under the original text and in two under
		// the rewritten text. The second attempt's joined trial is not evaluated by the cheapest tier, because no third
		// attempt follows
		requireThat(lowAssertionCertification.stream().filter(number -> number >= 300).count(),
			"lowThirdSet").isEqualTo(0L);
		requireThat(evaluated(script, MEDIUM).stream().filter(number -> number >= 300).count(), "mediumThirdSet").
			isEqualTo(59L);
	}

	/**
	 * Verifies that the xhigh-tier evaluator certifies with the reason only when no earlier tier passes, after two
	 * failed attempts at each of the cheapest, medium and high tiers, and that no tier is attempted a third time.
	 *
	 * @throws IOException          if a session or a directory fails
	 * @throws InterruptedException if the operation is interrupted
	 */
	@Test
	public void xhighCertifiesWhenNoTierPasses() throws IOException, InterruptedException
	{
		// Requirement: R-L27
		// Each of the three tiers reads one trial of each of its attempts wrongly, and the xhigh tier upholds the author
		SelectionScript script = script(evaluation ->
		{
			String expected = SelectionFixture.expectedOf(evaluation.trial());
			int number = evaluation.trial();
			boolean wrong = switch (evaluation.model())
			{
				case LOW -> number == 105 || number == 205;
				case MEDIUM -> number == 305 || number == 405;
				case HIGH -> number == 505 || number == 605;
				default -> false;
			};
			if (wrong && evaluation.session() == 0)
				return opposite(expected);
			return expected;
		});
		EvaluatorSelectionResult result = select(script);

		EvaluatorSelectionResult.HarnessSelection selection = only(result);
		requireThat(selection.evaluator().agent(), "agent").isEqualTo(AssertionEvaluatorTiers.XHIGH_AGENT);
		requireThat(selection.reason(), "reason").isEqualTo(EvaluatorSelection.ASSERTION_CERTIFICATION_FAILED);
		List<EvaluatorSelectionResult.Attempt> attempts = selection.validation().attempts();
		requireThat(attempts.stream().map(attempt -> attempt.tier().model()).toList(), "attemptTiers").
			isEqualTo(List.of(LOW, LOW, MEDIUM, MEDIUM, HIGH, HIGH));
		requireThat(attempts.stream().noneMatch(EvaluatorSelectionResult.Attempt::passed), "anyPassed").isTrue();
		requireThat(selection.validation().trialCount(), "N").isEqualTo(0);
		// The xhigh tier reads the text that the user wrote, whatever the lower tiers rewrote it to
		requireThat(selection.assertionText(), "assertionText").isEqualTo(SelectionFixture.ORIGINAL_TEXT);
		RecordedSelection recorded = RecordedSelection.of("brief_answer", SelectionFixture.ASSERTION_ID, "identity",
			SelectionFixture.ORIGINAL_TEXT, selection, List.of());
		requireThat(recorded.setting().tunedText(), "settingText").isNull();
		requireThat(recorded.setting().reason(), "settingReason").
			isEqualTo(EvaluatorSelection.ASSERTION_CERTIFICATION_FAILED);
		requireThat(script.requests(SessionRole.EVALUATOR_TRIALS_AUTHOR).size(), "authorSessions").isEqualTo(7);
		// The xhigh tier only cross-checked the six mismatches, two sessions each, and was not validated itself
		requireThat(evaluated(script, XHIGH).size(), "xhighEvaluations").isEqualTo(12);
		for (int tier = 0; tier < 3; ++tier)
		{
			String model = List.of(LOW, MEDIUM, HIGH).get(tier);
			int firstUnused = 100 * (2 * tier + 3);
			List<Integer> numbers = assertionCertification(script, model);
			requireThat(numbers.stream().filter(number -> number >= firstUnused).count(),
				model + "AfterItsAttempts").isEqualTo(0L);
		}
	}

	/**
	 * Verifies that a harness whose tiers fail validation and are rewritten leaves the other harness's text unchanged:
	 * the failing harness ends with its xhigh-tier evaluator, which reads the text that the user wrote, and the other
	 * harness certifies its cheapest tier on the text that the user wrote, which no rewrite reached.
	 *
	 * @throws IOException          if a session or a directory fails
	 * @throws InterruptedException if the operation is interrupted
	 */
	@Test
	public void failureLeavesOtherHarnessTextAlone() throws IOException, InterruptedException
	{
		// Requirement: R-L27
		// Each of claude's tiers below xhigh reads trial 105 against the author, and the two xhigh tiers uphold the author
		SelectionScript script = script(evaluation ->
		{
			String expected = SelectionFixture.expectedOf(evaluation.trial());
			if (evaluation.trial() == 105 && evaluation.model().startsWith("claude-") &&
				!evaluation.model().endsWith("-xhigh"))
			{
				return opposite(expected);
			}
			return expected;
		});
		EvaluatorSelectionResult result = selectIn(script, root -> List.of(
			fixture.harness("claude", SelectionFixture.tiersOf("claude"), script, root),
			fixture.harness("codex", SelectionFixture.tiersOf("codex"), script, root)));

		EvaluatorSelectionResult.HarnessSelection claude = result.harnesses().get(0);
		requireThat(claude.evaluator().agent(), "claudeAgent").isEqualTo(AssertionEvaluatorTiers.XHIGH_AGENT);
		requireThat(claude.reason(), "claudeReason").isNotNull();
		requireThat(claude.assertionText(), "claudeText").isEqualTo(SelectionFixture.ORIGINAL_TEXT);
		requireThat(script.rewrites(), "rewrites").isGreaterThan(0);
		EvaluatorSelectionResult.HarnessSelection codex = result.harnesses().get(1);
		requireThat(codex.evaluator().model(), "codexEvaluator").isEqualTo("codex-low");
		requireThat(codex.reason(), "codexReason").isNull();
		requireThat(codex.assertionText(), "codexText").isEqualTo(SelectionFixture.ORIGINAL_TEXT);
		requireThat(codex.rewrites(), "codexRewrites").isEmpty();
		for (SessionRequest request : script.requests(SessionRole.EVALUATOR))
		{
			if (request.profile().model().startsWith("codex"))
				requireThat(request.turns().getFirst(), "codexRequest").doesNotContain("version");
		}
	}

	/**
	 * Verifies that the rewrite after a failed attempt is not counted toward the limit of rewrites: it is requested
	 * after the six counted rewrites were made.
	 *
	 * @throws IOException          if a session or a directory fails
	 * @throws InterruptedException if the operation is interrupted
	 */
	@Test
	public void rewriteAfterFailedAttemptIsNotCounted() throws IOException, InterruptedException
	{
		// Requirement: R-L27
		// Under version v of the text, the cheapest tier disagrees on the trials from v to 9, so six rewrites leave it
		// with four disagreements. The medium tier reads trial 105 wrongly under every text before version 7
		SelectionScript script = script(evaluation ->
		{
			String expected = SelectionFixture.expectedOf(evaluation.trial());
			if (evaluation.model().equals(LOW) && evaluation.trial() >= evaluation.version() && evaluation.trial() < 10)
				return opposite(expected);
			if (evaluation.model().equals(MEDIUM) && evaluation.trial() == 105 && evaluation.version() < 7)
				return opposite(expected);
			return expected;
		});
		EvaluatorSelectionResult result = select(script);

		requireThat(script.rewrites(), "rewrites").isEqualTo(EvaluatorSelection.MAXIMUM_REWRITES + 1);
		EvaluatorSelectionResult.HarnessSelection selection = only(result);
		requireThat(selection.evaluator().model(), "evaluator").isEqualTo(MEDIUM);
		requireThat(selection.assertionText(), "assertionText").contains("version 7");
		requireThat(selection.validation().attempts().stream().map(EvaluatorSelectionResult.Attempt::passed).toList(),
			"attemptsPassed").isEqualTo(List.of(false, true));
	}

	/**
	 * Verifies that a trial of assertion certification that repeats another of the 59 counts once and is replaced, and
	 * that N stays 59.
	 *
	 * @throws IOException          if a session or a directory fails
	 * @throws InterruptedException if the operation is interrupted
	 */
	@Test
	public void repeatedTrialIsReplaced() throws IOException, InterruptedException
	{
		// Requirement: R-L27
		SelectionScript script = script(evaluation -> SelectionFixture.expectedOf(evaluation.trial())).
			certifying(output ->
			{
				// The eleventh trial answers the same test case with the same response as the first
				ArrayNode trials = (ArrayNode) output.get("trials");
				ObjectNode first = (ObjectNode) trials.get(0);
				ObjectNode repeat = (ObjectNode) trials.get(10);
				repeat.put("test_case", first.get("test_case").asInt());
				repeat.set("trial_response", first.get("trial_response").deepCopy());
				return output;
			});
		EvaluatorSelectionResult result = select(script);

		EvaluatorSelectionResult.HarnessSelection selection = only(result);
		requireThat(selection.evaluator().model(), "evaluator").isEqualTo(LOW);
		EvaluatorSelectionResult.Attempt attempt = selection.validation().attempts().getFirst();
		requireThat(attempt.passed(), "passed").isTrue();
		requireThat(attempt.trials().size(), "trials").isEqualTo(59);
		requireThat(selection.validation().trialCount(), "N").isEqualTo(59);
		// The repeat is never evaluated: the first trial once, and the replacement in its place
		List<Integer> numbers = assertionCertification(script, LOW);
		requireThat(numbers.size(), "evaluations").isEqualTo(59);
		requireThat(numbers.stream().filter(number -> number == 100).count(), "firstTrial").isEqualTo(1L);
		requireThat(numbers.stream().filter(number -> number >= SelectionFixture.REPLACEMENT_BASE).count(),
			"replacements").isEqualTo(1L);
		long replacementSessions = script.requests(SessionRole.EVALUATOR_TRIALS_AUTHOR).stream().
			filter(request -> request.turns().getFirst().contains("Write exactly 1 evaluator trial")).count();
		requireThat(replacementSessions, "replacementSessions").isEqualTo(1L);
		requireThat(selection.validation().attempts().getFirst().mismatches(), "mismatches").isEmpty();
	}

	/**
	 * Returns the script with an assertion evaluator and the rewrite that rewrites the text for every disagreement.
	 *
	 * @param evaluator decides each assertion evaluator verdict
	 * @return the script
	 */
	private SelectionScript script(SelectionScript.Evaluator evaluator)
	{
		return new SelectionScript(fixture, evaluator, rewriting -> SelectionScript.rewriteAll(fixture, rewriting));
	}

	/**
	 * Returns the verdict of an evaluator that reads some trials against the author's expected verdict: the cheapest
	 * tier does so the first time it reads one of them, and the xhigh tier each time, so that each of them is void.
	 *
	 * @param evaluation the evaluation
	 * @param first      the number of the first such trial
	 * @param count      how many trials, in a row, are read against the expected verdict
	 * @return {@code pass} or {@code fail}
	 */
	private static String faultyTrials(SelectionScript.Evaluation evaluation, int first, int count)
	{
		String expected = SelectionFixture.expectedOf(evaluation.trial());
		boolean against = evaluation.trial() >= first && evaluation.trial() < first + count;
		if (against && evaluation.model().equals(XHIGH))
			return opposite(expected);
		if (against && evaluation.model().equals(LOW) && evaluation.session() == 0)
			return opposite(expected);
		return expected;
	}

	/**
	 * Returns the number of each trial that a model evaluated, in order.
	 *
	 * @param script the script
	 * @param model  the model
	 * @return the numbers, with a trial once for each session
	 */
	private static List<Integer> evaluated(SelectionScript script, String model)
	{
		List<Integer> numbers = new ArrayList<>();
		for (SessionRequest request : evaluationRequests(script, model))
			numbers.add(number(request));
		return numbers;
	}

	/**
	 * Returns the number of each trial of assertion certification or replacement that a model evaluated, in order.
	 *
	 * @param script the script
	 * @param model  the model
	 * @return the numbers, with a trial once for each session
	 */
	private static List<Integer> assertionCertification(SelectionScript script, String model)
	{
		return evaluated(script, model).stream().filter(number -> number >= 100).toList();
	}

	/**
	 * Returns the assertion evaluator requests of a model.
	 *
	 * @param script the script
	 * @param model  the model
	 * @return the requests, in order
	 */
	private static List<SessionRequest> evaluationRequests(SelectionScript script, String model)
	{
		return script.requests(SessionRole.EVALUATOR).stream().
			filter(request -> request.profile().model().equals(model)).toList();
	}

	/**
	 * Returns the number of the trial that a request evaluates.
	 *
	 * @param request the request
	 * @return the number
	 */
	private static int number(SessionRequest request)
	{
		Matcher matcher = TRIAL.matcher(request.turns().getFirst());
		if (!matcher.find())
			throw new AssertionError("The request names no trial: " + request.turns().getFirst());
		return Integer.parseInt(matcher.group(1));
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
	 * Returns a trial by its id.
	 *
	 * @param trials the trials
	 * @param id     the id
	 * @return the trial
	 */
	private static EvaluatorTrial trial(List<EvaluatorTrial> trials, String id)
	{
		return trials.stream().filter(trial -> trial.id().equals(id)).findFirst().orElseThrow();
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
	 * Runs evaluator selection against a script, for one harness.
	 *
	 * @param script the fake sessions
	 * @return the result
	 * @throws IOException          if a session or a directory fails
	 * @throws InterruptedException if the operation is interrupted
	 */
	private EvaluatorSelectionResult select(SelectionScript script) throws IOException, InterruptedException
	{
		return selectIn(script, root -> List.of(fixture.harness("claude", fixture.tiers, script, root)));
	}

	/**
	 * Runs evaluator selection against a script, for some harnesses.
	 *
	 * @param author    the fake sessions of the contract author
	 * @param harnesses creates the harnesses, given an existing directory for their evaluator directories
	 * @return the result
	 * @throws IOException          if a session or a directory fails
	 * @throws InterruptedException if the operation is interrupted
	 */
	private EvaluatorSelectionResult selectIn(SelectionSessions author, HarnessFactory harnesses)
		throws IOException, InterruptedException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("evaluator-validation"));
			Path project = Files.createDirectory(root.resolve("project"));
			Path authorDirectory = Files.createDirectory(root.resolve("author"));
			Path scratch = Files.createDirectory(root.resolve("scratch"));
			EvaluatorSelection selection = new EvaluatorSelection(fixture.json, SelectionFixture.AUTHORING, fixture.split,
				author, harnesses.create(root), fixture.clock, ParallelWindow.serial());
			return selection.select(fixture.test, fixture.evaluated(), project, authorDirectory, scratch,
				Optional.empty());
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
