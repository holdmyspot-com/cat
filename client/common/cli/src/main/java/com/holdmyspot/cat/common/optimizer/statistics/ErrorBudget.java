package com.holdmyspot.cat.common.optimizer.statistics;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import java.math.BigInteger;

/**
 * The campaign's joint 5% error budget and the level that each decision spends from it.
 * <p>
 * The budget is split into 0.04 for prompt certification, 0.005 for improvement claims and 0.005 for the incumbent's
 * bounds. Each part {@code x} is spent by the series {@code x / (n(n + 1))}, which sums to {@code x} over an unlimited
 * number of terms, so the union bound over every attempt, baseline and cell stays at most 0.05. A cell is one prompt
 * test under one trial profile, and {@code K} is the number of cells in a contract.
 * <p>
 * Callers own the indexes: a prompt certification index is assigned when an attempt is committed, and a baseline index
 * when the incumbent is measured for a new lineage or measurement identity. Work that never receives an index spends
 * nothing.
 */
public final class ErrorBudget
{
	/**
	 * The reciprocal of the prompt certification budget 0.04.
	 */
	private static final BigInteger PROMPT_CERTIFICATION_RECIPROCAL = BigInteger.valueOf(25);
	/**
	 * The reciprocal of the improvement budget and of the incumbent budget, each 0.005.
	 */
	private static final BigInteger CLAIM_RECIPROCAL = BigInteger.valueOf(200);

	/**
	 * Returns the prompt certification level {@code alpha_i = 0.04 / (i(i + 1))} of one prompt certification attempt.
	 * <p>
	 * The level applies to every cell of the attempt, because prompt certification is a conjunction.
	 *
	 * @param promptCertificationIndex the attempt's prompt certification index, numbered from 1 across the campaign
	 * @return the level, whose threshold is {@code 25 i(i + 1)}
	 * @throws IllegalArgumentException if {@code promptCertificationIndex} is not positive
	 */
	public static SignificanceLevel promptCertificationLevel(int promptCertificationIndex)
	{
		requireThat(promptCertificationIndex, "promptCertificationIndex").isPositive();
		return new SignificanceLevel(PROMPT_CERTIFICATION_RECIPROCAL.multiply(seriesDenominator(promptCertificationIndex)));
	}

	/**
	 * Returns the per-cell improvement level {@code beta_i / K} of one prompt certification attempt, where
	 * {@code beta_i = 0.005 / (i(i + 1))}.
	 * <p>
	 * Both the proven-better and the proven-worse decisions of each cell use this level.
	 *
	 * @param promptCertificationIndex the attempt's prompt certification index, numbered from 1 across the campaign
	 * @param cells              the number of cells {@code K} in the attempt's contract
	 * @return the level, whose threshold is {@code 200 K i(i + 1)}
	 * @throws IllegalArgumentException if {@code promptCertificationIndex} or {@code cells} are not positive
	 */
	public static SignificanceLevel improvementLevel(int promptCertificationIndex, int cells)
	{
		requireThat(promptCertificationIndex, "promptCertificationIndex").isPositive();
		return claimLevel(promptCertificationIndex, cells);
	}

	/**
	 * Returns the per-cell incumbent level {@code gamma_b / K} of one incumbent baseline, where
	 * {@code gamma_b = 0.005 / (b(b + 1))}.
	 * <p>
	 * The deficiency decision and the incumbent bounds {@code UI(k)} and {@code LI(k)} use this level.
	 *
	 * @param baselineIndex the baseline's index, numbered from 1 across the campaign
	 * @param cells         the number of cells {@code K} in the baseline's contract
	 * @return the level, whose threshold is {@code 200 K b(b + 1)}
	 * @throws IllegalArgumentException if {@code baselineIndex} or {@code cells} are not positive
	 */
	public static SignificanceLevel incumbentLevel(int baselineIndex, int cells)
	{
		requireThat(baselineIndex, "baselineIndex").isPositive();
		return claimLevel(baselineIndex, cells);
	}

	/**
	 * Prevents construction.
	 */
	private ErrorBudget()
	{
	}

	/**
	 * Returns the per-cell level {@code (0.005 / (n(n + 1))) / K} that the improvement and incumbent budgets share.
	 *
	 * @param index the term's index {@code n}, which is positive
	 * @param cells the number of cells {@code K}
	 * @return the level, whose threshold is {@code 200 K n(n + 1)}
	 * @throws IllegalArgumentException if {@code cells} is not positive
	 */
	private static SignificanceLevel claimLevel(int index, int cells)
	{
		requireThat(cells, "cells").isPositive();
		return new SignificanceLevel(CLAIM_RECIPROCAL.multiply(BigInteger.valueOf(cells)).
			multiply(seriesDenominator(index)));
	}

	/**
	 * Returns the denominator {@code n(n + 1)} of a series term without overflowing.
	 *
	 * @param index the term's index
	 * @return {@code index * (index + 1)}
	 */
	private static BigInteger seriesDenominator(int index)
	{
		BigInteger value = BigInteger.valueOf(index);
		return value.multiply(value.add(BigInteger.ONE));
	}
}
