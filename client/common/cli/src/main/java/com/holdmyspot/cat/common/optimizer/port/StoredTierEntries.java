package com.holdmyspot.cat.common.optimizer.port;

import com.holdmyspot.cat.common.optimizer.contract.TierMappingEntry;

import java.io.IOException;
import java.util.List;

/**
 * Reads the tier mapping entries that are stored for the harness that owns a campaign.
 */
@FunctionalInterface
public interface StoredTierEntries
{
	/**
	 * Reads no entries.
	 */
	StoredTierEntries NONE = List::of;

	/**
	 * Returns the stored entries.
	 *
	 * @return the entries, valid or not; empty if none is stored
	 * @throws IOException if an entry cannot be read
	 */
	List<TierMappingEntry> read() throws IOException;
}
