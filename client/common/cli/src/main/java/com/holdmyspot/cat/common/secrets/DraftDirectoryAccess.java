package com.holdmyspot.cat.common.secrets;

import com.holdmyspot.cat.common.optimizer.contract.WorkspaceReadBudget;
import com.holdmyspot.cat.common.optimizer.proposal.DraftDirectory;

import java.io.IOException;
import java.nio.file.Path;

/**
 * Exposes copying with a {@link DraftDirectory} within a caller's limits to the module's tests.
 */
@FunctionalInterface
public interface DraftDirectoryAccess
{
	/**
	 * Copies a draft directory into a new one, as {@link DraftDirectory#copy(Path, Path)} does, within the limits of a
	 * budget.
	 *
	 * @param source the draft directory to copy
	 * @param draft  the new draft directory, which need not exist
	 * @param budget the budget that limits the entries and bytes of {@code source}
	 * @throws NullPointerException if any of the arguments are null
	 * @throws IOException          if a file cannot be read or written, or {@code source} exceeds a limit
	 */
	void copy(Path source, Path draft, WorkspaceReadBudget budget) throws IOException;
}
