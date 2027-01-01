package com.holdmyspot.cat.codex;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static java.nio.charset.StandardCharsets.UTF_8;

import com.holdmyspot.cat.codex.secrets.CodexRunPartAccess;
import com.holdmyspot.cat.codex.secrets.CodexRunPartSecrets;
import com.holdmyspot.cat.common.CommandLineArguments;
import com.holdmyspot.cat.common.Platform;
import com.holdmyspot.cat.common.SessionDirectory;
import com.holdmyspot.cat.common.SessionIgnore;
import com.holdmyspot.cat.common.SessionRecordException;
import com.holdmyspot.cat.common.ToolScope;
import com.holdmyspot.cat.common.MainJvmScope;
import com.holdmyspot.cat.common.Pause;
import com.holdmyspot.cat.common.Waiting;
import com.holdmyspot.cat.common.runner.PluginDirectory;
import java.io.ByteArrayOutputStream;
import java.io.Console;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.PrintStream;
import java.lang.ProcessBuilder.Redirect;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.StringJoiner;
import java.util.concurrent.TimeUnit;

/**
 * Saves the output of a command in a new file, then prints that file's first part the way {@code read-part} prints a
 * file: the part ends with the command that prints the next part.
 * <p>
 * Usage: {@code run-part [--project <directory>] <<'EOF'}, then the shell command on the lines that follow, as it would
 * be written without {@code run-part}, then {@code EOF}. On Windows, the command is a PowerShell here-string piped to
 * {@code run-part}: a {@code @'} line, the command, then a {@code '@ | run-part [--project <directory>]} line. A
 * byte-order mark at the very start of the
 * command, which Windows PowerShell 5.1 adds to the text that it pipes, is ignored. It runs the command in the
 * shell that Codex runs commands in, {@code bash} or PowerShell, and saves what it writes to standard output and
 * standard error. It saves the command's exit status in {@code <file>.exit-status}, so that whichever call prints
 * the last part, {@code run-part} or {@code read-part}, exits with that status; a part that more parts follow exits
 * with status 0.
 * While a saved command is running, {@code run-part} may print complete first-page lines as they arrive. If a later
 * byte makes the output binary, the final binary-file refusal cannot retract those already printed lines.
 * The output stays inside the project: in a Codex thread, which names its ID in {@code CODEX_THREAD_ID}, it is saved
 * in the temporary folder of the thread's CAT session directory (see {@link SessionDirectory}), whatever folder the
 * command runs in. That directory is in the project that {@code --project} names when the project already holds it
 * (see {@link ToolScope#acceptProject(Path)}), without reading Codex's session records, and otherwise in the project
 * that the thread's rollout names. Without {@code CODEX_THREAD_ID}, it is saved in the folder that {@code TMPDIR} or
 * {@code TEMP} names, and otherwise in Java's temporary folder. When the folder or the file that would save the
 * output cannot be created, as in a read-only sandbox, {@code run-part} runs the command as it would run without
 * {@code run-part}: the output is neither saved nor limited, its standard output and standard error reach those of
 * {@code run-part} unchanged, and it exits with the command's exit status. Its only line of its own is
 * {@code [End of output. Not saved: <reasons>]}, which ends its standard output on a line of its own, so that the
 * agent can tell the command's last line from the line that ends a part. Its reasons say why the output was not
 * saved, such as the refusal of the rollout lookup or the exception that creating the folder threw, on that one line
 * of at most {@value #MAXIMUM_UNSAVED_END_LENGTH} characters.
 * <p>
 * The command receives the saved output's path in {@code CAT_RUN_PART_OUTPUT} and, in {@code bash}, finds the
 * plugin's {@code bin/run-part-overrides} folder first on its {@code PATH}. A program in that folder, such as
 * {@code rg}, cuts each line that it writes straight into that file to its first 500 bytes, and leaves other output
 * unchanged; the paging of long output is what keeps it readable. The programs there are POSIX scripts without an
 * extension, so a PowerShell command does not find the folder: PowerShell resolves a command to such a file when it
 * comes first on the {@code PATH}, and hands a file that it cannot run to the program that Windows associates with the
 * file.
 */
public final class CodexRunPart
{
	static
	{
		CodexRunPartSecrets.setCodexRunPartAccess(new CodexRunPartAccess()
		{
			@Override
			public Optional<Path> projectArgument(String argument, List<String> unsavedReasons)
			{
				return CodexRunPart.projectArgument(argument, unsavedReasons);
			}

			@Override
			public Optional<Path> createSavedOutput(Map<String, String> environment,
				PrintStream error, Waiting waiting, SessionIgnore.GitQueries git, Path project,
				List<String> unsavedReasons)
			{
				return CodexRunPart.createSavedOutput(environment, error, waiting, git, project, unsavedReasons);
			}

			@Override
			public String commandToRun(String command, CommandShell shell, boolean saved)
			{
				return CodexRunPart.commandToRun(command, shell, saved);
			}

			@Override
			public int printSaved(Path saved, int status, CommandShell shell, Path readPart,
				Map<String, String> environment, OutputStream output, PrintStream error) throws IOException
			{
				return CodexRunPart.printSaved(saved, status, shell, readPart, environment, output, error);
			}

			@Override
			public boolean copyOutput(InputStream commandOutput, OutputStream output) throws IOException
			{
				return CodexRunPart.copyOutput(commandOutput, output);
			}

			@Override
			public String unsavedEnd(boolean endsWithLine, List<String> reasons)
			{
				return CodexRunPart.unsavedEnd(endsWithLine, reasons);
			}
		});
	}

