package com.holdmyspot.cat.claude.optimizer.test;

import com.holdmyspot.cat.common.FileLocks;
import com.holdmyspot.cat.common.git.Git;
import com.holdmyspot.cat.common.runner.policy.CheckedHarnessPrograms;
import com.holdmyspot.cat.common.secrets.HarnessTrialSecrets;
import com.holdmyspot.cat.common.optimizer.adapter.RunnerSessions;
import com.holdmyspot.cat.common.runner.SessionRequestAccess;
import com.holdmyspot.cat.common.runner.SessionRequestForwarder;
import com.holdmyspot.cat.common.runner.fakes.test.RequestingNestedSession;
import java.io.StringReader;
import java.io.StringWriter;
import java.util.concurrent.atomic.AtomicInteger;
import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static org.testng.Assert.expectThrows;

import com.holdmyspot.cat.claude.optimizer.ClaudeOptimizerCommandScope;
import com.holdmyspot.cat.claude.optimizer.ClaudePromptOptimizer;
import com.holdmyspot.cat.claude.secrets.ClaudeOptimizerCommandScopeAccess;
import com.holdmyspot.cat.claude.test.ClaudeTranscripts;
import com.holdmyspot.cat.claude.secrets.ClaudeOptimizerCommandScopeSecrets;
import com.holdmyspot.cat.common.Platform;
import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.optimizer.cli.PromptOptimizerCli;
import com.holdmyspot.cat.common.optimizer.inventory.InventoryScanner;
import com.holdmyspot.cat.common.optimizer.port.HostInterruptSignal;
import org.testng.annotations.DataProvider;
import org.testng.SkipException;
import org.testng.annotations.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import com.holdmyspot.cat.common.fakes.test.Yielding;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFileAttributeView;
import java.nio.file.attribute.PosixFilePermissions;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Tests {@link ClaudeOptimizerCommandScope}'s resolution of the environment, through the commands that the
 * {@link ClaudePromptOptimizer} launcher runs, without starting a harness.
 */
public final class ClaudePromptOptimizerTest
{
	private static final Path FIXTURE = Path.of("../../common/cli/src/test/resources/optimizer/cli/campaign.json");
	private static final String CAMPAIGN = "fixture-campaign";
	private static final String SESSION_ID = "2c4e6a8b-1d3f-4a5c-9e7b-0f2d4c6e8a1b";
	private static final String LAUNCH_REFUSAL = "No request server serves this session";
	private static final String MISSING_TARGET = "The target does not exist: ";

	/**
	 * Creates the test.
	 */
	public ClaudePromptOptimizerTest()
	{
	}

	/**
	 * A project with the fixture campaign, and a home directory.
	 *
	 * @param root the project
	 * @param home the home directory
	 */
	private record Setup(Path root, Path home)
	{
	}

	/**
	 * Creates a project and a home directory.
	 *
	 * @param scope removes them
	 * @return the setup
	 * @throws IOException if a file cannot be written
	 */
	private static Setup setup(TemporaryDirectories scope) throws IOException
	{
		Path root = scope.add(Files.createTempDirectory("claude-optimizer-project")).toRealPath();
		Files.createDirectory(root.resolve(".git"));
		Path campaign = root.resolve(".cat/sessions").resolve(SESSION_ID).resolve("optimizer").resolve(CAMPAIGN).
			resolve("held_out");
		Files.createDirectories(campaign);
		Files.copy(FIXTURE, campaign.resolve("campaign.json"));
		Path home = scope.add(Files.createTempDirectory("claude-optimizer-home")).toRealPath();
		ClaudeTranscripts.write(home.resolve(".claude"), SESSION_ID, root, root);
		writeLauncher(home.resolve("artifact"));
		return new Setup(root, home);
	}

	/**
	 * Writes a stand-in for the artifact's {@code claude-runner} launcher, which resolves every agent to the same
	 * model and effort, those that the stored campaign's evaluator settings record, so that no setting is stale.
	 *
	 * @param artifact the artifact
	 * @throws IOException if the launcher cannot be written
	 */
	private static void writeLauncher(Path artifact) throws IOException
	{
		String output = "harness=claude\nowner=agent:assertion-evaluator-xhigh\nmodel=evaluator-model\neffort=high\n";
		Path bin = Files.createDirectories(artifact.resolve("bin"));
		if (Platform.current().isWindows())
		{
			Files.writeString(bin.resolve("claude-runner.cmd"), "@echo off\r\n" + output.lines().
				map(line -> "echo " + line).collect(Collectors.joining("\r\n")) + "\r\n");
			return;
		}
		Path launcher = bin.resolve("claude-runner");
		Files.writeString(launcher, "#!/bin/sh\nprintf '" + output.replace("\n", "\\n") + "'\n");
		requireThat(launcher.toFile().setExecutable(true), "setExecutable").isTrue();
	}

