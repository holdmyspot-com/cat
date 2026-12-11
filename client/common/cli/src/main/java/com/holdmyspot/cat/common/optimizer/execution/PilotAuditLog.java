package com.holdmyspot.cat.common.optimizer.execution;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.optimizer.campaign.AuditLog;
import com.holdmyspot.cat.common.optimizer.campaign.AuditSampling;
import com.holdmyspot.cat.common.optimizer.campaign.Harness;
import com.holdmyspot.cat.common.optimizer.store.CampaignStore;

import java.io.IOException;

/**
 * Records the audits of a campaign's guard pilot trials in the campaign's audit log. Each assertion that the certified
 * evaluator checked counts as a candidate trial of its assertion. A trial is audited if the campaign's audit sampling
 * covers it, as it covers the trials of the campaign's own evaluators, or if the certified evaluator's two verdicts on
 * it differ. A campaign with no audit seed audits the first {@value Driver#AUDIT_SAMPLE} candidates of an assertion.
 * The xhigh-tier evaluator's verdict on the pilot trial is the audit, so that the pilot starts no further session. An
 * audit that the certified verdict contradicts joins the queue with the trial's final response.
 * <p>
 * <b>Thread Safety:</b> This class is not thread-safe. The pilot's run thread is its only user.
 */
public final class PilotAuditLog implements PilotAudits
{
	private final CampaignStore store;
	private final String campaignId;
	private final Harness owner;
	private final Long seed;

	/**
	 * Creates the audit of a campaign's pilot trials.
	 *
	 * @param store      the store that holds the campaign's audit log
	 * @param campaignId the identifier of the campaign
	 * @param owner      the harness whose evaluators decide the trials of a pilot that names no harness
	 * @param seed       the campaign's audit seed, or {@code null} if it has none
	 * @throws NullPointerException     if any argument other than {@code seed} is null
	 * @throws IllegalArgumentException if {@code campaignId} is blank
	 */
	public PilotAuditLog(CampaignStore store, String campaignId, Harness owner, Long seed)
	{
		requireThat(store, "store").isNotNull();
		requireThat(campaignId, "campaignId").isNotBlank();
		requireThat(owner, "owner").isNotNull();
		this.store = store;
		this.campaignId = campaignId;
		this.owner = owner;
		this.seed = seed;
	}

	@Override
	public void audit(PilotAudit audit) throws IOException
	{
		requireThat(audit, "audit").isNotNull();
		Harness harness = audit.harness();
		if (harness == null)
			harness = owner;
		AuditLog log = store.readAuditLog(campaignId);
		String response = Driver.finalResponse(audit.trial());
		for (PilotAudit.Assertion assertion : audit.assertions())
		{
			int ordinal = log.candidates(audit.testId(), assertion.assertionId(), harness) + 1;
			log = log.withCandidate(audit.testId(), assertion.assertionId(), harness);
			if (!sampled(audit.testId(), assertion.assertionId(), harness, ordinal) && !assertion.isInconsistent())
				continue;
			log = log.withAudit(audit.testId(), assertion.assertionId(), harness, audit.trialName(), response,
				assertion.certified(), assertion.xhigh());
		}
		store.writeAuditLog(campaignId, log);
	}

	/**
	 * Indicates whether the audit sampling covers a candidate trial.
	 *
	 * @param test      the identifier of the assertion's prompt test
	 * @param assertion the identifier of the assertion
	 * @param harness   the harness whose evaluators decided the trial
	 * @param ordinal   the trial's position among the assertion's candidates in the harness, from 1
	 * @return {@code true} if the trial is audited
	 */
	private boolean sampled(String test, String assertion, Harness harness, int ordinal)
	{
		if (seed == null)
			return ordinal <= Driver.AUDIT_SAMPLE;
		return AuditSampling.covers(seed, test, assertion, harness, ordinal, Driver.AUDIT_SAMPLE);
	}
}