	/**
	 * The byte-order mark that Windows PowerShell 5.1 puts before the text that it pipes, whatever the output
	 * encoding. {@code run-part} ignores one at the very start of the command.
	 */
	private static final String BYTE_ORDER_MARK = "\uFEFF";
	/**
	 * The locale variables that the launcher changes for the JVM and saves for the programs that it starts.
	 */
	private static final String[] LOCALE_VARIABLES = {"LC_ALL", "LC_CTYPE"};
	/**
	 * The start of the name of the folder that holds one saved output.
	 */
	static final String FOLDER_PREFIX = "run-part-";
	/**
	 * The name of the saved output's file in its folder.
	 */
	static final String SAVED_OUTPUT = "output.txt";
	/**
	 * The text appended to a saved output's path to name the file that holds the command's exit status.
	 */
	static final String EXIT_STATUS_SUFFIX = ".exit-status";
	/**
	 * The text appended to a saved output's path to name the empty file that records that the PostToolUse hook deleted
	 * the output after its last part was read, which it does for an output in a CAT session directory. It is then the
	 * only file of the output's folder, and tells {@code read-part} such an output from a path that names no saved
	 * output.
	 */
	static final String DELETED_SUFFIX = ".deleted";
	/**
	 * The text appended to a saved output's path to name the empty file with which {@code run-part} marks an output
	 * that the PostToolUse hook deletes once the agent has seen its last part. The hook deletes no output without it.
	 */
	static final String DELETE_AFTER_READ_SUFFIX = ".delete-after-read";
	/**
	 * The start of the name of the empty file that records that Codex cut a result of a thread, after which no saved
	 * output of the thread is deleted: the thread's ID follows, and the file is in the folder that holds the thread's
	 * {@code run-part-*} folders.
	 */
	private static final String CUT_RECORD_PREFIX = "saved-outputs-kept-";
	/**
	 * The start of the line that ends the standard output of {@code run-part} when it cannot save the output, which the
	 * reasons and a closing bracket follow. It starts as the line that ends a saved output's last part does, with
	 * {@code output} in place of the saved file's path.
	 */
	static final String UNSAVED_END_START = "[End of output. Not saved: ";
	/**
	 * The largest number of characters, counted as Java {@code char} values, of the line that ends the standard output
	 * of {@code run-part} when it cannot save the output, without its line feed. It keeps that line short however long
	 * the reasons are, such as a refusal that lists several rollouts.
	 */
	static final int MAXIMUM_UNSAVED_END_LENGTH = 300;
	/**
	 * The text that ends reasons that were cut to fit the line that ends unsaved output.
	 */
	private static final String CUT_REASONS_END = "...";
	/**
	 * The option that names the session's project.
	 */
	private static final String PROJECT_OPTION = "--project";
	/**
	 * The folder, in the runtime image, of the programs that the command finds before the caller's {@code PATH}.
	 */
	private static final String OVERRIDES = "run-part-overrides";

	/**
	 * Runs {@code run-part}.
	 *
	 * @param args the command-line arguments: none, or {@code --project} and the session's project
	 * @throws NullPointerException if {@code args} is null
	 */
	public static void main(String[] args)
	{
		args = CommandLineArguments.recover(args);
		Console console = System.console();
		boolean terminal = console != null && console.isTerminal();
		CommandShell shell = CommandShell.current();
		Path overrides = PluginDirectory.of(CodexRunPart.class).resolve(PluginDirectory.BIN).resolve(OVERRIDES);
		int status = run(args, System.in, terminal, Path.of("").toAbsolutePath(), shell,
			CodexReadPart.launcher(shell.launcher("read-part")), overrides,
			Platform.current().environment(System.getenv()), System.out, System.err, Redirect.INHERIT, Pause::sleeping);
		System.out.flush();
		System.exit(status);
	}

