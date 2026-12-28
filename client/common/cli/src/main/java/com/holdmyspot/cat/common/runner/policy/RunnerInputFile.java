package com.holdmyspot.cat.common.runner.policy;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static java.nio.charset.StandardCharsets.UTF_8;

import com.holdmyspot.cat.common.BoundedInput;
import com.holdmyspot.cat.common.PortableFiles;
import com.holdmyspot.cat.common.optimizer.inventory.Sha256;
import com.holdmyspot.cat.common.runner.InvalidArgumentsException;
import com.holdmyspot.cat.common.runner.launcher.RunnerArguments;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;

/**
 * A file that a runner's starter writes for the runner to read. The starter passes the runner the file's path and the
 * SHA-256 digest of the bytes that it wrote, and the runner uses only bytes that have that digest, so it refuses a
 * file that another process changed or removed after the starter wrote it.
 * <p>
 * <b>Thread Safety:</b> This class is thread-safe.
 */
public final class RunnerInputFile
{
	/**
	 * What follows a file's option in the name of the option that carries the file's digest.
	 */
	private static final String DIGEST_SUFFIX = "-sha256";
	/**
	 * The runner options that carry the digests of the files that a runner's starter writes for it. Only CAT passes
	 * them.
	 */
	public static final List<String> DIGEST_OPTIONS = Stream.of(PolicyBoundFile.OPTION, CheckedProgramFile.OPTION,
		ExtraPermissions.OPTION, RunnerArguments.ANSWER_SCHEMA_OPTION, WithheldRequestsReasonFile.OPTION).
		map(RunnerInputFile::digestOption).toList();

	/**
	 * Prevents construction.
	 */
	private RunnerInputFile()
	{
	}

	/**
	 * Returns the name of the option that carries the digest of a file.
	 *
	 * @param option the option that names the file
	 * @return the digest's option
	 * @throws NullPointerException     if {@code option} is null
	 * @throws IllegalArgumentException if {@code option} is blank
	 */
	public static String digestOption(String option)
	{
		requireThat(option, "option").isNotBlank();
		return option + DIGEST_SUFFIX;
	}

	/**
	 * Creates a file for a runner and returns the options that pass it to the runner. The file is written only where
	 * nothing exists at its path, as {@link PortableFiles#createNew(Path)} describes.
	 *
	 * @param option  the option that names the file
	 * @param file    the file to create, whose directory exists
	 * @param content the text to write, encoded as UTF-8
	 * @return {@code option}, {@code file}, the {@link #digestOption(String) digest's option} and the SHA-256 digest of
	 *         the written bytes
	 * @throws NullPointerException       if any of the arguments are null
	 * @throws IllegalArgumentException   if {@code option} is blank
	 * @throws FileAlreadyExistsException if something, such as a symbolic link, exists at {@code file}
	 * @throws IOException                if the file cannot be written
	 */
	public static List<String> write(String option, Path file, String content) throws IOException
	{
		requireThat(option, "option").isNotBlank();
		requireThat(file, "file").isNotNull();
		requireThat(content, "content").isNotNull();

		byte[] bytes = content.getBytes(UTF_8);
		try (OutputStream output = PortableFiles.createNew(file))
		{
			output.write(bytes);
		}
		return List.of(option, file.toString(), digestOption(option), Sha256.of(bytes).hex());
	}

	/**
	 * Returns the digest that a runner's options give for a file.
	 *
	 * @param args   the runner's options
	 * @param option the option that names the file
	 * @return the value of the {@link #digestOption(String) digest's option}, or empty if {@code args} holds none
	 * @throws NullPointerException      if any of the arguments are null
	 * @throws IllegalArgumentException  if {@code option} is blank
	 * @throws InvalidArgumentsException if the digest's option is duplicated or has no value
	 */
	public static Optional<String> digest(String[] args, String option)
	{
		requireThat(args, "args").isNotNull();
		return Optional.ofNullable(optionValue(args, digestOption(option)));
	}

	/**
	 * Reads the text of a file that the runner's starter wrote. The bytes whose digest is checked are the bytes that are
	 * returned, so a change to the file after this method reads it has no effect on the result.
	 *
	 * @param file         the file
	 * @param sha256       the SHA-256 digest of the bytes that the starter wrote, as 64 lowercase hexadecimal digits,
	 *                     or {@code null} if the launch names none
	 * @param maximumBytes the largest supported size of the file
	 * @param description  the reader-facing file description
	 * @return the file's content, decoded as UTF-8
	 * @throws NullPointerException     if {@code file} or {@code description} are null
	 * @throws IllegalArgumentException if {@code maximumBytes} is not positive or {@code description} is blank
	 * @throws SessionRefusedException  if {@code sha256} is null, the file does not exist, or its digest differs from
	 *                                  {@code sha256}
	 * @throws IOException              if the file cannot be read or exceeds {@code maximumBytes}
	 */
	public static String readUtf8(Path file, String sha256, int maximumBytes, String description) throws IOException
	{
		requireThat(file, "file").isNotNull();
		requireThat(maximumBytes, "maximumBytes").isPositive();
		requireThat(description, "description").isNotBlank();
		if (sha256 == null)
		{
			throw new SessionRefusedException("CAT cannot start the session: this launch names " + file + " without " +
				"the SHA-256 digest of its bytes, so CAT cannot check that the file holds what CAT wrote there. Start " +
				"the session from a Claude Code or Codex session in which CAT is installed.");
		}

		byte[] bytes;
		try
		{
			bytes = BoundedInput.readBytes(Files.newInputStream(file), file, maximumBytes, description);
		}
		catch (NoSuchFileException e)
		{
			throw new SessionRefusedException("CAT cannot start the session: " + file + ", which CAT wrote for the " +
				"session, does not exist, so something removed it. Start the session again.", e);
		}
		String actual = Sha256.of(bytes).hex();
		if (!actual.equals(sha256))
		{
			throw new SessionRefusedException("CAT cannot start the session: " + file + " does not hold what CAT wrote " +
				"there: its SHA-256 digest is " + actual + ", and CAT wrote bytes whose digest is " + sha256 + ". " +
				"Something changed the file. Start the session again.");
		}
		return new String(bytes, UTF_8);
	}

	/**
	 * Returns the value that follows an option in a runner's options.
	 *
	 * @param args   the runner's options
	 * @param option the option
	 * @return the value, or {@code null} if {@code args} does not hold {@code option}
	 * @throws InvalidArgumentsException if {@code option} is duplicated or has no value
	 */
	static String optionValue(String[] args, String option)
	{
		String value = null;
		for (int index = 0; index < args.length; ++index)
		{
			if (!args[index].equals(option))
				continue;
			if (value != null)
				throw new InvalidArgumentsException("Duplicate " + option);
			if (index + 1 >= args.length)
				throw new InvalidArgumentsException("Missing value for " + option);
			++index;
			value = args[index];
		}
		return value;
	}
}
