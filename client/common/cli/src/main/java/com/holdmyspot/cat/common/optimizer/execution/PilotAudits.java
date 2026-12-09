package com.holdmyspot.cat.common.optimizer.execution;

import java.io.IOException;

/**
 * Takes the audit of each guard pilot trial whose assertions a certified non-xhigh tier checked. The pilot's own
 * xhigh-tier evaluator already decided every such assertion from the trial's evidence, so that verdict is the audit
 * verdict, and no further session runs. The pilot keeps a trial's project copies until the audit returns, so that a
 * failure to record the audit leaves the evidence in place.
 * <p>
 * <b>Thread Safety:</b> The pilot calls an implementation from its run's thread only, one trial at a time.
 */
@FunctionalInterface
public interface PilotAudits
{
	/**
	 * Returns the audits of a pilot that audits nothing.
	 *
	 * @return audits that record nothing
	 */
	static PilotAudits none()
	{
		return _ ->
		{
		};
	}

	/**
	 * Records the audit of one pilot trial.
	 *
	 * @param audit the trial and the verdicts of its checked assertions
	 * @throws NullPointerException if {@code audit} is null
	 * @throws IOException          if the audit cannot be recorded. The pilot then stops, decides no further trial and
	 *   keeps the trial's project copies.
	 */
	void audit(PilotAudit audit) throws IOException;
}
