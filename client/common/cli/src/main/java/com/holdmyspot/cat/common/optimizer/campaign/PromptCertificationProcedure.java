package com.holdmyspot.cat.common.optimizer.campaign;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.optimizer.statistics.DecisionBoundaries;
import com.holdmyspot.cat.common.optimizer.statistics.SignificanceLevel;

import java.util.List;

/**
 * The statistical settings frozen when a prompt certification attempt is admitted, before its first trial is sampled.
 * <p>
 * The boundaries use the attempt's prompt certification error limit {@code α_i} and trial cap. Each cell (test and
 * trial profile) is compared with the incumbent's upper and lower pass-rate bounds, {@code UI(k)} and {@code LI(k)},
 * using the improvement error limit {@code β_i / K}. A comparison is unavailable unless the attempt and frozen
 * baseline record every required measurement condition with equal values.
 * <p>
 * <b>Thread Safety:</b> This class is thread-safe.
 *
 * @param improvementLevel the per-cell error limit {@code β_i / K} for incorrectly declaring improvement
 * @param baselineIndex the incumbent baseline that the comparisons were frozen from
 * @param baselineIdentity the measurement conditions of that incumbent baseline
 * @param cells the contract's cell identifiers, in the order of the boundaries' comparisons
 * @param boundaries the decision boundaries
 * @param bets the version of the bets and weights
 * @param allocationPolicy the version of the formal allocation policy
 */
public record PromptCertificationProcedure(SignificanceLevel improvementLevel, int baselineIndex,
	MeasurementIdentity baselineIdentity, List<String> cells, DecisionBoundaries boundaries, String bets,
	String allocationPolicy)
{
	/**
	 * The fixed bets and weights for prompt certification and below-minimum tests.
	 */
	public static final String BETS = "prompt certification (0.4, 0.1) (0.6, 0.2) (0.8, 0.5) (1.0, 0.2); " +
		"below minimum, for the minimum pass rate p_min and the number of shortfalls n_short = 9, 3, 1, " +
		"min(1, n_short (1 - p_min) / p_min) against the pass rate p_min - n_short (1 - p_min) with equal weights";
	/**
	 * The policy for prioritizing formal trials and limiting in-flight trials.
	 */
	public static final String ALLOCATION_POLICY = "one trial per test, then the lowest lower bound at " +
		"alpha_i, ties to fewer outcomes then test order; in-flight trials limited by the passes still required";

	/**
	 * Creates a procedure.
	 *
	 * @param improvementLevel the per-cell error limit {@code β_i / K} for incorrectly declaring improvement
	 * @param baselineIndex the incumbent baseline that the comparisons were frozen from
	 * @param baselineIdentity the measurement conditions of that incumbent baseline
	 * @param cells the contract's cell identifiers, in the order of the boundaries' comparisons
	 * @param boundaries the decision boundaries
	 * @param bets the version of the bets and weights
	 * @param allocationPolicy the version of the formal allocation policy
	 * @throws NullPointerException if any argument is null
	 * @throws IllegalArgumentException if {@code baselineIndex} is not positive, {@code cells} is empty, the
	 *   {@code boundaries} do not hold one comparison per cell, or {@code bets} or {@code allocationPolicy} are blank
	 */
	public PromptCertificationProcedure
	{
		requireThat(improvementLevel, "improvementLevel").isNotNull();
		requireThat(baselineIndex, "baselineIndex").isPositive();
		requireThat(baselineIdentity, "baselineIdentity").isNotNull();
		requireThat(cells, "cells").isNotEmpty();
		requireThat(boundaries, "boundaries").isNotNull();
		requireThat(boundaries.comparisons().size(), "boundaries.comparisons().size()").
			isEqualTo(cells.size(), "cells.size()");
		requireThat(bets, "bets").isNotBlank();
		requireThat(allocationPolicy, "allocationPolicy").isNotBlank();
		cells = List.copyOf(cells);
	}

	/**
	 * Returns the position of a cell in the boundaries' comparisons.
	 *
	 * @param cell the cell's identifier
	 * @return the position
	 * @throws IllegalArgumentException if {@code cell} is not one of the procedure's cell identifiers
	 */
	int position(String cell)
	{
		int position = cells.indexOf(cell);
		requireThat(position, "position").withContext(cell, "cell").isNotNegative();
		return position;
	}
}
