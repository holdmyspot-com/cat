package com.holdmyspot.cat.common.optimizer.campaign.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.optimizer.campaign.Campaign;
import com.holdmyspot.cat.common.optimizer.campaign.Candidate;
import com.holdmyspot.cat.common.optimizer.campaign.Choice;
import com.holdmyspot.cat.common.optimizer.campaign.Lifecycle;
import com.holdmyspot.cat.common.optimizer.campaign.MeasurementCondition;
import com.holdmyspot.cat.common.optimizer.campaign.Outcome;
import com.holdmyspot.cat.common.optimizer.campaign.PendingDecision;
import com.holdmyspot.cat.common.optimizer.campaign.Purpose;
import com.holdmyspot.cat.common.optimizer.campaign.TrialKey;
import com.holdmyspot.cat.common.optimizer.execution.PromptAuthorConflict;
import com.holdmyspot.cat.common.optimizer.inventory.BlockedEdit;
import com.holdmyspot.cat.common.optimizer.inventory.Limit;
import com.holdmyspot.cat.common.optimizer.statistics.DecisionBoundaries;

import java.nio.file.Path;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;
import org.testng.annotations.DataProvider;
import org.testng.annotations.Test;

/**
 * Tests that a campaign lists each answer that applies to its state. A command that applies the user's choice refuses
 * a choice that the campaign does not list, so an answer missing from the list could never be given.
 */
public final class OfferedChoicesTest
{
	/**
	 * Creates the test.
	 */
	public OfferedChoicesTest()
	{
	}

