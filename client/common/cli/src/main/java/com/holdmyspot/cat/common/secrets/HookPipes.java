package com.holdmyspot.cat.common.secrets;

import java.io.Closeable;
import java.io.IOException;
import java.io.InputStream;

/**
 * The pipes from which CAT reads the output of one hook, as {@link HookOutputPipesAccess} opens them.
 * <p>
 * Closing releases what CAT holds of the pipes.
 */
public interface HookPipes extends Closeable
{
	/**
	 * Returns the stream that carries the hook's standard output.
	 *
	 * @param process the started hook
	 * @return the stream to read
	 * @throws NullPointerException if {@code process} is null
	 */
	InputStream standardOutput(Process process);

	/**
	 * Returns the stream that carries the hook's standard error.
	 *
	 * @param process the started hook
	 * @return the stream to read
	 * @throws NullPointerException if {@code process} is null
	 */
	InputStream standardError(Process process);

	/**
	 * Closes CAT's writing ends of the pipes, so that a stream ends once every process that the hook started has closed
	 * its output. A caller does this once the hook has started. Further calls do nothing.
	 *
	 * @throws IOException if a writing end cannot be closed
	 */
	void closeWritingEnds() throws IOException;
}