	/**
	 * Runs a command, saves its output and exit status, then prints the output's first part. When the folder or the
	 * file that would save the output cannot be created, as in a read-only sandbox, it runs the command as it would
	 * run without {@code run-part} instead: the command's standard output goes to {@code output} and its standard error
	 * to {@code commandError}, unsaved and unchanged, then {@code output} receives the line
	 * {@code [End of output. Not saved: <reasons>]}, after a line feed if the standard output does not end with one.
	 * Arguments that {@code run-part} does not take are a usage error: {@code error} receives a line that names the
	 * problem, then the usage, and nothing runs.
	 *
	 * @param args the command-line arguments: none, or {@code --project} and the session's project, which may be
	 *   relative to {@code workingDirectory}; the output is saved in the project's CAT session directory of the Codex
	 *   thread when the project already holds that directory
	 * @param input the command
	 * @param terminal {@code true} if {@code input} is a terminal, which holds no command
	 * @param workingDirectory the folder that the command runs in
	 * @param shell the shell that runs the command, and that runs the commands that this program prints
	 * @param readPart the {@code read-part} launcher that the line that ends a part names
	 * @param overrides the folder of the programs that the command finds before the caller's {@code PATH} when
	 *   {@code shell} is {@code bash}
	 * @param environment the environment: {@code CODEX_THREAD_ID} names the Codex thread, and {@code CODEX_HOME}, or
	 *   else the user's home directory, locates Codex's configuration, where the thread's rollout names the project;
	 *   without {@code CODEX_THREAD_ID}, the output is saved in the folder that {@code TMPDIR} or {@code TEMP} names,
	 *   and otherwise in Java's temporary folder; the command
	 *   runs in this environment with the caller's locale restored, the overrides folder first on a set {@code PATH}
	 *   when {@code shell} is {@code bash}, and {@code CAT_RUN_PART_OUTPUT} naming the saved output, which is unset
	 *   when the output cannot be saved
	 * @param output receives the part, or the command's standard output when its output cannot be saved
	 * @param error receives diagnostics
	 * @param commandError where the command's standard error goes when its output cannot be saved
	 * @param waiting how the command waits between the attempts of a retried operation
	 * @return the exit status of {@code read-part}; the command's exit status if its output cannot be saved; 1 if the
	 *   command cannot be run; or 2 for a usage error
	 * @throws NullPointerException if any argument is null
	 */
	public static int run(String[] args, InputStream input, boolean terminal, Path workingDirectory, CommandShell shell,
		Path readPart, Path overrides, Map<String, String> environment, OutputStream output, PrintStream error,
		Redirect commandError, Waiting waiting)
	{
		requireThat(args, "args").isNotNull();
		requireThat(input, "input").isNotNull();
		requireThat(workingDirectory, "workingDirectory").isNotNull();
		requireThat(shell, "shell").isNotNull();
		requireThat(readPart, "readPart").isNotNull();
		requireThat(overrides, "overrides").isNotNull();
		requireThat(environment, "environment").isNotNull();
		requireThat(output, "output").isNotNull();
		requireThat(error, "error").isNotNull();
		requireThat(commandError, "commandError").isNotNull();
		requireThat(waiting, "waiting").isNotNull();
		Optional<String> problem = argumentProblem(args);
		if (problem.isPresent())
		{
			error.println("run-part: " + problem.get());
			error.println(shell.runPartUsage());
			return 2;
		}
		try
		{
			String command = "";
			if (!terminal)
			{
				command = new String(input.readAllBytes(), UTF_8);
				if (command.startsWith(BYTE_ORDER_MARK))
					command = command.substring(BYTE_ORDER_MARK.length());
			}
			if (command.isBlank())
			{
				error.println(shell.runPartUsage());
				return 2;
			}
			List<String> unsavedReasons = new ArrayList<>();
			Path project = null;
			if (args.length == 2)
				project = projectArgument(args[1], unsavedReasons).map(workingDirectory::resolve).orElse(null);
			Optional<Path> saved = createSavedOutput(environment, error, waiting, SessionIgnore.GIT_PROCESS, project,
				unsavedReasons);
			if (saved.isEmpty())
			{
				ProcessBuilder builder = commandBuilder(commandToRun(command, shell, false), workingDirectory, shell,
					overrides, environment).
					redirectError(commandError);
				return runUnsaved(builder, output, unsavedReasons);
			}
			ProcessBuilder builder = commandBuilder(commandToRun(command, shell, true), workingDirectory, shell,
				overrides, environment).
				redirectErrorStream(true).
				redirectOutput(saved.get().toFile());
			builder.environment().put("CAT_RUN_PART_OUTPUT", saved.get().toString());
			ByteArrayOutputStream streamed = new ByteArrayOutputStream();
			long pageLimit = CodexReadPart.limit(environment);
			long boundedLimit = pageLimit;
			if (pageLimit == Long.MAX_VALUE)
				boundedLimit = 8192;
			String continuation = shell.command(readPart.toString(), saved.get().toString());
			long prefixLimit = CodexReadPart.streamingPrefixLimit(saved.get().toString(), continuation, boundedLimit);
			int status = runSavedCommand(builder, saved.get(), prefixLimit, output, streamed);
			return printSaved(saved.get(), status, shell, readPart, environment, output, error, streamed,
				pageLimit);
		}
		catch (IOException | InvalidPathException e)
		{
			error.println("run-part: " + e.getMessage());
			return 1;
		}
		catch (InterruptedException _)
		{
			Thread.currentThread().interrupt();
			error.println("run-part: interrupted");
			return 1;
		}
	}

