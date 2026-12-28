package com.holdmyspot.cat.common.runner;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static java.nio.charset.StandardCharsets.UTF_8;
import static java.nio.file.StandardCopyOption.ATOMIC_MOVE;
import static java.nio.file.StandardCopyOption.REPLACE_EXISTING;

import com.holdmyspot.cat.common.BoundedInput;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;

/**
 * Records which directory a copy of a plugin was made from, in a file beside the copy, so that a request for a session
 * can name the plugin's original files. The record is outside the copy, so it leaves the copy's files as they are.
 * <p>
 * Whoever may write beside a copy may change its record, so a reader must not trust the record for more than it
 * verifies, such as that the directory which the record names holds the files that the copy holds.
 * <p>
 * A reader in any process finds a record absent, or with the whole of its previous or new content.
 * <p>
 * <b>Thread Safety:</b> This class is thread-safe.
 */
public final class PluginOriginals
{
	/**
	 * Ends the name of a copy's record, which starts with the copy's name.
	 */
	private static final String RECORD_SUFFIX = ".cat-original";
	/**
	 * The size of the largest record that {@link #find(Path)} reads. It holds the longest path that a supported platform
	 * accepts, 32,767 characters of up to three bytes each on Windows.
	 */
	private static final int MAXIMUM_RECORD_BYTES = 3 * 32_767;

	/**
	 * Prevents instantiation.
	 */
	private PluginOriginals()
	{
	}

	/**
	 * Records the directory that a copy of a plugin was made from, in place of any directory that an earlier call
	 * recorded for the copy.
	 *
	 * @param copy     the directory of the copy, which is inside another directory
	 * @param original the directory of the original files
	 * @throws NullPointerException     if any of the arguments are null
	 * @throws IllegalArgumentException if {@code copy} is a file system's root directory
	 * @throws IOException              if the record cannot be read or written
	 */
	public static void record(Path copy, Path original) throws IOException
	{
		requireThat(copy, "copy").isNotNull();
		requireThat(original, "original").isNotNull();
		Optional<Path> previous = find(copy);
		Path absoluteOriginal = original.toAbsolutePath().normalize();
		if (previous.equals(Optional.of(absoluteOriginal)))
			return;
		Path record = recordOf(copy.toAbsolutePath().normalize()).orElseThrow(() ->
			new IllegalArgumentException("copy must be inside another directory. Actual: " + copy));
		Path temporary = Files.createTempFile(record.getParent(), "plugin-original", ".tmp");
		try
		{
			Files.writeString(temporary, absoluteOriginal.toString(), UTF_8);
			Files.move(temporary, record, ATOMIC_MOVE, REPLACE_EXISTING);
		}
		finally
		{
			Files.deleteIfExists(temporary);
		}
	}

	/**
	 * Returns the directory that {@link #record(Path, Path)} last recorded for a copy of a plugin.
	 *
	 * @param plugin the plugin's directory
	 * @return the absolute directory of the original files, or empty if the plugin's directory has no record, such as
	 *   one that is not a copy
	 * @throws NullPointerException if {@code plugin} is null
	 * @throws IOException          if the record cannot be read, is too large or names no absolute directory
	 */
	public static Optional<Path> find(Path plugin) throws IOException
	{
		requireThat(plugin, "plugin").isNotNull();
		Optional<Path> record = recordOf(plugin.toAbsolutePath().normalize());
		if (record.isEmpty() || Files.notExists(record.get()))
			return Optional.empty();
		String text = BoundedInput.readUtf8(record.get(), MAXIMUM_RECORD_BYTES, "The record of a plugin's original files");
		Path original = Path.of(text);
		if (!original.isAbsolute())
		{
			throw new IOException("The record of a plugin's original files names no absolute directory: " + record.get() +
				". Delete the record and the copy beside it, then copy the plugin again.");
		}
		return Optional.of(original);
	}

	/**
	 * Returns where the record of a copy is.
	 *
	 * @param copy the absolute, normalized directory of the copy
	 * @return the record's file, or empty if {@code copy} is a file system's root directory, which no directory holds
	 */
	private static Optional<Path> recordOf(Path copy)
	{
		Path name = copy.getFileName();
		if (name == null)
			return Optional.empty();
		return Optional.of(copy.resolveSibling(name + RECORD_SUFFIX));
	}
}
