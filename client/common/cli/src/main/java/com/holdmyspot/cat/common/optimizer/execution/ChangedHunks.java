package com.holdmyspot.cat.common.optimizer.execution;

import com.holdmyspot.cat.common.optimizer.inventory.Hunk;
import com.holdmyspot.cat.common.optimizer.port.SessionResult;

import java.io.UncheckedIOException;
import java.util.List;
import java.util.Optional;

/**
 * Finds the hunks that a prompt author session's edits make, as CAT counts them when it validates the session's
 * manifest.
 */
@FunctionalInterface
public interface ChangedHunks
{
	/**
	 * Returns the hunks that the edits in a session's effects make against the working candidate.
	 *
	 * @param result the session's result after the turns so far
	 * @return the hunks in file order, or empty if the edits cannot be compared with the working candidate, such as
	 *   when they include a change that the prompt author may not make
	 * @throws NullPointerException if {@code result} is null
	 * @throws UncheckedIOException if a file of the session's effects cannot be read
	 */
	Optional<List<Hunk>> of(SessionResult.Completed result);
}
