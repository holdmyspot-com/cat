package com.holdmyspot.cat.common.secrets;

import com.holdmyspot.cat.common.optimizer.cli.HookCheck;

import java.io.IOException;
import java.nio.file.Path;

/**
 * Exposes {@code HookOutputPipes}, the pipes from which {@link HookCheck} reads a hook's output, to this project's
 * tests.
 */
public interface HookOutputPipesAccess
{
	/**
	 * Creates the pipes for one hook, opens them for reading and redirects the builder's standard output and standard
	 * error into them.
	 *
	 * @param builder   the builder that starts the hook
	 * @param directory the folder for pipes that have a file name
	 * @param factory   the operating system's operation that creates a pipe
	 * @return the pipes, which the caller closes
	 * @throws NullPointerException if any argument is null
	 * @throws IOException          if a pipe cannot be created or opened, in which case nothing is held open
	 */
	HookPipes open(ProcessBuilder builder, Path directory, HookPipeFactory factory) throws IOException;

	/**
	 * Returns this platform's operation that creates a pipe.
	 *
	 * @return the operation
	 * @throws UnsupportedOperationException if the platform is neither Linux nor macOS
	 */
	HookPipeFactory platformFactory();
}
