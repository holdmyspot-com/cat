package com.holdmyspot.cat.claude.runner.test;

import com.holdmyspot.cat.common.fakes.test.RetiredNames;
import com.holdmyspot.cat.common.fakes.test.TestJvmScope;

import static java.nio.charset.StandardCharsets.UTF_8;
import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.claude.policy.ClaudeCommandSession;
import com.holdmyspot.cat.claude.test.ClaudeTranscripts;
import com.holdmyspot.cat.claude.runner.ClaudeRunner;
import com.holdmyspot.cat.claude.runner.ClaudeRunnerCli;
import com.holdmyspot.cat.common.Pause;
import com.holdmyspot.cat.common.Platform;
import com.holdmyspot.cat.common.SessionHarness;
import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.ToolScope;
import com.holdmyspot.cat.common.fakes.test.GitProjects;
import com.holdmyspot.cat.common.fakes.test.ManualClock;
import com.holdmyspot.cat.common.fakes.test.Yielding;
import com.holdmyspot.cat.common.git.Git;
import com.holdmyspot.cat.common.optimizer.inventory.Sha256;
import com.holdmyspot.cat.common.runner.AuthenticationOptions;
import com.holdmyspot.cat.common.runner.HarnessCapacity;
import com.holdmyspot.cat.common.runner.HarnessCapacityWaitExpiredException;
import com.holdmyspot.cat.common.runner.HarnessRunnerOptions;
import com.holdmyspot.cat.common.runner.HarnessRunnerScope;
import com.holdmyspot.cat.common.runner.HarnessTemporaryRoot;
import com.holdmyspot.cat.common.runner.InvalidArgumentsException;
import com.holdmyspot.cat.common.runner.NestedSessionManager;
import com.holdmyspot.cat.common.runner.RequestedSessionStarter;
import com.holdmyspot.cat.common.runner.SessionRequestAccess;
import com.holdmyspot.cat.common.runner.fakes.test.TestHarnessRunnerScope;
import com.holdmyspot.cat.common.runner.launcher.RunnerArguments;
import com.holdmyspot.cat.common.runner.policy.CheckedHarnessPrograms;
import com.holdmyspot.cat.common.runner.policy.CheckedProgramFile;
import com.holdmyspot.cat.common.runner.policy.ChildNeedsReport;
import com.holdmyspot.cat.common.runner.policy.ChildPolicy;
import com.holdmyspot.cat.common.runner.policy.ExtraPermissions;
import com.holdmyspot.cat.common.runner.policy.ParentWrites;
import com.holdmyspot.cat.common.runner.policy.PolicyBoundFile;
import com.holdmyspot.cat.common.runner.policy.RunnerInputFile;
import com.holdmyspot.cat.common.runner.policy.SessionRefusedException;
import com.holdmyspot.cat.common.runner.policy.WithheldRequestsReasonFile;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintWriter;
import java.io.StringReader;
import java.io.StringWriter;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.PosixFilePermissions;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.testng.SkipException;
import org.testng.annotations.DataProvider;
import org.testng.annotations.Test;
import static org.testng.Assert.expectThrows;
import tools.jackson.databind.json.JsonMapper;

/**
 * Tests {@link ClaudeRunnerCli}.
 */
public final class ClaudeRunnerCliTest
{
	/**
	 * The working directory of a launch whose environment names no home folder, so that the launcher never resolves
	 * it.
	 */
	private static final Path WORKING_DIRECTORY = Path.of("/working-directory");
	/**
	 * The name of the CAT agent definition in a test artifact.
	 */
	private static final String AGENT = "probe-agent";
	/**
	 * The identifier of the Claude Code session that runs the launcher.
	 */
	private static final String SESSION_ID = "5d2c8e4a-7b1f-4c3d-9e6a-1f2b3c4d5e6f";
	/**
	 * Creates the test.
	 */
	public ClaudeRunnerCliTest()
	{
	}

