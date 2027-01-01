package com.holdmyspot.cat.codex.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static java.nio.charset.StandardCharsets.UTF_8;

import com.holdmyspot.cat.codex.CodexRunPart;
import com.holdmyspot.cat.codex.CommandShell;
import com.holdmyspot.cat.codex.secrets.CodexRunPartAccess;
import com.holdmyspot.cat.codex.secrets.CodexRunPartSecrets;
import com.holdmyspot.cat.common.SessionIgnore;
import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.fakes.test.GitProjects;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.PrintStream;
import java.lang.ProcessBuilder.Redirect;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFileAttributeView;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.StringJoiner;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.testng.SkipException;
import org.testng.annotations.Test;
import com.holdmyspot.cat.common.fakes.test.Yielding;

/**
 * Verifies that {@code run-part} saves a command's output and exit status, then prints the output's first part the way
 * {@code read-part} prints a file.
 * <p>
 * Where the output is saved, when it cannot be, and what {@code run-part} prints around a command's output are
 * tested through {@link CodexRunPartAccess} with given command output and exit status. The tests that run a real
 * command through {@code bash} or PowerShell prove only how the shell and the process deliver the command, its input,
 * environment, output and exit status.
 */
public final class CodexRunPartTest
{
	/**
	 * The shell that runs the command on this platform.
	 */
	private static final CommandShell SHELL = CommandShell.current();
	private static final Path READ_PART = Path.of("/plugin/bin").toAbsolutePath().resolve(SHELL.launcher("read-part"));
	/**
	 * The folder of the programs that a command finds before the caller's {@code PATH}, in a plugin that the tests do not
	 * create.
	 */
	private static final Path OVERRIDES = Path.of("/plugin/bin/run-part-overrides").toAbsolutePath();
	/**
	 * The line separator that the shell's commands end their lines with.
	 */
	private static final String EOL = System.lineSeparator();
	private static final Pattern LAST_PART = Pattern.compile("\\[End of (?<path>[^\n]+)\\. The file was deleted]\n\\z");
	/**
	 * The start of the line that ends the standard output of {@code run-part} when it cannot save the output, which
	 * the reasons why it could not, then {@code ]}, follow.
	 */
	private static final String NOT_SAVED = "[End of output. Not saved: ";
	/**
	 * The largest number of characters of the line that ends unsaved output, without its line feed.
	 */
	private static final int MAXIMUM_UNSAVED_END_LENGTH = 300;
	/**
	 * A folder that no CAT project contains, so that {@code run-part} saves the output of a command that runs there
	 * under {@code TMPDIR}.
	 */
	private static final Path OUTSIDE_PROJECT = Path.of("/").toAbsolutePath();
	/**
	 * A Codex thread ID in canonical form.
	 */
	private static final String THREAD_ID = "01a147d8-bf56-7283-92b4-12dcaeb53738";
	private static final CodexRunPartAccess ACCESS = CodexRunPartSecrets.getCodexRunPartAccess();

	/**
	 * Creates a test instance.
	 */
	public CodexRunPartTest()
	{
	}

	/**
	 * Verifies, as the end-to-end check of the processes that {@code run-part} starts, that a real command's standard
	 * output and standard error both reach the saved output that {@code run-part} prints, and that its exit status
	 * reaches the caller.
	 *
	 * @throws IOException if the temporary folder cannot be created or read
	 */
	@Test
	public void savesOutputAndStatus() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path temporary = cleanup.add(Files.createTempDirectory("run-part-test-"));

			Call call = runPart(script("printf 'out\\n'\necho err >&2\nexit 3\n",
				"Write-Output out\n[Console]::Error.WriteLine('err')\nexit 3\n"), false, OUTSIDE_PROJECT,
				Map.of("TMPDIR", temporary.toString()));

