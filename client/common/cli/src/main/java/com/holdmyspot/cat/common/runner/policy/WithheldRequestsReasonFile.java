package com.holdmyspot.cat.common.runner.policy;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.runner.InvalidArgumentsException;
import java.io.IOException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * The file that tells a runner why CAT withheld, from the runner's session, the session requests that the caller of
 * that session allows. The runner states the reason wherever it refuses one of the session's requests.
 * <p>
 * <b>Thread Safety:</b> This class is thread-safe.
 */
public final class WithheldRequestsReasonFile
{
	/**
	 * The runner option that names the file.
	 */
	public static final String OPTION = "--withheld-requests-reason-file";
	/**
	 * The file's name in a request's directory.
	 */
	private static final String FILE_NAME = "withheld-requests-reason";
	/**
	 * The size in bytes of the largest file that is read. A reason names at most two paths, each of at most 98,301 bytes
	 * of UTF-8, which is the longest path that Windows allows, beside a few sentences.
	 */
	private static final int MAXIMUM_BYTES = 262_144;

	/**
	 * Prevents construction.
	 */
	private WithheldRequestsReasonFile()
	{
	}

	/**
	 * Returns the arguments of a runner that refuses its session's requests for a stated reason. The reason is written
	 * to a file in the runner's directory rather than named by the arguments, because it holds paths, which a Windows
	 * batch launcher would expand.
	 *
	 * @param arguments the runner's arguments
	 * @param directory the runner's directory, which receives the file
	 * @param reason    the reason, or {@code null} if CAT withheld no requests
	 * @return {@code arguments} followed by the options that {@link RunnerInputFile#write} returns for {@value #OPTION}
	 *         and the file that holds {@code reason}, or {@code arguments} unchanged if {@code reason} is null
	 * @throws NullPointerException       if {@code arguments} or {@code directory} are null
	 * @throws IllegalArgumentException   if {@code reason} is blank
	 * @throws FileAlreadyExistsException if something, such as a symbolic link, exists at the file
	 * @throws IOException                if the file cannot be written
	 */
	public static List<String> runnerArguments(List<String> arguments, Path directory, String reason)
		throws IOException
	{
		requireThat(arguments, "arguments").isNotNull();
		requireThat(directory, "directory").isNotNull();
		if (reason == null)
			return arguments;
		requireThat(reason, "reason").isNotBlank();

		List<String> result = new ArrayList<>(arguments);
		result.addAll(RunnerInputFile.write(OPTION, Files.createDirectories(directory).resolve(FILE_NAME), reason));
		return result;
	}

	/**
	 * Returns the reason that a runner's options name.
	 *
	 * @param args the runner's options
	 * @return the reason, or empty if {@code args} names none
	 * @throws NullPointerException      if {@code args} is null
	 * @throws InvalidArgumentsException if {@value #OPTION} or its digest's option is duplicated or has no value
	 * @throws SessionRefusedException   if the file that {@code args} names does not exist or does not have the digest
	 *                                   that {@code args} gives for it, or {@code args} gives none
	 * @throws IOException               if the file cannot be read
	 */
	public static Optional<String> read(String[] args) throws IOException
	{
		requireThat(args, "args").isNotNull();
		String file = RunnerInputFile.optionValue(args, OPTION);
		if (file == null)
			return Optional.empty();

		return Optional.of(RunnerInputFile.readUtf8(Path.of(file), RunnerInputFile.digest(args, OPTION).orElse(null),
			MAXIMUM_BYTES, "withheld requests reason"));
	}
}