	/**
	 * Returns what is wrong with the command-line arguments.
	 *
	 * @param args the command-line arguments: none, or {@code --project} and a directory
	 * @return the problem, which names the argument that {@code run-part} does not take; or empty if {@code run-part}
	 *   takes the arguments
	 */
	private static Optional<String> argumentProblem(String[] args)
	{
		if (args.length == 0)
			return Optional.empty();
		if (!args[0].equals(PROJECT_OPTION))
			return Optional.of("unknown argument " + args[0]);
		if (args.length == 1)
			return Optional.of(PROJECT_OPTION + " needs a directory after it");
		if (args[1].isBlank())
			return Optional.of(PROJECT_OPTION + " needs a directory, but the text after it is blank");
		if (args.length > 2)
			return Optional.of("unexpected argument " + args[2] + " after " + PROJECT_OPTION + " " + args[1]);
		return Optional.empty();
	}

	/**
	 * Returns the project that the text after {@code --project} names.
	 *
	 * @param argument the text after {@code --project}
	 * @param unsavedReasons receives the reason why the text names no path on this platform, which is the first reason
	 *   why the output cannot be saved if it then cannot be saved
	 * @return the project, or an empty {@code Optional} if the text names no path on this platform
	 */
	private static Optional<Path> projectArgument(String argument, List<String> unsavedReasons)
	{
		try
		{
			return Optional.of(Path.of(argument));
		}
		catch (InvalidPathException e)
		{
			unsavedReasons.add(PROJECT_OPTION + " ignored: " + exceptionReason(e));
			return Optional.empty();
		}
	}

	/**
	 * Returns the reason that an exception gives why the output cannot be saved.
	 *
	 * @param exception the exception
	 * @return the exception's simple class name, a colon, a space and its message
	 */
	private static String exceptionReason(Exception exception)
	{
		return exception.getClass().getSimpleName() + ": " + exception.getMessage();
	}

	/**
	 * Creates the empty file that saves the command's output, in a new folder of its own, which also gets the mark that
	 * lets the PostToolUse hook delete the output once it has been read.
	 *
	 * @param environment the environment of the JVM
	 * @param error receives the notice about the project's {@code .gitignore} when creating the CAT session directory
	 *   changed that file or could not
	 * @param waiting how the command waits between the attempts of a retried operation
	 * @param git answers what Git ignores in the project, asked only when this call creates the CAT session directory
	 * @param project the project that {@code --project} names, or null when the call names none
	 * @param unsavedReasons receives each reason why the file cannot be created, after the reasons that it already
	 *   holds; this call adds nothing when it creates the file
	 * @return the file, or an empty {@code Optional} if the folder or the file cannot be created, as in a read-only
	 *   sandbox
	 */
	private static Optional<Path> createSavedOutput(Map<String, String> environment, PrintStream error,
		Waiting waiting, SessionIgnore.GitQueries git, Path project, List<String> unsavedReasons)
	{
		// Why the folder is where it is, such as a refused --project, matters only if the output then cannot be saved
		List<String> reasons = new ArrayList<>();
		try
		{
			Path folder = Files.createTempDirectory(outputFolder(environment, error, waiting, git, project, reasons),
				FOLDER_PREFIX);
			Files.createFile(folder.resolve(SAVED_OUTPUT + DELETE_AFTER_READ_SUFFIX));
			return Optional.of(Files.createFile(folder.resolve(SAVED_OUTPUT)));
		}
		catch (SessionRecordException e)
		{
			// The refusal names the thread and the store; the command still runs, its output unsaved
			reasons.add(e.getMessage());
		}
		catch (IOException | InvalidPathException e)
		{
			reasons.add(exceptionReason(e));
		}
		unsavedReasons.addAll(reasons);
		return Optional.empty();
	}

	/**
	 * Returns the command that the shell runs. A PowerShell command that is one {@code rg} search, whose output is
	 * saved, runs with each line cut to its first 500 bytes (see {@link RipgrepOutputLimit#limitedCommand(String)}).
	 * Every other command, including such a search whose output cannot be saved, runs as written, as it would without
	 * {@code run-part}.
	 *
	 * @param command the command as written
	 * @param shell   the shell that runs the command
	 * @param saved   {@code true} if the command's output is saved
	 * @return the command to run
	 */
	private static String commandToRun(String command, CommandShell shell, boolean saved)
	{
		if (!saved || shell != CommandShell.POWERSHELL)
			return command;
		return RipgrepOutputLimit.limitedCommand(command).orElse(command);
	}

	/**
	 * Saves the exit status of a command whose output was saved, then prints the output's first part.
	 *
	 * @param saved       the file that saves the command's output
	 * @param status      the command's exit status
	 * @param shell       the shell that runs the commands that this program prints
	 * @param readPart    the {@code read-part} launcher that the line that ends a part names
	 * @param environment the environment of the JVM
	 * @param output      receives the part
	 * @param error       receives diagnostics
	 * @return the exit status of {@code read-part}
	 * @throws IOException if the output cannot be read, or the status cannot be saved
	 */
	private static int printSaved(Path saved, int status, CommandShell shell, Path readPart,
		Map<String, String> environment, OutputStream output, PrintStream error) throws IOException
	{
		return printSaved(saved, status, shell, readPart, environment, output, error,
			new ByteArrayOutputStream(), 0);
	}

