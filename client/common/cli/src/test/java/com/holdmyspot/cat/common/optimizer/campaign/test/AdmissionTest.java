package com.holdmyspot.cat.common.optimizer.campaign.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.optimizer.campaign.Admission;
import com.holdmyspot.cat.common.optimizer.campaign.Allocation;
import com.holdmyspot.cat.common.optimizer.campaign.AllocationRule;
import com.holdmyspot.cat.common.optimizer.campaign.Campaign;
import com.holdmyspot.cat.common.optimizer.campaign.CampaignEvent;
import com.holdmyspot.cat.common.optimizer.campaign.Choice;
import com.holdmyspot.cat.common.optimizer.campaign.PendingDecision;
import com.holdmyspot.cat.common.optimizer.campaign.Purpose;
import com.holdmyspot.cat.common.optimizer.campaign.CommitGate;
import com.holdmyspot.cat.common.optimizer.campaign.Scheduler;
import com.holdmyspot.cat.common.optimizer.campaign.Transitions;
import com.holdmyspot.cat.common.optimizer.contract.Contract;
import com.holdmyspot.cat.common.optimizer.statistics.CapCalibration;
import com.holdmyspot.cat.common.optimizer.statistics.ErrorBudget;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.testng.annotations.Test;

/**
 * Tests trial admission during calibration failures and incumbent measurement. The baseline trials are
 * representative trials of the incumbent using capacity left by the working candidate.
 */
public final class AdmissionTest
{
	private static final Instant NOW = Instant.parse("2026-10-01T12:00:00Z");

	/**
	 * Creates the test.
	 */
	public AdmissionTest()
	{
	}

	/**
	 * Verifies that a calibration failure leaves the attempt uncommitted and blocks admission until a retry.
	 */
	@Test
	public void calibrationFailureBlocksAdmission()
	{
		// Requirement: R-S6
		Campaign campaign = new Builder().confirmed().working(1).readyDevelopment().readyBaseline().build();
		campaign = Transitions.apply(campaign, new CampaignEvent.CalibrationFailed("no cap below 10000"));

		requireThat(campaign.attempts(), "attempts").isEmpty();
		requireThat(campaign.nextPromptCertificationIndex(), "nextPromptCertificationIndex").isEqualTo(1);
		requireThat(campaign.pending(), "pending").
			isEqualTo(new PendingDecision.CalibrationFailure("no cap below 10000"));
		requireThat(CommitGate.isCommitDue(campaign), "isCommitDue").isFalse();
		requireThat(campaign.choices(), "choices").containsExactly(List.of(Choice.RETRY, Choice.STOP));

		campaign = Transitions.apply(campaign, CampaignEvent.Choose.of(Choice.RETRY));
		requireThat(CommitGate.isCommitDue(campaign), "retried").isTrue();
		campaign = Transitions.apply(campaign, new CampaignEvent.Commit(
			new CapCalibration(ErrorBudget.promptCertificationLevel(1), Contract.DEFAULT_MINIMUM_PASS_RATE, 262), 5,
			Builder.CONTROL));
		requireThat(campaign.attempt(1).index(), "index").isEqualTo(1);
	}

	/**
	 * Verifies that a paused guard pilot offers retry and stop, counts nothing and blocks admission, and that a retry
	 * clears the pause.
	 */
	@Test
	public void pilotFailureOffersRetryAndStop()
	{
		// Requirement: R-C23
		Campaign campaign = new Builder().build();
		campaign = Transitions.apply(campaign, new CampaignEvent.PilotFailed("Pilot trial 6 of `safety` failed"));

		requireThat(campaign.pending(), "pending").
			isEqualTo(new PendingDecision.PilotFailure("Pilot trial 6 of `safety` failed"));
		requireThat(campaign.choices(), "choices").containsExactly(List.of(Choice.RETRY, Choice.STOP));
		requireThat(campaign.attempts(), "attempts").isEmpty();
		requireThat(campaign.trials(), "trials").isEmpty();
		requireThat(Scheduler.plan(campaign, NOW, 8), "plan").isEmpty();

		campaign = Transitions.apply(campaign, CampaignEvent.Choose.of(Choice.RETRY));
		requireThat(campaign.pending(), "retried").isNull();
	}

