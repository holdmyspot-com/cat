package com.holdmyspot.cat.common.optimizer.execution;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.optimizer.campaign.TrialKey;
import com.holdmyspot.cat.common.optimizer.campaign.Verdict;
import com.holdmyspot.cat.common.optimizer.report.TaskProgress;
import com.holdmyspot.cat.common.optimizer.report.TokenUsageProfile;
import com.holdmyspot.cat.common.optimizer.store.CampaignStore;
import com.holdmyspot.cat.common.optimizer.store.TrialRecord;
import java.io.IOException;
import java.util.HashMap;
import java.util.Map;

/**
 * Reads from a campaign's trial records what the {@link TokenUsageProfile token usage profile} needs to know about
 * each trial: how it ended, and how many of its sessions ended.
 * <p>
 * <b>Thread Safety:</b> This class is stateless.
 */
public final class TrialTasks
{
	/**
	 * Prevents instantiation.
	 */
	private TrialTasks()
	{
	}

	/**
	 * Reads how far each trial of a campaign got.
	 *
	 * @param store      the store that holds the campaign's trial records
	 * @param campaignId the campaign's identifier
	 * @return the outcome and the number of ended sessions of each trial that has a record
	 * @throws NullPointerException     if any argument is null
	 * @throws IllegalArgumentException if {@code campaignId} is not a single path segment
	 * @throws IOException              if a trial record cannot be read or is malformed
	 */
	public static Map<TrialKey, TaskProgress> read(CampaignStore store, String campaignId) throws IOException
	{
		requireThat(store, "store").isNotNull();
		Map<TrialKey, TaskProgress> progress = new HashMap<>();
		for (TrialRecord record : store.listTrialRecords(campaignId))
		{
			Verdict verdict = null;
			if (record.outcome() != null)
				verdict = record.outcome().verdict();
			progress.put(record.key(), TaskProgress.of(verdict, record.sessions().size()));
		}
		return progress;
	}
}
