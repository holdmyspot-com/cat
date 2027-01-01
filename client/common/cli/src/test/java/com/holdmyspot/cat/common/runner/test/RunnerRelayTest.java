package com.holdmyspot.cat.common.runner.test;

import com.holdmyspot.cat.common.Pause;
import com.holdmyspot.cat.common.Platform;
import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.ToolScope;
import com.holdmyspot.cat.common.test.SessionRecords;
import com.holdmyspot.cat.common.fakes.test.GitProjects;
import com.holdmyspot.cat.common.fakes.test.TestJvmScope;
import com.holdmyspot.cat.common.fakes.test.Yielding;
import com.holdmyspot.cat.common.runner.HarnessEnvironment;
import com.holdmyspot.cat.common.runner.HarnessMarkers;
import com.holdmyspot.cat.common.InstalledCopies;
import com.holdmyspot.cat.common.runner.ParentSandbox;
import com.holdmyspot.cat.common.runner.RequestServer;
import com.holdmyspot.cat.common.runner.RunnerRelay;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.PrintWriter;
import java.io.StringReader;
import java.io.StringWriter;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import org.apache.commons.compress.archivers.tar.TarArchiveEntry;
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream;
import org.testng.annotations.DataProvider;
import org.testng.annotations.Test;
import tools.jackson.databind.json.JsonMapper;

import static com.holdmyspot.cat.common.test.SessionHarnesses.HARNESS_A;
import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

/**
 * Tests that a plugin's launcher for the other harness's runner runs that harness's CAT artifact, or forwards the
 * launch inside a nested session, through {@link RunnerRelay}.
 */
public final class RunnerRelayTest
{
	/**
	 * A pause for launches outside a nested session, which never wait for a requested session.
	 */
	private static final Pause NO_PAUSE = () ->
	{
		throw new AssertionError("Nothing waits outside a nested session");
	};

	/**
	 * The folder of the plugin that holds the launcher.
	 */
	private static final Path PLUGIN = Path.of("/plugin-a").toAbsolutePath();
	/**
	 * Finds the installed plugin, which is the plugin that holds the launcher.
	 */
	private static final InstalledCopies INSTALLED = () -> List.of(PLUGIN);
	/**
	 * The session's tool scope, which no launch may open.
	 */
	private static final RequestServer.SessionScope NO_SCOPE = _ ->
	{
		throw new AssertionError("No launch goes to a request server");
	};
	/**
	 * The ID of the session that runs the launcher.
	 */
	private static final String SESSION_ID = "6a1f3c6e-29a4-4d5e-9b7f-0c1d2e3f4a5b";

	/**
	 * The variable that marks a command of the plugin's own harness.
	 */
	private static final String OWN_MARKER = "HARNESS_A_SESSION";
	/**
	 * The variable that marks a command of the other harness.
	 */
	private static final String OTHER_MARKER = "HARNESS_B_THREAD";
	/**
	 * The markers of the plugin's own harness and of the other harness.
	 */
	private static final HarnessMarkers MARKERS = new HarnessMarkers(List.of(
		HarnessMarkers.Marker.equalTo("harness-a", OWN_MARKER, "1"),
		HarnessMarkers.Marker.notBlank("harness-b", OTHER_MARKER)));
	/**
	 * The environment of a command that the plugin's own harness runs.
	 */
	private static final Map<String, String> OWN_HARNESS = Map.of(OWN_MARKER, "1");

	/**
	 * Creates the test.
	 */
	public RunnerRelayTest()
	{
	}

