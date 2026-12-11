package com.holdmyspot.cat.common.optimizer.contract;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import java.util.List;

/**
 * What evaluator selection did before it certified a tier, as the contract records it in the tier's evaluator setting.
 * <p>
 * <b>Thread Safety:</b> This class is immutable and thread-safe.
 *
 * @param rewrites       how many times the contract author rewrote the assertion's text for the harness
 * @param attempts       how many validation attempts the harness's tiers made
 * @param trialCount     N: how many trials of assertion certification the certified evaluator's verdicts matched
 * @param weakerCheck    {@code true} if two sessions of one harness's xhigh-tier evaluator, and not the xhigh-tier
 *                       evaluators of two harnesses, cross-checked the mismatches
 * @param replacedTrials the trials of assertion certification that were faulty, each with the trial that took its place
 */
public record SelectionEvidence(int rewrites, int attempts, int trialCount, boolean weakerCheck,
	List<ReplacedTrial> replacedTrials)
{
	/**
	 * a trial of assertion certification that was faulty and the trial that took its place.
	 *
	 * @param faultyId      the identifier of the faulty trial
	 * @param replacementId the identifier of its replacement
	 */
	public record ReplacedTrial(String faultyId, String replacementId)
	{
		/**
		 * Creates a pair.
		 *
		 * @param faultyId      the identifier of the faulty trial
		 * @param replacementId the identifier of its replacement
		 * @throws NullPointerException     if an argument is null
		 * @throws IllegalArgumentException if an argument is blank
		 */
		public ReplacedTrial
		{
			requireThat(faultyId, "faultyId").isNotBlank();
			requireThat(replacementId, "replacementId").isNotBlank();
		}
	}

	/**
	 * Creates the evidence.
	 *
	 * @param rewrites       how many times the text was rewritten
	 * @param attempts       how many validation attempts were made
	 * @param trialCount     N
	 * @param weakerCheck    whether the weaker cross-check ran
	 * @param replacedTrials the faulty trials with their replacements
	 * @throws NullPointerException     if {@code replacedTrials} is null
	 * @throws IllegalArgumentException if {@code rewrites}, {@code attempts} or {@code trialCount} is negative
	 */
	public SelectionEvidence
	{
		requireThat(rewrites, "rewrites").isNotNegative();
		requireThat(attempts, "attempts").isNotNegative();
		requireThat(trialCount, "trialCount").isNotNegative();
		requireThat(replacedTrials, "replacedTrials").isNotNull();
		replacedTrials = List.copyOf(replacedTrials);
	}
}
