package com.holdmyspot.cat.common.runner.test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.stream.Stream;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static java.nio.file.LinkOption.NOFOLLOW_LINKS;

/**
 * What lies at a runner's {@code --output} path that no transcript may replace or be written through.
 */
public enum Obstruction
{
	/**
	 * A link to a file that holds content.
	 */
	LINK_TO_FILE,
	/**
	 * A link whose target does not exist.
	 */
	LINK_TO_NOTHING,
	/**
	 * A link to an empty folder.
	 */
	LINK_TO_FOLDER,
	/**
	 * An empty folder.
	 */
	FOLDER,
	/**
	 * A link to {@code /dev/null}, as {@code /dev/stdout} is where standard output is discarded.
	 */
	LINK_TO_NULL_DEVICE;

	/**
	 * Puts this obstruction at a path.
	 *
	 * @param path   where the obstruction goes, where nothing lies
	 * @param target where a link leads, unless it leads to the null device, where nothing lies
	 * @throws IOException if the obstruction cannot be created
	 */
	void place(Path path, Path target) throws IOException
	{
		switch (this)
		{
			case LINK_TO_FILE ->
			{
				Files.writeString(target, "kept");
				Files.createSymbolicLink(path, target);
			}
			case LINK_TO_NOTHING -> Files.createSymbolicLink(path, target);
			case LINK_TO_FOLDER ->
			{
				Files.createDirectory(target);
				Files.createSymbolicLink(path, target);
			}
			case FOLDER -> Files.createDirectory(path);
			case LINK_TO_NULL_DEVICE -> Files.createSymbolicLink(path, Path.of("/dev/null"));
		}
	}

	/**
	 * Requires that what {@link #place(Path, Path)} put at a path, and what a link there leads to, are as it left them.
	 *
	 * @param path   where the obstruction went
	 * @param target where a link leads, unless it leads to the null device
	 * @throws IOException if the link or its target cannot be read
	 */
	void requireUntouched(Path path, Path target) throws IOException
	{
		if (this == FOLDER)
		{
			requireThat(Files.isDirectory(path, NOFOLLOW_LINKS), "isFolder").isTrue();
			return;
		}
		requireThat(Files.isSymbolicLink(path), "isLink").isTrue();
		switch (this)
		{
			case LINK_TO_FILE -> requireThat(Files.readString(target), "target").isEqualTo("kept");
			case LINK_TO_NOTHING -> requireThat(Files.exists(target), "targetExists").isFalse();
			case LINK_TO_FOLDER ->
			{
				try (Stream<Path> entries = Files.list(target))
				{
					requireThat(entries.toList(), "targetEntries").isEmpty();
				}
			}
			case LINK_TO_NULL_DEVICE ->
				requireThat(Files.readSymbolicLink(path), "linkTarget").isEqualTo(Path.of("/dev/null"));
			case FOLDER -> throw new AssertionError("A folder is no link");
		}
	}
}
