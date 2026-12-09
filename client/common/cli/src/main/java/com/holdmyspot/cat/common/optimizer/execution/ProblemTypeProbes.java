package com.holdmyspot.cat.common.optimizer.execution;

import com.holdmyspot.cat.common.optimizer.contract.TierProblemType;

import java.io.IOException;

/**
 * Chooses the probe that asks the problem type cases of a problem type.
 */
@FunctionalInterface
public interface ProblemTypeProbes
{
	/**
	 * Returns the probe of a problem type.
	 *
	 * @param problemType the problem type
	 * @return the probe
	 * @throws NullPointerException if {@code problemType} is null
	 * @throws IOException          if the probe's directories cannot be created
	 */
	ProblemTypeProbe of(TierProblemType problemType) throws IOException;
}