			requireThat(call.output(), "output").startsWith("out" + EOL + "err" + EOL + "[End of ");
			requireThat(call.status(), "status").isEqualTo(3);
			requireThat(call.commandError(), "commandError").isEmpty();
		}
	}

	/**
	 * Verifies that the first complete line reaches the caller while the command is still waiting and appears only once
	 * in the finished first page, even if the configured page limit changes before the command exits.
	 *
	 * @throws IOException if temporary files cannot be created
	 * @throws InterruptedException if the test is interrupted
	 * @throws java.util.concurrent.ExecutionException if the run-part task fails
	 * @throws TimeoutException if the child does not reach either controlled state
	 */
	@Test
	public void streamsFirstLineBeforeSavedCommandExits() throws IOException, InterruptedException,
		java.util.concurrent.ExecutionException, TimeoutException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path temporary = cleanup.add(Files.createTempDirectory("run-part-test-"));
			Path release = temporary.resolve("release");
			Path config = temporary.resolve("config.toml");
			int lines = setSmallBudget(config);
			String command = script("printf 'first\\n'; while [ ! -e \"$RELEASE_FILE\" ]; do :; done; " +
				"i=1; while [ \"$i\" -le " + lines + " ]; do printf 'line-%s\\n' \"$i\"; i=$((i + 1)); done; exit 7",
				"[Console]::Out.WriteLine('first'); while (-not (Test-Path $env:RELEASE_FILE)) {}; " +
				"1.." + lines + " | ForEach-Object { [Console]::Out.WriteLine(\"line-$_\") }; exit 7");
			Map<String, String> environment = Map.of("TMPDIR", temporary.toString(), "RELEASE_FILE", release.toString(),
				"CODEX_THREAD_ID", THREAD_ID, "CODEX_HOME", temporary.toString());
			Path project = Files.createDirectories(temporary.resolve("project"));
			// A temporary directory inside a Git work tree must not make CAT add its ignore lines to the project
			Files.writeString(project.resolve(SessionIgnore.FILE_NAME), SessionIgnore.BLOCK, UTF_8);
			CodexRollouts.write(temporary, THREAD_ID, THREAD_ID, project, project);
			try (LiveOutput output = new LiveOutput())
			{
				ByteArrayOutputStream error = new ByteArrayOutputStream();
				FutureTask<Integer> task = new FutureTask<>(() -> CodexRunPart.run(new String[0], new ByteArrayInputStream(
					command.getBytes(UTF_8)), false, OUTSIDE_PROJECT, SHELL, READ_PART, OVERRIDES, environment, output,
					new PrintStream(error, true, UTF_8), Redirect.to(temporary.resolve("command-error").toFile()),
					Yielding.waiting()));
				Thread thread = new Thread(task);
				thread.start();
				try
				{
					requireThat(output.firstLine.await(10, TimeUnit.SECONDS), "arrived").isTrue();
					requireThat(task.isDone(), "childStillRunning").isFalse();
					requireThat(output.text(), "liveOutput").startsWith("first" + EOL);
					Files.writeString(config, "tool_output_token_limit = 100\n");
				}
				finally
				{
					Files.createFile(release);
				}
				int status = task.get(10, TimeUnit.SECONDS);
				requireThat(output.text(), "output").startsWith("first" + EOL + "line-1" + EOL).
					contains("[More output follows: ");
				requireThat(count(output.text(), "first" + EOL), "firstCopies").isEqualTo(1);
				requireThat(status, "status").isEqualTo(0);
				requireThat(error.toString(UTF_8), "error").isEmpty();
			}
		}
	}

	/**
	 * Verifies that run-part streams a complete line without a Codex thread budget and preserves the last-part status.
	 *
	 * @throws IOException if temporary files cannot be created
	 * @throws InterruptedException if the test is interrupted
	 * @throws java.util.concurrent.ExecutionException if the run-part task fails
	 * @throws TimeoutException if the child does not reach either controlled state
	 */
	@Test
	public void streamsFirstLineWithoutThreadBudget() throws IOException, InterruptedException,
		java.util.concurrent.ExecutionException, TimeoutException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path temporary = cleanup.add(Files.createTempDirectory("run-part-test-"));
			Path release = temporary.resolve("release");
			String command = script("printf 'first\\n'; while [ ! -e \"$RELEASE_FILE\" ]; do :; done; " +
				"printf 'second\\n'; exit 5", "[Console]::Out.WriteLine('first'); " +
				"while (-not (Test-Path $env:RELEASE_FILE)) {}; [Console]::Out.WriteLine('second'); exit 5");
			Map<String, String> environment = Map.of("TMPDIR", temporary.toString(), "RELEASE_FILE", release.toString());
			try (LiveOutput output = new LiveOutput())
			{
				ByteArrayOutputStream error = new ByteArrayOutputStream();
				FutureTask<Integer> task = new FutureTask<>(() -> CodexRunPart.run(new String[0], new ByteArrayInputStream(
					command.getBytes(UTF_8)), false, OUTSIDE_PROJECT, SHELL, READ_PART, OVERRIDES, environment, output,
					new PrintStream(error, true, UTF_8), Redirect.to(temporary.resolve("command-error").toFile()),
					Yielding.waiting()));
				new Thread(task).start();
				boolean arrived = output.firstLine.await(10, TimeUnit.SECONDS);
				if (!arrived)
					Files.createFile(release);
				try
				{
					requireThat(arrived, "arrived").isTrue();
					requireThat(task.isDone(), "childStillRunning").isFalse();
				}
				finally
				{
					if (Files.notExists(release))
						Files.createFile(release);
				}
				int status = task.get(10, TimeUnit.SECONDS);
				requireThat(output.text(), "output").startsWith("first" + EOL + "second" + EOL + "[End of ");
				requireThat(count(output.text(), "first" + EOL), "firstCopies").isEqualTo(1);
				requireThat(status, "status").isEqualTo(5);
				requireThat(error.toString(UTF_8), "error").isEmpty();
			}
		}
	}

	/**
	 * Verifies that a command that starts with a byte-order mark, as Windows PowerShell 5.1 prefixes the text that it
	 * pipes, runs and saves the same output as the command without one.
	 *
	 * @throws IOException if the temporary folder cannot be created or read
	 */
	@Test
	public void leadingByteOrderMarkIsIgnored() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path temporary = cleanup.add(Files.createTempDirectory("run-part-test-"));
			String command = script("printf 'out\\n'\nexit 3\n", "Write-Output out\nexit 3\n");

			Call call = runPart("\uFEFF" + command, false, OUTSIDE_PROJECT, Map.of("TMPDIR", temporary.toString()));

			requireThat(call.output(), "output").startsWith("out" + EOL + "[End of ");
			requireThat(call.status(), "status").isEqualTo(3);
			requireThat(call.commandError(), "commandError").isEmpty();
		}
	}

	/**
	 * Verifies that the output of a command is saved in a new, empty {@code output.txt} under {@code TMPDIR} when no
	 * CAT project contains the folder that the command runs in.
	 *
	 * @throws IOException if the temporary folder cannot be created or read
	 */
	@Test
	public void savesOutsideProjectUnderTmpdir() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path temporary = cleanup.add(Files.createTempDirectory("run-part-test-"));
			ByteArrayOutputStream error = new ByteArrayOutputStream();

			Path saved = ACCESS.createSavedOutput(Map.of("TMPDIR", temporary.toString()),
				new PrintStream(error, true, UTF_8), Yielding.waiting(), GitProjects.IGNORING, null, new ArrayList<>()).
				orElseThrow();

			requireThat(saved.getParent().getParent(), "folder").isEqualTo(temporary);
			requireThat(saved.getFileName().toString(), "name").isEqualTo("output.txt");
			requireThat(saved.getParent().getFileName().toString(), "folderName").startsWith("run-part-");
			requireThat(Files.size(saved), "size").isEqualTo(0L);
			requireThat(error.toString(UTF_8), "error").isEmpty();
		}
	}

	/**
	 * Verifies that a saved output that fits in one part is printed whole, ending with the line that names the saved
	 * file and says that it was deleted, that the call exits with the command's exit status, and that the status is
	 * saved next to the output for {@code read-part}.
	 *
	 * @throws IOException if the temporary folder cannot be created or read
	 */
	@Test
	public void lastPartExitsWithCommandStatus() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path temporary = cleanup.add(Files.createTempDirectory("run-part-test-"));
			Map<String, String> environment = Map.of("TMPDIR", temporary.toString());
			Path saved = savedOutput(environment, "out\nerr\n");
			ByteArrayOutputStream output = new ByteArrayOutputStream();
			ByteArrayOutputStream error = new ByteArrayOutputStream();

			int status = ACCESS.printSaved(saved, 3, SHELL, READ_PART, environment, output,
				new PrintStream(error, true, UTF_8));

			requireThat(output.toString(UTF_8), "output").isEqualTo("out\nerr\n[End of " + saved +
				". The file was deleted]\n");
			requireThat(status, "status").isEqualTo(3);
			requireThat(Files.readString(Path.of(saved + ".exit-status")), "exitStatus").isEqualTo("3\n");
			requireThat(error.toString(UTF_8), "error").isEmpty();
		}
	}

	/**
	 * Verifies that the shell receives the command unchanged, including its double quotes and a backslash before a
	 * closing quote.
	 *
	 * @throws IOException if the temporary folder cannot be created
	 */
	@Test
	public void shellReceivesCommandUnchanged() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path temporary = cleanup.add(Files.createTempDirectory("run-part-test-"));

			Call call = runPart(script("printf '%s\\n' \"a \\\"b\\\" c\\\\\"", "Write-Output \"a \"\"b\"\" c\\\""), false,
				OUTSIDE_PROJECT, Map.of("TMPDIR", temporary.toString()));

			requireThat(call.output(), "output").startsWith("a \"b\" c\\" + EOL + "[End of ");
		}
	}

	/**
	 * Verifies that in a Codex thread, the output of a command is saved in the temporary folder of the thread's CAT
	 * session directory in the nearest project that contains the folder that the command runs in, so that it stays
	 * inside the project, and that the session directory's marker is created.
	 *
	 * @throws IOException if the temporary folders cannot be created
	 */
	@Test
	public void savesOutputInSessionTemp() throws IOException
	{
		// Requirement: R-W13
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path project = cleanup.add(Files.createTempDirectory("run-part-test-"));
			Files.createDirectories(project.resolve(".cat"));
			Path folder = Files.createDirectories(project.resolve("src/main"));
			Path temporary = cleanup.add(Files.createTempDirectory("run-part-test-"));
			Path sessionTemp = project.toAbsolutePath().normalize().resolve(".cat/sessions").resolve(THREAD_ID).
				resolve("temp");

			CodexRollouts.write(temporary, THREAD_ID, THREAD_ID, project, folder);
			Optional<Path> saved = ACCESS.createSavedOutput(Map.of("TMPDIR", temporary.toString(),
				"CODEX_THREAD_ID", THREAD_ID, "CODEX_HOME", temporary.toString()), new PrintStream(
				new ByteArrayOutputStream(), true, UTF_8), Yielding.waiting(), GitProjects.IGNORING, null, new ArrayList<>());

			requireThat(saved.orElseThrow().getParent().getParent(), "folder").isEqualTo(sessionTemp);
			requireThat(sessionTemp.resolveSibling("session.json"), "marker").isRegularFile();
		}
	}

	/**
	 * Verifies that a command whose output is saved runs in its folder.
	 *
	 * @throws IOException if the temporary folders cannot be created
	 */
	@Test
	public void commandRunsInItsFolder() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path temporary = cleanup.add(Files.createTempDirectory("run-part-test-")).toRealPath();
			Path folder = Files.createDirectories(temporary.resolve("folder"));

			Call call = runPart(script("pwd", "(Get-Location).Path"), false, folder, Map.of("TMPDIR",
				temporary.toString()));

			// pwd prints the folder's real path, which differs where the temporary folder is a symbolic link, as on macOS
			requireThat(call.output(), "output").startsWith(folder.toRealPath() + EOL + "[End of ");
		}
	}

	/**
	 * Verifies that when {@code run-part} creates the thread's CAT session directory in a Git work tree that does not
	 * ignore it, it adds CAT's lines to the project's {@code .gitignore} and its standard error, which the agent reads,
	 * says that the change is the user's to commit and not the agent's.
	 *
	 * @throws IOException if the temporary folders cannot be created
	 */
	@Test
	public void reportsAddedIgnoreLinesForAgent() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path project = cleanup.add(Files.createTempDirectory("run-part-test-"));
			Files.createDirectories(project.resolve(".cat"));
			Path temporary = cleanup.add(Files.createTempDirectory("run-part-test-"));

			ByteArrayOutputStream error = new ByteArrayOutputStream();

			CodexRollouts.write(temporary, THREAD_ID, THREAD_ID, project, project);
			ACCESS.createSavedOutput(Map.of("TMPDIR", temporary.toString(), "CODEX_THREAD_ID", THREAD_ID,
				"CODEX_HOME", temporary.toString()), new PrintStream(error, true, UTF_8), Yielding.waiting(),
				GitProjects.NOT_IGNORING, null, new ArrayList<>()).orElseThrow();

			requireThat(error.toString(UTF_8), "error").contains("CAT added /.cat/sessions/ to " + project.toAbsolutePath().
				normalize().resolve(".gitignore")).
				contains("Tell the user that this change is theirs to commit; do not stage or commit it.");
			requireThat(Files.readString(project.resolve(".gitignore"), UTF_8), "gitignore").
				endsWith("\n/.cat/sessions/\n");
		}
	}

	/**
	 * Verifies that without {@code CODEX_THREAD_ID} the output is saved under {@code TMPDIR} even inside a CAT project
	 * that holds the shared temporary folder of earlier releases, and that no CAT session directory is created.
	 *
	 * @throws IOException if the temporary folders cannot be created
	 */
	@Test
	public void fallsBackWithoutThreadId() throws IOException
	{
		// Requirement: R-W13
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path project = cleanup.add(Files.createTempDirectory("run-part-test-"));
			Path shared = Files.createDirectories(project.resolve(".cat/work/temp"));
			Path temporary = cleanup.add(Files.createTempDirectory("run-part-test-"));

			Path saved = ACCESS.createSavedOutput(Map.of("TMPDIR", temporary.toString()), new PrintStream(
				new ByteArrayOutputStream(), true, UTF_8), Yielding.waiting(), GitProjects.IGNORING, null,
				new ArrayList<>()).orElseThrow();

			requireThat(saved.getParent().getParent(), "folder").isEqualTo(temporary);
			try (Stream<Path> entries = Files.list(shared))
			{
				requireThat(entries.toList(), "sharedEntries").isEmpty();
			}
			requireThat(Files.exists(project.resolve(".cat/sessions")), "sessionsRootExists").isFalse();
		}
	}

	/**
	 * Verifies that in a Codex thread, output too long for one part ends with the {@code read-part} command that prints
	 * the next part, and that the first part exits with status 0 whatever the command's status. Codex's
	 * {@code config.toml} sets a small output budget so that a short output fills more than one part.
	 *
	 * @throws IOException if the temporary folder cannot be created or the configuration cannot be written
	 */
	@Test
	public void longOutputNamesNextPart() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path temporary = cleanup.add(Files.createTempDirectory("run-part-test-"));
			Map<String, String> environment = Map.of("TMPDIR", temporary.toString(), "CODEX_THREAD_ID", THREAD_ID,
				"CODEX_HOME", temporary.toString());
			int overflowLines = setSmallBudget(temporary.resolve("config.toml"));
			Path project = Files.createDirectories(temporary.resolve("project"));
			CodexRollouts.write(temporary, THREAD_ID, THREAD_ID, project, project);
			StringBuilder lines = new StringBuilder();
			for (int line = 1; line <= overflowLines; ++line)
				lines.append(line).append('\n');
			Path saved = savedOutput(environment, lines.toString());
			ByteArrayOutputStream output = new ByteArrayOutputStream();

			int status = ACCESS.printSaved(saved, 4, SHELL, READ_PART, environment, output,
				new PrintStream(new ByteArrayOutputStream(), true, UTF_8));

			requireThat(output.toString(UTF_8), "output").startsWith("1\n2\n3\n").
				matches("(?s).*\\[More output follows: [0-9]+ of the output's [0-9]+ bytes remain, in at least [0-9]+ " +
					"more parts?\\. To read the next part, run: " +
					Pattern.quote(SHELL.command(READ_PART.toString())) + " .+[/\\\\]output\\.txt[\"']* [1-9][0-9]*]\n");
			requireThat(status, "status").isEqualTo(0);
			requireThat(Files.readString(Path.of(saved + ".exit-status")), "exitStatus").isEqualTo("4\n");
		}
	}

	/**
	 * Verifies that the command reads no input, so that it cannot wait for input that never comes.
	 *
	 * @throws IOException if the temporary folder cannot be created
	 */
	@Test
	public void commandReadsNoInput() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path temporary = cleanup.add(Files.createTempDirectory("run-part-test-"));

			Call call = runPart(script("cat; echo done", "[Console]::In.ReadToEnd() | Out-Null; 'done'"), false,
				OUTSIDE_PROJECT, Map.of("TMPDIR", temporary.toString()));

			requireThat(call.output(), "output").startsWith("done" + EOL + "[End of ");
			requireThat(call.status(), "status").isEqualTo(0);
		}
	}

	/**
	 * Verifies that the command runs with the caller's locale, which the launcher saved before it changed the locale of
	 * the JVM.
	 *
	 * @throws IOException if the temporary folder cannot be created
	 */
	@Test
	public void commandRunsInCallerLocale() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path temporary = cleanup.add(Files.createTempDirectory("run-part-test-"));
			Map<String, String> environment = Map.of("TMPDIR", temporary.toString(), "LC_CTYPE", "C.UTF-8",
				"CAT_CALLER_LC_ALL", "+C", "CAT_CALLER_LC_CTYPE", "-");

			Call call = runPart(script("printf '%s|%s|%s\\n' \"${LC_ALL-unset}\" \"${LC_CTYPE-unset}\" " +
				"\"${CAT_CALLER_LC_ALL-unset}\"", variables("LC_ALL", "LC_CTYPE", "CAT_CALLER_LC_ALL")), false,
				OUTSIDE_PROJECT, environment);

			requireThat(call.output(), "output").startsWith("C|unset|unset" + EOL);
		}
	}

	/**
	 * Verifies that a command that runs in a POSIX shell finds {@code rg} among the plugin's {@code run-part} overrides
	 * before the caller's {@code PATH}, and that the command is told which file saves its output, so that the override
	 * can tell whether it writes straight into that file. The overrides are POSIX scripts without an extension, so a
	 * command that runs in PowerShell finds the caller's {@code rg} instead: PowerShell resolves a command to a file
	 * without an extension that comes first on the {@code PATH}, and hands a file that it cannot run to the program
	 * that Windows associates with the file. {@code run-part} cuts the lines of a PowerShell search itself.
	 *
	 * @throws IOException if the temporary files cannot be written
	 */
	@Test
	public void findsRipgrepOverrideOnlyInPosixShell() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path temporary = cleanup.add(Files.createTempDirectory("run-part-test-")).toAbsolutePath();
			Path plugin = temporary.resolve("plugin");
			Path overrides = Files.createDirectories(plugin.resolve("bin/run-part-overrides"));
			Path override = overrides.resolve("rg");
			writeExecutable(override, "#!/bin/sh\n");
			Path caller = Files.createDirectories(temporary.resolve("caller"));
			Path callerRipgrep;
			Path expected;
			if (SHELL == CommandShell.POWERSHELL)
			{
				callerRipgrep = caller.resolve("rg.cmd");
				Files.writeString(callerRipgrep, "@exit /b 0\r\n");
				expected = callerRipgrep;
			}
			else
			{
				callerRipgrep = caller.resolve("rg");
				writeExecutable(callerRipgrep, "#!/bin/sh\n");
				expected = override;
			}
			String path = caller + File.pathSeparator + Path.of("/usr/bin").toAbsolutePath() + File.pathSeparator +
				Path.of("/bin").toAbsolutePath();
			Map<String, String> environment = new HashMap<>(Map.of("TMPDIR", temporary.toString(), "PATH", path));
			// PowerShell finds a program by its name without an extension only with an extension that PATHEXT lists
			if (SHELL == CommandShell.POWERSHELL)
				environment.put("PATHEXT", ".COM;.EXE;.BAT;.CMD");

			Call call = runPart(script("printf '%s|%s\\n' \"$(command -v rg)\" \"${CAT_RUN_PART_OUTPUT-unset}\"",
				"Write-Output \"$((Get-Command -Name rg).Source)|$env:CAT_RUN_PART_OUTPUT\""), false, OUTSIDE_PROJECT,
				plugin.resolve("bin").resolve(SHELL.launcher("read-part")), overrides, environment);

			Matcher lastPart = LAST_PART.matcher(call.output());
			requireThat(lastPart.find(), "lastPart").withContext(call.error(), "error").isTrue();
			requireThat(call.output(), "output").startsWith(expected + "|" + lastPart.group("path") + EOL);
		}
	}

	/**
	 * Verifies that PowerShell runs a command that is one {@code rg} search with the arguments that cut each line to its
	 * first 500 bytes, and that all 300 lines that the search prints and its exit status reach the caller.
	 *
	 * @throws IOException if the temporary files cannot be written
	 */
	@Test
	public void powerShellSearchPrintsEveryLine() throws IOException
	{
		if (SHELL != CommandShell.POWERSHELL)
			throw new SkipException("A POSIX shell runs the plugin's rg override, which Bats tests");
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path temporary = cleanup.add(Files.createTempDirectory("run-part-test-")).toAbsolutePath();
			Path caller = Files.createDirectories(temporary.resolve("caller"));
			Files.writeString(caller.resolve("rg.cmd"),
				"@echo %*\r\n@for /l %%i in (1,1,300) do @echo match %%i\r\n@exit /b 1\r\n");
			// The caller's rg.cmd runs in cmd.exe, which Windows finds through the system folders
			Map<String, String> environment = new HashMap<>();
			for (String name : List.of("SystemRoot", "ComSpec"))
			{
				String value = System.getenv(name);
				if (value != null)
					environment.put(name, value);
			}
			environment.put("PATH", caller + File.pathSeparator + System.getenv("PATH"));
			environment.put("PATHEXT", ".COM;.EXE;.BAT;.CMD");
			environment.put("TMPDIR", temporary.toString());

			Call call = runPart("rg -n needle", false, OUTSIDE_PROJECT, environment);
			requireThat(call.output(), "output").startsWith("--max-columns=500 --max-columns-preview -n needle" +
				EOL + "match 1" + EOL + "match 2" + EOL).contains("match 300" + EOL);
			requireThat(call.status(), "status").withContext(call.output(), "output").isEqualTo(1);
		}
	}

	/**
	 * Verifies that {@code run-part} finds no file to save the output in when it cannot create the folder that would
	 * hold it, as in a read-only sandbox, so that the command runs without {@code run-part}, and that the reasons name
	 * the failed creation, after the missing thread ID when there is no thread, without a line on standard error.
	 * Outside a Codex thread the folder's parent is {@code TMPDIR}; in a Codex thread inside a CAT project it is the
	 * project's {@code .cat/sessions}. Each of them is a regular file here, so no folder can be created inside it
	 * whatever the user's permissions.
	 *
	 * @throws IOException if the temporary files cannot be written
	 */
	@Test
	public void unsavableOutputHasNoFile() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path temporary = cleanup.add(Files.createTempDirectory("run-part-test-"));
			Path file = Files.writeString(temporary.resolve("file"), "");
			Path project = Files.createDirectories(temporary.resolve("project"));
			Files.createDirectories(project.resolve(".cat"));
			Files.writeString(project.resolve(".cat/sessions"), "");
			ByteArrayOutputStream error = new ByteArrayOutputStream();
			PrintStream errorStream = new PrintStream(error, true, UTF_8);

			List<String> outsideReasons = new ArrayList<>();
			Optional<Path> outside = ACCESS.createSavedOutput(Map.of("TMPDIR",
				file.resolve("temp").toString()), errorStream, Yielding.waiting(), GitProjects.IGNORING, null,
				outsideReasons);
			CodexRollouts.write(temporary, THREAD_ID, THREAD_ID, project, project);
			List<String> sessionReasons = new ArrayList<>();
			Optional<Path> session = ACCESS.createSavedOutput(Map.of("TMPDIR", temporary.toString(),
				"CODEX_THREAD_ID", THREAD_ID, "CODEX_HOME", temporary.toString()), errorStream, Yielding.waiting(),
				GitProjects.IGNORING, null, sessionReasons);

			requireThat(outside, "outside").isEmpty();
			requireThat(outsideReasons, "outsideReasons").size().isEqualTo(2);
			requireThat(outsideReasons.getFirst(), "outsideReasons.getFirst()").isEqualTo("CODEX_THREAD_ID is not set");
			requireThat(outsideReasons.getLast(), "outsideReasons.getLast()").
				matches("[A-Za-z]+Exception: " + Pattern.quote(file.toString()) + ".*");
			requireThat(session, "session").isEmpty();
			requireThat(sessionReasons, "sessionReasons").size().isEqualTo(1);
			requireThat(sessionReasons.getFirst(), "sessionReasons.getFirst()").
				matches("[A-Za-z]+Exception: " + Pattern.quote(project.resolve(".cat/sessions").toString()) + ".*");
			requireThat(error.toString(UTF_8), "error").isEmpty();
		}
	}

	/**
	 * Verifies that when {@code run-part} cannot save the output, a real command's standard output and standard error
	 * reach the caller's unchanged, the command is not told of a saved output, the output ends with the line that says
	 * why it was not saved, and the call exits with the command's exit status.
	 *
	 * @throws IOException if the temporary files cannot be written
	 */
	@Test
	public void unsavableOutputPassesThrough() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path temporary = cleanup.add(Files.createTempDirectory("run-part-test-"));
			Path file = Files.writeString(temporary.resolve("file"), "");
			String command = script("printf 'out|%s\\n' \"${CAT_RUN_PART_OUTPUT-unset}\"\necho err >&2\nexit 3\n",
				"Write-Output \"out|$(if ($null -eq $env:CAT_RUN_PART_OUTPUT) { 'unset' } else { 'set' })\"\n" +
					"[Console]::Error.WriteLine('err')\nexit 3\n");

			Map<String, String> environment = Map.of("TMPDIR", file.resolve("temp").toString());

			Call call = runPart(command, false, OUTSIDE_PROJECT, environment);

			// The output's last line cuts the reasons that a long temporary folder's path makes too long for it, so check the
			// folder in the uncut reasons, then that the output ends with the line built from them
			List<String> reasons = new ArrayList<>();
			ACCESS.createSavedOutput(environment, new PrintStream(new ByteArrayOutputStream(), true, UTF_8),
				Yielding.waiting(), GitProjects.IGNORING, null, reasons);
			requireThat(reasons.getFirst(), "reasons.getFirst()").isEqualTo("CODEX_THREAD_ID is not set");
			requireThat(reasons.getLast(), "reasons.getLast()").contains(file.toString());
			requireThat(call.output(), "output").withContext(call.error(), "error").
				startsWith("out|unset" + EOL).
				endsWith("\n" + ACCESS.unsavedEnd(true, reasons));
			requireThat(call.commandError(), "commandError").isEqualTo("err" + EOL);
			requireThat(call.error(), "error").isEmpty();
			requireThat(call.status(), "status").isEqualTo(3);
		}
	}

	/**
	 * Verifies that when {@code run-part} cannot save the output, it copies the command's standard output unchanged
	 * and ends it with the line {@code [End of output. Not saved: <reasons>]} on a line of its own, with the reasons
	 * separated by {@code ; }: after a standard output that does not end with a line feed, a line feed comes first, and
	 * a command that writes no standard output gives only that line.
	 *
	 * @throws IOException if the output cannot be copied
	 */
	@Test
	public void unsavableOutputEndsWithLine() throws IOException
	{
		ByteArrayOutputStream unfinished = new ByteArrayOutputStream();
		boolean unfinishedEndsWithLine = ACCESS.copyOutput(new ByteArrayInputStream("a\nb".getBytes(UTF_8)),
			unfinished);
		List<String> reasons = List.of("CODEX_THREAD_ID is not set", "AccessDeniedException: /tmp");
		String end = NOT_SAVED + "CODEX_THREAD_ID is not set; AccessDeniedException: /tmp]\n";
		unfinished.write(ACCESS.unsavedEnd(unfinishedEndsWithLine, reasons).getBytes(UTF_8));
		requireThat(unfinished.toString(UTF_8), "unfinished").isEqualTo("a\nb\n" + end);

		ByteArrayOutputStream finished = new ByteArrayOutputStream();
		boolean finishedEndsWithLine = ACCESS.copyOutput(new ByteArrayInputStream("a\nb\n".getBytes(UTF_8)), finished);
		finished.write(ACCESS.unsavedEnd(finishedEndsWithLine, reasons).getBytes(UTF_8));
		requireThat(finished.toString(UTF_8), "finished").isEqualTo("a\nb\n" + end);

		ByteArrayOutputStream empty = new ByteArrayOutputStream();
		boolean emptyEndsWithLine = ACCESS.copyOutput(new ByteArrayInputStream(new byte[0]), empty);
		empty.write(ACCESS.unsavedEnd(emptyEndsWithLine, reasons).getBytes(UTF_8));
		requireThat(empty.toString(UTF_8), "empty").isEqualTo(end);
	}

	/**
	 * Verifies that a command whose output cannot be saved runs in the folder and environment that it would run in if
	 * the output were saved: the caller's locale is restored and, in a POSIX shell, the plugin's {@code run-part}
	 * overrides come first on its {@code PATH}.
	 *
	 * @throws IOException if the temporary files cannot be written
	 */
	@Test
	public void unsavableOutputKeepsCommandEnvironment() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path temporary = cleanup.add(Files.createTempDirectory("run-part-test-")).toRealPath();
			Path file = Files.writeString(temporary.resolve("file"), "");
			Path folder = Files.createDirectories(temporary.resolve("folder"));
			String path = Path.of("/usr/bin").toAbsolutePath() + File.pathSeparator + Path.of("/bin").toAbsolutePath();
			Map<String, String> environment = Map.of("TMPDIR", file.resolve("temp").toString(), "PATH", path,
				"LC_CTYPE", "C.UTF-8", "CAT_CALLER_LC_ALL", "+C", "CAT_CALLER_LC_CTYPE", "-");
			String expected = "C|unset|unset";
			if (SHELL == CommandShell.POSIX)
				expected += "|" + OVERRIDES + File.pathSeparator + path;

			// PowerShell may add its own folder to PATH, so only the POSIX command prints it
			Call call = runPart(script("pwd; printf '%s|%s|%s|%s\\n' \"${LC_ALL-unset}\" \"${LC_CTYPE-unset}\" " +
				"\"${CAT_CALLER_LC_ALL-unset}\" \"$PATH\"", "(Get-Location).Path; " +
				variables("LC_ALL", "LC_CTYPE", "CAT_CALLER_LC_ALL")), false, folder, environment);

			// pwd prints the folder's real path, which differs where the temporary folder is a symbolic link, as on macOS
			requireThat(call.output(), "output").withContext(call.error(), "error").
				startsWith(folder.toRealPath() + EOL + expected + EOL);
		}
	}

	/**
	 * Verifies that a PowerShell command that is one {@code rg} search runs with each line cut to its first 500 bytes
	 * only when its output is saved: when its output cannot be saved it runs as written, without the line width that
	 * applies to a saved search, as it would without {@code run-part}. Other commands, and a search in a POSIX shell,
	 * run as written.
	 */
	@Test
	public void unsavableSearchIsNotLimited()
	{
		String search = "rg -n needle";

		requireThat(ACCESS.commandToRun(search, CommandShell.POWERSHELL, true), "saved").
			isEqualTo("rg --max-columns=500 --max-columns-preview -n needle");
		requireThat(ACCESS.commandToRun(search, CommandShell.POWERSHELL, false), "unsaved").isEqualTo(search);
		requireThat(ACCESS.commandToRun(search, CommandShell.POSIX, true), "posix").isEqualTo(search);
		requireThat(ACCESS.commandToRun("Get-ChildItem", CommandShell.POWERSHELL, true), "other").
			isEqualTo("Get-ChildItem");
	}

	/**
	 * Verifies that a call without a command prints how to use {@code run-part} and saves nothing.
	 *
	 * @throws IOException if the temporary folder cannot be created or listed
	 */
	@Test
	public void blankCommandIsUsageError() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path temporary = cleanup.add(Files.createTempDirectory("run-part-test-"));
			for (Call call : List.of(runPart(" \n\t\n", false, OUTSIDE_PROJECT, Map.of("TMPDIR", temporary.toString())),
				runPart("echo typed", true, OUTSIDE_PROJECT, Map.of("TMPDIR", temporary.toString()))))
			{
				requireThat(call.status(), "status").isEqualTo(2);
				requireThat(call.output(), "output").isEmpty();
				requireThat(call.error(), "error").isEqualTo(SHELL.runPartUsage() + EOL);
			}
			try (Stream<Path> files = Files.list(temporary))
			{
				requireThat(files.toList(), "files").isEmpty();
			}
		}
	}

	/**
	 * Verifies that the line that ends unsaved output is one line of at most 300 characters: each line feed, carriage
	 * return and other control character in a reason becomes a space, each reason is trimmed, and reasons too long for
	 * the line are cut, ending with {@code ...} before the closing bracket.
	 */
	@Test
	public void unsavedEndIsOneBoundedLine()
	{
		requireThat(ACCESS.unsavedEnd(true, List.of(" first\nsecond\r\nthird\tend\u0000 ")), "multiLine").
			isEqualTo(NOT_SAVED + "first second  third end]\n");

		String cut = ACCESS.unsavedEnd(true, List.of("first\nline", "x".repeat(400)));
		requireThat(cut, "cut").startsWith(NOT_SAVED + "first line; xxx").endsWith("x...]\n").
			length().isEqualTo(MAXIMUM_UNSAVED_END_LENGTH + 1);

		String fits = "y".repeat(MAXIMUM_UNSAVED_END_LENGTH - NOT_SAVED.length() - 1);
		requireThat(ACCESS.unsavedEnd(true, List.of(fits)), "fits").isEqualTo(NOT_SAVED + fits + "]\n");
	}

	/**
	 * Verifies that a {@code --project} that names a project holding the thread's CAT session directory saves the
	 * output there when the Codex home holds no {@code sessions} folder, so that no rollout names the project, and that
	 * the output ends with the line of a saved output's last part.
	 *
	 * @throws IOException if the temporary folders cannot be created
	 */
	@Test
	public void projectArgumentSavesWithoutRollout() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path temporary = cleanup.add(Files.createTempDirectory("run-part-test-"));
			Path codexHome = Files.createDirectories(temporary.resolve("codex-home"));
			Path project = Files.createDirectories(temporary.resolve("project"));
			Path sessionTemp = project.toAbsolutePath().normalize().resolve(".cat/sessions").resolve(THREAD_ID).
				resolve("temp");
			Files.createDirectories(sessionTemp.getParent());

			Call call = runPart(new String[]{"--project", project.toString()}, script("printf 'out\\n'",
				"Write-Output out"), OUTSIDE_PROJECT, Map.of("TMPDIR", temporary.toString(), "CODEX_THREAD_ID", THREAD_ID,
				"CODEX_HOME", codexHome.toString()));

			Matcher lastPart = LAST_PART.matcher(call.output());
			requireThat(lastPart.find(), "lastPart").withContext(call.output(), "output").
				withContext(call.error(), "error").isTrue();
			requireThat(call.output(), "output").startsWith("out" + EOL + "[End of ");
			requireThat(Path.of(lastPart.group("path")).getParent().getParent(), "folder").isEqualTo(sessionTemp);
			requireThat(call.error(), "error").isEmpty();
			requireThat(call.status(), "status").isEqualTo(0);
		}
	}

	/**
	 * Verifies that when the thread's session {@code temp} folder is a link, {@code run-part} names the removed link on
	 * standard error and not in the command's output.
	 *
	 * @throws IOException if the temporary folders cannot be created
	 */
	@Test
	public void removedLinkIsNamedOnStandardError() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path temporary = cleanup.add(Files.createTempDirectory("run-part-test-")).toRealPath();
			Path codexHome = Files.createDirectories(temporary.resolve("codex-home"));
			Path project = Files.createDirectories(temporary.resolve("project"));
			Path session = Files.createDirectories(project.resolve(".cat/sessions").resolve(THREAD_ID));
			Path outside = Files.createDirectory(temporary.resolve("outside"));
			Path link = Files.createSymbolicLink(session.resolve("temp"), outside);

			Call call = runPart(new String[]{"--project", project.toString()}, script("printf 'out\\n'",
				"Write-Output out"), OUTSIDE_PROJECT, Map.of("TMPDIR", temporary.toString(), "CODEX_THREAD_ID", THREAD_ID,
				"CODEX_HOME", codexHome.toString()));

			requireThat(call.error(), "error").contains("CAT removed a link at " + link);
			requireThat(call.output(), "output").startsWith("out" + EOL + "[End of ").
				doesNotContain("CAT removed a link");
			requireThat(Files.isSymbolicLink(link), "isSymbolicLink").isFalse();
		}
	}

	/**
	 * Verifies that when reading the Codex home's {@code sessions} folder is denied, the output cannot be saved for
	 * the reason {@code AccessDeniedException: <folder>}, while a {@code --project} that names a project holding the
	 * thread's CAT session directory saves the output there without reading that folder.
	 *
	 * @throws IOException if the temporary folders cannot be created or their permissions cannot be changed
	 */
	@Test
	public void unreadableSessionsFolder() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path temporary = cleanup.add(Files.createTempDirectory("run-part-test-"));
			if (!Files.getFileStore(temporary).supportsFileAttributeView(PosixFileAttributeView.class))
				throw new SkipException("The file system of " + temporary + " has no POSIX permissions to deny reading");
			Path project = Files.createDirectories(temporary.resolve("project"));
			Path sessionTemp = project.toAbsolutePath().normalize().resolve(".cat/sessions").resolve(THREAD_ID).
				resolve("temp");
			Files.createDirectories(sessionTemp.getParent());
			CodexRollouts.write(temporary, THREAD_ID, THREAD_ID, project, project);
			Path sessions = temporary.resolve("sessions");
			Map<String, String> environment = Map.of("TMPDIR", temporary.toString(), "CODEX_THREAD_ID", THREAD_ID,
				"CODEX_HOME", temporary.toString());
			Files.setPosixFilePermissions(sessions, Set.of());
			try
			{
				requireThat(Files.getPosixFilePermissions(sessions), "permissions").isEmpty();
				if (Files.isReadable(sessions))
				{
					throw new SkipException("The test runs with a privilege that reads " + sessions + " whatever its " +
						"permissions");
				}
				List<String> deniedReasons = new ArrayList<>();
				Optional<Path> denied = ACCESS.createSavedOutput(environment, new PrintStream(new ByteArrayOutputStream(),
					true, UTF_8), Yielding.waiting(), GitProjects.IGNORING, null, deniedReasons);
				List<String> namedReasons = new ArrayList<>();
				Optional<Path> named = ACCESS.createSavedOutput(environment, new PrintStream(new ByteArrayOutputStream(),
					true, UTF_8), Yielding.waiting(), GitProjects.IGNORING, project, namedReasons);

				requireThat(denied, "denied").isEmpty();
				requireThat(deniedReasons, "deniedReasons").
					isEqualTo(List.of("AccessDeniedException: " + sessions.toAbsolutePath().normalize()));
				requireThat(named.orElseThrow().getParent().getParent(), "folder").isEqualTo(sessionTemp);
				requireThat(namedReasons, "namedReasons").isEmpty();
			}
			finally
			{
				// The cleanup scope can delete the folder only after its owner may list it again
				Files.setPosixFilePermissions(sessions, PosixFilePermissions.fromString("rwx------"));
			}
		}
	}

	/**
	 * Verifies that a {@code --project} that does not hold the thread's CAT session directory, because the folder has
	 * none or the path is a file, is ignored, so that the output is saved in the project that the thread's rollout
	 * names, with nothing created in the ignored folder.
	 *
	 * @throws IOException if the temporary folders cannot be created
	 */
	@Test
	public void refusedProjectUsesRollout() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path temporary = cleanup.add(Files.createTempDirectory("run-part-test-"));
			Path recorded = Files.createDirectories(temporary.resolve("recorded"));
			Path sessionTemp = recorded.toAbsolutePath().normalize().resolve(".cat/sessions").resolve(THREAD_ID).
				resolve("temp");
			Path withoutSession = Files.createDirectories(temporary.resolve("without-session"));
			Path file = Files.writeString(temporary.resolve("file"), "");
			CodexRollouts.write(temporary, THREAD_ID, THREAD_ID, recorded, recorded);

			for (Path refused : List.of(withoutSession, file))
			{
				List<String> reasons = new ArrayList<>();
				Optional<Path> saved = ACCESS.createSavedOutput(Map.of("TMPDIR", temporary.toString(),
					"CODEX_THREAD_ID", THREAD_ID, "CODEX_HOME", temporary.toString()), new PrintStream(
					new ByteArrayOutputStream(), true, UTF_8), Yielding.waiting(), GitProjects.IGNORING, refused, reasons);

				requireThat(saved.orElseThrow().getParent().getParent(), "folder").isEqualTo(sessionTemp);
				requireThat(reasons, "reasons").isEmpty();
			}
			requireThat(Files.exists(withoutSession.resolve(".cat")), "createdInRefusedProject").isFalse();
		}
	}

	/**
	 * Verifies that a {@code --project} that does not hold the thread's CAT session directory, because the folder has
	 * none or the path is a file, gives the first reason why the output is not saved when the thread has no rollout
	 * either: the reason names the ignored directory, and the rollout lookup's refusal follows it, without a line on
	 * standard error.
	 *
	 * @throws IOException if the temporary folders cannot be created
	 */
	@Test
	public void refusedProjectWithoutRolloutIsReported() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path temporary = cleanup.add(Files.createTempDirectory("run-part-test-"));
			Path withoutSession = Files.createDirectories(temporary.resolve("without-session"));
			Path file = Files.writeString(temporary.resolve("file"), "");
			Map<Path, String> refusals = Map.of(
				withoutSession, withoutSession.resolve(".cat/sessions").resolve(THREAD_ID) + " does not exist",
				file, file + " is not a folder");

			for (Map.Entry<Path, String> refusal : refusals.entrySet())
			{
				List<String> reasons = new ArrayList<>();
				ByteArrayOutputStream error = new ByteArrayOutputStream();
				Optional<Path> saved = ACCESS.createSavedOutput(Map.of("TMPDIR", temporary.toString(),
					"CODEX_THREAD_ID", THREAD_ID, "CODEX_HOME", temporary.toString()), new PrintStream(error, true, UTF_8),
					Yielding.waiting(), GitProjects.IGNORING, refusal.getKey(), reasons);

				requireThat(saved, "saved").isEmpty();
				requireThat(reasons, "reasons").size().isEqualTo(2);
				requireThat(reasons.getFirst(), "reasons.getFirst()").
					isEqualTo("--project ignored: " + refusal.getValue());
				requireThat(reasons.getLast(), "reasons.getLast()").startsWith("CAT found no record of ").
					contains(THREAD_ID);
				requireThat(error.toString(UTF_8), "error").isEmpty();
			}
		}
	}

	/**
	 * Verifies that a thread whose rollout cannot be found, because the Codex home holds none or more than one, gives
	 * the rollout lookup's refusal as the reason why the output is not saved, without a line on standard error.
	 *
	 * @throws IOException if the temporary folders cannot be created
	 */
	@Test
	public void missingOrRepeatedRolloutIsReported() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path temporary = cleanup.add(Files.createTempDirectory("run-part-test-"));
			Path withoutRollout = Files.createDirectories(temporary.resolve("without-rollout"));
			Path withTwo = Files.createDirectories(temporary.resolve("with-two"));
			Path project = Files.createDirectories(temporary.resolve("project"));
			Path rollout = CodexRollouts.write(withTwo, THREAD_ID, THREAD_ID, project, project);
			Path other = Files.createDirectories(withTwo.resolve("sessions/2026/11/29")).
				resolve("rollout-2026-11-29T12-00-00-" + THREAD_ID + ".jsonl");
			Files.copy(rollout, other);
			Map<Path, String> refusals = Map.of(
				withoutRollout, "CAT found no record of ",
				withTwo, "CAT found more than one record of ");

			for (Map.Entry<Path, String> refusal : refusals.entrySet())
			{
				List<String> reasons = new ArrayList<>();
				ByteArrayOutputStream error = new ByteArrayOutputStream();
				Optional<Path> saved = ACCESS.createSavedOutput(Map.of("TMPDIR", temporary.toString(),
					"CODEX_THREAD_ID", THREAD_ID, "CODEX_HOME", refusal.getKey().toString()), new PrintStream(error, true,
					UTF_8), Yielding.waiting(), GitProjects.IGNORING, null, reasons);

				requireThat(saved, "saved").isEmpty();
				requireThat(reasons, "reasons").size().isEqualTo(1);
				requireThat(reasons.getFirst(), "reasons.getFirst()").startsWith(refusal.getValue()).contains(THREAD_ID).
					contains(refusal.getKey().toAbsolutePath().normalize().toString());
				requireThat(ACCESS.unsavedEnd(true, reasons), "end").startsWith(NOT_SAVED + refusal.getValue()).
					endsWith("]\n").length().isLessThanOrEqualTo(MAXIMUM_UNSAVED_END_LENGTH + 1);
				requireThat(error.toString(UTF_8), "error").isEmpty();
			}
		}
	}

	/**
	 * Verifies that a path that the platform cannot represent, in the Codex home's variable or in {@code --project},
	 * gives the reason {@code InvalidPathException: <message>}, with the path's control character replaced in the line
	 * that ends the output, and that a path that the platform represents is the project.
	 *
	 * @throws IOException if the temporary folder cannot be created
	 */
	@Test
	public void invalidPathIsReported() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path temporary = cleanup.add(Files.createTempDirectory("run-part-test-"));
			String invalid = "invalid\u0000path";
			String message = invalidPathMessage(invalid).replace('\u0000', ' ');

			List<String> homeReasons = new ArrayList<>();
			Optional<Path> saved = ACCESS.createSavedOutput(Map.of("TMPDIR", temporary.toString(), "CODEX_THREAD_ID",
				THREAD_ID, "CODEX_HOME", invalid), new PrintStream(new ByteArrayOutputStream(), true, UTF_8),
				Yielding.waiting(), GitProjects.IGNORING, null, homeReasons);
			List<String> projectReasons = new ArrayList<>();
			Optional<Path> project = ACCESS.projectArgument(invalid, projectReasons);

			requireThat(saved, "saved").isEmpty();
			requireThat(ACCESS.unsavedEnd(true, homeReasons), "homeEnd").
				isEqualTo(NOT_SAVED + "InvalidPathException: " + message + "]\n");
			requireThat(project, "project").isEmpty();
			requireThat(ACCESS.unsavedEnd(true, projectReasons), "projectEnd").
				isEqualTo(NOT_SAVED + "--project ignored: InvalidPathException: " + message + "]\n");
			requireThat(ACCESS.projectArgument(temporary.toString(), new ArrayList<>()), "valid").
				isEqualTo(Optional.of(temporary));
		}
	}

	/**
	 * Verifies that an argument that {@code run-part} does not take, a {@code --project} without a directory, and an
	 * argument after the directory are each reported on a line that names the problem, followed by how to use
	 * {@code run-part}, with exit status 2 and nothing run or saved.
	 *
	 * @throws IOException if the temporary folder cannot be created or listed
	 */
	@Test
	public void unsupportedArgumentIsUsageError() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path temporary = cleanup.add(Files.createTempDirectory("run-part-test-"));
			Map<List<String>, String> problems = Map.of(
				List.of("--other"), "unknown argument --other",
				List.of("--project"), "--project needs a directory after it",
				List.of("--project", " "), "--project needs a directory, but the text after it is blank",
				List.of("--project", "/work", "extra"), "unexpected argument extra after --project /work");

			for (Map.Entry<List<String>, String> problem : problems.entrySet())
			{
				Call call = runPart(problem.getKey().toArray(String[]::new), script("echo ran", "Write-Output ran"),
					OUTSIDE_PROJECT, Map.of("TMPDIR", temporary.toString()));

				requireThat(call.status(), "status").isEqualTo(2);
				requireThat(call.output(), "output").isEmpty();
				requireThat(call.error(), "error").
					isEqualTo("run-part: " + problem.getValue() + EOL + SHELL.runPartUsage() + EOL);
			}
			try (Stream<Path> files = Files.list(temporary))
			{
				requireThat(files.toList(), "files").isEmpty();
			}
		}
	}

	/**
	 * Returns the message of the exception that converting text that names no path on this platform throws.
	 *
	 * @param text the text
	 * @return the message
	 */
	private static String invalidPathMessage(String text)
	{
		try
		{
			Path.of(text);
		}
		catch (InvalidPathException e)
		{
			return e.getMessage();
		}
		throw new AssertionError("The platform accepts the path " + text);
	}

	/**
	 * Returns the form of a command for the shell that runs it on this platform.
	 *
	 * @param posix the command for a POSIX shell
	 * @param powerShell the command for PowerShell
	 * @return the command
	 */
	private static String script(String posix, String powerShell)
	{
		if (SHELL == CommandShell.POWERSHELL)
			return powerShell;
		return posix;
	}

	/**
	 * Counts non-overlapping occurrences of a literal in a string.
	 *
	 * @param text the searched text
	 * @param wanted the literal to count
	 * @return the occurrence count
	 */
	private static int count(String text, String wanted)
	{
		int result = 0;
		for (int index = text.indexOf(wanted); index >= 0; index = text.indexOf(wanted, index + wanted.length()))
			++result;
		return result;
	}

	/**
	 * Receives live output and signals when the first line arrives.
	 */
	private static final class LiveOutput extends ByteArrayOutputStream
	{
		private final CountDownLatch firstLine = new CountDownLatch(1);

		/**
		 * Records one output byte and signals the first complete line.
		 *
		 * @param value the byte
		 */
		@Override
		public void write(int value)
		{
			synchronized (this)
			{
				super.write(value);
				if (toString(UTF_8).startsWith("first" + EOL))
					firstLine.countDown();
			}
		}

		@Override
		public void write(byte[] bytes, int offset, int length)
		{
			synchronized (this)
			{
				super.write(bytes, offset, length);
				if (toString(UTF_8).startsWith("first" + EOL))
					firstLine.countDown();
			}
		}

		/**
		 * Returns the output as UTF-8 text.
		 *
		 * @return the output
		 */
		String text()
		{
			synchronized (this)
			{
				return toString(UTF_8);
			}
		}
	}

	/**
	 * Returns a file in which {@code run-part} saves a command's output, holding output that the test supplies in place
	 * of a command's.
	 *
	 * @param environment the environment, whose {@code TMPDIR} holds the file
	 * @param content     the command's output
	 * @return the file
	 * @throws IOException if the file cannot be created or written
	 */
	private static Path savedOutput(Map<String, String> environment, String content) throws IOException
	{
		Path saved = ACCESS.createSavedOutput(environment, new PrintStream(new ByteArrayOutputStream(),
			true, UTF_8), Yielding.waiting(), GitProjects.IGNORING, null, new ArrayList<>()).orElseThrow();
		return Files.writeString(saved, content, UTF_8);
	}

	/**
	 * Sets Codex's tool output budget so low that an output fills more than one part, yet high enough that a part holds
	 * lines besides the line that ends it. That line names the saved output by its path, so both the budget and the
	 * number of lines that overflow it grow with the length of the path of the folder that holds the saved output.
	 *
	 * @param config Codex's {@code config.toml}, directly in the test's temporary folder, below which the output is saved
	 * @return a number of lines at which output that prints its line number on each line fills more than one part
	 * @throws IOException if the configuration cannot be written
	 */
	private static int setSmallBudget(Path config) throws IOException
	{
		int pathBytes = config.getParent().toString().getBytes(UTF_8).length;
		// A token is 4 bytes, so a part has room for the path more than once, even where JSON escapes its separators
		Files.writeString(config, "tool_output_token_limit = " + (250 + pathBytes) + "\n");
		return 200 + pathBytes;
	}

	/**
	 * Returns a PowerShell command that prints environment variables on one line, separated by {@code |}, with
	 * {@code unset} for each variable that is unset.
	 *
	 * @param names the names of the variables
	 * @return the command
	 */
	private static String variables(String... names)
	{
		StringJoiner values = new StringJoiner("|", "Write-Output \"", "\"");
		for (String name : names)
			values.add("$(if ($null -eq $env:" + name + ") { 'unset' } else { $env:" + name + " })");
		return values.toString();
	}

	/**
	 * Runs {@code run-part}.
	 *
	 * @param command the command on standard input
	 * @param terminal {@code true} if standard input is a terminal
	 * @param workingDirectory the folder that the command runs in
	 * @param environment the environment
	 * @return the call's streams and exit status
	 * @throws IOException if the file of the command's own standard error cannot be created, read or removed
	 */
	private static Call runPart(String command, boolean terminal, Path workingDirectory,
		Map<String, String> environment) throws IOException
	{
		return runPart(new String[0], command, terminal, workingDirectory, READ_PART, OVERRIDES, environment);
	}

	/**
	 * Runs {@code run-part} with arguments, with standard input that is not a terminal.
	 *
	 * @param args             the arguments
	 * @param command          the command on standard input
	 * @param workingDirectory the folder that the command runs in
	 * @param environment      the environment
	 * @return the call's streams and exit status
	 * @throws IOException if the file of the command's own standard error cannot be created, read or removed
	 */
	private static Call runPart(String[] args, String command, Path workingDirectory, Map<String, String> environment)
		throws IOException
	{
		return runPart(args, command, false, workingDirectory, READ_PART, OVERRIDES, environment);
	}

	/**
	 * Runs {@code run-part} from a plugin's {@code bin} folder, without arguments.
	 *
	 * @param command the command on standard input
	 * @param terminal {@code true} if standard input is a terminal
	 * @param workingDirectory the folder that the command runs in
	 * @param readPart the path of the plugin's {@code read-part} launcher
	 * @param overrides the folder of the programs that the command finds before the caller's {@code PATH}
	 * @param environment the environment
	 * @return the call's streams and exit status
	 * @throws IOException if the file of the command's own standard error cannot be created, read or removed
	 */
	private static Call runPart(String command, boolean terminal, Path workingDirectory, Path readPart,
		Path overrides, Map<String, String> environment) throws IOException
	{
		return runPart(new String[0], command, terminal, workingDirectory, readPart, overrides, environment);
	}

	/**
	 * Runs {@code run-part} from a plugin's {@code bin} folder. The command's own standard error, which reaches the
	 * caller only when {@code run-part} cannot save the output, goes to a file that this call reads back.
	 *
	 * @param args the arguments
	 * @param command the command on standard input
	 * @param terminal {@code true} if standard input is a terminal
	 * @param workingDirectory the folder that the command runs in
	 * @param readPart the path of the plugin's {@code read-part} launcher
	 * @param overrides the folder of the programs that the command finds before the caller's {@code PATH}
	 * @param environment the environment
	 * @return the call's streams and exit status
	 * @throws IOException if the file of the command's own standard error cannot be created, read or removed
	 */
	private static Call runPart(String[] args, String command, boolean terminal, Path workingDirectory,
		Path readPart, Path overrides, Map<String, String> environment) throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path streams = cleanup.add(Files.createTempDirectory("run-part-streams-"));
			Path commandError = streams.resolve("stderr");
			ByteArrayOutputStream output = new ByteArrayOutputStream();
			ByteArrayOutputStream error = new ByteArrayOutputStream();
			int status = CodexRunPart.run(args, new ByteArrayInputStream(command.getBytes(UTF_8)), terminal,
				workingDirectory, SHELL, readPart, overrides, environment, output, new PrintStream(error, true, UTF_8),
				Redirect.to(commandError.toFile()), Yielding.waiting());
			return new Call(output.toString(UTF_8), error.toString(UTF_8), status, readIfPresent(commandError));
		}
	}

	/**
	 * Returns a file's text.
	 *
	 * @param file the file
	 * @return the file's text, or an empty string if the file does not exist
	 * @throws IOException if the file cannot be read
	 */
	private static String readIfPresent(Path file) throws IOException
	{
		if (Files.notExists(file))
			return "";
		return Files.readString(file);
	}

	/**
	 * Writes a POSIX script that every user may run.
	 *
	 * @param path    the script's path
	 * @param content the script
	 * @throws IOException if the script cannot be written
	 */
	private static void writeExecutable(Path path, String content) throws IOException
	{
		Files.writeString(path, content);
		requireThat(path.toFile().setExecutable(true, false), "executable").isTrue();
	}

	/**
	 * The streams and exit status of one call.
	 *
	 * @param output the standard output of {@code run-part}
	 * @param error the standard error of {@code run-part}
	 * @param status the exit status
	 * @param commandError the command's own standard error, which reaches the caller only when {@code run-part} cannot
	 *   save the output
	 */
	private record Call(String output, String error, int status, String commandError)
	{
		/**
		 * Creates a call.
		 *
		 * @param output the standard output of {@code run-part}
		 * @param error the standard error of {@code run-part}
		 * @param status the exit status
		 * @param commandError the command's own standard error
		 */
		private Call
		{
			assert output != null;
			assert error != null;
			assert commandError != null;
		}
	}
}