	/**
	 * Prints a saved output while omitting lines already forwarded as the command ran.
	 *
	 * @param saved the command's output
	 * @param status the command's exit status
	 * @param shell the command shell
	 * @param readPart the read-part launcher
	 * @param environment the process environment
	 * @param output receives the page
	 * @param error receives diagnostics
	 * @param streamed the complete lines already written to output
	 * @param pageLimit the budget used to select those lines, or 0 when no lines were streamed
	 * @return the read-part status
	 * @throws IOException if the output cannot be read or written
	 */
	private static int printSaved(Path saved, int status, CommandShell shell, Path readPart,
		Map<String, String> environment, OutputStream output, PrintStream error, ByteArrayOutputStream streamed,
		long pageLimit) throws IOException
	{
		Files.writeString(Path.of(saved + EXIT_STATUS_SUFFIX), status + "\n");
		if (streamed.size() == 0)
			return CodexReadPart.run(new String[]{saved.toString()}, shell, readPart, environment, output, error);
		PrefixOutputStream remaining = new PrefixOutputStream(streamed.toByteArray(), output);
		int result = CodexReadPart.run(new String[]{saved.toString()}, shell, readPart, environment, remaining, error,
			pageLimit);
		remaining.finish();
		return result;
	}

	private static final class PrefixOutputStream extends OutputStream
	{
		private final byte[] prefix;
		private final OutputStream output;
		private int matched;
		private boolean received;

		/**
		 * Creates a filter for bytes already written while the command ran.
		 *
		 * @param prefix bytes to discard from the start of read-part output
		 * @param output receives bytes after the prefix
		 */
		PrefixOutputStream(byte[] prefix, OutputStream output)
		{
			this.prefix = prefix.clone();
			this.output = output;
		}

		@Override
		public void write(int value) throws IOException
		{
			received = true;
			if (matched < prefix.length)
			{
				if ((byte) value != prefix[matched])
					throw new IOException("read-part's first page did not begin with streamed output");
				++matched;
				return;
			}
			output.write(value);
		}

		@Override
		public void write(byte[] bytes, int offset, int length) throws IOException
		{
			int discarded = Math.min(length, prefix.length - matched);
			for (int i = 0; i < discarded; ++i)
				write(bytes[offset + i]);
			if (discarded < length)
			{
				received = true;
				output.write(bytes, offset + discarded, length - discarded);
			}
		}

		/**
		 * Verifies that read-part either refused a binary file or emitted all streamed bytes.
		 *
		 * @throws IOException if read-part emitted only part of the prefix
		 */
		void finish() throws IOException
		{
			if (received && matched != prefix.length)
				throw new IOException("read-part's first page ended inside streamed output");
			output.flush();
		}
	}

	/**
	 * Runs a command whose output cannot be saved, without input, copies its standard output as it arrives, then ends
	 * it with the line {@code [End of output. Not saved: <reasons>]} on a line of its own.
	 *
	 * @param builder the process builder of the command, whose standard output is a pipe
	 * @param output receives the command's standard output, then the line
	 * @param reasons the reasons why the output was not saved, at least one
	 * @return the command's exit status
	 * @throws IOException if the command cannot be started or its output cannot be copied
	 * @throws InterruptedException if the thread is interrupted while the command runs
	 */
	private static int runUnsaved(ProcessBuilder builder, OutputStream output, List<String> reasons)
		throws IOException, InterruptedException
	{
		try (Process process = builder.start())
		{
			// The command reads no input: closing its standard input ends any read at once, on every platform
			process.getOutputStream().close();
			boolean endsWithLine;
			try (InputStream commandOutput = process.getInputStream())
			{
				endsWithLine = copyOutput(commandOutput, output);
			}
			int status = process.waitFor();
			output.write(unsavedEnd(endsWithLine, reasons).getBytes(UTF_8));
			output.flush();
			return status;
		}
	}

	/**
	 * Copies the standard output of a command whose output cannot be saved, unchanged, as it arrives.
	 *
	 * @param commandOutput the command's standard output
	 * @param output        receives the command's standard output
	 * @return {@code true} if the standard output is empty or ends with a line feed
	 * @throws IOException if the output cannot be read or written
	 */
	private static boolean copyOutput(InputStream commandOutput, OutputStream output) throws IOException
	{
		byte last = '\n';
		byte[] buffer = new byte[8192];
		for (int count = commandOutput.read(buffer); count >= 0; count = commandOutput.read(buffer))
		{
			output.write(buffer, 0, count);
			output.flush();
			last = buffer[count - 1];
		}
		return last == '\n';
	}