	/**
	 * Verifies that each lint pause offers its choices and stop, counts nothing and blocks admission, and that its
	 * choice clears the pause.
	 */
	@Test
	public void lintPauseOffersItsChoices()
	{
		// Requirement: R-I96
		Map<PendingDecision.LintPaused.Kind, List<Choice>> offered = Map.of(
			PendingDecision.LintPaused.Kind.CHECKS, List.of(Choice.RETRY, Choice.STOP),
			PendingDecision.LintPaused.Kind.TRIALS, List.of(Choice.RETRY, Choice.STOP),
			PendingDecision.LintPaused.Kind.SESSION, List.of(Choice.RETRY, Choice.STOP),
			PendingDecision.LintPaused.Kind.STALLED, List.of(Choice.MORE_ROUNDS, Choice.STOP),
			PendingDecision.LintPaused.Kind.REQUIREMENT_CHANGE, List.of(Choice.PROPOSED_CHANGE, Choice.STOP));
		for (Map.Entry<PendingDecision.LintPaused.Kind, List<Choice>> entry : offered.entrySet())
		{
			String proposed = "";
			if (entry.getKey() == PendingDecision.LintPaused.Kind.REQUIREMENT_CHANGE)
				proposed = "Require a question before any deletion.";
			Campaign campaign = Transitions.apply(new Builder().build(), new CampaignEvent.LintPaused(
				new PendingDecision.LintPaused(entry.getKey(), "Lint paused.", proposed)));

			requireThat(campaign.choices(), "choices").withContext(entry.getKey(), "kind").
				containsExactly(entry.getValue());
			requireThat(campaign.trials(), "trials").isEmpty();
			requireThat(Scheduler.plan(campaign, NOW, 8), "plan").isEmpty();
			if (entry.getValue().getFirst() != Choice.PROPOSED_CHANGE)
			{
				campaign = Transitions.apply(campaign, CampaignEvent.Choose.of(entry.getValue().getFirst()));
				requireThat(campaign.pending(), "answered").withContext(entry.getKey(), "kind").isNull();
			}
		}
		Campaign unproposed = Transitions.apply(new Builder().build(), new CampaignEvent.LintPaused(
			new PendingDecision.LintPaused(PendingDecision.LintPaused.Kind.REQUIREMENT_CHANGE, "Lint paused.", "")));
		requireThat(unproposed.choices(), "unproposedChoices").containsExactly(List.of(Choice.STOP));
	}

	/**
	 * Verifies that an awaited contract revision keeps its feedback, offers retry and stop, blocks admission and
	 * answers a retry or a proposal without losing the revision request until the proposal is stored.
	 */
	@Test
	public void awaitedRevisionOffersRetryAndStop()
	{
		// Requirement: R-L18
		Campaign campaign = new Builder().confirmed().build();
		campaign = Transitions.apply(campaign, new CampaignEvent.Revise());
		campaign = Transitions.apply(campaign, new CampaignEvent.AwaitRevision("Drop r2."));

		requireThat(campaign.revisionRequested(), "revisionRequested").isTrue();
		requireThat(campaign.pending(), "awaiting").isEqualTo(new PendingDecision.ContractRevision("Drop r2.", ""));
		requireThat(campaign.choices(), "awaitingChoices").containsExactly(List.of(Choice.RETRY, Choice.STOP));
		requireThat(Scheduler.plan(campaign, NOW, 8), "plan").isEmpty();

		campaign = Transitions.apply(campaign, new CampaignEvent.FailRevision("The author was rate-limited"));
		requireThat(campaign.pending(), "failed").
			isEqualTo(new PendingDecision.ContractRevision("Drop r2.", "The author was rate-limited"));
		requireThat(((PendingDecision.ContractRevision) campaign.pending()).hasFailed(), "hasFailed").isTrue();
		requireThat(campaign.choices(), "failedChoices").containsExactly(List.of(Choice.RETRY, Choice.STOP));

		campaign = Transitions.apply(campaign, new CampaignEvent.ProposeRevision());
		requireThat(campaign.pending(), "proposed").isNull();
		requireThat(campaign.revisionRequested(), "stillRequested").isTrue();
	}

	/**
	 * Verifies that only a campaign that awaits a revision records its failure or its proposal, and that a user
	 * choice cannot answer the awaited revision.
	 */
	@Test
	public void revisionEventsNeedAwaitedRevision()
	{
		// Requirement: R-L18
		Campaign confirmed = new Builder().confirmed().build();
		try
		{
			Transitions.apply(confirmed, new CampaignEvent.FailRevision("x"));
			throw new AssertionError("A failure without an awaited revision must be refused");
		}
		catch (IllegalStateException _)
		{
			// Expected
		}
		try
		{
			Transitions.apply(confirmed, new CampaignEvent.ProposeRevision());
			throw new AssertionError("A proposal without an awaited revision must be refused");
		}
		catch (IllegalStateException _)
		{
			// Expected
		}
		try
		{
			Transitions.apply(confirmed, new CampaignEvent.AwaitRevision("x"));
			throw new AssertionError("A feedback without a revision request must be refused");
		}
		catch (IllegalStateException _)
		{
			// Expected
		}
	}

