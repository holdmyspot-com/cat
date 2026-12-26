package com.holdmyspot.cat.common.optimizer.execution;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.optimizer.contract.AssertionEvaluatorTierResolution;

import java.util.List;

/**
 * What evaluator selection decided for one evaluated assertion: the certified evaluator of each requested harness with
 * the assertion text that it reads, and the tuned-assertion cache to store.
 *
 * @param trials    the assertion tuning trials that remain, each with its final expected verdict
 * @param harnesses the selection of each requested harness, in the order that the harnesses were given
 * @param cache     the assertion's tuned-assertion cache after the selection: the trials, and the entries that remain
 */
public record EvaluatorSelectionResult(List<EvaluatorTrial> trials, List<HarnessSelection> harnesses,
	TunedAssertionCache cache)
{
	/**
	 * What evaluator selection decided for one harness.
	 *
	 * @param harness       the harness's name
	 * @param evaluator     the assertion evaluator tier whose verdicts agree with every expected verdict, or the
	 *                      xhigh-tier evaluator when no earlier tier does
	 * @param reason        {@value EvaluatorSelection#NO_CHEAPER_TIER_PASSED} when {@code evaluator} is the xhigh-tier
	 *                      evaluator because no earlier tier agreed with every assertion tuning trial,
	 *                      {@value EvaluatorSelection#ASSERTION_CERTIFICATION_FAILED} when it is because no earlier tier
	 *                      passed validation, {@value EvaluatorSelection#TRIALS_IGNORE_WORDING} when it is because the
	 *                      wording sensitivity check failed on a set of evaluator trials of a tier's entry that could
	 *                      get no other replacement set, {@value EvaluatorSelection#TOO_MANY_FAULTY_TRIALS} when it is
	 *                      because the last validation attempt ended at the cap on faulty evaluator-trials, otherwise
	 *                      {@code null}
	 * @param disagreements the trials on which the harness's last evaluated tier still disagreed, with that tier's
	 *                      verdicts alone, empty when the tier agreed
	 * @param assertionText the text that {@code evaluator} reads: the text of the cache entry for a certified evaluator's
	 *                      pair, or the text that the user wrote when {@code evaluator} is the xhigh-tier evaluator
	 * @param trials        the assertion tuning trials as the harness's last tier left them, each with its final
	 *                      expected verdict, including each mismatched trial of assertion certification that joined them
	 * @param rewrites      each rewrite of the text that the harness's tiers made, in order
	 * @param changes       each settlement that the contract author made for the harness, in order
	 * @param validation    the harness's validation on trials of assertion certification
	 * @param cacheUses     the cache entry of each tier that the harness tried, in order
	 */
	public record HarnessSelection(String harness, AssertionEvaluatorTierResolution evaluator, String reason,
		List<TuningRecord> disagreements, String assertionText, List<EvaluatorTrial> trials, List<Rewrite> rewrites,
		List<Change> changes, Validation validation, List<CacheUse> cacheUses)
	{
		/**
		 * Creates a harness's selection.
		 *
		 * @param harness       the harness's name
		 * @param evaluator     the certified evaluator
		 * @param reason        the reason for the xhigh-tier evaluator, or {@code null}
		 * @param disagreements the remaining disagreements
		 * @param assertionText the text that the evaluator reads
		 * @param trials        the assertion tuning trials
		 * @param rewrites      the rewrites
		 * @param changes       the settlements
		 * @param validation    the validation
		 * @param cacheUses     the cache entry of each tier that the harness tried
		 * @throws NullPointerException     if an argument other than {@code reason} is null
		 * @throws IllegalArgumentException if a text is blank
		 */
		public HarnessSelection
		{
			requireThat(harness, "harness").isNotBlank();
			requireThat(evaluator, "evaluator").isNotNull();
			if (reason != null)
				requireThat(reason, "reason").isNotBlank();
			requireThat(disagreements, "disagreements").isNotNull();
			requireThat(assertionText, "assertionText").isNotBlank();
			requireThat(trials, "trials").isNotNull();
			requireThat(rewrites, "rewrites").isNotNull();
			requireThat(changes, "changes").isNotNull();
			requireThat(validation, "validation").isNotNull();
			requireThat(cacheUses, "cacheUses").isNotNull();
			disagreements = List.copyOf(disagreements);
			trials = List.copyOf(trials);
			rewrites = List.copyOf(rewrites);
			changes = List.copyOf(changes);
			cacheUses = List.copyOf(cacheUses);
		}
	}

	/**
	 * The cache entry that a harness used for a tier that it tried.
	 *
	 * @param tier                    the tier whose pair the entry is for
	 * @param reused                  {@code true} if the entry already existed and the harness reused it,
	 *                                {@code false} if the harness tuned it
	 * @param firstRoundDisagreements how many assertion tuning trials the pair disagreed with in the first round of the
	 *                                entry's tuning, which decides nothing
	 * @param check                   the wording sensitivity check result of the entry
	 */
	public record CacheUse(AssertionEvaluatorTierResolution tier, boolean reused, int firstRoundDisagreements,
		WordingSensitivityCheckResult check)
	{
		/**
		 * Creates a use.
		 *
		 * @param tier                    the tier
		 * @param reused                  whether the entry was reused
		 * @param firstRoundDisagreements the number of disagreements in the first round
		 * @param check                   the wording sensitivity check result
		 * @throws NullPointerException     if {@code tier} or {@code check} are null
		 * @throws IllegalArgumentException if {@code firstRoundDisagreements} is negative
		 */
		public CacheUse
		{
			requireThat(tier, "tier").isNotNull();
			requireThat(firstRoundDisagreements, "firstRoundDisagreements").isNotNegative();
			requireThat(check, "check").isNotNull();
		}
	}

	/**
	 * What validation on trials of assertion certification decided for one harness.
	 *
	 * @param attempts   each validation attempt, in order, at each tier that reached validation
	 * @param trialCount N: how many trials of assertion certification the certified evaluator's verdicts matched, 59
	 *                   when a tier passed, otherwise 0
	 * @param weakerCheck {@code true} if a mismatch was cross-checked by two sessions of one harness's xhigh-tier
	 *                   evaluator because only one harness was requested
	 */
	public record Validation(List<Attempt> attempts, int trialCount, boolean weakerCheck)
	{
		/**
		 * Creates a validation.
		 *
		 * @param attempts    the attempts
		 * @param trialCount  N
		 * @param weakerCheck whether the weaker cross-check ran
		 * @throws NullPointerException     if {@code attempts} is null
		 * @throws IllegalArgumentException if {@code trialCount} is negative
		 */
		public Validation
		{
			requireThat(attempts, "attempts").isNotNull();
			requireThat(trialCount, "trialCount").isNotNegative();
			attempts = List.copyOf(attempts);
		}
	}

	/**
	 * One validation attempt of a tier.
	 *
	 * @param tier       the tier that the attempt evaluated
	 * @param trials     the trials of assertion certification that the tier evaluated and that were not faulty: the 59 of
	 *                   a passing attempt
	 * @param mismatches each trial on which the tier's verdict differed from the expected verdict, in order
	 * @param wordingSensitivityCheck what the wording sensitivity check decided for the attempt's 59 trials of assertion
	 *   certification:
	 *                   {@code FAILED} when a set failed before the tier evaluated it and the entry could get no
	 *                   other replacement set, so that the attempt holds no trial, or when a set failed again after the
	 *                   replacement of a faulty trial changed it, and either the entry could get no other replacement
	 *                   set or the set held a mismatch that was not faulty
	 * @param reason     {@value EvaluatorSelection#TOO_MANY_FAULTY_TRIALS} when a faulty evaluator-trial followed the
	 *                   {@value EvaluatorSelection#MAXIMUM_FAULTY_TRIALS} trials of the attempt that were faulty and
	 *                   replaced, which failed the attempt, otherwise {@code null}
	 */
	public record Attempt(AssertionEvaluatorTierResolution tier, List<EvaluatorTrial> trials, List<Mismatch> mismatches,
		WordingSensitivityCheckResult wordingSensitivityCheck, String reason)
	{
		/**
		 * Creates an attempt.
		 *
		 * @param tier         the tier
		 * @param trials       the trials that were not faulty
		 * @param mismatches   the mismatches
		 * @param wordingSensitivityCheck the result of the wording sensitivity check on the attempt's trials
		 * @param reason       the reason that the attempt failed when it is a cap, otherwise {@code null}
		 * @throws NullPointerException     if an argument other than {@code reason} is null
		 * @throws IllegalArgumentException if {@code reason} is blank
		 */
		public Attempt
		{
			requireThat(tier, "tier").isNotNull();
			requireThat(trials, "trials").isNotNull();
			requireThat(mismatches, "mismatches").isNotNull();
			requireThat(wordingSensitivityCheck, "wordingSensitivityCheck").isNotNull();
			if (reason != null)
				requireThat(reason, "reason").isNotBlank();
			trials = List.copyOf(trials);
			mismatches = List.copyOf(mismatches);
		}

		/**
		 * Indicates whether the attempt passed.
		 *
		 * @return {@code true} if the wording sensitivity check did not fail and every mismatch was faulty
		 */
		public boolean passed()
		{
			return wordingSensitivityCheck != WordingSensitivityCheckResult.FAILED &&
				mismatches.stream().allMatch(Mismatch::faulty);
		}
	}

	/**
	 * a trial of assertion certification on which a tier's verdict differed from the expected verdict.
	 *
	 * @param trial      the trial, with the expected verdict that the author built it for
	 * @param verdict    the tier's verdict
	 * @param crossCheck the verdicts of the two xhigh-tier evaluators that decided whether the expected verdict was wrong
	 * @param faulty     {@code true} if both xhigh-tier evaluators sided with the tier, so that the trial was faulty
	 * @param replacement the trial that a session which saw no verdict wrote in place of a faulty trial, otherwise
	 *                   {@code null}
	 */
	public record Mismatch(EvaluatorTrial trial, AssertionVerdict verdict, List<AssertionVerdict> crossCheck,
		boolean faulty, EvaluatorTrial replacement)
	{
		/**
		 * Creates a mismatch.
		 *
		 * @param trial       the trial
		 * @param verdict     the tier's verdict
		 * @param crossCheck  the two cross-check verdicts
		 * @param faulty      whether the trial was faulty
		 * @param replacement the replacement of a faulty trial, otherwise {@code null}
		 * @throws NullPointerException     if an argument other than {@code replacement} is null
		 * @throws IllegalArgumentException if {@code crossCheck} does not hold two verdicts, or a replacement is given
		 *                                  exactly when the trial is not faulty
		 */
		public Mismatch
		{
			requireThat(trial, "trial").isNotNull();
			requireThat(verdict, "verdict").isNotNull();
			requireThat(crossCheck, "crossCheck").size().isEqualTo(2);
			if (faulty != (replacement != null))
				throw new IllegalArgumentException("A faulty trial has a replacement and no other trial does. faulty: " +
					faulty + ", replacement: " + replacement);
			crossCheck = List.copyOf(crossCheck);
		}
	}

	/**
	 * A rewrite of the assertion's text.
	 *
	 * @param tier                 the assertion evaluator agent whose disagreements the rewrite settled
	 * @param before               the text before
	 * @param after                the text after
	 * @param measurableConditions the measurable conditions that the new text puts in place of degree words
	 */
	public record Rewrite(String tier, String before, String after,
		List<AssertionRewrite.MeasurableCondition> measurableConditions)
	{
		/**
		 * Creates a rewrite.
		 *
		 * @param tier                 the assertion evaluator agent whose disagreements the rewrite settled
		 * @param before               the text before
		 * @param after                the text after
		 * @param measurableConditions the measurable conditions
		 * @throws NullPointerException     if an argument is null
		 * @throws IllegalArgumentException if a text is blank
		 */
		public Rewrite
		{
			requireThat(tier, "tier").isNotBlank();
			requireThat(before, "before").isNotBlank();
			requireThat(after, "after").isNotBlank();
			requireThat(measurableConditions, "measurableConditions").isNotNull();
			measurableConditions = List.copyOf(measurableConditions);
		}
	}

	/**
	 * A settlement that the contract author made, with the tier whose disagreement it settled.
	 *
	 * @param tier       the assertion evaluator agent whose disagreement the settlement settled
	 * @param settlement the settlement, with its reason
	 */
	public record Change(String tier, AssertionRewrite.Settlement settlement)
	{
		/**
		 * Creates a change.
		 *
		 * @param tier       the assertion evaluator agent
		 * @param settlement the settlement
		 * @throws NullPointerException     if an argument is null
		 * @throws IllegalArgumentException if {@code tier} is blank
		 */
		public Change
		{
			requireThat(tier, "tier").isNotBlank();
			requireThat(settlement, "settlement").isNotNull();
		}
	}

	/**
	 * Creates a result.
	 *
	 * @param trials    the remaining assertion tuning trials
	 * @param harnesses the selection of each harness
	 * @param cache     the tuned-assertion cache to store
	 * @throws NullPointerException     if an argument is null
	 * @throws IllegalArgumentException if {@code harnesses} is empty
	 */
	public EvaluatorSelectionResult
	{
		requireThat(trials, "trials").isNotNull();
		requireThat(harnesses, "harnesses").isNotEmpty();
		requireThat(cache, "cache").isNotNull();
		trials = List.copyOf(trials);
		harnesses = List.copyOf(harnesses);
	}
}