	/**
	 * Returns the text that ends the standard output of {@code run-part} when it cannot save the output: the line
	 * {@code [End of output. Not saved: <reasons>]} on a line of its own, with the reasons separated by {@code ; }. Each
	 * line break and other control character in a reason becomes a space, and each reason is trimmed, so that the
	 * reasons fit on the one line. When the line would be longer than {@link #MAXIMUM_UNSAVED_END_LENGTH} characters,
	 * the reasons are cut to fit and end with {@code ...}. The line ends with {@code \n} on every platform, as do the
	 * lines that {@code read-part} adds to a part.
	 *
	 * @param endsWithLine {@code true} if the command's standard output is empty or ends with a line feed
	 * @param reasons the reasons why the output was not saved, at least one
	 * @return the line, after a line feed if {@code endsWithLine} is {@code false}
	 */
	private static String unsavedEnd(boolean endsWithLine, List<String> reasons)
	{
		assert !reasons.isEmpty() : "reasons is empty";
		StringJoiner joined = new StringJoiner("; ");
		for (String reason : reasons)
			joined.add(oneLine(reason));
		String text = joined.toString();
		int room = MAXIMUM_UNSAVED_END_LENGTH - UNSAVED_END_START.length() - "]".length();
		if (text.length() > room)
		{
			int cut = room - CUT_REASONS_END.length();
			// A cut between the two halves of a surrogate pair would leave half of a character
			if (Character.isHighSurrogate(text.charAt(cut - 1)))
				--cut;
			text = text.substring(0, cut) + CUT_REASONS_END;
		}
		String end = UNSAVED_END_START + text + "]\n";
		if (!endsWithLine)
			end = "\n" + end;
		return end;
	}

	/**
	 * Returns a reason as one line.
	 *
	 * @param reason a reason why the output was not saved
	 * @return the reason with each control character, line separator and paragraph separator replaced by a space,
	 *   without leading or trailing white space
	 */
	private static String oneLine(String reason)
	{
		StringBuilder line = new StringBuilder(reason.length());
		for (int i = 0; i < reason.length(); ++i)
		{
			char character = reason.charAt(i);
			int type = Character.getType(character);
			boolean breaksLine = Character.isISOControl(character) || type == Character.LINE_SEPARATOR ||
				type == Character.PARAGRAPH_SEPARATOR;
			if (breaksLine)
				line.append(' ');
			else
				line.append(character);
		}
		return line.toString().strip();
	}

	/**
	 * Returns a process builder that runs a command in the shell, in its folder and in the caller's environment.
	 *
	 * @param command the command
	 * @param workingDirectory the folder that the command runs in
	 * @param shell the shell that runs the command
	 * @param overrides the folder of the programs that the command finds before the caller's {@code PATH} when
	 *   {@code shell} is {@code bash}
	 * @param environment the environment of the JVM
	 * @return the process builder, whose environment is the caller's, with its locale restored and, when {@code shell}
	 *   is {@code bash}, {@code overrides} first on a set {@code PATH}
	 */
	private static ProcessBuilder commandBuilder(String command, Path workingDirectory, CommandShell shell,
		Path overrides, Map<String, String> environment)
	{
		ProcessBuilder builder = new ProcessBuilder(shell.processArguments(command, environment)).
			directory(workingDirectory.toFile());
		Map<String, String> childEnvironment = builder.environment();
		childEnvironment.clear();
		childEnvironment.putAll(callerEnvironment(environment));
		String path = childEnvironment.get("PATH");
		if (path != null && shell == CommandShell.POSIX)
			childEnvironment.put("PATH", overrides + File.pathSeparator + path);
		return builder;
	}

	/**
	 * Runs a saved command while forwarding complete lines that fit in the first page.
	 *
	 * @param builder the saved-output command
	 * @param saved the file receiving command output
	 * @param prefixLimit the escaped-byte budget for live lines
	 * @param output receives live lines
	 * @param streamed records the live lines
	 * @return the command's exit status
	 * @throws IOException if the process cannot start or the output cannot be read
	 * @throws InterruptedException if the caller is interrupted while the command runs
	 */
	private static int runSavedCommand(ProcessBuilder builder, Path saved, long prefixLimit, OutputStream output,
		ByteArrayOutputStream streamed)
		throws IOException, InterruptedException
	{
		try (Process process = builder.start())
		{
			// The command reads no input: closing its standard input ends any read at once, on every platform
			process.getOutputStream().close();
			if (prefixLimit <= 0)
				return process.waitFor();
			try (FileChannel file = FileChannel.open(saved, StandardOpenOption.READ))
			{
				ByteArrayOutputStream pending = new ByteArrayOutputStream();
				long offset = 0;
				long shown = 0;
				boolean streaming = true;
				ByteBuffer buffer = ByteBuffer.allocate(8192);
				while (streaming && !process.waitFor(25, TimeUnit.MILLISECONDS))
				{
					long[] progress = streamCompleteLines(file, offset, buffer, pending, shown, prefixLimit, output,
						streamed);
					offset = progress[0];
					shown = progress[1];
					streaming = progress[2] == 1;
				}
				if (streaming)
					streamCompleteLines(file, offset, buffer, pending, shown, prefixLimit, output, streamed);
				return process.waitFor();
			}
		}
	}

