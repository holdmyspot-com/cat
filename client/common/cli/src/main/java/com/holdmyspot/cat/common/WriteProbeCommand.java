package com.holdmyspot.cat.common;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static java.nio.charset.StandardCharsets.UTF_8;

import java.io.IOException;
import java.io.InputStream;
import java.io.PrintStream;
import java.nio.file.AccessDeniedException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.FileSystemException;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.attribute.FileAttribute;
import java.nio.file.attribute.PosixFilePermissions;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.function.Supplier;
import tools.jackson.databind.json.JsonMapper;

/**
 * Tests whether a process can create files in folders, from inside whatever sandbox it runs in.
 * <p>
 * For each folder that it is given, the command exclusive-creates a file named {@code .cat-write-test-<random>} with
 * mode {@code 0600} (where the file system has modes), deletes it again in the same process, and prints one
 * {@link WriteProbeResult} line for the folder. The create fails if the name exists, so the command never overwrites
 * a file or follows a link. A folder that refuses the create is a result, not an error. A file that the command
 * created and could not delete is reported by name, so that the code that started the command, which runs outside
 * the sandbox, can delete it ({@link WriteProbeCleanup}).
 * <p>
 * Usage: {@code write-probe <folder>...} or {@code write-probe --stdin}. The second form reads one folder from each
 * line of standard input, for a caller whose launcher cannot pass a folder's characters, such as {@code %} and
 * {@code &} in a Windows batch file, as arguments.
 */
public final class WriteProbeCommand
{
	/**
	 * The start of the name of the file that the command creates.
	 */
	public static final String NAME_PREFIX = ".cat-write-test-";
	private static final int SUFFIX_BYTES = 16;
	private static final String USAGE = "usage: write-probe <folder>... | write-probe --stdin";
	private static final String STDIN_OPTION = "--stdin";
	private final Supplier<String> suffixes;
	private final Deleter deleter;

	/**
	 * Deletes a file.
	 */
	@FunctionalInterface
	public interface Deleter
	{
		/**
		 * Deletes a file.
		 *
		 * @param file the file
		 * @throws IOException if the file cannot be deleted
		 */
		void delete(Path file) throws IOException;
	}

	/**
	 * Creates a command.
	 *
	 * @param suffixes supplies the random part of each name, 32 lower-case hexadecimal digits
	 * @param deleter  deletes the files that the command created
	 * @throws NullPointerException if any argument is null
	 */
	public WriteProbeCommand(Supplier<String> suffixes, Deleter deleter)
	{
		requireThat(suffixes, "suffixes").isNotNull();
		requireThat(deleter, "deleter").isNotNull();
		this.suffixes = suffixes;
		this.deleter = deleter;
	}

	/**
	 * Returns the path of the write-probe command of a plugin. On Windows the plugin holds only command launchers, so
	 * the path is that of the {@code .cmd} launcher.
	 *
	 * @param plugin   the plugin's folder
	 * @param platform the platform that runs the command
	 * @return the path
	 * @throws NullPointerException if any argument is null
	 */
	public static Path program(Path plugin, Platform platform)
	{
		requireThat(plugin, "plugin").isNotNull();
		requireThat(platform, "platform").isNotNull();
		String name = "write-probe";
		if (platform.isWindows())
			name += ".cmd";
		return plugin.resolve("bin").resolve(name);
	}

	/**
	 * Returns a command whose names come from a secure random source and which deletes files from the file system.
	 *
	 * @return the command
	 */
	public static WriteProbeCommand create()
	{
		SecureRandom random = new SecureRandom();
		return new WriteProbeCommand(() ->
		{
			byte[] bytes = new byte[SUFFIX_BYTES];
			random.nextBytes(bytes);
			return HexFormat.of().formatHex(bytes);
		}, Files::delete);
	}

	/**
	 * Tests one folder.
	 *
	 * @param folder the folder
	 * @return the result, which names the folder as an absolute path
	 * @throws NullPointerException if {@code folder} is null
	 */
	public WriteProbeResult probe(Path folder)
	{
		requireThat(folder, "folder").isNotNull();
		Path absolute = folder.toAbsolutePath();
		String name = NAME_PREFIX + suffixes.get();
		Path file = absolute.resolve(name);
		try
		{
			if (FileSystems.getDefault().supportedFileAttributeViews().contains("posix"))
			{
				FileAttribute<?> ownerOnly = PosixFilePermissions.asFileAttribute(
					PosixFilePermissions.fromString("rw-------"));
				Files.createFile(file, ownerOnly);
			}
			else
				Files.createFile(file);
		}
		catch (IOException e)
		{
			return new WriteProbeResult.Refused(absolute.toString(), reason(e));
		}
		try
		{
			deleter.delete(file);
		}
		catch (IOException _)
		{
			return new WriteProbeResult.Created(absolute.toString(), name, false);
		}
		return new WriteProbeResult.Created(absolute.toString(), name, true);
	}