	/**
	 * Runs the launcher on Linux.
	 *
	 * @param setup the project and home
	 * @param environment the environment
	 * @param args the arguments
	 * @param output receives the output
	 * @return the exit code
	 */
	private static int run(Setup setup, Map<String, String> environment, List<String> args, StringBuilder output)
	{
		return run(setup, environment, Platform.LINUX_X64, args, output);
	}

	/**
	 * Runs the launcher.
	 *
	 * @param setup the project and home
	 * @param environment the environment
	 * @param platform the platform that runs the launcher
	 * @param args the arguments
	 * @param output receives the output
	 * @return the exit code
	 */
	private static int run(Setup setup, Map<String, String> environment, Platform platform, List<String> args,
		StringBuilder output)
	{
		ByteArrayOutputStream bytes = new ByteArrayOutputStream();
		int exit;
		try (PrintStream out = new PrintStream(bytes, true, StandardCharsets.UTF_8))
		{
			ClaudeOptimizerCommandScopeAccess access =
				ClaudeOptimizerCommandScopeSecrets.getClaudeOptimizerCommandScopeAccess();
			try (ClaudeOptimizerCommandScope scope = access.newClaudeOptimizerCommandScope(environment, setup.home(),
				setup.root(), setup.home().resolve("artifact"), Yielding.waiting()))
			{
				exit = PromptOptimizerCli.run(scope, args, ZoneOffset.UTC, platform, out);
			}
		}
		output.append(bytes.toString(StandardCharsets.UTF_8));
		return exit;
	}

