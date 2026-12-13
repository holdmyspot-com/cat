package com.holdmyspot.cat.common.optimizer.execution;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.optimizer.campaign.TrialKey;
import com.holdmyspot.cat.common.optimizer.campaign.Verdict;
import com.holdmyspot.cat.common.optimizer.report.TaskProgress;
import com.holdmyspot.cat.common.optimizer.report.TokenUsageProfile;
import com.holdmyspot.cat.common.optimizer.report.TrialProgress;
import com.holdmyspot.cat.common.optimizer.store.CampaignStore;
import com.holdmyspot.cat.common.optimizer.store.TrialRecord;
import java.io.IOException;
import java.util.HashMap;
import java.util.List;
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
	 * Reads how far each trial of a campaign got. A trial record that cannot be read does not stop the caller, whose
	 * report can still show what the session usage records say: the result then holds no trial and states why.
	 *
	 * @param store      the store that holds the campaign's trial records
	 * @param campaignId the campaign's identifier
	 * @return the outcome and the number of ended sessions of each trial that has a record, or the reason why the
	 *   records could not be read
	 * @throws NullPointerException     if any argument is null
	 * @throws IllegalArgumentException if {@code campaignId} is not a single path segment
	 */
	public static TrialProgress read(CampaignStore store, String campaignId)
	{
		requireThat(store, "store").isNotNull();
		List<TrialRecord> records;
		try
		{
			records = store.listTrialRecords(campaignId);
		}
		catch (IOException e)
		{
			String message = e.getMessage();
			if (message == null || message.isBlank())
				message = e.getClass().getName();
			return TrialProgress.unreadable(message);
		}
		Map<TrialKey, TaskProgress> progress = new HashMap<>();
		for (TrialRecord record : records)
		{
			Verdict verdict = null;
			if (record.outcome() != null)
				verdict = record.outcome().verdict();
			progress.put(record.key(), TaskProgress.of(verdict, record.sessions().size()));
		}
		return TrialProgress.read(progress);
	}
}