	/**
	 * Returns each answer that applies to a campaign's state, with a campaign in that state.
	 *
	 * @return the name of the campaign's state, the campaign and one choice that applies to it
	 */
	@DataProvider
	public static Object[][] applicableChoices()
	{
		// The answers that an active campaign owes to the decision it waits for, whatever evidence it holds: each
		// decision names the ways out of its own problem, and every decision except a regression trade-off, which
		// the user must settle one way or the other, also lets the user stop.
		Object[][] decisionAnswers = Stream.of(
			rows("measurement changed", waiting(new PendingDecision.MeasurementChanged(Builder.observed("model-b"),
				List.of(MeasurementCondition.MODEL))), Choice.RESTORE, Choice.NEW_IDENTITY, Choice.KEEP_IDENTITY,
				Choice.STOP),
			rows("loader changed", waiting(new PendingDecision.MeasurementChanged(Builder.observed("model-b"),
				List.of(MeasurementCondition.LOADER_CONFIGURATION))), Choice.RESTORE, Choice.NEW_CAMPAIGN, Choice.STOP),
			rows("conflict found", waiting(new PendingDecision.ConflictFound(List.of(conflict()), List.of())),
				Choice.RESOLUTION, Choice.STOP),
			rows("unowned change", waiting(new PendingDecision.UnownedChange("The prompt changed.")), Choice.RESUME,
				Choice.STOP),
			rows("trial failures", waiting(new PendingDecision.TrialFailures(new TrialKey(Purpose.DEVELOPMENT, 1,
				Builder.snapshot("candidate-1"), "formatting", 1))), Choice.RETRY, Choice.STOP),
			rows("calibration failure", waiting(new PendingDecision.CalibrationFailure("No answer.")), Choice.RETRY,
				Choice.STOP),
			rows("pilot failure", waiting(new PendingDecision.PilotFailure("No answer.")), Choice.RETRY, Choice.STOP),
			rows("contract revision", waiting(new PendingDecision.ContractRevision("Keep answers short.",
				"No answer.")), Choice.RETRY, Choice.STOP),
			rows("assertion check failure", waiting(new PendingDecision.AssertionCheckFailure("No answer.", "")),
				Choice.RETRY, Choice.STOP),
			rows("lint checks failed", waiting(lintPaused(PendingDecision.LintPaused.Kind.CHECKS)), Choice.RETRY,
				Choice.STOP),
			rows("lint trials failed", waiting(lintPaused(PendingDecision.LintPaused.Kind.TRIALS)), Choice.RETRY,
				Choice.STOP),
			rows("lint session failed", waiting(lintPaused(PendingDecision.LintPaused.Kind.SESSION)), Choice.RETRY,
				Choice.STOP),
			rows("lint stalled", waiting(lintPaused(PendingDecision.LintPaused.Kind.STALLED)), Choice.MORE_ROUNDS,
				Choice.STOP),
			rows("checkpoint reached", waiting(new PendingDecision.CheckpointReached("safety", 200)),
				Choice.MORE_EVIDENCE, Choice.TARGETED_OPTIMIZATION, Choice.STOP),
			rows("development stalled", waiting(new PendingDecision.DevelopmentStalled(List.of("safety"))),
				Choice.CONTINUE_DEVELOPMENT, Choice.STOP),
			rows("failures not reproduced", waiting(new PendingDecision.FailuresNotReproduced(1)),
				Choice.MORE_ROUNDS, Choice.NEW_ATTEMPT, Choice.STOP),
			rows("improvement proven", waiting(new PendingDecision.ImprovementProven(1)), Choice.KEEP_IMPROVEMENT,
				Choice.OPTIMIZE_FURTHER, Choice.STOP),
			rows("regression trade-off", waiting(new PendingDecision.RegressionTradeOff(1)), Choice.ACCEPT_TRADE_OFF,
				Choice.RETAIN_INCUMBENT),
			rows("blocked edits", waiting(new PendingDecision.BlockedEdits(List.of(blockedEdit()))),
				Choice.USE_EDITABLE_FILES, Choice.STOP),
			rows("prompt certification unavailable", waiting(new PendingDecision.PromptCertificationUnavailable(
				Outcome.UNSUPPORTED_OUTPUT)), Choice.STOP),
			rows("test revision blocked", waiting(new PendingDecision.TestRevisionBlocked("safety",
				PendingDecision.TestRevisionBlocked.Reason.UNPROVABLE, "No trial can show it.", "")), Choice.STOP)).
			flatMap(Arrays::stream).toArray(Object[][]::new);

		// The answers that also need something beyond the decision itself. A campaign can keep an improvement only
		// once an ended attempt proved one, and can accept its working prompt without a prompt certification only
		// once that prompt differs from the incumbent. A blocked decision can adopt a proposed change only when it
		// carries one.
		Object[][] evidenceAnswers = Stream.of(
			rows("checkpoint reached after an improvement", improved().pending(
				new PendingDecision.CheckpointReached("safety", 200)).build(), Choice.KEEP_IMPROVEMENT,
				Choice.ACCEPT_WITHOUT_PROMPT_CERTIFICATION),
			rows("development stalled after an improvement", improved().pending(
				new PendingDecision.DevelopmentStalled(List.of("safety"))).build(), Choice.KEEP_IMPROVEMENT),
			rows("prompt certification unavailable after an improvement", improved().pending(
				new PendingDecision.PromptCertificationUnavailable(Outcome.UNSUPPORTED_OUTPUT)).build(),
				Choice.KEEP_IMPROVEMENT, Choice.ACCEPT_WITHOUT_PROMPT_CERTIFICATION),
			rows("test revision blocked with a proposed change", waiting(new PendingDecision.TestRevisionBlocked(
				"safety", PendingDecision.TestRevisionBlocked.Reason.REQUIREMENT_CHANGE, "The requirement is too wide.",
				"Limit it to refunds.")), Choice.PROPOSED_CHANGE),
			rows("lint needs a requirement change", waiting(new PendingDecision.LintPaused(
				PendingDecision.LintPaused.Kind.REQUIREMENT_CHANGE, "The requirement is too wide.",
				"Limit it to refunds.")), Choice.PROPOSED_CHANGE)).
			flatMap(Arrays::stream).toArray(Object[][]::new);

		// The answers of a campaign that the user stopped, which waits for no decision: it can be resumed, and what
		// it achieved before it stopped can still be kept or accepted.
		Object[][] stoppedAnswers = rows("stopped after an improvement", improved().lifecycle(Lifecycle.CANCELLED).
			build(), Choice.RESUME, Choice.KEEP_IMPROVEMENT, Choice.ACCEPT_WITHOUT_PROMPT_CERTIFICATION);

		return Stream.of(decisionAnswers, evidenceAnswers, stoppedAnswers).flatMap(Arrays::stream).
			toArray(Object[][]::new);
	}

