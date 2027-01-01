package com.holdmyspot.cat.codex.runner.test;

import com.holdmyspot.cat.common.fakes.test.RetiredNames;
import com.holdmyspot.cat.common.fakes.test.TestJvmScope;

import static java.nio.charset.StandardCharsets.UTF_8;
import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.codex.optimizer.CodexInstalledCopies;
import com.holdmyspot.cat.codex.runner.CodexRunnerCli;
import com.holdmyspot.cat.codex.test.CodexRollouts;
import com.holdmyspot.cat.codex.secrets.CodexRunnerCliAccess;
import com.holdmyspot.cat.codex.secrets.CodexRunnerCliSecrets;
import com.holdmyspot.cat.common.InstalledCopies;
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
import com.holdmyspot.cat.common.runner.HarnessTemporaryRoot;
import com.holdmyspot.cat.common.runner.HookComparisonLaunch;
import com.holdmyspot.cat.common.runner.InvalidArgumentsException;
import com.holdmyspot.cat.common.runner.NestedSessionManager;
import com.holdmyspot.cat.common.runner.ParentSandbox;
import com.holdmyspot.cat.common.runner.SessionRequestAccess;
import com.holdmyspot.cat.common.runner.launcher.RunnerArguments;
import com.holdmyspot.cat.common.runner.login.CodexLoginService;
import com.holdmyspot.cat.common.runner.policy.CheckedHarnessPrograms;
import com.holdmyspot.cat.common.runner.policy.CheckedProgramFile;
import com.holdmyspot.cat.common.runner.policy.ChildNeedsReport;
import com.holdmyspot.cat.common.runner.policy.ChildPolicy;
import com.holdmyspot.cat.common.runner.policy.ExtraPermissions;
import com.holdmyspot.cat.common.runner.policy.HostAccess;
import com.holdmyspot.cat.common.runner.policy.ParentPolicy;
import com.holdmyspot.cat.common.runner.policy.ParentWrites;
import com.holdmyspot.cat.common.runner.policy.PolicyBoundFile;
import com.holdmyspot.cat.common.runner.policy.RunnerInputFile;
import com.holdmyspot.cat.common.runner.policy.SessionRefusedException;
import com.holdmyspot.cat.common.runner.policy.WithheldRequestsReasonFile;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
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
 * Tests {@link CodexRunnerCli}.
 */
public final class CodexRunnerCliTest
{
	/**
	 * The working directory of a launch whose environment names no home folder, so that the launcher never resolves
	 * it.
	 */
	private static final Path WORKING_DIRECTORY = Path.of("/working-directory");
	/**
	 * A Codex thread ID in canonical form.
	 */
	private static final String THREAD_ID = "01a147d8-bf56-7283-92b4-12dcaeb53738";
	/**
	 * The name of the CAT agent definition in a test artifact.
	 */
	private static final String AGENT = "probe-agent";
	private static final CodexRunnerCliAccess ACCESS = CodexRunnerCliSecrets.getCodexRunnerCliAccess();

	/**
	 * Refuses forwarded or marked comparison commands before reading a launch or opening a native process.
	 */
	@Test
	public void reservesComparisonForRequestServer()
	{
		String option = HookComparisonLaunch.OPTION;
		String[] command = {"serve", option};
		List<Map<String, String>> marked = List.of(Map.of("CODEX_THREAD_ID", THREAD_ID),
			Map.of("CLAUDECODE", "1"), Map.of("CODEX_THREAD_ID", ""),
			Map.of(SessionRequestAccess.REQUESTS_VARIABLE, "/requests"));
		for (Map<String, String> environment : marked)
		{
			StringWriter errors = new StringWriter();
			requireThat(CodexRunnerCli.refusesLaunch(command, WORKING_DIRECTORY, environment, Platform.LINUX_X64,
				new PrintWriter(errors)), "refused").isTrue();
			requireThat(errors.toString(), "reason").contains("Only the request server");
		}

		StringWriter malformed = new StringWriter();
		requireThat(CodexRunnerCli.refusesLaunch(new String[]{"serve", option, "extra"}, WORKING_DIRECTORY, Map.of(),
			Platform.LINUX_X64, new PrintWriter(malformed)), "malformed").isTrue();
		requireThat(malformed.toString(), "reason").contains("Only the request server");

		StringWriter internal = new StringWriter();
		requireThat(CodexRunnerCli.refusesLaunch(command, WORKING_DIRECTORY, Map.of(), Platform.LINUX_X64,
			new PrintWriter(internal)), "markerFree").isFalse();
		requireThat(internal.toString(), "reason").isEmpty();
	}

	/**
	 * Verifies that in a Codex thread a runner command keeps its nested sessions in the temporary directory of the
	 * thread's CAT session directory in the nearest CAT project.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void defaultsResultsFolderToSessionTemp() throws IOException
	{
		// Requirement: R-W13
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path project = cleanup.add(Files.createTempDirectory("codex-runner-cli-"));
			Files.createDirectories(project.resolve(".cat"));
			Path folder = Files.createDirectories(project.resolve("src"));
			CodexRollouts.write(project.resolve("codex-home"), THREAD_ID, THREAD_ID, project, folder);

			try (ToolScope scope = ACCESS.toolScope(Map.of("CODEX_THREAD_ID", THREAD_ID,
				"CODEX_HOME", project.resolve("codex-home").toString()), Yielding.waiting(), GitProjects.IGNORING, _ -> {}))
			{
				HarnessRunnerOptions options = HarnessRunnerOptions.parse(new String[]{"--artifact",
					project.resolve("artifact").toAbsolutePath().toString(), "--model", "gpt-6-luna", "--effort", "low"},
					"codex", HarnessTemporaryRoot.from(scope));

				Path sessionTemp = project.toRealPath().resolve(".cat/sessions").resolve(THREAD_ID).resolve("temp");
				requireThat(options.resultsFolder().getParent(), "resultsFolderParent").isEqualTo(sessionTemp);
				requireThat(sessionTemp.resolveSibling("session.json"), "marker").isRegularFile();
			}
		}
	}

	/**
	 * Verifies that without {@code CODEX_THREAD_ID} a runner command must name {@code --results}, and that the refusal
	 * names the variable.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void requiresResultsWithoutThreadId() throws IOException
	{
		// Requirement: R-W13
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path project = cleanup.add(Files.createTempDirectory("codex-runner-cli-"));
			Files.createDirectories(project.resolve(".cat"));
			String[] args = {"--artifact", project.resolve("artifact").toAbsolutePath().toString(), "--model",
				"gpt-6-luna", "--effort", "low"};
			try (ToolScope scope = ACCESS.toolScope(Map.of(), Yielding.waiting(), GitProjects.IGNORING, _ -> {}))
			{
				HarnessRunnerOptions.parse(args, "codex", HarnessTemporaryRoot.from(scope));
				throw new AssertionError("A command without a thread or --results chose a results folder");
			}
			catch (IllegalArgumentException e)
			{
				requireThat(e.getMessage(), "message").contains("--results").contains("CODEX_THREAD_ID");
			}
			requireThat(Files.exists(project.resolve(".cat/sessions")), "sessionsRootExists").isFalse();
		}
	}

	/**
	 * Verifies the bridge command reads the session's tool-output token limit, and that a command without one keeps
	 * Codex's default.
	 */
	@Test
	public void readsTheToolOutputTokenLimit()
	{
		requireThat(CodexRunnerCli.toolOutputTokenLimit(new String[]{"serve", "--artifact", "/artifact",
			"--tool-output-token-limit", "5000", "--install-cat"}), "limited").isEqualTo(5000);
		requireThat(CodexRunnerCli.toolOutputTokenLimit(new String[]{"serve", "--artifact", "/artifact"}),
			"unlimited").isEqualTo(0);
	}

	/**
	 * Returns tool-output token limits that are missing or not a positive number.
	 *
	 * @return the bridge commands
	 */
	@DataProvider
	public Object[][] invalidLimits()
	{
		return new Object[][]{{new String[]{"serve", "--tool-output-token-limit"}},
			{new String[]{"serve", "--tool-output-token-limit", "--install-cat"}},
			{new String[]{"serve", "--tool-output-token-limit", "0"}},
			{new String[]{"serve", "--tool-output-token-limit", "many"}}};
	}

	/**
	 * Verifies a tool-output token limit that is missing or not a positive number is refused.
	 *
	 * @param args the bridge command
	 */
	@Test(dataProvider = "invalidLimits", expectedExceptions = IllegalArgumentException.class)
	public void refusesAnInvalidToolOutputTokenLimit(String[] args)
	{
		CodexRunnerCli.toolOutputTokenLimit(args);
	}

