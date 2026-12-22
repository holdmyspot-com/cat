package com.holdmyspot.cat.claude.runner.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static java.nio.charset.StandardCharsets.UTF_8;

import com.holdmyspot.cat.claude.installer.ClaudeWriteGrants.Launch;
import com.holdmyspot.cat.claude.runner.ClaudeWriteProbe;
import com.holdmyspot.cat.common.ExecutableFiles;
import com.holdmyspot.cat.common.Platform;
import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.WritabilityProbe.Result;
import com.holdmyspot.cat.common.WriteProbeCommand;
import com.holdmyspot.cat.common.WriteProbeResult;
import com.holdmyspot.cat.common.fakes.test.ExecutableScripts;
import com.holdmyspot.cat.common.fakes.test.ManualClock;
import com.holdmyspot.cat.common.fakes.test.Yielding;
import com.holdmyspot.cat.common.runner.fakes.test.FakeHarnessCli;
import com.holdmyspot.cat.common.secrets.ExecutableFilesSecrets;
import com.holdmyspot.cat.common.test.NpmInstalls;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;
import org.testng.annotations.Test;
import tools.jackson.databind.json.JsonMapper;

/**
 * Verifies the write test of a Claude Code session, which has Claude Code run the write-probe command through its
 * Bash tool. The only double is the {@code claude} program, which prints what the real program prints; no model is
 * called.
 */
public final class ClaudeWriteTestTest
{
	private static final String CALL = "toolu_01";
	private final JsonMapper json = JsonMapper.builder().build();

	/**
	 * Creates the test.
	 */
	public ClaudeWriteTestTest()
	{
	}

