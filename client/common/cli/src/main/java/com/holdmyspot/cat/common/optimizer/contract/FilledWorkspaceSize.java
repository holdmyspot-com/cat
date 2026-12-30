package com.holdmyspot.cat.common.optimizer.contract;

import java.io.FilterOutputStream;
import java.io.IOException;
import java.io.OutputStream;

/**
 * Counts the bytes of one test case's filled workspace files as they are written, and stops the writing that would pass
 * a limit, so that a value or a generator call cannot fill the disk.
 * <p>
 * <b>Thread Safety:</b> This class is not thread-safe.
 */
final class FilledWorkspaceSize
{
	/**
	 * The most bytes that the files may hold together.
	 */
	private final long maximumBytes;
	/**
	 * The bytes of the files that are written or about to be written.
	 */
	private long bytes;

	/**
	 * Creates the count of a workspace that holds no file.
	 *
	 * @param maximumBytes the most bytes that the files may hold together
	 */
	FilledWorkspaceSize(long maximumBytes)
	{
		assert maximumBytes >= 0 : maximumBytes;
		this.maximumBytes = maximumBytes;
	}

	/**
	 * Counts bytes that are about to be written.
	 *
	 * @param count the number of bytes
	 * @param file  the path of the file that receives them, relative to the workspace
	 * @throws FilledWorkspaceLimitException if the bytes pass the limit, in which case they are not counted
	 */
	void add(long count, String file) throws FilledWorkspaceLimitException
	{
		if (count > maximumBytes - bytes)
		{
			throw new FilledWorkspaceLimitException("the filled workspace files hold more than " + maximumBytes +
				" bytes, the limit, when writing reaches `" + file + "`; use shorter values, smaller generator counts " +
				"or smaller files");
		}
		bytes += count;
	}

	/**
	 * Returns a stream that counts the bytes written to it and passes them to the stream of one file, and passes on none
	 * of a write that would pass the limit.
	 *
	 * @param fileContent the stream that writes the file's content; closing the returned stream closes it
	 * @param file        the file's path relative to the workspace
	 * @return the counting stream, whose writes throw {@link FilledWorkspaceLimitException} at the limit
	 */
	OutputStream counted(OutputStream fileContent, String file)
	{
		return new FilterOutputStream(fileContent)
		{
			@Override
			public void write(int value) throws IOException
			{
				add(1, file);
				out.write(value);
			}

			@Override
			public void write(byte[] buffer, int offset, int length) throws IOException
			{
				add(length, file);
				out.write(buffer, offset, length);
			}
		};
	}
}
