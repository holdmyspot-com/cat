package com.holdmyspot.cat.common.secrets;

import com.holdmyspot.cat.common.optimizer.contract.WorkspaceLimitException;
import com.holdmyspot.cat.common.optimizer.contract.WorkspaceReadBudget;

import java.io.IOException;
import java.nio.file.Path;

/**
 * Exposes the limits of a {@link WorkspaceReadBudget} to the module's other packages and tests.
 */
public interface WorkspaceReadBudgetAccess
{
	/**
	 * Creates a budget with limits lower than or equal to the ones that {@link WorkspaceReadBudget#WorkspaceReadBudget()}
	 * sets, so that a test reaches a limit with little data.
	 *
	 * @param maximumEntries the most files, directories and links, from 1 to 100,000
	 * @param maximumBytes   the most bytes of files, from 1 to 268,435,456 (256 MiB)
	 * @return the budget
	 * @throws IllegalArgumentException if {@code maximumEntries} or {@code maximumBytes} are outside their ranges
	 */
	WorkspaceReadBudget newBudget(int maximumEntries, int maximumBytes);

	/**
	 * Reads a UTF-8 file, following links, if it holds at most 256 MiB (268,435,456 bytes).
	 *
	 * @param file     the file
	 * @param location the file, as a problem names it
	 * @return the text
	 * @throws IOException             if the file cannot be read, is not UTF-8, or grows past the limit while it is
	 *                                 read
	 * @throws WorkspaceLimitException if the file holds more bytes than the limit
	 */
	String readTextWithinLimit(Path file, String location) throws IOException, WorkspaceLimitException;

	/**
	 * Refuses a folder that holds more than 100,000 files, directories and links, or whose files hold more than
	 * 256 MiB (268,435,456 bytes) in all. A link counts as one entry and is not followed.
	 *
	 * @param folder   the folder
	 * @param location the folder, as a problem names it
	 * @throws IOException             if the folder cannot be listed
	 * @throws WorkspaceLimitException if the folder exceeds a limit
	 */
	void requireFolderWithinLimits(Path folder, String location) throws IOException, WorkspaceLimitException;
}