	/**
	 * Verifies that a Bash result that reports a created file gives the folder as one that a command can write, for
	 * each folder that the result names.
	 *
	 * @throws IOException if a fixture cannot be written
	 */
	@Test
	public void createdFilesMakeFoldersWritable() throws IOException
	{
		// Requirement: R-I58
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = new Fixture(cleanup);
			Path first = fixture.folder("first");
			Path second = fixture.folder("second");
			List<Path> folders = List.of(first, second);
			ClaudeDouble claude = fixture.claude().init().calls(CALL, "Bash", command(fixture, folders)).
				result(CALL, results(created(first), created(second)), false).ends("Both folders are writable.");

			Map<Path, Result> answers = fixture.test(claude, folders);

			requireThat(answers, "answers").isEqualTo(Map.of(first, Result.Created.INSTANCE,
				second, Result.Created.INSTANCE));
		}
	}

	/**
	 * Verifies that a Bash result that reports a refused create gives the folder as one that a command cannot write, with
	 * the operating system's reason, and that it does so beside a folder that is writable.
	 *
	 * @throws IOException if a fixture cannot be written
	 */
	@Test
	public void refusedWritesDropFolders() throws IOException
	{
		// Requirement: R-I58
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = new Fixture(cleanup);
			Path writable = fixture.folder("writable");
			Path refused = fixture.folder("refused");
			List<Path> folders = List.of(writable, refused);
			ClaudeDouble claude = fixture.claude().init().calls(CALL, "Bash", command(fixture, folders)).
				result(CALL, results(created(writable), new WriteProbeResult.Refused(refused.toString(),
					"Read-only file system")), false).ends("Done.");

			Map<Path, Result> answers = fixture.test(claude, folders);

			requireThat(answers, "answers").isEqualTo(Map.of(writable, Result.Created.INSTANCE,
				refused, new Result.Refused("Read-only file system")));
		}
	}

	/**
	 * Verifies that the answer comes from the Bash call's result and not from what the model says: a model that
	 * claims that every folder is writable, after a result that refused one, gets the refusal; and a model that
	 * answers in words, without a Bash call, leaves every folder untested and says why.
	 *
	 * @throws IOException if a fixture cannot be written
	 */
	@Test
	public void readsTheResultAndNotTheModelsWords() throws IOException
	{
		// Requirement: R-I58
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = new Fixture(cleanup);
			Path folder = fixture.folder("folder");
			List<Path> folders = List.of(folder);
			ClaudeDouble contradicted = fixture.claude().init().calls(CALL, "Bash", command(fixture, folders)).
				result(CALL, results(new WriteProbeResult.Refused(folder.toString(), "Permission denied")), false).
				says("The probe created a file in " + folder + ", so it is writable.").
				ends("{\"folder\":\"" + folder + "\",\"result\":\"created\"}");
			Map<Path, Result> refused = fixture.test(contradicted, folders);

			ClaudeDouble silent = fixture.claude().init().
				says("I ran the write test and it created a file in " + folder + ".").ends("Created.");
			Map<Path, Result> untested = fixture.test(silent, folders);

			requireThat(refused, "refused").isEqualTo(Map.of(folder, new Result.Refused("Permission denied")));
			Result.CouldNotRun cause = (Result.CouldNotRun) untested.get(folder);
			requireThat(cause.cause(), "cause").contains("Bash");
		}
	}

	/**
	 * Verifies that a Bash call that is not the write-probe command is not believed, even when its result looks like the
	 * command's output, so that a model that substitutes another command cannot settle a folder.
	 *
	 * @throws IOException if a fixture cannot be written
	 */
	@Test
	public void ignoresAnotherCommand() throws IOException
	{
		// Requirement: R-I58
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = new Fixture(cleanup);
			Path folder = fixture.folder("folder");
			List<Path> folders = List.of(folder);
			ClaudeDouble claude = fixture.claude().init().calls(CALL, "Bash", "echo done").
				result(CALL, results(created(folder)), false).ends("Done.");

			Map<Path, Result> answers = fixture.test(claude, folders);

			Result.CouldNotRun cause = (Result.CouldNotRun) answers.get(folder);
			requireThat(cause.cause(), "cause").contains("write-probe");
		}
	}

	/**
	 * Verifies that a Bash call through another tool name is not the test: a call of a tool that is not Bash, with the
	 * right command, gives no answer.
	 *
	 * @throws IOException if a fixture cannot be written
	 */
	@Test
	public void ignoresAnotherTool() throws IOException
	{
		// Requirement: R-I58
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = new Fixture(cleanup);
			Path folder = fixture.folder("folder");
			List<Path> folders = List.of(folder);
			ClaudeDouble claude = fixture.claude().init().calls(CALL, "Task", command(fixture, folders)).
				result(CALL, results(created(folder)), false).ends("Done.");

			Map<Path, Result> answers = fixture.test(claude, folders);

			requireThat(answers.get(folder), "answer").isInstanceOf(Result.CouldNotRun.class);
		}
	}

	/**
	 * Verifies that a Bash result that is an error, as when Claude Code's sandbox fails to start or a permission is
	 * refused, leaves every folder untested and names the error.
	 *
	 * @throws IOException if a fixture cannot be written
	 */
	@Test
	public void errorResultLeavesFoldersUntested() throws IOException
	{
		// Requirement: R-I58
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = new Fixture(cleanup);
			Path folder = fixture.folder("folder");
			List<Path> folders = List.of(folder);
			String report = "Sandbox is enabled but failed to initialize: bwrap is missing. Sandboxing is disabled " +
				"for the rest of this session; restart to retry.";
			ClaudeDouble claude = fixture.claude().init().calls(CALL, "Bash", command(fixture, folders)).
				result(CALL, report, true).ends("Done.");

			Map<Path, Result> answers = fixture.test(claude, folders);

			Result.CouldNotRun cause = (Result.CouldNotRun) answers.get(folder);
			requireThat(cause.cause(), "cause").contains("Sandbox is enabled but failed to initialize");
		}
	}

	/**
	 * Verifies that a Bash result that is not the write-probe command's output leaves the folders untested, and that a
	 * folder that the output leaves out is untested while the others take their answers.
	 *
	 * @throws IOException if a fixture cannot be written
	 */
	@Test
	public void incompleteOutputLeavesFoldersUntested() throws IOException
	{
		// Requirement: R-I58
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = new Fixture(cleanup);
			Path answered = fixture.folder("answered");
			Path missing = fixture.folder("missing");
			List<Path> folders = List.of(answered, missing);
			ClaudeDouble partial = fixture.claude().init().calls(CALL, "Bash", command(fixture, folders)).
				result(CALL, results(created(answered)), false).ends("Done.");
			Map<Path, Result> partialAnswers = fixture.test(partial, folders);

			ClaudeDouble garbled = fixture.claude().init().calls(CALL, "Bash", command(fixture, folders)).
				result(CALL, "bash: write-probe: command not found", false).ends("Done.");
			Map<Path, Result> garbledAnswers = fixture.test(garbled, folders);

			requireThat(partialAnswers.get(answered), "answered").isEqualTo(Result.Created.INSTANCE);
			requireThat(partialAnswers.get(missing), "missing").isInstanceOf(Result.CouldNotRun.class);
			for (Path folder : folders)
			{
				Result.CouldNotRun cause = (Result.CouldNotRun) garbledAnswers.get(folder);
				requireThat(cause.cause(), "cause").contains("write-probe");
			}
		}
	}

	/**
	 * Verifies that a program that cannot start leaves every folder untested and names the program and the reason.
	 *
	 * @throws IOException if a fixture cannot be written
	 */
	@Test
	public void failedStartLeavesFoldersUntested() throws IOException
	{
		// Requirement: R-I58
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = new Fixture(cleanup);
			Path folder = fixture.folder("folder");
			Path missing = fixture.root().resolve("no-such-claude");
			ClaudeWriteProbe test = fixture.test(missing, Duration.ofSeconds(30));

			Map<Path, Result> answers = test.test(List.of(folder));

			Result.CouldNotRun cause = (Result.CouldNotRun) answers.get(folder);
			requireThat(cause.cause(), "cause").contains("start").contains(missing.toString());
		}
	}

	/**
	 * Verifies that a Claude Code that npm installed on Windows starts as the native program that its shim starts, and
	 * that the placeholder that npm's package leaves when its install script did not run is not started and leaves the
	 * folders untested, naming the placeholder and how to reinstall.
	 *
	 * @throws IOException if a fixture cannot be written
	 */
	@Test
	public void npmClaudeStartsItsNativeProgram() throws IOException
	{
		// Requirement: R-I62
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = new Fixture(cleanup);
			Path folder = fixture.folder("folder");
			Path commands = fixture.root().resolve("npm");
			NpmInstalls.Claude claude = NpmInstalls.claude(commands, commands.resolve("node_modules"),
				Platform.WINDOWS_X64, true);
			AtomicReference<ProcessBuilder> request = new AtomicReference<>();
			ExecutableFiles executables = ExecutableFilesSecrets.getExecutableFilesAccess().create(() -> {},
				new ManualClock(Instant.EPOCH), builder ->
				{
					request.set(builder);
					throw new IOException("not started");
				});
			ClaudeWriteProbe shim = new ClaudeWriteProbe(claude.command(), fixture.project(), Map.of(),
				fixture.launch, fixture.writeProbe(), json, executables, Yielding.waiting(), Duration.ofSeconds(30));

			Result.CouldNotRun notStarted = (Result.CouldNotRun) shim.test(List.of(folder)).get(folder);

			requireThat(notStarted.cause(), "notStarted").contains("not started");
			requireThat(request.get().command().getFirst(), "program").isEqualTo(claude.program().toString());

			Path placeholderCommands = fixture.root().resolve("placeholder");
			NpmInstalls.Claude placeholder = NpmInstalls.claude(placeholderCommands,
				placeholderCommands.resolve("node_modules"), Platform.current(), false);
			request.set(null);
			ClaudeWriteProbe refused = new ClaudeWriteProbe(placeholder.command(), fixture.project(), Map.of(),
				fixture.launch, fixture.writeProbe(), json, executables, Yielding.waiting(), Duration.ofSeconds(30));

			Result.CouldNotRun cause = (Result.CouldNotRun) refused.test(List.of(folder)).get(folder);

			requireThat(cause.cause(), "cause").contains("could not start").
				contains(placeholder.program().toRealPath().toString()).contains("install script");
			requireThat(request.get(), "request").isNull();
		}
	}

	/**
	 * Verifies that a program that exits with a failure status and no Bash call leaves the folders untested and gives
	 * the status and what the program printed.
	 *
	 * @throws IOException if a fixture cannot be written
	 */
	@Test
	public void failedRunLeavesFoldersUntested() throws IOException
	{
		// Requirement: R-I58
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = new Fixture(cleanup);
			Path folder = fixture.folder("folder");
			ClaudeDouble claude = fixture.claude().prints("Error: not logged in").exits(3);

			Map<Path, Result> answers = fixture.test(claude, List.of(folder));

			Result.CouldNotRun cause = (Result.CouldNotRun) answers.get(folder);
			requireThat(cause.cause(), "cause").contains("3").contains("not logged in");
		}
	}

	/**
	 * Verifies that a program that does not end within the time that it is given is stopped and leaves the folders
	 * untested, naming the time.
	 *
	 * @throws IOException if a fixture cannot be written
	 */
	@Test
	public void hangingProgramLeavesFoldersUntested() throws IOException
	{
		// Requirement: R-I58
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = new Fixture(cleanup);
			Path folder = fixture.folder("folder");
			ClaudeWriteProbe test = fixture.test(fixture.claude().hangs().write(), Duration.ofMillis(300));

			Map<Path, Result> answers = test.test(List.of(folder));

			Result.CouldNotRun cause = (Result.CouldNotRun) answers.get(folder);
			requireThat(cause.cause(), "cause").contains("did not end");
		}
	}

	/**
	 * Verifies that a Bash result that the program wrote, and that nothing had read when the program's time ran out,
	 * still answers the test.
	 *
	 * @throws IOException if a fixture cannot be written
	 */
	@Test
	public void keepsUnreadResultAtTimeLimit() throws IOException
	{
		// Requirement: R-I58
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = new Fixture(cleanup);
			Path folder = fixture.folder("folder");
			List<Path> folders = List.of(folder);
			ClaudeDouble claude = fixture.claude().init().calls(CALL, "Bash", command(fixture, folders)).
				result(CALL, results(created(folder)), false);
			try (FakeHarnessCli running = new FakeHarnessCli(_ ->
			{
			}))
			{
				running.keepRunningWhenInputCloses();
				running.leaveUnread(claude.lines().toArray(String[]::new));
				ExecutableFiles executables = ExecutableFilesSecrets.getExecutableFilesAccess().create(Thread::yield,
					Clock.systemUTC(), _ -> running);
				ClaudeWriteProbe probe = new ClaudeWriteProbe(claude.write(), fixture.project(), fixture.environment(),
					fixture.launch, fixture.writeProbe(), json, executables, Yielding.waiting(), Duration.ofMillis(20));

				requireThat(probe.test(folders), "answers").isEqualTo(Map.of(folder, Result.Created.INSTANCE));
			}
		}
	}

	/**
	 * Verifies that a Bash result that arrived settles the folders, and that the files that the command left are
	 * deleted, when Claude Code does not exit after it is stopped.
	 *
	 * @throws IOException if a fixture cannot be written
	 */
	@Test(timeOut = 20_000)
	public void keepsResultWhenClaudeDoesNotExit() throws IOException
	{
		// Requirement: R-I58
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = new Fixture(cleanup);
			Path folder = fixture.folder("folder");
			List<Path> folders = List.of(folder);
			String name = WriteProbeCommand.NAME_PREFIX + "0123456789abcdef0123456789abcdef";
			Path left = Files.createFile(folder.resolve(name));
			ClaudeDouble claude = fixture.claude().init().calls(CALL, "Bash", command(fixture, folders)).
				result(CALL, results(new WriteProbeResult.Created(folder.toString(), name, false)), false);
			try (FakeHarnessCli running = new FakeHarnessCli(_ ->
			{
			}))
			{
				running.keepRunningWhenInputCloses();
				running.surviveStops();
				running.emit(claude.lines().toArray(String[]::new));
				ExecutableFiles executables = ExecutableFilesSecrets.getExecutableFilesAccess().create(Thread::yield,
					Clock.systemUTC(), _ -> running);
				ClaudeWriteProbe probe = new ClaudeWriteProbe(claude.write(), fixture.project(), fixture.environment(),
					fixture.launch, fixture.writeProbe(), json, executables, Yielding.waiting(), Duration.ofSeconds(10));

				try
				{
					requireThat(probe.test(folders), "answers").isEqualTo(Map.of(folder, Result.Created.INSTANCE));
					requireThat(Files.exists(left), "leftExists").isFalse();
				}
				finally
				{
					// Closing waits for the child to exit, which no stop makes it do
					running.exit();
				}
			}
		}
	}

	/**
	 * Verifies that the answer is taken, and the program stopped, as soon as the Bash call has returned, so that the
	 * model's last turn is not waited for and does not cost anything.
	 *
	 * @throws IOException if a fixture cannot be written
	 */
	@Test
	public void stopsClaudeOnceTheBashCallReturned() throws IOException
	{
		// Requirement: R-I58
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = new Fixture(cleanup);
			Path folder = fixture.folder("folder");
			List<Path> folders = List.of(folder);
			ClaudeDouble claude = fixture.claude().init().calls(CALL, "Bash", command(fixture, folders)).
				result(CALL, results(created(folder)), false).hangsAfterOutput();
			ClaudeWriteProbe probe = fixture.test(claude.write(), Duration.ofSeconds(20));

			long start = System.nanoTime();
			Map<Path, Result> answers = probe.test(folders);
			Duration elapsed = Duration.ofNanos(System.nanoTime() - start);

			requireThat(answers, "answers").isEqualTo(Map.of(folder, Result.Created.INSTANCE));
			requireThat(elapsed.compareTo(Duration.ofSeconds(10)) < 0, "elapsedUnder10Seconds").isTrue();
		}
	}

	/**
	 * Verifies that the program runs in the session's project folder, with the environment that it is given and the
	 * options that decide the session's settings, so that it runs in the session's sandbox; and that it is asked to run
	 * the write-probe command, in Bash only, and sent that request on its standard input.
	 *
	 * @throws IOException if a fixture cannot be written
	 */
	@Test
	public void startsClaudeAsTheSessionIsStarted() throws IOException
	{
		// Requirement: R-I58
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = new Fixture(cleanup);
			Path folder = fixture.folder("folder");
			List<Path> folders = List.of(folder);
			Launch launch = new Launch(List.of("/extra/one", "/extra/two"), Optional.of("/settings/extra.json"),
				Optional.of(Set.of("user")), List.of("WebFetch"), true);
			ClaudeDouble claude = fixture.claude().init().calls(CALL, "Bash", command(fixture, folders)).
				result(CALL, results(created(folder)), false).ends("Done.");
			fixture.launch = launch;

			fixture.test(claude, folders);

			String arguments = Files.readString(claude.arguments(), UTF_8);
			for (String expected : List.of("-p", "--output-format", "stream-json", "--verbose", "--tools", "Bash",
				"--add-dir", "/extra/one", "/extra/two", "--settings", "/settings/extra.json", "--setting-sources",
				"user", "--disallowedTools", "WebFetch", "--restricted"))
			{
				requireThat(arguments, "arguments").contains(expected);
			}
			requireThat(Files.readString(claude.input(), UTF_8), "input").contains(command(fixture, folders));
			requireThat(Files.readString(claude.value(), UTF_8).strip(), "value").isEqualTo("given");
			Path ranIn = Path.of(Files.readString(claude.directory(), UTF_8).strip());
			requireThat(ranIn.toRealPath(), "ranIn").isEqualTo(fixture.project().toRealPath());
		}
	}

	/**
	 * Verifies that the program is started with the cheapest model of Claude Code, the {@code haiku} alias, which
	 * writes the same files as any other model would.
	 *
	 * @throws IOException if a fixture cannot be written
	 */
	@Test
	public void usesTheCheapestModel() throws IOException
	{
		// Requirement: R-I58
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = new Fixture(cleanup);
			Path folder = fixture.folder("folder");
			List<Path> folders = List.of(folder);
			ClaudeDouble claude = fixture.claude().init().calls(CALL, "Bash", command(fixture, folders)).
				result(CALL, results(created(folder)), false).ends("Done.");

			fixture.test(claude, folders);

			List<String> arguments = claude.recordedArguments();
			int option = arguments.indexOf("--model");
			requireThat(option, "option").isGreaterThanOrEqualTo(0);
			requireThat(arguments.get(option + 1), "model").isEqualTo("haiku");
		}
	}

	/**
	 * Verifies that a session whose settings refuse the model leaves every folder untested and names what Claude Code
	 * said, which names the model, whether the program ends with a failure status or with success.
	 *
	 * @throws IOException if a fixture cannot be written
	 */
	@Test
	public void refusedModelLeavesFoldersUntested() throws IOException
	{
		// Requirement: R-I58
		String report = "There's an issue with the selected model (haiku). It may not exist or you may not have " +
			"access to it.";
		for (int status : List.of(0, 1))
		{
			try (TemporaryDirectories cleanup = new TemporaryDirectories())
			{
				Fixture fixture = new Fixture(cleanup);
				Path folder = fixture.folder("folder");
				ClaudeDouble claude = fixture.claude().init().says(report).fails(report).exits(status);

				Map<Path, Result> answers = fixture.test(claude, List.of(folder));

				Result.CouldNotRun cause = (Result.CouldNotRun) answers.get(folder);
				requireThat(cause.cause(), "cause").contains("selected model (haiku)").
					contains("may not have access");
			}
		}
	}

	/**
	 * Verifies that a session whose command line holds none of the options that decide its settings gets none of them in
	 * the program's command line, so that the program loads the settings that the session loads.
	 *
	 * @throws IOException if a fixture cannot be written
	 */
	@Test
	public void addsNoOptionThatTheSessionLacks() throws IOException
	{
		// Requirement: R-I58
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = new Fixture(cleanup);
			Path folder = fixture.folder("folder");
			List<Path> folders = List.of(folder);
			ClaudeDouble claude = fixture.claude().init().calls(CALL, "Bash", command(fixture, folders)).
				result(CALL, results(created(folder)), false).ends("Done.");

			fixture.test(claude, folders);

			String arguments = Files.readString(claude.arguments(), UTF_8);
			for (String unexpected : List.of("--add-dir", "--settings", "--setting-sources", "--disallowedTools",
				"--restricted"))
			{
				requireThat(arguments, "arguments").doesNotContain(unexpected);
			}
		}
	}

	/**
	 * Verifies that a file that the write-probe command created and could not delete is deleted by the code that starts
	 * the test, which runs outside the sandbox.
	 *
	 * @throws IOException if a fixture cannot be written
	 */
	@Test
	public void deletesFilesThatTheCommandLeft() throws IOException
	{
		// Requirement: R-I58
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = new Fixture(cleanup);
			Path folder = fixture.folder("folder");
			List<Path> folders = List.of(folder);
			String name = WriteProbeCommand.NAME_PREFIX + "0123456789abcdef0123456789abcdef";
			Path left = Files.createFile(folder.resolve(name));
			ClaudeDouble claude = fixture.claude().init().calls(CALL, "Bash", command(fixture, folders)).
				result(CALL, results(new WriteProbeResult.Created(folder.toString(), name, false)), false).
				ends("Done.");

			Map<Path, Result> answers = fixture.test(claude, folders);

			requireThat(answers.get(folder), "answer").isEqualTo(Result.Created.INSTANCE);
			requireThat(Files.exists(left), "leftExists").isFalse();
		}
	}

	/**
	 * Verifies the command that the model is asked to run: it gives the write-probe command each folder on its own
	 * line of standard input, with a quote in a folder's name quoted for the shell.
	 *
	 * @throws IOException if a fixture cannot be written
	 */
	@Test
	public void commandPassesFoldersOnStandardInput() throws IOException
	{
		// Requirement: R-I58
		Path probe = Path.of("/plugin/bin/write-probe");
		String command = ClaudeWriteProbe.command(probe, List.of(Path.of("/a/b"), Path.of("/it's")));
		if (!Platform.current().isWindows())
		{
			requireThat(command, "command").
				isEqualTo("printf '%s\\n' '/a/b' '/it'\\''s' | '/plugin/bin/write-probe' --stdin");
		}
	}

	/**
	 * Verifies that the command that the model is asked to run, run by a shell, starts the write-probe command with
	 * {@code --stdin} and gives it the folders on its standard input, and that the write-probe command, given that
	 * input and argument, tests the folders. The launcher is a script that records what it is given.
	 *
	 * @throws IOException if a fixture cannot be written
	 * @throws InterruptedException if the wait for the shell is interrupted
	 */
	@Test
	@SuppressWarnings("PMD.CloseResource")
	public void shellStartsWriteProbeWithStandardInput() throws IOException, InterruptedException
	{
		// Requirement: R-I58
		if (Platform.current().isWindows())
			return;
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = new Fixture(cleanup);
			Path first = fixture.folder("it's first");
			Path second = fixture.folder("second");
			Path arguments = fixture.root().resolve("arguments.txt");
			Path input = fixture.root().resolve("input.txt");
			Path launcher = Files.createDirectory(fixture.root().resolve("bin")).resolve("write-probe");
			// The shell runs the script, so nothing retries a start that Linux refuses because a process that another
			// test forked still holds the script open
			ExecutableScripts.write(launcher,
				"#!/bin/sh\nprintf '%s\\n' \"$@\" > '" + arguments + "'\ncat > '" + input + "'\n");
			String command = ClaudeWriteProbe.command(launcher, List.of(first, second));

			Process shell = new ProcessBuilder("sh", "-c", command).redirectErrorStream(true).start();
			String shellOutput = new String(shell.getInputStream().readAllBytes(), UTF_8);
			int exit = shell.waitFor();

			requireThat(exit, "exit").withContext(shellOutput, "shellOutput").isEqualTo(0);
			requireThat(Files.readString(arguments, UTF_8), "arguments").isEqualTo("--stdin\n");
			requireThat(Files.readString(input, UTF_8), "input").isEqualTo(first + "\n" + second + "\n");
			ByteArrayOutputStream output = new ByteArrayOutputStream();
			try (PrintStream printed = new PrintStream(output, true, UTF_8))
			{
				int status = WriteProbeCommand.run(List.of(Files.readString(arguments, UTF_8).strip()),
					new ByteArrayInputStream(Files.readAllBytes(input)), printed, printed, json);
				requireThat(status, "status").isEqualTo(0);
			}
			List<WriteProbeResult> results = WriteProbeResult.parse(json, output.toString(UTF_8));
			requireThat(results.stream().map(WriteProbeResult::folder).toList(), "folders").
				isEqualTo(List.of(first.toString(), second.toString()));
			requireThat(results.stream().allMatch(WriteProbeResult.Created.class::isInstance), "allCreated").isTrue();
		}
	}

	/**
	 * Verifies that a folder whose name holds a line break, which one line of standard input cannot carry, is left
	 * untested with the reason, while the other folders are tested.
	 *
	 * @throws IOException if a fixture cannot be written
	 */
	@Test
	public void folderWithLineBreakIsUntested() throws IOException
	{
		// Requirement: R-I58
		if (Platform.current().isWindows())
			return;
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = new Fixture(cleanup);
			Path plain = fixture.folder("plain");
			Path broken = fixture.root().resolve("broken\nname");
			ClaudeDouble claude = fixture.claude().init().calls(CALL, "Bash", command(fixture, List.of(plain))).
				result(CALL, results(created(plain)), false).ends("Done.");

			Map<Path, Result> answers = fixture.test(claude, List.of(plain, broken));

			requireThat(answers.get(plain), "plain").isEqualTo(Result.Created.INSTANCE);
			Result.CouldNotRun cause = (Result.CouldNotRun) answers.get(broken);
			requireThat(cause.cause(), "cause").contains("line break");
		}
	}

	/**
	 * Returns the command that the program is asked to run.
	 *
	 * @param fixture the test's fixture
	 * @param folders the folders to test
	 * @return the command
	 */
	private String command(Fixture fixture, List<Path> folders)
	{
		return ClaudeWriteProbe.command(fixture.writeProbe(), folders);
	}

	/**
	 * Returns the result that the write-probe command prints for a folder in which it created and deleted a file.
	 *
	 * @param folder the folder
	 * @return the result
	 */
	private WriteProbeResult created(Path folder)
	{
		return new WriteProbeResult.Created(folder.toString(), WriteProbeCommand.NAME_PREFIX +
			"0123456789abcdef0123456789abcdef", true);
	}

	/**
	 * Returns what the write-probe command prints for results.
	 *
	 * @param results the results
	 * @return the output, one line for each result
	 */
	private String results(WriteProbeResult... results)
	{
		List<String> lines = new ArrayList<>();
		for (WriteProbeResult result : results)
			lines.add(result.toLine(json));
		return String.join("\n", lines);
	}

	/**
	 * The folders and collaborators of one test.
	 */
	private final class Fixture
	{
		private final Path root;
		private final Path project;
		Launch launch = new Launch(List.of(), Optional.empty(), Optional.empty(), List.of(), false);

		/**
		 * Creates the folders of a test.
		 *
		 * @param cleanup deletes the folders when the test ends
		 * @throws IOException if a folder cannot be created
		 */
		Fixture(TemporaryDirectories cleanup) throws IOException
		{
			root = cleanup.add(Files.createTempDirectory("cat-claude-write-test-"));
			project = Files.createDirectory(root.resolve("project"));
		}

		/**
		 * Returns the folder that holds the test's files.
		 *
		 * @return the folder
		 */
		Path root()
		{
			return root;
		}

		/**
		 * Returns the session's project folder.
		 *
		 * @return the folder
		 */
		Path project()
		{
			return project;
		}

		/**
		 * Returns the path of the write-probe command.
		 *
		 * @return the path
		 */
		Path writeProbe()
		{
			return root.resolve("bin").resolve("write-probe");
		}

		/**
		 * Creates a folder to test.
		 *
		 * @param name the folder's name
		 * @return the folder
		 * @throws IOException if the folder cannot be created
		 */
		Path folder(String name) throws IOException
		{
			return Files.createDirectory(root.resolve(name));
		}

		/**
		 * Creates a double of the {@code claude} program.
		 *
		 * @return the double
		 * @throws IOException if its folder cannot be created
		 */
		ClaudeDouble claude() throws IOException
		{
			return new ClaudeDouble(Files.createTempDirectory(root, "claude-"));
		}

		/**
		 * Returns the environment of the double: the value that it records, the search path that the shell script or
		 * batch file needs to find its tools, and the Windows system folder that the batch file needs.
		 *
		 * @return the environment
		 */
		private Map<String, String> environment()
		{
			Map<String, String> environment = new HashMap<>();
			environment.put("CAT_DOUBLE_VALUE", "given");
			String path = System.getenv("PATH");
			if (path != null)
				environment.put("PATH", path);
			String systemRoot = System.getenv("SystemRoot");
			if (systemRoot != null)
				environment.put("SystemRoot", systemRoot);
			return environment;
		}

		/**
		 * Creates the write test.
		 *
		 * @param claude  the program to start
		 * @param timeout how long the program may run
		 * @return the test
		 */
		ClaudeWriteProbe test(Path claude, Duration timeout)
		{
			return new ClaudeWriteProbe(claude, project, environment(), launch, writeProbe(), json,
				Yielding.executableFiles(), Yielding.waiting(), timeout);
		}

		/**
		 * Writes the double and runs the write test with it.
		 *
		 * @param claude  the double
		 * @param folders the folders to test
		 * @return the answers
		 * @throws IOException if the double cannot be written
		 */
		Map<Path, Result> test(ClaudeDouble claude, List<Path> folders) throws IOException
		{
			return test(claude.write(), Duration.ofSeconds(30)).test(folders);
		}
	}
}
