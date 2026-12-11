package com.holdmyspot.cat.common.optimizer.campaign;

import com.holdmyspot.cat.common.optimizer.inventory.BlockedEdit;

import java.util.HashSet;
import java.util.Set;
import java.util.function.UnaryOperator;

/**
 * Applies the choices that a campaign offers while it waits for a decision or is cancelled.
 */
final class UserChoices
{
	/**
	 * Prevents instantiation.
	 */
	private UserChoices()
	{
	}

	/**
	 * Updates the draft to record the offered choice and its resulting campaign state.
	 *
	 * @param draft the mutable campaign state to update
	 * @param campaign the state before the choice
	 * @param choose the event
	 * @throws IllegalArgumentException if the campaign does not offer the choice, or the choice names an attempt,
	 *   review point or target that the state does not offer
	 */
	static void apply(Draft draft, Campaign campaign, CampaignEvent.Choose choose)
	{
		Choice choice = choose.choice();
		if (!campaign.choices().contains(choice))
		{
			throw new IllegalArgumentException("The campaign does not offer " + choice + "; it offers " +
				campaign.choices());
		}
		PendingDecision pending = draft.pending();
		switch (choice)
		{
			case RESTORE -> draft.resolve();
			case NEW_IDENTITY -> newIdentity(draft, (PendingDecision.MeasurementChanged) pending);
			case KEEP_IDENTITY -> keepIdentity(draft, (PendingDecision.MeasurementChanged) pending);
			case NEW_CAMPAIGN -> draft.header = draft.header.withLifecycle(Lifecycle.CLOSED);
			case RESUME ->
			{
				if (draft.header.lifecycle() == Lifecycle.CANCELLED)
					draft.header = draft.header.withLifecycle(Lifecycle.ACTIVE);
				else
					draft.resolve();
			}
			case RETRY -> retry(draft, pending);
			case STOP -> Transitions.cancel(draft);
			case MORE_EVIDENCE -> moreEvidence(draft, (PendingDecision.CheckpointReached) pending,
				choose.reviewPoint());
			case TARGETED_OPTIMIZATION ->
			{
				PendingDecision.CheckpointReached checkpoint = (PendingDecision.CheckpointReached) pending;
				TrialAdoption.startRound(draft, checkpoint.cell());
				draft.resolve();
			}
			case KEEP_IMPROVEMENT -> keepImprovement(draft, campaign, choose.attempt());
			case OPTIMIZE_FURTHER -> draft.resolve();
			case CONTINUE_DEVELOPMENT -> StalledDevelopment.continueDevelopment(draft,
				(PendingDecision.DevelopmentStalled) pending);
			case ACCEPT_TRADE_OFF ->
			{
				PromptCertificationAttempt attempt = draft.attempt(((PendingDecision.RegressionTradeOff) pending).attempt());
				finish(draft, new DeliveryRequest(attempt.candidate(), attempt.index(), Outcome.PROMPT_CERTIFIED));
			}
			case RETAIN_INCUMBENT -> finish(draft, null);
			case ACCEPT_WITHOUT_PROMPT_CERTIFICATION ->
			{
				draft.outcome = Outcome.PROMPT_NOT_CERTIFIED;
				finish(draft, new DeliveryRequest(draft.working, 0, Outcome.PROMPT_NOT_CERTIFIED));
			}
			case USE_EDITABLE_FILES -> useEditableFiles(draft, (PendingDecision.BlockedEdits) pending);
			case RESOLUTION -> throw new IllegalArgumentException("Choose a numbered resolution of the conflict");
			case PROPOSED_CHANGE -> throw new IllegalArgumentException("Revise the contract with the proposed change");
			case MORE_ROUNDS ->
			{
				// Lint's repair loop keeps its own rounds, so answering its pause only resolves it
				if (pending instanceof PendingDecision.LintPaused)
					draft.resolve();
				else
				{
					answerNotReproduced(draft, (PendingDecision.FailuresNotReproduced) pending,
						FailureGroup::moreRounds);
				}
			}
			case NEW_ATTEMPT -> answerNotReproduced(draft, (PendingDecision.FailuresNotReproduced) pending,
				FailureGroup::abandon);
		}
	}

	/**
	 * Replaces recorded measurement conditions with observed values. Ends any running prompt certification attempt and
	 * clears the working candidate's development counts and the incumbent's baseline counts; evidence recorded in
	 * earlier attempts remains there.
	 *
	 * @param draft the state
	 * @param changed the pending decision
	 */
	private static void newIdentity(Draft draft, PendingDecision.MeasurementChanged changed)
	{
		draft.identity = draft.identity.replaceWith(changed.observed());
		draft.endRunningAttempt(Outcome.TESTING_ENVIRONMENT_CHANGED);
		draft.startDevelopment(draft.working);
		draft.stalls.clear();
		draft.startBaseline();
		draft.resolve();
	}

	/**
	 * Records accepted observations without resetting any evidence or prompt certification allowance.
	 *
	 * @param draft the state
	 * @param changed the pending measurement decision
	 */
	private static void keepIdentity(Draft draft, PendingDecision.MeasurementChanged changed)
	{
		draft.identity = draft.identity.acceptChanges(changed.observed());
		draft.runningAttempt().ifPresent(attempt -> draft.replaceAttempt(attempt.withEvidence(
			attempt.identity().acceptChanges(changed.observed()), attempt.counts(), attempt.controlPairings(),
			attempt.incumbentPairings(), attempt.failures(), attempt.formalStream())));
		draft.resolve();
		draft.pendingDecisions.removeIf(decision -> decision instanceof PendingDecision.MeasurementChanged other &&
			draft.identity.differences(other.observed()).isEmpty());
	}