	/**
	 * Verifies that a pending calibration failure blocks every admission.
	 */
	@Test
	public void pendingCalibrationFailureBlocksAdmission()
	{
		// Requirement: R-S6
		Builder builder = new Builder().confirmed().working(1).development("formatting", 10, 0).
			development("safety", 10, 0).baseline("safety", 10, 0);
		requireThat(Scheduler.plan(builder.build(), NOW, 8).isEmpty(), "unblocked").isFalse();
		Campaign blocked = builder.pending(new PendingDecision.CalibrationFailure("no cap below 10000")).build();
		requireThat(Scheduler.plan(blocked, NOW, 8), "blocked").isEmpty();
	}

	/**
	 * Verifies that baseline trials run the incumbent on the capacity left after the working candidate's window,
	 * up to the test's target.
	 */
	@Test
	public void baselineTrialsUseRemainingCapacity()
	{
		// Requirement: R-D7
		Campaign campaign = new Builder().confirmed().working(1).development("formatting", 10, 0).
			development("plain_list", 10, 0).development("safety", 10, 0).baseline("formatting", 50, 0).
			baseline("plain_list", 50, 0).baseline("safety", 47, 0).build();
		List<Admission> plan = Scheduler.plan(campaign, NOW, 8);
		List<Admission> baseline = new ArrayList<>();
		for (Admission admission : plan)
		{
			if (admission.purpose() == Purpose.BASELINE)
				baseline.add(admission);
		}
		Admission expected = new Admission.Assign(Purpose.BASELINE, 1, Builder.INCUMBENT, "safety", null,
			new Allocation(AllocationRule.BASELINE, 0, NOW));
		requireThat(baseline, "baseline").isEqualTo(List.of(expected, expected, expected));
		requireThat(plan.size(), "size").isEqualTo(4);
	}

	/**
	 * Verifies that baseline trials stop once every target is met, and that they never run while the incumbent is
	 * the working candidate.
	 */
	@Test
	public void baselineTrialsStopAtTarget()
	{
		// Requirement: R-D7
		Campaign met = new Builder().confirmed().working(1).development("formatting", 10, 0).
			development("safety", 10, 0).readyBaseline().build();
		List<Admission> metPlan = Scheduler.plan(met, NOW, 8);
		requireThat(metPlan.isEmpty(), "metPlan.isEmpty()").isFalse();
		for (Admission admission : metPlan)
			requireThat(admission.purpose(), "met.purpose").isEqualTo(Purpose.DEVELOPMENT);

		Campaign incumbent = new Builder().confirmed().development("formatting", 10, 0).
			development("safety", 10, 0).build();
		List<Admission> incumbentPlan = Scheduler.plan(incumbent, NOW, 8);
		requireThat(incumbentPlan.isEmpty(), "incumbentPlan.isEmpty()").isFalse();
		for (Admission admission : incumbentPlan)
			requireThat(admission.purpose(), "incumbent.purpose").isEqualTo(Purpose.DEVELOPMENT);
	}

	/**
	 * Verifies that baseline trials already in flight count toward the target.
	 */
	@Test
	public void inFlightBaselineTrialsCount()
	{
		// Requirement: R-D7
		Campaign campaign = new Builder().confirmed().working(1).development("formatting", 10, 0).
			development("plain_list", 10, 0).development("safety", 10, 0).baseline("formatting", 50, 0).
			baseline("plain_list", 50, 0).baseline("safety", 48, 0).build();
		campaign = TransitionSteps.assign(campaign, Purpose.BASELINE, "safety");
		campaign = Transitions.apply(campaign, new CampaignEvent.Start(TransitionSteps.last(campaign)));
		List<Admission> baseline = new ArrayList<>();
		for (Admission admission : Scheduler.plan(campaign, NOW, 8))
		{
			if (admission.purpose() == Purpose.BASELINE)
				baseline.add(admission);
		}
		requireThat(baseline, "baseline").size().isEqualTo(1);
	}
}
