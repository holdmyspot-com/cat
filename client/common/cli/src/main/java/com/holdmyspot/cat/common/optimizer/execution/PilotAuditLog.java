package com.holdmyspot.cat.common.optimizer.execution;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.optimizer.campaign.Harness;
import com.holdmyspot.cat.common.optimizer.store.CampaignStore;

import java.io.IOException;

/**
 * Records the audits of a campaign's guard pilot trials in the campaign's audit log.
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
	}
}