	/**
	 * Verifies that an installed-plugins query for a plugin name without a marketplace is refused as invalid input
	 * that states the form of the name, instead of reporting that the plugin has no installed copy.
	 *
	 * @throws IOException if a file cannot be written
	 */
	@Test
	public void rejectsPluginNameWithoutMarketplace() throws IOException
	{
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Setup setup = setup(scope);
			Path configuration = Files.createDirectory(setup.home().resolve("claude-configuration"));
			Path records = configuration.resolve("plugins/installed_plugins.json");
			Files.createDirectories(records.getParent());
			Files.writeString(records, "{\"version\":2,\"plugins\":{\"docs@fixture\":[]}}");
			ByteArrayOutputStream bytes = new ByteArrayOutputStream();
			String[] args = {"harness-info", "installed-plugins", setup.root().toString(), "docs"};
			int exit;
			try (PrintStream out = new PrintStream(bytes, true, StandardCharsets.UTF_8))
			{
				exit = PromptOptimizerCli.run(args, _ ->
					ClaudeOptimizerCommandScopeSecrets.getClaudeOptimizerCommandScopeAccess().
						newClaudeOptimizerCommandScope(Map.of("CLAUDE_CONFIG_DIR", configuration.toString()),
							setup.home(), setup.root(), setup.home().resolve("artifact"), Yielding.waiting()),
					ZoneOffset.UTC, out);
			}
			requireThat(exit, "exit").isEqualTo(2);
			JsonNode report = JsonMapper.builder().build().readTree(bytes.toString(StandardCharsets.UTF_8));
			requireThat(report.path("status").stringValue(), "status").isEqualTo("invalid_input");
			requireThat(report.path("message").stringValue(), "message").contains("docs").
				contains("<plugin>@<marketplace>");
		}
	}

	/**
	 * Verifies that a command that an owner of another harness starts runs the Git program that the owner checked, not
	 * the one that {@code PATH} names, since the owner starts the command outside its session's sandbox. The command runs
	 * Git, for example, to learn whether Git tracks an empty file that nobody may write, while it reads a plugin's
	 * folder. The choice ends with the command.
	 *
	 * @throws IOException if a file cannot be written
	 */
	@Test
	public void peerCommandStartsOwnersGit() throws IOException
	{
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Setup setup = setup(scope);
			Path checked = setup.home().resolve("checked").resolve("git");
			Path base = Files.createDirectory(setup.home().resolve("plugin-base"));
			PosixFileAttributeView view = Files.getFileAttributeView(Files.writeString(base.resolve("empty"), ""),
				PosixFileAttributeView.class);
			if (view == null)
				throw new SkipException("The file system has no POSIX modes, and no such sandbox runs on it");
			view.setPermissions(PosixFilePermissions.fromString("r--r--r--"));
			Map<String, String> environment = new HashMap<>(Map.of("CLAUDE_CONFIG_DIR",
				setup.home().resolve("claude-configuration").toString()));
			// What the owner does when it starts the peer, after checking Git
			try (Git.ProgramChoice _ = Git.useProgram(checked))
			{
				Git.passProgramTo(environment);
			}

			try (ClaudeOptimizerCommandScope peer = ClaudeOptimizerCommandScopeSecrets.
				getClaudeOptimizerCommandScopeAccess().newClaudeOptimizerCommandScope(environment, setup.home(),
					setup.root(), setup.home().resolve("artifact"), Yielding.waiting()))
			{
				// The trial's record is refused after the scope has prepared the programs that a command starts
				HarnessTrialSecrets.getHarnessTrialAccess().run(peer,
					new ByteArrayInputStream("{}\n".getBytes(StandardCharsets.UTF_8)), new ByteArrayOutputStream());
				IOException refused = expectThrows(IOException.class, () -> InventoryScanner.scan(base, Set.of()));
				requireThat(refused.getMessage(), "message").contains(checked.toString());
			}

			requireThat(Git.program(), "afterPeer").isEqualTo("git");
		}
	}

	/**
	 * A peer that the owner of another harness starts uses the {@code claude} that the owner checked and passed to it,
	 * not whatever its own {@code PATH} names, and passes it on to the CAT programs that it starts until it closes.
	 *
	 * @throws IOException if the fixture cannot be created, or the peer cannot read its input
	 */
	@Test
	public void peerCommandStartsOwnersClaude() throws IOException
	{
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Setup setup = setup(scope);
			Path checked = setup.home().resolve("checked").resolve("claude");
			Map<String, String> environment = new HashMap<>(Map.of("CLAUDE_CONFIG_DIR",
				setup.home().resolve("claude-configuration").toString()));
			// What the owner does when it starts the peer, after checking claude
			try (CheckedHarnessPrograms.Choice _ = CheckedHarnessPrograms.use("claude", checked))
			{
				CheckedHarnessPrograms.passTo(environment);
			}
			ClaudeOptimizerCommandScopeAccess access = ClaudeOptimizerCommandScopeSecrets.
				getClaudeOptimizerCommandScopeAccess();

			try (ClaudeOptimizerCommandScope peer = access.newClaudeOptimizerCommandScope(environment, setup.home(),
				setup.root(), setup.home().resolve("artifact"), Yielding.waiting()))
			{
				// The trial's record is refused after the scope has prepared the programs that a command starts
				HarnessTrialSecrets.getHarnessTrialAccess().run(peer,
					new ByteArrayInputStream("{}\n".getBytes(StandardCharsets.UTF_8)), new ByteArrayOutputStream());
				Map<String, String> passedOn = new HashMap<>();
				CheckedHarnessPrograms.passTo(passedOn);
				requireThat(CheckedHarnessPrograms.passed("claude", passedOn), "passedOn").
					isEqualTo(Optional.of(checked));
				requireThat(access.harnessProgram(peer), "program").isEqualTo(checked.toString());
			}
			Map<String, String> afterPeer = new HashMap<>();
			CheckedHarnessPrograms.passTo(afterPeer);
			requireThat(CheckedHarnessPrograms.passed("claude", afterPeer), "afterPeer").isEqualTo(Optional.empty());
		}
	}

	/**
	 * Verifies that on native Windows, where CAT cannot read yet what Claude Code's sandbox lets the session's or its
	 * trials' commands do, {@code start} is refused with the reason, which names what CAT cannot read and directs the
	 * user to WSL2 or Codex.
	 *
	 * @throws IOException if a file cannot be written
	 */
	@Test
	public void startRefusedOnNativeWindows() throws IOException
	{
		// Requirement: R-I46
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Setup setup = setup(scope);
			StringBuilder output = new StringBuilder();
			int exit = run(setup, Map.of("CLAUDE_CODE_SESSION_ID", SESSION_ID, "CLAUDECODE", "1"),
				Platform.WINDOWS_X64,
				List.of("start", "prompts/a.md"), output);
			requireThat(exit, "exit").isEqualTo(1);
			JsonNode json = JsonMapper.builder().build().readTree(output.toString());
			requireThat(json.get("status").asString(), "status").isEqualTo("refused");
			requireThat(json.get("message").asString(), "message").
				contains("CAT cannot read yet what that sandbox lets commands do").contains("WSL2").contains("Codex");
		}
	}

	/**
	 * Verifies that {@code status} prints the campaign's status JSON, in a session whose host has no transcript, since
	 * the command never polls for host interrupts.
	 *
	 * @throws IOException if a file cannot be written
	 */
	@Test
	public void statusPrintsFixtureCampaign() throws IOException
	{
		// Requirement: R-I4
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Setup setup = setup(scope);
			StringBuilder output = new StringBuilder();
			int exit = run(setup, Map.of("CLAUDE_CODE_SESSION_ID", SESSION_ID, "CLAUDECODE", "1"),
				List.of("status", CAMPAIGN), output);
			requireThat(exit, "exit").isEqualTo(0);
			JsonNode json = JsonMapper.builder().build().readTree(output.toString());
			requireThat(json.get("campaign").asString(), "campaign").isEqualTo(CAMPAIGN);
			requireThat(json.get("harness").asString(), "harness").isEqualTo("claude");
			requireThat(json.has("choices"), "hasChoices").isTrue();
		}
	}

	/**
	 * Verifies that {@code status}, run in a folder below the project that holds its own {@code .git} folder, such as a
	 * clone, reads the campaign from the CAT session directory in the project that the session's transcript names, and
	 * creates no CAT session directory in that folder.
	 *
	 * @throws IOException if a file cannot be written
	 */
	@Test
	public void statusUsesProjectInTranscript() throws IOException
	{
		// Requirement: R-I4
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Setup project = setup(scope);
			Path clone = Files.createDirectories(project.root().resolve("work/clone"));
			Files.createDirectory(clone.resolve(".git"));
			StringBuilder output = new StringBuilder();

			int exit = run(new Setup(clone, project.home()), Map.of("CLAUDE_CODE_SESSION_ID", SESSION_ID, "CLAUDECODE", "1"),
				List.of("status", CAMPAIGN), output);

			requireThat(exit, "exit").isEqualTo(0);
			JsonNode json = JsonMapper.builder().build().readTree(output.toString());
			requireThat(json.get("campaign").asString(), "campaign").isEqualTo(CAMPAIGN);
			requireThat(Files.exists(clone.resolve(".cat")), "cloneHoldsCatFolder").isFalse();
		}
	}

	/**
	 * Verifies that {@code status} of a session whose transcript does not exist is refused, naming the session, and
	 * does not look for the campaign in the folder that the command runs in.
	 *
	 * @throws IOException if a file cannot be written
	 */
	@Test
	public void statusWithoutTranscriptIsRefused() throws IOException
	{
		// Requirement: R-I4
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Setup project = setup(scope);
			Files.delete(project.home().resolve(".claude/projects/-project-folder/" + SESSION_ID + ".jsonl"));
			StringBuilder output = new StringBuilder();

			int exit = run(project, Map.of("CLAUDE_CODE_SESSION_ID", SESSION_ID, "CLAUDECODE", "1"),
				List.of("status", CAMPAIGN), output);

			requireThat(exit, "exit").isEqualTo(1);
			JsonNode json = JsonMapper.builder().build().readTree(output.toString());
			requireThat(json.get("message").asString(), "message").contains(SESSION_ID).
				contains(project.home().resolve(".claude").toString());
		}
	}

	/**
	 * Verifies that polling for host interrupts fails with a clear message if the host session has no transcript.
	 *
	 * @throws IOException if a file cannot be written
	 */
	@Test
	public void missingTranscriptFailsPolling() throws IOException
	{
		// Requirement: R-I4
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Path configuration = scope.add(Files.createTempDirectory("claude-optimizer-config"));
			HostInterruptSignal signal = ClaudeOptimizerCommandScopeSecrets.getClaudeOptimizerCommandScopeAccess().interrupts(
				Map.of("CLAUDE_CODE_SESSION_ID", "session-1"), configuration, Clock.systemUTC());
			IOException failure = null;
			try
			{
				signal.isInterruptedAfter(Instant.EPOCH);
			}
			catch (IOException e)
			{
				failure = e;
			}
			requireThat(failure, "failure").isNotNull();
			requireThat(failure.getMessage(), "message").contains("session-1");
		}
	}

	/**
	 * Verifies that the transcript below {@code CLAUDE_CONFIG_DIR} is found when the host session is named.
	 *
	 * @throws IOException if a file cannot be written
	 */
	@Test
	public void findsTranscript() throws IOException
	{
		// Requirement: R-I4
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Path configuration = scope.add(Files.createTempDirectory("claude-optimizer-config"));
			Path projects = Files.createDirectories(configuration.resolve("projects").resolve("p"));
			Files.writeString(projects.resolve("session-1.jsonl"), "");
			HostInterruptSignal signal = ClaudeOptimizerCommandScopeSecrets.getClaudeOptimizerCommandScopeAccess().interrupts(
				Map.of("CLAUDE_CODE_SESSION_ID", "session-1"), configuration, Clock.systemUTC());
			requireThat(signal.isInterruptedAfter(Instant.EPOCH), "interrupted").isFalse();
		}
	}

	/**
	 * Verifies that a command is refused, naming the variable that it lacks, when the environment names no host
	 * session to own the campaigns.
	 *
	 * @throws IOException if a file cannot be written
	 */
	@Test
	public void statusWithoutHostSessionIsRefused() throws IOException
	{
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Setup setup = setup(scope);
			StringBuilder output = new StringBuilder();
			int exit = run(setup, Map.of("CLAUDECODE", "1"), List.of("status", CAMPAIGN), output);
			requireThat(exit, "exit").isEqualTo(1);
			requireThat(output.toString(), "output").contains("CLAUDE_CODE_SESSION_ID").contains("claude session");
			requireThat(Files.exists(setup.root().resolve(".cat/sessions").resolve(SESSION_ID).resolve("temp")),
				"sessionCreated").isFalse();
		}
	}

	/**
	 * Verifies that invalid input is rejected with exit code 2.
	 *
	 * @throws IOException if a file cannot be written
	 */
	@Test
	public void invalidCommandExitsWithTwo() throws IOException
	{
		// Requirement: R-I4
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Setup setup = setup(scope);
			StringBuilder output = new StringBuilder();
			int exit = run(setup, Map.of("CLAUDECODE", "1"), List.of("frobnicate"), output);
			requireThat(exit, "exit").isEqualTo(2);
		}
	}

	/**
	 * Returns environments of a harness session's {@code start}, each with how its refusal begins when no request
	 * server serves the session that runs it, and its exit status: a command whose worktree requests go to the missing
	 * server is refused with status 2 before it changes anything.
	 *
	 * @return the environments, the beginnings of the refusals and the exit statuses
	 */
	@DataProvider
	public static Object[][] launchRoutes()
	{
		return new Object[][]
		{
			// Claude Code runs the command, so its sessions go to its request server, and none serves the session
			{Map.of("CLAUDE_CODE_SESSION_ID", SESSION_ID, "CLAUDECODE", "1"), LAUNCH_REFUSAL, 2},
			// Only Codex runs the command, so each of its sessions is refused, with the reason, when it starts
			{Map.of("CLAUDE_CODE_SESSION_ID", SESSION_ID, "CODEX_THREAD_ID", "thread"), MISSING_TARGET, 1}
		};
	}

	/**
	 * Verifies that {@code start} is refused, before it starts any session, for want of a request server only when
	 * its sessions go to the session's request server. On every other route the command goes on, here to refuse the
	 * target that does not exist.
	 *
	 * @param variables the environment's variables, besides the home folder
	 * @param refusal   how the refusal begins
	 * @param status    the command's exit status
	 * @throws IOException if a file cannot be written
	 */
	@Test(dataProvider = "launchRoutes")
	public void startNeedsServerOnServedRoute(Map<String, String> variables, String refusal, int status)
		throws IOException
	{
		// Requirement: R-W17
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Setup setup = setup(scope);
			Map<String, String> environment = new HashMap<>(variables);
			environment.put(Platform.current().homeVariable(), setup.home().toString());
			StringBuilder output = new StringBuilder();

			int exit = run(setup, environment, List.of("start", "prompts/missing.md"), output);

			requireThat(exit, "exit").isEqualTo(status);
			JsonNode json = JsonMapper.builder().build().readTree(output.toString());
			requireThat(json.get("status").asString(), "status").isEqualTo("refused");
			requireThat(json.get("message").asString(), "message").startsWith(refusal);
		}
	}

	/**
	 * Verifies that each command that may start sessions, run in a nested session whose caller lets it request
	 * no sessions, is refused with exit code 2 before it changes anything, with a message that names the caller's
	 * options that would allow the sessions and does not suggest starting Codex with {@code --no-daemon}.
	 *
	 * @param command the command and its arguments
	 * @throws IOException if a file cannot be read or written
	 */
	@Test(dataProvider = "sessionCommands")
	public void nestedCommandRefusedWithoutRequests(List<String> command) throws IOException
	{
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Setup setup = setup(scope);
			Map<String, String> environment = new HashMap<>(Map.of("CLAUDE_CODE_SESSION_ID", SESSION_ID, "CLAUDECODE",
				"1", "CAT_NESTED_SESSION", "1"));
			environment.put(Platform.current().homeVariable(), setup.home().toString());
			List<String> before = tree(setup.root());
			StringBuilder output = new StringBuilder();

			int exit = run(setup, environment, command, output);

			requireThat(exit, "exit").isEqualTo(2);
			JsonNode json = JsonMapper.builder().build().readTree(output.toString());
			requireThat(json.get("status").asString(), "status").isEqualTo("refused");
			requireThat(json.get("message").asString(), "message").contains("--session-requests <count>").
				contains("--request-depth <levels>").doesNotContain("--no-daemon");
			requireThat(tree(setup.root()), "tree").isEqualTo(before);
		}
	}

	/**
	 * Returns every command that may start sessions, each with the session requests of a nested session whose runner
	 * refuses the next session and whether the nested session first serves the one session it allows.
	 *
	 * @return the commands and their arguments, the nested session's session requests and whether one session is served
	 *         first
	 */
	@DataProvider
	public static Object[][] spentSessions()
	{
		List<Object[]> cases = new ArrayList<>();
		for (Object[] command : sessionCommands())
		{
			cases.add(new Object[]{command[0], 0, false});
			cases.add(new Object[]{command[0], 1, true});
		}
		return cases.toArray(Object[][]::new);
	}

	/**
	 * Verifies that each command that may start sessions, run in a nested session whose runner serves its
	 * sessions but whose limits, as the runner states them, allow no further session, is refused with exit code 2
	 * before it changes anything, with the message that names the caller's options that would allow the sessions.
	 *
	 * @param command         the command and its arguments
	 * @param sessionRequests how many sessions the nested session allows
	 * @param serveFirst      indicates whether the nested session serves one session before
	 * @throws IOException if a file cannot be read or written
	 */
	@Test(dataProvider = "spentSessions", timeOut = 30_000)
	public void nestedCommandRefusedWhenNoFurtherSession(List<String> command, int sessionRequests, boolean serveFirst)
		throws IOException
	{
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Setup setup = setup(scope);
			Path results = scope.add(Files.createTempDirectory("claude-optimizer-results")).toRealPath();
			try (RequestingNestedSession parent = new RequestingNestedSession(results.resolve("parent"), new FileLocks(),
				sessionRequests))
			{
				if (serveFirst)
				{
					AtomicInteger checks = new AtomicInteger();
					Path project = Files.createDirectories(results.resolve("project"));
					SessionRequestForwarder.serve(RunnerSessions.COMMAND, "claude", results, List.of("--project",
						project.toString(), "--results", results.resolve("results").toString(), "--model",
						"model-a", "--effort", "effort-a"), new StringReader("{\"type\":\"turn\",\"prompt\":\"task\"}\n" +
						"{\"type\":\"complete\"}\n"), new StringWriter(), parent.requests(), () ->
					{
						if (checks.incrementAndGet() > 10_000_000)
							throw new IOException("The first session did not end");
						Thread.yield();
					});
				}
				Map<String, String> environment = new HashMap<>(Map.of("CLAUDE_CODE_SESSION_ID", SESSION_ID, "CLAUDECODE",
				"1", "CAT_NESTED_SESSION", "1"));
				environment.put(SessionRequestAccess.REQUESTS_VARIABLE, parent.requests().toString());
				environment.put(Platform.current().homeVariable(), setup.home().toString());
				List<String> before = tree(setup.root());
				String reason;
				if (sessionRequests == 0)
					reason = SessionRequestAccess.NO_REQUESTS_REASON;
				else
					reason = SessionRequestAccess.limitReason(sessionRequests);
				StringBuilder output = new StringBuilder();

				int exit = run(setup, environment, command, output);

				requireThat(exit, "exit").isEqualTo(2);
				JsonNode json = JsonMapper.builder().build().readTree(output.toString());
				requireThat(json.get("status").asString(), "status").isEqualTo("refused");
				requireThat(json.get("message").asString(), "message").
					contains(SessionRequestAccess.refusalMessage(RunnerSessions.COMMAND, reason)).
					doesNotContain("--no-daemon");
				requireThat(tree(setup.root()), "tree").isEqualTo(before);
				requireThat(parent.launches().size(), "launches").isEqualTo(sessionRequests);
			}
		}
	}

	/**
	 * Returns every command that may start sessions with the build of the copy of CAT that runs it, the build that its
	 * nested session's runner states and whether the command is refused.
	 *
	 * @return the command, its build, the runner's build or null if the runner states none, and whether it is refused
	 */
	@DataProvider
	public static Object[][] buildsOfRunner()
	{
		List<Object[]> cases = new ArrayList<>();
		for (Object[] command : buildRefusedCommands())
		{
			cases.add(new Object[]{command[0], "1.0+b2280209e2eb1", "1.0+bbe2ab904e23e", true});
			cases.add(new Object[]{command[0], "1.0+bbe2ab904e23e", "1.0+bbe2ab904e23e", false});
			cases.add(new Object[]{command[0], "1.0+b2280209e2eb1", null, false});
		}
		return cases.toArray(Object[][]::new);
	}

	/**
	 * Verifies that each command that starts sessions, run in a nested session whose runner states another build than
	 * the copy of CAT that runs the command, is refused with exit code 2 before it changes or starts anything, with the
	 * message that names both builds, although the nested session allows more sessions, and that it is not refused for
	 * its build when the builds are equal or the runner states none.
	 *
	 * @param command     the command and its arguments
	 * @param ownBuild    the build of the copy of CAT that runs the command
	 * @param runnerBuild the build that the nested session's runner states, or null if it states none
	 * @param refused     indicates whether the command is refused
	 * @throws IOException if a file cannot be read or written
	 */
	@Test(dataProvider = "buildsOfRunner", timeOut = 30_000)
	public void nestedCommandRefusedOnOtherBuild(List<String> command, String ownBuild, String runnerBuild,
		boolean refused) throws IOException
	{
		// Requirement: R-I125
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Setup setup = setup(scope);
			Files.writeString(setup.home().resolve("artifact/bin/VERSION"), ownBuild + "\n");
			Path results = scope.add(Files.createTempDirectory("claude-optimizer-results")).toRealPath();
			Path parentRoot = results.resolve("parent");
			if (runnerBuild != null)
			{
				Files.createDirectories(parentRoot.resolve("bin"));
				Files.writeString(parentRoot.resolve("bin/VERSION"), runnerBuild + "\n");
			}
			try (RequestingNestedSession parent = new RequestingNestedSession(parentRoot, new FileLocks(), 5))
			{
				Map<String, String> environment = new HashMap<>(Map.of("CLAUDE_CODE_SESSION_ID", SESSION_ID, "CLAUDECODE",
					"1", "CAT_NESTED_SESSION", "1"));
				environment.put(SessionRequestAccess.REQUESTS_VARIABLE, parent.requests().toString());
				environment.put(Platform.current().homeVariable(), setup.home().toString());
				List<String> before = tree(setup.root());
				StringBuilder output = new StringBuilder();

				int exit = run(setup, environment, command, output);

				if (refused)
				{
					requireThat(exit, "exit").isEqualTo(2);
					JsonNode json = JsonMapper.builder().build().readTree(output.toString());
					requireThat(json.get("status").asString(), "status").isEqualTo("refused");
					String text = json.get("message").asString();
					requireThat(text, "message").isEqualTo(SessionRequestAccess.buildRefusalMessage(RunnerSessions.COMMAND,
						ownBuild, runnerBuild, command.getFirst().equals("start")));
					requireThat(text, "message").contains("CAT build " + ownBuild).contains("CAT build " + runnerBuild).
						contains("--install-cat").doesNotContain("older");
					if (command.getFirst().equals("start"))
					{
						requireThat(text, "message").contains("Run the command in the new nested session.").
							doesNotContain("belongs to the session that started it");
					}
					else
					{
						requireThat(text, "message").contains("A campaign belongs to the session that started it, so a " +
							"new nested session cannot continue it or start a second campaign for its target, and can start a " +
							"campaign for another target.").
							contains("The stop command is not refused here and ends this campaign.").
							doesNotContain("Run the command in the new nested session.");
					}
					requireThat(tree(setup.root()), "tree").isEqualTo(before);
				}
				else
					requireThat(output.toString(), "output").doesNotContain(" refuses to run: it runs from CAT build ");
				requireThat(parent.launches().size(), "launches").isEqualTo(0);
			}
		}
	}

	/**
	 * Returns every command that starts sessions and is refused for another build than its runner's, with each form of
	 * {@code decide}: a choice and a resolution of a conflict.
	 *
	 * @return the commands and their arguments
	 */
	@DataProvider
	public static Object[][] buildRefusedCommands()
	{
		List<Object[]> commands = new ArrayList<>(List.of(sessionCommands()));
		commands.add(new Object[]{List.of("decide", CAMPAIGN, "stop")});
		commands.add(new Object[]{List.of("decide", CAMPAIGN, "resolution_2")});
		return commands.toArray(Object[][]::new);
	}

	/**
	 * Returns the commands that start no session.
	 *
	 * @return the commands and their arguments
	 */
	@DataProvider
	public static Object[][] commandsThatStartNoSession()
	{
		return new Object[][]{{List.of("status", CAMPAIGN)}, {List.of("status")}, {List.of("stop", CAMPAIGN)}};
	}

	/**
	 * Verifies that {@code status} and {@code stop}, which start no session, are not refused in a nested session whose
	 * runner states another build than the copy of CAT that runs them, so that a campaign of the nested session can
	 * still be inspected and stopped.
	 *
	 * @param command the command and its arguments
	 * @throws IOException if a file cannot be read or written
	 */
	@Test(dataProvider = "commandsThatStartNoSession", timeOut = 30_000)
	public void nestedStatusAndStopRunOnOtherBuild(List<String> command) throws IOException
	{
		// Requirement: R-I125
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Setup setup = setup(scope);
			Files.writeString(setup.home().resolve("artifact/bin/VERSION"), "1.0+b2280209e2eb1\n");
			Path results = scope.add(Files.createTempDirectory("claude-optimizer-results")).toRealPath();
			Path parentRoot = results.resolve("parent");
			Files.createDirectories(parentRoot.resolve("bin"));
			Files.writeString(parentRoot.resolve("bin/VERSION"), "1.0+bbe2ab904e23e\n");
			try (RequestingNestedSession parent = new RequestingNestedSession(parentRoot, new FileLocks(), 5))
			{
				Map<String, String> environment = new HashMap<>(Map.of("CLAUDE_CODE_SESSION_ID", SESSION_ID, "CLAUDECODE",
					"1", "CAT_NESTED_SESSION", "1"));
				environment.put(SessionRequestAccess.REQUESTS_VARIABLE, parent.requests().toString());
				environment.put(Platform.current().homeVariable(), setup.home().toString());
				StringBuilder output = new StringBuilder();

				run(setup, environment, command, output);

				requireThat(output.toString(), "output").doesNotContain(" refuses to run: it runs from CAT build ");
				requireThat(parent.launches().size(), "launches").isEqualTo(0);
			}
		}
	}

	/**
	 * Returns every command that may start sessions.
	 *
	 * @return the commands and their arguments
	 */
	@DataProvider
	public static Object[][] sessionCommands()
	{
		return new Object[][]{{List.of("start", "prompts/a.md")}, {List.of("continue", CAMPAIGN)},
			{List.of("approve", CAMPAIGN, "000000000000")}, {List.of("request-changes", CAMPAIGN, "feedback")}};
	}

	/**
	 * Returns environments in which no harness session runs a command, each naming a session variable or none.
	 *
	 * @return the environments' variables
	 */
	@DataProvider
	public static Object[][] environmentsOfNoHarness()
	{
		return new Object[][]
		{
			// A terminal
			{Map.of()},
			// The session variable alone is no marker of Claude Code, as when it is set by hand
			{Map.of("CLAUDE_CODE_SESSION_ID", SESSION_ID)}
		};
	}

	/**
	 * Verifies that a command that no harness session runs is refused with exit code 2 and one message that tells the
	 * user to run it from a Claude Code or Codex session, and that the command changes nothing in the project.
	 *
	 * @param variables the environment's variables, besides the home folder
	 * @param command   the command and its arguments
	 * @throws IOException if a file cannot be read or written
	 */
	@Test(dataProvider = "commandsOfNoHarness")
	public void noHarnessCommandChangesNothing(Map<String, String> variables, List<String> command)
		throws IOException
	{
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Setup setup = setup(scope);
			Map<String, String> environment = new HashMap<>(variables);
			environment.put(Platform.current().homeVariable(), setup.home().toString());
			List<String> before = tree(setup.root());
			List<String> homeBefore = tree(setup.home());
			StringBuilder output = new StringBuilder();

			int exit = run(setup, environment, command, output);

			requireThat(exit, "exit").isEqualTo(2);
			JsonNode json = JsonMapper.builder().build().readTree(output.toString());
			requireThat(json.get("status").asString(), "status").isEqualTo("refused");
			requireThat(json.get("message").asString(), "message").
				contains("Run it from a Claude Code or Codex session.");
			requireThat(tree(setup.root()), "tree").isEqualTo(before);
			requireThat(tree(setup.home()), "home").isEqualTo(homeBefore);
		}
	}

	/**
	 * Returns every command and the environments in which no harness session runs it.
	 *
	 * @return the environments' variables and the commands
	 */
	@DataProvider
	public static Object[][] commandsOfNoHarness()
	{
		List<List<String>> commands = List.of(List.of("start", "prompts/a.md"), List.of("continue", CAMPAIGN),
			List.of("status", CAMPAIGN), List.of("status"), List.of("approve", CAMPAIGN, "000000000000"),
			List.of("request-changes", CAMPAIGN, "feedback"), List.of("stop", CAMPAIGN));
		List<Object[]> rows = new ArrayList<>();
		for (Object[] environment : environmentsOfNoHarness())
		{
			for (List<String> command : commands)
				rows.add(new Object[]{environment[0], command});
		}
		return rows.toArray(Object[][]::new);
	}

	/**
	 * Verifies that the usage text needs no harness session.
	 *
	 * @throws IOException if a file cannot be written
	 */
	@Test
	public void helpNeedsNoHarness() throws IOException
	{
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Setup setup = setup(scope);
			StringBuilder output = new StringBuilder();

			int exit = run(setup, Map.of(), List.of("help"), output);

			requireThat(exit, "exit").isEqualTo(0);
			JsonNode json = JsonMapper.builder().build().readTree(output.toString());
			requireThat(json.get("status").asString(), "status").isEqualTo("help");
		}
	}

	/**
	 * Lists every file and folder below a folder.
	 *
	 * @param root the folder
	 * @return the paths relative to {@code root}, sorted, each with its size if it is a file
	 * @throws IOException if the folder cannot be read
	 */
	private static List<String> tree(Path root) throws IOException
	{
		try (Stream<Path> paths = Files.walk(root))
		{
			List<String> entries = new ArrayList<>();
			for (Path path : (Iterable<Path>) paths::iterator)
			{
				StringBuilder entry = new StringBuilder(root.relativize(path).toString());
				if (Files.isRegularFile(path))
					entry.append(' ').append(Files.size(path));
				entries.add(entry.toString());
			}
			entries.remove("");
			Collections.sort(entries);
			return entries;
		}
	}
}