	/**
	 * Returns one data-provider row per choice.
	 *
	 * @param state    the name of the campaign's state
	 * @param campaign a campaign in that state
	 * @param choices  the choices that apply to the state
	 * @return the rows
	 */
	private static Object[][] rows(String state, Campaign campaign, Choice... choices)
	{
		return Arrays.stream(choices).map(choice -> new Object[]{state, campaign, choice}).toArray(Object[][]::new);
	}

	/**
	 * Returns a confirmed campaign that waits for a decision, whose working prompt is still the incumbent and which
	 * has no prompt certification attempt.
	 *
	 * @param decision the decision
	 * @return the campaign
	 */
	private static Campaign waiting(PendingDecision decision)
	{
		return new Builder().confirmed().pending(decision).build();
	}

	/**
	 * Returns a conflict between two requirements that a prompt author found, with two ways to resolve it.
	 *
	 * @return the conflict
	 */
	private static PromptAuthorConflict conflict()
	{
		return new PromptAuthorConflict(List.of("f1"), List.of("r1", "r2"),
			List.of(new PromptAuthorConflict.Quotation(Path.of("rules.md"), "Be brief.")),
			List.of("Exempt explanations.", "Drop brevity."), 1, "Keeps brevity elsewhere.");
	}

	/**
	 * Returns the decision of an initial lint that paused without a proposed change.
	 *
	 * @param kind why the lint paused
	 * @return the decision
	 */
	private static PendingDecision lintPaused(PendingDecision.LintPaused.Kind kind)
	{
		return new PendingDecision.LintPaused(kind, "The lint paused.", "");
	}

	/**
	 * Returns a warning about an edit that a requirement needs in a file outside the files that the campaign may
	 * change.
	 *
	 * @return the warning
	 */
	private static BlockedEdit blockedEdit()
	{
		return new BlockedEdit("r1", Path.of("linked.md"), Path.of("/external/linked.md").toAbsolutePath(),
			Limit.EXTERNAL_TARGET_READ_ONLY, List.of(BlockedEdit.Choice.USE_EDITABLE_FILES,
				BlockedEdit.Choice.STOP_CAMPAIGN, BlockedEdit.Choice.REVISE_CAMPAIGN));
	}

	/**
	 * Returns a builder of a confirmed campaign whose working prompt differs from the incumbent and whose ended prompt
	 * certification attempt proved the {@code formatting} cell better: with no failures, a cell is certified from 100
	 * passes on, and {@code formatting} is proven better from 60 passes on.
	 *
	 * @return the builder
	 */
	private static Builder improved()
	{
		DecisionBoundaries boundaries = Boundaries.decision(Boundaries.STANDARD_CAP, 100, 50, 6,
			List.of(Boundaries.comparison(Boundaries.STANDARD_CAP, 60, 40, 8),
				Boundaries.comparison(Boundaries.STANDARD_CAP, 1000, 0, Boundaries.STANDARD_CAP + 1),
				Boundaries.comparison(Boundaries.STANDARD_CAP, 150, 40, 8)));
		return new Builder().confirmed().working(2).promptCertificationAttempt(1).
			candidate(new Candidate(1, Builder.snapshot("candidate-1"))).boundaries(boundaries).
			cell("formatting", 60, 0).cell("plain_list", 100, 0).cell("safety", 100, 0).outcome(Outcome.INCONCLUSIVE).
			campaign();
	}

	/**
	 * Verifies that a campaign lists each answer that applies to its state.
	 *
	 * @param state    the name of the campaign's state
	 * @param campaign a campaign in that state
	 * @param choice   a choice that applies to the state
	 */
	@Test(dataProvider = "applicableChoices")
	public void campaignListsApplicableChoice(String state, Campaign campaign, Choice choice)
	{
		requireThat(campaign.choices(), "choices").withContext(state, "state").contains(choice);
	}

	/**
	 * Verifies that every choice is listed by a campaign in at least one state, so that no choice exists that every
	 * campaign would refuse.
	 */
	@Test
	public void everyChoiceIsListedInSomeState()
	{
		Set<Choice> listed = EnumSet.noneOf(Choice.class);
		for (Object[] row : applicableChoices())
		{
			Campaign campaign = (Campaign) row[1];
			listed.addAll(campaign.choices());
		}

		requireThat(listed, "listed").isEqualTo(EnumSet.allOf(Choice.class));
	}
}