	/**
	 * Verifies that a bridge given {@code --capacity-wait} gives up when no capacity frees within the wait, before it
	 * starts a session.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void capacityWaitExpires() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope())
		{
			// Requirement: R-I9
			try (TemporaryDirectories cleanup = new TemporaryDirectories())
			{
				Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "runner-cli-"));
				ManualClock clock = new ManualClock(Instant.parse("2026-10-23T12:00:00Z"));
				AtomicInteger pauses = new AtomicInteger();
				Pause second = () ->
				{
					if (pauses.incrementAndGet() > 100)
						throw new AssertionError("The capacity wait did not end");
					clock.advance(Duration.ofSeconds(1));
				};
				HarnessCapacity capacity = HarnessCapacity.of(jvm.fileLocks(),
					root.resolve("locks"), 1, second, clock);
				String[] args = withDigests("--artifact", root.resolve("artifact").toString(), "--project",
					root.resolve("project").toString(), "--results", root.resolve("results").toString(), "--capacity-wait",
					"5", "--model", "sonnet", "--effort", "low", "--policy-bound", policyBound(root).toString());
				try (HarnessCapacity.Permit _ = capacity.acquire())
				{
					ClaudeRunnerCli.serve(jvm, args, new StringReader(""), new StringWriter(),
						new PrintWriter(Writer.nullWriter()), sourceHome(root),
						_ -> capacity);
					throw new AssertionError("The bridge did not give up waiting for capacity");
				}
				catch (HarnessCapacityWaitExpiredException _)
				{
					requireThat(pauses.get(), "pauses").isEqualTo(5);
				}
			}
		}
	}

	/**
	 * Verifies that when a session asks for a nested session, the policy bound that the requested session's runner
	 * receives records what the asking session's commands may write, so that the requested session's launch trusts no
	 * program that they could have replaced.
	 *
	 * @throws IOException          if a fixture cannot be created, the runner cannot start or the bound cannot be read
	 * @throws InterruptedException if the wait for the runner is interrupted
	 * @throws SkipException        if the platform is Windows
	 */
	@Test
	public void requestedRunnerKeepsRequesterWrites() throws IOException, InterruptedException
	{
		if (Platform.current().isWindows())
			throw new SkipException("The stand-in for claude-runner is a shell script");
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "requested-bound-")).toRealPath();
			Path writable = root.resolve("asking-session-project");

			String[] arguments = requestedClaudeRunnerArguments(jvm, root, sandboxedPolicy(root), null);

			Path bound = root.resolve("requested-session").resolve(PolicyBoundFile.FILE_NAME);
			requireThat(List.of(arguments), "arguments").contains(PolicyBoundFile.OPTION).contains(bound.toString());
			String digest = RunnerInputFile.digest(arguments, PolicyBoundFile.OPTION).orElseThrow();
			requireThat(PolicyBoundFile.read(jvm.json(), bound, digest).parentWrites(), "parentWrites").
				isEqualTo(List.of(new ParentWrites(List.of(writable), List.of(), List.of(), Set.of())));
		}
	}

	/**
	 * Verifies that starting {@code claude-runner} marks a Claude nested session as failed when the runner that owned it
	 * has ended, so that the nested session does not stay running after its runner died.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void marksSessionOfEndedOwnerFailed() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "runner-cli-"));
			Path manifest = createSession(jvm, root.resolve("results"));
			// A start that differs from the one of the process holding the recorded identifier means that the
			// identifier now belongs to another process, so the runner that created the nested session has ended
			Files.writeString(manifest, Files.readString(manifest).replaceFirst("\"owner_started_at\": \"[^\"]+\"",
				"\"owner_started_at\": \"0\""));

			startUntilCapacityIsRequested(jvm, root);

			requireThat(Files.readString(manifest), "manifest").contains("\"state\": \"failed\"").
				contains("Runner process ended without recording a terminal result");
		}
	}

	/**
	 * Verifies that starting {@code claude-runner} leaves a Claude nested session running when the runner that owns it is
	 * alive.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void keepsSessionOfLiveOwnerRunning() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "runner-cli-"));
			// The process that runs the test owns the nested session and is alive
			Path manifest = createSession(jvm, root.resolve("results"));

			startUntilCapacityIsRequested(jvm, root);

			requireThat(Files.readString(manifest), "manifest").contains("\"state\": \"running\"");
		}
	}

	/**
	 * Creates a running nested session that the process executing the test owns.
	 *
	 * @param jvm           the test's process scope
	 * @param resultsFolder the directory that holds the nested sessions
	 * @return the nested session's manifest
	 * @throws IOException if the nested session cannot be created
	 */
	private static Path createSession(TestJvmScope jvm, Path resultsFolder) throws IOException
	{
		NestedSessionManager manager = new NestedSessionManager(jvm.fileLocks(), resultsFolder, Clock.systemUTC(),
			Yielding.fileReplacer());
		return manager.create("claude").directory().resolve("control/session.json");
	}

	/**
	 * Starts {@code claude-runner}, which stops when it asks for capacity: it asks only after the steps that it takes
	 * when it starts to prepare its nested sessions.
	 *
	 * @param jvm  the test's process scope
	 * @param root the test's directory, whose {@code runs} subdirectory holds the nested sessions
	 * @throws IOException if the launch fails before it asks for capacity
	 */
	private static void startUntilCapacityIsRequested(TestJvmScope jvm, Path root) throws IOException
	{
		String[] args = withDigests("--artifact", root.resolve("artifact").toString(), "--project",
			root.resolve("project").toString(), "--results", root.resolve("results").toString(), "--model", "sonnet",
			"--effort", "low", "--policy-bound", policyBound(root).toString());
		try
		{
			ClaudeRunnerCli.serve(jvm, args, new StringReader(""), new StringWriter(), new PrintWriter(Writer.nullWriter()),
				sourceHome(root), _ ->
			{
				throw new IllegalStateException("Capacity requested");
			});
			throw new AssertionError("The launch did not ask for capacity");
		}
		catch (IllegalStateException e)
		{
			requireThat(e.getMessage(), "message").isEqualTo("Capacity requested");
		}
	}

	/**
	 * Verifies that a runner starts the Git program that the process that started it passed, as a request server does
	 * under a sandbox with the file that it checked, not the {@code git} that {@code PATH} names, and that the choice
	 * ends with the launch.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void startsPassedGit() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "runner-cli-"));
			Path checked = root.resolve("checked/git");
			Map<String, String> environment = new HashMap<>(sourceHome(root));
			try (Git.ProgramChoice _ = Git.useProgram(checked))
			{
				Git.passProgramTo(environment);
			}
			String[] args = withDigests("--artifact", root.resolve("artifact").toString(), "--project",
				root.resolve("project").toString(), "--results", root.resolve("results").toString(), "--model", "sonnet",
				"--effort", "low", "--policy-bound", policyBound(root).toString());
			AtomicReference<String> program = new AtomicReference<>();

			expectThrows(IllegalStateException.class, () -> ClaudeRunnerCli.serve(jvm, args, new StringReader(""),
				new StringWriter(), new PrintWriter(Writer.nullWriter()), environment, _ ->
				{
					program.set(Git.program());
					throw new IllegalStateException("Capacity requested");
				}));

			requireThat(program.get(), "program").isEqualTo(checked.toString());
			requireThat(Git.program(), "afterLaunch").isEqualTo("git");
		}
	}

	/**
	 * Verifies that a runner that opens the session's directory prints to its diagnostics, not to its records, the link
	 * that it removed from it.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void namesRemovedLinkInErrors() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "runner-cli-")).toRealPath();
			Path project = Files.createDirectory(root.resolve("project"));
			String sessionId = "ff46b68a-55dd-4224-89aa-065d419b8827";
			Map<String, String> environment = new HashMap<>(sourceHome(root));
			environment.put("CLAUDE_CODE_SESSION_ID", sessionId);
			Path home = Path.of(environment.get(Platform.current().homeVariable()));
			ClaudeTranscripts.write(home.resolve(".claude"), sessionId, project, project);
			Path outside = Files.createDirectory(root.resolve("outside"));
			Path directory = Files.createDirectories(project.resolve(".cat/sessions").resolve(sessionId));
			Path link = Files.createSymbolicLink(directory.resolve("temp"), outside);
			// Without --results, the runner takes its results folder from the session's directory
			String[] args = withDigests("--artifact", root.resolve("artifact").toString(), "--project", project.toString(),
				"--model", "sonnet", "--effort", "low", "--policy-bound", policyBound(root).toString());
			StringWriter output = new StringWriter();
			StringWriter errors = new StringWriter();

			expectThrows(IllegalStateException.class, () -> ClaudeRunnerCli.serve(jvm, args, new StringReader(""),
				output, new PrintWriter(errors, true), environment, _ ->
				{
					throw new IllegalStateException("Capacity requested");
				}));

			requireThat(output.toString(), "output").isEmpty();
			requireThat(errors.toString(), "errors").contains("CAT removed a link at " + link);
		}
	}

	/**
	 * Verifies that a runner under a sandbox refuses a {@code claude} on {@code PATH} that the parent's commands may
	 * write, naming the file, before it takes a capacity slot.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void refusesClaudeThatParentMayWrite() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "runner-cli-")).toRealPath();
			Path programs = Files.createDirectories(root.resolve("programs"));
			Path claude = installClaude(programs);
			Map<String, String> environment = new HashMap<>(sourceHome(root));
			environment.put("PATH", programs.toString());
			String[] args = withDigests("--artifact", root.resolve("artifact").toString(), "--project",
				root.resolve("project").toString(), "--results", root.resolve("results").toString(), "--model", "sonnet",
				"--effort", "low", "--policy-bound", policyBound(root, List.of(programs)).toString());

			SessionRefusedException refusal = expectThrows(SessionRefusedException.class,
				() -> ClaudeRunnerCli.serve(jvm, args, new StringReader(""), new StringWriter(),
					new PrintWriter(Writer.nullWriter()), environment, _ ->
				{
					throw new IllegalStateException("Capacity requested");
				}));

			requireThat(refusal.getMessage(), "message").contains(claude.toString());
		}
	}

	/**
	 * Verifies that a runner under a sandbox takes the {@code claude} that the process that started it passed, rather
	 * than the one that {@code PATH} names, passes it on to the programs that it starts, and ends that choice with the
	 * launch.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void passesReceivedClaudeOn() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "runner-cli-")).toRealPath();
			Path checked = installClaude(Files.createDirectories(root.resolve("checked")));
			Path programs = Files.createDirectories(root.resolve("programs"));
			installClaude(programs);
			installHelperPrograms(programs);
			Map<String, String> environment = new HashMap<>(sourceHome(root));
			environment.put("PATH", programs.toString());
			try (CheckedHarnessPrograms.Choice _ = CheckedHarnessPrograms.use("claude", checked))
			{
				CheckedHarnessPrograms.passTo(environment);
			}
			String[] args = withDigests("--artifact", root.resolve("artifact").toString(), "--project",
				root.resolve("project").toString(), "--results", root.resolve("results").toString(), "--model", "sonnet",
				"--effort", "low", "--policy-bound", policyBound(root, List.of(root.resolve("written"))).toString());
			AtomicReference<Optional<Path>> passedOn = new AtomicReference<>();

			expectThrows(IllegalStateException.class, () -> ClaudeRunnerCli.serve(jvm, args, new StringReader(""),
				new StringWriter(), new PrintWriter(Writer.nullWriter()), environment, _ ->
				{
					passedOn.set(claudePassedOn());
					throw new IllegalStateException("Capacity requested");
				}));

			requireThat(passedOn.get(), "passedOn").isEqualTo(Optional.of(checked));
			requireThat(claudePassedOn(), "afterLaunch").isEqualTo(Optional.empty());
		}
	}

	/**
	 * Verifies that a runner under a sandbox passes the programs that it starts the file that the {@code claude} link on
	 * {@code PATH} led to when the runner checked it, so that changing the link afterwards changes nothing.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void passesCheckedClaudeOn() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "runner-cli-")).toRealPath();
			Path installed = installClaude(Files.createDirectories(root.resolve("installed")));
			Path programs = Files.createDirectories(root.resolve("programs"));
			Files.createSymbolicLink(programs.resolve(installed.getFileName()), installed);
			installHelperPrograms(programs);
			Map<String, String> environment = new HashMap<>(sourceHome(root));
			environment.put("PATH", programs.toString());
			String[] args = withDigests("--artifact", root.resolve("artifact").toString(), "--project",
				root.resolve("project").toString(), "--results", root.resolve("results").toString(), "--model", "sonnet",
				"--effort", "low", "--policy-bound", policyBound(root, List.of(root.resolve("written"))).toString());
			AtomicReference<Optional<Path>> passedOn = new AtomicReference<>();

			expectThrows(IllegalStateException.class, () -> ClaudeRunnerCli.serve(jvm, args, new StringReader(""),
				new StringWriter(), new PrintWriter(Writer.nullWriter()), environment, _ ->
				{
					passedOn.set(claudePassedOn());
					throw new IllegalStateException("Capacity requested");
				}));

			requireThat(passedOn.get(), "passedOn").isEqualTo(Optional.of(installed));
		}
	}

	/**
	 * Verifies that a runner under a sandbox, whose {@code PATH} names {@code claude} through a link to a file that the
	 * parent's commands may not write, starts the session's program as that file and not as the link, so that changing
	 * the link after the runner checked it changes nothing.
	 *
	 * @throws IOException   if the fixture cannot be created
	 * @throws SkipException if the platform is not Linux
	 */
	@Test
	public void startsResolvedClaude() throws IOException
	{
		if (!Platform.current().isLinux())
			throw new SkipException("The stand-in for the claude program is a shell script");
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "runner-cli-")).toRealPath();
			Path startedProgram = root.resolve("started-program");
			// Records the path that it was started as, then ends without answering the turn that it reads
			Path installed = Files.writeString(Files.createDirectories(root.resolve("installed")).resolve("claude"),
				"#!/bin/sh\nprintf '%s' \"$0\" > '" + startedProgram + "'\nread -r _\n");
			Files.setPosixFilePermissions(installed, PosixFilePermissions.fromString("rwxr-xr-x"));
			Path programs = Files.createDirectories(root.resolve("programs"));
			Files.createSymbolicLink(programs.resolve("claude"), installed);
			installHelperPrograms(programs);
			Files.createDirectories(root.resolve("project"));
			Map<String, String> environment = new HashMap<>(sourceHome(root));
			environment.put("PATH", programs + ":" + SandboxPrograms.path(root));
			String[] args = withDigests("--artifact", root.resolve("artifact").toString(), "--project",
				root.resolve("project").toString(), "--results", root.resolve("results").toString(), "--model", "sonnet",
				"--effort", "low", "--policy-bound", policyBound(root, List.of(root.resolve("written"))).toString());

			// The launch waits for the turn to end, so the stand-in has written its record before anything stops it
			String turnThenEnd = """
				{"type":"turn","prompt":"record"}
				{"type":"complete"}
				""";

			// The test runs no installed CAT plugin, so the runner's check of the artifact accepts any folder
			expectThrows(IOException.class, () -> ClaudeRunnerCli.serve(jvm, args, new StringReader(turnThenEnd),
				new StringWriter(), new PrintWriter(Writer.nullWriter()), environment, _ -> HarnessCapacity.unlimited(),
				new ClaudeRunner(jvm.waiting(), artifact -> artifact,
					new PrintWriter(Writer.nullWriter()))));

			requireThat(Files.readString(startedProgram), "startedProgram").isEqualTo(installed.toString());
		}
	}

	/**
	 * Verifies that a runner under a sandbox refuses a passed {@code claude} that its own parent's commands may write,
	 * naming the file, although {@code PATH} names one that they may not write.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void refusesPassedClaudeThatParentMayWrite() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "runner-cli-")).toRealPath();
			Path written = Files.createDirectories(root.resolve("written"));
			Path passed = installClaude(written);
			Path programs = Files.createDirectories(root.resolve("programs"));
			installClaude(programs);
			Map<String, String> environment = new HashMap<>(sourceHome(root));
			environment.put("PATH", programs.toString());
			try (CheckedHarnessPrograms.Choice _ = CheckedHarnessPrograms.use("claude", passed))
			{
				CheckedHarnessPrograms.passTo(environment);
			}
			String[] args = withDigests("--artifact", root.resolve("artifact").toString(), "--project",
				root.resolve("project").toString(), "--results", root.resolve("results").toString(), "--model", "sonnet",
				"--effort", "low", "--policy-bound", policyBound(root, List.of(written)).toString());

			SessionRefusedException refusal = expectThrows(SessionRefusedException.class,
				() -> ClaudeRunnerCli.serve(jvm, args, new StringReader(""), new StringWriter(),
					new PrintWriter(Writer.nullWriter()), environment, _ ->
				{
					throw new IllegalStateException("Capacity requested");
				}));

			requireThat(refusal.getMessage(), "message").contains(passed.toString());
		}
	}

	/**
	 * Returns the {@code claude} that a CAT program which the calling thread starts receives.
	 *
	 * @return the program, or empty if it receives none
	 */
	private static Optional<Path> claudePassedOn()
	{
		Map<String, String> environment = new HashMap<>();
		CheckedHarnessPrograms.passTo(environment);
		return CheckedHarnessPrograms.passed("claude", environment);
	}

	/**
	 * Writes a stand-in for the {@code claude} program into a folder. No test runs it.
	 *
	 * @param folder the folder
	 * @return the program's path
	 * @throws IOException if the program cannot be written
	 */
	private static Path installClaude(Path folder) throws IOException
	{
		return installProgram(folder, "claude");
	}

	/**
	 * Writes stand-ins for the programs that run the helper of {@link #sourceHome(Path)}, which a launch under a sandbox
	 * checks. No test runs them.
	 *
	 * @param folder a folder of the launch's {@code PATH}
	 * @throws IOException if a program cannot be written
	 */
	private static void installHelperPrograms(Path folder) throws IOException
	{
		installProgram(folder, "env");
		installProgram(folder, "sh");
	}

	/**
	 * Writes a stand-in for a native program into a folder. No test runs it.
	 *
	 * @param folder the folder
	 * @param name   the program's name
	 * @return the program's path
	 * @throws IOException if the program cannot be written
	 */
	static Path installProgram(Path folder, String name) throws IOException
	{
		String file = name;
		if (Platform.current().isWindows())
			file += ".exe";
		// The zero byte makes the file read as a native program rather than a script that starts another one
		Path program = Files.writeString(folder.resolve(file), "native\0");
		requireThat(program.toFile().setExecutable(true), "executable").isTrue();
		return program;
	}

	/**
	 * Returns launches that lack a model, an effort or both, each with the options that the refusal must name.
	 *
	 * @return the profile options of each launch and the refusal's expected start
	 */
	@DataProvider
	public Object[][] incompleteProfiles()
	{
		return new Object[][]{{List.of("--effort", "low"), "Missing --model."},
			{List.of("--model", "sonnet"), "Missing --effort."},
			{List.of(), "Missing --model and --effort."}};
	}

	/**
	 * Verifies that a launch without {@code --model} or {@code --effort} is refused with a message that names the
	 * missing option and where to list the supported values, before it takes a capacity slot or starts Claude.
	 * <p>
	 * A valid source home lets the in-process runner pass authentication and reach public option validation. A
	 * capacity stub fails the test if validation admits the launch.
	 *
	 * @param profile  the launch's profile options
	 * @param expected the start of the refusal
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test(dataProvider = "incompleteProfiles")
	public void refusesLaunchWithoutProfile(List<String> profile, String expected) throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope())
		{
			// Requirement: R-I11
			try (TemporaryDirectories cleanup = new TemporaryDirectories())
			{
				Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "runner-cli-"));
				List<String> args = new ArrayList<>(List.of("--artifact", root.resolve("artifact").toString(),
					"--project", root.resolve("project").toString(), "--results", root.resolve("results").toString()));
				args.addAll(profile);
				try
				{
					// Taking capacity comes before starting Claude, so a refusal that takes none starts no session
					ClaudeRunnerCli.serve(jvm, args.toArray(String[]::new), new StringReader(""), new StringWriter(),
						new PrintWriter(Writer.nullWriter()),
						sourceHome(root), _ ->
						{
							throw new AssertionError("The launch took a capacity slot");
						});
					throw new AssertionError("The launch was not refused");
				}
				catch (IllegalArgumentException e)
				{
					requireThat(e.getMessage(), "message").startsWith(expected).contains("`claude --help`");
				}
				requireThat(Files.exists(root.resolve("results")), "resultsFolderExists").isFalse();
			}
		}
	}

	/**
	 * Returns the profile options that a launch naming {@code --agent} adds.
	 *
	 * @return the profile options of each launch
	 */
	@DataProvider
	public Object[][] profilesBesideAgent()
	{
		return new Object[][]{{List.of("--model", "sonnet")}, {List.of("--effort", "low")},
			{List.of("--model", "sonnet", "--effort", "low")}};
	}

	/**
	 * Verifies that a launch that names {@code --agent} together with {@code --model} or {@code --effort} is refused,
	 * because the agent definition supplies the profile, before it takes a capacity slot or starts Claude.
	 *
	 * @param profile the launch's profile options
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test(dataProvider = "profilesBesideAgent")
	public void refusesProfileBesideAgent(List<String> profile) throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope())
		{
			// Requirement: R-I11
			try (TemporaryDirectories cleanup = new TemporaryDirectories())
			{
				Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "runner-cli-"));
				Path artifact = artifactWithAgent(root, "model: opus\neffort: high\n");
				List<String> args = new ArrayList<>(List.of("--artifact", artifact.toString(), "--project",
					root.resolve("project").toString(), "--results", root.resolve("results").toString(), "--agent", AGENT));
				args.addAll(profile);
				try
				{
					ClaudeRunnerCli.serve(jvm, args.toArray(String[]::new), new StringReader(""), new StringWriter(),
						new PrintWriter(Writer.nullWriter()),
						sourceHome(root), _ ->
						{
							throw new AssertionError("The launch took a capacity slot");
						});
					throw new AssertionError("The launch was not refused");
				}
				catch (IllegalArgumentException e)
				{
					requireThat(e.getMessage(), "message").contains("--agent").contains("--model").contains("--effort");
				}
				requireThat(Files.exists(root.resolve("results")), "resultsFolderExists").isFalse();
			}
		}
	}

	/**
	 * Returns agent definitions that lack a model or an effort, each with the missing field.
	 *
	 * @return the frontmatter of each definition and the field it lacks
	 */
	@DataProvider
	public Object[][] incompleteAgents()
	{
		return new Object[][]{{"effort: high\n", "model"}, {"model: opus\n", "effort"}};
	}

	/**
	 * Verifies that an {@code --agent} launch whose agent definition does not name both a model and an effort is
	 * refused, naming the missing field, before it takes a capacity slot or starts Claude.
	 *
	 * @param frontmatter the definition's frontmatter fields
	 * @param missing     the field that the definition lacks
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test(dataProvider = "incompleteAgents")
	public void refusesAgentWithoutProfile(String frontmatter, String missing) throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope())
		{
			// Requirement: R-I11
			try (TemporaryDirectories cleanup = new TemporaryDirectories())
			{
				Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "runner-cli-"));
				Path artifact = artifactWithAgent(root, frontmatter);
				String[] args = {"--artifact", artifact.toString(), "--project", root.resolve("project").toString(),
					"--results", root.resolve("results").toString(), "--agent", AGENT};
				try
				{
					ClaudeRunnerCli.serve(jvm, args, new StringReader(""), new StringWriter(),
						new PrintWriter(Writer.nullWriter()), sourceHome(root),
						_ ->
					{
						throw new AssertionError("The launch took a capacity slot");
					});
					throw new AssertionError("The launch was not refused");
				}
				catch (IOException e)
				{
					requireThat(e.getMessage(), "message").contains(AGENT).contains("no " + missing + " ");
				}
				requireThat(Files.exists(root.resolve("results")), "resultsFolderExists").isFalse();
			}
		}
	}

	/**
	 * Verifies that an {@code --agent} launch without {@code --model} and {@code --effort} runs under the model and
	 * effort that the agent definition names.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void agentSuppliesProfile() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope())
		{
			// Requirement: R-I11
			try (TemporaryDirectories cleanup = new TemporaryDirectories())
			{
				Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "runner-cli-"));
				Path artifact = artifactWithAgent(root, "model: opus\neffort: none\n");
				HarnessRunnerOptions options = ClaudeRunnerCli.options(new String[]{"--artifact", artifact.toString(),
					"--results", root.resolve("results").toString(), "--agent", AGENT, "--install-cat"},
					HarnessTemporaryRoot.withoutSession("no session"));
				requireThat(options.model(), "model").isEqualTo("opus");
				requireThat(options.effort(), "effort").isEqualTo("none");
			}
		}
	}

	/**
	 * Verifies that {@code --resolve-profile --artifact <path> --agent <name>} prints the model and effort of the CAT
	 * agent definition of that name in the artifact that the launch names, and starts nothing.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void resolvesAgentProfile() throws IOException
	{
		// Requirement: R-L32
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("resolve-profile-"));
			Path artifact = artifactWithAgent(root, "model: opus\neffort: high\n");
			StringWriter output = new StringWriter();
			StringWriter errors = new StringWriter();

			int status = ClaudeRunnerCli.resolveProfile(new String[]{"--resolve-profile", "--artifact", artifact.toString(),
				"--agent", AGENT}, new PrintWriter(output, true), new PrintWriter(errors, true));

			requireThat(status, "status").isEqualTo(0);
			requireThat(output.toString(), "output").isEqualTo("harness=claude\nowner=agent:" + AGENT +
				"\nmodel=opus\neffort=high\n");
			requireThat(errors.toString(), "errors").isEmpty();
		}
	}

	/**
	 * Verifies that resolving the profile of an agent that the artifact does not define prints nothing and ends with
	 * the status that tells an absent agent from a failure, so that a caller can tell that the agent is gone.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void resolveProfileReportsAbsentAgent() throws IOException
	{
		// Requirement: R-L32
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("resolve-profile-"));
			Path artifact = artifactWithAgent(root, "model: opus\neffort: high\n");
			StringWriter output = new StringWriter();
			StringWriter errors = new StringWriter();

			int status = ClaudeRunnerCli.resolveProfile(new String[]{"--resolve-profile", "--artifact", artifact.toString(),
				"--agent", "no-such-agent"}, new PrintWriter(output, true), new PrintWriter(errors, true));

			requireThat(status, "status").isEqualTo(HarnessRunnerOptions.ABSENT_AGENT_STATUS);
			requireThat(output.toString(), "output").isEmpty();
			requireThat(errors.toString(), "errors").contains("no-such-agent");
		}
	}

	/**
	 * Verifies that resolving the profile of an agent whose definition names no model fails, prints nothing, and does
	 * not end with the status of an absent agent.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void resolveProfileFailsWithoutModel() throws IOException
	{
		// Requirement: R-L32
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("resolve-profile-"));
			Path artifact = artifactWithAgent(root, "effort: high\n");
			StringWriter output = new StringWriter();
			StringWriter errors = new StringWriter();

			int status = ClaudeRunnerCli.resolveProfile(new String[]{"--resolve-profile", "--artifact", artifact.toString(),
				"--agent", AGENT}, new PrintWriter(output, true), new PrintWriter(errors, true));

			requireThat(status, "status").isEqualTo(HarnessRunnerOptions.FAILED_LAUNCH_STATUS);
			requireThat(output.toString(), "output").isEmpty();
			requireThat(errors.toString(), "errors").contains("model");
		}
	}

	/**
	 * Returns the arguments of a profile resolution that is not exactly an artifact and an agent.
	 *
	 * @return each launch
	 */
	@DataProvider
	public Object[][] malformedResolutions()
	{
		return new Object[][]
		{
			{new String[]{"--resolve-profile"}},
			{new String[]{"--resolve-profile", "--agent", AGENT}},
			{new String[]{"--resolve-profile", "--artifact", "artifact"}},
			{new String[]{"--resolve-profile", "--artifact", "artifact", "--agent", AGENT, "--model", "m"}},
			{new String[]{"--resolve-profile", "--artifact", "artifact", "--agent", "../" + AGENT}}
		};
	}

	/**
	 * Verifies that a profile resolution that is not exactly an artifact and an agent is refused with the refusal
	 * status and prints nothing to standard output.
	 *
	 * @param args the launch's arguments
	 */
	@Test(dataProvider = "malformedResolutions")
	public void resolveProfileRefusesOtherOptions(String[] args)
	{
		// Requirement: R-L32
		StringWriter output = new StringWriter();
		StringWriter errors = new StringWriter();

		int status = ClaudeRunnerCli.resolveProfile(args, new PrintWriter(output, true), new PrintWriter(errors, true));

		requireThat(status, "status").isEqualTo(HarnessRunnerOptions.REFUSED_LAUNCH_STATUS);
		requireThat(output.toString(), "output").isEmpty();
		requireThat(errors.toString(), "errors").isNotEmpty();
	}

	/**
	 * Verifies that the launcher does not refuse {@code --artifact} for a profile resolution, which starts nothing and
	 * only reads an agent definition, but still refuses it beside any other option.
	 */
	@Test
	public void resolveProfileIsNotAnOverride()
	{
		// Requirement: R-L32
		StringWriter errors = new StringWriter();

		String[] resolution = {"--resolve-profile", "--artifact", "artifact", "--agent", AGENT};
		String[] withModel = {"--resolve-profile", "--artifact", "artifact", "--agent", AGENT, "--model", "m"};

		boolean resolutionRefused = ClaudeRunnerCli.refusesLaunch(resolution, WORKING_DIRECTORY, Map.of(),
			Platform.LINUX_X64, new PrintWriter(errors, true));
		boolean sessionRefused = ClaudeRunnerCli.refusesLaunch(withModel, WORKING_DIRECTORY, Map.of(),
			Platform.LINUX_X64, new PrintWriter(errors, true));

		requireThat(resolutionRefused, "resolutionRefused").isFalse();
		requireThat(sessionRefused, "sessionRefused").isTrue();
		requireThat(errors.toString(), "errors").contains("--artifact");
	}

	/**
	 * Returns the options that would let a caller choose what the launcher runs.
	 *
	 * @return each option
	 */
	@DataProvider
	public Object[][] overrides()
	{
		return new Object[][]{{"--artifact"}};
	}

	/**
	 * Verifies that outside a nested session the launcher refuses an option that would choose the artifact it runs,
	 * with the reason, before it does anything else.
	 *
	 * @param option the refused option
	 */
	@Test(dataProvider = "overrides")
	public void refusesOverride(String option)
	{
		StringWriter errors = new StringWriter();

		boolean refused = ClaudeRunnerCli.refusesOverride(new String[]{"--project", "project", option, "elsewhere",
			"--model", "sonnet", "--effort", "low"}, Map.of(), new PrintWriter(errors, true));

		requireThat(refused, "refused").isTrue();
		requireThat(errors.toString(), "errors").contains("claude-runner").contains(option).
			contains("its own CAT artifact").contains("PATH");
	}

	/**
	 * Verifies that inside a nested session whose runner lets its session request sessions, the launcher does not
	 * refuse the option, since it forwards the launch as a session request whose runner ignores it.
	 *
	 * @param option the option that the forwarded launch names
	 */
	@Test(dataProvider = "overrides")
	public void forwardsOverrideInsideNestedSession(String option)
	{
		StringWriter errors = new StringWriter();

		boolean refused = ClaudeRunnerCli.refusesOverride(new String[]{option, "elsewhere", "--model", "sonnet",
			"--effort", "low"}, Map.of(SessionRequestAccess.REQUESTS_VARIABLE, "requests"),
			new PrintWriter(errors, true));

		requireThat(refused, "refused").isFalse();
		requireThat(errors.toString(), "errors").isEmpty();
	}

	/**
	 * Returns each native Windows platform.
	 *
	 * @return the platform
	 */
	@DataProvider
	public Object[][] platforms()
	{
		Platform[] platforms = Platform.values();
		Object[][] rows = new Object[platforms.length][];
		for (int i = 0; i < platforms.length; ++i)
			rows[i] = new Object[]{platforms[i]};
		return rows;
	}

	/**
	 * Verifies that on every platform, including native Windows where CAT cannot read Claude Code's sandbox, the
	 * launcher refuses no launch for the platform alone, forwarded or not, whatever the session's role: a session takes
	 * its parent's type of sandbox, which is none for a Claude Code parent on native Windows whose policy CAT reads.
	 *
	 * @param platform the platform that the launcher runs on
	 */
	@Test(dataProvider = "platforms")
	public void startsSession(Platform platform)
	{
		// Requirement: R-I37, R-I44
		for (Map<String, String> environment : List.of(Map.<String, String>of(),
			Map.of(SessionRequestAccess.REQUESTS_VARIABLE, "requests")))
		{
			for (List<String> role : List.of(List.<String>of(), List.of("--session-role", "trial"),
				List.of("--session-role", "evaluator")))
			{
				StringWriter errors = new StringWriter();
				List<String> args = new ArrayList<>(List.of("--project", "project", "--model", "sonnet", "--effort",
					"low"));
				args.addAll(role);

				boolean refused = ClaudeRunnerCli.refusesLaunch(args.toArray(String[]::new), WORKING_DIRECTORY,
					environment, platform, new PrintWriter(errors, true));

				requireThat(refused, "refused" + String.join("-", role)).isFalse();
				requireThat(errors.toString(), "errors" + String.join("-", role)).isEmpty();
			}
		}
	}

	/**
	 * Verifies that the launcher answers {@code --help} and verifies an artifact even when it runs in the user's
	 * home folder, where a launch that starts a session is refused, since neither starts a session.
	 *
	 * @param platform the platform that the launcher runs on
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test(dataProvider = "platforms")
	public void answersHelpAndVerifyInHomeFolder(Platform platform) throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path home = cleanup.add(Files.createTempDirectory("runner-home-"));
			Map<String, String> environment = Map.of(platform.homeVariable(), home.toString());
			StringWriter errors = new StringWriter();

			boolean helpRefused = ClaudeRunnerCli.refusesLaunch(new String[]{"--help"}, home, environment, platform,
				new PrintWriter(errors, true));
			boolean verifyRefused = ClaudeRunnerCli.refusesLaunch(new String[]{"--verify-artifact", "artifact"}, home,
				environment, platform, new PrintWriter(errors, true));
			boolean sessionRefused = ClaudeRunnerCli.refusesLaunch(new String[]{"--model", "sonnet", "--effort", "low"},
				home, environment, platform, new PrintWriter(errors, true));

			requireThat(helpRefused, "helpRefused").isFalse();
			requireThat(verifyRefused, "verifyRefused").isFalse();
			requireThat(sessionRefused, "sessionRefused").isTrue();
		}
	}

	/**
	 * Verifies that the launcher refuses a launch whose project folder is the user's home folder, whether the launch
	 * names it with {@code --project} or runs in it without {@code --project}, and starts a launch whose project is a
	 * folder below the home folder.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void refusesHomeFolderProject() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path home = cleanup.add(Files.createTempDirectory("runner-home-"));
			Files.createDirectory(home.resolve("project"));
			Map<String, String> environment = Map.of(Platform.LINUX_X64.homeVariable(), home.toString());
			List<String> profile = List.of("--model", "sonnet", "--effort", "low");

			for (List<String> project : List.of(List.of("--project", home.toString()), List.<String>of()))
			{
				StringWriter errors = new StringWriter();
				List<String> args = new ArrayList<>(project);
				args.addAll(profile);

				boolean refused = ClaudeRunnerCli.refusesLaunch(args.toArray(String[]::new), home, environment,
					Platform.LINUX_X64, new PrintWriter(errors, true));

				requireThat(refused, "refused").withContext(project, "project").isTrue();
				requireThat(errors.toString(), "errors").withContext(project, "project").
					contains("cannot be a CAT project").contains("Open a folder below the home folder");
			}
			StringWriter errors = new StringWriter();
			List<String> below = new ArrayList<>(List.of("--project", "project"));
			below.addAll(profile);

			boolean refused = ClaudeRunnerCli.refusesLaunch(below.toArray(String[]::new), home, environment,
				Platform.LINUX_X64, new PrintWriter(errors, true));

			requireThat(refused, "belowRefused").isFalse();
			requireThat(errors.toString(), "belowErrors").isEmpty();
		}
	}

	/**
	 * Verifies that the bridge that the optimizer and tests run in-process still honours a named artifact.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void inProcessBridgeHonoursArtifact() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "runner-cli-"));
			Path artifact = root.resolve("artifact");
			HarnessRunnerOptions options = ClaudeRunnerCli.options(new String[]{"--artifact", artifact.toString(),
				"--results", root.resolve("results").toString(), "--model", "sonnet", "--effort", "low"},
				HarnessTemporaryRoot.withoutSession("no session"));

			requireThat(options.artifact(), "artifact").isEqualTo(artifact);
		}
	}

	/**
	 * Verifies that the options of a runner whose starter states why CAT withheld its session's requests hold that
	 * reason.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void keepsWithheldRequestsReason() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "runner-cli-"));
			String reason = "this nested session allows no further sessions: the codex program is writable";
			List<String> arguments = WithheldRequestsReasonFile.runnerArguments(List.of("--artifact",
				root.resolve("artifact").toString(), "--results", root.resolve("results").toString(), "--model", "sonnet",
				"--effort", "low"), root.resolve("request"), reason);

			HarnessRunnerOptions options = ClaudeRunnerCli.options(arguments.toArray(String[]::new),
				HarnessTemporaryRoot.withoutSession("no session"));

			requireThat(options.withheldRequestsReason(), "withheldRequestsReason").isEqualTo(reason);
		}
	}

	/**
	 * Verifies that a launch without {@code --policy-bound} is refused before it takes a capacity slot or creates a
	 * nested session, since only a request server starts a session and it always bounds the session's policy.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void refusesLaunchWithoutPolicyBound() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "runner-cli-"));
			String[] args = {"--artifact", root.resolve("artifact").toString(), "--project",
				root.resolve("project").toString(), "--results", root.resolve("results").toString(), "--model", "sonnet",
				"--effort", "low"};
			try
			{
				ClaudeRunnerCli.serve(jvm, args, new StringReader(""), new StringWriter(), new PrintWriter(Writer.nullWriter()),
					sourceHome(root), _ ->
				{
					throw new AssertionError("The launch took a capacity slot");
				});
				throw new AssertionError("The launch was not refused");
			}
			catch (SessionRefusedException e)
			{
				requireThat(e.getMessage(), "message").contains("--policy-bound");
			}
			requireThat(Files.exists(root.resolve("results")), "resultsFolderExists").isFalse();
		}
	}

	/**
	 * Verifies that a policy bound with a field that its format does not define is rejected rather than ignored.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void rejectsPolicyBoundWithUnknownField() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "runner-cli-"));
			Path bound = Files.writeString(root.resolve("bound.json"), Files.readString(policyBound(root)).
				replace("\"format_version\"", "\"allow_everything\": true, \"format_version\""));
			String[] args = withDigests("--artifact", root.resolve("artifact").toString(), "--project",
				root.resolve("project").toString(), "--results", root.resolve("results").toString(), "--model", "sonnet",
				"--effort", "low", "--policy-bound", bound.toString());
			try
			{
				ClaudeRunnerCli.serve(jvm, args, new StringReader(""), new StringWriter(), new PrintWriter(Writer.nullWriter()),
					sourceHome(root), _ ->
				{
					throw new AssertionError("The launch took a capacity slot");
				});
				throw new AssertionError("The bound was not rejected");
			}
			catch (IOException e)
			{
				requireThat(e.getMessage(), "message").contains("allow_everything").contains(bound.toString());
			}
		}
	}

	/**
	 * Verifies that a launch whose file of extra permissions is invalid is refused, naming the file and the problem,
	 * before it takes a capacity slot.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void rejectsInvalidExtraPermissions() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "runner-cli-"));
			Path extra = Files.writeString(root.resolve("extra.json"),
				"{\"format_version\": 1, \"writes\": [\"relative/cache\"]}");
			String[] args = withDigests("--artifact", root.resolve("artifact").toString(), "--project",
				root.resolve("project").toString(), "--results", root.resolve("results").toString(), "--model", "sonnet",
				"--effort", "low", "--policy-bound", policyBound(root).toString(), "--extra-permissions",
				extra.toString());

			InvalidArgumentsException refusal = expectThrows(InvalidArgumentsException.class, () ->
				ClaudeRunnerCli.serve(jvm, args, new StringReader(""), new StringWriter(), new PrintWriter(Writer.nullWriter()),
					sourceHome(root), _ ->
				{
					throw new AssertionError("The launch took a capacity slot");
				}));

			requireThat(refusal.getMessage(), "message").contains(Path.of("relative/cache").toString()).
				contains(extra.toString());
		}
	}

	/**
	 * Returns a runner's arguments followed by the digest of each file that they name for the runner to read, as the
	 * starter that wrote those files passes it.
	 *
	 * @param arguments the runner's arguments
	 * @return the arguments and the digests
	 * @throws IOException if a file cannot be read
	 */
	static String[] withDigests(String... arguments) throws IOException
	{
		List<String> all = new ArrayList<>(List.of(arguments));
		for (int index = 0; index + 1 < arguments.length; ++index)
		{
			String option = arguments[index];
			if (option.equals(PolicyBoundFile.OPTION) || option.equals("--extra-permissions"))
			{
				all.add(RunnerInputFile.digestOption(option));
				all.add(Sha256.of(Files.readAllBytes(Path.of(arguments[index + 1]))).hex());
			}
		}
		return all.toArray(String[]::new);
	}

	/**
	 * Writes a policy bound that lets a session's commands write the test's directory and reach Anthropic's API.
	 *
	 * @param root the test's directory
	 * @return the bound's file
	 * @throws IOException if the file cannot be written
	 */
	private static Path policyBound(Path root) throws IOException
	{
		return policyBound(root, List.of());
	}

	/**
	 * Writes a policy bound that lets a session's commands write the test's directory and reach Anthropic's API, and
	 * that records what the commands of a sandboxed parent may write.
	 *
	 * @param root             the test's directory
	 * @param parentWriteRoots the folders that the parent's commands may write, or an empty list if no sandboxed parent
	 *                         bounds the session
	 * @return the bound's file
	 * @throws IOException if the file cannot be written
	 */
	static Path policyBound(Path root, List<Path> parentWriteRoots) throws IOException
	{
		JsonMapper json = JsonMapper.builder().build();
		List<String> roots = new ArrayList<>();
		for (Path writeRoot : parentWriteRoots)
			roots.add(json.writeValueAsString(writeRoot.toString()));
		String parentWrites = "";
		if (!roots.isEmpty())
		{
			parentWrites = """
				{"write_roots": [%s], "write_denials": [], "protected_sources": [], "write_uncertainties": []}
				""".formatted(String.join(", ", roots));
		}
		return Files.writeString(root.resolve("policy-bound.json"), """
			{"format_version": 5, "sandboxed": true, "write_roots": [%s], "write_denials": [], "read_denials": [],
			 "parent_read_denials": [], "read_reallowances": [], "parent_read_reallowances": [],
			 "hosts": ["api.anthropic.com"], "allow_local_binding": false, "sandbox_selection": {},
			 "confining_session_folders": [], "parent_writes": [%s]}
			""".formatted(json.writeValueAsString(root.toAbsolutePath().toString()), parentWrites));
	}

	/**
	 * Returns each file that a runner's starter writes for the runner to read, and whether the file is removed rather
	 * than appended to.
	 *
	 * @return the files' names and whether each is removed
	 */
	@DataProvider
	public static Object[][] changedRequestFiles()
	{
		return new Object[][]
		{
			{PolicyBoundFile.FILE_NAME, false},
			{PolicyBoundFile.FILE_NAME, true},
			{"checked-program", false},
			{"checked-program", true},
			{ExtraPermissions.FILE_NAME, false},
			{ExtraPermissions.FILE_NAME, true},
			{"withheld-requests-reason", false},
			{"withheld-requests-reason", true},
			{"answer-schema.json", false},
			{"answer-schema.json", true}
		};
	}

	/**
	 * Verifies that a runner refuses to start a session, naming the file, when a file that its starter wrote for it
	 * holds other bytes or is gone when the runner reads it.
	 *
	 * @param fileName the name of the file that changes after the starter wrote it
	 * @param removed  indicates whether the file is removed rather than appended to
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test(dataProvider = "changedRequestFiles")
	public void refusesChangedRequestFile(String fileName, boolean removed) throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "runner-cli-"));
			String[] args = argumentsWithRequestFiles(root);
			Path file = root.resolve("request").resolve(fileName);
			if (removed)
				Files.delete(file);
			else
				Files.writeString(file, " ", StandardOpenOption.APPEND);

			SessionRefusedException refusal = expectThrows(SessionRefusedException.class,
				() -> serveUntilCapacity(jvm, root, args));

			requireThat(refusal.getMessage(), "message").contains(file.toString());
		}
	}

	/**
	 * Returns each option by which a runner's starter names a file that it wrote for the runner to read.
	 *
	 * @return the options
	 */
	@DataProvider
	public static Object[][] requestFileOptions()
	{
		return new Object[][]
		{
			{PolicyBoundFile.OPTION},
			{CheckedProgramFile.OPTION},
			{ExtraPermissions.OPTION},
			{WithheldRequestsReasonFile.OPTION},
			{RunnerArguments.ANSWER_SCHEMA_OPTION}
		};
	}

	/**
	 * Verifies that a runner refuses to start a session, naming the file, when its launch names a file that its starter
	 * wrote for it without the SHA-256 digest of the file's bytes.
	 *
	 * @param option the option that names the file whose digest the launch omits
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test(dataProvider = "requestFileOptions")
	public void refusesRequestFileWithoutDigest(String option) throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "runner-cli-"));
			List<String> arguments = new ArrayList<>(List.of(argumentsWithRequestFiles(root)));
			Path file = Path.of(arguments.get(arguments.indexOf(option) + 1));
			int digestPosition = arguments.indexOf(RunnerInputFile.digestOption(option));
			arguments.subList(digestPosition, digestPosition + 2).clear();
			String[] args = arguments.toArray(String[]::new);

			SessionRefusedException refusal = expectThrows(SessionRefusedException.class,
				() -> serveUntilCapacity(jvm, root, args));

			requireThat(refusal.getMessage(), "message").contains(file.toString()).
				contains("without the SHA-256 digest");
		}
	}

	/**
	 * Verifies that a runner whose starter's files are unchanged reads all of them and asks for capacity.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test(expectedExceptions = IllegalStateException.class, expectedExceptionsMessageRegExp = "Capacity requested")
	public void readsUnchangedRequestFiles() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "runner-cli-"));

			serveUntilCapacity(jvm, root, argumentsWithRequestFiles(root));
		}
	}

	/**
	 * Returns command environments and the harnesses whose markers they hold.
	 *
	 * @return the environments and the harnesses that run their commands
	 */
	@DataProvider
	public static Object[][] markedEnvironments()
	{
		return new Object[][]
		{
			{Map.of(), Set.of()},
			{Map.of("CLAUDECODE", "1"), Set.of("claude")},
			{Map.of("CLAUDECODE", "0"), Set.of()},
			{Map.of("CLAUDECODE", ""), Set.of()},
			{Map.of("CODEX_THREAD_ID", "thread"), Set.of("codex")},
			{Map.of("CODEX_THREAD_ID", " "), Set.of()},
			{Map.of("CLAUDECODE", "1", "CODEX_THREAD_ID", "thread"), Set.of("claude", "codex")}
		};
	}

	/**
	 * Verifies that the launcher names a harness as running the command only when that harness's marker says so:
	 * {@code CLAUDECODE} set to {@code 1}, or a {@code CODEX_THREAD_ID} that is not blank.
	 *
	 * @param environment the command's environment
	 * @param expected    the harnesses that run the command
	 */
	@Test(dataProvider = "markedEnvironments")
	public void readsHarnessMarkers(Map<String, String> environment, Set<String> expected)
	{
		Set<String> harnesses = ClaudeRunnerCli.MARKERS.running(environment);

		requireThat(harnesses, "harnesses").withContext(environment, "environment").isEqualTo(expected);
	}


	/**
	 * Verifies that a launch that no harness session runs, such as one in a terminal or a script, is refused with the
	 * refusal status and a message that says to run the launcher from a Claude Code or Codex session, and starts
	 * nothing.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void refusesUnmarkedLaunch() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path home = cleanup.add(Files.createTempDirectory("runner-home-")).toRealPath();
			Path project = Files.createDirectory(home.resolve("project"));
			Map<String, String> environment = Map.of("PATH", "", Platform.current().homeVariable(), home.toString());
			StringWriter errors = new StringWriter();
			ByteArrayOutputStream output = new ByteArrayOutputStream();

			int status = ClaudeRunnerCli.launch(new String[]{"--project", project.toString(), "--results",
				home.resolve("results").toString(), "--model", "sonnet", "--effort", "low"}, environment,
				Yielding.waiting(), new StringReader(""), output, new PrintWriter(errors, true));

			requireThat(status, "status").isEqualTo(HarnessRunnerOptions.REFUSED_LAUNCH_STATUS);
			requireThat(errors.toString(), "errors").contains("Run this command from a Claude Code or Codex session.");
			requireThat(output.size(), "outputSize").isZero();
			requireThat(Files.exists(home.resolve("results")), "resultsFolderExists").isFalse();
		}
	}


	/**
	 * Verifies that the runner that a request server asks for a child's needs writes them to the file it is given
	 * and exits with status 0, and, when the source's base URL names no host, writes no file and exits with the
	 * refusal status after one line that names the setting, without a stack trace.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void reportsChildNeedsOrRefuses() throws IOException
	{
		try (HarnessRunnerScope scope = new TestHarnessRunnerScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path home = cleanup.add(Files.createTempDirectory("runner-home-")).toRealPath();
			Path report = home.resolve("needs.json");
			StringWriter errors = new StringWriter();
			Map<String, String> environment = sourceHome(home);

			int status = ClaudeRunnerCli.reportChildNeeds(scope, environment, report, AuthenticationOptions.DEFAULT,
				SourceHomes.PLUGIN, new PrintWriter(errors, true));

			requireThat(status, "status").isZero();
			requireThat(ChildNeedsReport.read(scope.json(), report).hosts(), "hosts").isEqualTo(Set.of(
				"api.anthropic.com"));
			requireThat(errors.toString(), "errors").isEmpty();

			Path refused = home.resolve("refused.json");
			Path noHost = SourceHomes.create(home, "no-host");
			Path settings = SourceHomes.settings(noHost, """
				{"env": {"ANTHROPIC_BASE_URL": "file:///no-host", "ANTHROPIC_AUTH_TOKEN": "token"}}
				""");

			status = ClaudeRunnerCli.reportChildNeeds(scope, environment, refused, new AuthenticationOptions(
				Optional.of(noHost), false), SourceHomes.PLUGIN, new PrintWriter(errors, true));

			requireThat(status, "refusedStatus").isEqualTo(HarnessRunnerOptions.REFUSED_LAUNCH_STATUS);
			requireThat(Files.exists(refused), "refusedWritten").isFalse();
			requireThat(errors.toString().strip(), "refusal").contains("env.ANTHROPIC_BASE_URL").
				contains(settings.toString()).contains("names no host").doesNotContain("\n");
		}
	}

	/**
	 * Verifies that a launch from a command that Claude Code runs outside a nested session is refused with the refusal
	 * status when no request server serves the session, with a reason that names the command that starts the server,
	 * before the launcher writes a request or starts anything.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void refusesClaudeLaunchWithoutServer() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path home = cleanup.add(Files.createTempDirectory("runner-home-")).toRealPath();
			Path project = Files.createDirectories(home.resolve("project/.cat")).getParent();
			Path plugin = home.resolve("plugin");
			Map<String, String> environment = Map.of("PATH", "", Platform.current().homeVariable(), home.toString(),
				"CLAUDECODE", "1", ClaudeCommandSession.SESSION_VARIABLE, SESSION_ID);
			StringWriter errors = new StringWriter();
			ByteArrayOutputStream output = new ByteArrayOutputStream();

			int status = ClaudeRunnerCli.launch(new String[]{"--project", project.toString(), "--model", "sonnet",
					"--effort", "low", "--results", home.resolve("results").toString()}, environment,
				Yielding.waiting(), new StringReader(""), output, new PrintWriter(errors, true), () -> plugin,
				() -> List.of(plugin), linkNotices ->
				{
					ClaudeTranscripts.write(home.resolve(".claude"), SESSION_ID, project, project);
					return ToolScope.forSession(environment, SessionHarness.installed(), Yielding.waiting(),
						GitProjects.IGNORING, linkNotices);
				});

			requireThat(status, "status").isEqualTo(HarnessRunnerOptions.REFUSED_LAUNCH_STATUS);
			requireThat(errors.toString(), "errors").contains("No request server serves this session").
				contains(plugin.resolve("bin/request-server").toString());
			requireThat(output.size(), "outputSize").isZero();
			requireThat(Files.exists(project.resolve(".cat/sessions").resolve(SESSION_ID).resolve("requests")),
				"requestsExist").isFalse();
			requireThat(Files.exists(home.resolve("results")), "resultsFolderExists").isFalse();
		}
	}

	/**
	 * Verifies that a launch from a copy of CAT that is not the installed plugin, with no request server serving the
	 * session, is refused with a reason that names the installed plugin's request server, because the copy's own
	 * request server has no sandbox exception and would run inside the session's sandbox.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void namesInstalledServerFromCopy() throws IOException
	{
		// Requirement: R-I11
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path home = cleanup.add(Files.createTempDirectory("runner-home-")).toRealPath();
			Path plugin = home.resolve("copy");
			Path installed = home.resolve("installed");

			String errors = launchWithoutServer(home, plugin, List.of(installed));

			requireThat(errors, "errors").contains("No request server serves this session").
				contains("Only the installed plugin's launchers start sessions").
				contains(installed.resolve("bin/request-server").toString()).
				doesNotContain(plugin.resolve("bin/request-server").toString());
		}
	}

	/**
	 * Verifies that a launch from a copy of CAT, when no plugin is installed and no request server serves the
	 * session, is refused with a reason that says to install CAT and names no request server of the copy.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void namesInstallCatFromCopy() throws IOException
	{
		// Requirement: R-I11
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path home = cleanup.add(Files.createTempDirectory("runner-home-")).toRealPath();
			Path plugin = home.resolve("copy");

			String errors = launchWithoutServer(home, plugin, List.of());

			requireThat(errors, "errors").contains("No request server serves this session").contains("Install CAT").
				doesNotContain(plugin.resolve("bin/request-server").toString());
		}
	}

	/**
	 * Verifies that the installed plugin's own launcher, with no request server serving the session, still names its
	 * own request server, among other installed copies of CAT.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void namesOwnServerWhenInstalled() throws IOException
	{
		// Requirement: R-I11
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path home = cleanup.add(Files.createTempDirectory("runner-home-")).toRealPath();
			Path plugin = home.resolve("plugin");

			String errors = launchWithoutServer(home, plugin, List.of(home.resolve("older"), plugin));

			requireThat(errors, "errors").contains("Start it in the background once").
				contains(plugin.resolve("bin/request-server").toString()).
				doesNotContain("Only the installed plugin's launchers");
		}
	}

	/**
	 * Runs a launch from a command that Claude Code runs outside a nested session, which no request server serves.
	 *
	 * @param home      the test's home directory
	 * @param plugin    the folder of the plugin that holds the launcher
	 * @param installed the folders of the installed plugin
	 * @return what the launcher wrote to its standard error
	 * @throws IOException if the test filesystem cannot be used
	 */
	private static String launchWithoutServer(Path home, Path plugin, List<Path> installed) throws IOException
	{
		Path project = Files.createDirectories(home.resolve("project/.cat")).getParent();
		Map<String, String> environment = Map.of("PATH", "", Platform.current().homeVariable(), home.toString(),
			"CLAUDECODE", "1", ClaudeCommandSession.SESSION_VARIABLE, SESSION_ID);
		StringWriter errors = new StringWriter();

		int status = ClaudeRunnerCli.launch(new String[]{"--project", project.toString(), "--model", "sonnet",
				"--effort", "low", "--results", home.resolve("results").toString()}, environment,
			Yielding.waiting(), new StringReader(""), new ByteArrayOutputStream(), new PrintWriter(errors, true),
			() -> plugin, () -> installed, linkNotices ->
			{
				ClaudeTranscripts.write(home.resolve(".claude"), SESSION_ID, project, project);
				return ToolScope.forSession(environment, SessionHarness.installed(), Yielding.waiting(),
					GitProjects.IGNORING, linkNotices);
			});

		requireThat(status, "status").isEqualTo(HarnessRunnerOptions.REFUSED_LAUNCH_STATUS);
		return errors.toString();
	}

	/**
	 * Verifies that a launch from a command that Claude Code runs is refused with the refusal status, before the
	 * launcher sends a request, when the folder that the command runs in, which the new session would take as its
	 * project, is the user's home folder.
	 */
	@Test
	public void refusesHomeProjectFromClaudeSession()
	{
		Path home = Path.of("/home/user").toAbsolutePath();
		Map<String, String> environment = Map.of("PATH", "", Platform.LINUX_X64.homeVariable(), home.toString(),
			"CLAUDECODE", "1");
		StringWriter errors = new StringWriter();

		boolean refused = ClaudeRunnerCli.refusesLaunch(new String[]{"--model", "sonnet", "--effort", "low"}, home,
			environment, Platform.LINUX_X64, new PrintWriter(errors, true));

		requireThat(refused, "refused").isTrue();
		requireThat(errors.toString(), "errors").contains("cannot be a CAT project").
			contains("Open a folder below the home folder");
	}

	/**
	 * Verifies that a launch from a command that Claude Code runs is refused with the refusal status when it names an
	 * option that only CAT's own starters pass, and starts nothing.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void refusesInternalOptionFromClaudeSession() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path home = cleanup.add(Files.createTempDirectory("runner-home-")).toRealPath();
			Map<String, String> environment = Map.of("PATH", "", Platform.current().homeVariable(), home.toString(),
				"CLAUDECODE", "1");
			StringWriter errors = new StringWriter();
			ByteArrayOutputStream output = new ByteArrayOutputStream();

			int status = ClaudeRunnerCli.launch(new String[]{"--project", home.toString(), PolicyBoundFile.OPTION,
					home.resolve("bound.json").toString()}, environment, Yielding.waiting(), new StringReader(""),
				output, new PrintWriter(errors, true), () ->
				{
					throw new AssertionError("No plugin is found");
				}, List::of, _ ->
				{
					throw new AssertionError("No session's tool scope is opened");
				});

			requireThat(status, "status").isEqualTo(HarnessRunnerOptions.REFUSED_LAUNCH_STATUS);
			requireThat(errors.toString(), "errors").contains("only CAT itself passes " + PolicyBoundFile.OPTION);
			requireThat(output.size(), "outputSize").isZero();
		}
	}

	/**
	 * Returns environments in which a launch is refused before it starts anything, and a part of the reason.
	 *
	 * @return the environments and the reasons
	 */
	@DataProvider
	public static Object[][] refusedEnvironments()
	{
		return new Object[][]
		{
			{Map.of("CODEX_THREAD_ID", "thread"), "Codex runs this command, and CAT's Claude Code plugin holds no " +
				"request server for a Codex session. Run the runner of CAT's Codex plugin instead."},
			{Map.of("CAT_NESTED_SESSION", "1", "CLAUDECODE", "1"), "claude-runner refuses to start a session"}
		};
	}

	/**
	 * Verifies that a launch from a command that only Codex runs, or from a nested session whose runner lets its session
	 * request no sessions, is refused with the refusal status and the reason, and starts nothing.
	 *
	 * @param environment the command's environment
	 * @param reason      a part of the reason
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test(dataProvider = "refusedEnvironments")
	public void refusesLaunchOnItsRoute(Map<String, String> environment, String reason) throws IOException
	{
		StringWriter errors = new StringWriter();
		ByteArrayOutputStream output = new ByteArrayOutputStream();

		int status = ClaudeRunnerCli.launch(new String[]{"--project", "project", "--model", "sonnet", "--effort",
			"low"}, environment, Yielding.waiting(), new StringReader(""), output, new PrintWriter(errors, true));

		requireThat(status, "status").isEqualTo(HarnessRunnerOptions.REFUSED_LAUNCH_STATUS);
		requireThat(errors.toString(), "errors").contains(reason);
		requireThat(output.size(), "outputSize").isZero();
	}

	/**
	 * Creates an artifact that holds one CAT Claude agent definition.
	 *
	 * @param root        the test's directory
	 * @param frontmatter the definition's frontmatter fields, one per line
	 * @return the artifact
	 * @throws IOException if the definition cannot be written
	 */
	private static Path artifactWithAgent(Path root, String frontmatter) throws IOException
	{
		Path artifact = root.resolve("artifact");
		Path agents = Files.createDirectories(artifact.resolve("agents"));
		Files.writeString(agents.resolve(AGENT + ".md"), "---\nname: " + AGENT + "\n" + frontmatter +
			"---\nReview the change.\n");
		return artifact;
	}

	/**
	 * Verifies that a launch whose source home holds no Claude authentication is refused with the refusal status before
	 * it creates a nested session, naming the files that the runner read, although the runner's own environment and
	 * home folder hold a credential: only the source home's files decide.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void refusesSourceHomeWithoutAuthentication() throws IOException
	{
		// Requirement: R-I14
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("source-home-")).toRealPath();
			Path source = SourceHomes.create(root, "source");
			SourceHomes.settings(source, """
				{"permissions": {"deny": []}}
				""");
			Path runnerHome = SourceHomes.create(root, "runner");
			SourceHomes.storedLogin(runnerHome);
			Map<String, String> environment = Map.of("PATH", "", Platform.current().homeVariable(),
				runnerHome.toString(), "ANTHROPIC_API_KEY", SourceHomes.SECRET);
			StringWriter errors = new StringWriter();

			int status = launchWithAuthentication(root, List.of("--home", source.toString()), environment, errors);

			requireThat(status, "status").isEqualTo(HarnessRunnerOptions.REFUSED_LAUNCH_STATUS);
			requireNoAuthenticationRefusal(errors.toString(), root, source);
			requireThat(Files.exists(root.resolve("results")), "resultsFolderExists").isFalse();
		}
	}

	/**
	 * Verifies that a launch whose source home's only Claude credential is a {@code /login} login, in
	 * {@code .credentials.json}, is refused with the refusal status before it creates a nested session, because sessions
	 * do not use such a login, and that the refusal names {@code claude setup-token} and the {@code claude-credential}
	 * command that saves CAT's credential file for that source home, by the launcher's absolute path.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void refusesLoginOnlySourceHome() throws IOException
	{
		// Requirement: R-I14
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("source-home-")).toRealPath();
			Path source = SourceHomes.create(root, "source");
			SourceHomes.storedLogin(source);
			Map<String, String> environment = Map.of("PATH", "", Platform.current().homeVariable(),
				SourceHomes.create(root, "runner").toString());
			StringWriter errors = new StringWriter();

			int status = launchWithAuthentication(root, List.of("--home", source.toString()), environment, errors);

			requireThat(status, "status").isEqualTo(HarnessRunnerOptions.REFUSED_LAUNCH_STATUS);
			requireNoAuthenticationRefusal(errors.toString(), root, source);
			requireThat(Files.exists(root.resolve("results")), "resultsFolderExists").isFalse();
		}
	}

	/**
	 * Requires the refusal of a source home without Claude authentication: it names the files that the runner read,
	 * says that sessions do not use a {@code /login} login, names {@code claude setup-token} and the
	 * {@code claude-credential set} command for the source home by the launcher's absolute path, and quotes no secret.
	 *
	 * @param errors what the launch printed
	 * @param root   the test's directory, which holds the plugin folder that the launch names
	 * @param source the source home
	 */
	private static void requireNoAuthenticationRefusal(String errors, Path root, Path source)
	{
		requireThat(errors, "errors").contains(source.resolve(".claude/settings.json").toString()).
			contains(source.resolve(".cat/claude/.credentials.json").toString()).contains("/login").
			contains("claude setup-token").contains("sk-ant-usr").
			contains(root.resolve("plugin/bin/claude-credential") + " set --home " + source).
			doesNotContain(SourceHomes.SECRET).doesNotContain(SourceHomes.SETUP_TOKEN);
	}

	/**
	 * Verifies that a launch whose source home's CAT credential file is unusable is refused with the refusal status
	 * before it creates a nested session, naming the file and the fault, and for a token of another kind both accepted
	 * forms, without quoting the file's token.
	 *
	 * @param fault    the fault that the test gives the file
	 * @param expected text that the refusal names for the fault
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test(dataProvider = "unusableCatCredentials")
	public void refusesUnusableCatCredential(String fault, List<String> expected) throws IOException
	{
		// Requirement: R-I14
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("source-home-")).toRealPath();
			Path source = SourceHomes.create(root, "source");
			Path file = source.resolve(".cat/claude/.credentials.json");
			String valid = """
				{"format_version": 1, "token": "%s"}
				""".formatted(SourceHomes.SECRET);
			switch (fault)
			{
				case "mode" -> SourceHomes.readableByOthers(SourceHomes.catCredentialFile(source, valid));
				case "link" ->
				{
					Path target = SourceHomes.secret(root.resolve("elsewhere/credentials.json"));
					Files.writeString(target, valid);
					Files.createDirectories(file.getParent());
					Files.createSymbolicLink(file, target);
				}
				case "prefix" -> SourceHomes.catCredential(source, "sk-proj-fixture");
				case "field" -> SourceHomes.catCredentialFile(source, """
					{"format_version": 1, "token": "%s", "%s": "api_key"}
					""".formatted(SourceHomes.SECRET, RetiredNames.RECORD_FIELD));
				case "version" -> SourceHomes.catCredentialFile(source, """
					{"format_version": 2, "token": "%s"}
					""".formatted(SourceHomes.SECRET));
				case "array" -> SourceHomes.catCredentialFile(source, "[\"" + SourceHomes.SECRET + "\"]");
				case "size" -> SourceHomes.catCredentialFile(source, """
					{"format_version": 1, "token": "%s%s"}
					""".formatted(SourceHomes.SECRET, "x".repeat(16 * 1024)));
				default -> throw new AssertionError(fault);
			}
			Map<String, String> environment = Map.of("PATH", "", Platform.current().homeVariable(),
				SourceHomes.create(root, "runner").toString());
			StringWriter errors = new StringWriter();

			int status = launchWithAuthentication(root, List.of("--home", source.toString()), environment, errors);

			requireThat(status, "status").isEqualTo(HarnessRunnerOptions.REFUSED_LAUNCH_STATUS);
			requireThat(errors.toString(), "errors").contains(file.toString()).doesNotContain(SourceHomes.SECRET).
				doesNotContain("sk-proj-fixture");
			for (String text : expected)
				requireThat(errors.toString(), "errors").contains(text);
			requireThat(Files.exists(root.resolve("results")), "resultsFolderExists").isFalse();
		}
	}

	/**
	 * Returns the faults of a CAT credential file, each with the text that its refusal names.
	 *
	 * @return the faults
	 */
	@DataProvider
	public static Object[][] unusableCatCredentials()
	{
		return new Object[][]
		{
			// Other users may read the file
			{"mode", SourceHomes.readableByOthersReasons()},
			// Anyone who may write the folder can change a link's target
			{"link", List.of("symbolic link")},
			// The token is neither an Anthropic API key, a setup token nor a token that the user's account issued
			{"prefix", List.of("sk-ant-api", "sk-ant-oat", "sk-ant-usr", "claude setup-token")},
			// The file holds a field beyond the format's
			{"field", List.of(RetiredNames.RECORD_FIELD)},
			// The file is in a later format
			{"version", List.of("format_version")},
			// The file holds no JSON object
			{"array", List.of("JSON object")},
			// The file is larger than the format allows
			{"size", List.of("16384")}
		};
	}

	/**
	 * Verifies that a launch whose source home holds only CAT's credential file goes on to start its session, as far as
	 * a test without a CAT artifact goes.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void startsLaunchWithOnlyCatCredential() throws IOException
	{
		// Requirement: R-I14
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("source-home-")).toRealPath();
			Path home = SourceHomes.create(root, "runner");
			SourceHomes.catCredential(home, SourceHomes.SETUP_TOKEN);
			StringWriter errors = new StringWriter();

			String path = SandboxPrograms.path(root);
			requireLaunchStarts(() -> launchWithAuthentication(root, List.of(),
				Map.of("PATH", path, Platform.current().homeVariable(), home.toString()), errors), errors);
		}
	}

	/**
	 * Verifies that a launch whose bound denies reading CAT's credential file of the source home is refused with the
	 * refusal status, naming the file and the denial.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void refusesCatCredentialThatBoundDenies() throws IOException
	{
		// Requirement: R-I14
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("source-home-")).toRealPath();
			Path source = SourceHomes.create(root, "source");
			Path file = SourceHomes.catCredential(source, SourceHomes.SETUP_TOKEN);
			Path denied = source.resolve(".cat");
			Map<String, String> environment = Map.of("PATH", "", Platform.current().homeVariable(),
				SourceHomes.create(root, "runner").toString());
			StringWriter errors = new StringWriter();

			int status = launchWithAuthentication(root, List.of("--home", source.toString()), environment, errors,
				List.of(denied));

			requireThat(status, "status").isEqualTo(HarnessRunnerOptions.REFUSED_LAUNCH_STATUS);
			requireThat(errors.toString(), "errors").contains(file.toString()).doesNotContain(SourceHomes.SETUP_TOKEN);
			requireThat(errors.toString().replace(file.toString(), ""), "denial").contains(denied.toString());
			requireThat(Files.exists(root.resolve("results")), "resultsFolderExists").isFalse();
		}
	}

	/**
	 * Verifies that a launch whose CAT credential file lies inside the project folder goes on to start its session
	 * when only the launch's own {@code --deny-read} of the project covers the file, because the requesting session
	 * may read the file and the session that is measured never reads it.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void startsCredentialInLaunchDeniedProject() throws IOException
	{
		// Requirement: R-I14
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("source-home-")).toRealPath();
			Path project = Files.createDirectories(root.resolve("project"));
			Path source = SourceHomes.create(project, "source");
			SourceHomes.catCredential(source, SourceHomes.SETUP_TOKEN);
			Map<String, String> environment = Map.of("PATH", SandboxPrograms.path(root),
				Platform.current().homeVariable(), SourceHomes.create(root, "runner").toString());
			StringWriter errors = new StringWriter();

			requireLaunchStarts(() -> launchWithAuthentication(root, List.of("--home", source.toString()), environment,
				errors, List.of(), List.of(project)), errors);
		}
	}

	/**
	 * Verifies that a launch whose CAT credential file lies inside the project folder goes on to start its session when
	 * the requesting session's sandbox denies a wider folder and re-allows the project, and the launch also denies the
	 * project, because the requesting session may read the file.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void startsCredentialUnderParentReallowance() throws IOException
	{
		// Requirement: R-I14
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("source-home-")).toRealPath();
			Path project = Files.createDirectories(root.resolve("project"));
			Path source = SourceHomes.create(project, "source");
			SourceHomes.catCredential(source, SourceHomes.SETUP_TOKEN);
			Map<String, String> environment = Map.of("PATH", SandboxPrograms.path(root),
				Platform.current().homeVariable(), SourceHomes.create(root, "runner").toString());
			StringWriter errors = new StringWriter();

			requireLaunchStarts(() -> launchWithAuthentication(root, List.of("--home", source.toString()), environment,
				errors, List.of(root), List.of(project), List.of(project)), errors);
		}
	}

	/**
	 * Returns what the requesting session's own sandbox denies, beside the launch's denial of the project folder.
	 *
	 * @return {@code true} if the requester denies the whole project folder, {@code false} if it denies only the
	 *   folder that holds the credential file
	 */
	@DataProvider
	public Object[][] requesterDenials()
	{
		return new Object[][]
			{
				{true},
				{false}
			};
	}

	/**
	 * Verifies that a launch whose CAT credential file lies inside the project folder is refused when the requesting
	 * session's own sandbox denies reading the file, whether or not the launch also denies the project, and that the
	 * refusal blames the requesting session's sandbox.
	 *
	 * @param requesterDeniesProject {@code true} if the requesting session denies the project folder, and
	 *                               {@code false} if it denies only the folder that holds the credential
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test(dataProvider = "requesterDenials")
	public void refusesCredentialRequesterDenies(boolean requesterDeniesProject) throws IOException
	{
		// Requirement: R-I14
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("source-home-")).toRealPath();
			Path project = Files.createDirectories(root.resolve("project"));
			Path source = SourceHomes.create(project, "source");
			Path file = SourceHomes.catCredential(source, SourceHomes.SETUP_TOKEN);
			Path denied;
			if (requesterDeniesProject)
				denied = project;
			else
				denied = source.resolve(".cat");
			Map<String, String> environment = Map.of("PATH", "", Platform.current().homeVariable(),
				SourceHomes.create(root, "runner").toString());
			StringWriter errors = new StringWriter();

			int status = launchWithAuthentication(root, List.of("--home", source.toString()), environment, errors,
				List.of(denied), List.of(project));

			requireThat(status, "status").isEqualTo(HarnessRunnerOptions.REFUSED_LAUNCH_STATUS);
			requireThat(errors.toString(), "errors").contains(file.toString()).
				contains("the sandbox of the session that requests it denies reading").
				doesNotContain(SourceHomes.SETUP_TOKEN);
			requireThat(errors.toString().replace(file.toString(), ""), "denial").contains(denied.toString());
			requireThat(Files.exists(root.resolve("results")), "resultsFolderExists").isFalse();
		}
	}

	/**
	 * Verifies that a launch whose {@code --home} names a relative path, or an absolute path that is not a folder, is
	 * refused with the refusal status before it creates a nested session, naming the option.
	 * <p>
	 * The test uses the runner's launch entry point and a real temporary directory so that it checks both path
	 * validation and the absence of a results directory after refusal.
	 *
	 * @param relative {@code true} to name a relative path, {@code false} to name a missing absolute folder
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test(dataProvider = "relativeOrMissing")
	public void refusesInvalidSourceHome(boolean relative) throws IOException
	{
		// Requirement: R-I14
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("source-home-")).toRealPath();
			Path runnerHome = SourceHomes.create(root, "runner");
			Map<String, String> environment = Map.of("PATH", "", Platform.current().homeVariable(),
				runnerHome.toString(), "ANTHROPIC_API_KEY", SourceHomes.SECRET);
			String home;
			if (relative)
				home = "relative/home";
			else
				home = root.resolve("missing").toString();
			StringWriter errors = new StringWriter();

			int status = launchWithAuthentication(root, List.of("--home", home), environment, errors);

			requireThat(status, "status").isEqualTo(HarnessRunnerOptions.REFUSED_LAUNCH_STATUS);
			requireThat(errors.toString(), "errors").contains("--home").contains(home);
			requireThat(Files.exists(root.resolve("results")), "resultsFolderExists").isFalse();
		}
	}

	/**
	 * Returns whether a source home is named by a relative path rather than by a missing absolute one.
	 *
	 * @return the choices
	 */
	@DataProvider
	public static Object[][] relativeOrMissing()
	{
		return new Object[][]{{true}, {false}};
	}

	/**
	 * Verifies that a launch whose source settings send requests to {@code ANTHROPIC_BASE_URL} and that names no class
	 * of login goes on to start its session, because the runner asks for no declaration of what a gateway bills.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void startsBaseUrlLaunchWithoutLoginClass() throws IOException
	{
		// Requirement: R-I118
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("source-home-")).toRealPath();
			Path source = SourceHomes.create(root, "source");
			SourceHomes.settings(source, """
				{"env": {"ANTHROPIC_BASE_URL": "https://gateway.example", "ANTHROPIC_AUTH_TOKEN": "%s"}}
				""".formatted(SourceHomes.SECRET));
			String path = SandboxPrograms.path(root);
			Map<String, String> environment = Map.of("PATH", path, Platform.current().homeVariable(),
				SourceHomes.create(root, "runner").toString());
			StringWriter errors = new StringWriter();

			requireLaunchStarts(() -> launchWithAuthentication(root, List.of("--home", source.toString()), environment,
				errors), errors);
		}
	}

	/**
	 * Verifies that a launch that names the retired option that declared a gateway's class of login is refused as an
	 * unknown option with the refusal status, whatever its value, before any results folder is created.
	 *
	 * @param value the option's value
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test(dataProvider = "formerLoginClassValues")
	public void refusesGatewayLoginClassAsUnknownOption(String value) throws IOException
	{
		// Requirement: R-I118
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("source-home-")).toRealPath();
			Path source = SourceHomes.create(root, "source");
			SourceHomes.settings(source, """
				{"apiKeyHelper": "printf key"}
				""");
			Map<String, String> environment = Map.of("PATH", "", Platform.current().homeVariable(),
				SourceHomes.create(root, "runner").toString(), "ANTHROPIC_API_KEY", SourceHomes.SECRET);
			StringWriter errors = new StringWriter();

			int status = launchWithAuthentication(root, List.of("--home", source.toString(), RetiredNames.OPTION,
				value), environment, errors);

			requireThat(status, "status").isEqualTo(HarnessRunnerOptions.REFUSED_LAUNCH_STATUS);
			requireThat(errors.toString(), "errors").contains("Unsupported option: " + RetiredNames.OPTION);
			requireThat(Files.exists(root.resolve("results")), "resultsFolderExists").isFalse();
		}
	}

	/**
	 * Returns values that the retired option once took and values that it never took.
	 *
	 * @return the values
	 */
	@DataProvider
	public static Object[][] formerLoginClassValues()
	{
		return new Object[][]{{"subscription"}, {"api_key"}, {"oauth"}};
	}

	/**
	 * Verifies that a launch whose source settings select a credential that the runner does not copy, a cloud provider
	 * or a profile, is refused with the refusal status, naming the setting and the settings file: the session would
	 * otherwise bill another credential than the user's own Claude Code.
	 *
	 * @param variable the {@code env} variable that selects the credential
	 * @param value    its value
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test(dataProvider = "uncopiedCredentials")
	public void refusesUncopiedCredentialSetting(String variable, String value) throws IOException
	{
		// Requirement: R-I14
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("source-home-")).toRealPath();
			Path source = SourceHomes.create(root, "source");
			Path settings = SourceHomes.settings(source, """
				{"apiKeyHelper": "printf key", "env": {"%s": "%s"}}
				""".formatted(variable, value));
			Map<String, String> environment = Map.of("PATH", "", Platform.current().homeVariable(),
				SourceHomes.create(root, "runner").toString(), "ANTHROPIC_API_KEY", SourceHomes.SECRET);
			StringWriter errors = new StringWriter();

			int status = launchWithAuthentication(root, List.of("--home", source.toString()), environment, errors);

			requireThat(status, "status").isEqualTo(HarnessRunnerOptions.REFUSED_LAUNCH_STATUS);
			requireThat(errors.toString(), "errors").contains(variable).contains(settings.toString());
			requireThat(Files.exists(root.resolve("results")), "resultsFolderExists").isFalse();
		}
	}

	/**
	 * Returns source {@code env} settings that select a credential that the runner does not copy.
	 *
	 * @return the variables and their values
	 */
	@DataProvider
	public static Object[][] uncopiedCredentials()
	{
		return new Object[][]{{"CLAUDE_CODE_USE_BEDROCK", "1"}, {"ANTHROPIC_PROFILE", "work"}};
	}

	/**
	 * Verifies that a launch that continues a nested session's harness session takes the source home's checks before it
	 * reads the nested session, so that a source home without Claude authentication is refused the same way.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void resumedLaunchTakesSourceHomeChecks() throws IOException
	{
		// Requirement: R-I14
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("source-home-")).toRealPath();
			Path source = SourceHomes.create(root, "source");
			Map<String, String> environment = Map.of("PATH", "", Platform.current().homeVariable(),
				SourceHomes.create(root, "runner").toString(), "ANTHROPIC_API_KEY", SourceHomes.SECRET);
			StringWriter errors = new StringWriter();

			int status = launchWithAuthentication(root, List.of("--home", source.toString(), "--slot-id",
				NestedSessionManager.newSlotId(Clock.systemUTC()), "--resume-slot", SESSION_ID), environment, errors);

			requireThat(status, "status").isEqualTo(HarnessRunnerOptions.REFUSED_LAUNCH_STATUS);
			requireThat(errors.toString(), "errors").contains(source.resolve(".claude/settings.json").toString());
		}
	}

	/**
	 * Verifies that the runner that a request server asks for a child's needs takes the source home's checks, so that
	 * a source home without Claude authentication refuses the report with the refusal status, naming the files that
	 * the runner read, and writes no report.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void childNeedsTakeSourceHomeChecks() throws IOException
	{
		// Requirement: R-I14
		try (HarnessRunnerScope scope = new TestHarnessRunnerScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("source-home-")).toRealPath();
			Path source = SourceHomes.create(root, "source");
			Map<String, String> environment = Map.of("PATH", "", Platform.current().homeVariable(),
				SourceHomes.create(root, "runner").toString(), "ANTHROPIC_API_KEY", SourceHomes.SECRET);
			Path report = root.resolve("needs.json");
			StringWriter errors = new StringWriter();

			int status = ClaudeRunnerCli.reportChildNeeds(scope, environment, report, new AuthenticationOptions(
				Optional.of(source), false), SourceHomes.PLUGIN, new PrintWriter(errors, true));

			requireThat(status, "status").isEqualTo(HarnessRunnerOptions.REFUSED_LAUNCH_STATUS);
			requireThat(errors.toString(), "errors").contains(source.resolve(".claude/settings.json").toString());
			requireThat(Files.exists(report), "reportWritten").isFalse();
		}
	}

	/**
	 * Verifies that without {@code --home} the runner's own home folder is the source home, and that the runner's
	 * {@code CLAUDE_CONFIG_DIR} then names the source's Claude folder, as for the user's own Claude Code; and that with
	 * {@code --home} that variable changes nothing. Each source here holds no authentication, so the refusal names the
	 * files that the runner read.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void choosesSourceClaudeFolder() throws IOException
	{
		// Requirement: R-I14
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("source-home-")).toRealPath();
			Path runnerHome = SourceHomes.create(root, "runner");
			Path configured = Files.createDirectories(root.resolve("configured"));
			Path named = SourceHomes.create(root, "named");

			StringWriter defaultErrors = new StringWriter();
			int status = launchWithAuthentication(root, List.of(), Map.of("PATH", "",
				Platform.current().homeVariable(), runnerHome.toString()), defaultErrors);
			requireThat(status, "defaultStatus").isEqualTo(HarnessRunnerOptions.REFUSED_LAUNCH_STATUS);
			requireThat(defaultErrors.toString(), "defaultErrors").contains(
				runnerHome.resolve(".claude/settings.json").toString());

			StringWriter configuredErrors = new StringWriter();
			status = launchWithAuthentication(root, List.of(), Map.of("PATH", "", Platform.current().homeVariable(),
				runnerHome.toString(), "CLAUDE_CONFIG_DIR", configured.toString()), configuredErrors);
			requireThat(status, "configuredStatus").isEqualTo(HarnessRunnerOptions.REFUSED_LAUNCH_STATUS);
			requireThat(configuredErrors.toString(), "configuredErrors").
				contains(configured.resolve("settings.json").toString()).
				doesNotContain(runnerHome.resolve(".claude").toString());

			StringWriter namedErrors = new StringWriter();
			status = launchWithAuthentication(root, List.of("--home", named.toString()), Map.of("PATH", "",
				Platform.current().homeVariable(), runnerHome.toString(), "CLAUDE_CONFIG_DIR", configured.toString()),
				namedErrors);
			requireThat(status, "namedStatus").isEqualTo(HarnessRunnerOptions.REFUSED_LAUNCH_STATUS);
			requireThat(namedErrors.toString(), "namedErrors").contains(named.resolve(".claude/settings.json").toString()).
				doesNotContain(configured.toString());
		}
	}

	/**
	 * Verifies that a launch whose source home holds only an {@code apiKeyHelper} goes on to start its session although
	 * the Claude folder holds no login and the environment no credential, which the runner's earlier login check refused,
	 * as far as a test without a CAT artifact goes.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void startsLaunchWithOnlyKeyHelper() throws IOException
	{
		// Requirement: R-I14
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("source-home-")).toRealPath();
			Path home = SourceHomes.create(root, "runner");
			SourceHomes.secret(home.resolve("key"));
			SourceHomes.settings(home, """
				{"apiKeyHelper": "cat ~/key"}
				""");
			StringWriter errors = new StringWriter();

			String path = SandboxPrograms.path(root);
			requireLaunchStarts(() -> launchWithAuthentication(root, List.of(),
				Map.of("PATH", path, Platform.current().homeVariable(), home.toString()), errors), errors);
		}
	}

	/**
	 * Verifies that a launch whose bound, which its starter names, denies reading a file that the runner reads from the
	 * source home is refused with the refusal status, naming the file and the denial, while the same launch passed on by
	 * a nested session's runner, whose bound denies those files by design, is not refused for them.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void refusesSourceFileThatBoundDenies() throws IOException
	{
		// Requirement: R-I14
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("source-home-")).toRealPath();
			Path source = SourceHomes.create(root, "source");
			Path settings = SourceHomes.settings(source, """
				{"apiKeyHelper": "printf key"}
				""");
			Path denied = source.resolve(".claude");
			Map<String, String> environment = Map.of("PATH", SandboxPrograms.path(root),
				Platform.current().homeVariable(), SourceHomes.create(root, "runner").toString());
			StringWriter errors = new StringWriter();

			int status = launchWithAuthentication(root, List.of("--home", source.toString()), environment, errors,
				List.of(denied));

			requireThat(status, "status").isEqualTo(HarnessRunnerOptions.REFUSED_LAUNCH_STATUS);
			requireThat(errors.toString(), "errors").contains(settings.toString());
			// The denied folder's path begins the file's, so the denial is named only if it remains without the file's
			requireThat(errors.toString().replace(settings.toString(), ""), "denial").contains(denied.toString());
			requireThat(Files.exists(root.resolve("results")), "resultsFolderExists").isFalse();

			StringWriter inheritedErrors = new StringWriter();
			requireLaunchStarts(() -> launchWithAuthentication(root, List.of("--home", source.toString(),
				"--inherited-source-home"), environment, inheritedErrors, List.of(denied)), inheritedErrors);
		}
	}

	/**
	 * Verifies that a launch whose bound, which its starter names, denies reading a key file of the project that the
	 * source home's helper names by a relative path is refused with the refusal status, naming the file, while the same
	 * launch passed on by a nested session's runner is not refused for it.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void refusesRelativeKeyFileThatBoundDenies() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("source-home-")).toRealPath();
			Path source = SourceHomes.create(root, "source");
			SourceHomes.settings(source, """
				{"apiKeyHelper": "cat api.key"}
				""");
			Path key = SourceHomes.secret(root.resolve("project/api.key"));
			Map<String, String> environment = Map.of("PATH", SandboxPrograms.path(root),
				Platform.current().homeVariable(), SourceHomes.create(root, "runner").toString());
			StringWriter errors = new StringWriter();

			int status = launchWithAuthentication(root, List.of("--home", source.toString()), environment, errors,
				List.of(key));

			requireThat(status, "status").isEqualTo(HarnessRunnerOptions.REFUSED_LAUNCH_STATUS);
			requireThat(errors.toString(), "errors").contains(key.toString());

			StringWriter inheritedErrors = new StringWriter();
			requireLaunchStarts(() -> launchWithAuthentication(root, List.of("--home", source.toString(),
				"--inherited-source-home"), environment, inheritedErrors, List.of(key)), inheritedErrors);
		}
	}

	/**
	 * A launch that a test runs in this process.
	 */
	@FunctionalInterface
	private interface Launch
	{
	/**
		 * Runs the launch.
		 *
		 * @return the launch's exit status
		 * @throws IOException if the launch fails without being refused
		 */
		int run() throws IOException;
	}

	/**
	 * Requires that a launch passes the checks of its source home and goes on to start its session. On Linux and
	 * macOS it fails only because the test runs no CAT artifact. On native Windows, where CAT cannot read Claude Code's
	 * sandbox, the runner refuses the session, after the checks of the source home, because its bound says that its
	 * parent has one and a session without one would reach further than its parent.
	 *
	 * @param launch the launch
	 * @param errors what the launch printed
	 */
	private static void requireLaunchStarts(Launch launch, StringWriter errors)
	{
		if (Platform.current().isWindows())
		{
			int status = assertDoesNotThrow(launch);
			requireThat(status, "status").isEqualTo(HarnessRunnerOptions.REFUSED_LAUNCH_STATUS);
			requireThat(errors.toString(), "errors").contains("CAT cannot read yet what that sandbox lets commands do");
			return;
		}
		IOException failure = expectThrows(IOException.class, launch::run);
		// The session starts and fails only because the test runs no CAT artifact
		requireThat(failure, "failure").isNotInstanceOf(SessionRefusedException.class);
		requireThat(errors.toString(), "errors").isEmpty();
	}

	/**
	 * Runs a launch that must not throw.
	 *
	 * @param launch the launch
	 * @return the launch's exit status
	 */
	private static int assertDoesNotThrow(Launch launch)
	{
		try
		{
			return launch.run();
		}
		catch (IOException e)
		{
			throw new AssertionError("The launch failed instead of being refused", e);
		}
	}

	/**
	 * Returns the environment of a runner whose own home folder is the source home of its launches, below a folder, and
	 * holds an {@code apiKeyHelper}, for a test whose subject is not the session's credential.
	 *
	 * @param root the folder that receives the home folder
	 * @return the environment
	 * @throws IOException if the home folder cannot be written
	 */
	private static Map<String, String> sourceHome(Path root) throws IOException
	{
		Path home = SourceHomes.create(root, "runner-home");
		SourceHomes.settings(home, """
			{"apiKeyHelper": "cat key"}
			""");
		return Map.of("PATH", "", Platform.current().homeVariable(), home.toString());
	}

	/**
	 * Runs a launch in this process, as CAT's own starter starts it with a bound that denies nothing and a capacity
	 * slot that the starter holds, and returns its exit status.
	 *
	 * @param root        the test's directory, which holds the project and the results folder
	 * @param options     the launch's options beyond its project, results folder, profile and bound
	 * @param environment the runner's environment
	 * @param errors      receives why the launch was refused
	 * @return the exit status
	 * @throws IOException if the launch fails without being refused
	 */
	private static int launchWithAuthentication(Path root, List<String> options, Map<String, String> environment,
		StringWriter errors) throws IOException
	{
		return launchWithAuthentication(root, options, environment, errors, List.of());
	}

	/**
	 * Runs a launch in this process, as CAT's own starter starts it with a bound and a capacity slot that the starter
	 * holds, and returns its exit status.
	 *
	 * @param root        the test's directory, which holds the project and the results folder
	 * @param options     the launch's options beyond its project, results folder, profile and bound
	 * @param environment the runner's environment
	 * @param errors      receives why the launch was refused
	 * @param readDenials the files and folders that the requesting session's own policy denies the session reading
	 * @return the exit status
	 * @throws IOException if the launch fails without being refused
	 */
	private static int launchWithAuthentication(Path root, List<String> options, Map<String, String> environment,
		StringWriter errors, List<Path> readDenials) throws IOException
	{
		return launchWithAuthentication(root, options, environment, errors, readDenials, List.of());
	}

	/**
	 * Runs a launch in this process, as CAT's own starter starts it with a bound and a capacity slot that the starter
	 * holds, and returns its exit status.
	 *
	 * @param root          the test's directory, which holds the project and the results folder
	 * @param options       the launch's options beyond its project, results folder, profile and bound
	 * @param environment   the runner's environment
	 * @param errors        receives why the launch was refused
	 * @param parentDenials the files and folders that the requesting session's own policy denies the session reading
	 * @param launchDenials the files and folders that the launch itself denies the session reading, with
	 *                      {@code --deny-read}
	 * @return the exit status
	 * @throws IOException if the launch fails without being refused
	 */
	private static int launchWithAuthentication(Path root, List<String> options, Map<String, String> environment,
		StringWriter errors, List<Path> parentDenials, List<Path> launchDenials) throws IOException
	{
		return launchWithAuthentication(root, options, environment, errors, parentDenials, launchDenials, List.of());
	}

	/**
	 * Runs a launch in this process, as CAT's own starter starts it with a bound and a capacity slot that the starter
	 * holds, and returns its exit status.
	 *
	 * @param root          the test's directory, which holds the project and the results folder
	 * @param options       the launch's options beyond its project, results folder, profile and bound
	 * @param environment   the runner's environment
	 * @param errors        receives why the launch was refused
	 * @param parentDenials the files and folders that the requesting session's own policy denies the session reading
	 * @param launchDenials the files and folders that the launch itself denies the session reading, with
	 *                      {@code --deny-read}
	 * @param parentReallowances the files and folders inside the requesting session's denials that its own policy lets
	 *                      it read
	 * @return the exit status
	 * @throws IOException if the launch fails without being refused
	 */
	private static int launchWithAuthentication(Path root, List<String> options, Map<String, String> environment,
		StringWriter errors, List<Path> parentDenials, List<Path> launchDenials, List<Path> parentReallowances)
		throws IOException
	{
		Path project = Files.createDirectories(root.resolve("project"));
		JsonMapper json = JsonMapper.builder().build();
		List<String> parent = new ArrayList<>();
		for (Path denial : parentDenials)
			parent.add(json.writeValueAsString(denial.toString()));
		List<String> denials = new ArrayList<>(parent);
		for (Path denial : launchDenials)
			denials.add(json.writeValueAsString(denial.toString()));
		List<String> reallowances = new ArrayList<>();
		for (Path reallowance : parentReallowances)
			reallowances.add(json.writeValueAsString(reallowance.toString()));
		Path bound = Files.writeString(root.resolve("authentication-bound.json"), """
			{"format_version": 5, "sandboxed": true, "write_roots": [%s], "write_denials": [], "read_denials": [%s],
			 "parent_read_denials": [%s], "read_reallowances": [], "parent_read_reallowances": [%s],
			 "hosts": ["api.anthropic.com", "gateway.example"], "allow_local_binding": false,
			 "sandbox_selection": {}, "confining_session_folders": [], "parent_writes": []}
			""".formatted(json.writeValueAsString(root.toString()), String.join(", ", denials),
			String.join(", ", parent), String.join(", ", reallowances)));
		List<String> args = new ArrayList<>(List.of("--project", project.toString(), "--results",
			root.resolve("results").toString(), "--model", "sonnet", "--effort", "low",
			PolicyBoundFile.OPTION, bound.toString()));
		args.addAll(options);
		String[] launchArguments = withDigests(args.toArray(String[]::new));
		PrintWriter writer = new PrintWriter(errors, true);
		return HarnessRunnerOptions.refusingInvalidArguments(() -> ClaudeRunnerCli.launch(launchArguments,
			environment, Yielding.waiting(), new StringReader(""), new ByteArrayOutputStream(), writer,
			() -> root.resolve("plugin"), List::of, _ ->
			{
				throw new AssertionError("No session's tool scope is opened");
			}), writer);
	}

	/**
	 * Writes the files that a request server writes for a runner to read, and returns the runner's arguments that name
	 * them.
	 *
	 * @param root the test's directory, whose {@code request} subdirectory receives the files
	 * @return the arguments
	 * @throws IOException if the files cannot be written
	 */
	private static String[] argumentsWithRequestFiles(Path root) throws IOException
	{
		ChildPolicy requesting = new ChildPolicy(List.of(root.toRealPath()), List.of(), List.of(), List.of(),
			Set.of("api.anthropic.com"), false);
		Path request = root.resolve("request");
		List<String> launch = List.of("--artifact", root.resolve("artifact").toString(), "--project",
			root.resolve("project").toString(), "--results", root.resolve("results").toString(), "--model", "sonnet",
			"--effort", "low");
		List<String> arguments = new ArrayList<>(CheckedProgramFile.runnerArguments(PolicyBoundFile.boundArguments(
			JsonMapper.builder().build(), launch, request, requesting), request, root.resolve("program")));
		arguments = new ArrayList<>(WithheldRequestsReasonFile.runnerArguments(arguments, request,
			"this nested session allows no further sessions: the codex program is writable"));
		addRequestFile(arguments, ExtraPermissions.OPTION, request.resolve(ExtraPermissions.FILE_NAME), """
			{"format_version": 1, "writes": [], "hosts": []}
			""");
		addRequestFile(arguments, RunnerArguments.ANSWER_SCHEMA_OPTION, request.resolve("answer-schema.json"), """
			{"type": "object"}
			""");
		return arguments.toArray(String[]::new);
	}

	/**
	 * Verifies that the runner of a session that a sandboxed session requests receives the {@code codex} program that a
	 * request server checked, with which it can start a {@code codex} session in turn.
	 *
	 * @throws IOException          if a fixture cannot be created or the runner cannot start
	 * @throws InterruptedException if the wait for the runner is interrupted
	 * @throws SkipException        if the platform is Windows
	 */
	@Test
	public void passesCheckedProgramToRequestedRunner() throws IOException, InterruptedException
	{
		if (Platform.current().isWindows())
			throw new SkipException("The stand-in for claude-runner is a shell script");
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "requested-program-")).toRealPath();
			Path program = root.resolve("program");

			String[] arguments = requestedClaudeRunnerArguments(jvm, root, sandboxedPolicy(root), program);

			requireThat(CheckedProgramFile.read(arguments), "program").isEqualTo(Optional.of(program));
		}
	}

	/**
	 * Verifies that a sandboxed session that received a checked {@code codex} program starts the Codex runner of a Codex
	 * session that it requests, and that the runner receives that program.
	 *
	 * @throws IOException          if a fixture cannot be created or the runner cannot start
	 * @throws InterruptedException if the wait for the runner is interrupted
	 * @throws SkipException        if the platform is Windows
	 */
	@Test
	public void passesCheckedProgramToCodexRunner() throws IOException, InterruptedException
	{
		if (Platform.current().isWindows())
			throw new SkipException("The stand-in for codex-runner is a shell script");
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "requested-codex-")).toRealPath();
			Path program = root.resolve("program");
			Path codexArtifact = root.resolve("codex-artifact");
			Path received = root.resolve("received-arguments");
			Path launcher = writeStandInRunner(codexArtifact, "codex-runner", received);
			RequestedSessionStarter starter = ClaudeRunnerCli.requestedStarter(jvm, root.resolve("artifact"), Map.of(),
				program, () -> sandboxedPolicy(root), () -> "artifact=" + codexArtifact + "\nrunner=" + launcher + "\n");

			String[] arguments = receivedArguments(starter, "codex", root, received);

			requireThat(CheckedProgramFile.read(arguments), "program").isEqualTo(Optional.of(program));
		}
	}

	/**
	 * Verifies that the starter of a sandboxed session that received no checked {@code codex} program refuses the Codex
	 * session that it requests, before it looks for the Codex runner.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void refusesCodexWithoutCheckedProgram() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "runner-cli-"));
			ChildPolicy asking = sandboxedPolicy(root);

			SessionRefusedException refusal = expectThrows(SessionRefusedException.class,
				() -> ClaudeRunnerCli.requestedStarter(jvm, root.resolve("artifact"), Map.of(), null, () -> asking).
					start("codex", List.of("serve"), root));

			requireThat(refusal.getMessage(), "message").contains("Codex CAT plugin");
		}
	}

	/**
	 * Verifies that the starter of a session without a sandbox looks for the Codex runner of a requested Codex session
	 * without a checked program, which a test cannot find.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void requestsCodexWithoutSandbox() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "runner-cli-"));
			ChildPolicy asking = sandboxedPolicy(root).unsandboxed();

			IOException failure = expectThrows(IOException.class,
				() -> ClaudeRunnerCli.requestedStarter(jvm, root.resolve("artifact"), Map.of(), null, () -> asking).
					start("codex", List.of("serve"), root));

			requireThat(failure instanceof SessionRefusedException, "refused").isFalse();
		}
	}

	/**
	 * Returns the policy of a sandboxed session that may write its project.
	 *
	 * @param root the test's directory, which holds the project
	 * @return the policy
	 */
	private static ChildPolicy sandboxedPolicy(Path root)
	{
		return new ChildPolicy(List.of(root.resolve("asking-session-project")), List.of(), List.of(), List.of(), Set.of(),
			false);
	}

	/**
	 * Has a session request a Claude Code session, whose runner a shell script stands in for, and returns the options
	 * that the script received.
	 *
	 * @param jvm            the test's process scope
	 * @param root           the test's directory, which receives the script and the requested session's directory
	 * @param asking         the requesting session's policy
	 * @param checkedProgram the {@code codex} program that a request server checked, or {@code null} if none was
	 *                       checked
	 * @return the options
	 * @throws IOException          if a fixture cannot be created or the runner cannot start
	 * @throws InterruptedException if the wait for the runner is interrupted
	 */
	private static String[] requestedClaudeRunnerArguments(TestJvmScope jvm, Path root, ChildPolicy asking,
		Path checkedProgram) throws IOException, InterruptedException
	{
		Path artifact = root.resolve("artifact");
		Path received = root.resolve("received-arguments");
		writeStandInRunner(artifact, "claude-runner", received);

		return receivedArguments(ClaudeRunnerCli.requestedStarter(jvm, artifact, Map.of(), checkedProgram, () -> asking),
			"claude", root, received);
	}

	/**
	 * Writes a shell script that stands in for a runner and records the arguments that it receives.
	 *
	 * @param artifact the folder of the runner's plugin, whose {@code bin} folder receives the script
	 * @param name     the runner's file name
	 * @param received the file that receives the arguments, one per line
	 * @return the script
	 * @throws IOException if the script cannot be written
	 */
	private static Path writeStandInRunner(Path artifact, String name, Path received) throws IOException
	{
		Path launcher = Files.writeString(Files.createDirectories(artifact.resolve("bin")).resolve(name),
			"#!/bin/sh\nprintf '%s\\n' \"$@\" > '" + received + "'\n");
		Files.setPosixFilePermissions(launcher, PosixFilePermissions.fromString("rwxr-xr-x"));
		return launcher;
	}

	/**
	 * Has a starter start the stand-in for a runner, and returns the arguments that the stand-in received.
	 *
	 * @param starter  starts the runner of a requested session
	 * @param harness  the requested harness's identifier
	 * @param root     the test's directory, which receives the requested session's directory
	 * @param received the file that the stand-in records its arguments in
	 * @return the arguments
	 * @throws IOException          if the runner cannot start or recorded nothing
	 * @throws InterruptedException if the wait for the runner is interrupted
	 */
	private static String[] receivedArguments(RequestedSessionStarter starter, String harness, Path root, Path received)
		throws IOException, InterruptedException
	{
		Path requestedSession = Files.createDirectory(root.resolve("requested-session"));

		boolean ended;
		try (Process runner = starter.start(harness, List.of(), requestedSession))
		{
			ended = runner.waitFor(30, TimeUnit.SECONDS);
			runner.destroyForcibly();
		}

		requireThat(ended, "runnerEnded").isTrue();
		return Files.readAllLines(received).toArray(String[]::new);
	}

	/**
	 * Writes a file that a request server writes for a runner to read, and adds to the runner's arguments the option
	 * that names the file and the option that states the SHA-256 digest of its bytes.
	 *
	 * @param arguments receives the options
	 * @param option    the option that names the file
	 * @param file      the file
	 * @param content   the file's text
	 * @throws IOException if the file cannot be written
	 */
	private static void addRequestFile(List<String> arguments, String option, Path file, String content)
		throws IOException
	{
		byte[] bytes = content.getBytes(UTF_8);
		Files.write(file, bytes);
		arguments.addAll(List.of(option, file.toString(), option + "-sha256", Sha256.of(bytes).hex()));
	}

	/**
	 * Runs a launch until it asks for capacity, which it does once it has read the files that its arguments name, and
	 * then stops it with an {@code IllegalStateException}.
	 *
	 * @param jvm  the test's process scope
	 * @param root the test's directory, which holds the source home
	 * @param args the launch's arguments
	 * @throws IOException if the launch is refused or fails before it asks for capacity
	 */
	private static void serveUntilCapacity(TestJvmScope jvm, Path root, String[] args) throws IOException
	{
		ClaudeRunnerCli.serve(jvm, args, new StringReader(""), new StringWriter(), new PrintWriter(Writer.nullWriter()),
			sourceHome(root), _ ->
		{
			throw new IllegalStateException("Capacity requested");
		});
	}
}
