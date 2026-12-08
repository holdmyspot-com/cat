package com.holdmyspot.cat.common.optimizer.campaign;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import java.util.ArrayList;
import java.util.List;

/**
 * The session usage records of a campaign, each harness session once.
 * <p>
 * A harness session is identified by its harness and the harness's session ID. A record of a session already in the
 * log completes it: each value that the log's record lacks comes from the new record, so the order in which the start
 * and the end of a session are written does not matter. A retry that starts a new session has a new ID and adds a
 * record. A record without a session ID cannot be shown to repeat another record, so it always adds one.
 * <p>
 * <b>Thread Safety:</b> This class is immutable and thread-safe.
 *
 * @param records the records, one for each harness session and one for each record without a session ID, in the order
 *   in which their sessions first appeared
 */
public record SessionUsageLog(List<SessionUsageRecord> records)
{
	/**
	 * A log without records.
	 */
	public static final SessionUsageLog EMPTY = new SessionUsageLog(List.of());

	/**
	 * Creates a log.
	 *
	 * @param records the records
	 * @throws NullPointerException if {@code records} is null or contains null
	 */
	public SessionUsageLog
	{
		requireThat(records, "records").isNotNull();
		records = List.copyOf(records);
	}

	/**
	 * Adds a record.
	 *
	 * @param record the record
	 * @return a log that holds the record, merged into the record of the same harness session if there is one
	 * @throws NullPointerException if {@code record} is null
	 */
	public SessionUsageLog with(SessionUsageRecord record)
	{
		requireThat(record, "record").isNotNull();
		List<SessionUsageRecord> updated = new ArrayList<>(records);
		if (record.sessionId() != null)
		{
			for (int i = 0; i < updated.size(); ++i)
			{
				SessionUsageRecord existing = updated.get(i);
				if (record.harness() == existing.harness() && record.sessionId().equals(existing.sessionId()))
				{
					updated.set(i, existing.merge(record));
					return new SessionUsageLog(updated);
				}
			}
		}
		updated.add(record);
		return new SessionUsageLog(updated);
	}
}
