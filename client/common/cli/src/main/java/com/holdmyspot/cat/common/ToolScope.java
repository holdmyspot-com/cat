package com.holdmyspot.cat.common;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Consumer;

/**
 * Supplies services for one CLI tool operation.
 */
public interface ToolScope extends JvmScope
{
	/**
	 * Creates a tool scope from the session environment.
	 *
	 * @param environment the tool environment
	 * @param harnesses the supported harnesses in consultation order
	 * @param waiting how the tool waits between the attempts of a retried operation
	 * @param linkNotices receives what opening the session directory says about the links that it removed there
	 * @return the open scope
	 * @throws NullPointerException if any argument is null
	 */
	static ToolScope forSession(Map<String, String> environment, List<SessionHarness> harnesses, Waiting waiting,
		Consumer<String> linkNotices)
	{
		return AbstractToolScope.forSession(environment, harnesses, waiting, linkNotices);
	}

	/**
	 * Creates a tool scope from the session environment whose session directory decides what to add to the project's
	 * {@code .gitignore} from the answers that a given Git gives.
	 *
	 * @param environment      the tool environment
	 * @param harnesses        the supported harnesses in consultation order
	 * @param waiting          how the tool waits between the attempts of a retried operation
	 * @param git              answers what Git ignores in the project
	 * @param linkNotices      receives what opening the session directory says about the links that it removed there
	 * @return the open scope
	 * @throws NullPointerException if any argument is null
	 */
	static ToolScope forSession(Map<String, String> environment, List<SessionHarness> harnesses, Waiting waiting,
		SessionIgnore.GitQueries git, Consumer<String> linkNotices)
	{
		return AbstractToolScope.forSession(environment, harnesses, waiting, git, linkNotices);
	}

	/**
	 * Returns the CAT session directory of the session that the first set session variable names, creating it and its
	 * marker on first use. The directory is in the project that the harness's own record of the session names, whatever
	 * folder the tool runs in.
	 *
	 * @return the CAT session directory, or empty when no session variable is set
	 * @throws IllegalStateException if this scope is closed
	 * @throws SessionRecordException if the harness has no usable record of the session, with a message that names the
	 *   session and the store that was checked
	 * @throws IOException if the session variable is not a UUID in canonical form, if the project is the user's home
	 *   folder or contains it, if the harness's configuration directory cannot be found, or if the directory or its
	 *   marker cannot be created
	 */
	Optional<SessionDirectory> sessionDirectory() throws IOException;

	/**
	 * Takes a project that the tool's caller names as the session's project when that project already holds the CAT
	 * session directory of the session that the first set session variable names. {@link #sessionDirectory()} then
	 * returns that directory, after creating its {@code temp/} folder and its marker when they are missing, without
	 * reading the harness's record of the session. When this call does not take the project, this scope finds the
	 * session's project in the harness's record, as it does when no caller names a project.
	 *
	 * @param project the project that the caller names, which may be relative to the folder that the tool runs in
	 * @return the reason why the project was not taken, which names the absolute path of the project or of its missing
	 *   session folder: the project is not an existing folder, it does not hold the session's CAT session directory, or
	 *   it is the user's home folder or contains it; or empty when it was taken or when no session variable is set
	 * @throws NullPointerException  if {@code project} is null
	 * @throws IllegalStateException if this scope is closed, or if it already found the session's CAT session directory
	 * @throws IOException           if the session variable is not a UUID in canonical form, if the harness's
	 *                               configuration directory cannot be found, or if the directory's {@code temp/}
	 *                               folder or marker cannot be created
	 */
	Optional<String> acceptProject(Path project) throws IOException;

	/**
	 * Returns the CAT session directory of the session that the first set session variable names, as
	 * {@link #sessionDirectory()} does, for a tool that cannot run without one.
	 *
	 * @return the CAT session directory
	 * @throws IllegalStateException if this scope is closed
	 * @throws IOException if no session variable is set, with a message that names every session variable, or for any
	 *   reason that {@link #sessionDirectory()} throws
	 */
	SessionDirectory requireSessionDirectory() throws IOException;

	/**
	 * Returns the sentence that reports a tool shell without a session variable.
	 *
	 * @return the sentence, which names every session variable that this scope consults
	 * @throws IllegalStateException if this scope is closed
	 */
	String missingSession();
}
