package com.holdmyspot.cat.common.secrets;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import java.io.Closeable;
import java.io.IOException;
import java.nio.file.Path;

/**
 * The operating system's operation that {@link HookOutputPipesAccess} builds a hook's output pipes from.
 */
@FunctionalInterface
public interface HookPipeFactory
{
	/**
	 * Creates a pipe.
	 *
	 * @param directory the folder for a pipe that has a file name
	 * @return the pipe
	 * @throws NullPointerException if {@code directory} is null
	 * @throws IOException          if the pipe cannot be created
	 */
	Pipe create(Path directory) throws IOException;

	/**
	 * A created pipe.
	 *
	 * @param readPath   the path through which the pipe is opened for reading
	 * @param writePath  the path through which a process's output is redirected into the pipe
	 * @param writingEnd CAT's own writing end, which CAT closes once the writing process has started
	 * @param setup      what creating the pipe holds open only so that the reader can be opened, which CAT closes once
	 *                   it has opened the reader
	 */
	record Pipe(Path readPath, Path writePath, Closeable writingEnd, Closeable setup)
	{
		/**
		 * Creates a pipe.
		 *
		 * @param readPath   the path through which the pipe is opened for reading
		 * @param writePath  the path through which a process's output is redirected into the pipe
		 * @param writingEnd CAT's own writing end, which CAT closes once the writing process has started
		 * @param setup      what creating the pipe holds open only so that the reader can be opened, which CAT closes once
		 *                   it has opened the reader
		 * @throws NullPointerException if any argument is null
		 */
		public Pipe
		{
			requireThat(readPath, "readPath").isNotNull();
			requireThat(writePath, "writePath").isNotNull();
			requireThat(writingEnd, "writingEnd").isNotNull();
			requireThat(setup, "setup").isNotNull();
		}
	}
}