	/**
	 * Tests each folder in order.
	 *
	 * @param folders the folders
	 * @return one result for each folder
	 * @throws NullPointerException if {@code folders} is null
	 */
	public List<WriteProbeResult> probe(List<Path> folders)
	{
		requireThat(folders, "folders").isNotNull();
		List<WriteProbeResult> results = new ArrayList<>(folders.size());
		for (Path folder : folders)
			results.add(probe(folder));
		return results;
	}

	/**
	 * Returns the operating system's reason for a refused create: the reason that the file system reported or, where
	 * Java reports none for the error, the standard text of the error.
	 *
	 * @param failure the failure
	 * @return the reason
	 */
	private static String reason(IOException failure)
	{
		if (failure instanceof FileSystemException fileSystem)
		{
			String reason = fileSystem.getReason();
			if (reason != null && !reason.isBlank())
				return reason;
		}
		return switch (failure)
		{
			case AccessDeniedException _ -> "Permission denied";
			case NoSuchFileException _ -> "No such file or directory";
			case FileAlreadyExistsException _ -> "File exists";
			default ->
			{
				String message = failure.getMessage();
				if (message == null || message.isBlank())
					yield failure.getClass().getSimpleName();
				yield message;
			}
		};
	}

	/**
	 * Tests the folders that the arguments name, or that standard input holds, and prints one line of JSON for each, in
	 * order.
	 *
	 * @param args the folders, or {@code --stdin}
	 */
	public static void main(String[] args)
	{
		args = CommandLineArguments.recover(args);
		int exit;
		try (JvmScope scope = new MainJvmScope(Platform.current().environment(System.getenv()), Pause::sleeping);
			PrintStream output = new PrintStream(System.out, true, UTF_8))
		{
			exit = run(List.of(args), System.in, output, System.err, scope.json());
		}
		if (exit != 0)
			System.exit(exit);
	}

	/**
	 * Tests the folders that the arguments name, or that standard input holds, and prints one line of JSON for each, in
	 * order.
	 *
	 * @param arguments the folders, or the single argument {@code --stdin}, which reads one folder from each line of
	 *                  {@code input}, in UTF-8, and skips a blank line
	 * @param input     standard input
	 * @param output    receives the results
	 * @param error     receives the usage when the arguments are not valid
	 * @param json      the JSON mapper
	 * @return the exit status: 0 if the folders were tested, 1 if the arguments name no folder, or mix {@code --stdin}
	 *         with folders
	 * @throws NullPointerException if any argument is null
	 */
	public static int run(List<String> arguments, InputStream input, PrintStream output, PrintStream error,
		JsonMapper json)
	{
		requireThat(arguments, "arguments").isNotNull();
		requireThat(input, "input").isNotNull();
		requireThat(output, "output").isNotNull();
		requireThat(error, "error").isNotNull();
		requireThat(json, "json").isNotNull();
		List<Path> folders = new ArrayList<>();
		if (arguments.equals(List.of(STDIN_OPTION)))
		{
			try
			{
				for (String line : new String(input.readAllBytes(), UTF_8).lines().toList())
				{
					if (!line.isBlank())
						folders.add(Path.of(line));
				}
			}
			catch (IOException e)
			{
				error.println("write-probe: cannot read the folders from standard input: " + e.getMessage());
				return 1;
			}
			catch (InvalidPathException e)
			{
				error.println("write-probe: not a folder name: " + e.getMessage());
				return 1;
			}
		}
		else
		{
			if (arguments.isEmpty() || arguments.contains(STDIN_OPTION))
			{
				error.println(USAGE);
				return 1;
			}
			for (String argument : arguments)
				folders.add(Path.of(argument));
		}
		for (WriteProbeResult result : create().probe(folders))
			output.println(result.toLine(json));
		return 0;
	}
}