	/**
	 * Forwards complete lines from the saved output while they fit in the reserved first-page prefix.
	 *
	 * @param file the output file being appended by the command
	 * @param offset the next byte to read
	 * @param buffer the bounded read buffer
	 * @param pending the incomplete line
	 * @param shown the escaped bytes already forwarded
	 * @param limit the escaped-byte limit for live lines
	 * @param output receives forwarded lines
	 * @param streamed records forwarded lines for final de-duplication
	 * @return next file offset, escaped bytes shown, and whether streaming can continue
	 * @throws IOException if file access or output fails
	 */
	private static long[] streamCompleteLines(FileChannel file, long offset, ByteBuffer buffer,
		ByteArrayOutputStream pending, long shown, long limit, OutputStream output, ByteArrayOutputStream streamed)
		throws IOException
	{
		long size = file.size();
		boolean streaming = true;
		while (offset < size && streaming)
		{
			buffer.clear();
			buffer.limit((int) Math.min(buffer.capacity(), size - offset));
			int count = file.read(buffer, offset);
			if (count <= 0)
				break;
			buffer.flip();
			while (buffer.hasRemaining())
			{
				byte value = buffer.get();
				++offset;
				if (value == 0)
				{
					streaming = false;
					break;
				}
				if (value != '\n')
				{
					pending.write(value);
					if (pending.size() > limit)
					{
						streaming = false;
						break;
					}
					continue;
				}
				byte[] line = pending.toByteArray();
				long lineSize = CodexReadPart.shownLength(line, 0, line.length) + 2;
				if (shown + lineSize > limit)
				{
					streaming = false;
					break;
				}
				output.write(line);
				output.write('\n');
				output.flush();
				streamed.write(line);
				streamed.write('\n');
				shown += lineSize;
				pending.reset();
			}
		}
		long canContinue = 0;
		if (streaming)
			canContinue = 1;
		return new long[]{offset, shown, canContinue};
	}

	/**
	 * Returns the folder that holds the saved output.
	 *
	 * @param environment the environment of the JVM
	 * @param error receives the notice about the project's {@code .gitignore} when creating the CAT session directory
	 *   changed that file or could not, and the name of each link that opening that directory removed
	 * @param waiting how the command waits between the attempts of a retried operation
	 * @param git answers what Git ignores in the project, asked only when this call creates the CAT session directory
	 * @param project the project that {@code --project} names, or null when the call names none
	 * @param reasons receives why the folder is not the one that {@code project} names, or why it is the folder that
	 *   {@link #fallbackFolder(Map)} returns, in case the output then cannot be saved
	 * @return the temporary folder of the Codex thread's CAT session directory in {@code project} when it holds that
	 *   directory, and otherwise in the project that the thread's rollout names; without {@code CODEX_THREAD_ID}, the
	 *   folder that {@link #fallbackFolder(Map)} returns
	 * @throws SessionRecordException if the thread has no usable rollout
	 * @throws IOException if {@code CODEX_THREAD_ID} is not a UUID in canonical form, if neither {@code CODEX_HOME} nor
	 *   the home directory's variable is set, or if the CAT session directory cannot be created
	 */
	static Path outputFolder(Map<String, String> environment, PrintStream error, Waiting waiting,
		SessionIgnore.GitQueries git, Path project, List<String> reasons) throws IOException
	{
		try (ToolScope scope = ToolScope.forSession(environment, List.of(CodexSessionHarness.HARNESS), waiting, git,
			_ -> {}))
		{
			if (project != null)
			{
				Optional<String> refusal = scope.acceptProject(project);
				refusal.ifPresent(reason -> reasons.add(PROJECT_OPTION + " ignored: " + reason));
			}
			Optional<SessionDirectory> session = openSessionDirectory(scope, error);
			if (session.isPresent())
				return session.get().temp();
			reasons.add(scope.missingSession());
			return scope.temporaryDirectory();
		}
	}

	/**
	 * Opens the Codex thread's CAT session directory, which this call creates if the project does not hold it, and
	 * reports what opening it changed.
	 *
	 * @param scope the scope of the thread
	 * @param error receives the notice about the project's {@code .gitignore} when creating the CAT session directory
	 *   changed that file or could not, and the name of each link that opening that directory removed
	 * @return the directory, or empty if the thread has no CAT session directory, as {@link ToolScope#missingSession()}
	 *   explains
	 * @throws SessionRecordException if the thread has no usable rollout
	 * @throws IOException if {@code CODEX_THREAD_ID} is not a UUID in canonical form, if neither {@code CODEX_HOME} nor
	 *   the home directory's variable is set, or if the CAT session directory cannot be created
	 */
	static Optional<SessionDirectory> openSessionDirectory(ToolScope scope, PrintStream error) throws IOException
	{
		Optional<SessionDirectory> session = scope.sessionDirectory();
		session.ifPresent(directory ->
		{
			directory.ignoreNotice().ifPresent(notice -> error.println(notice.forAgent()));
			directory.linkNotice().ifPresent(error::println);
		});
		return session;
	}

	/**
	 * Returns the folder that holds the saved output of a command that runs outside a CAT project or outside a Codex
	 * thread.
	 *
	 * @param environment the environment of the JVM
	 * @return the absolute, normalized folder named by {@code TMPDIR}, then {@code TEMP}, then the JVM temporary folder
	 *   ({@code java.io.tmpdir}) when both are unset or empty; the folder need not exist
	 * @throws NullPointerException if {@code environment} is null
	 */
	static Path fallbackFolder(Map<String, String> environment)
	{
		return MainJvmScope.processTemporaryDirectory(environment).toAbsolutePath().normalize();
	}

