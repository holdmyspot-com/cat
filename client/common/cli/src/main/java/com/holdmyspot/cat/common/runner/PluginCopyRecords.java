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
 * Records, in files beside a copy of a plugin, what a request for a session says about the copy: which directory it was
 * made from, so that the request can name the plugin's original files, or that CAT built it for the trials of a plugin
 * that the session's project builds. A record is outside the copy, so it leaves the copy's files as they are.
 * <p>
 * Whoever may write beside a copy may change its records, so a reader must not trust a record for more than it
 * verifies, such as that the directory which a record names holds the files that the copy holds.
 * <p>
 * A reader in any process finds a record absent, or with the whole of its previous or new content.
 * <p>
 * <b>Thread Safety:</b> This class is thread-safe.
 */
public final class PluginCopyRecords
{
	/**
	 * Ends the name of the record of a copy's original files, which starts with the copy's name.
	 */
	private static final String ORIGINAL_SUFFIX = ".cat-original";
	/**
	 * Ends the name of the record that a copy holds a plugin which the session's project builds, which starts with the
	 * copy's name. The record holds the plugin's name.
	 */
	private static final String PROJECT_BUILT_SUFFIX = ".cat-built";
	/**
	 * The size of the largest record that is read. It holds the longest path that a supported platform accepts, 32,767
	 * characters of up to three bytes each on Windows; a plugin's name is far shorter.
	 */
	private static final int MAXIMUM_RECORD_BYTES = 3 * 32_767;

	/**
	 * Prevents instantiation.
	 */
	private PluginCopyRecords()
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
	public static void recordOriginal(Path copy, Path original) throws IOException
	{
		requireThat(copy, "copy").isNotNull();
		requireThat(original, "original").isNotNull();
		Optional<Path> previous = findOriginal(copy);
		Path absoluteOriginal = original.toAbsolutePath().normalize();
		if (previous.equals(Optional.of(absoluteOriginal)))
			return;
		write(copy, ORIGINAL_SUFFIX, absoluteOriginal.toString());
	}

	/**
	 * Returns the directory that {@link #recordOriginal(Path, Path)} last recorded for a copy of a plugin.
	 *
	 * @param plugin the plugin's directory
	 * @return the absolute directory of the original files, or empty if the plugin's directory has no record of them,
	 *   such as one that is not a copy
	 * @throws NullPointerException if {@code plugin} is null
	 * @throws IOException          if the record cannot be read, is too large or names no absolute directory
	 */
	public static Optional<Path> findOriginal(Path plugin) throws IOException
	{
		requireThat(plugin, "plugin").isNotNull();
		Optional<String> text = read(plugin, ORIGINAL_SUFFIX, "The record of a plugin's original files");
		if (text.isEmpty())
			return Optional.empty();
		Path original = Path.of(text.get());
		if (!original.isAbsolute())
		{
			throw new IOException("The record of a plugin's original files names no absolute directory: " +
				recordOf(plugin, ORIGINAL_SUFFIX).orElseThrow() + ". Delete the record and the copy beside it, then copy " +
				"the plugin again.");
		}
		return Optional.of(original);
	}

	/**
	 * Records that a directory is a copy which CAT builds for the trials of a plugin that the session's project builds.
	 * The directory need not exist yet.
	 *
	 * @param copy   the directory of the copy, which is inside a directory that exists
	 * @param plugin the plugin's name
	 * @throws NullPointerException     if any of the arguments are null
	 * @throws IllegalArgumentException if {@code copy} is a file system's root directory, or {@code plugin} is blank
	 * @throws IOException              if the record cannot be read or written
	 */
	public static void recordProjectBuilt(Path copy, String plugin) throws IOException
	{
		requireThat(copy, "copy").isNotNull();
		requireThat(plugin, "plugin").isNotBlank();
		if (findProjectBuilt(copy).equals(Optional.of(plugin)))
			return;
		write(copy, PROJECT_BUILT_SUFFIX, plugin);
	}

	/**
	 * Returns the plugin that {@link #recordProjectBuilt(Path, String)} recorded a directory as a copy of.
	 *
	 * @param copy the plugin's directory
	 * @return the name of the plugin, or empty if the directory is not a copy that CAT builds for the trials of a plugin
	 *   that a project builds
	 * @throws NullPointerException if {@code copy} is null
	 * @throws IOException          if the record cannot be read, is too large or names no plugin
	 */
	public static Optional<String> findProjectBuilt(Path copy) throws IOException
	{
		requireThat(copy, "copy").isNotNull();
		Optional<String> plugin = read(copy, PROJECT_BUILT_SUFFIX, "The record of a plugin that a project builds");
		if (plugin.isPresent() && plugin.get().isBlank())
		{
			throw new IOException("The record of a plugin that a project builds names no plugin: " +
				recordOf(copy, PROJECT_BUILT_SUFFIX).orElseThrow() + ". Delete the record and the copy beside it, then " +
				"run the trials again.");
		}
		return plugin;
	}

	/**
	 * Reads a record of a copy.
	 *
	 * @param copy        the directory of the copy
	 * @param suffix      the suffix that ends the record's name
	 * @param description what the record is, which starts the message of a failure to read it
	 * @return the record's content, or empty if the copy has no such record
	 * @throws IOException if the record cannot be read or is too large
	 */
	private static Optional<String> read(Path copy, String suffix, String description) throws IOException
	{
		Optional<Path> record = recordOf(copy, suffix);
		if (record.isEmpty() || Files.notExists(record.get()))
			return Optional.empty();
		return Optional.of(BoundedInput.readUtf8(record.get(), MAXIMUM_RECORD_BYTES, description));
	}

	/**
	 * Replaces a record of a copy.
	 *
	 * @param copy    the directory of the copy
	 * @param suffix  the suffix that ends the record's name
	 * @param content the record's content
	 * @throws IllegalArgumentException if {@code copy} is a file system's root directory
	 * @throws IOException              if the record cannot be written
	 */
	private static void write(Path copy, String suffix, String content) throws IOException
	{
		Path record = recordOf(copy, suffix).orElseThrow(() ->
			new IllegalArgumentException("copy must be inside another directory. Actual: " + copy));
		Path temporary = Files.createTempFile(record.getParent(), "plugin-record", ".tmp");
		try
		{
			Files.writeString(temporary, content, UTF_8);
			Files.move(temporary, record, ATOMIC_MOVE, REPLACE_EXISTING);
		}
		finally
		{
			Files.deleteIfExists(temporary);
		}
	}

	/**
	 * Returns where a record of a copy is.
	 *
	 * @param copy   the directory of the copy
	 * @param suffix the suffix that ends the record's name
	 * @return the record's absolute file, or empty if {@code copy} is a file system's root directory, which no directory
	 *   holds
	 */
	private static Optional<Path> recordOf(Path copy, String suffix)
	{
		Path absoluteCopy = copy.toAbsolutePath().normalize();
		Path name = absoluteCopy.getFileName();
		if (name == null)
			return Optional.empty();
		return Optional.of(absoluteCopy.resolveSibling(name + suffix));
	}
}
