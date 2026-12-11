package com.holdmyspot.cat.common.optimizer.proposal;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.optimizer.campaign.Verdict;
import com.holdmyspot.cat.common.optimizer.contract.AssertionEvaluatorTierResolution;
import com.holdmyspot.cat.common.optimizer.execution.WordingSensitivityCheckResult;
import com.holdmyspot.cat.common.optimizer.execution.AssertionVerdict;
import com.holdmyspot.cat.common.optimizer.execution.EvaluatorSelection;
import com.holdmyspot.cat.common.optimizer.execution.EvaluatorSelectionResult;
import com.holdmyspot.cat.common.optimizer.execution.EvaluatorTrial;

import java.util.ArrayList;
import java.util.List;

/**
 * What validation on trials of assertion certification decided for one harness, kept with the harness's recorded
 * selection: N, whether the weaker cross-check ran, and each attempt with its mismatches, the faulty trials and their
 * replacements.
 * <p>
 * <b>Thread Safety:</b> This class is immutable and thread-safe.
 *
 * @param trialCount  N: how many trials of assertion certification the certified evaluator's verdicts matched, 59
 *   when a tier passed, otherwise 0
 * @param weakerCheck {@code true} if two sessions of one harness's xhigh-tier evaluator cross-checked the mismatches
 * @param attempts    each validation attempt, in order
 */
public record RecordedValidation(int trialCount, boolean weakerCheck, List<Attempt> attempts)
{
	/**
	 * The validation of a harness whose tiers reached none.
	 */
	public static final RecordedValidation NONE = new RecordedValidation(0, false, List.of());

	/**
	 * One validation attempt.
	 *
	 * @param tier         the tier that the attempt evaluated
	 * @param wordingSensitivityCheck what the wording sensitivity check decided for the attempt's trials
	 * @param trialCount   how many trials the tier evaluated and that were not faulty
	 * @param mismatches   each trial on which the tier's verdict differed from the expected verdict, in order
	 * @param reason       {@value EvaluatorSelection#TOO_MANY_FAULTY_TRIALS} when the attempt ended at the cap on faulty
	 *                     evaluator-trials, otherwise {@code null}
	 */
	public record Attempt(AssertionEvaluatorTierResolution tier, WordingSensitivityCheckResult wordingSensitivityCheck,
		int trialCount, List<Mismatch> mismatches, String reason)
	{
		/**
		 * Creates an attempt.
		 *
		 * @param tier         the tier
		 * @param wordingSensitivityCheck the result of the wording sensitivity check
		 * @param trialCount   how many trials the tier evaluated and that were not faulty
		 * @param mismatches   the mismatches
		 * @param reason       the reason that the attempt ended at a cap, or {@code null}
		 * @throws NullPointerException     if an argument other than {@code reason} is null
		 * @throws IllegalArgumentException if {@code trialCount} is negative or {@code reason} is blank
		 */
		public Attempt
		{
			requireThat(tier, "tier").isNotNull();
			requireThat(wordingSensitivityCheck, "wordingSensitivityCheck").isNotNull();
			requireThat(trialCount, "trialCount").isNotNegative();
			requireThat(mismatches, "mismatches").isNotNull();
			if (reason != null)
				requireThat(reason, "reason").isNotBlank();
			mismatches = List.copyOf(mismatches);
		}
	}

	/**
	 * a trial of assertion certification on which a tier's verdict differed from the expected verdict.
	 *
	 * @param trialId       the trial's identifier
	 * @param trialClass    the trial's class
	 * @param kind          how the trial lies against the assertion's text
	 * @param expected      the verdict that the author built the trial to get
	 * @param verdict       the tier's verdict
	 * @param crossCheck    the verdicts of the two evaluators that cross-checked the mismatch
	 * @param faulty        {@code true} if both evaluators sided with the tier
	 * @param replacementId the identifier of the trial that took the place of a faulty trial, otherwise {@code null}
	 */
	public record Mismatch(String trialId, String trialClass, EvaluatorTrial.Kind kind, Verdict expected, Verdict verdict,
		List<Verdict> crossCheck, boolean faulty, String replacementId)
	{
		/**
		 * Creates a mismatch.
		 *
		 * @param trialId       the trial's identifier
		 * @param trialClass    the trial's class
		 * @param kind          the trial's kind
		 * @param expected      the expected verdict
		 * @param verdict       the tier's verdict
		 * @param crossCheck    the two cross-check verdicts
		 * @param faulty        whether the trial was faulty
		 * @param replacementId the replacement's identifier, or {@code null}
		 * @throws NullPointerException     if an argument other than {@code replacementId} is null
		 * @throws IllegalArgumentException if a text is blank, {@code crossCheck} does not hold two verdicts, or a
		 *                                  replacement is given exactly when the trial is not faulty
		 */
		public Mismatch
		{
			requireThat(trialId, "trialId").isNotBlank();
			requireThat(trialClass, "trialClass").isNotBlank();
			requireThat(kind, "kind").isNotNull();
			requireThat(expected, "expected").isNotNull();
			requireThat(verdict, "verdict").isNotNull();
			requireThat(crossCheck, "crossCheck").size().isEqualTo(2);
			if (replacementId != null)
				requireThat(replacementId, "replacementId").isNotBlank();
			if (faulty != (replacementId != null))
				throw new IllegalArgumentException("A faulty trial has a replacement and no other trial does");
			crossCheck = List.copyOf(crossCheck);
		}
	}

	/**
	 * Creates a validation.
	 *
	 * @param trialCount  N
	 * @param weakerCheck whether the weaker cross-check ran
	 * @param attempts    the attempts
	 * @throws NullPointerException     if {@code attempts} is null
	 * @throws IllegalArgumentException if {@code trialCount} is negative
	 */
	public RecordedValidation
	{
		requireThat(trialCount, "trialCount").isNotNegative();
		requireThat(attempts, "attempts").isNotNull();
		attempts = List.copyOf(attempts);
	}

	/**
	 * Records a harness's validation.
	 *
	 * @param validation what validation decided
	 * @return the record
	 * @throws NullPointerException if {@code validation} is null
	 */
	public static RecordedValidation of(EvaluatorSelectionResult.Validation validation)
	{
		requireThat(validation, "validation").isNotNull();
		List<Attempt> attempts = new ArrayList<>(validation.attempts().size());
		for (EvaluatorSelectionResult.Attempt attempt : validation.attempts())
		{
			List<Mismatch> mismatches = new ArrayList<>(attempt.mismatches().size());
			for (EvaluatorSelectionResult.Mismatch mismatch : attempt.mismatches())
			{
				String replacementId = null;
				if (mismatch.replacement() != null)
					replacementId = mismatch.replacement().id();
				mismatches.add(new Mismatch(mismatch.trial().id(), mismatch.trial().trialClass(),
					mismatch.trial().kind(), mismatch.trial().expectedVerdict(), mismatch.verdict().verdict(),
					mismatch.crossCheck().stream().map(AssertionVerdict::verdict).toList(), mismatch.faulty(),
					replacementId));
			}
			attempts.add(new Attempt(attempt.tier(), attempt.wordingSensitivityCheck(), attempt.trials().size(), mismatches,
				attempt.reason()));
		}
		return new RecordedValidation(validation.trialCount(), validation.weakerCheck(), attempts);
	}
}
