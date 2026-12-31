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
	FOLDER;

	/**
	 * Puts this obstruction at a path.
	 *
	 * @param path   where the obstruction goes, where nothing lies
	 * @param target where a link leads, where nothing lies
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
		}
	}

	/**
	 * Requires that what {@link #place(Path, Path)} put at a path, and what a link there leads to, are as it left them.
	 *
	 * @param path   where the obstruction went
	 * @param target where a link leads
	 * @throws IOException if the target cannot be read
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
			case FOLDER -> throw new AssertionError("A folder is no link");
		}
	}
}
