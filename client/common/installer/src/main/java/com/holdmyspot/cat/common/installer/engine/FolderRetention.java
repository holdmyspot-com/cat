package com.holdmyspot.cat.common.installer.engine;

import java.nio.file.Path;
import java.util.List;

/**
 * What an install left of the version folders that the harness no longer needs.
 *
 * @param warnings      a sentence for each folder that was left and for each folder that was deleted while a program
 *                      still ran from it; empty when every unneeded folder was deleted and no program ran from one
 * @param exitDeletions the running installer's folder when the harness would run it instead of the active version's,
 *                      which is deleted once the installer no longer needs its own files
 */
public record FolderRetention(List<String> warnings, List<Path> exitDeletions)
{
	/**
	 * Creates what was left.
	 *
	 * @param warnings      the sentences about folders that were left
	 * @param exitDeletions the folders to delete once the installer no longer needs its own files
	 * @throws NullPointerException if any of the arguments are null
	 */
	public FolderRetention
	{
		warnings = List.copyOf(warnings);
		exitDeletions = List.copyOf(exitDeletions);
	}

	/**
	 * Returns an install's outcome with the sentences about folders that were left after its own warnings.
	 *
	 * @param outcome the install's outcome
	 * @return the outcome
	 * @throws NullPointerException if {@code outcome} is null
	 */
	public UpdateResult addedTo(UpdateResult outcome)
	{
		return outcome.withWarnings(warnings);
	}
}
