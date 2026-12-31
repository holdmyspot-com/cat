package com.holdmyspot.cat.common.runner.test;

import java.io.Closeable;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.file.Path;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

/**
 * An entry that is neither a regular file nor a folder nor a link, to which a launch must not write its transcript
 * when {@code --output} names it. Windows has neither kind.
 */
public enum SpecialFile
{
	/**
	 * A device other than the null device.
	 */
	OTHER_DEVICE,
	/**
	 * A named pipe.
	 */
	PIPE;

	/**
	 * An entry that a test names with {@code --output}.
	 *
	 * @param path   the entry's path
	 * @param reader keeps the entry open for reading until it is closed
	 */
	public record Placed(Path path, Closeable reader) implements AutoCloseable
	{
		@Override
		public void close() throws IOException
		{
			reader.close();
		}
	}

	/**
	 * Returns an entry of this kind: {@code /dev/zero}, or a new pipe in a folder.
	 *
	 * @param folder the folder in which a pipe is created
	 * @return the entry, which the caller closes
	 * @throws IOException          if the pipe cannot be created or opened
	 * @throws InterruptedException if the thread is interrupted while the pipe is created
	 */
	public Placed place(Path folder) throws IOException, InterruptedException
	{
		if (this == OTHER_DEVICE)
		{
			return new Placed(Path.of("/dev/zero"), () ->
			{
			});
		}
		Path pipe = folder.resolve("transcript.jsonl");
		try (Process mkfifo = new ProcessBuilder("mkfifo", pipe.toString()).redirectErrorStream(true).start())
		{
			requireThat(mkfifo.waitFor(), "mkfifo").isEqualTo(0);
		}
		// Opening a pipe to write blocks until a process opens it to read, so a launch that wrongly writes into this pipe
		// would hang instead of failing its test
		return new Placed(pipe, new RandomAccessFile(pipe.toFile(), "rw"));
	}
}
