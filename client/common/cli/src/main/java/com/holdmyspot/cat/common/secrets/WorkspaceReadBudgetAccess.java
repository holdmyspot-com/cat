package com.holdmyspot.cat.common.secrets;

import com.holdmyspot.cat.common.optimizer.contract.WorkspaceLimitException;
import com.holdmyspot.cat.common.optimizer.contract.WorkspaceReadBudget;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Map;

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
	 * Reads a file's bytes, following links, if it holds no more of them than a budget's byte limit. The read takes none
	 * of the budget's shared room.
	 *
	 * @param budget   the budget that sets the limit
	 * @param file     the file
	 * @param location the file, as a problem names it
	 * @return the content
	 * @throws IOException             if the file cannot be read, or grows past the limit while it is read
	 * @throws WorkspaceLimitException if the file holds more bytes than the limit
	 */
	byte[] readFileWithinLimit(WorkspaceReadBudget budget, Path file, String location)
		throws IOException, WorkspaceLimitException;

	/**
	 * Reads a UTF-8 file, following links, if it holds no more bytes than a budget's byte limit. The read takes none of
	 * the budget's shared room.
	 *
	 * @param budget   the budget that sets the limit
	 * @param file     the file
	 * @param location the file, as a problem names it
	 * @return the text
	 * @throws IOException             if the file cannot be read, is not UTF-8, or grows past the limit while it is
	 *                                 read
	 * @throws WorkspaceLimitException if the file holds more bytes than the limit
	 */
	String readTextWithinLimit(WorkspaceReadBudget budget, Path file, String location)
		throws IOException, WorkspaceLimitException;

	/**
	 * Refuses a folder that holds more files, directories and links than a budget's entry limit, or whose files hold
	 * more bytes in all than its byte limit. A link counts as one entry and is not followed. The check takes none of the
	 * budget's shared room.
	 *
	 * @param budget   the budget that sets the limits
	 * @param folder   the folder
	 * @param location the folder, as a problem names it
	 * @throws IOException             if the folder cannot be listed
	 * @throws WorkspaceLimitException if the folder exceeds a limit
	 */
	void requireFolderWithinLimits(WorkspaceReadBudget budget, Path folder, String location)
		throws IOException, WorkspaceLimitException;

	/**
	 * Reads the regular files below a folder, following the links to files and not the links to directories, if the
	 * folder is within a budget's limits. A folder is beyond them if it holds more files, directories and links than the
	 * entry limit, or if the files that the read takes, each link to a file counted at its target's size, hold more
	 * bytes in all than the byte limit. The read takes none of the budget's shared room.
	 *
	 * @param budget   the budget that sets the limits
	 * @param folder   the folder
	 * @param location the folder, as a problem names it
	 * @return each file's bytes, by its path relative to {@code folder}
	 * @throws IOException             if the folder cannot be listed or a file cannot be read
	 * @throws WorkspaceLimitException if the folder exceeds a limit
	 */
	Map<Path, byte[]> readFolderWithinLimits(WorkspaceReadBudget budget, Path folder, String location)
		throws IOException, WorkspaceLimitException;
}
