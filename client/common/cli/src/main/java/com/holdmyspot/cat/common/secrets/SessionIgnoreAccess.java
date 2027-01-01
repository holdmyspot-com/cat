package com.holdmyspot.cat.common.secrets;

import com.holdmyspot.cat.common.ExecutableFiles;
import com.holdmyspot.cat.common.FileReplacer;
import com.holdmyspot.cat.common.SessionIgnore;
import java.nio.file.Path;
import java.util.Optional;

/**
 * Exposes how {@link SessionIgnore} starts Git, and what happens between its check of {@code .gitignore} and its
 * change of it, to the module's tests.
 */
public interface SessionIgnoreAccess
{
	/**
	 * Creates the questions that {@link SessionIgnore#GIT_PROCESS} asks, starting each Git process through a launcher
	 * instead of the operating system.
	 *
	 * @param launcher starts the configured Git process
	 * @return the questions
	 * @throws NullPointerException if {@code launcher} is null
	 */
	SessionIgnore.GitQueries gitProcess(ExecutableFiles.ProcessLauncher launcher);

	/**
	 * Adds CAT's lines to a project's {@code .gitignore} as {@link SessionIgnore} does, running an action after the
	 * check that {@code .gitignore} is no other name of a file and before it is changed.
	 *
	 * @param projectRoot the project's root directory
	 * @param git         answers what Git ignores in the project and whether the project is in a work tree
	 * @param replacer    replaces {@code .gitignore}
	 * @param afterCheck  the action
	 * @return the notice that CAT added the lines, or that it could not add them and why; empty if CAT changed nothing
	 * @throws NullPointerException if any argument is null
	 */
	Optional<SessionIgnore.IgnoreNotice> ensure(Path projectRoot, SessionIgnore.GitQueries git, FileReplacer replacer,
		Runnable afterCheck);
}
