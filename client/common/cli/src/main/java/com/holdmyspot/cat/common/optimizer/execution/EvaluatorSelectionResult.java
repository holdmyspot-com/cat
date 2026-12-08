package com.holdmyspot.cat.common.optimizer.execution;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.optimizer.contract.AssertionEvaluatorTierResolution;

import java.util.List;

/**
 * What evaluator selection decided for one evaluated assertion on its assertion tuning trials: the one text that every
 * requested harness's evaluator reads, and the certified evaluator of each harness.
 *
 * @param assertionText the assertion's text after every rewrite, which every harness's evaluator reads
 * @param trials        the assertion tuning trials that remain, each with its final expected verdict
 * @param rewrites      each rewrite of the text, in order
 * @param changes       each settlement that the contract author made, in order
 * @param harnesses     the selection of each requested harness, in the order that the harnesses were given
 */
public record EvaluatorSelectionResult(String assertionText, List<MadeUpTrial> trials, List<Rewrite> rewrites,
	List<Change> changes, List<HarnessSelection> harnesses)
{
	/**
	 * What evaluator selection decided for one harness.
	 *
	 * @param harness       the harness's name
	 * @param evaluator     the assertion evaluator tier whose verdicts agree with every expected verdict, or the
	 *                      xhigh-tier evaluator when no earlier tier does
	 * @param reason        {@value EvaluatorSelection#REFINEMENT_EXHAUSTED} when {@code evaluator} is the xhigh-tier
	 *                      evaluator because no earlier tier agreed, otherwise {@code null}
	 * @param disagreements the trials on which the harness's last evaluated tier still disagreed, with that tier's
	 *                      verdicts alone, empty when the tier agreed
	 */
	public record HarnessSelection(String harness, AssertionEvaluatorTierResolution evaluator, String reason,
		List<TuningRecord> disagreements)
	{
		/**
		 * Creates a harness's selection.
		 *
		 * @param harness       the harness's name
		 * @param evaluator     the certified evaluator
		 * @param reason        the reason for the xhigh-tier evaluator, or {@code null}
		 * @param disagreements the remaining disagreements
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
			disagreements = List.copyOf(disagreements);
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
	 * @param assertionText the assertion's text after every rewrite
	 * @param trials        the remaining assertion tuning trials
	 * @param rewrites      the rewrites
	 * @param changes       the settlements
	 * @param harnesses     the selection of each harness
	 * @throws NullPointerException     if an argument is null
	 * @throws IllegalArgumentException if the text is blank or {@code harnesses} is empty
	 */
	public EvaluatorSelectionResult
	{
		requireThat(assertionText, "assertionText").isNotBlank();
		requireThat(trials, "trials").isNotNull();
		requireThat(rewrites, "rewrites").isNotNull();
		requireThat(changes, "changes").isNotNull();
		requireThat(harnesses, "harnesses").isNotEmpty();
		trials = List.copyOf(trials);
		rewrites = List.copyOf(rewrites);
		changes = List.copyOf(changes);
		harnesses = List.copyOf(harnesses);
	}
}