	/**
	 * Indicates whether a folder is named and placed the way {@code run-part} creates the folder of one saved output:
	 * a {@code run-part-*} folder directly inside a CAT session's temporary directory or directly inside the folder
	 * that {@link #fallbackFolder(Map)} returns for {@code environment}. The folder need not exist.
	 *
	 * @param folder the folder
	 * @param environment the environment of the JVM
	 * @return {@code true} if the folder's name and location match
	 */
	static boolean isOutputFolder(Path folder, Map<String, String> environment)
	{
		Path normalized = folder.toAbsolutePath().normalize();
		Path name = normalized.getFileName();
		Path temporary = normalized.getParent();
		if (name == null || temporary == null || !name.toString().startsWith(FOLDER_PREFIX))
			return false;
		return SessionDirectory.isTemporaryDirectory(temporary) ||
			temporary.equals(fallbackFolder(environment));
	}

	/**
	 * Indicates whether a file is output that {@code run-part} saved: a regular file named {@code output.txt}, with the
	 * regular file {@code output.txt.exit-status} beside it, in a folder for which
	 * {@link #isOutputFolder(Path, Map)} holds. Neither file nor their folder may be a symbolic link.
	 *
	 * @param file the file
	 * @param environment the environment of the JVM
	 * @return {@code true} if {@code run-part} saved the file
	 */
	static boolean isSavedOutput(Path file, Map<String, String> environment)
	{
		Path normalized = file.toAbsolutePath().normalize();
		Path name = normalized.getFileName();
		Path folder = normalized.getParent();
		if (name == null || folder == null || !name.toString().equals(SAVED_OUTPUT) ||
			!isOutputFolder(folder, environment))
		{
			return false;
		}
		return Files.isDirectory(folder, LinkOption.NOFOLLOW_LINKS) &&
			Files.isRegularFile(normalized, LinkOption.NOFOLLOW_LINKS) &&
			Files.isRegularFile(folder.resolve(SAVED_OUTPUT + EXIT_STATUS_SUFFIX), LinkOption.NOFOLLOW_LINKS);
	}

	/**
	 * Returns the file whose existence records that Codex cut a result of a thread.
	 *
	 * @param temporary the folder that holds the thread's {@code run-part-*} folders
	 * @param threadId the thread's ID
	 * @return the file's path
	 */
	static Path cutRecord(Path temporary, String threadId)
	{
		return temporary.resolve(CUT_RECORD_PREFIX + threadId);
	}

	/**
	 * Indicates whether {@code run-part} marked a saved output as one to delete once its last part has been seen.
	 *
	 * @param saved the saved output
	 * @return {@code true} if the output is marked
	 */
	static boolean hasDeletionMark(Path saved)
	{
		return Files.exists(saved.resolveSibling(SAVED_OUTPUT + DELETE_AFTER_READ_SUFFIX));
	}

	/**
	 * Indicates whether Codex has cut a result of the thread that reads a saved output, or of the session that saved it.
	 * The other session's record is looked up beside the CAT session directory that holds the output. The thread's own
	 * record is also looked up in the folder that {@link #fallbackFolder(Map)} returns, which is the only one that a
	 * thread of another project shares with its hook.
	 *
	 * @param saved the saved output, in a folder for which {@link #isOutputFolder(Path, Map)} holds
	 * @param threadId the ID of the thread that reads the output
	 * @param environment the environment of the JVM
	 * @return {@code true} if a cut is recorded, so the output is kept
	 */
	static boolean isCutRecorded(Path saved, String threadId, Map<String, String> environment)
	{
		Path temporary = saved.toAbsolutePath().normalize().getParent().getParent();
		if (Files.exists(cutRecord(temporary, threadId)) ||
			Files.exists(cutRecord(fallbackFolder(environment), threadId)))
		{
			return true;
		}
		if (!SessionDirectory.isTemporaryDirectory(temporary))
			return false;
		Path session = temporary.getParent();
		return Files.exists(cutRecord(temporary, session.getFileName().toString())) ||
			Files.exists(cutRecord(session.resolveSibling(threadId).resolve(temporary.getFileName()), threadId));
	}

	/**
	 * Returns the environment with the caller's locale, which the launcher saved before it changed the locale of the
	 * JVM. A saved value is {@code +} followed by the variable's value, or {@code -} when the variable was unset.
	 *
	 * @param environment the environment of the JVM
	 * @return the caller's environment
	 */
	private static Map<String, String> callerEnvironment(Map<String, String> environment)
	{
		Map<String, String> caller = new HashMap<>(environment);
		for (String name : LOCALE_VARIABLES)
		{
			String saved = caller.remove("CAT_CALLER_" + name);
			if (saved == null)
				continue;
			if (saved.startsWith("+"))
				caller.put(name, saved.substring(1));
			else
				caller.remove(name);
		}
		return caller;
	}

	/**
	 * Prevents instantiation.
	 */
	private CodexRunPart()
	{
	}
}
