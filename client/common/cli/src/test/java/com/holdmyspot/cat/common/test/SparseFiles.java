package com.holdmyspot.cat.common.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static java.nio.file.StandardOpenOption.CREATE_NEW;
import static java.nio.file.StandardOpenOption.SPARSE;
import static java.nio.file.StandardOpenOption.WRITE;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.SeekableByteChannel;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Creates files whose size reaches a byte limit while they take little disk space.
 */
public final class SparseFiles
{
	/**
	 * Prevents construction.
	 */
	private SparseFiles()
	{
	}

	/**
	 * Creates a file of zeros that occupies little disk space on a file system that supports sparse files.
	 *
	 * @param file the file, which must not exist
	 * @param size the file's size in bytes
	 * @return the file
	 * @throws NullPointerException     if {@code file} is null
	 * @throws IllegalArgumentException if {@code size} is not positive
	 * @throws IOException              if the file cannot be written
	 */
	public static Path create(Path file, long size) throws IOException
	{
		requireThat(file, "file").isNotNull();
		requireThat(size, "size").isPositive();
		try (SeekableByteChannel channel = Files.newByteChannel(file, CREATE_NEW, WRITE, SPARSE))
		{
			channel.position(size - 1).write(ByteBuffer.wrap(new byte[1]));
		}
		return file;
	}
}
