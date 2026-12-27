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
 * The file that names, for a runner, the harness program that CAT checked against the sandbox of the session that asked
 * for the runner's session. The runner starts that file instead of searching its search path, on which a program of the
 * same name can be created after the check.
 * <p>
 * <b>Thread Safety:</b> This class is thread-safe.
 */
public final class CheckedProgramFile
{
	/**
	 * The runner option that names the file.
	 */
	public static final String OPTION = "--checked-program-file";
	/**
	 * The file's name in a request's directory.
	 */
	private static final String FILE_NAME = "checked-program";
	/**
	 * The size in bytes of the largest file that is read. A file holds one path: Linux and macOS allow at most 4,096
	 * bytes, and Windows 32,767 UTF-16 units, which take at most 98,301 bytes of UTF-8, so a larger file holds no path.
	 */
	private static final int MAXIMUM_BYTES = 131_072;

	/**
	 * Prevents construction.
	 */
	private CheckedProgramFile()
	{
	}

	/**
	 * Returns the arguments of a runner that starts a checked program. The program's path is written to a file in the
	 * runner's directory rather than named by the arguments, which a Windows batch launcher would expand.
	 *
	 * @param arguments the runner's arguments
	 * @param directory the runner's directory, which receives the file
	 * @param program   the absolute path of the file that was checked, or {@code null} if nothing was checked
	 * @return {@code arguments} followed by the options that {@link RunnerInputFile#write} returns for {@value #OPTION}
	 *         and the file that holds {@code program}, or {@code arguments} unchanged if {@code program} is null
	 * @throws NullPointerException       if {@code arguments} or {@code directory} are null
	 * @throws IllegalArgumentException   if {@code program} is relative
	 * @throws FileAlreadyExistsException if something, such as a symbolic link, exists at the file
	 * @throws IOException                if the file cannot be written
	 */
	public static List<String> runnerArguments(List<String> arguments, Path directory, Path program) throws IOException
	{
		requireThat(arguments, "arguments").isNotNull();
		requireThat(directory, "directory").isNotNull();
		if (program == null)
			return arguments;
		requireThat(program.isAbsolute(), "program.isAbsolute()").isTrue();

		List<String> result = new ArrayList<>(arguments);
		result.addAll(RunnerInputFile.write(OPTION, Files.createDirectories(directory).resolve(FILE_NAME),
			program.toString()));
		return result;
	}

	/**
	 * Returns the checked program that a runner's options name.
	 *
	 * @param args the runner's options
	 * @return the absolute path of the checked file, or empty if {@code args} names none
	 * @throws NullPointerException      if {@code args} is null
	 * @throws InvalidArgumentsException if {@value #OPTION} or its digest's option is duplicated or has no value
	 * @throws SessionRefusedException   if the file that {@code args} names does not exist or does not have the digest
	 *                                   that {@code args} gives for it, or {@code args} gives none
	 * @throws IOException               if the file cannot be read or holds no absolute path
	 */
	public static Optional<Path> read(String[] args) throws IOException
	{
		requireThat(args, "args").isNotNull();
		String file = RunnerInputFile.optionValue(args, OPTION);
		if (file == null)
			return Optional.empty();

		Path program = Path.of(RunnerInputFile.readUtf8(Path.of(file),
			RunnerInputFile.digest(args, OPTION).orElse(null), MAXIMUM_BYTES, "checked program"));
		if (!program.isAbsolute())
			throw new IOException("The checked program file " + file + " holds no absolute path: " + program);
		return Optional.of(program);
	}
}
