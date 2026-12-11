package com.holdmyspot.cat.common.optimizer.campaign;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.optimizer.statistics.ErrorBudget;
import com.holdmyspot.cat.common.optimizer.statistics.PairedComparison;
import com.holdmyspot.cat.common.optimizer.statistics.SignificanceLevel;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

/**
 * The parameters of a prompt certification's claim: each prompt certified cell's pass probability exceeds
 * {@code minimumPassRate}, comparisons are implied when that rate is at least one minus {@code controlMargin}, and
 * the error probability is at most the prompt certification level {@code α_i}.
 * <p>
 * A prompt certification proves its claim and every weaker one. A claim implies another when its minimum pass rate is
 * at least the other's, its prompt certification level is at most the other's, and either its comparison margin is at
 * most the other's or its pass rate implies the other's comparisons.
 * <p>
 * <b>Thread Safety:</b> This class is thread-safe.
 *
 * @param minimumPassRate the pass probability that each prompt certified cell exceeds
 * @param controlMargin the maximum deficit from 1 at which comparisons are implied
 * @param level the prompt certification level {@code α_i} of the attempt
 */
public record PromptCertificationParameters(BigDecimal minimumPassRate, BigDecimal controlMargin,
	SignificanceLevel level)
{
	/**
	 * Creates the parameters.
	 *
	 * @param minimumPassRate the pass probability that each prompt certified cell exceeds
	 * @param controlMargin the maximum deficit from 1 at which comparisons are implied
	 * @param level the prompt certification level {@code α_i} of the attempt
	 * @throws NullPointerException if any of the arguments are null
	 * @throws IllegalArgumentException if {@code minimumPassRate} is not between 0 and 1, exclusive, or if
	 *   {@code controlMargin} is not between 0, inclusive, and 1, exclusive
	 */
	public PromptCertificationParameters
	{
		requireThat(minimumPassRate, "minimumPassRate").isGreaterThan(BigDecimal.ZERO).
			isLessThan(BigDecimal.ONE);
		requireThat(controlMargin, "controlMargin").isGreaterThanOrEqualTo(BigDecimal.ZERO).
			isLessThan(BigDecimal.ONE);
		requireThat(level, "level").isNotNull();
	}

	/**
	 * Returns the parameters that this version of CAT certifies an attempt under.
	 *
	 * @param promptCertificationIndex the attempt's prompt certification index, numbered from 1 across the campaign
	 * @param minimumPassRate the campaign's minimum pass rate {@code p_min}
	 * @return the parameters
	 * @throws NullPointerException if {@code minimumPassRate} is null
	 * @throws IllegalArgumentException if {@code promptCertificationIndex} is not positive, or if {@code minimumPassRate}
	 *   is not between 0 and 1, exclusive
	 */
	public static PromptCertificationParameters current(int promptCertificationIndex, BigDecimal minimumPassRate)
	{
		return new PromptCertificationParameters(minimumPassRate, PairedComparison.MARGIN,
			ErrorBudget.promptCertificationLevel(promptCertificationIndex));
	}

	/**
	 * Indicates whether this pass rate implies the control and incumbent comparisons.
	 *
	 * @return {@code true} if {@code minimumPassRate} is at least 1 minus {@code controlMargin}
	 */
	public boolean comparisonsImplied()
	{
		return comparisonsImplied(controlMargin);
	}

	/**
	 * Indicates whether this pass rate implies comparisons at the requested margin.
	 *
	 * @param requestedMargin the comparison margin
	 * @return {@code true} if {@code minimumPassRate} is at least 1 minus {@code requestedMargin}
	 */
	private boolean comparisonsImplied(BigDecimal requestedMargin)
	{
		return minimumPassRate.compareTo(BigDecimal.ONE.subtract(requestedMargin)) >= 0;
	}

	/**
	 * Returns the parameters whose value in this claim does not imply their value in another claim.
	 *
	 * @param other the other claim's parameters
	 * @return the parameters, in declaration order; empty if this claim implies {@code other}
	 * @throws NullPointerException if {@code other} is null
	 */
	public List<PromptCertificationParameter> notImplying(PromptCertificationParameters other)
	{
		requireThat(other, "other").isNotNull();
		List<PromptCertificationParameter> parameters = new ArrayList<>();
		if (minimumPassRate.compareTo(other.minimumPassRate) < 0)
			parameters.add(PromptCertificationParameter.MINIMUM_PASS_RATE);
		boolean needsLowerMargin = controlMargin.compareTo(other.controlMargin) > 0 &&
			minimumPassRate.compareTo(BigDecimal.ONE.subtract(other.controlMargin)) < 0;
		if (needsLowerMargin)
			parameters.add(PromptCertificationParameter.CONTROL_MARGIN);
		// A larger threshold is a smaller level
		if (level.threshold().compareTo(other.level.threshold()) < 0)
			parameters.add(PromptCertificationParameter.PROMPT_CERTIFICATION_LEVEL);
		return parameters;
	}
}