	/**
	 * Verifies that each {@code --read-only-evidence} option of a bridge command names one path that the session may
	 * read but not change, in order.
	 *
	 * @throws IOException if the options cannot be parsed
	 */
	@Test
	public void parsesReadOnlyEvidence() throws IOException
	{
		Path effects = Path.of("/results/trial/project").toAbsolutePath();
		Path artifacts = Path.of("/results/trial/artifacts").toAbsolutePath();
		HarnessRunnerOptions options = CodexRunnerCli.options(new String[]{"serve", "--artifact",
			Path.of("/artifact").toAbsolutePath().toString(), "--results", Path.of("/results").toAbsolutePath().toString(),
			"--read-only-evidence", effects.toString(), "--read-only-evidence",
			artifacts.toString(), "--model", "gpt-6-luna", "--effort", "low"}, HarnessTemporaryRoot.withoutSession(
			"no session"));

		requireThat(options.readOnlyEvidence(), "readOnlyEvidence").isEqualTo(List.of(effects, artifacts));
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
			List<String> arguments = WithheldRequestsReasonFile.runnerArguments(List.of("serve", "--artifact",
				root.resolve("artifact").toString(), "--results", root.resolve("results").toString(), "--model", "gpt-6-luna",
				"--effort", "low"), root.resolve("request"), reason);

			HarnessRunnerOptions options = CodexRunnerCli.options(arguments.toArray(String[]::new),
				HarnessTemporaryRoot.withoutSession("no session"));

			requireThat(options.withheldRequestsReason(), "withheldRequestsReason").isEqualTo(reason);
		}
	}

	/**
	 * Returns bridge commands whose {@code --read-only-evidence} names no path.
	 *
	 * @return the bridge commands
	 */
	@DataProvider
	public Object[][] missingEvidence()
	{
		String artifact = Path.of("/artifact").toAbsolutePath().toString();
		String resultsFolder = Path.of("/results").toAbsolutePath().toString();
		return new Object[][]{{new String[]{"serve", "--artifact", artifact, "--results", resultsFolder,
			"--read-only-evidence"}}, {new String[]{"serve", "--artifact", artifact, "--results", resultsFolder,
			"--read-only-evidence", "--install-cat"}}};
	}

	/**
	 * Verifies that a bridge command whose {@code --read-only-evidence} names no path is refused with the message
	 * that the Claude runner gives.
	 *
	 * @param args the bridge command
	 * @throws IOException if the options cannot be parsed
	 */
	@Test(dataProvider = "missingEvidence", expectedExceptions = IllegalArgumentException.class,
		expectedExceptionsMessageRegExp = "Missing path after --read-only-evidence")
	public void refusesMissingEvidencePath(String[] args) throws IOException
	{
		CodexRunnerCli.options(args, HarnessTemporaryRoot.withoutSession("no session"));
	}

	/**
	 * Verifies that a relative {@code --read-only-evidence} path is refused, naming the path, because the session
	 * could resolve it against a directory other than the one that holds the evidence.
	 *
	 * @throws IOException if the options cannot be parsed
	 */
	@Test(expectedExceptions = IllegalArgumentException.class,
		expectedExceptionsMessageRegExp = ".*trial[/\\\\]project.*")
	public void refusesRelativeEvidencePath() throws IOException
	{
		CodexRunnerCli.options(new String[]{"serve", "--artifact", Path.of("/artifact").toAbsolutePath().toString(),
			"--results", Path.of("/results").toAbsolutePath().toString(), "--read-only-evidence", "trial/project",
			"--model", "gpt-6-luna", "--effort", "low"},
			HarnessTemporaryRoot.withoutSession("no session"));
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
				String[] args = withSandboxedBound(root, "serve", "--artifact", root.resolve("artifact").toString(),
					"--project", root.resolve("project").toString(), "--results", root.resolve("results").toString(),
					"--capacity-wait", "5", "--model", "gpt-6-luna", "--effort", "low");
				try (HarnessCapacity.Permit _ = capacity.acquire())
				{
					CodexRunnerCli.serve(jvm, args, new StringReader(""), new StringWriter(),
						new PrintWriter(Writer.nullWriter()), CodexSourceHomes.runnerEnvironment(root), _ -> capacity);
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
	 * Verifies that starting {@code codex-runner} marks a Codex nested session as failed when the runner that owned it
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
	 * Verifies that starting {@code codex-runner} leaves a Codex nested session running when the runner that owns it is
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
		return manager.create("codex").directory().resolve("control/session.json");
	}

	/**
	 * Starts {@code codex-runner}, which stops when it asks for capacity: it asks only after the steps that it takes
	 * when it starts to prepare its nested sessions.
	 *
	 * @param jvm  the test's process scope
	 * @param root the test's directory, whose {@code runs} subdirectory holds the nested sessions
	 * @throws IOException if the launch fails before it asks for capacity
	 */
	private static void startUntilCapacityIsRequested(TestJvmScope jvm, Path root) throws IOException
	{
		String[] args = withSandboxedBound(root, "serve", "--artifact", root.resolve("artifact").toString(), "--project",
			root.resolve("project").toString(), "--results", root.resolve("results").toString(), "--model", "gpt-6-luna",
			"--effort", "low");
		try
		{
			CodexRunnerCli.serve(jvm, args, new StringReader(""), new StringWriter(), new PrintWriter(Writer.nullWriter()),
				CodexSourceHomes.runnerEnvironment(root), _ ->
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
			Map<String, String> environment = new HashMap<>(CodexSourceHomes.runnerEnvironment(root));
			try (Git.ProgramChoice _ = Git.useProgram(checked))
			{
				Git.passProgramTo(environment);
			}
			String[] args = withSandboxedBound(root, "serve", "--artifact", root.resolve("artifact").toString(), "--project",
				root.resolve("project").toString(), "--results", root.resolve("results").toString(), "--model", "gpt-6-luna",
				"--effort", "low");
			AtomicReference<String> program = new AtomicReference<>();

			expectThrows(IllegalStateException.class, () -> CodexRunnerCli.serve(jvm, args, new StringReader(""),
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
	 * Verifies that a hook comparison runner uses the Git program that the request server that started it passed, as
	 * the server does under a sandbox with the file that it checked, not the {@code git} that {@code PATH} names, and
	 * that the choice ends with the comparison.
	 */
	@Test
	public void comparesHooksWithPassedGit()
	{
		Path checked = Path.of("/checked/git").toAbsolutePath();
		Map<String, String> environment = new HashMap<>();
		try (Git.ProgramChoice _ = Git.useProgram(checked))
		{
			Git.passProgramTo(environment);
		}
		AtomicReference<String> program = new AtomicReference<>();
		// The runner reads the server's launch on the thread that performs the comparison. A launch without fields ends
		// the comparison before it starts any program.
		InputStream launch = new FilterInputStream(new ByteArrayInputStream("{}".getBytes(UTF_8)))
		{
			@Override
			public int read(byte[] buffer, int offset, int length) throws IOException
			{
				program.set(Git.program());
				return super.read(buffer, offset, length);
			}
		};
		StringWriter errors = new StringWriter();

		int status = CodexRunnerCli.compareHooks(environment, Yielding.waiting(), launch, new ByteArrayOutputStream(),
			new PrintWriter(errors, true));

		requireThat(status, "status").isEqualTo(HarnessRunnerOptions.REFUSED_LAUNCH_STATUS);
		requireThat(errors.toString(), "errors").contains("Invalid hook comparison launch");
		requireThat(program.get(), "program").isEqualTo(checked.toString());
		requireThat(Git.program(), "afterComparison").isEqualTo("git");
	}

	/**
	 * Verifies that a runner passes the programs that it starts the {@code claude} that the process that started it
	 * passed, so that a Claude runner for a nested session receives it, and that the choice ends with the launch.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void passesReceivedClaudeOn() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "runner-cli-")).toAbsolutePath();
			Path checked = root.resolve("checked/claude");
			Map<String, String> environment = new HashMap<>(CodexSourceHomes.runnerEnvironment(root));
			try (CheckedHarnessPrograms.Choice _ = CheckedHarnessPrograms.use("claude", checked))
			{
				CheckedHarnessPrograms.passTo(environment);
			}
			String[] args = withSandboxedBound(root, "serve", "--artifact", root.resolve("artifact").toString(), "--project",
				root.resolve("project").toString(), "--results", root.resolve("results").toString(), "--model", "gpt-6-luna",
				"--effort", "low");
			AtomicReference<Map<String, String>> nested = new AtomicReference<>();
			Map<String, String> afterLaunch = new HashMap<>();

			expectThrows(IllegalStateException.class, () -> CodexRunnerCli.serve(jvm, args, new StringReader(""),
				new StringWriter(), new PrintWriter(Writer.nullWriter()), environment, _ ->
				{
					Map<String, String> received = new HashMap<>();
					CheckedHarnessPrograms.passTo(received);
					nested.set(received);
					throw new IllegalStateException("Capacity requested");
				}));
			CheckedHarnessPrograms.passTo(afterLaunch);

			requireThat(CheckedHarnessPrograms.passed("claude", nested.get()), "nested").
				isEqualTo(Optional.of(checked));
			requireThat(CheckedHarnessPrograms.passed("claude", afterLaunch), "afterLaunch").
				isEqualTo(Optional.empty());
		}
	}

	/**
	 * Returns launches that lack a model, an effort or both, each with the start of the refusal.
	 *
	 * @return the profile options of each launch and the refusal's expected start
	 */
	@DataProvider
	public Object[][] incompleteProfiles()
	{
		return new Object[][]{{List.of("--effort", "low"), "Missing --model."},
			{List.of("--model", "gpt-6-luna"), "Missing --effort."},
			{List.of(), "Missing --model and --effort."}};
	}

	/**
	 * Verifies that a bridge launch without {@code --model} or {@code --effort} is refused with a message that names
	 * the missing option and where to list the supported values, before it takes a capacity slot or starts Codex.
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
				List<String> args = new ArrayList<>(List.of("serve", "--artifact", root.resolve("artifact").toString(),
					"--project", root.resolve("project").toString(), "--results", root.resolve("results").toString()));
				args.addAll(profile);
				try
				{
					// Taking capacity comes before starting Codex, so a refusal that takes none starts no session
					CodexRunnerCli.serve(jvm, args.toArray(String[]::new), new StringReader(""), new StringWriter(),
						new PrintWriter(Writer.nullWriter()), CodexSourceHomes.runnerEnvironment(root), _ ->
						{
							throw new AssertionError("The launch took a capacity slot");
						});
					throw new AssertionError("The launch was not refused");
				}
				catch (IllegalArgumentException e)
				{
					requireThat(e.getMessage(), "message").startsWith(expected).contains("`codex debug models`");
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
		return new Object[][]{{List.of("--model", "gpt-6-luna")}, {List.of("--effort", "low")},
			{List.of("--model", "gpt-6-luna", "--effort", "low")}};
	}

	/**
	 * Verifies that a bridge launch that names {@code --agent} together with {@code --model} or {@code --effort} is
	 * refused, because the agent definition supplies the profile, before it takes a capacity slot or starts Codex.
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
				Path artifact = artifactWithAgent(root, "model = \"gpt-6-luna\"\nmodel_reasoning_effort = \"high\"\n");
				List<String> args = launch(root, artifact);
				args.addAll(profile);
				try
				{
					start(jvm, root, args);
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
	 * Returns agent definitions that lack a model or an effort.
	 *
	 * @return each definition's profile fields and the field it lacks
	 */
	@DataProvider
	public Object[][] incompleteAgents()
	{
		return new Object[][]{{"model_reasoning_effort = \"high\"\n", "model"},
			{"model = \"gpt-6-luna\"\n", "model_reasoning_effort"}};
	}

	/**
	 * Verifies that an {@code --agent} launch whose agent definition does not name both a model and an effort is
	 * refused, naming the missing field, before it takes a capacity slot or starts Codex.
	 *
	 * @param fields  the definition's profile fields
	 * @param missing the field that the definition lacks
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test(dataProvider = "incompleteAgents")
	public void refusesAgentWithoutProfile(String fields, String missing) throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope())
		{
			// Requirement: R-I11
			try (TemporaryDirectories cleanup = new TemporaryDirectories())
			{
				Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "runner-cli-"));
				Path artifact = artifactWithAgent(root, fields);
				try
				{
					start(jvm, root, launch(root, artifact));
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
	 * Verifies that an {@code --agent} bridge launch without {@code --model} and {@code --effort} runs under the model
	 * and effort that the agent definition names.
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
				Path artifact = artifactWithAgent(root, "model = \"gpt-6-luna\"\nmodel_reasoning_effort = \"none\"\n");
				HarnessRunnerOptions options = CodexRunnerCli.options(new String[]{"serve", "--artifact",
					artifact.toString(), "--results", root.resolve("results").toString(), "--agent", AGENT, "--install-cat"},
					HarnessTemporaryRoot.withoutSession("no session"));
				requireThat(options.model(), "model").isEqualTo("gpt-6-luna");
				requireThat(options.effort(), "effort").isEqualTo("none");
			}
		}
	}

	/**
	 * Verifies that a runner that continues an agent's nested session runs the session under the model and effort of the
	 * launch that resumes it, rather than refusing them beside the agent.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void resumedAgentSessionTakesLaunchProfile() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "runner-cli-"));
			Path artifact = artifactWithAgent(root, "model = \"gpt-6-luna\"\nmodel_reasoning_effort = \"none\"\n");
			HarnessRunnerOptions options = CodexRunnerCli.options(new String[]{"serve", "--artifact",
				artifact.toString(), "--results", root.resolve("results").toString(), "--agent", AGENT, "--install-cat",
				"--slot-id", "s-1", "--resume-slot", "019a2b3c-4d5e-7f60-8a9b-0c1d2e3f4a5b", "--model", "gpt-5.5",
				"--effort", "high"}, HarnessTemporaryRoot.withoutSession("no session"));

			requireThat(options.model(), "model").isEqualTo("gpt-5.5");
			requireThat(options.effort(), "effort").isEqualTo("high");
			requireThat(options.resumeSlot(), "resumeSlot").isEqualTo("019a2b3c-4d5e-7f60-8a9b-0c1d2e3f4a5b");
		}
	}

	/**
	 * Returns the options of an {@code --agent} bridge launch without a profile.
	 *
	 * @param root     the test's directory
	 * @param artifact the artifact that holds the agent definition
	 * @return the launch's arguments
	 */
	private static List<String> launch(Path root, Path artifact)
	{
		return new ArrayList<>(List.of("serve", "--artifact", artifact.toString(), "--project",
			root.resolve("project").toString(), "--results", root.resolve("results").toString(), "--agent", AGENT,
			"--install-cat"));
	}

	/**
	 * Starts a launch whose capacity can never be taken, so that a launch that is not refused fails the test.
	 *
	 * @param jvm  the test's process scope
	 * @param root the test's directory
	 * @param args the launch's arguments
	 * @throws IOException if the launch is refused for its agent definition
	 */
	private static void start(TestJvmScope jvm, Path root, List<String> args) throws IOException
	{
		CodexRunnerCli.serve(jvm, args.toArray(String[]::new), new StringReader(""), new StringWriter(),
			new PrintWriter(Writer.nullWriter()), CodexSourceHomes.runnerEnvironment(root), _ ->
		{
			throw new AssertionError("The launch took a capacity slot");
		});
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
			throw new SkipException("The stand-in for codex-runner is a shell script");
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "requested-bound-")).toRealPath();
			Path writable = root.resolve("asking-session-project");
			ChildPolicy asking = new ChildPolicy(List.of(writable), List.of(), List.of(), List.of(), Set.of(), false);

			String[] arguments = requestedCodexRunnerArguments(jvm, root, asking, null);

			Path bound = root.resolve("requested-session").resolve(PolicyBoundFile.FILE_NAME);
			requireThat(List.of(arguments), "arguments").contains(PolicyBoundFile.OPTION).contains(bound.toString());
			String digest = RunnerInputFile.digest(arguments, PolicyBoundFile.OPTION).orElseThrow();
			requireThat(PolicyBoundFile.read(jvm.json(), bound, digest).parentWrites(), "parentWrites").
				isEqualTo(List.of(new ParentWrites(List.of(writable), List.of(), List.of(), Set.of())));
		}
	}

	/**
	 * Verifies that the starter of a session that received a checked {@code codex} program passes that program to the
	 * runner of a session that it requests.
	 *
	 * @throws IOException          if a fixture cannot be created or the runner cannot start
	 * @throws InterruptedException if the wait for the runner is interrupted
	 * @throws SkipException        if the platform is Windows
	 */
	@Test
	public void passesCheckedProgramToRequestedRunner() throws IOException, InterruptedException
	{
		if (Platform.current().isWindows())
			throw new SkipException("The stand-in for codex-runner is a shell script");
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "requested-program-")).
				toRealPath();
			Path program = root.resolve("program");
			ChildPolicy asking = new ChildPolicy(List.of(root), List.of(), List.of(), List.of(), Set.of(), false);

			String[] arguments = requestedCodexRunnerArguments(jvm, root, asking, program);

			requireThat(CheckedProgramFile.read(arguments), "program").isEqualTo(Optional.of(program));
		}
	}

	/**
	 * Has {@link CodexRunnerCli#requestedStarter} start a stand-in for {@code codex-runner} for a session that requests
	 * another, and returns the arguments that the stand-in received.
	 *
	 * @param jvm            the test's process scope
	 * @param root           the test's directory, whose {@code requested-session} subdirectory is the requested
	 *                       session's
	 * @param asking         the policy of the session that requests
	 * @param checkedProgram the checked {@code codex} program, or {@code null} if none was checked
	 * @return the runner's arguments
	 * @throws IOException          if a fixture cannot be created or the runner cannot start
	 * @throws InterruptedException if the wait for the runner is interrupted
	 */
	private static String[] requestedCodexRunnerArguments(TestJvmScope jvm, Path root, ChildPolicy asking,
		Path checkedProgram) throws IOException, InterruptedException
	{
		Path artifact = root.resolve("artifact");
		Path received = root.resolve("received-arguments");
		Path launcher = Files.writeString(Files.createDirectories(artifact.resolve("bin")).resolve("codex-runner"),
			"#!/bin/sh\nprintf '%s\\n' \"$@\" > '" + received + "'\n");
		Files.setPosixFilePermissions(launcher, PosixFilePermissions.fromString("rwxr-xr-x"));
		Path requestedSession = Files.createDirectory(root.resolve("requested-session"));

		boolean ended;
		try (Process runner = CodexRunnerCli.requestedStarter(jvm, artifact, Map.of(), checkedProgram, () -> asking).
			start("codex", List.of(), requestedSession))
		{
			ended = runner.waitFor(30, TimeUnit.SECONDS);
			runner.destroyForcibly();
		}

		requireThat(ended, "runnerEnded").isTrue();
		return Files.readAllLines(received).toArray(String[]::new);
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
			Path artifact = artifactWithAgent(root, "model = \"gpt-6-luna\"\nmodel_reasoning_effort = \"low\"\n");
			StringWriter output = new StringWriter();
			StringWriter errors = new StringWriter();

			int status = CodexRunnerCli.resolveProfile(new String[]{"--resolve-profile", "--artifact", artifact.toString(),
				"--agent", AGENT}, new PrintWriter(output, true), new PrintWriter(errors, true));

			requireThat(status, "status").isEqualTo(0);
			requireThat(output.toString(), "output").isEqualTo("harness=codex\nowner=agent:" + AGENT +
				"\nmodel=gpt-6-luna\neffort=low\n");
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
			Path artifact = artifactWithAgent(root, "model = \"gpt-6-luna\"\nmodel_reasoning_effort = \"low\"\n");
			StringWriter output = new StringWriter();
			StringWriter errors = new StringWriter();

			int status = CodexRunnerCli.resolveProfile(new String[]{"--resolve-profile", "--artifact", artifact.toString(),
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
			Path artifact = artifactWithAgent(root, "model_reasoning_effort = \"low\"\n");
			StringWriter output = new StringWriter();
			StringWriter errors = new StringWriter();

			int status = CodexRunnerCli.resolveProfile(new String[]{"--resolve-profile", "--artifact", artifact.toString(),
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

		int status = CodexRunnerCli.resolveProfile(args, new PrintWriter(output, true), new PrintWriter(errors, true));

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

		boolean resolutionRefused = CodexRunnerCli.refusesLaunch(resolution, WORKING_DIRECTORY, Map.of(),
			Platform.LINUX_X64, new PrintWriter(errors, true));
		boolean sessionRefused = CodexRunnerCli.refusesLaunch(withModel, WORKING_DIRECTORY, Map.of(),
			Platform.LINUX_X64, new PrintWriter(errors, true));

		requireThat(resolutionRefused, "resolutionRefused").isFalse();
		requireThat(sessionRefused, "sessionRefused").isTrue();
		requireThat(errors.toString(), "errors").contains("--artifact");
	}

	/**
	 * Returns each command form of the launcher with the option that would let a caller choose what the launcher runs.
	 *
	 * @return the command's leading arguments and the option
	 */
	@DataProvider
	public Object[][] overrides()
	{
		return new Object[][]{{List.of(), "--artifact"}, {List.of("serve"), "--artifact"}};
	}

	/**
	 * Verifies that outside a nested session the launcher refuses an option that would choose the artifact it runs,
	 * with or without {@code serve}, with the reason, before it does anything else.
	 *
	 * @param command the command's leading arguments
	 * @param option  the refused option
	 */
	@Test(dataProvider = "overrides")
	public void refusesOverride(List<String> command, String option)
	{
		StringWriter errors = new StringWriter();
		List<String> args = new ArrayList<>(command);
		args.addAll(List.of("--project", "project", option, "elsewhere", "--model", "gpt-6-luna", "--effort", "low"));

		boolean refused = CodexRunnerCli.refusesOverride(args.toArray(String[]::new), Map.of(),
			new PrintWriter(errors, true));

		requireThat(refused, "refused").isTrue();
		requireThat(errors.toString(), "errors").contains("codex-runner").contains(option).
			contains("its own CAT artifact").contains("PATH");
	}

	/**
	 * Returns each command form of the launcher that starts a session.
	 *
	 * @return the command
	 */
	@DataProvider
	public Object[][] sessionCommands()
	{
		return new Object[][]{{List.of("--project", "project", "--model", "gpt-6-luna", "--effort", "low")},
			{List.of("serve", "--project", "project", "--model", "gpt-6-luna", "--effort", "low")}};
	}

	/**
	 * Verifies that when the Codex sandbox that holds the launcher has network off, the launcher refuses a launch
	 * that starts a session, whether or not the launch is forwarded as a session request, with a reason that names the
	 * setting that enables network.
	 *
	 * @param command the launch
	 */
	@Test(dataProvider = "sessionCommands")
	public void refusesWhenSandboxHasNoNetwork(List<String> command)
	{
		StringWriter errors = new StringWriter();

		boolean refused = CodexRunnerCli.refusesLaunch(command.toArray(String[]::new), WORKING_DIRECTORY,
			Map.of(ParentSandbox.NETWORK_DISABLED_VARIABLE, "1"), Platform.LINUX_X64, new PrintWriter(errors, true));

		requireThat(refused, "refused").isTrue();
		requireThat(errors.toString(), "errors").contains("codex-runner").
			contains("sandbox_workspace_write.network_access = true");
	}

	/**
	 * Verifies that the launcher answers {@code --help} and verifies an artifact when the sandbox has no network,
	 * since neither starts a session.
	 */
	@Test
	public void answersHelpWhenSandboxHasNoNetwork()
	{
		StringWriter errors = new StringWriter();
		Map<String, String> environment = Map.of(ParentSandbox.NETWORK_DISABLED_VARIABLE, "1");

		boolean helpRefused = CodexRunnerCli.refusesLaunch(new String[]{"--help"}, WORKING_DIRECTORY, environment,
			Platform.LINUX_X64, new PrintWriter(errors, true));
		boolean verifyRefused = CodexRunnerCli.refusesLaunch(new String[]{"--verify-artifact", "artifact"},
			WORKING_DIRECTORY, environment, Platform.LINUX_X64, new PrintWriter(errors, true));

		requireThat(helpRefused, "helpRefused").isFalse();
		requireThat(verifyRefused, "verifyRefused").isFalse();
		requireThat(errors.toString(), "errors").isEmpty();
	}

	/**
	 * Verifies that the launcher does not refuse a launch when the sandbox's network is on.
	 *
	 * @param command the launch
	 */
	@Test(dataProvider = "sessionCommands")
	public void startsWhenSandboxHasNetwork(List<String> command)
	{
		StringWriter errors = new StringWriter();

		boolean refused = CodexRunnerCli.refusesLaunch(command.toArray(String[]::new), WORKING_DIRECTORY, Map.of(),
			Platform.LINUX_X64, new PrintWriter(errors, true));

		requireThat(refused, "refused").isFalse();
		requireThat(errors.toString(), "errors").isEmpty();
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
			List<String> profile = List.of("--model", "gpt-6-luna", "--effort", "low");

			for (List<String> project : List.of(List.of("--project", home.toString()), List.<String>of()))
			{
				StringWriter errors = new StringWriter();
				List<String> args = new ArrayList<>(List.of("serve"));
				args.addAll(project);
				args.addAll(profile);

				boolean refused = CodexRunnerCli.refusesLaunch(args.toArray(String[]::new), home, environment,
					Platform.LINUX_X64, new PrintWriter(errors, true));

				requireThat(refused, "refused").withContext(project, "project").isTrue();
				requireThat(errors.toString(), "errors").withContext(project, "project").
					contains("cannot be a CAT project").contains("Open a folder below the home folder");
			}
			StringWriter errors = new StringWriter();
			List<String> below = new ArrayList<>(List.of("serve", "--project", "project"));
			below.addAll(profile);

			boolean refused = CodexRunnerCli.refusesLaunch(below.toArray(String[]::new), home, environment,
				Platform.LINUX_X64, new PrintWriter(errors, true));

			requireThat(refused, "belowRefused").isFalse();
			requireThat(errors.toString(), "belowErrors").isEmpty();
		}
	}

	/**
	 * Returns each platform.
	 *
	 * @return the platform
	 */
	@DataProvider
	public Object[][] platforms()
	{
		Platform[] platforms = Platform.values();
		Object[][] result = new Object[platforms.length][];
		for (int i = 0; i < platforms.length; ++i)
			result[i] = new Object[]{platforms[i]};
		return result;
	}

	/**
	 * Verifies that the launcher refuses no launch that starts a Codex session for the platform alone, forwarded or
	 * not: Codex sandboxes a session on Linux and macOS, and every Codex sandbox implementation on native Windows
	 * counts as a sandbox.
	 *
	 * @param platform the platform
	 */
	@Test(dataProvider = "platforms")
	public void startsSession(Platform platform)
	{
		// Requirement: R-I37, R-I44
		for (Map<String, String> environment : List.of(Map.<String, String>of(),
			Map.of(SessionRequestAccess.REQUESTS_VARIABLE, "requests")))
		{
			StringWriter errors = new StringWriter();

			boolean refused = CodexRunnerCli.refusesLaunch(new String[]{"serve", "--project", "project", "--model",
				"gpt-6-luna", "--effort", "low"}, WORKING_DIRECTORY, environment, platform, new PrintWriter(errors, true));

			requireThat(refused, "refused").withContext(platform, "platform").isFalse();
			requireThat(errors.toString(), "errors").withContext(platform, "platform").isEmpty();
		}
	}

	/**
	 * Verifies that the launcher still answers {@code --help} and verifies an artifact, since neither starts a session,
	 * even when it runs in the user's home folder, where it would refuse a launch that starts a session.
	 *
	 * @param platform the platform
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test(dataProvider = "platforms")
	public void answersHelp(Platform platform) throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path home = cleanup.add(Files.createTempDirectory("runner-home-"));
			Map<String, String> environment = Map.of(platform.homeVariable(), home.toString());
			StringWriter errors = new StringWriter();

			boolean helpRefused = CodexRunnerCli.refusesLaunch(new String[]{"--help"}, home, environment, platform,
				new PrintWriter(errors, true));
			boolean verifyRefused = CodexRunnerCli.refusesLaunch(new String[]{"--verify-artifact", "artifact"}, home,
				environment, platform, new PrintWriter(errors, true));

			requireThat(helpRefused, "helpRefused").withContext(platform, "platform").isFalse();
			requireThat(verifyRefused, "verifyRefused").withContext(platform, "platform").isFalse();
			requireThat(errors.toString(), "errors").withContext(platform, "platform").isEmpty();
		}
	}

	/**
	 * Returns the options that would let a caller choose what the launcher runs.
	 *
	 * @return each option
	 */
	@DataProvider
	public Object[][] bridgeOverrides()
	{
		return new Object[][]{{"--artifact"}};
	}

	/**
	 * Verifies that inside a nested session whose runner lets its session request sessions, a bridge launch is not
	 * refused for the option, since it is forwarded as a session request whose runner ignores it.
	 *
	 * @param option the option that the forwarded launch names
	 */
	@Test(dataProvider = "bridgeOverrides")
	public void forwardsBridgeOverrideInNestedSession(String option)
	{
		StringWriter errors = new StringWriter();

		boolean refused = CodexRunnerCli.refusesOverride(new String[]{"serve", option, "elsewhere", "--model",
			"gpt-6-luna", "--effort", "low"}, Map.of(SessionRequestAccess.REQUESTS_VARIABLE, "requests"),
			new PrintWriter(errors, true));

		requireThat(refused, "refused").isFalse();
		requireThat(errors.toString(), "errors").isEmpty();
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
			HarnessRunnerOptions options = CodexRunnerCli.options(new String[]{"serve", "--artifact",
				artifact.toString(), "--results", root.resolve("results").toString(), "--model", "gpt-6-luna", "--effort",
				"low"}, HarnessTemporaryRoot.withoutSession("no session"));

			requireThat(options.artifact(), "artifact").isEqualTo(artifact);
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
			String[] args = {"serve", "--artifact", root.resolve("artifact").toString(), "--project",
				root.resolve("project").toString(), "--results", root.resolve("results").toString(), "--model",
				"gpt-6-luna", "--effort", "low"};
			try
			{
				CodexRunnerCli.serve(jvm, args, new StringReader(""), new StringWriter(), new PrintWriter(Writer.nullWriter()),
					CodexSourceHomes.runnerEnvironment(root), _ ->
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
	 * Verifies that a Codex session that a bounded session of another harness requests starts within the bound that
	 * the requesting session's runner gives it.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void startsSessionThatBoundedSessionRequests() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "runner-cli-"));
			ChildPolicy requesting = new ChildPolicy(List.of(root.toRealPath()), List.of(), List.of(), List.of(),
				Set.of("api.openai.com"), false);
			List<String> requested = CheckedProgramFile.runnerArguments(PolicyBoundFile.boundArguments(
				JsonMapper.builder().build(), List.of("serve", "--artifact", root.resolve("artifact").toString(),
					"--project", root.resolve("project").toString(), "--results", root.resolve("results").toString(), "--model",
					"gpt-6-luna", "--effort", "low"), root.resolve("request"), requesting), root.resolve("request"),
				root.resolve("program"));
			try
			{
				CodexRunnerCli.serve(jvm, requested.toArray(String[]::new), new StringReader(""),
					new StringWriter(), new PrintWriter(Writer.nullWriter()), CodexSourceHomes.runnerEnvironment(root), _ ->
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
	}

	/**
	 * Verifies that a runner whose bound marks the requesting session as sandboxed refuses to start {@code codex} when
	 * its starter names no checked program.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void refusesSandboxedLaunchWithoutProgram() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "runner-cli-"));
			String[] args = withDigests("serve", "--artifact", root.resolve("artifact").toString(), "--project",
				root.resolve("project").toString(), "--results", root.resolve("results").toString(), "--model", "gpt-6-luna",
				"--effort", "low", PolicyBoundFile.OPTION, policyBound(root).toString());

			SessionRefusedException refusal = expectThrows(SessionRefusedException.class,
				() -> serveUntilCapacity(jvm, root, args));

			requireThat(refusal.getMessage(), "message").contains("PATH");
			requireThat(Files.exists(root.resolve("results")), "resultsFolderExists").isFalse();
		}
	}

	/**
	 * Verifies that a runner of a session whose parent has no sandbox starts when its starter names no checked
	 * {@code codex} program.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void startsWithoutProgramWhenUnsandboxed() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "runner-cli-"));
			ChildPolicy unsandboxed = new ChildPolicy(List.of(root.toRealPath()), List.of(), List.of(), List.of(),
				Set.of("api.openai.com"), false).unsandboxed();
			List<String> requested = PolicyBoundFile.boundArguments(JsonMapper.builder().build(), List.of("serve",
				"--artifact", root.resolve("artifact").toString(), "--project", root.resolve("project").toString(),
				"--results", root.resolve("results").toString(), "--model", "gpt-6-luna", "--effort", "low"),
				root.resolve("request"), unsandboxed);

			IllegalStateException stopped = expectThrows(IllegalStateException.class,
				() -> serveUntilCapacity(jvm, root, requested.toArray(String[]::new)));

			requireThat(stopped.getMessage(), "message").isEqualTo("Capacity requested");
		}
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
	 * Verifies that a runner that opens the session's directory prints to its diagnostics, not to its records, the link
	 * that it removed from it.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void namesRemovedLinkInErrors() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "runner-cli-")).toRealPath();
			Path project = Files.createDirectory(root.resolve("session-project"));
			Map<String, String> environment = new HashMap<>(CodexSourceHomes.runnerEnvironment(root));
			Path codexHome = Path.of(environment.get(Platform.current().homeVariable())).resolve(".codex");
			environment.put("CODEX_HOME", codexHome.toString());
			environment.put("CODEX_THREAD_ID", THREAD_ID);
			CodexRollouts.write(codexHome, THREAD_ID, THREAD_ID, project, project);
			Path outside = Files.createDirectory(root.resolve("outside"));
			Path directory = Files.createDirectories(project.resolve(".cat/sessions").resolve(THREAD_ID));
			Path link = Files.createSymbolicLink(directory.resolve("temp"), outside);
			// Without --results, the runner takes its results folder from the session's directory
			List<String> arguments = new ArrayList<>(List.of(argumentsWithRequestFiles(root)));
			int results = arguments.indexOf("--results");
			arguments.subList(results, results + 2).clear();
			String[] args = arguments.toArray(String[]::new);
			StringWriter output = new StringWriter();
			StringWriter errors = new StringWriter();

			expectThrows(IllegalStateException.class, () -> CodexRunnerCli.serve(jvm, args, new StringReader(""), output,
				new PrintWriter(errors, true), environment, _ ->
				{
					throw new IllegalStateException("Capacity requested");
				}));

			requireThat(output.toString(), "output").isEmpty();
			requireThat(errors.toString(), "errors").contains("CAT removed a link at " + link);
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
				"{\"format_version\": 1, \"hosts\": [\"*.example\"]}");
			String[] args = withSandboxedBound(root, "serve", "--artifact", root.resolve("artifact").toString(),
				"--project", root.resolve("project").toString(), "--results", root.resolve("results").toString(), "--model",
				"gpt-6-luna", "--effort", "low", "--extra-permissions", extra.toString());

			InvalidArgumentsException refusal = expectThrows(InvalidArgumentsException.class, () ->
				CodexRunnerCli.serve(jvm, args, new StringReader(""), new StringWriter(), new PrintWriter(Writer.nullWriter()),
					CodexSourceHomes.runnerEnvironment(root), _ ->
				{
					throw new AssertionError("The launch took a capacity slot");
				}));

			requireThat(refusal.getMessage(), "message").contains("*.example").contains(extra.toString());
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
			{Map.of("CODEX_THREAD_ID", "thread"), Set.of("codex")},
			{Map.of("CODEX_THREAD_ID", ""), Set.of()},
			{Map.of("CODEX_THREAD_ID", " "), Set.of()},
			{Map.of("CLAUDECODE", "1"), Set.of("claude")},
			{Map.of("CLAUDECODE", "true"), Set.of()},
			{Map.of("CODEX_THREAD_ID", "thread", "CLAUDECODE", "1"), Set.of("codex", "claude")}
		};
	}

	/**
	 * Verifies that the launcher names a harness as running the command only when that harness's marker says so: a
	 * {@code CODEX_THREAD_ID} that is not blank, or {@code CLAUDECODE} set to {@code 1}.
	 *
	 * @param environment the command's environment
	 * @param expected    the harnesses that run the command
	 */
	@Test(dataProvider = "markedEnvironments")
	public void readsHarnessMarkers(Map<String, String> environment, Set<String> expected)
	{
		Set<String> harnesses = CodexRunnerCli.MARKERS.running(environment);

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
			Map<String, String> environment = Map.of("PATH", "", Platform.current().homeVariable(), home.toString(),
				"CODEX_HOME", home.resolve(".codex").toString());
			StringWriter errors = new StringWriter();
			ByteArrayOutputStream output = new ByteArrayOutputStream();

			int status = CodexRunnerCli.launch(new String[]{"serve", "--project", project.toString(), "--results",
				home.resolve("results").toString(), "--model", "gpt-6-luna", "--effort", "low"}, environment,
				Yielding.waiting(), new StringReader(""), output, new PrintWriter(errors, true));

			requireThat(status, "status").isEqualTo(HarnessRunnerOptions.REFUSED_LAUNCH_STATUS);
			requireThat(errors.toString(), "errors").contains("Run this command from a Claude Code or Codex session.");
			requireThat(output.size(), "outputSize").isZero();
			requireThat(Files.exists(home.resolve("results")), "resultsFolderExists").isFalse();
		}
	}

	/**
	 * Verifies that a launch from a command that Codex runs outside a nested session is refused with the refusal status
	 * when no request server serves the session, with a reason that names the command that starts the server, before
	 * the launcher writes a request or starts anything.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void refusesCodexLaunchWithoutServer() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path home = cleanup.add(Files.createTempDirectory("runner-home-")).toRealPath();
			Path project = Files.createDirectories(home.resolve("project/.cat")).getParent();
			Path plugin = home.resolve("plugin");
			Map<String, String> environment = Map.of("PATH", "", Platform.current().homeVariable(), home.toString(),
				"CODEX_HOME", Files.createDirectory(home.resolve(".codex")).toString(), "CODEX_THREAD_ID", THREAD_ID);
			StringWriter errors = new StringWriter();
			ByteArrayOutputStream output = new ByteArrayOutputStream();

			int status = CodexRunnerCli.launch(new String[]{"serve", "--project", project.toString(), "--model",
					"gpt-6-luna", "--effort", "low", "--results", home.resolve("results").toString()}, environment,
				Yielding.waiting(), new StringReader(""), output, new PrintWriter(errors, true), () -> plugin,
				() -> List.of(plugin), linkNotices ->
				{
					CodexRollouts.write(home.resolve(".codex"), THREAD_ID, THREAD_ID, project, project);
					return ToolScope.forSession(environment, SessionHarness.installed(), Yielding.waiting(),
						GitProjects.IGNORING, linkNotices);
				});

			requireThat(status, "status").isEqualTo(HarnessRunnerOptions.REFUSED_LAUNCH_STATUS);
			requireThat(errors.toString(), "errors").contains("No request server serves this session").
				contains(plugin.resolve("bin/request-server").toString());
			requireThat(output.size(), "outputSize").isZero();
			requireThat(Files.exists(project.resolve(".cat/sessions").resolve(THREAD_ID).resolve("requests")),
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
	 * Verifies that when Codex caches two versions of CAT and the older one sorts first, the launch refusal from a copy
	 * of CAT names the request server of the version that Codex loads, which is the newer one, not the first cache
	 * entry.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void namesLoadedVersionServer() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path home = cleanup.add(Files.createTempDirectory("runner-home-")).toRealPath();
			Path codexHome = Files.createDirectories(home.resolve(".codex"));
			Path cache = codexHome.resolve("plugins/cache/cat/cat");
			Path older = Files.createDirectories(cache.resolve("1.9.0/.codex-plugin"));
			Path newer = Files.createDirectories(cache.resolve("2.0.0/.codex-plugin"));
			Files.writeString(older.resolve("plugin.json"), "{\"version\": \"1.9.0\"}");
			Files.writeString(newer.resolve("plugin.json"), "{\"version\": \"2.0.0\"}");
			older = older.getParent();
			newer = newer.getParent();
			Files.writeString(codexHome.resolve("config.toml"), "[plugins.\"cat@cat\"]\nenabled = true\n");
			Path plugin = home.resolve("copy");

			String errors = launchWithoutServer(home, plugin, CodexInstalledCopies.in(codexHome));

			requireThat(errors, "errors").contains(newer.resolve("bin/request-server").toString()).
				doesNotContain(older.resolve("bin/request-server").toString()).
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
	 * Runs a launch from a command that Codex runs outside a nested session, which no request server serves.
	 *
	 * @param home      the test's home directory
	 * @param plugin    the folder of the plugin that holds the launcher
	 * @param installed the folders of the installed plugin
	 * @return what the launcher wrote to its standard error
	 * @throws IOException if the test filesystem cannot be used
	 */
	private static String launchWithoutServer(Path home, Path plugin, List<Path> installed) throws IOException
	{
		return launchWithoutServer(home, plugin, () -> installed);
	}

	/**
	 * Runs a launch from a command that Codex runs outside a nested session, which no request server serves.
	 *
	 * @param home      the test's home directory
	 * @param plugin    the folder of the plugin that holds the launcher
	 * @param installed finds the installed copies of CAT
	 * @return what the launcher wrote to its standard error
	 * @throws IOException if the test filesystem cannot be used
	 */
	private static String launchWithoutServer(Path home, Path plugin, InstalledCopies installed) throws IOException
	{
		Path project = Files.createDirectories(home.resolve("project/.cat")).getParent();
		Map<String, String> environment = Map.of("PATH", "", Platform.current().homeVariable(), home.toString(),
			"CODEX_HOME", Files.createDirectories(home.resolve(".codex")).toString(), "CODEX_THREAD_ID", THREAD_ID);
		StringWriter errors = new StringWriter();

		int status = CodexRunnerCli.launch(new String[]{"serve", "--project", project.toString(), "--model",
				"gpt-6-luna", "--effort", "low", "--results", home.resolve("results").toString()}, environment,
			Yielding.waiting(), new StringReader(""), new ByteArrayOutputStream(), new PrintWriter(errors, true),
			() -> plugin, installed, linkNotices ->
			{
				CodexRollouts.write(home.resolve(".codex"), THREAD_ID, THREAD_ID, project, project);
				return ToolScope.forSession(environment, SessionHarness.installed(), Yielding.waiting(),
					GitProjects.IGNORING, linkNotices);
			});

		requireThat(status, "status").isEqualTo(HarnessRunnerOptions.REFUSED_LAUNCH_STATUS);
		return errors.toString();
	}

	/**
	 * Verifies that a launch from a command that Codex runs is refused with the refusal status, before the launcher
	 * sends a request, when the folder that the command runs in, which the new session would take as its project, is
	 * the user's home folder.
	 */
	@Test
	public void refusesHomeProjectFromCodexSession()
	{
		Path home = Path.of("/home/user").toAbsolutePath();
		Map<String, String> environment = Map.of("PATH", "", Platform.LINUX_X64.homeVariable(), home.toString(),
			"CODEX_THREAD_ID", THREAD_ID);
		StringWriter errors = new StringWriter();

		boolean refused = CodexRunnerCli.refusesLaunch(new String[]{"serve", "--model", "gpt-6-luna", "--effort",
			"low"}, home, environment, Platform.LINUX_X64, new PrintWriter(errors, true));

		requireThat(refused, "refused").isTrue();
		requireThat(errors.toString(), "errors").contains("cannot be a CAT project").
			contains("Open a folder below the home folder");
	}

	/**
	 * Verifies that a launch from a command that Codex runs is refused with the refusal status when it names an
	 * option that only CAT's own starters pass, and starts nothing.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void refusesInternalOptionFromCodexSession() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path home = cleanup.add(Files.createTempDirectory("runner-home-")).toRealPath();
			Map<String, String> environment = Map.of("PATH", "", Platform.current().homeVariable(), home.toString(),
				"CODEX_THREAD_ID", "019a0000-0000-7000-8000-000000000000");
			StringWriter errors = new StringWriter();
			ByteArrayOutputStream output = new ByteArrayOutputStream();

			int status = CodexRunnerCli.launch(new String[]{"serve", "--project", home.toString(),
					"--policy-bound", home.toString()}, environment, Yielding.waiting(), new StringReader(""), output,
				new PrintWriter(errors, true), () ->
				{
					throw new AssertionError("No plugin is found");
				}, List::of, _ ->
				{
					throw new AssertionError("No session is identified");
				});

			requireThat(status, "status").isEqualTo(HarnessRunnerOptions.REFUSED_LAUNCH_STATUS);
			requireThat(errors.toString(), "errors").contains("only CAT itself passes --policy-bound");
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
			{Map.of("CLAUDECODE", "1"), "Claude Code runs this command, and CAT's Codex plugin holds no request " +
				"server for a Claude Code session. Run the runner of CAT's Claude Code plugin instead."},
			{Map.of("CAT_NESTED_SESSION", "1", "CODEX_THREAD_ID", "thread"), "codex-runner refuses to start a session"}
		};
	}

	/**
	 * Verifies that a launch from a command that only Claude Code runs, or from a nested session whose runner lets its
	 * session request no sessions, is refused with the refusal status and the reason, and starts nothing.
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

		int status = CodexRunnerCli.launch(new String[]{"serve", "--project", "project", "--model", "gpt-6-luna",
			"--effort", "low"}, environment, Yielding.waiting(), new StringReader(""), output,
			new PrintWriter(errors, true));

		requireThat(status, "status").isEqualTo(HarnessRunnerOptions.REFUSED_LAUNCH_STATUS);
		requireThat(errors.toString(), "errors").contains(reason);
		requireThat(output.size(), "outputSize").isZero();
	}

	/**
	 * Returns a runner's arguments followed by the digest of each file that they name for the runner to read, as the
	 * starter that wrote those files passes it.
	 *
	 * @param arguments the runner's arguments
	 * @return the arguments and the digests
	 * @throws IOException if a file cannot be read
	 */
	private static String[] withDigests(String... arguments) throws IOException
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
	 * Returns a launch's arguments with the bound that {@link #policyBound(Path)} writes, which marks the requesting
	 * session as sandboxed, the checked {@code codex} program that CAT's starter names beside such a bound, and the
	 * digests of their files.
	 *
	 * @param root      the test's directory, which receives the files
	 * @param arguments the launch's other arguments
	 * @return the arguments
	 * @throws IOException if a file cannot be written
	 */
	private static String[] withSandboxedBound(Path root, String... arguments) throws IOException
	{
		List<String> all = new ArrayList<>(List.of(arguments));
		all.addAll(List.of(PolicyBoundFile.OPTION, policyBound(root).toString()));
		return withDigests(CheckedProgramFile.runnerArguments(all, root.resolve("checked"), root.resolve("program")).
			toArray(String[]::new));
	}

	/**
	 * Writes a policy bound that lets a session's commands write the test's directory and reach OpenAI's API.
	 *
	 * @param root the test's directory
	 * @return the bound's file
	 * @throws IOException if the file cannot be written
	 */
	private static Path policyBound(Path root) throws IOException
	{
		return Files.writeString(root.resolve("policy-bound.json"), """
			{"format_version": 5, "sandboxed": true, "write_roots": [%s], "write_denials": [], "read_denials": [],
			 "parent_read_denials": [], "read_reallowances": [], "parent_read_reallowances": [],
			 "hosts": ["api.openai.com"], "allow_local_binding": false, "sandbox_selection": {},
			 "confining_session_folders": [], "parent_writes": []}
			""".formatted(JsonMapper.builder().build().writeValueAsString(root.toAbsolutePath().toString())));
	}

	/**
	 * Creates an artifact that holds one CAT Codex agent definition.
	 *
	 * @param root   the test's directory
	 * @param fields the definition's profile fields, one per line
	 * @return the artifact
	 * @throws IOException if the definition cannot be written
	 */
	private static Path artifactWithAgent(Path root, String fields) throws IOException
	{
		Path artifact = root.resolve("artifact");
		Path agents = Files.createDirectories(artifact.resolve("agents"));
		Files.writeString(agents.resolve(AGENT + ".toml"), "name = \"" + AGENT + "\"\n" + fields +
			"developer_instructions = '''\nReview the change.\n'''\n");
		return artifact;
	}

	/**
	 * Verifies that a launch whose source home holds no Codex authentication, and whose runner's environment holds no
	 * key, is refused with the refusal status before it creates a nested session, naming the files, the keyring item and
	 * the variables that the runner read and {@code --home}, and no Claude fix, although the runner's own home folder
	 * holds a credential: only the source home decides.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void refusesCodexSourceWithoutAuthentication() throws IOException
	{
		// Requirement: R-I15
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("codex-source-home-")).toRealPath();
			Path source = CodexSourceHomes.create(root, "source");
			Path configuration = CodexSourceHomes.configuration(source.resolve(".codex"), "model = \"gpt-6-luna\"\n");
			Path runnerHome = CodexSourceHomes.create(root, "runner");
			CodexSourceHomes.apiKeyLogin(runnerHome.resolve(".codex"));
			Map<String, String> environment = Map.of("PATH", "", Platform.current().homeVariable(),
				runnerHome.toString());
			StringWriter errors = new StringWriter();

			int status = launchWithAuthentication(root, List.of("--home", source.toString()), environment, errors);

			requireThat(status, "status").isEqualTo(HarnessRunnerOptions.REFUSED_LAUNCH_STATUS);
			requireThat(errors.toString(), "errors").contains(configuration.toString()).
				contains(source.resolve(".codex/auth.json").toString()).contains("Codex Auth").contains("CODEX_API_KEY").
				contains("OPENAI_API_KEY").contains("--home").doesNotContain(CodexSourceHomes.SECRET);
			// The refusal quotes paths under the test's folder, and the temporary folder that holds it can have any name,
			// "claude" included, so a Claude fix is looked for only in the refusal's own words
			String refusalWords = errors.toString().replace(root.toString(), "<root>");
			requireThat(refusalWords, "refusalWords").doesNotContain("claude");
			requireThat(Files.exists(root.resolve("results")), "resultsFolderExists").isFalse();
		}
	}

	/**
	 * Verifies that a launch that names a relative or missing source home is refused with the refusal status, naming
	 * {@code --home} and the value, before it creates a nested session.
	 *
	 * @param relative {@code true} to name a relative path, {@code false} to name a missing absolute folder
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test(dataProvider = "relativeOrMissing")
	public void refusesInvalidCodexSourceHome(boolean relative) throws IOException
	{
		// Requirement: R-I15
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("codex-source-home-")).toRealPath();
			Map<String, String> environment = CodexSourceHomes.runnerEnvironment(root);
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
	 * Returns source configurations that send the session's requests to a base URL.
	 *
	 * @return each configuration
	 */
	@DataProvider
	public static Object[][] baseUrlSources()
	{
		return new Object[][]
		{
			{"openai_base_url = \"https://gateway.example/v1\"\n"},
			{"""
				model_provider = "gateway"
				[model_providers.gateway]
				base_url = "https://gateway.example/v1"
				"""}
		};
	}

	/**
	 * Verifies that a launch whose source configuration sends the session's requests to a base URL and that names no
	 * class of login goes on to start its session, as far as a test without a CAT artifact goes: the runner asks for no
	 * declaration of what a gateway bills.
	 *
	 * @param configuration the source's configuration
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test(dataProvider = "baseUrlSources")
	public void startsCodexGatewayWithoutClass(String configuration) throws IOException
	{
		// Requirement: R-I118
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("codex-source-home-")).toRealPath();
			Path source = CodexSourceHomes.create(root, "source");
			CodexSourceHomes.configuration(source.resolve(".codex"), configuration);
			CodexSourceHomes.apiKeyLogin(source.resolve(".codex"));
			StringWriter errors = new StringWriter();

			IOException failure = expectThrows(IOException.class, () -> launchWithAuthentication(root,
				List.of("--home", source.toString()), CodexSourceHomes.runnerEnvironment(root), errors));

			// The session starts and fails only because the test runs no CAT artifact
			requireThat(failure, "failure").isNotInstanceOf(SessionRefusedException.class);
			requireThat(errors.toString(), "errors").isEmpty();
		}
	}

	/**
	 * Returns values that the retired option once took, and values that it never took.
	 *
	 * @return each value
	 */
	@DataProvider
	public static Object[][] formerLoginClassValues()
	{
		return new Object[][]{{"subscription"}, {"api_key"}, {"oauth"}};
	}

	/**
	 * Verifies that a launch that names the retired option that declared a gateway's class of login is refused as an
	 * unknown option with the refusal status, before it creates a nested session.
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
			Path root = cleanup.add(Files.createTempDirectory("codex-source-home-")).toRealPath();
			StringWriter errors = new StringWriter();

			int status = launchWithAuthentication(root, List.of(RetiredNames.OPTION, value),
				CodexSourceHomes.runnerEnvironment(root), errors);

			requireThat(status, "status").isEqualTo(HarnessRunnerOptions.REFUSED_LAUNCH_STATUS);
			requireThat(errors.toString(), "errors").contains("Unsupported option: " + RetiredNames.OPTION);
			requireThat(Files.exists(root.resolve("results")), "resultsFolderExists").isFalse();
		}
	}

	/**
	 * Verifies that a launch whose selected source provider signs in through {@code gateway_oauth} without
	 * {@code credential_export} is refused with the refusal status, naming the configuration file and the setting.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void refusesGatewaySignInWithoutExport() throws IOException
	{
		// Requirement: R-I15, R-I19
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("codex-source-home-")).toRealPath();
			Path source = CodexSourceHomes.create(root, "source");
			Path file = CodexSourceHomes.configuration(source.resolve(".codex"), """
				model_provider = "gateway"
				[model_providers.gateway]
				base_url = "https://gateway.example/v1"
				[model_providers.gateway.gateway_oauth]
				issuer = "https://gateway.example"
				""");
			StringWriter errors = new StringWriter();

			int status = launchWithAuthentication(root, List.of("--home", source.toString()),
				CodexSourceHomes.runnerEnvironment(root), errors);

			requireThat(status, "status").isEqualTo(HarnessRunnerOptions.REFUSED_LAUNCH_STATUS);
			requireThat(errors.toString(), "errors").contains(file.toString()).
				contains("model_providers.gateway.gateway_oauth").doesNotContain(CodexSourceHomes.SECRET);
			requireThat(Files.exists(root.resolve("results")), "resultsFolderExists").isFalse();
		}
	}

	/**
	 * Returns source homes whose login the request server's login service serves: a ChatGPT sign-in in
	 * {@code auth.json}, one in the keyring, and providers that send their secret in headers.
	 *
	 * @return each source's configuration and its {@code auth.json} content or {@code null}
	 */
	@DataProvider
	public static Object[][] servedLogins()
	{
		String headerProvider = """
			model_provider = "gateway"
			[model_providers.gateway]
			base_url = "https://gateway.example/v1"
			%s
			""";
		return new Object[][]
		{
			{"", CodexLoginServices.signIn()},
			{"cli_auth_credentials_store = \"keyring\"\n", null},
			{"cli_auth_credentials_store = \"auto\"\n", null},
			{headerProvider.formatted("env_http_headers = { \"Authorization\" = \"GATEWAY_HEADER\" }"), null},
			{headerProvider.formatted("http_headers = { \"Authorization\" = \"Bearer " + CodexSourceHomes.SECRET +
				"\" }"), null}
		};
	}

	/**
	 * Verifies that a launch whose login the login service serves goes on to start its session, as far as a test
	 * without a CAT artifact goes, when the runner's environment names the service; and that the reason of a launch
	 * that fails holds no fixture secret.
	 *
	 * @param configuration the source's configuration
	 * @param login         the source's {@code auth.json} content, or {@code null} for none
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test(dataProvider = "servedLogins", timeOut = 60_000)
	public void startsLaunchWithServedLogin(String configuration, String login) throws IOException
	{
		// Requirement: R-I118
		try (TemporaryDirectories cleanup = new TemporaryDirectories();
			CodexLoginService service = CodexLoginServices.start(cleanup,
				new CodexLoginServices.Keyring(CodexLoginServices.signIn())))
		{
			Path root = cleanup.add(Files.createTempDirectory("codex-source-home-")).toRealPath();
			Path source = CodexSourceHomes.create(root, "source");
			CodexSourceHomes.ownerOnly(CodexSourceHomes.configuration(source.resolve(".codex"), configuration));
			if (login != null)
				CodexSourceHomes.ownerOnly(Files.writeString(source.resolve(".codex/auth.json"), login));
			Map<String, String> environment = new HashMap<>(CodexSourceHomes.runnerEnvironment(root));
			environment.put("GATEWAY_HEADER", CodexSourceHomes.SECRET);
			environment.putAll(service.runnerVariables(List.of(ParentPolicy.UNSANDBOXED)));
			List<String> options = List.of("--home", source.toString());
			StringWriter errors = new StringWriter();

			IOException failure = expectThrows(IOException.class, () -> launchWithAuthentication(root, options,
				environment, errors));

			// The session starts and fails only because the test runs no CAT artifact
			requireThat(failure, "failure").isNotInstanceOf(SessionRefusedException.class);
			requireThat(errors.toString(), "errors").isEmpty();
			for (String secret : List.of(CodexSourceHomes.SECRET, CodexLoginServices.ACCESS_TOKEN,
				CodexLoginServices.REFRESH_TOKEN))
			{
				requireThat(String.valueOf(failure.getMessage()), "failure").doesNotContain(secret);
			}
		}
	}

	/**
	 * Verifies that a launch whose source keeps its login in the keyring is refused with the refusal status when the
	 * top-level session cannot reach the keyring, naming the keyring and that reach, with no token in the reason; and
	 * that a launch whose login the service serves is refused, naming the service, when the runner's environment names
	 * none.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test(timeOut = 60_000)
	public void refusesServedLoginThatCannotOpen() throws IOException
	{
		// Requirement: R-I15, R-I19
		ParentPolicy noLocalServices = new ParentPolicy(true, List.of(), List.of(), List.of(), List.of(),
			HostAccess.ALL, false, false, List.of());
		try (TemporaryDirectories cleanup = new TemporaryDirectories();
			CodexLoginService service = CodexLoginServices.start(cleanup,
				new CodexLoginServices.Keyring(CodexLoginServices.signIn()), noLocalServices))
		{
			Path root = cleanup.add(Files.createTempDirectory("codex-source-home-")).toRealPath();
			Path source = CodexSourceHomes.create(root, "source");
			CodexSourceHomes.configuration(source.resolve(".codex"), "cli_auth_credentials_store = \"keyring\"\n");
			Map<String, String> environment = new HashMap<>(CodexSourceHomes.runnerEnvironment(root));
			environment.putAll(service.runnerVariables(List.of(ParentPolicy.UNSANDBOXED)));
			StringWriter errors = new StringWriter();

			int status = launchWithAuthentication(root, List.of("--home", source.toString()), environment, errors);

			requireThat(status, "status").isEqualTo(HarnessRunnerOptions.REFUSED_LAUNCH_STATUS);
			requireThat(errors.toString(), "errors").contains("keyring").
				contains("the top-level session cannot reach that keyring").
				doesNotContain(CodexLoginServices.ACCESS_TOKEN).doesNotContain(CodexLoginServices.REFRESH_TOKEN);
			requireThat(Files.exists(root.resolve("results")), "resultsFolderExists").isFalse();

			StringWriter unserved = new StringWriter();
			status = launchWithAuthentication(root, List.of("--home", source.toString()),
				CodexSourceHomes.runnerEnvironment(root), unserved);
			requireThat(status, "unservedStatus").isEqualTo(HarnessRunnerOptions.REFUSED_LAUNCH_STATUS);
			requireThat(unserved.toString(), "unserved").contains("login service");
		}
	}

	/**
	 * Verifies that a launch whose selected source provider names a variable in {@code env_key} that the runner's
	 * environment does not set is refused with the refusal status before it creates a nested session, naming the
	 * provider and the variable.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void refusesEnvironmentKeyThatTheRunnerLacks() throws IOException
	{
		// Requirement: R-I15
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("codex-source-home-")).toRealPath();
			Path source = CodexSourceHomes.create(root, "source");
			Path file = CodexSourceHomes.configuration(source.resolve(".codex"), """
				model_provider = "gateway"
				[model_providers.gateway]
				base_url = "https://gateway.example/v1"
				env_key = "GATEWAY_KEY"
				""");
			StringWriter errors = new StringWriter();

			int status = launchWithAuthentication(root, List.of("--home", source.toString()),
				CodexSourceHomes.runnerEnvironment(root), errors);

			requireThat(status, "status").isEqualTo(HarnessRunnerOptions.REFUSED_LAUNCH_STATUS);
			requireThat(errors.toString(), "errors").contains(file.toString()).contains("gateway").
				contains("GATEWAY_KEY");
			requireThat(Files.exists(root.resolve("results")), "resultsFolderExists").isFalse();
		}
	}

	/**
	 * Verifies that a launch that resumes a nested session takes the source home's checks before it reads the nested
	 * session, so that a source home without Codex authentication refuses it.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void resumedCodexLaunchTakesSourceHomeChecks() throws IOException
	{
		// Requirement: R-I15
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("codex-source-home-")).toRealPath();
			Path source = CodexSourceHomes.create(root, "source");
			StringWriter errors = new StringWriter();

			int status = launchWithAuthentication(root, List.of("--home", source.toString(), "--slot-id",
				NestedSessionManager.newSlotId(Clock.systemUTC()), "--resume-slot", "thread-1"),
				CodexSourceHomes.runnerEnvironment(root), errors);

			requireThat(status, "status").isEqualTo(HarnessRunnerOptions.REFUSED_LAUNCH_STATUS);
			requireThat(errors.toString(), "errors").contains(source.resolve(".codex/auth.json").toString());
		}
	}

	/**
	 * Verifies that the runner that a request server asks for a child's needs takes the source home's checks, so that
	 * a source home without Codex authentication refuses the report with the refusal status, naming the files that the
	 * runner read, and writes no report; and that a source home with an API-key login reports the source's files and
	 * its model host, whatever the runner's own Codex folder holds.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void codexChildNeedsTakeSourceHomeChecks() throws IOException
	{
		// Requirement: R-I15
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("codex-source-home-")).toRealPath();
			Path source = CodexSourceHomes.create(root, "source");
			Map<String, String> environment = CodexSourceHomes.runnerEnvironment(root);
			Path report = root.resolve("needs.json");
			StringWriter errors = new StringWriter();

			int status = CodexRunnerCli.reportChildNeeds(environment, report, new AuthenticationOptions(
				Optional.of(source), false), new PrintWriter(errors, true));

			requireThat(status, "status").isEqualTo(HarnessRunnerOptions.REFUSED_LAUNCH_STATUS);
			requireThat(errors.toString(), "errors").contains(source.resolve(".codex/auth.json").toString());
			requireThat(Files.exists(report), "reportWritten").isFalse();

			Path login = CodexSourceHomes.apiKeyLogin(source.resolve(".codex"));
			status = CodexRunnerCli.reportChildNeeds(environment, report, new AuthenticationOptions(
				Optional.of(source), false), new PrintWriter(errors, true));

			requireThat(status, "acceptedStatus").isEqualTo(0);
			ChildNeedsReport needs = ChildNeedsReport.read(JsonMapper.builder().build(), report);
			requireThat(needs.hosts(), "hosts").isEqualTo(Set.of("api.openai.com"));
			requireThat(needs.logins(), "logins").isEqualTo(List.of(login));
			requireThat(Files.readString(report), "report").doesNotContain(CodexSourceHomes.SECRET);
		}
	}

	/**
	 * Verifies that without {@code --home} the runner's own home folder is the source home, and that the runner's
	 * {@code CODEX_HOME} then names the source's Codex folder, as for the user's own Codex; and that with
	 * {@code --home} that variable changes nothing. Each source here holds no authentication, so the refusal names the
	 * files that the runner read.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void choosesSourceCodexFolder() throws IOException
	{
		// Requirement: R-I15
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("codex-source-home-")).toRealPath();
			Path runnerHome = CodexSourceHomes.create(root, "runner");
			Path configured = Files.createDirectories(root.resolve("configured"));
			Path named = CodexSourceHomes.create(root, "named");

			StringWriter defaultErrors = new StringWriter();
			int status = launchWithAuthentication(root, List.of(), Map.of("PATH", "",
				Platform.current().homeVariable(), runnerHome.toString()), defaultErrors);
			requireThat(status, "defaultStatus").isEqualTo(HarnessRunnerOptions.REFUSED_LAUNCH_STATUS);
			requireThat(defaultErrors.toString(), "defaultErrors").contains(
				runnerHome.resolve(".codex/auth.json").toString());

			StringWriter configuredErrors = new StringWriter();
			status = launchWithAuthentication(root, List.of(), Map.of("PATH", "", Platform.current().homeVariable(),
				runnerHome.toString(), "CODEX_HOME", configured.toString()), configuredErrors);
			requireThat(status, "configuredStatus").isEqualTo(HarnessRunnerOptions.REFUSED_LAUNCH_STATUS);
			requireThat(configuredErrors.toString(), "configuredErrors").
				contains(configured.resolve("auth.json").toString()).
				doesNotContain(runnerHome.resolve(".codex").toString());

			StringWriter namedErrors = new StringWriter();
			status = launchWithAuthentication(root, List.of("--home", named.toString()), Map.of("PATH", "",
				Platform.current().homeVariable(), runnerHome.toString(), "CODEX_HOME", configured.toString()),
				namedErrors);
			requireThat(status, "namedStatus").isEqualTo(HarnessRunnerOptions.REFUSED_LAUNCH_STATUS);
			requireThat(namedErrors.toString(), "namedErrors").contains(named.resolve(".codex/auth.json").toString()).
				doesNotContain(configured.toString());
		}
	}

	/**
	 * Verifies that a launch whose source home holds an API-key login goes on to start its session, as far as a test
	 * without a CAT artifact goes.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void startsLaunchWithApiKeyLogin() throws IOException
	{
		// Requirement: R-I15
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("codex-source-home-")).toRealPath();
			Map<String, String> environment = CodexSourceHomes.runnerEnvironment(root);
			StringWriter errors = new StringWriter();

			IOException failure = expectThrows(IOException.class, () -> launchWithAuthentication(root, List.of(),
				environment, errors));

			// The session starts and fails only because the test runs no CAT artifact
			requireThat(failure, "failure").isNotInstanceOf(SessionRefusedException.class);
			requireThat(errors.toString(), "errors").isEmpty();
		}
	}

	/**
	 * Verifies that a launch whose login file lies inside the project folder goes on to start its session when the
	 * requesting session's sandbox denies a wider folder and re-allows the project, and the launch also denies the
	 * project, because the requesting session may read the file.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void startsLoginUnderParentReallowance() throws IOException
	{
		// Requirement: R-I15
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("codex-source-home-")).toRealPath();
			Path project = Files.createDirectories(root.resolve("project"));
			Path source = CodexSourceHomes.create(project, "source");
			CodexSourceHomes.apiKeyLogin(source.resolve(".codex"));
			Map<String, String> environment = CodexSourceHomes.runnerEnvironment(root);
			StringWriter errors = new StringWriter();

			IOException failure = expectThrows(IOException.class, () -> launchWithAuthentication(root,
				List.of("--home", source.toString()), environment, errors, List.of(root), List.of(project),
				List.of(project)));

			// The session starts and fails only because the test runs no CAT artifact
			requireThat(failure, "failure").isNotInstanceOf(SessionRefusedException.class);
			requireThat(errors.toString(), "errors").isEmpty();
		}
	}

	/**
	 * Returns what the requesting session's own sandbox denies, beside the launch's denial of the project folder.
	 *
	 * @return {@code true} if the requester denies the whole project folder, {@code false} if it denies only the
	 *   folder that holds the login file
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
	 * Verifies that a launch whose login file lies inside the project folder goes on to start its session when only
	 * the launch's own {@code --deny-read} of the project covers the file, because the requesting session may read
	 * the file and the session that is measured never reads it.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void startsLoginInLaunchDeniedProject() throws IOException
	{
		// Requirement: R-I15
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("codex-source-home-")).toRealPath();
			Path project = Files.createDirectories(root.resolve("project"));
			Path source = CodexSourceHomes.create(project, "source");
			CodexSourceHomes.apiKeyLogin(source.resolve(".codex"));
			Map<String, String> environment = CodexSourceHomes.runnerEnvironment(root);
			StringWriter errors = new StringWriter();

			IOException failure = expectThrows(IOException.class, () -> launchWithAuthentication(root,
				List.of("--home", source.toString()), environment, errors, List.of(), List.of(project)));

			// The session starts and fails only because the test runs no CAT artifact
			requireThat(failure, "failure").isNotInstanceOf(SessionRefusedException.class);
			requireThat(errors.toString(), "errors").isEmpty();
		}
	}

	/**
	 * Verifies that a launch whose login file lies inside the project folder is refused when the requesting session's
	 * own sandbox denies reading the file, whether or not the launch also denies the project, and that the refusal
	 * blames the requesting session's sandbox.
	 *
	 * @param requesterDeniesProject {@code true} if the requesting session denies the project folder, and
	 *                               {@code false} if it denies only the folder that holds the login file
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test(dataProvider = "requesterDenials")
	public void refusesLoginRequesterDenies(boolean requesterDeniesProject) throws IOException
	{
		// Requirement: R-I15
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("codex-source-home-")).toRealPath();
			Path project = Files.createDirectories(root.resolve("project"));
			Path source = CodexSourceHomes.create(project, "source");
			Path login = CodexSourceHomes.apiKeyLogin(source.resolve(".codex"));
			Path denied;
			if (requesterDeniesProject)
				denied = project;
			else
				denied = source.resolve(".codex");
			Map<String, String> environment = CodexSourceHomes.runnerEnvironment(root);
			StringWriter errors = new StringWriter();

			int status = launchWithAuthentication(root, List.of("--home", source.toString()), environment, errors,
				List.of(denied), List.of(project));

			requireThat(status, "status").isEqualTo(HarnessRunnerOptions.REFUSED_LAUNCH_STATUS);
			requireThat(errors.toString(), "errors").contains(login.toString()).
				contains("the sandbox of the session that requests it denies reading");
			requireThat(errors.toString().replace(login.toString(), ""), "denial").contains(denied.toString());
			requireThat(Files.exists(root.resolve("results")), "resultsFolderExists").isFalse();
		}
	}

	/**
	 * Verifies that a launch whose bound denies reading a file that the runner reads from the source home is refused
	 * with the refusal status, naming the file and the denial, while the same launch passed on by a nested session's
	 * runner, whose bound denies those files by design, is not refused for them.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void refusesCodexSourceFileThatBoundDenies() throws IOException
	{
		// Requirement: R-I15
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("codex-source-home-")).toRealPath();
			Path source = CodexSourceHomes.create(root, "source");
			Path login = CodexSourceHomes.apiKeyLogin(source.resolve(".codex"));
			Path denied = source.resolve(".codex");
			Map<String, String> environment = CodexSourceHomes.runnerEnvironment(root);
			StringWriter errors = new StringWriter();

			int status = launchWithAuthentication(root, List.of("--home", source.toString()), environment, errors,
				List.of(denied));

			requireThat(status, "status").isEqualTo(HarnessRunnerOptions.REFUSED_LAUNCH_STATUS);
			requireThat(errors.toString(), "errors").contains(login.toString());
			// The denied folder's path begins the file's, so the denial is named only if it remains without the file's
			requireThat(errors.toString().replace(login.toString(), ""), "denial").contains(denied.toString());
			requireThat(Files.exists(root.resolve("results")), "resultsFolderExists").isFalse();

			StringWriter inheritedErrors = new StringWriter();
			IOException failure = expectThrows(IOException.class, () -> launchWithAuthentication(root, List.of(
				"--home", source.toString(), "--inherited-source-home"), environment, inheritedErrors, List.of(denied)));
			// The session starts and fails only because the test runs no CAT artifact
			requireThat(failure, "failure").isNotInstanceOf(SessionRefusedException.class);
			requireThat(inheritedErrors.toString(), "inheritedErrors").isEmpty();
		}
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
			 "hosts": ["api.openai.com", "chatgpt.com", "gateway.example"], "allow_local_binding": false,
			 "sandbox_selection": {}, "confining_session_folders": [], "parent_writes": []}
			""".formatted(json.writeValueAsString(root.toString()), String.join(", ", denials),
			String.join(", ", parent), String.join(", ", reallowances)));
		List<String> args = new ArrayList<>(List.of("serve", "--project", project.toString(), "--results",
			root.resolve("results").toString(), "--model", "gpt-6-luna", "--effort", "low",
			PolicyBoundFile.OPTION, bound.toString()));
		args.addAll(options);
		// A test may launch more than once, and a second launch into one directory would fail on the first launch's file.
		String[] launchArguments = withDigests(CheckedProgramFile.runnerArguments(args,
			Files.createTempDirectory(root, "checked-"), root.resolve("program")).toArray(String[]::new));
		PrintWriter writer = new PrintWriter(errors, true);
		return HarnessRunnerOptions.refusingInvalidArguments(() -> CodexRunnerCli.launch(launchArguments,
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
			Set.of("api.openai.com"), false);
		Path request = root.resolve("request");
		List<String> launch = List.of("serve", "--artifact", root.resolve("artifact").toString(), "--project",
			root.resolve("project").toString(), "--results", root.resolve("results").toString(), "--model", "gpt-6-luna",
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
		CodexRunnerCli.serve(jvm, args, new StringReader(""), new StringWriter(), new PrintWriter(Writer.nullWriter()),
			CodexSourceHomes.runnerEnvironment(root), _ ->
			{
				throw new IllegalStateException("Capacity requested");
			});
	}
}
