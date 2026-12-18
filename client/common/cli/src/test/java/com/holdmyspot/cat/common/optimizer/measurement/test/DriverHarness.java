package com.holdmyspot.cat.common.optimizer.measurement.test;

import com.holdmyspot.cat.common.optimizer.cli.OptimizerCommandScope;
import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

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
	 * Returns the command that prints the harness's version and starts no model session.
	 *
	 * @return the command
	 */
	List<String> versionCommand();
}