	/**
	 * Answers the pending retry decision. When the decision is a trial failure, the answer resumes the whole
	 * outage: it clears the consecutive infrastructure-failure count of every trial that any pending trial-failure
	 * decision names, and resolves all of those decisions. Other pending decisions remain in their order.
	 *
	 * @param draft the state
	 * @param pending the pending decision
	 */
	private static void retry(Draft draft, PendingDecision pending)
	{
		if (pending instanceof PendingDecision.ContractRevision)
			throw new IllegalArgumentException("Derive the revision again from the saved feedback");
		if (!(pending instanceof PendingDecision.TrialFailures))
		{
			draft.resolve();
			return;
		}
		Set<TrialKey> failing = new HashSet<>();
		for (PendingDecision decision : draft.pendingDecisions)
		{
			if (decision instanceof PendingDecision.TrialFailures(TrialKey key))
				failing.add(key);
		}
		for (int i = 0; i < draft.trials.size(); ++i)
		{
			LogicalTrial trial = draft.trials.get(i);
			if (failing.contains(trial.key()))
			{
				draft.trials.set(i, new LogicalTrial(trial.key(), trial.testCase(), trial.identity(),
					trial.allocation(), trial.state(), trial.verdict(), trial.rationale(), trial.failedAssertions(),
					trial.classification(), 0,
					trial.infrastructureAttempts(), trial.observations(), trial.responses(), trial.files()));
			}
		}
		draft.pendingDecisions.removeIf(decision -> decision instanceof PendingDecision.TrialFailures);
	}

	/**
	 * Continues development of a test to a later review point.
	 *
	 * @param draft the state
	 * @param checkpoint the pending decision
	 * @param reviewPoint the next review point
	 * @throws IllegalArgumentException if {@code reviewPoint} does not exceed the test's outcomes
	 */
	private static void moreEvidence(Draft draft, PendingDecision.CheckpointReached checkpoint,
		int reviewPoint)
	{
		String cell = checkpoint.cell();
		int outcomes = draft.developmentCount(cell).outcomes();
		if (reviewPoint <= outcomes)
		{
			throw new IllegalArgumentException("The next review point of " + cell + " must exceed its " +
				outcomes + " outcomes: " + reviewPoint);
		}
		draft.reviewPoints.put(cell, reviewPoint);
		draft.resolve();
	}

	/**
	 * Requests delivery of the frozen candidate of an offered improvement attempt, without prompt certification.
	 *
	 * @param draft the state
	 * @param campaign the state before the choice
	 * @param index the attempt's prompt certification index
	 * @throws IllegalArgumentException if the attempt is not offered
	 */
	private static void keepImprovement(Draft draft, Campaign campaign, int index)
	{
		boolean offered = false;
		for (ImprovementOffer offer : KeepImprovement.offers(campaign))
		{
			if (offer.attempt() == index)
				offered = true;
		}
		if (!offered)
			throw new IllegalArgumentException("Prompt certification attempt " + index + " is not offered");
		PromptCertificationAttempt attempt = draft.attempt(index);
		draft.outcome = Outcome.IMPROVED_PROMPT_NOT_CERTIFIED;
		finish(draft, new DeliveryRequest(attempt.candidate(), index, Outcome.IMPROVED_PROMPT_NOT_CERTIFIED));
	}

	/**
	 * Marks the campaign finished and records whether a candidate should be delivered. An active campaign's choice
	 * answers its current decision; a cancelled campaign's choice answers none, so its pending decisions stay recorded.
	 *
	 * @param draft the state
	 * @param delivery the candidate to deliver, or {@code null} to keep the incumbent
	 */
	private static void finish(Draft draft, DeliveryRequest delivery)
	{
		if (draft.header.lifecycle() == Lifecycle.ACTIVE)
			draft.resolve();
		draft.header = draft.header.withLifecycle(Lifecycle.FINISHED);
		draft.delivery = delivery;
	}

	/**
	 * Records the warnings of the answered decision as answered, so that the same warnings reported later raise no
	 * decision, and resolves the decision. A warning that is already recorded is not recorded again.
	 *
	 * @param draft the state
	 * @param pending the warning decision that the user answered
	 */
	private static void useEditableFiles(Draft draft, PendingDecision.BlockedEdits pending)
	{
		for (BlockedEdit warning : pending.warnings())
		{
			if (!draft.answeredWarnings.contains(warning))
				draft.answeredWarnings.add(warning);
		}
		draft.resolve();
	}

	/**
	 * Applies the user's answer to each failure group of an attempt that did not reproduce, and resolves the decision.
	 * More rounds resume the groups' reproduction; a new attempt leaves them unreproduced, so development resumes
	 * with the unchanged candidate and the commit gate decides when the next attempt starts.
	 *
	 * @param draft the state
	 * @param pending the decision
	 * @param answer the answer's effect on each group that did not reproduce
	 */
	private static void answerNotReproduced(Draft draft, PendingDecision.FailuresNotReproduced pending,
		UnaryOperator<FailureGroup> answer)
	{
		PromptCertificationAttempt attempt = draft.attempt(pending.attempt());
		for (int number = 1; number <= attempt.groups().size(); ++number)
		{
			FailureGroup group = attempt.group(number);
			if (group.status() == FailureGroup.Status.NOT_REPRODUCED)
				attempt = attempt.withGroup(number, answer.apply(group));
		}
		draft.replaceAttempt(attempt);
		draft.resolve();
	}
}
