package com.holdmyspot.cat.common.secrets;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.optimizer.inventory.FileInventory;
import com.holdmyspot.cat.common.optimizer.workspace.StagedSources;
import com.holdmyspot.cat.common.optimizer.workspace.WorkspaceException;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;

/**
 * Exposes what {@link StagedSources} determines from a recorded inventory: the candidate file placements, and the files
 * that a staged source copies for symbolic links.
 */
public interface StagedSourcesAccess
{
	/**
	 * A regular-file destination and the recorded source whose candidate bytes and mode it receives.
	 *
	 * @param destination the file's path in the staged source
	 * @param source the resolved recorded file's path in the inventory
	 */
	record Source(Path destination, Path source)
	{
		/**
		 * Creates a placement from a staged destination and its resolved recorded source.
		 *
		 * @param destination the file's path in the staged source
		 * @param source the resolved recorded file's path in the inventory
		 * @throws NullPointerException if either path is null
		 */
		public Source
		{
			requireThat(destination, "destination").isNotNull();
			requireThat(source, "source").isNotNull();
		}
	}

	/**
	 * Resolves the regular files that an inventory places after replacing symbolic links with their target files.
	 *
	 * @param inventory the recorded candidate inventory
	 * @return immutable file placements in staged-tree order, preserving duplicate destinations
	 * @throws NullPointerException if {@code inventory} is null
	 * @throws WorkspaceException if a symbolic link forms a cycle or leads to a missing target
	 */
	List<Source> sources(FileInventory inventory) throws WorkspaceException;

	/**
	 * Finds the recorded files whose content a staged source holds in a copy that a recorded symbolic link leads to, so
	 * that a session reads the file through the link even where the staged source does not hold the file at its own
	 * path. For example, when the staged source holds the link {@code a/rules} to {@code docs/rules/} and nothing below
	 * {@code docs/rules/}, it holds a copy of each file of {@code docs/rules/} behind {@code a/rules}.
	 *
	 * @param inventory the recorded candidate inventory
	 * @param kept      accepts the path, relative to the project, of each file that the staged source holds
	 * @param readOnly  the project files that the staged source receives as read-only copies
	 * @return immutable map from the path in the inventory of each such file to the path of a link that leads to its copy
	 * @throws NullPointerException if any of the arguments are null
	 * @throws IOException          a {@link WorkspaceException} if a symbolic link forms a cycle or leads to a missing
	 *                              target
	 */
	Map<Path, Path> findLinkedCopies(FileInventory inventory, Predicate<Path> kept, Set<Path> readOnly)
		throws IOException;
}