	/**
	 * Verifies that on native Windows a launch from a command of the plugin's own harness is bounded by nothing here,
	 * but runs the selected artifact's runner, which serves the launch itself, with only the caller's options and
	 * environment, and exits with the runner's status.
	 *
	 * @throws IOException if the relay fails
	 */
	@Test
	public void runsSelectedArtifactRunnerOnWindows() throws IOException
	{
		// Requirement: R-I9, R-I11
		Path artifact = Path.of("/other-artifact").toAbsolutePath();
		Path runner = artifact.resolve("bin/harness-b-runner");
		List<List<String>> commands = new ArrayList<>();

		int status = RunnerRelay.relay("harness-b", "harness-a", MARKERS, new String[]{"--project", "project",
				"--input", "turns.jsonl"}, Map.of("PATH", "programs", OWN_MARKER, "1"), Platform.WINDOWS_X64,
			() -> "artifact=" + artifact + "\nrunner=" + runner + "\nsource=installed\n",
			(command, environment) ->
			{
				commands.add(command);
				requireThat(environment, "environment").isEqualTo(Map.of("PATH", "programs", OWN_MARKER, "1"));
				return 7;
			}, PLUGIN, INSTALLED, NO_SCOPE, new StringReader(""), NO_PAUSE, new ByteArrayOutputStream(),
			new PrintWriter(new StringWriter()));

		requireThat(status, "status").isEqualTo(7);
		requireThat(commands, "commands").isEqualTo(List.of(List.of(runner.toString(), "--project", "project",
			"--input", "turns.jsonl")));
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
	 * exiting with status 2 and the reason before it selects an artifact, starts a runner or writes output.
	 *
	 * @param option the refused option
	 * @throws IOException if the relay fails
	 */
	@Test(dataProvider = "overrides")
	public void refusesOverride(String option) throws IOException
	{
		ByteArrayOutputStream output = new ByteArrayOutputStream();
		StringWriter errors = new StringWriter();

		int status = RunnerRelay.relay("harness-b", "harness-a", MARKERS, new String[]{"--project", "project",
				option, "elsewhere"}, OWN_HARNESS, Platform.LINUX_X64, () ->
			{
				throw new AssertionError("No artifact is selected");
			}, (_, _) ->
			{
				throw new AssertionError("No runner starts");
			}, PLUGIN, INSTALLED, NO_SCOPE, new StringReader(""), NO_PAUSE, output, new PrintWriter(errors, true));

		requireThat(status, "status").isEqualTo(2);
		requireThat(errors.toString(), "errors").contains("harness-b-runner").contains(option).
			contains("its own CAT artifact").contains("PATH");
		requireThat(output.size(), "outputBytes").isEqualTo(0);
	}

	/**
	 * Verifies that when the Codex sandbox that holds the launcher has network off, the launcher exits with status 2
	 * and a reason that names the setting that enables network, before it selects an artifact, starts a runner or
	 * writes output.
	 *
	 * @throws IOException if the relay fails
	 */
	@Test
	public void refusesWhenCodexSandboxHasNoNetwork() throws IOException
	{
		ByteArrayOutputStream output = new ByteArrayOutputStream();
		StringWriter errors = new StringWriter();

		int status = RunnerRelay.relay("harness-b", "harness-a", MARKERS, new String[]{"--project", "project"},
			Map.of(ParentSandbox.NETWORK_DISABLED_VARIABLE, "1", OWN_MARKER, "1"), Platform.LINUX_X64, () ->
			{
				throw new AssertionError("No artifact is selected");
			}, (_, _) ->
			{
				throw new AssertionError("No runner starts");
			}, PLUGIN, INSTALLED, NO_SCOPE, new StringReader(""), NO_PAUSE, output, new PrintWriter(errors, true));

		requireThat(status, "status").isEqualTo(2);
		requireThat(errors.toString(), "errors").contains("harness-b-runner").
			contains("sandbox_workspace_write.network_access = true");
		requireThat(output.size(), "outputBytes").isEqualTo(0);
	}

	/**
	 * Verifies that outside a nested session, except on native Windows, a launch from a command of the plugin's own
	 * harness that no request server serves is refused with status 2, naming the command that starts the server, before
	 * the launcher selects an artifact, starts a runner or writes a request.
	 *
	 * @throws IOException if fixture I/O fails
	 */
	@Test
	public void refusesOwnHarnessWithoutServer() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path project = project(jvm, cleanup);
			ByteArrayOutputStream output = new ByteArrayOutputStream();
			StringWriter errors = new StringWriter();

			int status = RunnerRelay.relay("harness-b", "harness-a", MARKERS, new String[]{"--project",
					project.toString()}, OWN_HARNESS, Platform.LINUX_X64, () ->
				{
					throw new AssertionError("No artifact is selected");
				}, (_, _) ->
				{
					throw new AssertionError("No runner starts");
				}, PLUGIN, INSTALLED, scopes(project), new StringReader(""), NO_PAUSE, output,
				new PrintWriter(errors, true));

			requireThat(status, "status").isEqualTo(2);
			requireThat(errors.toString(), "errors").contains("No request server serves this session").
				contains(PLUGIN.resolve("bin/request-server").toString());
			requireThat(output.size(), "outputBytes").isEqualTo(0);
			requireThat(Files.exists(sessionDirectory(project).resolve(RequestServer.REQUESTS)), "requestsExist").
				isFalse();
		}
	}

	/**
	 * Verifies that outside a nested session, except on native Windows, the launcher selects no artifact and starts no
	 * runner, but requests a session of its harness from the request server that serves the session that runs it.
	 *
	 * @throws IOException if fixture I/O fails
	 */
	@Test
	public void forwardsOwnHarnessToServer() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path project = project(jvm, cleanup);
			Path session = Files.createDirectories(sessionDirectory(project));
			Path requests = Files.createDirectories(session.resolve(RequestServer.REQUESTS));
			Files.createDirectories(session.resolve("responses"));
			try (FileChannel channel = FileChannel.open(session.resolve(RequestServer.LOCK_FILE),
				StandardOpenOption.CREATE, StandardOpenOption.WRITE);
				FileLock _ = channel.lock())
			{
				int status = RunnerRelay.relay("harness-b", "harness-a", MARKERS, new String[]{"--project",
						project.toString(), "--model", "model-b", "--effort", "effort-b"}, OWN_HARNESS, Platform.LINUX_X64,
					() ->
					{
						throw new AssertionError("No artifact is selected");
					}, (_, _) ->
					{
						throw new AssertionError("No runner starts");
					}, PLUGIN, INSTALLED, scopes(project),
					new StringReader("{\"type\":\"turn\",\"prompt\":\"task\"}\n{\"type\":\"complete\"}\n"),
					() -> answer(requests), new ByteArrayOutputStream(), new PrintWriter(new StringWriter()));

				requireThat(status, "status").isEqualTo(0);
			}
		}
	}

	/**
	 * Creates a project of the session that runs the launcher.
	 *
	 * @param jvm     the test's JVM scope
	 * @param cleanup removes the project
	 * @return the project
	 * @throws IOException if the project cannot be created
	 */
	private static Path project(TestJvmScope jvm, TemporaryDirectories cleanup) throws IOException
	{
		Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "relay-")).toRealPath();
		Files.createDirectories(root.resolve("home"));
		return Files.createDirectories(root.resolve("project/.cat")).getParent();
	}

	/**
	 * Returns the CAT session directory of the session that runs the launcher.
	 *
	 * @param project the session's project
	 * @return the directory
	 */
	private static Path sessionDirectory(Path project)
	{
		return project.resolve(".cat/sessions").resolve(SESSION_ID);
	}

	/**
	 * Returns how the launcher opens the tool scope of the session that runs it.
	 *
	 * @param project the session's project
	 * @return the scopes
	 */
	private static RequestServer.SessionScope scopes(Path project)
	{
		Path home = project.resolveSibling("home");
		Map<String, String> environment = Map.of(HARNESS_A.sessionVariable(), SESSION_ID, "HOME", home.toString(),
			"USERPROFILE", home.toString());
		return linkNotices ->
		{
			SessionRecords.write(HARNESS_A, home.resolve(".harness-a"), SESSION_ID, project);
			return ToolScope.forSession(environment, List.of(HARNESS_A), Yielding.waiting(), GitProjects.IGNORING,
				linkNotices);
		};
	}

	/**
	 * Verifies that a launch from a command of a harness session that names an option that only CAT's own starters
	 * pass is refused with status 2, naming the option, before the launcher selects an artifact, bounds the launch or
	 * starts a runner.
	 *
	 * @throws IOException if the relay fails
	 */
	@Test
	public void refusesInternalOptionFromHarnessSession() throws IOException
	{
		ByteArrayOutputStream output = new ByteArrayOutputStream();
		StringWriter errors = new StringWriter();

		int status = RunnerRelay.relay("harness-b", "harness-a", MARKERS, new String[]{"--policy-bound",
				"policy.json"}, OWN_HARNESS, Platform.LINUX_X64, () ->
			{
				throw new AssertionError("No artifact is selected");
			}, (_, _) ->
			{
				throw new AssertionError("No runner starts");
			}, PLUGIN, INSTALLED, NO_SCOPE, new StringReader(""), NO_PAUSE, output, new PrintWriter(errors, true));

		requireThat(status, "status").isEqualTo(2);
		requireThat(errors.toString(), "errors").contains("--policy-bound").contains("without --policy-bound");
		requireThat(output.size(), "outputBytes").isEqualTo(0);
	}

	/**
	 * Verifies that a launch that CAT's own starter bounds, from a command that no harness runs, runs the selected
	 * artifact's runner with the caller's options.
	 *
	 * @throws IOException if the relay fails
	 */
	@Test
	public void runsStarterBoundedLaunch() throws IOException
	{
		Path artifact = Path.of("/other-artifact").toAbsolutePath();
		Path runner = artifact.resolve("bin/harness-b-runner");
		List<List<String>> commands = new ArrayList<>();

		int status = RunnerRelay.relay("harness-b", "harness-a", MARKERS, new String[]{"--policy-bound",
				"policy.json"}, Map.of(), Platform.LINUX_X64,
			() -> "artifact=" + artifact + "\nrunner=" + runner + "\nsource=installed\n",
			(command, _) ->
			{
				commands.add(command);
				return 0;
			}, PLUGIN, INSTALLED, NO_SCOPE, new StringReader(""), NO_PAUSE, new ByteArrayOutputStream(),
			new PrintWriter(new StringWriter()));

		requireThat(status, "status").isEqualTo(0);
		requireThat(commands, "commands").isEqualTo(List.of(List.of(runner.toString(), "--policy-bound",
			"policy.json")));
	}

	/**
	 * Verifies that a launch from a command that no harness session runs is refused with status 2 and a message that
	 * says to run the launcher from a Claude Code or Codex session, before the launcher selects an artifact, starts a
	 * runner or sends a request.
	 *
	 * @throws IOException if the relay fails
	 */
	@Test
	public void refusesUnmarkedLaunch() throws IOException
	{
		ByteArrayOutputStream output = new ByteArrayOutputStream();
		StringWriter errors = new StringWriter();

		int status = RunnerRelay.relay("harness-b", "harness-a", MARKERS, new String[]{"--project", "project"},
			Map.of(), Platform.LINUX_X64, () ->
			{
				throw new AssertionError("No artifact is selected");
			}, (_, _) ->
			{
				throw new AssertionError("No runner starts");
			}, PLUGIN, INSTALLED, NO_SCOPE, new StringReader(""), NO_PAUSE, output, new PrintWriter(errors, true));

		requireThat(status, "status").isEqualTo(2);
		requireThat(errors.toString(), "errors").contains("Run this command from a Claude Code or Codex session.");
		requireThat(output.size(), "outputBytes").isEqualTo(0);
	}

	/**
	 * Verifies that a launch from a command that only the other harness runs is refused with status 2, naming the
	 * plugin to use, before the launcher selects an artifact, starts a runner or sends a request.
	 *
	 * @throws IOException if the relay fails
	 */
	@Test
	public void refusesOtherHarness() throws IOException
	{
		ByteArrayOutputStream output = new ByteArrayOutputStream();
		StringWriter errors = new StringWriter();

		int status = RunnerRelay.relay("harness-b", "harness-a", MARKERS, new String[]{"--project", "project"},
			Map.of(OTHER_MARKER, "thread"), Platform.LINUX_X64, () ->
			{
				throw new AssertionError("No artifact is selected");
			}, (_, _) ->
			{
				throw new AssertionError("No runner starts");
			}, PLUGIN, INSTALLED, NO_SCOPE, new StringReader(""), NO_PAUSE, output, new PrintWriter(errors, true));

		requireThat(status, "status").isEqualTo(2);
		requireThat(errors.toString(), "errors").contains("harness-b runs this command").
			contains("Run the runner of CAT's harness-b plugin instead");
		requireThat(output.size(), "outputBytes").isEqualTo(0);
	}

	/**
	 * Verifies that inside a nested session whose runner lets its session request no sessions, a launch is refused with
	 * status 2 and the option that lets it, before the launcher selects an artifact, starts a runner or sends a
	 * request.
	 *
	 * @throws IOException if the relay fails
	 */
	@Test
	public void refusesNestedSessionWithoutRequests() throws IOException
	{
		ByteArrayOutputStream output = new ByteArrayOutputStream();
		StringWriter errors = new StringWriter();

		int status = RunnerRelay.relay("harness-b", "harness-a", MARKERS, new String[]{"--project", "project"},
			Map.of(HarnessEnvironment.NESTED_SESSION_VARIABLE, HarnessEnvironment.NESTED_SESSION_VALUE, OWN_MARKER, "1"),
			Platform.LINUX_X64, () ->
			{
				throw new AssertionError("No artifact is selected");
			}, (_, _) ->
			{
				throw new AssertionError("No runner starts");
			}, PLUGIN, INSTALLED, NO_SCOPE, new StringReader(""), NO_PAUSE, output, new PrintWriter(errors, true));

		requireThat(status, "status").isEqualTo(2);
		requireThat(errors.toString(), "errors").contains("harness-b-runner refuses to start a session").
			contains("--session-requests");
		requireThat(output.size(), "outputBytes").isEqualTo(0);
	}

	/**
	 * Verifies that inside a nested session the launcher selects no artifact and starts no runner, but requests a
	 * session of its harness from the nested session's runner.
	 *
	 * @throws IOException if fixture I/O fails
	 */
	@Test
	public void forwardsInsideNestedSession() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			// Requirement: R-I9, R-I11
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "relay-")).toRealPath();
			Path requests = Files.createDirectories(root.resolve("session/requests"));
			Path project = Files.createDirectory(root.resolve("project"));

			int status = RunnerRelay.relay("harness-b", "harness-a", MARKERS, new String[]{"--project",
					project.toString(), "--model", "model-b", "--effort", "effort-b"},
				Map.of(RunnerRelay.REQUESTS_VARIABLE, requests.toString(), OWN_MARKER, "1"), Platform.LINUX_X64, () ->
				{
					throw new AssertionError("No artifact is selected");
				}, (_, _) ->
				{
					throw new AssertionError("No runner starts");
				}, PLUGIN, INSTALLED, NO_SCOPE,
					new StringReader("{\"type\":\"turn\",\"prompt\":\"task\"}\n{\"type\":\"complete\"}\n"),
				() -> answer(requests), new ByteArrayOutputStream(), new PrintWriter(new StringWriter()));

			requireThat(status, "status").isEqualTo(0);
		}
	}

	/**
	 * Answers the only request as a fake parent runner would: it completes a request for {@code harness-b} and refuses
	 * any other.
	 *
	 * @param requests the nested session's requests directory
	 * @throws IOException if the request cannot be read or the response written
	 */
	private static void answer(Path requests) throws IOException
	{
		Path file;
		try (Stream<Path> files = Files.list(requests))
		{
			file = files.filter(path -> path.getFileName().toString().endsWith(".tar")).findFirst().
				orElseThrow(() -> new IOException("No request"));
		}
		String harness = "";
		try (InputStream bytes = Files.newInputStream(file);
			TarArchiveInputStream archive = new TarArchiveInputStream(bytes))
		{
			for (TarArchiveEntry entry = archive.getNextEntry(); entry != null; entry = archive.getNextEntry())
			{
				if (entry.getName().equals("request.json"))
				{
					harness = JsonMapper.builder().build().readTree(new String(archive.readAllBytes(),
						StandardCharsets.UTF_8)).path("harness").asString();
				}
			}
		}
		String status = "refused";
		if (harness.equals("harness-b"))
			status = "completed";
		String id = file.getFileName().toString().replace(".tar", "");
		Path response = Files.createDirectories(requests.resolveSibling("responses").resolve(id));
		Files.writeString(response.resolve("response.json"), "{\"status\":\"" + status + "\"}");
	}
}
