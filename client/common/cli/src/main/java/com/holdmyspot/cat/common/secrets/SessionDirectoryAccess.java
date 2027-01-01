package com.holdmyspot.cat.common.secrets;

import com.holdmyspot.cat.common.SessionDirectory;
import com.holdmyspot.cat.common.SessionHarness;
import com.holdmyspot.cat.common.SessionIgnore;
import com.holdmyspot.cat.common.Waiting;
import java.io.IOException;
import java.nio.file.Path;
import java.time.Instant;
import java.util.function.Consumer;
import tools.jackson.databind.json.JsonMapper;

/**
 * Exposes how {@link SessionDirectory} opens a session's directory from given Git answers and writes its marker and its
 * rules file step by step, to the tests of CAT's modules.
 */
public interface SessionDirectoryAccess
{
	/**
	 * Returns a session's CAT session directory, as {@link SessionDirectory#open} does, deciding whether to add the CAT
	 * session directories to the project's {@code .gitignore} from the answers that a given Git gives.
	 *
	 * @param projectRoot            the session's project
	 * @param sessionId              the harness's session ID, a UUID in canonical form
	 * @param harness                the harness whose session owns the directory
	 * @param configurationDirectory the harness's configuration directory
	 * @param now                    the current time, which a new marker records
	 * @param json                   the JSON mapper that writes and reads markers
	 * @param waiting                how a write waits between its attempts to replace a file that another process holds
	 *                               open
	 * @param git                    answers what Git ignores in the project, asked only when this call creates the
	 *                               directory
	 * @return the CAT session directory
	 * @throws NullPointerException if any argument is null
	 * @throws IOException          if {@code sessionId} is not a UUID in canonical form, or if the directory or marker
	 *                              cannot be created
	 */
	SessionDirectory open(Path projectRoot, String sessionId, SessionHarness harness, Path configurationDirectory,
		Instant now, JsonMapper json, Waiting waiting, SessionIgnore.GitQueries git) throws IOException;

	/**
	 * Returns a session's CAT session directory, as
	 * {@link #open(Path, String, SessionHarness, Path, Instant, JsonMapper, Waiting, SessionIgnore.GitQueries)} does,
	 * running an action after it creates the empty marker.
	 *
	 * @param projectRoot            the session's project
	 * @param sessionId              the harness's session ID, a UUID in canonical form
	 * @param harness                the harness whose session owns the directory
	 * @param configurationDirectory the harness's configuration directory
	 * @param now                    the current time, which a new marker records
	 * @param json                   the JSON mapper that writes and reads markers
	 * @param waiting                how a write waits between its attempts to replace a file that another process holds
	 *                               open
	 * @param git                    answers what Git ignores in the project, asked only when this call creates the
	 *                               directory
	 * @param afterMarkerCreate      receives the path of the empty marker that was created
	 * @return the CAT session directory
	 * @throws NullPointerException if any argument is null
	 * @throws IOException          if {@code sessionId} is not a UUID in canonical form, or if the directory or marker
	 *                              cannot be created
	 */
	SessionDirectory open(Path projectRoot, String sessionId, SessionHarness harness, Path configurationDirectory,
		Instant now, JsonMapper json, Waiting waiting, SessionIgnore.GitQueries git, Consumer<Path> afterMarkerCreate)
		throws IOException;

	/**
	 * Writes a session's rules file, as {@link SessionDirectory#writeRulesFile(String)} does, running one action between
	 * the check of the folders that hold the file and the write, and another between the creation of the empty file and
	 * the check of it.
	 *
	 * @param session     the session's directory
	 * @param rules       the rules
	 * @param afterCheck  the action that runs after the folders are checked
	 * @param afterCreate the action that runs after the empty file is created
	 * @throws NullPointerException if any argument is null
	 * @throws IOException          if the file cannot be written
	 */
	void writeRulesFile(SessionDirectory session, String rules, Runnable afterCheck, Runnable afterCreate)
		throws IOException;
}
