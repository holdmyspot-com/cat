package com.holdmyspot.cat.common.optimizer.execution;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.optimizer.contract.AssertionEvaluatorTierResolution;
import com.holdmyspot.cat.common.optimizer.port.SessionPort;

/**
 * The evaluator that decides the pilot trials of one harness: the port that starts its sessions and the xhigh-tier
 * agent that they run under.
 *
 * @param port the port of the harness that runs the evaluator sessions
 * @param resolution the model and effort that the harness's xhigh-tier agent resolved to, which the evaluator sessions
 *   run under in place of the contract's own
 */
public record PilotEvaluator(SessionPort port, AssertionEvaluatorTierResolution resolution)
{
	/**
	 * Creates the evaluator of one harness.
	 *
	 * @param port the port of the harness that runs the evaluator sessions
	 * @param resolution the resolution of the harness's xhigh-tier agent
	 * @throws NullPointerException if any argument is null
	 */
	public PilotEvaluator
	{
		requireThat(port, "port").isNotNull();
		requireThat(resolution, "resolution").isNotNull();
	}
}
