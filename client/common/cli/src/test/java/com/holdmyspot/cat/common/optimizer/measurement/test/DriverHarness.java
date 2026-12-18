package com.holdmyspot.cat.common.optimizer.measurement.test;

import com.holdmyspot.cat.common.optimizer.cli.OptimizerCommandScope;
import com.holdmyspot.cat.common.optimizer.port.SessionPort;
import com.holdmyspot.cat.common.runner.AuthenticationEvidence;
import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * The harness whose sessions an evaluator trials author driver runs.
 */
public interface DriverHarness
{
	/**
	 * Returns the harness's command name, which also names its story expander.
	 *
	 * @return the name, such as {@code claude}
	 */
	String name();

	/**
	 * Opens the harness's optimizer command scope, as the {@code prompt-optimizer} launcher opens it.
	 *
	 * @param environment the process environment
	 * @param home        the user's home folder
	 * @param directory   the working folder
	 * @param artifact    the installed CAT artifact of the harness
	 * @return the scope
	 * @throws IOException if the scope cannot be opened
	 */
	OptimizerCommandScope open(Map<String, String> environment, Path home, Path directory, Path artifact)
		throws IOException;

	/**
	 * Returns the login that the harness's runner would give a session, without starting one.
	 *
	 * @param scope       the open scope
	 * @param environment the process environment
	 * @return the login's evidence, or empty if the runner would give none
	 * @throws IOException if the login cannot be read
	 */
	Optional<AuthenticationEvidence> login(OptimizerCommandScope scope, Map<String, String> environment)
		throws IOException;

	/**
	 * Returns the port that starts the run's real sessions.
	 *
	 * @param scope       the open scope
	 * @param environment the process environment
	 * @param options     the run's options
	 * @return the port
	 * @throws IOException if the port cannot start the run's sessions, such as when the options name no request
	 *                     directory that the harness needs
	 */
	SessionPort sessions(OptimizerCommandScope scope, Map<String, String> environment, DriverOptions options)
		throws IOException;

	/**
	 * Returns the command that prints the harness's version and starts no model session.
	 *
	 * @return the command
	 */
	List<String> versionCommand();
}
