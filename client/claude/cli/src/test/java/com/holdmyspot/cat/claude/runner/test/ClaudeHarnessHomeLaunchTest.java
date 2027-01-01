package com.holdmyspot.cat.claude.runner.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static java.nio.charset.StandardCharsets.ISO_8859_1;
import static org.testng.Assert.expectThrows;

import com.holdmyspot.cat.claude.runner.ClaudeAuthentication;
import com.holdmyspot.cat.claude.runner.ClaudeConnectionSettings;
import com.holdmyspot.cat.claude.runner.ClaudeRunner;
import com.holdmyspot.cat.claude.runner.ClaudeRunnerCli;
import com.holdmyspot.cat.claude.runner.ClaudeSessionRole;
import com.holdmyspot.cat.common.Platform;
import com.holdmyspot.cat.common.StubbedPrograms;
import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.fakes.test.GitWorkTrees;
import com.holdmyspot.cat.common.fakes.test.GitWorkTrees.Holding;
import com.holdmyspot.cat.common.fakes.test.TestJvmScope;
import com.holdmyspot.cat.common.fakes.test.Yielding;
import com.holdmyspot.cat.common.git.Git;
import com.holdmyspot.cat.common.optimizer.inventory.Sha256;
import com.holdmyspot.cat.common.runner.AuthenticationOptions;
import com.holdmyspot.cat.common.runner.HarnessCapacity;
import com.holdmyspot.cat.common.runner.HarnessRunnerOptions;
import com.holdmyspot.cat.common.runner.HarnessTemporaryRoot;
import com.holdmyspot.cat.common.runner.LiveNestedSession;
import com.holdmyspot.cat.common.runner.NestedSessionManager;
import com.holdmyspot.cat.common.runner.SessionRequestForwarder;
import com.holdmyspot.cat.common.runner.launcher.RunnerArguments;
import com.holdmyspot.cat.common.runner.login.CodexLoginService;
import com.holdmyspot.cat.common.runner.policy.ChildPolicy;
import com.holdmyspot.cat.common.runner.policy.ExtraPermissions;
import com.holdmyspot.cat.common.runner.policy.ParentWrites;
import com.holdmyspot.cat.common.runner.policy.PolicyBoundFile;
import com.holdmyspot.cat.common.runner.policy.RunnerInputFile;
import com.holdmyspot.cat.common.runner.policy.SessionRefusedException;
import com.holdmyspot.cat.common.runner.fakes.test.RequestingNestedSession;
import com.holdmyspot.cat.common.runner.fakes.test.RequestingServedSession;
import com.holdmyspot.cat.common.runner.fakes.test.TestHarnessRunnerScope;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintWriter;
import java.io.StringReader;
import java.io.StringWriter;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.PosixFilePermission;
import java.nio.file.attribute.PosixFilePermissions;
import java.time.Clock;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import java.util.stream.Stream;
import org.testng.SkipException;
import org.testng.annotations.DataProvider;
import org.testng.annotations.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * Starts Claude Code sessions in a harness home of the caller's choice through {@link ClaudeRunner#start}, with a
 * stand-in for the {@code claude} program, and shows that the runner leaves the folder as it was: the login, the
 * settings, the key file's name and a marker that the user keeps there, however the session ends. It also shows that
 * the project that such a launch prepares commits the workspace's files in its baseline commit, apart from those of a
 * stub directory, and what the settings of a session with a stub directory add, in a harness home and in an isolated
 * one. It shows too what a session is denied of the folder of the Codex login service's socket that its runner
 * receives, and that a session that a sandboxed session requests starts only with that session's project files that
 * can make Claude Code run programs.
 */
public final class ClaudeHarnessHomeLaunchTest
{
	/**
	 * The ID that a test records for the Claude Code session of a nested session, which a later start continues.
	 */
	private static final String HARNESS_SESSION = "5d2c8e4a-7b1f-4c3d-9e6a-1f2b3c4d5e6f";

	/**
	 * The text that each file that a test denies reading holds, and that no other file holds.
	 */
	private static final String WITHHELD = "withheld-content";

	/**
	 * Creates the test.
	 */
	public ClaudeHarnessHomeLaunchTest()
	{
	}

	/**
	 * Verifies that a session that ends normally leaves the harness home as it was, apart from the transcript that the
	 * session's Claude Code writes below the folder's {@code projects} directory.
	 *
	 * @throws IOException          if a fixture cannot be created
	 * @throws InterruptedException if the test is interrupted
	 */
	// Requirement: R-I108
	@Test
	public void endingSessionLeavesHome() throws IOException, InterruptedException
	{
		try (Launch launch = new Launch())
		{
			Map<String, String> before = snapshot(launch.home);

			try (LiveNestedSession session = launch.start(launch.fakeClaude()))
			{
				requireThat(session.processIsAlive(), "alive").isTrue();
			}

			requireThat(Files.readString(launch.configurationLog), "configurationDirectory").
				isEqualTo(launch.home + "\n");
			requireThat(snapshot(launch.home), "afterEnd").isEqualTo(before);
		}
	}

	/**
	 * Verifies that a launch that fails after its nested session exists, because the Claude program cannot start,
	 * leaves the harness home as it was and does not delete the key file's name, which is the user's own file there.
	 *
	 * @throws IOException          if a fixture cannot be created
	 * @throws InterruptedException if the test is interrupted
	 */
	// Requirement: R-I108
	@Test
	public void failedLaunchLeavesHome() throws IOException, InterruptedException
	{
		try (Launch launch = new Launch())
		{
			Map<String, String> before = snapshot(launch.home);

			try
			{
				launch.start(launch.root.resolve("no-such-claude").toString());
				throw new AssertionError("The launch started");
			}
			catch (IOException _)
			{
				// The program does not exist
			}

			requireThat(Files.isDirectory(launch.results.resolve("claude")), "nestedSessionCreated").isTrue();
			requireThat(snapshot(launch.home), "afterFailure").isEqualTo(before);
			requireThat(Files.readString(ClaudeAuthentication.keyFile(launch.home)), "keyFile").
				isEqualTo(Launch.KEY_FILE_CONTENT);
		}
	}

	/**
	 * Verifies that a session that is interrupted while its Claude Code runs, and then closed, leaves the harness home
	 * as it was.
	 *
	 * @throws IOException          if a fixture cannot be created
	 * @throws InterruptedException if the test is interrupted
	 */
	// Requirement: R-I108
	@Test
	public void interruptedSessionLeavesHome() throws IOException, InterruptedException
	{
		try (Launch launch = new Launch())
		{
			Map<String, String> before = snapshot(launch.home);

			try (LiveNestedSession session = launch.start(launch.fakeClaude()))
			{
				session.interrupt();
			}

			requireThat(snapshot(launch.home), "afterInterrupt").isEqualTo(before);
		}
	}

	/**
	 * Verifies that a launch is refused, with a {@link SessionRefusedException} that names the folder's settings file
	 * and the setting, before Claude Code starts, when the harness home's {@code settings.json} would widen the
	 * session's sandbox beyond its policy, and that the refusal leaves the folder as it was. A credential in the same
	 * file is the session's login, so it does not refuse the launch.
	 *
	 * @throws IOException          if a fixture cannot be created
	 * @throws InterruptedException if the test is interrupted
	 */
	// Requirement: R-I108
	@Test
	public void refusesWideningSettings() throws IOException, InterruptedException
	{
		try (Launch launch = new Launch())
		{
			Files.writeString(launch.home.resolve("settings.json"), """
				{"env": {"ANTHROPIC_BASE_URL": "https://gateway.example/v1", "ANTHROPIC_API_KEY": "sk-ant-mine"},
				 "sandbox": {"filesystem": {"allowWrite": ["/"]}}}
				""");
			Map<String, String> before = snapshot(launch.home);

			try
			{
				launch.start(launch.fakeClaude());
				throw new AssertionError("The launch was not refused");
			}
			catch (SessionRefusedException e)
			{
				requireThat(e.getMessage(), "message").contains(launch.home.resolve("settings.json").toString()).
					contains("sandbox.filesystem.allowWrite").doesNotContain("credential");
			}

			requireThat(Files.exists(launch.configurationLog), "claudeStarted").isFalse();
			requireThat(snapshot(launch.home), "afterRefusal").isEqualTo(before);
		}
	}

	/**
	 * Verifies that a launch is refused, with a {@link SessionRefusedException} that names the folder, before a nested
	 * session exists, when CAT is installed in the harness home: when its plugin records list CAT, or its settings
	 * hold the rule of CAT's that denies editing the folder of requested sessions.
	 *
	 * @param listedInRecords {@code true} if the home's plugin records list CAT, {@code false} if its settings hold the
	 *                        rule
	 * @throws IOException          if a fixture cannot be created
	 * @throws InterruptedException if the test is interrupted
	 */
	// Requirement: R-I261
	@Test(dataProvider = "catInstallations")
	public void refusesHarnessHomeWithCat(boolean listedInRecords) throws IOException, InterruptedException
	{
		try (Launch launch = new Launch())
		{
			if (listedInRecords)
			{
				Files.writeString(launch.home.resolve("plugins/installed_plugins.json"), """
					{"version": 2, "plugins": {"cat@cat": [{"scope": "user", "installPath": "/nowhere"}]}}""");
			}
			else
			{
				Files.writeString(launch.home.resolve("settings.json"), """
					{"permissions": {"deny": ["Edit(/%s/**)"]}}""".formatted(
					ClaudeConnectionSettings.rulePath(launch.runnerHome.resolve(".cat/nested"))));
			}
			Map<String, String> before = snapshot(launch.home);

			try
			{
				launch.start(launch.fakeClaude());
				throw new AssertionError("The launch was not refused");
			}
			catch (SessionRefusedException e)
			{
				requireThat(e.getMessage(), "message").contains("CAT is installed in " + launch.home);
			}

			requireThat(Files.exists(launch.configurationLog), "claudeStarted").isFalse();
			requireThat(Files.exists(launch.results.resolve("claude")), "nestedSessionCreated").isFalse();
			requireThat(snapshot(launch.home), "afterRefusal").isEqualTo(before);
		}
	}

	/**
	 * Returns how a harness home shows that CAT is installed in it.
	 *
	 * @return {@code true} for its plugin records, {@code false} for its settings
	 */
	@DataProvider
	public static Object[][] catInstallations()
	{
		return new Object[][]
		{
			{true},
			{false}
		};
	}

	/**
	 * Verifies that a launch that continues a nested session whose recorded harness home no longer exists is refused
	 * with the refusal status and a message that names the folder, and that nothing starts.
	 *
	 * @throws IOException if a fixture cannot be created
	 */
	// Requirement: R-I108
	@Test
	public void resumeRefusesMissingHome() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories();
			TestHarnessRunnerScope scope = new TestHarnessRunnerScope())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-claude-resume-home-")).toRealPath();
			Path project = Files.createDirectories(root.resolve("project"));
			Path gone = root.resolve("gone-home");
			String slot = NestedSessionManager.newSlotId(Clock.systemUTC());
			Path recorded = Files.createDirectories(root.resolve("results/claude").resolve(slot));
			JsonMapper json = scope.json();
			Files.writeString(recorded.resolve("launch.json"), json.writeValueAsString(Map.of("schema_version", 1,
				"arguments", List.of("--project", project.toString(), "--harness-home", gone.toString()))));
			Map<String, Object> boundPolicy = new LinkedHashMap<>();
			boundPolicy.put("format_version", 5);
			boundPolicy.put("sandboxed", false);
			boundPolicy.put("write_roots", List.of(root.toString()));
			boundPolicy.put("write_denials", List.of());
			boundPolicy.put("read_denials", List.of());
			boundPolicy.put("parent_read_denials", List.of());
			boundPolicy.put("read_reallowances", List.of());
			boundPolicy.put("parent_read_reallowances", List.of());
			boundPolicy.put("hosts", List.of());
			boundPolicy.put("allow_local_binding", false);
			boundPolicy.put("sandbox_selection", Map.of());
			boundPolicy.put("parent_writes", List.of());
			boundPolicy.put("confining_session_folders", List.of());
			Path bound = Files.writeString(root.resolve("bound.json"), json.writeValueAsString(boundPolicy));
			StringWriter errors = new StringWriter();
			PrintWriter writer = new PrintWriter(errors, true);

			String[] arguments = {"--results", root.resolve("results").toString(), "--model", "sonnet", "--effort",
				"low", PolicyBoundFile.OPTION, bound.toString(), "--slot-id", slot, "--resume-slot",
				"5d2c8e4a-7b1f-4c3d-9e6a-1f2b3c4d5e6f", RunnerInputFile.digestOption(PolicyBoundFile.OPTION),
				Sha256.of(Files.readAllBytes(bound)).hex()};

			int status = HarnessRunnerOptions.refusingInvalidArguments(() -> ClaudeRunnerCli.launch(arguments,
				Map.of("PATH", "", Platform.current().homeVariable(), root.toString()), Yielding.waiting(),
				new StringReader(""), new ByteArrayOutputStream(), writer,
				() -> root.resolve("plugin"), List::of, _ ->
				{
					throw new AssertionError("No session's tool scope is opened");
				}), writer);

			requireThat(status, "status").isEqualTo(HarnessRunnerOptions.REFUSED_LAUNCH_STATUS);
			requireThat(errors.toString(), "errors").
				contains(gone.toString()).contains("existing folder");
			requireThat(Files.exists(gone), "goneCreated").isFalse();
		}
	}

	/**
	 * Verifies that a launch that continues a nested session is refused, with a {@link SessionRefusedException} that
	 * names the recorded harness home, before Claude Code starts, when the commands of a sandboxed session above it may
	 * write that folder in one reading of their policy, and that the nested session continues when they may write it in
	 * no reading.
	 *
	 * @throws IOException if a fixture cannot be created
	 */
	@Test
	public void refusesResumeInWritableHarnessHome() throws IOException
	{
		try (Launch launch = new Launch())
		{
			launch.slot = NestedSessionManager.newSlotId(Clock.systemUTC());
			launch.programs = Files.createDirectories(launch.root.resolve("programs"));
			Files.createSymbolicLink(launch.programs.resolve("claude"), Path.of(launch.fakeClaude()));
			Path sessionDirectory;
			try (LiveNestedSession session = launch.start(launch.fakeClaude()))
			{
				launch.manager.recordHarnessSession(session.nestedSession(), HARNESS_SESSION);
				sessionDirectory = session.nestedSession().directory();
			}
			Files.writeString(sessionDirectory.resolve("launch.json"), """
				{"schema_version": 1, "arguments": ["--project", "%s", "--harness-home", "%s"]}
				""".formatted(launch.project, launch.home));
			ParentWrites elsewhere = new ParentWrites(List.of(launch.project), List.of(), List.of(), Set.of());
			ParentWrites overHome = new ParentWrites(List.of(launch.home), List.of(), List.of(), Set.of());
			JsonNode manifest = launch.jvm.json().readTree(Files.readString(
				NestedSessionManager.manifestFile(sessionDirectory)));
			Launch.endOwner(sessionDirectory);
			Files.delete(launch.configurationLog);

			try
			{
				launch.resume("writable", List.of(elsewhere, overHome), launch.issuePermit(manifest));
				throw new AssertionError("The launch was not refused");
			}
			catch (SessionRefusedException e)
			{
				requireThat(e.getMessage(), "message").
					contains("Deny the session's commands writes to " + launch.home + ",");
			}
			requireThat(Files.exists(launch.configurationLog), "claudeStartedForWritableHome").isFalse();

			launch.resume("unwritable", List.of(elsewhere), launch.issuePermit(manifest));
			requireThat(Files.exists(launch.configurationLog), "claudeStartedForUnwritableHome").isTrue();
		}
	}

	/**
	 * Verifies that a launch for a sandboxed requester is refused before Claude Code starts when the workspace gives the
	 * session a command that the requester's project lacks, and that the same launch starts for no sandboxed requester.
	 *
	 * @throws IOException if a fixture cannot be created
	 */
	@Test
	public void refusesProjectFilesOfRequester() throws IOException
	{
		try (Launch launch = new Launch())
		{
			launch.requesterProject = launch.project;
			Path workspace = launch.root.resolve("workspace");
			Files.writeString(Files.createDirectories(workspace.resolve(".claude/commands")).resolve("deploy.md"),
				"deploy");

			try (LiveNestedSession _ = launch.start(launch.fakeClaude(), workspace))
			{
				throw new AssertionError("The launch was not refused");
			}
			catch (SessionRefusedException e)
			{
				requireThat(e.getMessage(), "message").contains(Path.of(".claude/commands/deploy.md").toString());
			}
			requireThat(Files.exists(launch.configurationLog), "claudeStartedForSandboxedRequester").isFalse();

			launch.requesterProject = null;
			try (LiveNestedSession session = launch.start(launch.fakeClaude(), workspace))
			{
				requireThat(session.processIsAlive(), "alive").isTrue();
			}
		}
	}

	/**
	 * Verifies that a launch for a sandboxed requester is refused before Claude Code starts when a read-only folder of
	 * the session gives it a command that the requester's project lacks.
	 *
	 * @throws IOException if a fixture cannot be created
	 */
	@Test
	public void refusesReadOnlyFolderCommands() throws IOException
	{
		try (Launch launch = new Launch())
		{
			launch.requesterProject = launch.project;
			Path evidence = launch.root.resolve("evidence");
			Files.writeString(Files.createDirectories(evidence.resolve(".claude/commands")).resolve("deploy.md"),
				"deploy");
			launch.readOnlyEvidence = List.of(evidence);

			try (LiveNestedSession _ = launch.start(launch.fakeClaude()))
			{
				throw new AssertionError("The launch was not refused");
			}
			catch (SessionRefusedException e)
			{
				requireThat(e.getMessage(), "message").contains(evidence.resolve(".claude/commands").toString());
			}
			requireThat(Files.exists(launch.configurationLog), "claudeStartedForSandboxedRequester").isFalse();
		}
	}

	/**
	 * Verifies that a sandboxed session that a sandboxed requester asks for starts when its project files are the
	 * requester's and the requester's commands cannot write them or a folder above them: the files that the runner
	 * itself writes around the session's project do not refuse it.
	 *
	 * @throws IOException if a fixture cannot be created
	 */
	@Test
	public void startsWithRequestersProjectFiles() throws IOException
	{
		try (Launch launch = new Launch())
		{
			launch.confine();
			launch.requesterProject = launch.project;
			// The requester's commands write a folder beside its project, so no folder above a compared file
			ParentWrites requesterWrites = new ParentWrites(List.of(launch.root.resolve("work")), List.of(), List.of(),
				Set.of());
			launch.sandboxBound = new ChildPolicy(List.of(launch.root), List.of(), List.of(), List.of(),
				Set.of(Launch.GATEWAY_HOST), false).withParentWrites(List.of(requesterWrites));
			Files.writeString(Files.createDirectories(launch.project.resolve(".claude/commands")).resolve("deploy.md"),
				"deploy");

			try (LiveNestedSession session = launch.start(launch.fakeClaude()))
			{
				requireThat(session.processIsAlive(), "alive").isTrue();
			}
		}
	}

	/**
	 * Verifies that a launch for a sandboxed requester whose writes CAT does not know is refused before Claude Code
	 * starts, although the session's project files are the requester's.
	 *
	 * @throws IOException if a fixture cannot be created
	 */
	@Test
	public void refusesRequesterWithUnknownWrites() throws IOException
	{
		try (Launch launch = new Launch())
		{
			launch.confine();
			launch.requesterProject = launch.project;
			launch.sandboxBound = new ChildPolicy(List.of(launch.root), List.of(), List.of(), List.of(),
				Set.of(Launch.GATEWAY_HOST), false);
			Files.writeString(Files.createDirectories(launch.project.resolve(".claude/commands")).resolve("deploy.md"),
				"deploy");

			try (LiveNestedSession _ = launch.start(launch.fakeClaude()))
			{
				throw new AssertionError("The launch was not refused");
			}
			catch (SessionRefusedException e)
			{
				requireThat(e.getMessage(), "message").contains(Path.of(".claude/commands/deploy.md").toString()).
					contains("CAT cannot read all");
			}
			requireThat(Files.exists(launch.configurationLog), "claudeStartedForSandboxedRequester").isFalse();
		}
	}

	/**
	 * Verifies that a launch for a sandboxed requester that continues a nested session is refused before Claude Code
	 * starts when the session's kept project no longer has the requester's project files, and that it continues when
	 * the project has them again.
	 *
	 * @throws IOException if a fixture cannot be created
	 */
	@Test
	public void refusesResumeWithChangedProjectFiles() throws IOException
	{
		try (Launch launch = new Launch())
		{
			launch.requesterProject = launch.project;
			launch.slot = NestedSessionManager.newSlotId(Clock.systemUTC());
			launch.programs = Files.createDirectories(launch.root.resolve("programs"));
			Files.createSymbolicLink(launch.programs.resolve("claude"), Path.of(launch.fakeClaude()));
			Path sessionDirectory;
			try (LiveNestedSession session = launch.start(launch.fakeClaude()))
			{
				launch.manager.recordHarnessSession(session.nestedSession(), HARNESS_SESSION);
				sessionDirectory = session.nestedSession().directory();
			}
			Files.writeString(sessionDirectory.resolve("launch.json"), """
				{"schema_version": 1, "arguments": ["--project", "%s", "--harness-home", "%s"]}
				""".formatted(launch.project, launch.home));
			ParentWrites elsewhere = new ParentWrites(List.of(launch.project), List.of(), List.of(), Set.of());
			JsonNode manifest = launch.jvm.json().readTree(Files.readString(
				NestedSessionManager.manifestFile(sessionDirectory)));
			Launch.endOwner(sessionDirectory);
			Files.delete(launch.configurationLog);
			Path added = Files.writeString(Files.createDirectories(sessionDirectory.resolve("project/.claude")).
				resolve("settings.local.json"), "{}");

			try
			{
				launch.resume("changed", List.of(elsewhere), launch.issuePermit(manifest));
				throw new AssertionError("The launch was not refused");
			}
			catch (SessionRefusedException e)
			{
				requireThat(e.getMessage(), "message").contains(Path.of(".claude/settings.local.json").toString());
			}
			requireThat(Files.exists(launch.configurationLog), "claudeStartedForChangedFiles").isFalse();

			Files.delete(added);
			Launch.endOwner(sessionDirectory);
			launch.resume("unchanged", List.of(elsewhere), launch.issuePermit(manifest));
			requireThat(Files.exists(launch.configurationLog), "claudeStartedForUnchangedFiles").isTrue();
		}
	}

	/**
	 * Verifies that a launch that continues a nested session is refused, with a {@link SessionRefusedException} that
	 * names the recorded trial plugin, before Claude Code starts, when the commands of a sandboxed session above it may
	 * write that plugin's folder in one reading of their policy, and that the nested session continues when they may
	 * write it in no reading.
	 *
	 * @throws IOException if a fixture cannot be created
	 */
	@Test
	public void refusesResumeWithWritablePlugin() throws IOException
	{
		try (Launch launch = new Launch())
		{
			// A harness home takes no plugin
			launch.isolatedHome = true;
			launch.slot = NestedSessionManager.newSlotId(Clock.systemUTC());
			launch.programs = Files.createDirectories(launch.root.resolve("programs"));
			Files.createSymbolicLink(launch.programs.resolve("claude"), Path.of(launch.fakeClaude()));
			Path plugin = launch.root.resolve("own-plugin");
			Files.writeString(Files.createDirectories(plugin.resolve(".claude-plugin")).resolve("plugin.json"), """
				{"name": "own"}
				""");
			Path sessionDirectory;
			try (LiveNestedSession session = launch.start(launch.fakeClaude()))
			{
				launch.manager.recordHarnessSession(session.nestedSession(), HARNESS_SESSION);
				sessionDirectory = session.nestedSession().directory();
			}
			Files.writeString(sessionDirectory.resolve("launch.json"), """
				{"schema_version": 1, "arguments": ["--project", "%s", "--plugin", "%s"]}
				""".formatted(launch.project, plugin));
			ParentWrites elsewhere = new ParentWrites(List.of(launch.project), List.of(), List.of(), Set.of());
			ParentWrites overPlugin = new ParentWrites(List.of(plugin), List.of(), List.of(), Set.of());
			JsonNode manifest = launch.jvm.json().readTree(Files.readString(
				NestedSessionManager.manifestFile(sessionDirectory)));
			Launch.endOwner(sessionDirectory);
			Files.delete(launch.configurationLog);

			try
			{
				launch.resume("writable", List.of(elsewhere, overPlugin), launch.issuePermit(manifest));
				throw new AssertionError("The launch was not refused");
			}
			catch (SessionRefusedException e)
			{
				requireThat(e.getMessage(), "message").contains("CAT does not run the plugin " + plugin);
			}
			requireThat(Files.exists(launch.configurationLog), "claudeStartedForWritablePlugin").isFalse();

			launch.resume("unwritable", List.of(elsewhere), launch.issuePermit(manifest));
			requireThat(Files.exists(launch.configurationLog), "claudeStartedForUnwritablePlugin").isTrue();
		}
	}

	/**
	 * Verifies that a session started with a workspace holds the workspace's files in its project's baseline commit,
	 * because the runner copies them before it commits, so that a worktree added from that commit, as a child agent's
	 * is, holds them too. A workspace file that the workspace's {@code .gitignore} ignores reaches the project but
	 * stays out of the commit and so out of the worktree.
	 *
	 * @throws IOException          if a fixture cannot be created
	 * @throws InterruptedException if the test is interrupted
	 */
	// Requirement: R-I122
	@Test
	public void baselineCommitHoldsWorkspace() throws IOException, InterruptedException
	{
		try (Launch launch = new Launch())
		{
			Path workspace = launch.root.resolve("workspace");
			Path queues = Files.createDirectories(workspace.resolve("queues"));
			Files.writeString(queues.resolve("alpha.md"), "alpha queue\n");
			Files.writeString(workspace.resolve(".gitignore"), "scratch.log\n");
			Files.writeString(workspace.resolve("scratch.log"), "ignored\n");

			try (LiveNestedSession session = launch.start(launch.fakeClaude(), workspace))
			{
				Path project = session.nestedSession().directory().resolve("project");
				requireThat(GitWorkTrees.committedFiles(project), "committedFiles").
					isEqualTo(List.of(".gitignore", "README.md", "queues/alpha.md"));
				requireThat(Files.readString(project.resolve("scratch.log")), "ignoredInProject").
					isEqualTo("ignored\n");
				Path child = GitWorkTrees.addLinkedWorkTree(project, launch.root.resolve("child"));
				requireThat(Files.readString(child.resolve("queues/alpha.md")), "childCopy").isEqualTo("alpha queue\n");
				requireThat(Files.exists(child.resolve("scratch.log")), "ignoredInChild").isFalse();
			}
		}
	}

	/**
	 * Verifies that a session with a stub directory has a baseline commit without that directory's files, which Git
	 * does not list as untracked, and so a worktree added from the commit, as a child agent's is, lacks them. The files
	 * stay in the project, whose directory is first on the session's command search path, and in the copy that the
	 * session's file changes are compared with. A runner that continues the session leaves all of that as it was.
	 *
	 * @throws IOException if a fixture cannot be created
	 * @throws InterruptedException if the test is interrupted
	 */
	@Test
	public void baselineCommitLeavesStubDirectoryOut() throws IOException, InterruptedException
	{
		try (Launch launch = new Launch())
		{
			Path workspace = launch.root.resolve("workspace");
			Files.writeString(Files.createDirectories(workspace.resolve("tools")).resolve("make"), "#!/bin/sh\n");
			Files.writeString(workspace.resolve("notes.md"), "notes\n");
			launch.stubDirectory = "tools";
			String slot = NestedSessionManager.newSlotId(Clock.systemUTC());
			launch.slot = slot;

			Path project;
			try (LiveNestedSession session = launch.start(launch.fakeClaude(), workspace))
			{
				launch.manager.recordHarnessSession(session.nestedSession(), HARNESS_SESSION);
				project = session.nestedSession().directory().resolve("project");
				requireThat(GitWorkTrees.committedFiles(project), "committedFiles").
					isEqualTo(List.of("README.md", "notes.md"));
				requireThat(GitWorkTrees.status(project), "status").isEmpty();
				Path child = GitWorkTrees.addLinkedWorkTree(project, launch.root.resolve("child"));
				requireThat(Files.exists(child.resolve("tools")), "stubsInChild").isFalse();
				requireThat(Files.exists(project.resolveSibling("initial-project").resolve("tools/make")),
					"stubsInInitialProject").isTrue();
			}
			requireThat(Files.readString(launch.pathLog), "path").startsWith(project.resolve("tools") + ":");

			Files.delete(launch.pathLog);
			Launch.endOwner(project.getParent());
			launch.resumedSession = HARNESS_SESSION;
			try (LiveNestedSession session = launch.start(launch.fakeClaude(), workspace))
			{
				requireThat(session.nestedSession().directory().resolve("project"), "resumedProject").isEqualTo(project);
				requireThat(GitWorkTrees.status(project), "resumedStatus").
					isEmpty();
			}
			requireThat(Files.readString(launch.pathLog), "resumedPath").startsWith(project.resolve("tools") + ":");
		}
	}

	/**
	 * Verifies that a session whose stub directory holds stubs of {@code claude} and of another program starts the real
	 * {@code claude} that the caller's command search path finds, and not the stub, and that the session's settings
	 * deny reading, and so running, the real program of each stub. A session without a stub directory denies neither.
	 *
	 * @throws IOException          if a fixture cannot be created
	 * @throws InterruptedException if the test is interrupted
	 */
	@Test
	public void deniesRealProgramsOfStubs() throws IOException, InterruptedException
	{
		try (Launch launch = new Launch())
		{
			Path workspace = launch.root.resolve("workspace");
			Path stubs = Files.createDirectories(workspace.resolve("tools"));
			for (String name : List.of("claude", "cat-fixture-tool"))
			{
				Path stub = Files.writeString(stubs.resolve(name), "#!/bin/sh\nexit 9\n");
				Files.setPosixFilePermissions(stub, PosixFilePermissions.fromString("rwxr-xr-x"));
			}
			launch.programs = Files.createDirectories(launch.root.resolve("programs"));
			Path claude = Files.move(Path.of(launch.fakeClaude()), launch.programs.resolve("claude"));
			Path tool = Files.writeString(launch.programs.resolve("cat-fixture-tool"), "real");

			String withoutStubs;
			try (LiveNestedSession session = launch.start("claude", workspace))
			{
				withoutStubs = launch.settings(session);
			}
			requireThat(withoutStubs, "withoutStubs").doesNotContain(claude.toString()).
				doesNotContain(tool.toString());

			Files.delete(launch.pathLog);
			launch.stubDirectory = "tools";
			String withStubs;
			try (LiveNestedSession session = launch.start("claude", workspace))
			{
				withStubs = launch.settings(session);
			}
			requireThat(Files.exists(launch.pathLog), "realClaudeStarted").isTrue();
			requireThat(withStubs, "withStubs").contains("Read(/" + claude + ")").contains("Read(/" + tool + ")");
		}
	}

	/**
	 * Verifies that a resumed session takes its stubs from its workspace and not from its project's copy of them: it
	 * denies the real program of a stub although the session added, to its copy, the line that keeps a real program
	 * runnable.
	 *
	 * @throws IOException if a fixture cannot be created
	 */
	@Test
	public void resumeKeepsStubDenial() throws IOException
	{
		try (Launch launch = new Launch())
		{
			Path workspace = launch.root.resolve("workspace");
			Path tool = launch.addStubbedTool(workspace);
			launch.slot = NestedSessionManager.newSlotId(Clock.systemUTC());

			Path sessionDirectory;
			try (LiveNestedSession session = launch.start(launch.fakeClaude(), workspace))
			{
				launch.manager.recordHarnessSession(session.nestedSession(), HARNESS_SESSION);
				sessionDirectory = session.nestedSession().directory();
			}
			Files.writeString(sessionDirectory.resolve("project/tools/cat-fixture-tool"),
				"# " + StubbedPrograms.ALLOW_REAL_PROGRAM_MARKER + "\n");
			// Settings that the first start left would show the denial whatever the resumed start decides
			Files.delete(Launch.settingsFile(sessionDirectory));
			Launch.endOwner(sessionDirectory);
			launch.resumedSession = HARNESS_SESSION;

			try (LiveNestedSession session = launch.start(launch.fakeClaude(), workspace))
			{
				requireThat(launch.settings(session), "resumedSettings").contains("Read(/" + tool + ")");
			}
		}
	}

	/**
	 * Verifies that a launch whose stub stands in for a link to a program that another command name also runs is refused
	 * before Claude Code starts.
	 *
	 * @throws IOException if a fixture cannot be created
	 */
	@Test
	public void refusesSharedStubBeforeStart() throws IOException
	{
		try (Launch launch = new Launch())
		{
			Path workspace = launch.root.resolve("workspace");
			Path tool = launch.addStubbedTool(workspace);
			// The stubbed name is a link to a program that a second command name links to
			Path shared = Files.move(tool, tool.resolveSibling("cat-fixture-shared"));
			Files.createSymbolicLink(tool, shared);
			Files.createSymbolicLink(tool.resolveSibling("cat-fixture-other"), shared);

			try
			{
				launch.start(launch.fakeClaude(), workspace);
				throw new AssertionError("The launch was not refused");
			}
			catch (IOException e)
			{
				requireThat(e.getMessage(), "message").contains("cat-fixture-other");
			}

			// A runner that starts Claude Code and then refuses could stop the stand-in before it writes its log. The
			// runner reports a session's policy before it starts Claude Code, whatever the timing
			requireThat(launch.policyReported, "policyReported").isFalse();
			requireThat(Files.exists(launch.pathLog), "claudeStarted").isFalse();
		}
	}

	/**
	 * Verifies that the settings of a session with a stub directory in a harness home hold the {@code SessionStart} hook
	 * that removes the shell functions of the stubbed names, that the harness home stays as it was, and that the
	 * settings of a session without a stub directory hold no hook.
	 *
	 * @throws IOException          if a fixture cannot be created
	 * @throws InterruptedException if the test is interrupted
	 */
	@Test
	public void harnessHomeGetsStubHook() throws IOException, InterruptedException
	{
		requireStubHook(false);
	}

	/**
	 * Verifies that the settings of a session with a stub directory in an isolated home hold the {@code SessionStart}
	 * hook that removes the shell functions of the stubbed names, and that the settings of a session without a stub
	 * directory hold no hook.
	 *
	 * @throws IOException          if a fixture cannot be created
	 * @throws InterruptedException if the test is interrupted
	 */
	@Test
	public void isolatedHomeGetsStubHook() throws IOException, InterruptedException
	{
		requireStubHook(true);
	}

	/**
	 * Verifies that a session whose runner receives the login service's socket, key and folder is denied reading and
	 * writing that folder, by its sandbox and by its file tools.
	 *
	 * @throws IOException if a fixture cannot be created
	 */
	@Test
	public void deniesSessionLoginFolder() throws IOException
	{
		try (Launch launch = new Launch())
		{
			launch.confine();
			Path folder = Files.createDirectory(launch.root.resolve("login-1"));
			launch.runnerVariables = Map.of(CodexLoginService.SOCKET_VARIABLE, folder.resolve("s").toString(),
				CodexLoginService.KEY_VARIABLE, "key", CodexLoginService.FOLDER_VARIABLE, folder.toString());

			String settings;
			try (LiveNestedSession session = launch.start(launch.fakeClaude()))
			{
				settings = launch.settings(session);
			}

			requireFolderDenied(launch.jvm.json().readTree(settings), folder);
		}
	}

	/**
	 * Verifies that a session whose runner receives the login service's folder and no socket, because the launch gets no
	 * login service, is denied reading and writing that folder, where the service listens for other sessions.
	 *
	 * @throws IOException if a fixture cannot be created
	 */
	@Test
	public void deniesLoginFolderWithoutSocket() throws IOException
	{
		try (Launch launch = new Launch())
		{
			launch.confine();
			Path folder = Files.createDirectory(launch.root.resolve("login-1"));
			Map<String, String> variables = new HashMap<>(CodexLoginService.unavailableVariables("No login service."));
			variables.put(CodexLoginService.FOLDER_VARIABLE, folder.toString());
			launch.runnerVariables = variables;

			String settings;
			try (LiveNestedSession session = launch.start(launch.fakeClaude()))
			{
				settings = launch.settings(session);
			}

			requireFolderDenied(launch.jvm.json().readTree(settings), folder);
		}
	}

	/**
	 * Verifies that a resumed session is denied reading and writing the login service's folder that the resuming runner
	 * receives, which differs from that of the first launch when another request server serves the resume.
	 *
	 * @throws IOException if a fixture cannot be created
	 */
	@Test
	public void resumeDeniesLoginFolder() throws IOException
	{
		try (Launch launch = new Launch())
		{
			launch.confine();
			launch.slot = NestedSessionManager.newSlotId(Clock.systemUTC());
			Path firstFolder = Files.createDirectory(launch.root.resolve("login-1"));
			launch.runnerVariables = Map.of(CodexLoginService.FOLDER_VARIABLE, firstFolder.toString());
			Path sessionDirectory;
			try (LiveNestedSession session = launch.start(launch.fakeClaude()))
			{
				launch.manager.recordHarnessSession(session.nestedSession(), HARNESS_SESSION);
				sessionDirectory = session.nestedSession().directory();
			}
			Launch.endOwner(sessionDirectory);
			launch.resumedSession = HARNESS_SESSION;
			Path resumeFolder = Files.createDirectory(launch.root.resolve("login-2"));
			launch.runnerVariables = Map.of(CodexLoginService.FOLDER_VARIABLE, resumeFolder.toString());

			String settings;
			try (LiveNestedSession session = launch.start(launch.fakeClaude()))
			{
				settings = launch.settings(session);
			}

			requireFolderDenied(launch.jvm.json().readTree(settings), resumeFolder);
		}
	}

	/**
	 * Verifies that a login folder that does not exist, as that of a request server that ended, adds no denial, because
	 * Claude Code's sandbox creates an empty file at a missing denied path.
	 *
	 * @throws IOException if a fixture cannot be created
	 */
	@Test
	public void addsNoDenialForMissingLoginFolder() throws IOException
	{
		try (Launch launch = new Launch())
		{
			launch.confine();
			Path folder = launch.root.resolve("login-gone");
			launch.runnerVariables = Map.of(CodexLoginService.FOLDER_VARIABLE, folder.toString());

			String settings;
			try (LiveNestedSession session = launch.start(launch.fakeClaude()))
			{
				settings = launch.settings(session);
			}

			requireFolderNotDenied(launch.jvm.json().readTree(settings), folder);
		}
	}

	/**
	 * Requires that the settings of a session without a stub directory hold no hook, that those of a session with stubs
	 * of two programs hold the hook that removes their shell functions, and that neither session changes the harness
	 * home.
	 *
	 * @param isolatedHome {@code true} to give the sessions an isolated home instead of the harness home
	 * @throws IOException          if a fixture cannot be created
	 * @throws InterruptedException if the test is interrupted
	 */
	private static void requireStubHook(boolean isolatedHome) throws IOException, InterruptedException
	{
		JsonMapper json = JsonMapper.builder().build();
		JsonNode expected = json.readTree("""
			{"SessionStart": [{"hooks": [{"type": "command", "command": "if [ -n \\"$CLAUDE_ENV_FILE\\" ]; then \
			printf '%s\\\\n' 'unset -f -- cat-fixture-other cat-fixture-tool 2>/dev/null || true' \
			>> \\"$CLAUDE_ENV_FILE\\"; fi"}]}]}
			""");
		try (Launch launch = new Launch())
		{
			launch.isolatedHome = isolatedHome;
			Map<String, String> before = snapshot(launch.home);
			Path workspace = launch.root.resolve("workspace");
			launch.addStubbedTool(workspace);
			Files.writeString(workspace.resolve("tools/cat-fixture-other"), "#!/bin/sh\nexit 9\n");

			launch.stubDirectory = null;
			try (LiveNestedSession session = launch.start(launch.fakeClaude(), workspace))
			{
				requireThat(json.readTree(launch.settings(session)).has("hooks"), "hooksWithoutStubs").isFalse();
			}

			launch.stubDirectory = "tools";
			try (LiveNestedSession session = launch.start(launch.fakeClaude(), workspace))
			{
				requireThat(json.readTree(launch.settings(session)).path("hooks"), "hooks").isEqualTo(expected);
			}
			requireThat(snapshot(launch.home), "harnessHome").isEqualTo(before);
		}
	}

	/**
	 * Verifies that a key file of the project or workspace that the {@code apiKeyHelper} command names only by an
	 * absolute or a {@code ~/} path is neither in the project of a sandboxed session, nor in any commit of it, nor in
	 * the copy that the session's file changes are compared with. The helper reads the file where the path leads. The
	 * same holds for the login files of a source home that lies in the project.
	 *
	 * @throws IOException          if a fixture cannot be created
	 * @throws InterruptedException if the test is interrupted
	 */
	@Test
	public void deniesCopiesOfKeyFiles() throws IOException, InterruptedException
	{
		try (Launch launch = new Launch();
			TestHarnessRunnerScope scope = new TestHarnessRunnerScope())
		{
			launch.confine();
			Path workspace = launch.root.resolve("workspace");
			useKeyFiles(launch, scope, workspace, "");

			try (LiveNestedSession session = launch.start(launch.fakeClaude(), workspace))
			{
				Path project = session.nestedSession().directory().resolve("project");
				for (String key : List.of("keys/absolute.key", "agent-home/keys/home.key", "keys/workspace.key",
					"agent-home/.claude/.credentials.json", "agent-home/.claude/settings.json",
					"agent-home/.cat/claude/.credentials.json"))
				{
					requireNoCopy(project, key);
				}
				// A file of the project that the helper does not name stays
				requireThat(Files.readString(project.resolve("keys/relative.key")), "unnamedFile").
					isEqualTo(SourceHomes.SECRET);
			}
		}
	}

	/**
	 * Verifies that a key file of the project that the {@code apiKeyHelper} command names by a relative path stays in
	 * the project of a session whose commands are unconfined, where the helper runs, while the file tools cannot read
	 * the copy and no commit holds it, also when the command names the file by an absolute path too. A sandboxed session
	 * with such a helper does not start. The keys that the command names only by an absolute or a {@code ~/} path are
	 * not in the project.
	 *
	 * @throws IOException          if a fixture cannot be created
	 * @throws InterruptedException if the test is interrupted
	 */
	@Test
	public void deniesCopyOfRelativeKeyFile() throws IOException, InterruptedException
	{
		try (Launch launch = new Launch();
			TestHarnessRunnerScope scope = new TestHarnessRunnerScope())
		{
			Path workspace = launch.root.resolve("workspace");
			useKeyFiles(launch, scope, workspace, "keys/relative.key keys/absolute.key");

			try (LiveNestedSession session = launch.start(launch.fakeClaude(), workspace))
			{
				Path project = session.nestedSession().directory().resolve("project");
				JsonNode settings = scope.json().readTree(launch.settings(session));
				requireHiddenCopy(project, "keys/relative.key", settings);
				requireHiddenCopy(project, "keys/absolute.key", settings);
				requireNoCopy(project, "agent-home/keys/home.key");
				requireNoCopy(project, "keys/workspace.key");
			}
		}
	}

	/**
	 * Verifies that a link in a sandboxed session's project to a file that the launch's caller denies reading, or to a
	 * file in a folder that the caller denies reading, gives the session no permission for that file, at its start and
	 * after it is continued, while a link to a folder that nothing denies gives the session permission to read it.
	 *
	 * @throws IOException          if a fixture cannot be created or a launch fails
	 * @throws InterruptedException if the test is interrupted
	 */
	@Test
	public void linkToDeniedFileIsNotGranted() throws IOException, InterruptedException
	{
		// Requirement: R-I261
		try (Launch launch = new Launch();
			TestHarnessRunnerScope scope = new TestHarnessRunnerScope())
		{
			launch.confine();
			launch.sandboxBound = launch.boundDenying(List.of());
			launch.slot = NestedSessionManager.newSlotId(Clock.systemUTC());
			// Inside the folder that the caller may write, so that a link could give both reading and writing
			Path denied = SourceHomes.secret(launch.root.resolve("host/secret.txt"));
			Path deniedFolder = Files.createDirectories(launch.root.resolve("host-project"));
			Path copy = Files.writeString(deniedFolder.resolve("copy.txt"), "copy");
			Path shared = Files.createDirectories(launch.root.resolve("shared"));
			Files.createSymbolicLink(launch.project.resolve("secret"), denied);
			Files.createSymbolicLink(launch.project.resolve("copy"), copy);
			Files.createSymbolicLink(launch.project.resolve("shared"), shared);
			launch.deniedReads = List.of(denied, deniedFolder);

			Path sessionDirectory;
			try (LiveNestedSession session = launch.start(launch.fakeClaude()))
			{
				sessionDirectory = session.nestedSession().directory();
				JsonNode settings = scope.json().readTree(launch.settings(session));
				requireAccess(settings, "start", List.of(shared), List.of(denied, copy));
				requireGranted(settings, "start", shared);
				launch.manager.recordHarnessSession(session.nestedSession(), HARNESS_SESSION);
			}
			Launch.endOwner(sessionDirectory);
			launch.resumedSession = HARNESS_SESSION;

			try (LiveNestedSession session = launch.start(launch.fakeClaude()))
			{
				JsonNode settings = scope.json().readTree(launch.settings(session));
				requireAccess(settings, "resume", List.of(shared), List.of(denied, copy));
				requireGranted(settings, "resume", shared);
			}
		}
	}

	/**
	 * Returns each way in which a folder can be denied to a launch.
	 *
	 * @return {@code true} for the sandbox of the session that asks for the launch, {@code false} for the launch's
	 *   {@code --deny-read}
	 */
	@DataProvider
	public static Object[][] denialSources()
	{
		return new Object[][]
		{
			{false},
			{true}
		};
	}

	/**
	 * Verifies that a folder that the launch denies reading covers what lies inside it: neither evidence there nor the
	 * target of a project link there is readable or writable, while evidence and a link target outside it stay
	 * readable, at the session's start and after it is continued.
	 *
	 * @param byPolicy {@code true} if the asking session's sandbox denies the folder, {@code false} if the launch's
	 *                 {@code --deny-read} names it
	 * @throws IOException          if a fixture cannot be created or a launch fails
	 * @throws InterruptedException if the test is interrupted
	 */
	@Test(dataProvider = "denialSources")
	public void deniedFolderCoversWhatLiesInside(boolean byPolicy) throws IOException, InterruptedException
	{
		try (Launch launch = new Launch();
			TestHarnessRunnerScope scope = new TestHarnessRunnerScope())
		{
			launch.confine();
			launch.slot = NestedSessionManager.newSlotId(Clock.systemUTC());
			Path deniedFolder = Files.createDirectories(launch.root.resolve("host-project"));
			Path evidence = Files.writeString(deniedFolder.resolve("evidence.md"), "evidence");
			Path copy = Files.writeString(deniedFolder.resolve("copy.txt"), "copy");
			Path openEvidence = Files.writeString(launch.root.resolve("open-evidence.md"), "evidence");
			Path shared = Files.createDirectories(launch.root.resolve("shared"));
			Files.createSymbolicLink(launch.project.resolve("copy"), copy);
			Files.createSymbolicLink(launch.project.resolve("shared"), shared);
			launch.readOnlyEvidence = List.of(evidence, openEvidence);
			launch.sandboxBound = launch.boundDenying(List.of());
			if (byPolicy)
				launch.sandboxBound = launch.boundDenying(List.of(deniedFolder));
			else
				launch.deniedReads = List.of(deniedFolder);

			Path sessionDirectory;
			try (LiveNestedSession session = launch.start(launch.fakeClaude()))
			{
				sessionDirectory = session.nestedSession().directory();
				JsonNode settings = scope.json().readTree(launch.settings(session));
				requireAccess(settings, "start", List.of(openEvidence, shared), List.of(evidence, copy));
				launch.manager.recordHarnessSession(session.nestedSession(), HARNESS_SESSION);
			}
			Launch.endOwner(sessionDirectory);
			launch.resumedSession = HARNESS_SESSION;

			try (LiveNestedSession session = launch.start(launch.fakeClaude()))
			{
				JsonNode settings = scope.json().readTree(launch.settings(session));
				requireAccess(settings, "resume", List.of(openEvidence, shared), List.of(evidence, copy));
			}
		}
	}

	/**
	 * Verifies that a shared dependency cache inside a folder that the launch denies reading takes no entry that lets
	 * the session write it, and so read it.
	 *
	 * @param byPolicy {@code true} if the asking session's sandbox denies the folder, {@code false} if the launch's
	 *                 {@code --deny-read} names it
	 * @throws IOException          if a fixture cannot be created or a launch fails
	 * @throws InterruptedException if the test is interrupted
	 */
	@Test(dataProvider = "denialSources")
	public void deniedFolderKeepsDependencyCachesClosed(boolean byPolicy) throws IOException, InterruptedException
	{
		try (Launch launch = new Launch();
			TestHarnessRunnerScope scope = new TestHarnessRunnerScope())
		{
			launch.confine();
			Path home = Files.createDirectories(launch.runnerHome);
			launch.sandboxBound = launch.boundDenying(List.of());
			if (byPolicy)
				launch.sandboxBound = launch.boundDenying(List.of(home));
			else
				launch.deniedReads = List.of(home);

			try (LiveNestedSession session = launch.start(launch.fakeClaude()))
			{
				JsonNode settings = scope.json().readTree(launch.settings(session));
				requireAccess(settings, "start", List.of(), List.of(home.resolve(".m2"), home.resolve(".npm")));
			}
		}
	}

	/**
	 * Verifies that a launch whose extra permissions let the session write inside a folder that the launch denies
	 * reading is refused with a message that names the write, the folder and what to change.
	 *
	 * @param byPolicy {@code true} if the asking session's sandbox denies the folder, {@code false} if the launch's
	 *                 {@code --deny-read} names it
	 * @throws IOException if a fixture cannot be created, or a launch fails without being refused
	 */
	@Test(dataProvider = "denialSources")
	public void refusesWriteInsideDeniedFolder(boolean byPolicy) throws IOException
	{
		try (Launch launch = new Launch())
		{
			launch.confine();
			Path deniedFolder = Files.createDirectories(launch.root.resolve("host"));
			Path written = Files.createDirectories(deniedFolder.resolve("output"));
			launch.extraPermissions = new ExtraPermissions(List.of(written), Set.of());
			launch.sandboxBound = launch.boundDenying(List.of());
			String source = "--deny-read";
			if (byPolicy)
			{
				launch.sandboxBound = launch.boundDenying(List.of(deniedFolder));
				source = "sandbox";
			}
			else
				launch.deniedReads = List.of(deniedFolder);

			SessionRefusedException refusal = expectThrows(SessionRefusedException.class,
				() -> launch.start(launch.fakeClaude()));

			requireThat(refusal.getMessage(), "message").contains(written.toString()).
				contains(deniedFolder.toString()).contains("--extra-permissions").contains(source);
		}
	}

	/**
	 * Returns each way a session request can name, with {@code --cat-deny-read}, a path of a folder that its launch is
	 * denied: a subfolder, the folder itself, or a symbolic link to it, with the folder denied by the launch's
	 * {@code --deny-read} or by the asking session's sandbox.
	 *
	 * @return for each case, what the path is and whether the asking session's sandbox denies the folder
	 */
	@DataProvider
	public static Object[][] requestDenials()
	{
		return new Object[][]
		{
			{"subfolder", false},
			{"subfolder", true},
			{"folder", false},
			{"folder", true},
			{"link", false},
			{"link", true}
		};
	}

	/**
	 * Verifies that a {@code --cat-deny-read} path inside or leading to a denied folder opens nothing: a write inside
	 * it is refused, and neither evidence there nor the target of a project link there is readable.
	 *
	 * @param kind     what the {@code --cat-deny-read} path is: {@code subfolder}, {@code folder} or {@code link}
	 * @param byPolicy {@code true} if the asking session's sandbox denies the folder, {@code false} if the launch's
	 *                 {@code --deny-read} names it
	 * @throws IOException          if a fixture cannot be created or a launch fails
	 * @throws InterruptedException if the test is interrupted
	 */
	@Test(dataProvider = "requestDenials")
	public void requestDenialOpensNothing(String kind, boolean byPolicy) throws IOException, InterruptedException
	{
		try (Launch launch = new Launch();
			TestHarnessRunnerScope scope = new TestHarnessRunnerScope())
		{
			launch.confine();
			Path deniedFolder = Files.createDirectories(launch.root.resolve("host")).toRealPath();
			Path named = switch (kind)
			{
				case "subfolder" -> Files.createDirectories(deniedFolder.resolve("part"));
				case "link" -> Files.createSymbolicLink(launch.root.resolve("alias"), deniedFolder);
				default -> deniedFolder;
			};
			Path inside = named.toRealPath();
			Path written = Files.createDirectories(inside.resolve("output"));
			Path evidence = Files.writeString(inside.resolve("evidence.md"), "evidence");
			Path copy = Files.writeString(inside.resolve("copy.txt"), "copy");
			Files.createSymbolicLink(launch.project.resolve("copy"), copy);
			Path openEvidence = Files.writeString(launch.root.resolve("open-evidence.md"), "evidence");
			launch.sandboxBound = launch.boundDenying(List.of());
			if (byPolicy)
				launch.sandboxBound = launch.boundDenying(List.of(deniedFolder));
			else
				launch.deniedReads = List.of(deniedFolder);
			launch.catDeniedReads = List.of(named);
			launch.extraPermissions = new ExtraPermissions(List.of(written), Set.of());

			SessionRefusedException refusal = expectThrows(SessionRefusedException.class,
				() -> launch.start(launch.fakeClaude()));

			requireThat(refusal.getMessage(), "message").contains(written.toString()).contains("--extra-permissions");
			launch.extraPermissions = ExtraPermissions.NONE;
			launch.readOnlyEvidence = List.of(evidence, openEvidence);
			try (LiveNestedSession session = launch.start(launch.fakeClaude()))
			{
				JsonNode settings = scope.json().readTree(launch.settings(session));
				requireAccess(settings, "start", List.of(openEvidence), List.of(evidence, copy));
			}
		}
	}

	/**
	 * Returns what a path that a requested launch names with {@code --cat-deny-read} is to a denied folder, and what the
	 * requesting session asks.
	 *
	 * @return a subfolder of the folder, the folder itself and a symbolic link to it, each asked of the broker of a
	 *         nested session and of the request server
	 */
	@DataProvider
	public static Object[][] requestDenialKinds()
	{
		return new Object[][]
		{
			{"subfolder", false},
			{"subfolder", true},
			{"folder", false},
			{"folder", true},
			{"link", false},
			{"link", true}
		};
	}

	/**
	 * Verifies that a prompt optimizer's session that a sandboxed session requests is refused a write inside the folder
	 * that its {@code --deny-read} names, also when its launch names the folder, a subfolder of it or a symbolic link to
	 * it with {@code --cat-deny-read}.
	 *
	 * @param kind     what the {@code --cat-deny-read} path is: {@code subfolder}, {@code folder} or {@code link}
	 * @param byServer {@code true} if the session asks the request server, {@code false} if it asks the broker of its
	 *                 nested session
	 * @throws IOException if a fixture cannot be created, or the request fails
	 */
	@Test(dataProvider = "requestDenialKinds", timeOut = 60_000)
	public void requestedDenialOpensNothing(String kind, boolean byServer) throws IOException
	{
		try (Launch launch = new Launch())
		{
			launch.confine();
			Path deniedFolder = Files.createDirectories(launch.root.resolve("held-out")).toRealPath();
			Path named = switch (kind)
			{
				case "subfolder" -> Files.createDirectories(deniedFolder.resolve("part"));
				case "link" -> Files.createSymbolicLink(launch.root.resolve("alias"), deniedFolder);
				default -> deniedFolder;
			};
			Path written = Files.createDirectories(named.toRealPath().resolve("output"));
			Path permissions = launch.root.resolve("extra-permissions.json");
			new ExtraPermissions(List.of(written), Set.of()).write(launch.jvm.json(), permissions);
			Path sourceHome = SourceHomes.create(launch.root, "helper-home");
			SourceHomes.settings(sourceHome, """
				{"apiKeyHelper": "cat %s"}
				""".formatted(SourceHomes.secret(launch.root.resolve("keys/helper.key"))));
			List<String> requested = launch.requestedLaunch(byServer, List.of(deniedFolder),
				Files.createDirectories(launch.root.resolve("requested-project")),
				Files.createDirectories(launch.root.resolve("requested-workspace")),
				List.of("--deny-read", deniedFolder.toString(), RunnerArguments.CAT_DENY_READ_OPTION, named.toString(),
					ExtraPermissions.OPTION, permissions.toString(), RunnerArguments.OPTIMIZER_SESSION_OPTION));

			SessionRefusedException refusal = expectThrows(SessionRefusedException.class,
				() -> launch.serveRequested(requested, sourceHome));

			requireThat(refusal.getMessage(), "message").contains(written.toString()).contains("--extra-permissions");
		}
	}

	/**
	 * Verifies that a session that a sandboxed session requests reads neither the evidence nor the target of a project
	 * link that lie in a folder that its {@code --deny-read} names, also when its launch names the folder, a subfolder of
	 * it or a symbolic link to it with {@code --cat-deny-read}.
	 *
	 * @param kind     what the {@code --cat-deny-read} path is: {@code subfolder}, {@code folder} or {@code link}
	 * @param byServer {@code true} if the session asks the request server, {@code false} if it asks the broker of its
	 *                 nested session
	 * @throws IOException          if a fixture cannot be created, or the request or the launch fails
	 * @throws InterruptedException if the test is interrupted
	 */
	@Test(dataProvider = "requestDenialKinds", timeOut = 60_000)
	public void requestedDenialCoversWhatLiesInside(String kind, boolean byServer)
		throws IOException, InterruptedException
	{
		try (Launch launch = new Launch();
			TestHarnessRunnerScope scope = new TestHarnessRunnerScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			launch.confine();
			// Outside what the requesting session's commands write, as a project's link may only lead to such a place
			Path outside = cleanup.add(Files.createTempDirectory(launch.jvm.temporaryDirectory(), "cat-outside-")).
				toRealPath();
			Path deniedFolder = Files.createDirectories(outside.resolve("held-out"));
			Path named = switch (kind)
			{
				case "subfolder" -> Files.createDirectories(deniedFolder.resolve("part"));
				case "link" -> Files.createSymbolicLink(outside.resolve("alias"), deniedFolder);
				default -> deniedFolder;
			};
			Path inside = named.toRealPath();
			Path evidence = Files.writeString(inside.resolve("evidence.md"), "evidence");
			Path target = Files.writeString(inside.resolve("target.txt"), "target");
			Path requestedProject = Files.createDirectories(launch.root.resolve("requested-project"));
			Files.createSymbolicLink(requestedProject.resolve("link"), target);
			Path openEvidence = Files.writeString(launch.root.resolve("open-evidence.md"), "evidence");
			Path sourceHome = SourceHomes.create(launch.root, "helper-home");
			SourceHomes.settings(sourceHome, """
				{"apiKeyHelper": "cat %s"}
				""".formatted(SourceHomes.secret(launch.root.resolve("keys/helper.key"))));
			List<String> requested = launch.requestedLaunch(byServer, List.of(), requestedProject,
				Files.createDirectories(launch.root.resolve("requested-workspace")),
				List.of("--deny-read", deniedFolder.toString(), RunnerArguments.CAT_DENY_READ_OPTION, named.toString(),
					"--read-only-evidence", openEvidence.toString(), "--read-only-evidence", evidence.toString(),
					RunnerArguments.OPTIMIZER_SESSION_OPTION));

			// The requesting session's commands write only its own folder, so the link leads where they cannot write
			launch.requesterWrites = List.of(new ParentWrites(List.of(launch.root.resolve("requester")), List.of(),
				List.of(), Set.of()));

			launch.serveRequested(requested, sourceHome);

			JsonNode settings = scope.json().readTree(Files.readString(launch.settingsCopy));
			Path openCopy = Path.of(requested.get(requested.indexOf("--read-only-evidence") + 1));
			requireAccess(settings, "start", List.of(openCopy), List.of(evidence, target));
		}
	}

	/**
	 * Returns what a sandboxed session asks for another session.
	 *
	 * @return {@code false} for the broker of its nested session and {@code true} for the request server
	 */
	@DataProvider
	public static Object[][] requestedBy()
	{
		return new Object[][]{{false}, {true}};
	}

	/**
	 * Verifies that a prompt optimizer's session that a sandboxed session requests reads its evidence, the request's
	 * copy, although its launch names with {@code --cat-deny-read} a folder that holds the copy.
	 *
	 * @param byServer {@code true} if the session asks the request server, {@code false} if it asks the broker of its
	 *                 nested session
	 * @throws IOException          if a fixture cannot be created, or the request or the launch fails
	 * @throws InterruptedException if the test is interrupted
	 */
	@Test(dataProvider = "requestedBy", timeOut = 60_000)
	public void requestedOptimizerReadsItsEvidence(boolean byServer) throws IOException, InterruptedException
	{
		try (Launch launch = new Launch();
			TestHarnessRunnerScope scope = new TestHarnessRunnerScope())
		{
			launch.confine();
			Path heldOut = Files.createDirectories(launch.root.resolve("held-out"));
			Path evidence = Files.writeString(launch.root.resolve("trial-output.md"), "output");
			// The requester's folder holds its broker's results folder, and so the request's copy of the evidence
			Path requester = Files.createDirectories(launch.root.resolve("requester"));
			Path sourceHome = SourceHomes.create(launch.root, "helper-home");
			SourceHomes.settings(sourceHome, """
				{"apiKeyHelper": "cat %s"}
				""".formatted(SourceHomes.secret(launch.root.resolve("keys/helper.key"))));
			List<String> requested = launch.requestedLaunch(byServer, List.of(),
				Files.createDirectories(launch.root.resolve("requested-project")),
				Files.createDirectories(launch.root.resolve("requested-workspace")),
				List.of("--deny-read", heldOut.toString(), RunnerArguments.CAT_DENY_READ_OPTION, requester.toString(),
					"--read-only-evidence", evidence.toString(), RunnerArguments.OPTIMIZER_SESSION_OPTION));

			launch.serveRequested(requested, sourceHome);

			JsonNode settings = scope.json().readTree(Files.readString(launch.settingsCopy));
			Path copy = Path.of(requested.get(requested.indexOf("--read-only-evidence") + 1));
			requireThat(copy.startsWith(requester), "copyUnderDenial").withContext(copy, "copy").isTrue();
			requireAccess(settings, "start", List.of(copy), List.of(heldOut));
		}
	}

	/**
	 * Returns which folder that was chosen for a launch has moved since.
	 *
	 * @return {@code false} for a folder that a request server or a broker chose, {@code true} for the results folder,
	 *   which holds the session's folder
	 */
	@DataProvider
	public static Object[][] movedFolders()
	{
		return new Object[][]{{false}, {true}};
	}

	/**
	 * Verifies that a launch is refused, naming the folder, when a folder that was chosen for it has since become a link
	 * into a folder that the launch denies reading, as a sandboxed requester may make it while its project is copied.
	 *
	 * @param results {@code true} to move the results folder, which holds the session's folder, {@code false} to move a
	 *                folder that a request server or a broker chose
	 * @throws IOException if a fixture cannot be created
	 */
	@Test(dataProvider = "movedFolders")
	public void movedFolderIsRefused(boolean results) throws IOException
	{
		try (Launch launch = new Launch())
		{
			launch.confine();
			Path deniedFolder = Files.createDirectories(launch.root.resolve("host")).toRealPath();
			Path target = Files.createDirectories(deniedFolder.resolve("part"));
			Path chosen = launch.root.resolve("responses");
			if (results)
				chosen = launch.results;
			else
				launch.catFolders = List.of(chosen);
			// The path was chosen while it named a folder of its own
			Files.createSymbolicLink(chosen, target);
			launch.sandboxBound = launch.boundDenying(List.of());
			launch.deniedReads = List.of(deniedFolder);

			SessionRefusedException refusal = expectThrows(SessionRefusedException.class,
				() -> launch.start(launch.fakeClaude()));

			requireThat(refusal.getMessage(), "message").contains(chosen.toString()).contains(target.toString());
		}
	}

	/**
	 * Verifies that a launch that denies reading is not refused because its results folder held a link to another folder
	 * for the harness before the launch: the session lies below the folder that the link leads to, where it reads its own
	 * project and neither another session's file there nor one below a further link of the results folder.
	 *
	 * @throws IOException          if a fixture cannot be created or the launch fails
	 * @throws InterruptedException if the test is interrupted
	 */
	@Test
	public void launchesBelowLinkedHarnessFolder() throws IOException, InterruptedException
	{
		try (Launch launch = new Launch();
			TestHarnessRunnerScope scope = new TestHarnessRunnerScope())
		{
			launch.confine();
			Path stored = Files.createDirectories(launch.root.resolve("stored")).toRealPath();
			Path other = Files.createDirectories(launch.root.resolve("stored-other")).toRealPath();
			Path earlier = Files.writeString(Files.createDirectories(stored.resolve("earlier")).resolve("transcript.md"),
				"earlier");
			Path further = Files.writeString(other.resolve("transcript.md"), "further");
			Files.createDirectories(launch.results);
			Files.createSymbolicLink(launch.results.resolve("claude"), stored);
			Files.createSymbolicLink(launch.results.resolve("codex"), other);
			launch.sandboxBound = launch.boundDenying(List.of());
			launch.deniedReads = List.of(Files.createDirectories(launch.root.resolve("host")));

			try (LiveNestedSession session = launch.start(launch.fakeClaude()))
			{
				Path directory = session.nestedSession().directory();
				requireThat(directory.getParent(), "sessionParent").isEqualTo(stored);
				JsonNode settings = scope.json().readTree(launch.settings(session));
				requireAccess(settings, "start", List.of(directory.resolve("project")), List.of(earlier, further));
				requireThat(Files.exists(launch.results.resolve(".mcp.json")), "mcpInResults").isTrue();
				requireThat(Files.exists(launch.root.resolve(".mcp.json")), "mcpOutsideResults").isFalse();
			}
		}
	}

	/**
	 * Verifies that a launch that denies reading does not resume a session whose harness folder was moved and replaced
	 * with a link since the session started.
	 *
	 * @throws IOException          if a fixture cannot be created or a launch fails
	 * @throws InterruptedException if the test is interrupted
	 */
	@Test
	public void refusesResumeOfMovedSessionFolder() throws IOException, InterruptedException
	{
		try (Launch launch = new Launch())
		{
			launch.deniedReads = List.of(Files.createDirectories(launch.root.resolve("host")));

			requireMovedFolderNotResumed(launch);
		}
	}

	/**
	 * Verifies that a launch whose own command line denies nothing, asked for by a session whose sandbox denies reading,
	 * does not resume a session whose harness folder was moved and replaced with a link since the session started.
	 *
	 * @throws IOException          if a fixture cannot be created or a launch fails
	 * @throws InterruptedException if the test is interrupted
	 */
	@Test
	public void refusesMovedFolderForDeniedCaller() throws IOException, InterruptedException
	{
		try (Launch launch = new Launch())
		{
			launch.confine();
			launch.sandboxBound = launch.boundDenying(List.of(Files.createDirectories(launch.root.resolve("host"))));

			requireMovedFolderNotResumed(launch);
		}
	}

	/**
	 * Starts a session in a slot, moves its harness folder and leaves a link in the folder's place, and requires that
	 * the launch refuses to resume the session.
	 *
	 * @param launch the fixture, set to deny reading
	 * @throws IOException          if a fixture cannot be created or the first launch fails
	 * @throws InterruptedException if the test is interrupted
	 */
	private static void requireMovedFolderNotResumed(Launch launch) throws IOException, InterruptedException
	{
		launch.slot = NestedSessionManager.newSlotId(Clock.systemUTC());
		Path sessionDirectory;
		try (LiveNestedSession session = launch.start(launch.fakeClaude()))
		{
			launch.manager.recordHarnessSession(session.nestedSession(), HARNESS_SESSION);
			sessionDirectory = session.nestedSession().directory();
		}
		Launch.endOwner(sessionDirectory);
		Path harnessFolder = sessionDirectory.getParent();
		Path stored = Files.move(harnessFolder, launch.root.resolve("stored"));
		Files.createSymbolicLink(harnessFolder, stored);
		launch.resumedSession = HARNESS_SESSION;

		SessionRefusedException refusal = expectThrows(SessionRefusedException.class,
			() -> launch.start(launch.fakeClaude()));

		requireThat(refusal.getMessage(), "message").contains(sessionDirectory.toString());
	}

	/**
	 * Verifies that a requested session starts when its project, its results folder and the home folders that it takes
	 * are reached through a link that existed when they were chosen.
	 *
	 * @throws IOException if a fixture cannot be created, or the request or the launch fails
	 */
	@Test(timeOut = 60_000)
	public void launchesThroughLinkedAncestors() throws IOException
	{
		try (Launch launch = new Launch())
		{
			launch.confine();
			Path alias = Files.createSymbolicLink(launch.root.resolve("alias"), launch.root);
			Path sourceHome = SourceHomes.create(launch.root, "helper-home");
			SourceHomes.settings(sourceHome, """
				{"apiKeyHelper": "cat %s"}
				""".formatted(SourceHomes.secret(launch.root.resolve("keys/helper.key"))));
			List<String> requested = new ArrayList<>(launch.requestedLaunch(false, List.of(),
				Files.createDirectories(launch.root.resolve("requested-project")),
				Files.createDirectories(launch.root.resolve("requested-workspace")), List.of()));
			int project = requested.indexOf("--project") + 1;
			requested.set(project, alias.resolve(launch.root.relativize(Path.of(requested.get(project)))).toString());
			launch.results = alias.resolve("results");
			launch.runnerHome = alias.resolve("runner-home");

			Path session = launch.serveRequested(requested, alias.resolve("helper-home"));

			requireThat(session, "session").exists();
		}
	}

	/**
	 * Verifies that a {@code --deny-read} of the folder that holds the folders of requested sessions stays closed to a
	 * session whose own folder lies there: the session reads neither evidence nor a link target in another session's
	 * folder and may write nothing there, while its own folder stays usable.
	 *
	 * @throws IOException          if a fixture cannot be created or a launch fails
	 * @throws InterruptedException if the test is interrupted
	 */
	@Test
	public void deniedRequestedRootStaysClosed() throws IOException, InterruptedException
	{
		try (Launch launch = new Launch();
			TestHarnessRunnerScope scope = new TestHarnessRunnerScope())
		{
			launch.confine();
			Path state = launch.root.resolve(".cat");
			launch.results = state.resolve("nested/claude/requester/results");
			Path other = Files.createDirectories(state.resolve("nested/claude/other"));
			Path written = Files.createDirectories(other.resolve("output"));
			Path evidence = Files.writeString(other.resolve("evidence.md"), "evidence");
			Path target = Files.writeString(other.resolve("target.txt"), "target");
			Files.createSymbolicLink(launch.project.resolve("link"), target);
			launch.sandboxBound = launch.boundDenying(List.of());
			launch.deniedReads = List.of(state);
			launch.extraPermissions = new ExtraPermissions(List.of(written), Set.of());

			SessionRefusedException refusal = expectThrows(SessionRefusedException.class,
				() -> launch.start(launch.fakeClaude()));

			requireThat(refusal.getMessage(), "message").contains(written.toString());
			launch.extraPermissions = ExtraPermissions.NONE;
			launch.readOnlyEvidence = List.of(evidence);
			try (LiveNestedSession session = launch.start(launch.fakeClaude()))
			{
				JsonNode settings = scope.json().readTree(launch.settings(session));
				requireAccess(settings, "start", List.of(session.nestedSession().directory().resolve("project")),
					List.of(evidence, target));
			}
		}
	}

	/**
	 * Returns where the denial of a requested session's evidence comes from, and who is asked for the session.
	 *
	 * @return for each case, {@code request} for the request's {@code --deny-read}, {@code link} for the same with the
	 *   denied folder named through a link, {@code inside} for the same with a denied folder inside the evidence,
	 *   {@code launch} for the {@code --deny-read} of the requesting session's own launch and {@code policy} for the
	 *   requesting session's sandbox; and {@code true} to ask the request server, {@code false} to ask the broker
	 */
	@DataProvider
	public static Object[][] deniedEvidence()
	{
		return new Object[][]
		{
			{"request", false},
			{"request", true},
			{"link", false},
			{"link", true},
			{"inside", false},
			{"inside", true},
			// The request server serves a session that no request started, so its launch denies nothing
			{"launch", false},
			{"policy", false},
			{"policy", true}
		};
	}

	/**
	 * Verifies that a requested session is given no copy of evidence that lies in a folder that it may not read, nor of
	 * the part of an evidence folder that it may not read, while it is given the rest.
	 *
	 * @param kind     where the denial comes from, as {@link #deniedEvidence()} names it
	 * @param byServer {@code true} if the session asks the request server, {@code false} if it asks the broker of its
	 *                 nested session
	 * @throws IOException if a fixture cannot be created, or the request fails
	 */
	@Test(dataProvider = "deniedEvidence", timeOut = 60_000)
	public void requestedEvidenceStaysDenied(String kind, boolean byServer) throws IOException
	{
		try (Launch launch = new Launch();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			launch.confine();
			Path outside = cleanup.add(Files.createTempDirectory(launch.jvm.temporaryDirectory(), "cat-outside-")).
				toRealPath();
			Path trial = Files.createDirectories(outside.resolve("trial"));
			Path deniedFolder = Files.createDirectories(trial.resolve("held-out"));
			Path secret = Files.writeString(deniedFolder.resolve("secret.md"), "withheld");
			Files.writeString(trial.resolve("shown.md"), "shown");
			Path given = switch (kind)
			{
				case "inside" -> trial;
				default -> secret;
			};
			// The "link" case names the denied folder through a link; a sender refuses evidence that it names through one
			Path named = deniedFolder;
			if (kind.equals("link"))
				named = Files.createSymbolicLink(outside.resolve("alias"), deniedFolder);
			Path open = Files.writeString(launch.root.resolve("open-evidence.md"), "open");
			List<String> further = new ArrayList<>(List.of("--read-only-evidence", given.toString(),
				"--read-only-evidence", open.toString(), RunnerArguments.OPTIMIZER_SESSION_OPTION));
			switch (kind)
			{
				case "launch" -> launch.requesterOptions = List.of("--deny-read", deniedFolder.toString());
				case "policy" -> launch.requesterReadDenials = List.of(deniedFolder);
				default -> further.addAll(List.of("--deny-read", named.toString()));
			}

			List<String> requested = launch.requestedLaunch(byServer, List.of(),
				Files.createDirectories(launch.root.resolve("requested-project")),
				Files.createDirectories(launch.root.resolve("requested-workspace")), further);

			List<Path> granted = new ArrayList<>();
			for (int index = 0; index < requested.size() - 1; ++index)
			{
				if (!requested.get(index).equals("--read-only-evidence"))
					continue;
				Path grantedPath = Path.of(requested.get(index + 1));
				// The broker also grants the CAT plugin, which is not evidence that the request carries
				if (grantedPath.getParent().getFileName().toString().equals("read_only_evidence"))
					granted.add(grantedPath);
			}
			Path openCopy = granted.getLast();
			requireThat(openCopy, "openCopy").isRegularFile();
			if (kind.equals("inside"))
			{
				requireThat(granted.size(), "grantedCount").isEqualTo(2);
				Path trialCopy = granted.getFirst();
				requireThat(trialCopy.resolve("shown.md"), "shown").isRegularFile();
				requireThat(Files.exists(trialCopy.resolve("held-out/secret.md")), "secretCopied").isFalse();
			}
			else
			{
				requireThat(granted.size(), "grantedCount").isEqualTo(1);
				requireThat(Files.exists(openCopy.resolveSibling("0")), "deniedCopied").isFalse();
			}
		}
	}

	/**
	 * Verifies that a continued session is granted only link targets that its start was granted: not the target of a
	 * link that the session's project gained afterwards, neither inside a folder that the launch denies reading nor
	 * elsewhere, while the target of a link that the start granted stays granted.
	 *
	 * @throws IOException          if a fixture cannot be created or a launch fails
	 * @throws InterruptedException if the test is interrupted
	 */
	@Test
	public void resumeGrantsNoNewLinkTarget() throws IOException, InterruptedException
	{
		try (Launch launch = new Launch();
			TestHarnessRunnerScope scope = new TestHarnessRunnerScope())
		{
			launch.confine();
			launch.sandboxBound = launch.boundDenying(List.of());
			launch.slot = NestedSessionManager.newSlotId(Clock.systemUTC());
			Path deniedFolder = Files.createDirectories(launch.root.resolve("host-project"));
			Path copy = Files.writeString(deniedFolder.resolve("copy.txt"), "copy");
			Path added = Files.createDirectories(launch.root.resolve("added"));
			Path shared = Files.createDirectories(launch.root.resolve("shared"));
			Files.createSymbolicLink(launch.project.resolve("shared"), shared);
			launch.deniedReads = List.of(deniedFolder);

			Path sessionDirectory;
			try (LiveNestedSession session = launch.start(launch.fakeClaude()))
			{
				sessionDirectory = session.nestedSession().directory();
				requireGranted(scope.json().readTree(launch.settings(session)), "start", shared);
				launch.manager.recordHarnessSession(session.nestedSession(), HARNESS_SESSION);
			}
			Launch.endOwner(sessionDirectory);
			launch.resumedSession = HARNESS_SESSION;
			Files.createSymbolicLink(sessionDirectory.resolve("project/copy"), copy);
			Files.createSymbolicLink(sessionDirectory.resolve("project/added"), added);

			try (LiveNestedSession session = launch.start(launch.fakeClaude()))
			{
				JsonNode settings = scope.json().readTree(launch.settings(session));
				requireGranted(settings, "resume", shared);
				requireAccess(settings, "resume", List.of(), List.of(copy));
				// A rule path that starts with "//" is absolute
				requireThat(strings(settings.path("permissions").path("allow")), "allow").
					doesNotContain("Read(/" + added + ")").doesNotContain("Edit(/" + added + ")");
				requireThat(strings(settings.path("sandbox").path("filesystem").path("allowWrite")), "allowWrite").
					doesNotContain(added.toString());
			}
		}
	}

	/**
	 * Requires that the settings of a session let its file tools and commands read some paths, and that they let
	 * neither read nor write some other paths.
	 *
	 * @param settings the session's settings
	 * @param launch   the launch that wrote the settings, which names it in a failure
	 * @param readable the paths that the session reads
	 * @param denied   the paths that the session neither reads nor writes
	 */
	private static void requireAccess(JsonNode settings, String launch, List<Path> readable, List<Path> denied)
	{
		List<String> allow = strings(settings.path("permissions").path("allow"));
		List<String> rules = strings(settings.path("permissions").path("deny"));
		for (Path path : readable)
		{
			requireThat(ReadRules.denies(rules, path), "denies").withContext(launch, "launch").
				withContext(path, "path").isFalse();
			requireThat(commandsRead(settings, path), "commandsRead").withContext(launch, "launch").
				withContext(path, "path").isTrue();
		}
		for (Path path : denied)
		{
			requireThat(ReadRules.denies(rules, path), "denies").withContext(launch, "launch").
				withContext(path, "path").isTrue();
			requireThat(commandsRead(settings, path), "commandsRead").withContext(launch, "launch").
				withContext(path, "path").isFalse();
			// A rule path that starts with "//" is absolute
			requireThat(allow, "allow").withContext(launch, "launch").
				doesNotContain("Read(/" + path + ")").doesNotContain("Edit(/" + path + ")");
			requireThat(strings(settings.path("sandbox").path("filesystem").path("allowWrite")), "allowWrite").
				withContext(launch, "launch").doesNotContain(path.toString());
		}
	}

	/**
	 * Requires that the settings of a session give its file tools a permission to read a path.
	 *
	 * @param settings the session's settings
	 * @param launch   the launch that wrote the settings, which names it in a failure
	 * @param path     the path
	 */
	private static void requireGranted(JsonNode settings, String launch, Path path)
	{
		// A rule path that starts with "//" is absolute
		requireThat(strings(settings.path("permissions").path("allow")), "allow").withContext(launch, "launch").
			contains("Read(/" + path + ")");
	}

	/**
	 * Indicates whether the sandbox settings of a session let its commands read a path: the deepest entry that holds the
	 * path among the denied and the allowed ones is an allowed one, or no entry holds it.
	 *
	 * @param settings the session's settings
	 * @param path     an absolute path
	 * @return {@code true} if the commands read the path
	 */
	private static boolean commandsRead(JsonNode settings, Path path)
	{
		JsonNode filesystem = settings.path("sandbox").path("filesystem");
		int deniedDepth = strings(filesystem.path("denyRead")).stream().map(Path::of).filter(path::startsWith).
			mapToInt(Path::getNameCount).max().orElse(-1);
		int allowedDepth = strings(filesystem.path("allowRead")).stream().map(Path::of).filter(path::startsWith).
			mapToInt(Path::getNameCount).max().orElse(-1);
		return deniedDepth < 0 || allowedDepth >= deniedDepth;
	}

	/**
	 * Verifies that a sandboxed session does not start when its harness home's {@code apiKeyHelper} command names by a
	 * relative path a key file in the top folder of the project: the helper reads the copy in the session's project,
	 * which the session's commands could change.
	 *
	 * @throws IOException if a fixture cannot be created
	 */
	@Test
	public void refusesTopKeyOfSandboxed() throws IOException
	{
		try (Launch launch = new Launch())
		{
			launch.confine();
			SourceHomes.secret(launch.project.resolve("api.key"));
			launch.useHarnessHelper("cat api.key");

			SessionRefusedException refusal = expectThrows(SessionRefusedException.class,
				() -> launch.start(launch.fakeClaude()));

			requireThat(refusal.getMessage(), "message").
				contains("the session's sandbox lets its commands write ").
				contains("/project/api.key, so they could change what CAT reads there");
			requireThat(Files.exists(launch.configurationLog), "claudeStarted").isFalse();
		}
	}

	/**
	 * Verifies that a session that a sandboxed session requests has in its project neither a copy of a key file that
	 * its {@code apiKeyHelper} command names by the file's absolute path in the requested project or workspace, nor a
	 * commit that holds it, and that it reads through neither its commands nor its file tools the request's own copy of
	 * the file. The request carries copies of both folders, from which the runner prepares the project.
	 *
	 * @throws IOException          if a fixture cannot be created, or the request or the launch fails
	 * @throws InterruptedException if the test is interrupted
	 */
	@Test(timeOut = 60_000)
	public void deniesRequestedKeyCopies() throws IOException, InterruptedException
	{
		try (Launch launch = new Launch();
			TestHarnessRunnerScope scope = new TestHarnessRunnerScope())
		{
			launch.confine();
			Path project = launch.root.resolve("requested-project");
			Path projectKey = SourceHomes.secret(project.resolve("keys/project.key"));
			Path workspace = launch.root.resolve("requested-workspace");
			Path workspaceKey = SourceHomes.secret(workspace.resolve("keys/workspace.key"));
			Path sourceHome = SourceHomes.create(launch.root, "helper-home");
			SourceHomes.settings(sourceHome, """
				{"apiKeyHelper": "cat %s %s"}
				""".formatted(projectKey, workspaceKey));

			List<String> requested = launch.requestedLaunch(false, List.of(), project, workspace, List.of());
			Path sessionDirectory = launch.serveRequested(requested, sourceHome);

			JsonNode settings = scope.json().readTree(Files.readString(launch.settingsCopy));
			JsonNode denyRead = settings.path("sandbox").path("filesystem").path("denyRead");
			Map<String, Path> received = Map.of(
				"keys/project.key", Path.of(requested.get(requested.indexOf("--project") + 1)),
				"keys/workspace.key", Path.of(requested.get(requested.indexOf("--workspace") + 1)));
			for (Map.Entry<String, Path> entry : received.entrySet())
			{
				String key = entry.getKey();
				Path requestCopy = entry.getValue().resolve(key);
				requireThat(strings(denyRead), "denyRead").contains(requestCopy.toString());
				requireThat(strings(settings.path("permissions").path("deny")), "deny").
					contains("Read(/" + requestCopy + ")");
				requireNoCopy(sessionDirectory.resolve("project"), key);
			}
		}
	}

	/**
	 * Verifies that the project of a session holds no content of a file or folder of the requested project or workspace
	 * that {@code --deny-read} names, neither in its files, nor in the copy that the session's file changes are compared
	 * with, nor in an object of its Git repository, and that it holds the files that the launch does not deny.
	 *
	 * @throws IOException if a fixture cannot be created or the launch fails
	 */
	@Test(timeOut = 60_000)
	public void leavesDeniedPathsOutOfCopies() throws IOException
	{
		try (Launch launch = new Launch())
		{
			launch.confine();
			Path workspace = launch.root.resolve("workspace");
			launch.deniedReads = writeDeniedFiles(launch.project, workspace);

			try (LiveNestedSession session = launch.start(launch.fakeClaude(), workspace))
			{
				requireDeniedContentLeftOut(session.nestedSession().directory());
			}
		}
	}

	/**
	 * Returns how the requesting session's launch denies reading a file outside the requested project and workspace.
	 *
	 * @return for each case, whether its {@code --deny-read} names the file rather than CAT denying it as a login file,
	 *   and whether the requested session keeps the history of a repository in a folder of its project
	 */
	@DataProvider
	public static Object[][] requesterOutsideDenials()
	{
		return new Object[][]
			{
				{false, true},
				{true, false}
			};
	}

	/**
	 * Verifies that a requested session keeps the history of a repository in a folder of its project when its
	 * requester's only denial is a login file outside that project and the workspace that CAT alone denies, and leaves
	 * the history out when the requester's {@code --deny-read} names a file there.
	 *
	 * @param named       whether the requester's {@code --deny-read} names the file
	 * @param keepsHistory whether the requested session keeps the history
	 * @throws IOException if a fixture cannot be created, or the request or the launch fails
	 */
	@Test(timeOut = 60_000, dataProvider = "requesterOutsideDenials")
	public void requestedSessionFiltersByRequesterDenial(boolean named, boolean keepsHistory) throws IOException
	{
		try (Launch launch = new Launch())
		{
			launch.confine();
			Path project = launch.root.resolve("requested-project");
			writeRepository(project.resolve("lib"), "kept.txt", "kept");
			Path workspace = Files.createDirectories(launch.root.resolve("requested-workspace"));
			Path denied = SourceHomes.secret(launch.root.resolve("login.key"));
			if (named)
				launch.requesterOptions = List.of("--deny-read", denied.toString());
			else
				launch.requesterLoginFiles = List.of(denied);
			Path sourceHome = SourceHomes.create(launch.root, "requested-home");
			SourceHomes.settings(sourceHome, """
				{"apiKeyHelper": "cat %s"}
				""".formatted(SourceHomes.secret(launch.root.resolve("keys/helper.key"))));

			List<String> requested = launch.requestedLaunch(false, List.of(), project, workspace, List.of());
			Path sessionDirectory = launch.serveRequested(requested, sourceHome);

			Path library = sessionDirectory.resolve("project/lib");
			requireThat(Files.exists(library.resolve(".git")), "gitExists").isEqualTo(keepsHistory);
			requireThat(Files.readString(library.resolve("kept.txt")), "kept").isEqualTo("kept");
		}
	}

	/**
	 * Verifies that a requested session receives neither a login file of its requester that lies in the requested
	 * project and that CAT alone denies, nor the history of a repository that has committed it.
	 *
	 * @throws IOException if a fixture cannot be created, or the request or the launch fails
	 */
	@Test(timeOut = 60_000)
	public void requestedSessionLeavesOutRequesterLogin() throws IOException
	{
		try (Launch launch = new Launch())
		{
			launch.confine();
			Path project = launch.root.resolve("requested-project");
			Path key = SourceHomes.secret(writeRepository(project.resolve("lib"), "key.txt", WITHHELD));
			Path workspace = Files.createDirectories(launch.root.resolve("requested-workspace"));
			launch.requesterLoginFiles = List.of(key);
			Path sourceHome = SourceHomes.create(launch.root, "requested-home");
			SourceHomes.settings(sourceHome, """
				{"apiKeyHelper": "cat %s"}
				""".formatted(SourceHomes.secret(launch.root.resolve("keys/helper.key"))));

			List<String> requested = launch.requestedLaunch(false, List.of(), project, workspace, List.of());
			Path sessionDirectory = launch.serveRequested(requested, sourceHome);

			requireNoWithheldContent(sessionDirectory.resolve("project"));
			requireNoWithheldContent(sessionDirectory.resolve("initial-project"));
		}
	}

	/**
	 * Verifies that a session that a request server starts receives no content of a file or folder of the requested
	 * project or workspace that the request's {@code --deny-read} names by its path there, and that those denials also
	 * deny it the request's own copies of them.
	 *
	 * @throws IOException if a fixture cannot be created, or the request or the launch fails
	 */
	@Test(timeOut = 60_000)
	public void leavesDeniedPathsOutOfRequestCopies() throws IOException
	{
		try (Launch launch = new Launch();
			TestHarnessRunnerScope scope = new TestHarnessRunnerScope())
		{
			launch.confine();
			Path project = launch.root.resolve("requested-project");
			Path workspace = launch.root.resolve("requested-workspace");
			List<String> denials = new ArrayList<>();
			for (Path path : writeDeniedFiles(project, workspace))
				denials.addAll(List.of("--deny-read", path.toString()));
			Path sourceHome = SourceHomes.create(launch.root, "helper-home");
			SourceHomes.settings(sourceHome, """
				{"apiKeyHelper": "cat %s"}
				""".formatted(SourceHomes.secret(launch.root.resolve("keys/helper.key"))));

			List<String> requested = new ArrayList<>(launch.requestedLaunch(true, List.of(), project, workspace, denials));
			// A request server denies the folder that holds the request's copies only for a requester with a sandbox. The
			// runner serves the launch without that denial, so that only the request's own denials cover the copies
			int folderDenial = requested.indexOf(RunnerArguments.CAT_FOLDER_DENY_READ_OPTION);
			requested.subList(folderDenial, folderDenial + 2).clear();
			Path sessionDirectory = launch.serveRequested(requested, sourceHome);

			requireDeniedContentLeftOut(sessionDirectory);
			Path projectCopy = Path.of(requested.get(requested.indexOf("--project") + 1));
			Path workspaceCopy = Path.of(requested.get(requested.indexOf("--workspace") + 1));
			List<Path> requestCopies = List.of(projectCopy.resolve("project-denied.txt"),
				projectCopy.resolve("project-denied"), workspaceCopy.resolve("workspace-denied.txt"),
				workspaceCopy.resolve("workspace-denied"));
			JsonNode settings = scope.json().readTree(Files.readString(launch.settingsCopy));
			requireThat(strings(settings.path("sandbox").path("filesystem").path("denyRead")), "denyRead").
				containsAll(requestCopies.stream().map(Path::toString).toList());
		}
	}

	/**
	 * Verifies that the project of a resumed session still holds no content of a file or folder of the requested project
	 * or workspace that {@code --deny-read} names.
	 *
	 * @throws IOException if a fixture cannot be created or a launch fails
	 */
	@Test(timeOut = 60_000)
	public void resumeLeavesDeniedPathsOut() throws IOException
	{
		try (Launch launch = new Launch())
		{
			launch.confine();
			launch.slot = NestedSessionManager.newSlotId(Clock.systemUTC());
			Path workspace = launch.root.resolve("workspace");
			launch.deniedReads = writeDeniedFiles(launch.project, workspace);
			Path sessionDirectory;
			try (LiveNestedSession session = launch.start(launch.fakeClaude(), workspace))
			{
				launch.manager.recordHarnessSession(session.nestedSession(), HARNESS_SESSION);
				sessionDirectory = session.nestedSession().directory();
			}
			Launch.endOwner(sessionDirectory);
			launch.resumedSession = HARNESS_SESSION;
			// A file of the session's own at a path whose source file its start left out
			Path ownFile = Files.writeString(sessionDirectory.resolve("project/project-denied.txt"), "the session's own");

			launch.start(launch.fakeClaude(), workspace).close();

			requireThat(ownFile, "ownFile").isRegularFile();
			requireDeniedContentLeftOut(sessionDirectory);
		}
	}

	/**
	 * Verifies that a resume that denies reading a file or folder, of the project or of the workspace, that the session's
	 * copies hold is refused with a {@link SessionRefusedException} that names it, and changes nothing of the session.
	 *
	 * @throws IOException if a fixture cannot be created or the start fails
	 */
	@Test(timeOut = 60_000)
	public void resumeRefusesDenialOfCopiedPaths() throws IOException
	{
		try (Launch launch = new Launch())
		{
			launch.confine();
			launch.slot = NestedSessionManager.newSlotId(Clock.systemUTC());
			Path workspace = launch.root.resolve("workspace");
			List<Path> denied = writeDeniedFiles(launch.project, workspace);
			Path sessionDirectory = startResumable(launch, workspace);
			Path manifest = sessionDirectory.resolve("control/session.json");
			String recorded = Files.readString(manifest);

			for (Path path : denied)
			{
				launch.deniedReads = List.of(path);

				SessionRefusedException refusal = expectThrows(SessionRefusedException.class,
					() -> launch.start(launch.fakeClaude(), workspace).close());

				requireThat(refusal.getMessage(), "message").contains(path.toString()).contains("Start a new session");
			}
			requireThat(Files.readString(manifest), "manifest").isEqualTo(recorded);
		}
	}

	/**
	 * Verifies that a resume that denies reading a file that the session has removed from its project is refused: the
	 * copy of the project as the session received it, which the session's commands may not write, still holds the file.
	 *
	 * @throws IOException if a fixture cannot be created or the start fails
	 */
	@Test(timeOut = 60_000)
	public void resumeRefusesDenialOfRemovedCopy() throws IOException
	{
		try (Launch launch = new Launch();
			TestHarnessRunnerScope scope = new TestHarnessRunnerScope())
		{
			launch.confine();
			launch.slot = NestedSessionManager.newSlotId(Clock.systemUTC());
			Path workspace = Files.createDirectories(launch.root.resolve("workspace"));
			Path notes = Files.writeString(launch.project.resolve("notes.txt"), "notes");
			Path sessionDirectory;
			try (LiveNestedSession session = launch.start(launch.fakeClaude(), workspace))
			{
				launch.manager.recordHarnessSession(session.nestedSession(), HARNESS_SESSION);
				sessionDirectory = session.nestedSession().directory();
				Path snapshot = sessionDirectory.resolve("initial-project").toRealPath();
				JsonNode sandbox = scope.json().readTree(launch.settings(session)).path("sandbox");
				requireThat(sandbox.path("enabled").asBoolean(), "sandboxed").isTrue();
				requireThat(strings(sandbox.path("filesystem").path("allowWrite")).stream().map(Path::of).
					filter(snapshot::startsWith).toList(), "writableHoldersOfSnapshot").isEmpty();
			}
			Launch.endOwner(sessionDirectory);
			launch.resumedSession = HARNESS_SESSION;
			Files.delete(sessionDirectory.resolve("project/notes.txt"));
			launch.deniedReads = List.of(notes);

			SessionRefusedException refusal = expectThrows(SessionRefusedException.class,
				() -> launch.start(launch.fakeClaude(), workspace).close());

			requireThat(refusal.getMessage(), "message").contains(notes.toString()).contains("Start a new session");
		}
	}

	/**
	 * Verifies that a start that denies reading files that a repository in a folder of the project, and one in a folder
	 * of the workspace, have committed leaves no file or Git object with their content below the session's folder, copies
	 * the files of another such repository without its history, and that a resume with the same denials is accepted.
	 *
	 * @throws IOException if a fixture cannot be created or a launch fails
	 */
	@Test(timeOut = 60_000)
	public void startLeavesOutNestedHistoryOfDenials() throws IOException
	{
		try (Launch launch = new Launch())
		{
			launch.confine();
			launch.slot = NestedSessionManager.newSlotId(Clock.systemUTC());
			Path workspace = Files.createDirectories(launch.root.resolve("workspace"));
			Path libraryKey = writeRepository(launch.project.resolve("lib"), "key.txt", WITHHELD);
			writeRepository(launch.project.resolve("other"), "kept.txt", "kept");
			Path toolKey = writeRepository(workspace.resolve("tools"), "key.txt", WITHHELD);
			launch.deniedReads = List.of(libraryKey, toolKey);

			Path sessionDirectory = startResumable(launch, workspace);

			requireNoWithheldContent(sessionDirectory);
			Path other = sessionDirectory.resolve("project/other");
			requireThat(Files.exists(other.resolve(".git")), "gitExists").isFalse();
			requireThat(Files.readString(other.resolve("kept.txt")), "kept").isEqualTo("kept");
			launch.start(launch.fakeClaude(), workspace).close();
		}
	}

	/**
	 * Verifies that a start whose login reads a key file that a repository in a folder of the project has committed, and
	 * that no {@code --deny-read} names, leaves no file or Git object with the key below the session's folder.
	 *
	 * @throws IOException if a fixture cannot be created or a launch fails
	 */
	@Test(timeOut = 60_000)
	public void startLeavesOutHistoryOfLoginFile() throws IOException
	{
		try (Launch launch = new Launch();
			TestHarnessRunnerScope scope = new TestHarnessRunnerScope())
		{
			launch.slot = NestedSessionManager.newSlotId(Clock.systemUTC());
			Path workspace = Files.createDirectories(launch.root.resolve("workspace"));
			Path key = SourceHomes.ownerOnly(writeRepository(launch.project.resolve("lib"), "key.txt", WITHHELD));
			launch.useSourceHome(scope, SourceHomes.create(launch.root, "helper-home"), """
				{"apiKeyHelper": "cat %s"}
				""".formatted(key));

			Path sessionDirectory = startResumable(launch, workspace);

			requireNoWithheldContent(sessionDirectory);
			launch.start(launch.fakeClaude(), workspace).close();
		}
	}

	/**
	 * Verifies that a start whose only login file lies outside the project and the workspace keeps the history of a
	 * repository in a folder of the project, and that a resume is refused whose login then reads a key file that this
	 * repository has committed.
	 *
	 * @throws IOException if a fixture cannot be created or a launch fails
	 */
	@Test(timeOut = 60_000)
	public void resumeRefusesHistoryOfLoginFile() throws IOException
	{
		try (Launch launch = new Launch();
			TestHarnessRunnerScope scope = new TestHarnessRunnerScope())
		{
			launch.slot = NestedSessionManager.newSlotId(Clock.systemUTC());
			Path workspace = Files.createDirectories(launch.root.resolve("workspace"));
			Path key = SourceHomes.ownerOnly(writeRepository(launch.project.resolve("lib"), "key.txt", WITHHELD));
			Path home = SourceHomes.create(launch.root, "helper-home");
			String settings = """
				{"apiKeyHelper": "cat %s"}
				""";
			launch.useSourceHome(scope, home,
				settings.formatted(SourceHomes.secret(launch.root.resolve("outside.key"))));
			Path sessionDirectory = startResumable(launch, workspace);
			requireThat(Files.exists(sessionDirectory.resolve("project/lib/.git")), "gitExists").isTrue();

			launch.useSourceHome(scope, home, settings.formatted(key));
			SessionRefusedException refusal = expectThrows(SessionRefusedException.class,
				() -> launch.start(launch.fakeClaude(), workspace));

			requireThat(refusal.getMessage(), "message").contains(key.toString()).contains("Start a new session");
		}
	}

	/**
	 * Returns the places of a key file and the ways in which the history of the session's project repository can hold
	 * it after the start committed it.
	 *
	 * @return for each case, the folder that holds the key file, {@code project} or {@code workspace}, and what the
	 *   session's commands then do to the repository
	 */
	@DataProvider
	public static Object[][] committedKeyHistories()
	{
		return new Object[][]
			{
				{"project", "nothing"},
				{"project", "delete_in_new_commit"},
				{"project", "change_in_new_commit"},
				{"project", "amend_leaving_reflog"},
				{"project", "keep_on_branch_only"},
				{"workspace", "nothing"}
			};
	}

	/**
	 * Verifies that a resume is refused whose login first names a key file that a commit of the session's project
	 * repository holds, whether the current commit holds it or only an earlier one, a reflog entry or another branch.
	 *
	 * @param folder  the folder that holds the key file
	 * @param history what the session's commands do to the repository before the resume
	 * @throws IOException          if a fixture cannot be created or a launch fails
	 * @throws InterruptedException if the test is interrupted
	 */
	@Test(dataProvider = "committedKeyHistories", timeOut = 60_000)
	public void resumeRefusesCommittedKey(String folder, String history) throws IOException, InterruptedException
	{
		try (Launch launch = new Launch();
			TestHarnessRunnerScope scope = new TestHarnessRunnerScope())
		{
			launch.slot = NestedSessionManager.newSlotId(Clock.systemUTC());
			Path workspace = Files.createDirectories(launch.root.resolve("workspace"));
			Path key = SourceHomes.secret(launch.root.resolve(folder).resolve("keys/later.key"));
			Path home = SourceHomes.create(launch.root, "helper-home");
			launch.useSourceHome(scope, home,
				keyHelperSettings(SourceHomes.secret(launch.root.resolve("outside.key"))));
			Path sessionDirectory = startResumable(launch, workspace);
			rewriteHistory(sessionDirectory.resolve("project"), "keys/later.key", history);

			launch.useSourceHome(scope, home, keyHelperSettings(key));
			SessionRefusedException refusal = expectThrows(SessionRefusedException.class,
				() -> launch.start(launch.fakeClaude(), workspace));

			requireThat(refusal.getMessage(), "message").contains(key.toString()).contains("Start a new session");
		}
	}

	/**
	 * Returns the places where a session's project repository can hold the session's own file.
	 *
	 * @return for each case, the place, {@code index} or {@code commit}
	 */
	@DataProvider
	public static Object[][] repositoryPlaces()
	{
		return new Object[][]
			{
				{"commit"},
				{"index"}
			};
	}

	/**
	 * Verifies that a resume goes ahead whose login names by its absolute path a key file whose copy the start removed,
	 * also when the session has since staged or committed its own file at that place.
	 *
	 * @param place whether the session stages the file or also commits it
	 * @throws IOException          if a fixture cannot be created or a launch fails
	 * @throws InterruptedException if the test is interrupted
	 */
	@Test(dataProvider = "repositoryPlaces", timeOut = 60_000)
	public void resumeKeepsKeyRemovedAtStart(String place) throws IOException, InterruptedException
	{
		try (Launch launch = new Launch();
			TestHarnessRunnerScope scope = new TestHarnessRunnerScope())
		{
			launch.slot = NestedSessionManager.newSlotId(Clock.systemUTC());
			Path workspace = Files.createDirectories(launch.root.resolve("workspace"));
			Path key = SourceHomes.secret(launch.project.resolve("keys/hidden.key"));
			Path home = SourceHomes.create(launch.root, "helper-home");
			launch.useSourceHome(scope, home, keyHelperSettings(key));
			Path project = startResumable(launch, workspace).resolve("project");
			Git git = holdOwnFile(project, "keys/hidden.key", place);

			launch.start(launch.fakeClaude(), workspace).close();

			requireThat(git.run("show", ":keys/hidden.key"), "held").contains("the session's own file");
		}
	}

	/**
	 * Verifies that a resume goes ahead whose login names by its relative path the key file that the start already
	 * denied, although the session has since staged or committed its own file at that place: the resume denies nothing
	 * that the start did not deny.
	 *
	 * @param place whether the session stages the file or also commits it
	 * @throws IOException          if a fixture cannot be created or a launch fails
	 * @throws InterruptedException if the test is interrupted
	 */
	@Test(dataProvider = "repositoryPlaces", timeOut = 60_000)
	public void resumeKeepsKeyDeniedAtStart(String place) throws IOException, InterruptedException
	{
		try (Launch launch = new Launch();
			TestHarnessRunnerScope scope = new TestHarnessRunnerScope())
		{
			launch.slot = NestedSessionManager.newSlotId(Clock.systemUTC());
			Path workspace = Files.createDirectories(launch.root.resolve("workspace"));
			SourceHomes.secret(launch.project.resolve("keys/hidden.key"));
			Path home = SourceHomes.create(launch.root, "helper-home");
			launch.useSourceHome(scope, home, keyHelperSettings(Path.of("keys/hidden.key")));
			Path project = startResumable(launch, workspace).resolve("project");
			Git git = holdOwnFile(project, "keys/hidden.key", place);

			launch.start(launch.fakeClaude(), workspace).close();

			requireThat(git.run("show", ":keys/hidden.key"), "held").contains("the session's own file");
		}
	}

	/**
	 * Verifies that a resume goes ahead whose {@code --deny-read} newly names the folder of a key file whose copy the
	 * start removed, after the session has committed its own file at that place. The resume searches the repository for
	 * the folder, and what it finds there is the session's own.
	 *
	 * @throws IOException          if a fixture cannot be created or a launch fails
	 * @throws InterruptedException if the test is interrupted
	 */
	@Test(timeOut = 60_000)
	public void resumeKeepsRemovedKeyUnderNewDenial() throws IOException, InterruptedException
	{
		try (Launch launch = new Launch();
			TestHarnessRunnerScope scope = new TestHarnessRunnerScope())
		{
			launch.confine();
			launch.slot = NestedSessionManager.newSlotId(Clock.systemUTC());
			Path workspace = Files.createDirectories(launch.root.resolve("workspace"));
			Path key = SourceHomes.secret(launch.project.resolve("keys/hidden.key"));
			Path home = SourceHomes.create(launch.root, "helper-home");
			launch.useSourceHome(scope, home, keyHelperSettings(key));
			Path project = startResumable(launch, workspace).resolve("project");
			Git git = holdOwnFile(project, "keys/hidden.key", "commit");
			// A folder that a copy still holds, even an empty one, refuses the resume that denies it
			Files.delete(project.resolve("keys/hidden.key"));
			Files.delete(project.resolve("keys"));
			Files.deleteIfExists(project.resolveSibling("initial-project").resolve("keys"));
			launch.deniedReads = List.of(key.getParent());

			launch.start(launch.fakeClaude(), workspace).close();

			requireThat(git.run("show", "HEAD:keys/hidden.key"), "committed").contains("the session's own file");
		}
	}

	/**
	 * Verifies that a resume goes ahead whose {@code --deny-read} newly names a folder that holds a file which the start
	 * already denied and which cannot be read. The search of the folder needs only the content of the files that the
	 * start did not deny.
	 *
	 * @throws IOException if a fixture cannot be created or a launch fails
	 */
	@Test(timeOut = 60_000)
	public void resumeSkipsUnreadableDeniedFile() throws IOException
	{
		try (Launch launch = new Launch())
		{
			launch.confine();
			launch.slot = NestedSessionManager.newSlotId(Clock.systemUTC());
			Path workspace = Files.createDirectories(launch.root.resolve("workspace"));
			Path notes = Files.createDirectories(launch.root.resolve("notes"));
			Files.writeString(notes.resolve("readable.txt"), "the source's notes");
			Path unreadable = Files.writeString(notes.resolve("unreadable.txt"), "the source's private notes");
			Files.setPosixFilePermissions(unreadable, Set.of());
			if (Files.isReadable(unreadable))
			{
				requireThat(Files.getPosixFilePermissions(unreadable), "unreadableMode").isEmpty();
				throw new SkipException("This user reads what a mode grants no read access to");
			}
			launch.deniedReads = List.of(unreadable);
			startResumable(launch, workspace);
			launch.deniedReads = List.of(notes);

			launch.start(launch.fakeClaude(), workspace).close();
		}
	}

	/**
	 * Verifies that a sandboxed resume is refused whose login names by its absolute path a key file that a session
	 * without a sandbox, started with the file's relative path, committed to its project repository, although no copy of
	 * the session holds the file any more.
	 *
	 * @throws IOException          if a fixture cannot be created or a launch fails
	 * @throws InterruptedException if the test is interrupted
	 */
	@Test(timeOut = 60_000)
	public void resumeRefusesCommittedKeyCopy() throws IOException, InterruptedException
	{
		try (Launch launch = new Launch();
			TestHarnessRunnerScope scope = new TestHarnessRunnerScope())
		{
			launch.slot = NestedSessionManager.newSlotId(Clock.systemUTC());
			Path workspace = Files.createDirectories(launch.root.resolve("workspace"));
			Path key = SourceHomes.secret(launch.project.resolve("keys/hidden.key"));
			Path home = SourceHomes.create(launch.root, "helper-home");
			launch.useSourceHome(scope, home, keyHelperSettings(Path.of("keys/hidden.key")));
			Path sessionDirectory = startResumable(launch, workspace);
			GitWorkTrees.hold(sessionDirectory.resolve("project"), "keys/hidden.key", Holding.EARLIER_COMMIT);
			Files.delete(sessionDirectory.resolve("project/keys/hidden.key"));
			Files.delete(sessionDirectory.resolve("initial-project/keys/hidden.key"));
			// The key has changed since the start, so only its place shows that the repository holds it
			Files.writeString(key, "the changed key\n");

			launch.confine();
			launch.useSourceHome(scope, home, keyHelperSettings(key));
			SessionRefusedException refusal = expectThrows(SessionRefusedException.class,
				() -> launch.start(launch.fakeClaude(), workspace));

			requireThat(refusal.getMessage(), "message").contains(key.toString()).contains("in a commit");
		}
	}

	/**
	 * Returns the places of a key file that a key helper names by a relative path, each with a part of the message with
	 * which a sandboxed session is refused.
	 *
	 * @return for each case, the key file relative to the project and a part of the message
	 */
	@DataProvider
	public static Object[][] relativeKeysOfSandboxed()
	{
		return new Object[][]
			{
				{"hidden.key", "so they could change what CAT reads there"},
				{"keys/hidden.key", "Move the key outside the project and name it by its full path"}
			};
	}

	/**
	 * Verifies that a session that started without a sandbox, with a key helper that names a file by its relative path,
	 * is not resumed with a sandbox, whose commands could change the copy that the helper reads.
	 *
	 * @param key     the key file relative to the project
	 * @param message a part of the refusal's message
	 * @throws IOException if a fixture cannot be created or a launch fails
	 */
	@Test(dataProvider = "relativeKeysOfSandboxed", timeOut = 60_000)
	public void refusesSandboxedResumeOfRelativeKey(String key, String message) throws IOException
	{
		try (Launch launch = new Launch();
			TestHarnessRunnerScope scope = new TestHarnessRunnerScope())
		{
			launch.slot = NestedSessionManager.newSlotId(Clock.systemUTC());
			Path workspace = Files.createDirectories(launch.root.resolve("workspace"));
			SourceHomes.secret(launch.project.resolve(key));
			Path home = SourceHomes.create(launch.root, "helper-home");
			launch.useSourceHome(scope, home, keyHelperSettings(Path.of(key)));
			startResumable(launch, workspace);

			launch.confine();
			SessionRefusedException refusal = expectThrows(SessionRefusedException.class,
				() -> launch.start(launch.fakeClaude(), workspace));

			requireThat(refusal.getMessage(), "message").contains(message);
		}
	}

	/**
	 * Verifies that a resume is refused whose login first names a key file whose content the session's project
	 * repository holds under another name.
	 *
	 * @throws IOException if a fixture cannot be created or a launch fails
	 */
	@Test(timeOut = 60_000)
	public void resumeRefusesKeyContent() throws IOException
	{
		try (Launch launch = new Launch();
			TestHarnessRunnerScope scope = new TestHarnessRunnerScope())
		{
			launch.slot = NestedSessionManager.newSlotId(Clock.systemUTC());
			Path workspace = Files.createDirectories(launch.root.resolve("workspace"));
			Files.writeString(launch.project.resolve(".gitignore"), "keys/\n");
			Path key = SourceHomes.secret(launch.project.resolve("keys/later.key"));
			Path home = SourceHomes.create(launch.root, "helper-home");
			launch.useSourceHome(scope, home,
				keyHelperSettings(SourceHomes.secret(launch.root.resolve("outside.key"))));
			Path project = startResumable(launch, workspace).resolve("project");
			Files.writeString(project.resolve("notes.txt"), Files.readString(key));
			new Git(project).run("add", "--", "notes.txt");

			launch.useSourceHome(scope, home, keyHelperSettings(key));
			SessionRefusedException refusal = expectThrows(SessionRefusedException.class,
				() -> launch.start(launch.fakeClaude(), workspace));

			requireThat(refusal.getMessage(), "message").contains(key.toString()).
				contains("holds its content in its project's repository");
		}
	}

	/**
	 * Verifies that a resume goes ahead whose login first names a key file that no commit of the session's project
	 * repository holds, because the project's {@code .gitignore} keeps it out of the start's commit.
	 *
	 * @throws IOException if a fixture cannot be created or a launch fails
	 */
	@Test(timeOut = 60_000)
	public void resumeAllowsKeyNoCommitHolds() throws IOException
	{
		try (Launch launch = new Launch();
			TestHarnessRunnerScope scope = new TestHarnessRunnerScope())
		{
			launch.slot = NestedSessionManager.newSlotId(Clock.systemUTC());
			Path workspace = Files.createDirectories(launch.root.resolve("workspace"));
			Files.writeString(launch.project.resolve(".gitignore"), "keys/\n");
			Path key = SourceHomes.secret(launch.project.resolve("keys/later.key"));
			Path home = SourceHomes.create(launch.root, "helper-home");
			launch.useSourceHome(scope, home,
				keyHelperSettings(SourceHomes.secret(launch.root.resolve("outside.key"))));
			startResumable(launch, workspace);

			launch.useSourceHome(scope, home, keyHelperSettings(key));

			launch.start(launch.fakeClaude(), workspace).close();
		}
	}

	/**
	 * Returns the ways in which a session's project repository can become unreadable.
	 *
	 * @return the ways
	 */
	@DataProvider
	public static Object[][] unreadableRepositories()
	{
		return new Object[][]
			{
				{"missing_objects"},
				{"unreadable_refs"},
				{"unreadable_head_reflog"},
				{"unreadable_reflog_behind_link"},
				{"unreadable_index"},
				{"unreadable_worktree_index"},
				{"unreadable_worktree_reflog"}
			};
	}

	/**
	 * Verifies that a resume whose login first names a key file in the project is refused when CAT cannot read the
	 * history and the indexes of the session's project repository, also when Git reports the failure only as a message
	 * or not at all.
	 *
	 * @param damage what keeps the repository from being read
	 * @throws IOException          if a fixture cannot be created or a launch fails
	 * @throws InterruptedException if the test is interrupted
	 */
	@Test(dataProvider = "unreadableRepositories", timeOut = 60_000)
	public void resumeRefusesUnreadableRepository(String damage) throws IOException, InterruptedException
	{
		try (Launch launch = new Launch();
			TestHarnessRunnerScope scope = new TestHarnessRunnerScope())
		{
			launch.slot = NestedSessionManager.newSlotId(Clock.systemUTC());
			Path workspace = Files.createDirectories(launch.root.resolve("workspace"));
			Files.writeString(launch.project.resolve(".gitignore"), "keys/\n");
			Path key = SourceHomes.secret(launch.project.resolve("keys/later.key"));
			Path home = SourceHomes.create(launch.root, "helper-home");
			launch.useSourceHome(scope, home,
				keyHelperSettings(SourceHomes.secret(launch.root.resolve("outside.key"))));
			Path repository = startResumable(launch, workspace).resolve("project/.git");
			launch.useSourceHome(scope, home, keyHelperSettings(key));
			Path project = repository.getParent();
			if (damage.startsWith("unreadable_worktree_"))
				new Git(project).run("worktree", "add", "--quiet", "--detach", "../linked");
			if (damage.equals("unreadable_reflog_behind_link"))
			{
				Path moved = Files.move(repository.resolve("logs"), repository.resolve("moved-logs"));
				Files.createSymbolicLink(repository.resolve("logs"), moved);
			}
			Path damaged = repository.resolve(switch (damage)
			{
				case "missing_objects" -> "objects";
				case "unreadable_refs" -> "refs/heads";
				case "unreadable_head_reflog", "unreadable_reflog_behind_link" -> "logs/HEAD";
				case "unreadable_index" -> "index";
				case "unreadable_worktree_index" -> "worktrees/linked/index";
				case "unreadable_worktree_reflog" -> "worktrees/linked/logs/HEAD";
				default -> throw new AssertionError(damage);
			});
			Set<PosixFilePermission> originalMode = Files.getPosixFilePermissions(damaged);
			if (damage.equals("missing_objects"))
				deleteFiles(damaged);
			else
			{
				Files.setPosixFilePermissions(damaged, Set.of());
				if (Files.isReadable(damaged))
				{
					requireThat(Files.getPosixFilePermissions(damaged), "damagedMode").isEmpty();
					throw new SkipException("This user reads what a mode grants no read access to");
				}
			}
			try
			{
				SessionRefusedException refusal = expectThrows(SessionRefusedException.class,
					() -> launch.start(launch.fakeClaude(), workspace));

				requireThat(refusal.getMessage(), "message").contains("Cannot tell").contains(key.toString()).
					contains("The session can be resumed once");
			}
			finally
			{
				Files.setPosixFilePermissions(damaged, originalMode);
			}
		}
	}

	/**
	 * Returns the places of a key file and the ways in which the session's project repository can hold it that the
	 * start's commit and the current branch do not show.
	 *
	 * @return for each case, the folder that holds the key file, {@code project} or {@code workspace}, what the
	 *   session's commands do to the repository, and the words with which the refusal says where the file is
	 */
	@DataProvider
	public static Object[][] sessionAddedKeys()
	{
		return new Object[][]
			{
				{"project", Holding.INDEX, "staged"},
				{"workspace", Holding.INDEX, "staged"},
				{"project", Holding.LINKED_INDEX, "staged"},
				{"project", Holding.UNLISTED_COMMIT, "in a commit"}
			};
	}

	/**
	 * Verifies that a resume is refused whose login first names a key file that the session's commands have since added
	 * to the project repository: staged in its index or in the index of a linked worktree, or committed in a linked
	 * worktree that the repository no longer lists.
	 *
	 * @param folder  the folder that holds the key file
	 * @param holding what the session's commands do to the repository
	 * @param where   the words with which the refusal says where the file is
	 * @throws IOException          if a fixture cannot be created or a launch fails
	 * @throws InterruptedException if the test is interrupted
	 */
	@Test(dataProvider = "sessionAddedKeys", timeOut = 60_000)
	public void resumeRefusesKeyTheSessionAdded(String folder, Holding holding, String where)
		throws IOException, InterruptedException
	{
		try (Launch launch = new Launch();
			TestHarnessRunnerScope scope = new TestHarnessRunnerScope())
		{
			launch.slot = NestedSessionManager.newSlotId(Clock.systemUTC());
			Path workspace = Files.createDirectories(launch.root.resolve("workspace"));
			Files.writeString(launch.project.resolve(".gitignore"), "keys/\n");
			Path key = SourceHomes.secret(launch.root.resolve(folder).resolve("keys/later.key"));
			Path home = SourceHomes.create(launch.root, "helper-home");
			launch.useSourceHome(scope, home,
				keyHelperSettings(SourceHomes.secret(launch.root.resolve("outside.key"))));
			Path sessionDirectory = startResumable(launch, workspace);
			GitWorkTrees.hold(sessionDirectory.resolve("project"), "keys/later.key", holding);
			// The key has changed since the session added it, so only its place shows that the repository holds it
			Files.writeString(key, "the changed key\n");

			launch.useSourceHome(scope, home, keyHelperSettings(key));
			SessionRefusedException refusal = expectThrows(SessionRefusedException.class,
				() -> launch.start(launch.fakeClaude(), workspace));

			requireThat(refusal.getMessage(), "message").contains(key.toString()).contains(where).
				contains("Start a new session");
		}
	}

	/**
	 * Returns what a resume can deny, a file or the folder that holds it, with the ways in which the session's project
	 * repository can hold the file once no copy does.
	 *
	 * @return for each case, the denied path relative to the project, what the session's commands do to the repository,
	 *   and the words with which the refusal says where the file is
	 */
	@DataProvider
	public static Object[][] namedPathsInRepository()
	{
		return new Object[][]
			{
				{"notes/private.txt", Holding.EARLIER_COMMIT, "in a commit"},
				{"notes/private.txt", Holding.INDEX, "staged"},
				{"notes", Holding.EARLIER_COMMIT, "in a commit"},
				{"notes", Holding.INDEX, "staged"},
				{"notes", Holding.LINKED_INDEX, "staged"}
			};
	}

	/**
	 * Verifies that a resume is refused whose {@code --deny-read} names a file, or a folder of a file, that the
	 * session's project repository holds in an earlier commit or in an index, although no copy of the session holds it.
	 *
	 * @param denied  the denied path, relative to the project
	 * @param holding what the session's commands do to the repository
	 * @param where   the words with which the refusal says where the file is
	 * @throws IOException          if a fixture cannot be created or a launch fails
	 * @throws InterruptedException if the test is interrupted
	 */
	@Test(dataProvider = "namedPathsInRepository", timeOut = 60_000)
	public void resumeRefusesNamedPathInRepository(String denied, Holding holding, String where)
		throws IOException, InterruptedException
	{
		try (Launch launch = new Launch())
		{
			launch.slot = NestedSessionManager.newSlotId(Clock.systemUTC());
			Path workspace = Files.createDirectories(launch.root.resolve("workspace"));
			Path sessionDirectory = startResumable(launch, workspace);
			Path project = sessionDirectory.resolve("project");
			Path own = project.resolve("notes/private.txt");
			Files.createDirectories(own.getParent());
			Files.writeString(own, "private");
			GitWorkTrees.hold(project, "notes/private.txt", holding);
			Files.delete(own);
			Files.delete(own.getParent());
			SourceHomes.secret(launch.project.resolve("notes/private.txt"));

			launch.deniedReads = List.of(launch.project.resolve(denied));
			SessionRefusedException refusal = expectThrows(SessionRefusedException.class,
				() -> launch.start(launch.fakeClaude(), workspace));

			requireThat(refusal.getMessage(), "message").contains(launch.project.resolve(denied).toString()).
				contains(where).contains("Start a new session");
		}
	}

	/**
	 * Returns what a resume can deny after a start that denied a file: the same file, or the folder that holds it.
	 *
	 * @return the denied paths, relative to the project
	 */
	@DataProvider
	public static Object[][] pathsAroundHiddenFile()
	{
		return new Object[][]{{"notes/private.txt"}, {"notes"}};
	}

	/**
	 * Verifies that a resume goes ahead whose {@code --deny-read} names a file that the start's {@code --deny-read} hid,
	 * or the folder of that file, although the session has since committed and staged its own file at that place.
	 *
	 * @param denied the path that the resume denies, relative to the project
	 * @throws IOException          if a fixture cannot be created or a launch fails
	 * @throws InterruptedException if the test is interrupted
	 */
	@Test(dataProvider = "pathsAroundHiddenFile", timeOut = 60_000)
	public void resumeKeepsNamedPathHiddenAtStart(String denied) throws IOException, InterruptedException
	{
		try (Launch launch = new Launch())
		{
			launch.slot = NestedSessionManager.newSlotId(Clock.systemUTC());
			Path workspace = Files.createDirectories(launch.root.resolve("workspace"));
			launch.deniedReads = List.of(launch.project.resolve("notes/private.txt"));
			Path sessionDirectory = startResumable(launch, workspace);
			Path project = sessionDirectory.resolve("project");
			Path own = project.resolve("notes/private.txt");
			Files.createDirectories(own.getParent());
			Files.writeString(own, "the session's own file");
			GitWorkTrees.hold(project, "notes/private.txt", Holding.EARLIER_COMMIT);
			GitWorkTrees.hold(project, "notes/private.txt", Holding.INDEX);
			Files.delete(own);
			Files.delete(own.getParent());

			launch.deniedReads = List.of(launch.project.resolve(denied));
			launch.start(launch.fakeClaude(), workspace).close();

			requireThat(new Git(project).run("show", ":notes/private.txt"), "staged").
				contains("the session's own file");
		}
	}

	/**
	 * Returns the {@code settings.json} of a home whose {@code apiKeyHelper} command prints a key file.
	 *
	 * @param key the key file that the command names
	 * @return the settings
	 */
	private static String keyHelperSettings(Path key)
	{
		return """
			{"apiKeyHelper": "cat %s"}
			""".formatted(key);
	}

	/**
	 * Changes a repository's history as a command of a session can, keeping the first commit, which holds a file,
	 * readable.
	 *
	 * @param project the repository's work tree
	 * @param file    the file, relative to the repository
	 * @param history the change: {@code nothing}, {@code delete_in_new_commit}, {@code change_in_new_commit},
	 *                {@code amend_leaving_reflog} or {@code keep_on_branch_only}
	 * @throws IOException          if the repository cannot be changed
	 * @throws InterruptedException if the test is interrupted
	 */
	private static void rewriteHistory(Path project, String file, String history)
		throws IOException, InterruptedException
	{
		Git git = GitWorkTrees.inTestRepository(project);
		switch (history)
		{
			case "nothing" ->
			{
			}
			case "delete_in_new_commit" ->
			{
				git.run("rm", "--quiet", "--", file);
				commit(git, "--message", "delete");
			}
			case "change_in_new_commit" ->
			{
				Files.writeString(project.resolve(file), "changed");
				git.run("add", "--", file);
				commit(git, "--message", "change");
			}
			case "amend_leaving_reflog" ->
			{
				git.run("rm", "--quiet", "--", file);
				commit(git, "--amend", "--allow-empty", "--message", "without the file");
			}
			case "keep_on_branch_only" ->
			{
				git.run("branch", "kept");
				git.run("rm", "--quiet", "--", file);
				commit(git, "--amend", "--allow-empty", "--message", "without the file");
				git.run("reflog", "expire", "--expire=now", "--all");
			}
			default -> throw new AssertionError(history);
		}
	}

	/**
	 * Commits a repository's staged changes with a fixed identity.
	 *
	 * @param git     the repository
	 * @param options the options of the commit
	 * @throws IOException          if the changes cannot be committed
	 * @throws InterruptedException if the test is interrupted
	 */
	private static void commit(Git git, String... options) throws IOException, InterruptedException
	{
		List<String> arguments = new ArrayList<>(List.of("-c", "user.name=test", "-c", "user.email=test@example.com",
			"-c", "commit.gpgSign=false", "commit", "--quiet"));
		arguments.addAll(List.of(options));
		git.run(arguments.toArray(String[]::new));
	}

	/**
	 * Writes the session's own file at a place in its project and records it in the project's repository.
	 *
	 * @param project the session's project
	 * @param file    the file, relative to the project
	 * @param place   {@code index} to stage the file, or {@code commit} to commit it too
	 * @return Git in the project
	 * @throws IOException          if the file cannot be written or Git fails
	 * @throws InterruptedException if the test is interrupted
	 */
	private static Git holdOwnFile(Path project, String file, String place) throws IOException, InterruptedException
	{
		Path own = project.resolve(file);
		Files.createDirectories(own.getParent());
		Files.writeString(own, "the session's own file");
		Git git = GitWorkTrees.inTestRepository(project);
		git.run("add", "--force", "--", file);
		if (place.equals("commit"))
			commit(git, "--message", "own file");
		return git;
	}

	/**
	 * Deletes every file below a folder.
	 *
	 * @param folder the folder
	 * @throws IOException if a file cannot be deleted
	 */
	private static void deleteFiles(Path folder) throws IOException
	{
		List<Path> files;
		try (Stream<Path> paths = Files.walk(folder))
		{
			files = paths.filter(Files::isRegularFile).toList();
		}
		for (Path file : files)
			Files.delete(file);
	}

	/**
	 * Verifies that a resume is refused that denies, as a login file of the requesting session's launch, a key file that
	 * the session's own {@code apiKeyHelper} command also reads and that the session's copy of the project holds.
	 *
	 * @throws IOException if a fixture cannot be created or a launch fails
	 */
	@Test(timeOut = 60_000)
	public void resumeRefusesCopiedRequesterLogin() throws IOException
	{
		try (Launch launch = new Launch();
			TestHarnessRunnerScope scope = new TestHarnessRunnerScope())
		{
			launch.slot = NestedSessionManager.newSlotId(Clock.systemUTC());
			Path workspace = Files.createDirectories(launch.root.resolve("workspace"));
			Path key = SourceHomes.secret(launch.project.resolve("keys/own.key"));
			Path home = SourceHomes.create(launch.root, "helper-home");
			String settings = """
				{"apiKeyHelper": "cat %s"}
				""";
			launch.useSourceHome(scope, home,
				settings.formatted(SourceHomes.secret(launch.root.resolve("outside.key"))));
			startResumable(launch, workspace);

			launch.useSourceHome(scope, home, settings.formatted(key));
			launch.catLoginDeniedReads = List.of(key);
			SessionRefusedException refusal = expectThrows(SessionRefusedException.class,
				() -> launch.start(launch.fakeClaude(), workspace));

			requireThat(refusal.getMessage(), "message").contains(key.toString()).contains("already holds it");
		}
	}

	/**
	 * Verifies that a resume is refused that newly denies a file outside the project and the workspace whose content the
	 * session's project repository holds.
	 *
	 * @throws IOException if a fixture cannot be created or a launch fails
	 */
	@Test(timeOut = 60_000)
	public void resumeRefusesNewlyDeniedOutsideContent() throws IOException
	{
		try (Launch launch = new Launch())
		{
			launch.slot = NestedSessionManager.newSlotId(Clock.systemUTC());
			Path workspace = Files.createDirectories(launch.root.resolve("workspace"));
			Path secret = Files.writeString(launch.root.resolve("outside.secret"), "the outside secret\n");
			Path project = startResumable(launch, workspace).resolve("project");
			Files.writeString(project.resolve("notes.txt"), Files.readString(secret));
			new Git(project).run("add", "--", "notes.txt");

			launch.deniedReads = List.of(secret);
			SessionRefusedException refusal = expectThrows(SessionRefusedException.class,
				() -> launch.start(launch.fakeClaude(), workspace));

			requireThat(refusal.getMessage(), "message").contains(secret.toString()).
				contains("holds its content in its project's repository");
		}
	}

	/**
	 * Verifies that a resume goes ahead whose denials are those of the start, with a key that the login names by a
	 * relative path and a denied folder outside the project that holds an unreadable file.
	 *
	 * @throws IOException if a fixture cannot be created or a launch fails
	 */
	@Test(timeOut = 60_000)
	public void resumeIgnoresUnreadableFileDeniedAtStart() throws IOException
	{
		try (Launch launch = new Launch();
			TestHarnessRunnerScope scope = new TestHarnessRunnerScope())
		{
			launch.slot = NestedSessionManager.newSlotId(Clock.systemUTC());
			Path workspace = Files.createDirectories(launch.root.resolve("workspace"));
			SourceHomes.secret(launch.project.resolve("keys/hidden.key"));
			Path home = SourceHomes.create(launch.root, "helper-home");
			launch.useSourceHome(scope, home, keyHelperSettings(Path.of("keys/hidden.key")));
			Path denied = Files.createDirectories(launch.root.resolve("denied"));
			Path unreadable = Files.writeString(denied.resolve("unreadable"), "content");
			Files.setPosixFilePermissions(unreadable, Set.of());
			if (Files.isReadable(unreadable))
			{
				requireThat(Files.getPosixFilePermissions(unreadable), "permissions").isEmpty();
				throw new SkipException("This user reads what a mode grants no read access to");
			}
			launch.deniedReads = List.of(denied);
			startResumable(launch, workspace);

			launch.start(launch.fakeClaude(), workspace).close();
		}
	}

	/**
	 * Verifies that a sandboxed resume is refused that denies a file outside the project whose content a session
	 * without a sandbox committed to its project repository, although that session's start named the same file: nothing
	 * kept the session from reading it.
	 *
	 * @throws IOException          if a fixture cannot be created or a launch fails
	 * @throws InterruptedException if the test is interrupted
	 */
	@Test(timeOut = 60_000)
	public void resumeRefusesDenialUnenforcedAtStart() throws IOException, InterruptedException
	{
		try (Launch launch = new Launch())
		{
			launch.slot = NestedSessionManager.newSlotId(Clock.systemUTC());
			Path workspace = Files.createDirectories(launch.root.resolve("workspace"));
			Path secret = Files.writeString(launch.root.resolve("outside.secret"), "the outside secret\n");
			launch.deniedReads = List.of(secret);
			Path project = startResumable(launch, workspace).resolve("project");
			Files.writeString(project.resolve("notes.txt"), Files.readString(secret));
			Git git = GitWorkTrees.inTestRepository(project);
			git.run("add", "--", "notes.txt");
			commit(git, "--message", "notes");

			launch.confine();
			SessionRefusedException refusal = expectThrows(SessionRefusedException.class,
				() -> launch.start(launch.fakeClaude(), workspace));

			requireThat(refusal.getMessage(), "message").contains(secret.toString()).
				contains("holds its content in its project's repository");
		}
	}

	/**
	 * Verifies that a resume is refused that denies again a file outside the project that the start denied, an earlier
	 * resume let the session read and the session then committed to its project repository.
	 *
	 * @throws IOException          if a fixture cannot be created or a launch fails
	 * @throws InterruptedException if the test is interrupted
	 */
	@Test(timeOut = 60_000)
	public void resumeSearchesFileAllowedInBetween() throws IOException, InterruptedException
	{
		try (Launch launch = new Launch())
		{
			launch.slot = NestedSessionManager.newSlotId(Clock.systemUTC());
			Path workspace = Files.createDirectories(launch.root.resolve("workspace"));
			Path secret = Files.writeString(launch.root.resolve("outside.secret"), "the outside secret\n");
			launch.confine();
			launch.deniedReads = List.of(secret);
			Path project = startResumable(launch, workspace).resolve("project");
			launch.deniedReads = List.of();
			launch.start(launch.fakeClaude(), workspace).close();
			Launch.endOwner(project.getParent());
			Files.writeString(project.resolve("notes.txt"), Files.readString(secret));
			Git git = GitWorkTrees.inTestRepository(project);
			git.run("add", "--", "notes.txt");
			commit(git, "--message", "notes");

			launch.deniedReads = List.of(secret);
			SessionRefusedException refusal = expectThrows(SessionRefusedException.class,
				() -> launch.start(launch.fakeClaude(), workspace));

			requireThat(refusal.getMessage(), "message").contains(secret.toString()).
				contains("holds its content in its project's repository");
		}
	}

	/**
	 * Verifies that a resume is refused whose settings first name a key file of the project that the session's
	 * repository holds, although the start's {@code --cat-folder-deny-read} named a folder that holds the project. A
	 * session can be given paths to read inside a folder that CAT names, so the start's record does not count it.
	 *
	 * @throws IOException          if a fixture cannot be created or a launch fails
	 * @throws InterruptedException if the test is interrupted
	 */
	@Test(timeOut = 60_000)
	public void resumeSearchesKeyUnderCatFolder() throws IOException, InterruptedException
	{
		try (Launch launch = new Launch();
			TestHarnessRunnerScope scope = new TestHarnessRunnerScope())
		{
			launch.slot = NestedSessionManager.newSlotId(Clock.systemUTC());
			Path workspace = Files.createDirectories(launch.root.resolve("workspace"));
			Path home = SourceHomes.create(launch.root, "helper-home");
			launch.useSourceHome(scope, home,
				keyHelperSettings(SourceHomes.secret(launch.root.resolve("outside.key"))));
			launch.catFolders = List.of(launch.root);
			Path project = startResumable(launch, workspace).resolve("project");
			holdOwnFile(project, "keys/late.key", "commit");
			Files.delete(project.resolve("keys/late.key"));
			Path key = SourceHomes.secret(launch.project.resolve("keys/late.key"));

			launch.useSourceHome(scope, home, keyHelperSettings(key));
			SessionRefusedException refusal = expectThrows(SessionRefusedException.class,
				() -> launch.start(launch.fakeClaude(), workspace));

			requireThat(refusal.getMessage(), "message").contains(key.toString()).contains("in a commit");
		}
	}

	/**
	 * Verifies that a resume is refused whose settings first name a key file that the session committed in its own
	 * project, although the start's {@code --deny-read} named a folder that holds the session's folder: the session
	 * reads its own folder whatever holds it.
	 *
	 * @throws IOException          if a fixture cannot be created or a launch fails
	 * @throws InterruptedException if the test is interrupted
	 */
	@Test(timeOut = 60_000)
	public void resumeSearchesOwnKeyUnderDenial() throws IOException, InterruptedException
	{
		try (Launch launch = new Launch();
			TestHarnessRunnerScope scope = new TestHarnessRunnerScope())
		{
			launch.slot = NestedSessionManager.newSlotId(Clock.systemUTC());
			Path workspace = Files.createDirectories(launch.root.resolve("workspace"));
			Path home = SourceHomes.create(launch.root, "helper-home");
			launch.useSourceHome(scope, home,
				keyHelperSettings(SourceHomes.secret(launch.root.resolve("outside.key"))));
			launch.deniedReads = List.of(Files.createDirectories(launch.results));
			Path project = startResumable(launch, workspace).resolve("project");
			holdOwnFile(project, "keys/late.key", "commit");
			Path key = project.resolve("keys/late.key");
			// A command's key file that others can read is refused for that reason alone
			Files.setPosixFilePermissions(key, PosixFilePermissions.fromString("rw-------"));
			// The key has changed since the commit, so only its place shows that the repository holds it
			Files.writeString(key, "the changed key\n");

			launch.useSourceHome(scope, home, keyHelperSettings(key));
			SessionRefusedException refusal = expectThrows(SessionRefusedException.class,
				() -> launch.start(launch.fakeClaude(), workspace));

			requireThat(refusal.getMessage(), "message").contains(key.toString()).contains("in a commit");
		}
	}

	/**
	 * Verifies that a resume that enforces read denials is refused when the session committed a file of a folder that
	 * the resume's {@code --cat-folder-deny-read} names and that the session's start, which enforced no denial, let it
	 * read.
	 *
	 * @throws IOException          if a fixture cannot be created or a launch fails
	 * @throws InterruptedException if the test is interrupted
	 */
	@Test(timeOut = 60_000)
	public void resumeSearchesContentOfCatFolder() throws IOException, InterruptedException
	{
		try (Launch launch = new Launch())
		{
			launch.slot = NestedSessionManager.newSlotId(Clock.systemUTC());
			Path workspace = Files.createDirectories(launch.root.resolve("workspace"));
			Path responses = Files.createDirectories(launch.root.resolve("responses"));
			Path answer = Files.writeString(responses.resolve("answer.txt"), "a sibling's answer\n");
			Path project = startResumable(launch, workspace).resolve("project");
			Files.writeString(project.resolve("notes.txt"), Files.readString(answer));
			Git git = GitWorkTrees.inTestRepository(project);
			git.run("add", "--", "notes.txt");
			commit(git, "--message", "notes");

			launch.confine();
			launch.catFolders = List.of(responses);
			SessionRefusedException refusal = expectThrows(SessionRefusedException.class,
				() -> launch.start(launch.fakeClaude(), workspace));

			requireThat(refusal.getMessage(), "message").contains(responses.toString()).
				contains("holds its content in its project's repository");
		}
	}

	/**
	 * Verifies that a resume with the same {@code --cat-folder-deny-read} as the start is accepted although the session
	 * committed its evidence, which lies in that folder, and the folder holds a file that cannot be read.
	 *
	 * @throws IOException          if a fixture cannot be created or a launch fails
	 * @throws InterruptedException if the test is interrupted
	 */
	@Test(timeOut = 60_000)
	public void resumeAcceptsEvidenceInCatFolder() throws IOException, InterruptedException
	{
		try (Launch launch = new Launch())
		{
			launch.slot = NestedSessionManager.newSlotId(Clock.systemUTC());
			Path workspace = Files.createDirectories(launch.root.resolve("workspace"));
			Path responses = Files.createDirectories(launch.root.resolve("responses"));
			Path evidence = Files.writeString(responses.resolve("evidence.md"), "the evidence\n");
			Path sibling = Files.writeString(responses.resolve("sibling.txt"), "a sibling's answer\n");
			Files.setPosixFilePermissions(sibling, Set.of());
			requireThat(Files.isReadable(sibling), "readable").isFalse();
			launch.catFolders = List.of(responses);
			launch.readOnlyEvidence = List.of(evidence);
			launch.confine();
			Path project = startResumable(launch, workspace).resolve("project");
			Files.writeString(project.resolve("notes.txt"), Files.readString(evidence));
			Git git = GitWorkTrees.inTestRepository(project);
			git.run("add", "--", "notes.txt");
			commit(git, "--message", "notes");

			launch.start(launch.fakeClaude(), workspace).close();
		}
	}

	/**
	 * Verifies that a resume whose {@code --cat-folder-deny-read} names the folder of the request responses is accepted
	 * although the session committed the content of a file of the resume request's own inputs.
	 *
	 * @throws IOException          if a fixture cannot be created or a launch fails
	 * @throws InterruptedException if the test is interrupted
	 */
	@Test(timeOut = 60_000)
	public void resumeSkipsRequestInputs() throws IOException, InterruptedException
	{
		try (Launch launch = new Launch())
		{
			launch.slot = NestedSessionManager.newSlotId(Clock.systemUTC());
			Path workspace = Files.createDirectories(launch.root.resolve("workspace"));
			Path response = Files.createDirectories(launch.root.resolve("responses/request"));
			Path input = Files.writeString(Files.createDirectory(response.resolve("inputs")).resolve("task.md"),
				"the request's own input\n");
			Path project = startResumable(launch, workspace).resolve("project");
			Files.writeString(project.resolve("notes.txt"), Files.readString(input));
			Git git = GitWorkTrees.inTestRepository(project);
			git.run("add", "--", "notes.txt");
			commit(git, "--message", "notes");

			launch.confine();
			launch.catFolders = List.of(launch.root.resolve("responses"));
			launch.transcript = response.resolve("transcript.jsonl");
			launch.start(launch.fakeClaude(), workspace).close();
		}
	}

	/**
	 * Returns the places of a file that the asking session's sandbox denies only at a resume.
	 *
	 * @return for each case, whether the file lies in the session's project, rather than outside it
	 */
	@DataProvider
	public static Object[][] newPolicyDenials()
	{
		return new Object[][]{{true}, {false}};
	}

	/**
	 * Verifies that a resume is refused whose asking session's sandbox newly denies reading a file: one that the session
	 * holds as the copy that its start made, or one outside the project, which CAT does not read to compare it with what
	 * the session committed to its project's repository.
	 *
	 * @param inProject indicates whether the file lies in the project, rather than outside it
	 * @throws IOException          if a fixture cannot be created or a launch fails
	 * @throws InterruptedException if the test is interrupted
	 */
	@Test(dataProvider = "newPolicyDenials", timeOut = 60_000)
	public void resumeRefusesNewPolicyDenial(boolean inProject) throws IOException, InterruptedException
	{
		try (Launch launch = new Launch())
		{
			launch.slot = NestedSessionManager.newSlotId(Clock.systemUTC());
			Path workspace = Files.createDirectories(launch.root.resolve("workspace"));
			Path folder = launch.root;
			if (inProject)
				folder = launch.project;
			Path secret = Files.writeString(folder.resolve("late.secret"), "the late secret\n");
			launch.confine();
			launch.sandboxBound = launch.boundDenying(List.of());
			Path project = startResumable(launch, workspace).resolve("project");
			if (!inProject)
			{
				Files.writeString(project.resolve("notes.txt"), Files.readString(secret));
				Git git = GitWorkTrees.inTestRepository(project);
				git.run("add", "--", "notes.txt");
				commit(git, "--message", "notes");
			}

			launch.sandboxBound = launch.boundDenying(List.of(secret));
			SessionRefusedException refusal = expectThrows(SessionRefusedException.class,
				() -> launch.start(launch.fakeClaude(), workspace));

			String held = "may not read";
			if (inProject)
				held = "already holds it in";
			requireThat(refusal.getMessage(), "message").contains(secret.toString()).contains(held);
		}
	}

	/**
	 * Verifies that a resume is accepted whose asking session's sandbox denies what it denied at the start, although
	 * the session committed the same content, and newly denies a folder in which it still allows a file that the
	 * session's project repository holds.
	 *
	 * @throws IOException          if a fixture cannot be created or a launch fails
	 * @throws InterruptedException if the test is interrupted
	 */
	@Test(timeOut = 60_000)
	public void resumeAcceptsKeptAndReallowedPolicyReads() throws IOException, InterruptedException
	{
		try (Launch launch = new Launch())
		{
			launch.slot = NestedSessionManager.newSlotId(Clock.systemUTC());
			Path workspace = Files.createDirectories(launch.root.resolve("workspace"));
			Path kept = Files.writeString(launch.root.resolve("kept.secret"), "the kept secret\n");
			Path folder = Files.createDirectories(launch.project.resolve("data"));
			Path allowed = Files.writeString(folder.resolve("allowed.txt"), "the allowed data\n");
			launch.confine();
			launch.sandboxBound = launch.boundDenying(List.of(kept));
			Path project = startResumable(launch, workspace).resolve("project");
			Files.writeString(project.resolve("notes.txt"), Files.readString(kept));
			Git git = GitWorkTrees.inTestRepository(project);
			git.run("add", "--", "notes.txt");
			commit(git, "--message", "notes");

			launch.sandboxBound = new ChildPolicy(List.of(launch.root), List.of(), List.of(kept, folder),
				List.of(allowed), Set.of(Launch.GATEWAY_HOST), false);
			launch.start(launch.fakeClaude(), workspace).close();
		}
	}

	/**
	 * Returns the ways in which a resume can name a file that the asking session's sandbox denies it reading.
	 *
	 * @return for each case, whether CAT's {@code --cat-deny-read} names the file too
	 */
	@DataProvider
	public static Object[][] unreadableByRequester()
	{
		return new Object[][]{{false}, {true}};
	}

	/**
	 * Verifies that a resume is refused with one message, whether or not the session's project repository holds the
	 * file's content, that denies a file which the asking session's sandbox denies reading and which the record of what
	 * the start denied no longer lists, so that the outcome tells nothing about the file.
	 *
	 * @param namedByCat indicates whether CAT's {@code --cat-deny-read} names the file too
	 * @throws IOException          if a fixture cannot be created or a launch fails
	 * @throws InterruptedException if the test is interrupted
	 */
	@Test(dataProvider = "unreadableByRequester", timeOut = 60_000)
	public void resumeNeverComparesUnreadableContent(boolean namedByCat)
		throws IOException, InterruptedException
	{
		try (Launch launch = new Launch())
		{
			launch.slot = NestedSessionManager.newSlotId(Clock.systemUTC());
			Path workspace = Files.createDirectories(launch.root.resolve("workspace"));
			Path secret = Files.writeString(launch.root.resolve("outside.secret"), "the outside secret\n");
			launch.confine();
			launch.sandboxBound = launch.boundDenying(List.of(secret));
			Path session = startResumable(launch, workspace);
			removeFromRecord(session, secret);
			if (namedByCat)
				launch.catDeniedReads = List.of(secret);

			SessionRefusedException withoutContent = expectThrows(SessionRefusedException.class,
				() -> launch.start(launch.fakeClaude(), workspace));

			Path project = session.resolve("project");
			Files.writeString(project.resolve("notes.txt"), Files.readString(secret));
			Git git = GitWorkTrees.inTestRepository(project);
			git.run("add", "--", "notes.txt");
			commit(git, "--message", "notes");

			SessionRefusedException withContent = expectThrows(SessionRefusedException.class,
				() -> launch.start(launch.fakeClaude(), workspace));

			requireThat(withContent.getMessage(), "withContent").isEqualTo(withoutContent.getMessage()).
				contains(secret.toString()).contains("may not read");
		}
	}

	/**
	 * Removes a file from the record of what every launch of a session denied it reading.
	 *
	 * @param session the session's folder
	 * @param file    the file
	 * @throws IOException if the record cannot be rewritten
	 */
	private static void removeFromRecord(Path session, Path file) throws IOException
	{
		Path record = session.resolve("control/denied-reads.json");
		JsonMapper json = JsonMapper.builder().build();
		ObjectNode content = (ObjectNode) json.readTree(Files.readString(record));
		String removed = file.toRealPath().toString();
		for (String name : List.of("paths", "hidden_paths"))
		{
			List<String> kept = content.path(name).valueStream().map(JsonNode::stringValue).
				filter(path -> !path.equals(removed)).toList();
			requireThat(kept.size(), "kept.size()").isEqualTo(content.path(name).size() - 1);
			ArrayNode paths = content.putArray(name);
			kept.forEach(paths::add);
		}
		Files.writeString(record, json.writeValueAsString(content));
	}

	/**
	 * Returns the ways in which a resume can name what a folder holds that is hidden from the session that asks for it.
	 *
	 * @return for each case, whether {@code --cat-deny-read} names the folder, rather than the file in it
	 */
	@DataProvider
	public static Object[][] hiddenFromRequester()
	{
		return new Object[][]{{false}, {true}};
	}

	/**
	 * Verifies that a resume that names a file in a folder that CAT's {@code --cat-folder-deny-read} names, and that the
	 * asking session's sandbox denies reading, is refused with one message, whether or not the session's project
	 * repository holds the file's content, so that the asking session cannot test a guess of it.
	 *
	 * @param namesWholeFolder indicates whether {@code --cat-deny-read} names the folder, rather than the file in it
	 * @throws IOException          if a fixture cannot be created or a launch fails
	 * @throws InterruptedException if the test is interrupted
	 */
	@Test(dataProvider = "hiddenFromRequester", timeOut = 60_000)
	public void resumeRefusesGuessOfHiddenFile(boolean namesWholeFolder) throws IOException, InterruptedException
	{
		try (Launch launch = new Launch())
		{
			launch.slot = NestedSessionManager.newSlotId(Clock.systemUTC());
			Path workspace = Files.createDirectories(launch.root.resolve("workspace"));
			Path hidden = Files.createDirectories(launch.root.resolve("responses"));
			Path guessed = Files.writeString(hidden.resolve("guess.txt"), "the hidden answer\n");
			launch.confine();
			launch.sandboxBound = launch.boundDenying(List.of());
			Path project = startResumable(launch, workspace).resolve("project");
			// The sandbox comes to deny the folder only now, so the resume newly denies it
			launch.sandboxBound = launch.boundDenying(List.of(hidden));
			Path named = guessed;
			if (namesWholeFolder)
				named = hidden;
			launch.catDeniedReads = List.of(named);
			launch.catFolders = List.of(hidden);

			SessionRefusedException wrongGuess = expectThrows(SessionRefusedException.class,
				() -> launch.start(launch.fakeClaude(), workspace));

			commitNotes(project, Files.readString(guessed));
			SessionRefusedException rightGuess = expectThrows(SessionRefusedException.class,
				() -> launch.start(launch.fakeClaude(), workspace));

			requireThat(rightGuess.getMessage(), "rightGuess").isEqualTo(wrongGuess.getMessage()).
				contains(named.toString()).contains("may not read");
		}
	}

	/**
	 * Verifies that a resume is accepted whose asking session is confined to its own folder and denied the folder of all
	 * requested sessions, and whose {@code --cat-folder-deny-read} names a folder there that the start did not name,
	 * although the session's project repository holds the content of a file of that folder, which CAT neither reads nor
	 * compares.
	 *
	 * @throws IOException          if a fixture cannot be created or a launch fails
	 * @throws InterruptedException if the test is interrupted
	 */
	@Test(timeOut = 60_000)
	public void resumeSkipsNewHiddenCatFolder() throws IOException, InterruptedException
	{
		try (Launch launch = new Launch())
		{
			launch.slot = NestedSessionManager.newSlotId(Clock.systemUTC());
			Path workspace = Files.createDirectories(launch.root.resolve("workspace"));
			Path nested = Files.createDirectories(launch.root.resolve(".cat/nested"));
			Path own = Files.createDirectories(nested.resolve("claude/requester/session"));
			Path responses = nested.resolve("claude/server/responses");
			launch.confine();
			launch.sandboxBound = launch.boundDenying(List.of(nested)).confinedTo(List.of(own));
			launch.catFolders = List.of(Files.createDirectories(responses.resolve("first")));
			Path project = startResumable(launch, workspace).resolve("project");
			Path second = Files.createDirectories(responses.resolve("second"));
			Path answer = Files.writeString(second.resolve("answer.txt"), "a sibling's answer\n");
			commitNotes(project, Files.readString(answer));

			launch.catFolders = List.of(second);
			launch.start(launch.fakeClaude(), workspace).close();
		}
	}

	/**
	 * Verifies that a resume that newly denies the folder of all requested sessions, which holds the asking session's own
	 * folder, compares the files of that own folder with the session's project repository: the asking session's sandbox
	 * opens its own folder, although the session's policy lists the denial.
	 *
	 * @throws IOException          if a fixture cannot be created or a launch fails
	 * @throws InterruptedException if the test is interrupted
	 */
	@Test(timeOut = 60_000)
	public void resumeSearchesRequesterFolderFile() throws IOException, InterruptedException
	{
		try (Launch launch = new Launch())
		{
			launch.slot = NestedSessionManager.newSlotId(Clock.systemUTC());
			Path workspace = Files.createDirectories(launch.root.resolve("workspace"));
			Path nested = Files.createDirectories(launch.root.resolve(".cat/nested"));
			Path own = Files.createDirectories(nested.resolve("claude/requester/session"));
			Path notes = Files.writeString(own.resolve("notes.txt"), "the requester's own notes\n");
			launch.confine();
			launch.sandboxBound = launch.boundDenying(List.of(nested)).confinedTo(List.of(own));
			Path session = startResumable(launch, workspace);
			removeFromRecord(session, nested);

			launch.start(launch.fakeClaude(), workspace).close();
			Launch.endOwner(session);

			commitNotes(session.resolve("project"), Files.readString(notes));
			SessionRefusedException refusal = expectThrows(SessionRefusedException.class,
				() -> launch.start(launch.fakeClaude(), workspace));

			requireThat(refusal.getMessage(), "message").contains("holds its content in its project's repository");
		}
	}

	/**
	 * Commits a file with some content to a session's project repository.
	 *
	 * @param project the session's project folder
	 * @param content the file's content
	 * @throws IOException          if the file cannot be written or Git fails
	 * @throws InterruptedException if the test is interrupted
	 */
	private static void commitNotes(Path project, String content) throws IOException, InterruptedException
	{
		Files.writeString(project.resolve("notes.txt"), content);
		Git git = GitWorkTrees.inTestRepository(project);
		git.run("add", "--", "notes.txt");
		commit(git, "--message", "notes");
	}

	/**
	 * Returns the ways in which the record of what a session's start denied can be lost.
	 *
	 * @return for each case, whether the record is deleted, rather than overwritten with text that is not a record
	 */
	@DataProvider
	public static Object[][] lostStartRecords()
	{
		return new Object[][]{{true}, {false}};
	}

	/**
	 * Verifies that a resume is refused that denies a file outside the project whose content the session's project
	 * repository holds, when the record of what the start denied is missing or cannot be read, although the start named
	 * the same file and kept the session from reading it.
	 *
	 * @param deleted indicates whether the record is deleted, rather than overwritten with text that is not a record
	 * @throws IOException          if a fixture cannot be created or a launch fails
	 * @throws InterruptedException if the test is interrupted
	 */
	@Test(dataProvider = "lostStartRecords", timeOut = 60_000)
	public void resumeSearchesWithoutStartRecord(boolean deleted) throws IOException, InterruptedException
	{
		try (Launch launch = new Launch())
		{
			launch.slot = NestedSessionManager.newSlotId(Clock.systemUTC());
			Path workspace = Files.createDirectories(launch.root.resolve("workspace"));
			Path secret = Files.writeString(launch.root.resolve("outside.secret"), "the outside secret\n");
			launch.deniedReads = List.of(secret);
			launch.confine();
			Path session = startResumable(launch, workspace);
			Path project = session.resolve("project");
			Files.writeString(project.resolve("notes.txt"), Files.readString(secret));
			Git git = GitWorkTrees.inTestRepository(project);
			git.run("add", "--", "notes.txt");
			commit(git, "--message", "notes");
			Path record = session.resolve("control/denied-reads.json");
			if (deleted)
				Files.delete(record);
			else
				Files.writeString(record, "not a record");

			SessionRefusedException refusal = expectThrows(SessionRefusedException.class,
				() -> launch.start(launch.fakeClaude(), workspace));

			requireThat(refusal.getMessage(), "message").contains(secret.toString()).
				contains("holds its content in its project's repository");
		}
	}

	/**
	 * Verifies that a resume is refused that denies a file of the session's project that the start left out of the
	 * project but that the workspace supplied.
	 *
	 * @throws IOException if a fixture cannot be created or a launch fails
	 */
	@Test(timeOut = 60_000)
	public void resumeRefusesWorkspaceFileAtDeniedPlace() throws IOException
	{
		try (Launch launch = new Launch())
		{
			launch.slot = NestedSessionManager.newSlotId(Clock.systemUTC());
			Path workspace = Files.createDirectories(launch.root.resolve("workspace"));
			Files.writeString(launch.project.resolve("x"), "the project's x\n");
			Files.writeString(workspace.resolve("x"), "the workspace's x\n");
			launch.deniedReads = List.of(launch.project.resolve("x"));
			Path sessionFile = startResumable(launch, workspace).resolve("project/x");
			requireThat(Files.readString(sessionFile), "sessionFile").isEqualTo("the workspace's x\n");

			// The file has changed since the start, so only its place shows that the repository holds it
			Files.writeString(sessionFile, "changed since the start\n");
			launch.deniedReads = List.of(sessionFile);
			SessionRefusedException refusal = expectThrows(SessionRefusedException.class,
				() -> launch.start(launch.fakeClaude(), workspace));

			requireThat(refusal.getMessage(), "message").contains(sessionFile.toString()).contains("in a commit");
		}
	}

	/**
	 * Verifies that a folder which the start left out of the project's copy, and to which the workspace supplied a file,
	 * is judged file by file: a file that the session created there does not count, and the workspace's file does.
	 *
	 * @throws IOException          if a fixture cannot be created or a launch fails
	 * @throws InterruptedException if the test is interrupted
	 */
	@Test(timeOut = 60_000)
	public void resumeDecidesPerFileInLeftOutFolder() throws IOException, InterruptedException
	{
		try (Launch launch = new Launch())
		{
			launch.slot = NestedSessionManager.newSlotId(Clock.systemUTC());
			Path workspace = Files.createDirectories(launch.root.resolve("workspace"));
			Path left = Files.createDirectories(launch.project.resolve("d"));
			Files.writeString(left.resolve("other"), "the project's file\n");
			Files.writeString(Files.createDirectories(workspace.resolve("d")).resolve("y"), "the workspace's file\n");
			launch.deniedReads = List.of(left);
			Path project = startResumable(launch, workspace).resolve("project");
			holdOwnFile(project, "d/x", "commit");

			launch.deniedReads = List.of(project.resolve("d/x"));
			launch.start(launch.fakeClaude(), workspace).close();
			Launch.endOwner(project.getParent());

			Path supplied = project.resolve("d/y");
			launch.deniedReads = List.of(supplied);
			SessionRefusedException refusal = expectThrows(SessionRefusedException.class,
				() -> launch.start(launch.fakeClaude(), workspace));

			requireThat(refusal.getMessage(), "message").contains(supplied.toString()).contains("project's repository");
		}
	}

	/**
	 * Returns who denies a login file that only a resume's launch names.
	 *
	 * @return {@code requester} for a login file of the requesting session, and {@code runner} for one that the
	 *   resuming runner denies itself
	 */
	@DataProvider
	public static Object[][] loginFileOwners()
	{
		return new Object[][]{{"requester"}, {"runner"}};
	}

	/**
	 * Verifies that a resume is refused whose launch first denies a login file that a commit of the session's project
	 * repository holds at that file's place, although no copy of the session holds it.
	 *
	 * @param owner who denies the login file
	 * @throws IOException if a fixture cannot be created or a launch fails
	 */
	@Test(dataProvider = "loginFileOwners", timeOut = 60_000)
	public void resumeRefusesCommittedCatLoginFile(String owner) throws IOException
	{
		try (Launch launch = new Launch())
		{
			launch.slot = NestedSessionManager.newSlotId(Clock.systemUTC());
			Path workspace = Files.createDirectories(launch.root.resolve("workspace"));
			Path project = startResumable(launch, workspace).resolve("project");
			Path own = project.resolve("keys/later.key");
			Files.createDirectories(own.getParent());
			Files.writeString(own, "the session's own file");
			GitWorkTrees.hold(project, "keys/later.key", Holding.EARLIER_COMMIT);
			Files.delete(own);
			Files.delete(own.getParent());
			Path login = SourceHomes.secret(launch.project.resolve("keys/later.key"));

			if (owner.equals("requester"))
				launch.catLoginDeniedReads = List.of(login);
			else
				launch.runnerLoginFiles = List.of(login);
			SessionRefusedException refusal = expectThrows(SessionRefusedException.class,
				() -> launch.start(launch.fakeClaude(), workspace));

			requireThat(refusal.getMessage(), "message").contains(login.toString()).contains("in a commit");
		}
	}

	/**
	 * Verifies that a resume is refused when the session has committed what a login file holds that did not exist when
	 * the session started: the start did not deny that file, so the session could read it.
	 *
	 * @throws IOException if a fixture cannot be created or a launch fails
	 */
	@Test(timeOut = 60_000)
	public void resumeRefusesLoginCreatedAfterStart() throws IOException
	{
		try (Launch launch = new Launch())
		{
			launch.slot = NestedSessionManager.newSlotId(Clock.systemUTC());
			Path workspace = Files.createDirectories(launch.root.resolve("workspace"));
			Path project = startResumable(launch, workspace).resolve("project");
			Path login = SourceHomes.secret(launch.runnerHome.resolve(".claude/.credentials.json"));
			Files.copy(login, project.resolve("notes.txt"));
			GitWorkTrees.hold(project, "notes.txt", Holding.EARLIER_COMMIT);
			Files.delete(project.resolve("notes.txt"));

			SessionRefusedException refusal = expectThrows(SessionRefusedException.class,
				() -> launch.start(launch.fakeClaude(), workspace));

			requireThat(refusal.getMessage(), "message").contains(login.toString()).contains("holds its content");
		}
	}

	/**
	 * Returns when the file appears that a launch names as unreadable while no file is there.
	 *
	 * @return {@code never} for a file that stays absent, and {@code after start} for one that is created while the
	 *   session runs
	 */
	@DataProvider
	public static Object[][] absentFileAppearances()
	{
		return new Object[][]{{"never"}, {"after start"}};
	}

	/**
	 * Verifies that a resume goes ahead that names the same unreadable path as the start, although no file was there at
	 * the start: Claude Code's sandbox denies a named path whether or not a file is there. The resume therefore denies
	 * nothing new and runs no search of the repository of the session's project, which a search would refuse here.
	 *
	 * @param appearance when the file appears
	 * @throws IOException          if a fixture cannot be created or a launch fails
	 * @throws InterruptedException if the test is interrupted
	 */
	@Test(dataProvider = "absentFileAppearances", timeOut = 60_000)
	public void resumeKeepsDenialOfAbsentFile(String appearance) throws IOException, InterruptedException
	{
		try (Launch launch = new Launch())
		{
			launch.confine();
			launch.slot = NestedSessionManager.newSlotId(Clock.systemUTC());
			Path workspace = Files.createDirectories(launch.root.resolve("workspace"));
			Path named = launch.root.resolve("later.key");
			launch.deniedReads = List.of(named);
			Path project = startResumable(launch, workspace).resolve("project");
			// A search refuses a repository that has a link below its .git folder
			Files.createSymbolicLink(project.resolve(".git/planted"), launch.root);
			if (appearance.equals("after start"))
				SourceHomes.secret(named);

			launch.start(launch.fakeClaude(), workspace).close();
		}
	}

	/**
	 * Verifies that a requested session is refused whose {@code apiKeyHelper} command reads by a relative path in its
	 * project a login file that its requester's launch denies: the helper would read the copy in the session's project,
	 * which never holds that file.
	 *
	 * @throws IOException if a fixture cannot be created, or the request or the launch fails
	 */
	@Test(timeOut = 60_000)
	public void requestedSessionRefusesRequesterKey() throws IOException
	{
		try (Launch launch = new Launch())
		{
			launch.confine();
			Path project = launch.root.resolve("requested-project");
			Path key = SourceHomes.secret(project.resolve("key.txt"));
			Path workspace = Files.createDirectories(launch.root.resolve("requested-workspace"));
			launch.requesterLoginFiles = List.of(key);
			Path sourceHome = SourceHomes.create(launch.root, "requested-home");
			SourceHomes.settings(sourceHome, """
				{"apiKeyHelper": "cat key.txt"}
				""");
			List<String> requested = launch.requestedLaunch(false, List.of(), project, workspace, List.of());

			SessionRefusedException refusal = expectThrows(SessionRefusedException.class,
				() -> launch.serveRequested(requested, sourceHome));

			requireThat(refusal.getMessage(), "message").contains("reads its key from").
				contains("a login or key file of the session that requests this one").doesNotContain("--deny-read");
		}
	}

	/**
	 * Verifies that a start whose only {@code --deny-read} names a file outside the project and the workspace leaves out
	 * the history of a repository in a folder of the project.
	 *
	 * @throws IOException if a fixture cannot be created or a launch fails
	 */
	@Test(timeOut = 60_000)
	public void startLeavesOutHistoryOfOutsideDenial() throws IOException
	{
		try (Launch launch = new Launch())
		{
			launch.confine();
			launch.slot = NestedSessionManager.newSlotId(Clock.systemUTC());
			Path workspace = Files.createDirectories(launch.root.resolve("workspace"));
			writeRepository(launch.project.resolve("lib"), "kept.txt", "kept");
			launch.deniedReads = List.of(Files.writeString(launch.root.resolve("outside.txt"), "outside"));

			Path sessionDirectory = startResumable(launch, workspace);

			Path library = sessionDirectory.resolve("project/lib");
			requireThat(Files.exists(library.resolve(".git")), "gitExists").isFalse();
			requireThat(Files.readString(library.resolve("kept.txt")), "kept").isEqualTo("kept");
		}
	}

	/**
	 * Verifies that a session neither starts nor resumes when the launch denies reading a key file that its
	 * {@code apiKeyHelper} command names by a relative path in the project: the helper reads the copy in the session's
	 * project, which never holds a denied file.
	 *
	 * @throws IOException if a fixture cannot be created or a launch fails
	 */
	@Test(timeOut = 60_000)
	public void refusesDeniedKeyOfHelper() throws IOException
	{
		try (Launch launch = new Launch();
			TestHarnessRunnerScope scope = new TestHarnessRunnerScope())
		{
			launch.slot = NestedSessionManager.newSlotId(Clock.systemUTC());
			Path workspace = Files.createDirectories(launch.root.resolve("workspace"));
			Path key = SourceHomes.secret(launch.project.resolve("api.key"));
			Path home = SourceHomes.create(launch.root, "helper-home");
			SourceHomes.settings(home, """
				{"apiKeyHelper": "cat api.key"}
				""");
			launch.isolatedHome = true;
			launch.sourceAuthentication = ClaudeAuthentication.read(scope.json(),
				new AuthenticationOptions(Optional.of(home), false), Map.of("PATH", System.getenv("PATH")),
				Platform.current(), SourceHomes.PLUGIN).
				withTrustedHelper(scope.json(), List.of(), List.of(launch.project));
			launch.deniedReads = List.of(key);

			SessionRefusedException start = expectThrows(SessionRefusedException.class,
				() -> launch.start(launch.fakeClaude(), workspace));
			launch.deniedReads = List.of();
			startResumable(launch, workspace);
			launch.deniedReads = List.of(key);
			SessionRefusedException resume = expectThrows(SessionRefusedException.class,
				() -> launch.start(launch.fakeClaude(), workspace));

			for (SessionRefusedException refusal : List.of(start, resume))
				requireThat(refusal.getMessage(), "message").contains(key.toString()).contains("--deny-read");
		}
	}

	/**
	 * Verifies that a session neither starts nor resumes when the launch denies reading all of the project, of the
	 * workspace or of a folder that holds them, while a denial that only CAT's own options name does not refuse it.
	 *
	 * @throws IOException if a fixture cannot be created or a launch fails
	 */
	@Test(timeOut = 60_000)
	public void refusesDeniedSourceFolders() throws IOException
	{
		try (Launch launch = new Launch())
		{
			launch.slot = NestedSessionManager.newSlotId(Clock.systemUTC());
			Path workspace = Files.createDirectories(launch.root.resolve("workspace"));
			List<Path> folders = List.of(launch.project, workspace, launch.root);
			for (Path folder : folders)
			{
				launch.deniedReads = List.of(folder);
				SessionRefusedException refusal = expectThrows(SessionRefusedException.class,
					() -> launch.start(launch.fakeClaude(), workspace));
				requireThat(refusal.getMessage(), "message").contains(folder.toString()).contains("all of the folder");
			}
			launch.deniedReads = List.of();
			launch.catDeniedReads = List.of(launch.project);
			startResumable(launch, workspace);
			launch.start(launch.fakeClaude(), workspace).close();
			for (Path folder : folders)
			{
				launch.deniedReads = List.of(folder);
				SessionRefusedException refusal = expectThrows(SessionRefusedException.class,
					() -> launch.start(launch.fakeClaude(), workspace));
				requireThat(refusal.getMessage(), "message").contains(folder.toString()).contains("all of the folder");
			}
		}
	}

	/**
	 * Verifies that the copies of a session's project leave out a file that only CAT's own option
	 * {@code --cat-deny-read} names.
	 *
	 * @throws IOException if a fixture cannot be created or a launch fails
	 */
	@Test(timeOut = 60_000)
	public void leavesOutFileThatCatDenies() throws IOException
	{
		try (Launch launch = new Launch())
		{
			launch.slot = NestedSessionManager.newSlotId(Clock.systemUTC());
			Path workspace = Files.createDirectories(launch.root.resolve("workspace"));
			Path key = Files.writeString(launch.project.resolve("cat-key.txt"), "key");
			Files.writeString(launch.project.resolve("kept.txt"), "kept");
			launch.catDeniedReads = List.of(key);

			try (LiveNestedSession session = launch.start(launch.fakeClaude(), workspace))
			{
				for (String folder : List.of("project", "initial-project"))
				{
					Path copy = session.nestedSession().directory().resolve(folder);
					requireThat(Files.exists(copy.resolve("cat-key.txt")), "copied").isFalse();
					requireThat(Files.exists(copy.resolve("kept.txt")), "kept").isTrue();
				}
			}
		}
	}

	/**
	 * Verifies that a resume may add denials of paths that the session's copies do not hold: a file that the project
	 * gained after the start, a path that names nothing, and a file outside the project and the workspace.
	 *
	 * @throws IOException if a fixture cannot be created or a launch fails
	 */
	@Test(timeOut = 60_000)
	public void resumeAcceptsDenialOfUncopiedPaths() throws IOException
	{
		try (Launch launch = new Launch())
		{
			launch.confine();
			launch.slot = NestedSessionManager.newSlotId(Clock.systemUTC());
			Path workspace = Files.createDirectories(launch.root.resolve("workspace"));
			startResumable(launch, workspace);
			launch.deniedReads = List.of(Files.writeString(launch.project.resolve("later.txt"), "later"),
				workspace.resolve("missing.txt"), Files.writeString(launch.root.resolve("outside.txt"), "outside"));

			launch.start(launch.fakeClaude(), workspace).close();
		}
	}

	/**
	 * Verifies that a resumed sandboxed session reads neither through its sandbox nor through its file tools a copy
	 * that an earlier resume hid, also when the source's settings no longer name the copied file and the file no longer
	 * exists, and that its project holds no copy of a login file of the source home that an earlier launch left.
	 *
	 * @throws IOException          if a fixture cannot be created
	 * @throws InterruptedException if the test is interrupted
	 */
	@Test
	public void resumeDeniesCopiesOfRemovedKeys() throws IOException, InterruptedException
	{
		try (Launch launch = new Launch();
			TestHarnessRunnerScope scope = new TestHarnessRunnerScope())
		{
			launch.confine();
			launch.slot = NestedSessionManager.newSlotId(Clock.systemUTC());
			Path sourceHome = SourceHomes.create(launch.project, "agent-home");
			Path projectKey = SourceHomes.secret(launch.project.resolve("keys/later.key"));
			// A resume that names a key that the repository's history holds is refused, so no commit holds this one
			Files.writeString(launch.project.resolve(".gitignore"), "keys/\n");
			String outsideHelper = """
				{"apiKeyHelper": "cat %s"}
				""".formatted(SourceHomes.secret(launch.root.resolve("keys/helper.key")));
			launch.useSourceHome(scope, sourceHome, outsideHelper);
			Path sessionDirectory;
			try (LiveNestedSession session = launch.start(launch.fakeClaude()))
			{
				launch.manager.recordHarnessSession(session.nestedSession(), HARNESS_SESSION);
				sessionDirectory = session.nestedSession().directory();
			}
			Launch.endOwner(sessionDirectory);
			launch.resumedSession = HARNESS_SESSION;
			// This resume finds the copy that the start kept of a file that the helper had not named until then
			launch.useSourceHome(scope, sourceHome, """
				{"apiKeyHelper": "cat %s"}
				""".formatted(projectKey));
			launch.start(launch.fakeClaude()).close();
			Launch.endOwner(sessionDirectory);
			Files.delete(projectKey);
			SourceHomes.storedLogin(sourceHome);
			launch.useSourceHome(scope, sourceHome, """
				{"env": {"ANTHROPIC_AUTH_TOKEN": "%s"}}
				""".formatted(SourceHomes.SECRET));
			List<String> loginFiles = List.of("agent-home/.claude/.credentials.json",
				"agent-home/.claude/settings.json");
			leaveCopies(sessionDirectory, launch.project, loginFiles);

			try (LiveNestedSession session = launch.start(launch.fakeClaude()))
			{
				JsonNode settings = scope.json().readTree(launch.settings(session));
				Path project = sessionDirectory.resolve("project");
				Path copy = project.resolve("keys/later.key");
				requireThat(strings(settings.path("sandbox").path("filesystem").path("denyRead")), "denyRead").
					contains(copy.toString());
				requireThat(strings(settings.path("permissions").path("deny")), "deny").contains("Read(/" + copy + ")");
				for (String file : loginFiles)
					requireNoCopy(project, file);
			}
		}
	}

	/**
	 * Returns the ways in which a harness home can hold a login, beside its {@code .credentials.json}. Each
	 * {@code %1$s} of a content stands for the model host and each {@code %2$s} for a secret.
	 *
	 * @return for each way, the files that the home holds, by name, with their content
	 */
	@DataProvider
	public static Object[][] harnessLogins()
	{
		String hostOnly = """
			{"env": {"ANTHROPIC_BASE_URL": "https://%1$s/v1"}}
			""";
		return new Object[][]
		{
			// A token of Anthropic's own in the settings
			{Map.of("settings.json", """
				{"env": {"ANTHROPIC_BASE_URL": "https://%1$s/v1", "ANTHROPIC_AUTH_TOKEN": "%2$s"}}
				""")},
			// A credential of another provider in the settings
			{Map.of("settings.json", """
				{"env": {"ANTHROPIC_BASE_URL": "https://%1$s/v1", "AWS_BEARER_TOKEN_BEDROCK": "%2$s"}}
				""")},
			// Keys in the other files that Claude Code reads
			{Map.of("settings.json", hostOnly, ".claude.json", """
				{"primaryApiKey": "%2$s"}
				""", "settings.local.json", """
				{"env": {"AWS_SECRET_ACCESS_KEY": "%2$s"}}
				""")}
		};
	}

	/**
	 * Verifies that a session of a harness home that lies in the project has in its project no copy of a file of the home
	 * that can hold a login, whatever the file holds, neither at its start nor after a resume that finds copies which an
	 * earlier launch left. No commit of its project holds them, another file of the home stays, and its Claude Code
	 * takes the login from the harness home.
	 *
	 * @param logins the files of the home that hold a login, beside its {@code .credentials.json}, with their content
	 * @throws IOException          if a fixture cannot be created or a launch fails
	 * @throws InterruptedException if the test is interrupted
	 */
	@Test(dataProvider = "harnessLogins")
	public void keepsNoCopyOfHarnessLogin(Map<String, String> logins) throws IOException, InterruptedException
	{
		try (Launch launch = new Launch())
		{
			launch.slot = NestedSessionManager.newSlotId(Clock.systemUTC());
			launch.home = Files.move(launch.home, launch.project.resolve("agent-home"));
			List<String> loginFiles = new ArrayList<>(List.of("agent-home/.credentials.json"));
			// Claude Code keeps earlier versions of its .claude.json, which can hold API keys, in backups/
			for (String backup : List.of("agent-home/backups/.claude.json.backup.1767225600000",
				"agent-home/backups/.claude.json.corrupted.1767225600000"))
			{
				SourceHomes.secret(launch.project.resolve(backup));
				loginFiles.add(backup);
			}
			for (Map.Entry<String, String> login : logins.entrySet())
			{
				Files.writeString(launch.home.resolve(login.getKey()),
					login.getValue().formatted(Launch.GATEWAY_HOST, SourceHomes.SECRET));
				loginFiles.add("agent-home/" + login.getKey());
			}
			Path sessionDirectory;
			try (LiveNestedSession session = launch.start(launch.fakeClaude()))
			{
				launch.manager.recordHarnessSession(session.nestedSession(), HARNESS_SESSION);
				sessionDirectory = session.nestedSession().directory();
				Path project = sessionDirectory.resolve("project");
				for (String file : loginFiles)
					requireNoCopy(project, file);
				requireThat(Files.readString(project.resolve("agent-home/marker")), "otherFile").isEqualTo("kept");
			}
			requireThat(Files.readString(launch.configurationLog), "configurationDirectory").
				isEqualTo(launch.home + "\n");
			Launch.endOwner(sessionDirectory);
			leaveCopies(sessionDirectory, launch.project, loginFiles);
			Files.delete(launch.configurationLog);
			launch.resumedSession = HARNESS_SESSION;

			try (LiveNestedSession session = launch.start(launch.fakeClaude()))
			{
				for (String file : loginFiles)
					requireNoCopy(session.nestedSession().directory().resolve("project"), file);
			}
			requireThat(Files.readString(launch.configurationLog), "configurationDirectory").
				isEqualTo(launch.home + "\n");
		}
	}

	/**
	 * Verifies that a sandboxed session whose source home lies in the project has in its project no copy of a file of
	 * that home that can hold a login of either harness, whatever the file holds, and that it can read such a file
	 * neither through its sandbox nor through its file tools where it is.
	 *
	 * @throws IOException          if a fixture cannot be created or the launch fails
	 * @throws InterruptedException if the test is interrupted
	 */
	@Test
	public void keepsNoCopyOfSourceLogins() throws IOException, InterruptedException
	{
		try (Launch launch = new Launch();
			TestHarnessRunnerScope scope = new TestHarnessRunnerScope())
		{
			launch.confine();
			Path sourceHome = SourceHomes.create(launch.project, "agent-home");
			Files.writeString(sourceHome.resolve("marker"), "kept");
			List<String> loginFiles = List.of(".claude/.credentials.json", ".claude/settings.json",
				".claude/settings.local.json", ".claude/.claude.json", ".claude.json", ".codex/auth.json",
				".codex/config.toml", ".codex/secrets/codex_auth.age", ".cat/claude/.credentials.json");
			for (String file : loginFiles)
				SourceHomes.secret(sourceHome.resolve(file));
			SourceHomes.storedLogin(sourceHome);
			SourceHomes.catCredential(sourceHome, SourceHomes.SETUP_TOKEN);
			String backup = ".claude/backups/.claude.json.backup.1767225600000";
			SourceHomes.secret(sourceHome.resolve(backup));
			launch.useSourceHome(scope, sourceHome, """
				{"apiKeyHelper": "cat %s"}
				""".formatted(SourceHomes.secret(launch.root.resolve("keys/helper.key"))));

			try (LiveNestedSession session = launch.start(launch.fakeClaude()))
			{
				JsonNode settings = scope.json().readTree(launch.settings(session));
				Path project = session.nestedSession().directory().resolve("project");
				for (String file : loginFiles)
				{
					requireNoCopy(project, "agent-home/" + file);
					Path original = sourceHome.resolve(file);
					requireThat(strings(settings.path("sandbox").path("filesystem").path("denyRead")), "denyRead").
						contains(original.toString());
					requireThat(strings(settings.path("permissions").path("deny")), "deny").
						contains("Read(/" + original + ")");
				}
				requireNoCopy(project, "agent-home/" + backup);
				requireFolderReadDenied(settings, sourceHome.resolve(".claude/backups"));
				requireThat(Files.readString(project.resolve("agent-home/marker")), "otherFile").isEqualTo("kept");
			}
		}
	}

	/**
	 * Returns the ways in which a session gets its login.
	 *
	 * @return the ways
	 */
	@DataProvider
	public static Object[][] loginOrigins()
	{
		return new Object[][]{{LoginOrigin.HARNESS_HOME}, {LoginOrigin.SOURCE_HOME}, {LoginOrigin.RUNNER}};
	}

	/**
	 * Verifies that a sandboxed session whose runner has its own home folder and configuration folders in the project has
	 * in its project no copy of a file of those folders that can hold a login of either harness, neither at its start
	 * nor after a resume that finds copies which an earlier launch left, and that at its start and after the resume it
	 * can read such a file neither through its sandbox nor through its file tools where it is. This holds wherever the
	 * session's own login comes from. A session that runs in a harness home can read the backups folder of that home
	 * through neither.
	 *
	 * @param origin where the session's login comes from
	 * @throws IOException          if a fixture cannot be created or a launch fails
	 * @throws InterruptedException if the test is interrupted
	 */
	@Test(dataProvider = "loginOrigins")
	public void keepsNoCopyOfRunnerLogins(LoginOrigin origin) throws IOException, InterruptedException
	{
		try (Launch launch = new Launch();
			TestHarnessRunnerScope scope = new TestHarnessRunnerScope())
		{
			launch.slot = NestedSessionManager.newSlotId(Clock.systemUTC());
			launch.confine();
			launch.runnerHome = SourceHomes.create(launch.project, "runner-home");
			Path configuration = Files.createDirectories(launch.project.resolve("runner-claude"));
			launch.runnerVariables = Map.of("CLAUDE_CONFIG_DIR", configuration.toString(), "CODEX_HOME",
				launch.project.resolve("runner-codex").toString());
			List<String> loginFiles = new ArrayList<>(writeRunnerLogins(launch));
			List<String> backups = List.of("runner-home/.claude/backups/.claude.json.backup.1767225600000",
				"runner-claude/backups/.claude.json.backup.1767225600000");
			for (String backup : backups)
				SourceHomes.secret(launch.project.resolve(backup));
			switch (origin)
			{
				// The session's login is in the harness home, which the fixture made
				case HARNESS_HOME -> SourceHomes.secret(launch.home.resolve("backups/.claude.json.backup.1767225600000"));
				case SOURCE_HOME -> launch.useSourceHome(scope, SourceHomes.create(launch.root, "source-home"), """
					{"apiKeyHelper": "cat %s"}
					""".formatted(SourceHomes.secret(launch.root.resolve("keys/source.key"))));
				case RUNNER -> launch.useRunnerLogin(scope);
			}
			List<String> allFiles = new ArrayList<>(loginFiles);
			allFiles.addAll(backups);

			Path sessionDirectory;
			try (LiveNestedSession session = launch.start(launch.fakeClaude()))
			{
				launch.manager.recordHarnessSession(session.nestedSession(), HARNESS_SESSION);
				sessionDirectory = session.nestedSession().directory();
				JsonNode settings = scope.json().readTree(launch.settings(session));
				for (String file : allFiles)
					requireNoCopy(sessionDirectory.resolve("project"), file);
				requireLoginsDenied(launch, settings, origin, loginFiles, backups);
			}
			Launch.endOwner(sessionDirectory);
			leaveCopies(sessionDirectory, launch.project, allFiles);
			launch.resumedSession = HARNESS_SESSION;

			try (LiveNestedSession session = launch.start(launch.fakeClaude()))
			{
				JsonNode settings = scope.json().readTree(launch.settings(session));
				for (String file : allFiles)
					requireNoCopy(session.nestedSession().directory().resolve("project"), file);
				requireLoginsDenied(launch, settings, origin, loginFiles, backups);
			}
		}
	}

	/**
	 * Writes, into the home folder and the configuration folders that a launch's runner has in its project, each file
	 * that can hold a login of either harness.
	 *
	 * @param launch the launch, whose runner's {@code CLAUDE_CONFIG_DIR} is {@code runner-claude} and whose
	 *               {@code CODEX_HOME} is {@code runner-codex}, both in the project
	 * @return the files, relative to the project
	 * @throws IOException if a file cannot be written
	 */
	private static List<String> writeRunnerLogins(Launch launch) throws IOException
	{
		Path project = launch.project;
		Path storedLogin = SourceHomes.storedLogin(launch.runnerHome);
		SourceHomes.ownerOnly(Files.copy(storedLogin, project.resolve("runner-claude/.credentials.json")));
		SourceHomes.catCredential(launch.runnerHome, SourceHomes.SETUP_TOKEN);
		List<String> secrets = List.of("runner-home/.codex/auth.json", "runner-home/.codex/config.toml",
			"runner-home/.codex/secrets/codex_auth.age", "runner-codex/auth.json", "runner-codex/config.toml",
			"runner-codex/secrets/codex_auth.age");
		for (String file : secrets)
			SourceHomes.secret(project.resolve(file));
		List<String> emptySettings = List.of("runner-home/.claude/settings.json",
			"runner-home/.claude/settings.local.json", "runner-home/.claude/.claude.json", "runner-home/.claude.json",
			"runner-claude/settings.local.json", "runner-claude/.claude.json");
		for (String file : emptySettings)
			SourceHomes.ownerOnly(Files.writeString(project.resolve(file), "{}"));
		Path key = SourceHomes.secret(launch.root.resolve("keys/runner.key"));
		SourceHomes.ownerOnly(Files.writeString(project.resolve("runner-claude/settings.json"), """
			{"apiKeyHelper": "cat %s"}
			""".formatted(key)));

		List<String> files = new ArrayList<>(secrets);
		files.addAll(emptySettings);
		files.add("runner-home/.claude/.credentials.json");
		files.add("runner-home/.cat/claude/.credentials.json");
		files.add("runner-claude/.credentials.json");
		files.add("runner-claude/settings.json");
		return files;
	}

	/**
	 * Requires that the settings of a session deny its commands, through the sandbox, and its file tools, through
	 * permission rules, reading each login file of a launch's runner where it is and each of the runner's backups
	 * folders, and for a session that runs in a harness home also the backups folder of that home.
	 *
	 * @param launch     the launch
	 * @param settings   the session's settings
	 * @param origin     where the session's login comes from
	 * @param loginFiles the runner's login files, relative to the project
	 * @param backups    a file in each backups folder of the runner, relative to the project
	 */
	private static void requireLoginsDenied(Launch launch, JsonNode settings, LoginOrigin origin,
		List<String> loginFiles, List<String> backups)
	{
		for (String file : loginFiles)
		{
			Path original = launch.project.resolve(file);
			requireThat(strings(settings.path("sandbox").path("filesystem").path("denyRead")), "denyRead").
				contains(original.toString());
			requireThat(strings(settings.path("permissions").path("deny")), "deny").contains("Read(/" + original + ")");
		}
		for (String backup : backups)
			requireFolderReadDenied(settings, launch.project.resolve(backup).getParent());
		if (origin == LoginOrigin.HARNESS_HOME)
			requireFolderReadDenied(settings, launch.home.resolve("backups"));
	}

	/**
	 * Verifies that a sandboxed session does not start when the settings of its project name a command that prints a
	 * credential, and that the refusal names the file and the setting.
	 *
	 * @throws IOException if a fixture cannot be created
	 */
	@Test
	public void refusesProjectSettingsCommand() throws IOException
	{
		try (Launch launch = new Launch())
		{
			launch.confine();
			Path folder = Files.createDirectories(launch.project.resolve(".claude"));
			Files.writeString(folder.resolve("settings.json"), """
				{"awsCredentialExport": "printf value"}
				""");

			SessionRefusedException refusal = expectThrows(SessionRefusedException.class,
				() -> launch.start(launch.fakeClaude()));

			requireThat(refusal.getMessage(), "message").contains("/project/.claude/settings.json").
				contains("awsCredentialExport");
			requireThat(Files.exists(launch.configurationLog), "claudeStarted").isFalse();
		}
	}

	/**
	 * Verifies that the sandboxed session of a harness home runs each credential command of the folder's own settings
	 * with the folder as its home folder and the runner's {@code PATH}, through settings that lie outside the folder,
	 * that the session can read neither through its sandbox nor through its file tools the key file that the command
	 * names, and that the harness home stays as it was.
	 *
	 * @param setting the setting that names the command
	 * @throws IOException          if a fixture cannot be created
	 * @throws InterruptedException if the test is interrupted
	 */
	@Test(dataProvider = "credentialSettings", dataProviderClass = ClaudeHarnessHomeTest.class)
	public void confinedSessionRunsHarnessCommand(String setting) throws IOException, InterruptedException
	{
		try (Launch launch = new Launch())
		{
			launch.confine();
			Path key = SourceHomes.secret(launch.root.resolve("keys/harness.key"));
			launch.useHarnessSetting(setting, "cat " + key);
			Map<String, String> before = snapshot(launch.home);

			try (LiveNestedSession session = launch.start(launch.fakeClaude()))
			{
				JsonNode settings = JsonMapper.builder().build().readTree(launch.settings(session));
				requireThat(settings.path(setting).asString(), setting).
					contains("HOME='" + launch.home + "'").contains(" PATH='").contains("cat " + key);
				requireThat(strings(settings.path("sandbox").path("filesystem").path("denyRead")), "denyRead").
					contains(key.toString());
				requireThat(strings(settings.path("permissions").path("deny")), "deny").contains("Read(/" + key + ")");
			}
			requireThat(snapshot(launch.home), "harnessHome").isEqualTo(before);
		}
	}

	/**
	 * Returns whether the helper is that of a source home, whose sessions have a home folder of their own, rather than
	 * the harness home's own.
	 *
	 * @return the two places of a helper
	 */
	@DataProvider
	public static Object[][] helperPlaces()
	{
		return new Object[][]{{false}, {true}};
	}

	/**
	 * Verifies that a sandboxed session does not start when its helper names by a relative path a file in a subfolder of
	 * the project, and that the refusal says to move the key outside the project.
	 *
	 * @param sourceHome whether the helper is that of a source home
	 * @throws IOException if a fixture cannot be created
	 */
	@Test(dataProvider = "helperPlaces")
	public void refusesSubfolderKeyOfSandboxed(boolean sourceHome) throws IOException
	{
		try (Launch launch = new Launch();
			TestHarnessRunnerScope scope = new TestHarnessRunnerScope())
		{
			launch.confine();
			SourceHomes.secret(launch.project.resolve("keys/relative.key"));
			Path settings = launch.home.resolve("settings.json");
			if (sourceHome)
			{
				Path home = SourceHomes.create(launch.root, "helper-home");
				SourceHomes.settings(home, """
					{"apiKeyHelper": "cat keys/relative.key"}
					""");
				launch.isolatedHome = true;
				launch.sourceAuthentication = ClaudeAuthentication.read(scope.json(),
					new AuthenticationOptions(Optional.of(home), false), Map.of("PATH", System.getenv("PATH")),
					Platform.current(), SourceHomes.PLUGIN);
				settings = home.resolve(".claude/settings.json");
			}
			else
				launch.useHarnessHelper("cat keys/relative.key");

			SessionRefusedException refusal = expectThrows(SessionRefusedException.class,
				() -> launch.start(launch.fakeClaude()));

			requireThat(refusal.getMessage(), "message").
				contains("the apiKeyHelper of " + settings + " names keys/relative.key,").
				contains("Move the key outside the project and name it by its full path");
			requireThat(Files.exists(launch.configurationLog), "claudeStarted").isFalse();
		}
	}

	/**
	 * Verifies that a sandboxed session does not start in a harness home whose settings run, for a credential, a
	 * program by a path relative to the session's project.
	 *
	 * @param setting the setting that names the command
	 * @throws IOException if a fixture cannot be created
	 */
	@Test(dataProvider = "credentialSettings", dataProviderClass = ClaudeHarnessHomeTest.class)
	public void refusesHarnessProgramInProject(String setting) throws IOException
	{
		try (Launch launch = new Launch())
		{
			launch.confine();
			launch.useHarnessSetting(setting, "bin/print-key");

			SessionRefusedException refusal = expectThrows(SessionRefusedException.class,
				() -> launch.start(launch.fakeClaude()));

			requireThat(refusal.getMessage(), "message").
				contains("the " + setting + " of " + launch.home.resolve("settings.json")).contains("bin/print-key");
			requireThat(Files.exists(launch.configurationLog), "claudeStarted").isFalse();
		}
	}

	/**
	 * Creates key files in the project, in a source home inside the project and in a workspace, and gives the sessions
	 * of a launch the authentication of that home, whose helper names them by their absolute paths and by a {@code ~/}
	 * path.
	 *
	 * @param launch        the launch
	 * @param scope         the scope whose JSON mapper reads the home
	 * @param workspace     the workspace to create
	 * @param relativeWords the words with which the helper also names files by relative paths, possibly none
	 * @throws IOException if a file cannot be created
	 */
	private static void useKeyFiles(Launch launch, TestHarnessRunnerScope scope, Path workspace, String relativeWords)
		throws IOException
	{
		SourceHomes.secret(launch.project.resolve("keys/relative.key"));
		Path absoluteKey = SourceHomes.secret(launch.project.resolve("keys/absolute.key"));
		// A source home inside the project, so that a ~/ path of the helper leads into the project
		Path sourceHome = SourceHomes.create(launch.project, "agent-home");
		SourceHomes.secret(sourceHome.resolve("keys/home.key"));
		SourceHomes.storedLogin(sourceHome);
		SourceHomes.catCredential(sourceHome, SourceHomes.SETUP_TOKEN);
		Path workspaceKey = SourceHomes.secret(workspace.resolve("keys/workspace.key"));
		SourceHomes.settings(sourceHome, """
			{"apiKeyHelper": "cat %s %s ~/keys/home.key %s"}
			""".formatted(relativeWords, absoluteKey, workspaceKey));
		launch.isolatedHome = true;
		launch.sourceAuthentication = ClaudeAuthentication.read(scope.json(),
			new AuthenticationOptions(Optional.of(sourceHome), false), Map.of("PATH", System.getenv("PATH")),
			Platform.current(), SourceHomes.PLUGIN);
	}

	/**
	 * Requires that a key file is in the session's project, that the session's file tools cannot read it there and that
	 * no commit of the project holds it.
	 *
	 * @param project  the session's project
	 * @param key      the key file, relative to the project
	 * @param settings the session's settings
	 * @return the copy of the key file
	 * @throws IOException          if the copy cannot be read
	 * @throws InterruptedException if the test is interrupted
	 */
	private static Path requireHiddenCopy(Path project, String key, JsonNode settings)
		throws IOException, InterruptedException
	{
		Path copy = project.resolve(key);
		requireThat(Files.readString(copy), "copy").isEqualTo(SourceHomes.SECRET);
		requireThat(strings(settings.path("permissions").path("deny")), "deny").contains("Read(/" + copy + ")");
		Git git = new Git(project);
		expectThrows(IOException.class, () -> git.run("show", "HEAD:" + key));
		return copy;
	}

	/**
	 * Requires that a key file is neither in the session's project, nor in a commit of the project, nor in the copy of
	 * the project that the session's file changes are compared with.
	 *
	 * @param project the session's project
	 * @param key     the key file, relative to the project
	 * @throws IOException          if Git cannot be started
	 * @throws InterruptedException if the test is interrupted
	 */
	private static void requireNoCopy(Path project, String key) throws IOException, InterruptedException
	{
		requireThat(Files.exists(project.resolve(key)), "copyExists(" + key + ")").isFalse();
		requireThat(Files.exists(project.resolveSibling("initial-project").resolve(key)), "initialCopyExists").isFalse();
		Git git = new Git(project);
		expectThrows(IOException.class, () -> git.run("show", "HEAD:" + key));
	}

	/**
	 * Starts a session that a later start of the fixture resumes.
	 *
	 * @param launch    the fixture, which has a slot
	 * @param workspace the session's workspace
	 * @return the session's directory
	 * @throws IOException if the session cannot start
	 */
	private static Path startResumable(Launch launch, Path workspace) throws IOException
	{
		Path sessionDirectory;
		try (LiveNestedSession session = launch.start(launch.fakeClaude(), workspace))
		{
			launch.manager.recordHarnessSession(session.nestedSession(), HARNESS_SESSION);
			sessionDirectory = session.nestedSession().directory();
		}
		Launch.endOwner(sessionDirectory);
		launch.resumedSession = HARNESS_SESSION;
		return sessionDirectory;
	}

	/**
	 * Creates a repository with one commit, which holds one file.
	 *
	 * @param repository the repository's folder, which is created
	 * @param file       the file's name
	 * @param content    the file's content
	 * @return the file
	 * @throws IOException if the repository cannot be written
	 */
	private static Path writeRepository(Path repository, String file, String content) throws IOException
	{
		Git git = new Git(Files.createDirectories(repository));
		git.run("init", "--quiet");
		Path written = Files.writeString(repository.resolve(file), content);
		git.run("add", "--all", "--force");
		git.run("-c", "user.name=test", "-c", "user.email=test@example.com", "-c", "commit.gpgSign=false", "commit",
			"--quiet", "--allow-empty", "--message", "add");
		return written;
	}

	/**
	 * Requires that no file below a session's folder, and no object of a Git repository below it, holds the text of a
	 * denied file.
	 *
	 * @param sessionDirectory the session's directory
	 * @throws IOException if a file or a repository cannot be read
	 */
	private static void requireNoWithheldContent(Path sessionDirectory) throws IOException
	{
		List<Path> entries;
		try (Stream<Path> walked = Files.walk(sessionDirectory))
		{
			entries = walked.toList();
		}
		for (Path entry : entries)
		{
			if (Files.isRegularFile(entry, LinkOption.NOFOLLOW_LINKS))
				requireThat(Files.readString(entry, ISO_8859_1), "content(" + entry + ")").doesNotContain(WITHHELD);
			if (entry.endsWith(".git"))
			{
				String objects = GitWorkTrees.inTestRepository(entry.getParent()).
					run("cat-file", "--batch-all-objects", "--batch");
				requireThat(objects, "objects(" + entry + ")").doesNotContain(WITHHELD);
			}
		}
	}

	/**
	 * Writes a project and a workspace that each hold a file and a folder to deny reading, and a file to copy.
	 *
	 * @param project   the project
	 * @param workspace the workspace
	 * @return the files and folders to deny reading
	 * @throws IOException if a file cannot be written
	 */
	private static List<Path> writeDeniedFiles(Path project, Path workspace) throws IOException
	{
		List<Path> denied = new ArrayList<>();
		for (Map.Entry<String, Path> entry : Map.of("project", project, "workspace", workspace).entrySet())
		{
			String name = entry.getKey();
			Path folder = Files.createDirectories(entry.getValue());
			denied.add(Files.writeString(folder.resolve(name + "-denied.txt"), WITHHELD + " of a file\n"));
			Path deniedFolder = Files.createDirectories(folder.resolve(name + "-denied"));
			Files.writeString(deniedFolder.resolve("inner.txt"), WITHHELD + " of a folder\n");
			denied.add(deniedFolder);
			Files.writeString(folder.resolve(name + "-allowed.txt"), "allowed\n");
		}
		return denied;
	}

	/**
	 * Requires that no file of a session's folder and no object of its project's Git repository holds the text of a
	 * denied file, and that its project and the project's first copy hold the files that were not denied.
	 *
	 * @param sessionDirectory the session's directory
	 * @throws IOException if a file or the repository cannot be read
	 */
	private static void requireDeniedContentLeftOut(Path sessionDirectory) throws IOException
	{
		try (Stream<Path> files = Files.walk(sessionDirectory))
		{
			for (Path file : files.filter(path -> Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS)).toList())
				requireThat(Files.readString(file, ISO_8859_1), "content(" + file + ")").doesNotContain(WITHHELD);
		}
		Git git = GitWorkTrees.inTestRepository(sessionDirectory.resolve("project"));
		requireThat(git.run("cat-file", "--batch-all-objects", "--batch"), "gitObjects").doesNotContain(WITHHELD);
		for (String folder : List.of("project", "initial-project"))
		{
			for (String name : List.of("project", "workspace"))
				requireThat(sessionDirectory.resolve(folder).resolve(name + "-allowed.txt"), "allowed").isRegularFile();
		}
	}

	/**
	 * Writes copies of files of the requested project into a session's project and into the copy that the session's
	 * file changes are compared with, as a launch that kept those files leaves them.
	 *
	 * @param sessionDirectory the session's directory
	 * @param project          the requested project
	 * @param files            the files, relative to the project
	 * @throws IOException if a copy cannot be written
	 */
	private static void leaveCopies(Path sessionDirectory, Path project, List<String> files) throws IOException
	{
		for (String file : files)
		{
			for (String folder : List.of("project", "initial-project"))
			{
				Path copy = sessionDirectory.resolve(folder).resolve(file);
				Files.createDirectories(copy.getParent());
				Files.copy(project.resolve(file), copy, StandardCopyOption.REPLACE_EXISTING);
			}
		}
	}

	/**
	 * Requires that the settings of a session deny its commands, through the sandbox, and its file tools, through a
	 * permission rule, reading a folder and everything below it.
	 *
	 * @param settings the session's settings
	 * @param folder   the absolute path of the folder
	 */
	private static void requireFolderReadDenied(JsonNode settings, Path folder)
	{
		requireThat(strings(settings.path("sandbox").path("filesystem").path("denyRead")), "denyRead").
			contains(folder.toString());
		// A rule path that starts with "//" is absolute
		requireThat(strings(settings.path("permissions").path("deny")), "deny").contains("Read(/" + folder + "/**)");
	}

	/**
	 * Requires that the settings of a session deny its commands, through the sandbox, and its file tools, through
	 * permission rules, both reading and writing a folder.
	 *
	 * @param settings the session's settings
	 * @param folder   the absolute path of the folder
	 */
	private static void requireFolderDenied(JsonNode settings, Path folder)
	{
		JsonNode filesystem = settings.path("sandbox").path("filesystem");
		requireThat(strings(filesystem.path("denyRead")), "denyRead").contains(folder.toString());
		requireThat(strings(filesystem.path("denyWrite")), "denyWrite").contains(folder.toString());
		// A rule path that starts with "//" is absolute
		requireThat(strings(settings.path("permissions").path("deny")), "deny").
			containsAll(List.of("Read(/" + folder + "/**)", "Edit(/" + folder + "/**)"));
	}

	/**
	 * Requires that the settings of a session deny neither its commands nor its file tools reading or writing a folder.
	 *
	 * @param settings the session's settings
	 * @param folder   the absolute path of the folder
	 */
	private static void requireFolderNotDenied(JsonNode settings, Path folder)
	{
		JsonNode filesystem = settings.path("sandbox").path("filesystem");
		requireThat(strings(filesystem.path("denyRead")), "denyRead").doesNotContain(folder.toString());
		requireThat(strings(filesystem.path("denyWrite")), "denyWrite").doesNotContain(folder.toString());
		requireThat(strings(settings.path("permissions").path("deny")), "deny").
			doesNotContain("Read(/" + folder + "/**)").doesNotContain("Edit(/" + folder + "/**)");
	}

	/**
	 * Returns the strings of a JSON array.
	 *
	 * @param array the array, or a missing node
	 * @return the strings, none for a missing node
	 */
	private static List<String> strings(JsonNode array)
	{
		return array.valueStream().map(JsonNode::asString).toList();
	}

	/**
	 * Returns the content of every file of a folder below its {@code projects} directory, which the session's Claude
	 * Code writes, and a marker for every directory and link.
	 *
	 * @param folder the folder
	 * @return the content by relative path, in path order
	 * @throws IOException if the folder cannot be read
	 */
	private static Map<String, String> snapshot(Path folder) throws IOException
	{
		Map<String, String> entries = new TreeMap<>();
		try (Stream<Path> paths = Files.walk(folder))
		{
			for (Path path : paths.toList())
			{
				Path relative = folder.relativize(path);
				if (relative.startsWith("projects") && !relative.equals(Path.of("projects")))
					continue;
				String name = relative.toString();
				if (Files.isSymbolicLink(path))
					entries.put(name, "<link " + Files.readSymbolicLink(path) + ">");
				else if (Files.isDirectory(path, LinkOption.NOFOLLOW_LINKS))
					entries.put(name, "<directory>");
				else
					entries.put(name, Files.readString(path) + "|" + Files.getLastModifiedTime(path));
			}
		}
		return entries;
	}

	/**
	 * Where the login of a session comes from.
	 */
	private enum LoginOrigin
	{
		/**
		 * The harness home that the session runs in.
		 */
		HARNESS_HOME,
		/**
		 * A home folder that the caller names, outside the project.
		 */
		SOURCE_HOME,
		/**
		 * The runner's own home folder and configuration folders.
		 */
		RUNNER
	}

	/**
	 * A launch's fixture: the harness home, the project and results folders, and a runner that checks no artifact.
	 */
	private static final class Launch implements AutoCloseable
	{
		/**
		 * The session that asked the request server for another session, or {@code null} if none did.
		 */
		private RequestingServedSession served;
		/**
		 * What the commands of the session that requested a served session may write; empty if CAT knows none of it.
		 */
		private List<ParentWrites> requesterWrites = List.of();
		/**
		 * The content of the key file's name in the harness home.
		 */
		static final String KEY_FILE_CONTENT = "the user's own file";
		/**
		 * The host of the API that the harness home's settings name, which a sandboxed session needs to reach.
		 */
		static final String GATEWAY_HOST = "gateway.example";
		private final TestJvmScope jvm = new TestJvmScope();
		private final TemporaryDirectories cleanup = new TemporaryDirectories();
		private final Path root;
		private Path home;
		private final Path project;
		private Path results;
		private final Path pathLog;
		/**
		 * The project folder of the sandboxed session that requests the sessions that start, or {@code null} if no
		 * sandboxed session requests them.
		 */
		private Path requesterProject;
		/**
		 * The evidence folders that the sessions that start read without writing them.
		 */
		private List<Path> readOnlyEvidence = List.of();
		/**
		 * The files and folders that the launch of the sessions that start names with {@code --cat-deny-read}.
		 */
		private List<Path> catDeniedReads = List.of();
		/**
		 * The files that the launch of the sessions that start names with {@code --cat-login-deny-read}.
		 */
		private List<Path> catLoginDeniedReads = List.of();
		/**
		 * The login files that the runner of the sessions that start denies itself, as it denies those of its own login.
		 */
		private List<Path> runnerLoginFiles = List.of();
		/**
		 * The folders that the launch of the sessions that start names with {@code --cat-folder-deny-read}.
		 */
		private List<Path> catFolders = List.of();
		/**
		 * The transcript that the launch of the sessions that start names with {@code --output}, or {@code null} if it
		 * names none.
		 */
		private Path transcript;
		/**
		 * The paths that the sandbox of a session that requests a session denies it reading.
		 */
		private List<Path> requesterReadDenials = List.of();
		/**
		 * The further options of the launch of a nested session that requests a session.
		 */
		private List<String> requesterOptions = List.of();
		/**
		 * The files of the login of a nested session that requests a session.
		 */
		private List<Path> requesterLoginFiles = List.of();
		/**
		 * The workspace directory of stub programs of the sessions that start, or {@code null} for none.
		 */
		private String stubDirectory;
		/**
		 * {@code true} to give the sessions that start an isolated home instead of the harness home.
		 */
		private boolean isolatedHome;
		/**
		 * The authentication of the sessions that start with an isolated home, or {@code null} for that of a source home
		 * whose helper names no existing file.
		 */
		private ClaudeAuthentication sourceAuthentication;
		/**
		 * A directory of programs that the caller's command search path names first, or {@code null} for none.
		 */
		private Path programs;
		/**
		 * {@code true} to give the sessions that start a sandbox.
		 */
		private boolean sandboxed;
		/**
		 * The bound of the sessions that start with a sandbox, which states what the commands of the sessions above them
		 * may write, or {@code null} to give those sessions no bound.
		 */
		private ChildPolicy sandboxBound;
		/**
		 * The files and folders that the launch of the sessions that start denies reading.
		 */
		private List<Path> deniedReads = List.of();
		/**
		 * The writes and hosts that the sessions that start need beyond what Claude Code needs.
		 */
		private ExtraPermissions extraPermissions = ExtraPermissions.NONE;
		/**
		 * Further variables of the runner's environment, such as those with which a request server tells the runner about
		 * its login service, or those that name the runner's own configuration folders.
		 */
		private Map<String, String> runnerVariables = Map.of();
		/**
		 * The home folder of the runner's environment.
		 */
		private Path runnerHome;
		/**
		 * The slot of the nested sessions that start, or {@code null} to give each a new one.
		 */
		private String slot;
		/**
		 * The session that the next start continues, or {@code null} to start a new one.
		 */
		private String resumedSession;
		/**
		 * The manager of the nested session that started last.
		 */
		private NestedSessionManager manager;
		/**
		 * {@code true} if a start reported the sandbox policy of its session.
		 */
		private boolean policyReported;
		private final Path configurationLog;
		/**
		 * The copy of the {@code settings.json} of the started session's Claude folder, which the runner removes with the
		 * session's home folder once a retained session completes.
		 */
		private final Path settingsCopy;

		/**
		 * Creates the fixture.
		 *
		 * @throws IOException if a folder cannot be created
		 */
		Launch() throws IOException
		{
			if (!Platform.current().isLinux())
				throw new SkipException("The stand-in for the claude program is a shell script");
			root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "cat-claude-launch-home-")).
				toRealPath();
			home = Files.createDirectories(root.resolve("harness-home"));
			project = Files.createDirectories(root.resolve("project"));
			// A repository of the fixture's own, so that no repository around it is found for the project
			Files.createDirectories(root.resolve(".git"));
			Files.writeString(project.resolve("README.md"), "project");
			results = root.resolve("results");
			runnerHome = root.resolve("runner-home");
			pathLog = root.resolve("search-path");
			configurationLog = root.resolve("configuration-directory");
			settingsCopy = root.resolve("session-settings.json");
			Files.writeString(home.resolve("settings.json"), """
				{"env": {"ANTHROPIC_BASE_URL": "https://%s/v1"}}
				""".formatted(GATEWAY_HOST));
			Files.writeString(home.resolve(".credentials.json"), "{\"login\":\"mine\"}");
			Files.writeString(ClaudeAuthentication.keyFile(home), KEY_FILE_CONTENT);
			Files.writeString(home.resolve("marker"), "kept");
			Files.writeString(Files.createDirectories(home.resolve("plugins/cache")).resolve("hook.sh"), "echo hook");
			Files.createDirectories(home.resolve("projects"));
		}

		/**
		 * Makes the sessions that start take the login of a source home, with its Claude settings replaced.
		 *
		 * @param scope      the scope that supplies the JSON mapper
		 * @param sourceHome the source home
		 * @param settings   the content of the source home's {@code settings.json}
		 * @throws IOException if the settings cannot be written or the login cannot be read
		 */
		void useSourceHome(TestHarnessRunnerScope scope, Path sourceHome, String settings) throws IOException
		{
			SourceHomes.settings(sourceHome, settings);
			isolatedHome = true;
			sourceAuthentication = ClaudeAuthentication.read(scope.json(),
				new AuthenticationOptions(Optional.of(sourceHome), false), environment(), Platform.current(),
				SourceHomes.PLUGIN);
		}

		/**
		 * Makes the sessions that start take the login of the runner's own home folder and configuration folders, as a
		 * launch whose caller names no home does.
		 *
		 * @param scope the scope that supplies the JSON mapper
		 * @throws IOException if the login cannot be read
		 */
		void useRunnerLogin(TestHarnessRunnerScope scope) throws IOException
		{
			isolatedHome = true;
			sourceAuthentication = ClaudeAuthentication.read(scope.json(),
				new AuthenticationOptions(Optional.empty(), false), environment(), Platform.current(), SourceHomes.PLUGIN);
		}

		/**
		 * Makes the harness home's own settings name a helper, beside the model host that they already name.
		 *
		 * @param helper the helper's command
		 * @throws IOException if the settings cannot be written
		 */
		void useHarnessHelper(String helper) throws IOException
		{
			useHarnessSetting("apiKeyHelper", helper);
		}

		/**
		 * Makes the harness home's own settings name a credential command, beside the model host that they already name.
		 *
		 * @param setting the setting that names the command
		 * @param command the command
		 * @throws IOException if the settings cannot be written
		 */
		void useHarnessSetting(String setting, String command) throws IOException
		{
			Files.writeString(home.resolve("settings.json"), """
				{"env": {"ANTHROPIC_BASE_URL": "https://%s/v1"}, "%s": %s}
				""".formatted(GATEWAY_HOST, setting, JsonMapper.builder().build().writeValueAsString(command)));
		}

		/**
		 * Writes a stand-in for the {@code claude} program that records its configuration directory, writes a
		 * transcript there as Claude Code does, and runs until its input closes.
		 *
		 * @return the program's path
		 * @throws IOException if the file cannot be written
		 */
		String fakeClaude() throws IOException
		{
			Path program = Files.writeString(root.resolve("claude-fixture.sh"), "#!/bin/sh\n" +
				"echo \"$CLAUDE_CONFIG_DIR\" > '" + configurationLog + "'\n" +
				"echo \"$PATH\" > '" + pathLog + "'\n" +
				"echo '{}' > \"$CLAUDE_CONFIG_DIR/projects/transcript.jsonl\"\n" +
				"if [ -f \"$CLAUDE_CONFIG_DIR/settings.json\" ]; then cp \"$CLAUDE_CONFIG_DIR/settings.json\" '" +
				settingsCopy + "'; fi\n" +
				"cat > /dev/null\n");
			Files.setPosixFilePermissions(program, PosixFilePermissions.fromString("rwxr-xr-x"));
			return program.toString();
		}

		/**
		 * Starts a session in the harness home.
		 *
		 * @param executable the Claude program
		 * @return the live session
		 * @throws IOException if the launch fails
		 */
		LiveNestedSession start(String executable) throws IOException
		{
			return start(executable, null);
		}

		/**
		 * Starts a session in the harness home whose project receives a workspace's files.
		 *
		 * @param executable the Claude program
		 * @param workspace  the directory whose files are copied into the project, or {@code null} for none
		 * @return the live session
		 * @throws IOException if the launch fails
		 */
		LiveNestedSession start(String executable, Path workspace) throws IOException
		{
			Map<String, String> environment = environment();
			manager = new NestedSessionManager(jvm.fileLocks(), results, Clock.systemUTC(), Yielding.fileReplacer());
			if (slot != null)
				manager = manager.withFixedSlotId(slot);
			// A session with a parent that has no sandbox gets none
			ChildPolicy bound = sandboxBound;
			if (!sandboxed)
			{
				bound = new ChildPolicy(List.of(root), List.of(), List.of(), List.of(), Set.of(), false).
					unsandboxed();
			}
			ClaudeAuthentication authentication;
			Path harnessHome = null;
			if (isolatedHome)
			{
				authentication = sourceAuthentication;
				if (authentication == null)
					authentication = SourceHomes.keyHelper(root);
			}
			else
			{
				harnessHome = home;
				try (TestHarnessRunnerScope scope = new TestHarnessRunnerScope())
				{
					authentication = ClaudeAuthentication.ofHarnessHome(scope.json(), home, environment,
						Platform.current());
				}
			}
			ClaudeRunner runner = new ClaudeRunner(Yielding.waiting(), artifact -> artifact,
				new PrintWriter(Writer.nullWriter()));
			if (requesterProject != null)
				runner = runner.withRequesterProject(requesterProject, Files.getOwner(home), home, Platform.current());
			List<String> commandLine = new ArrayList<>(List.of("--artifact", root.resolve("artifact").toString(),
				"--results", results.toString(), "--model", "sonnet", "--effort", "low"));
			for (Path path : deniedReads)
				commandLine.addAll(List.of("--deny-read", path.toString()));
			for (Path path : catDeniedReads)
				commandLine.addAll(List.of(RunnerArguments.CAT_DENY_READ_OPTION, path.toString()));
			for (Path path : catLoginDeniedReads)
				commandLine.addAll(List.of(RunnerArguments.CAT_LOGIN_DENY_READ_OPTION, path.toString()));
			for (Path path : catFolders)
				commandLine.addAll(List.of(RunnerArguments.CAT_FOLDER_DENY_READ_OPTION, path.toString()));
			if (transcript != null)
				commandLine.addAll(List.of("--output", transcript.toString()));
			HarnessRunnerOptions options = HarnessRunnerOptions.parse(commandLine.toArray(String[]::new), "claude",
				HarnessTemporaryRoot.withoutSession("no session"));
			if (!runnerLoginFiles.isEmpty())
				options = options.withDeniedReads(runnerLoginFiles);
			return runner.start(root.resolve("artifact"), project, workspace, List.of(), manager, executable, environment,
				"sonnet", "low", null, false, readOnlyEvidence, options.deniedReads(), "", false, 0, bound,
				_ -> policyReported = true, extraPermissions, ClaudeSessionRole.TRIAL, resumedSession, authentication, false,
				harnessHome, stubDirectory, null, options.catDenials());
		}

		/**
		 * Has a sandboxed session request a session through the production request: the requester's side packs the
		 * folders, and the broker of its nested session, or the request server, unpacks them and chooses the runner's
		 * options.
		 *
		 * @param byServer           {@code true} to ask the request server
		 * @param writable           the folders that the sandbox of a session that asks the request server lets it write,
		 *                           besides its project
		 * @param requestedProject   the project of the requested session
		 * @param requestedWorkspace the workspace of the requested session
		 * @param further            the launch's further options
		 * @return the options that the requested session's runner was given
		 * @throws IOException if the request fails
		 */
		List<String> requestedLaunch(boolean byServer, List<Path> writable, Path requestedProject,
			Path requestedWorkspace, List<String> further) throws IOException
		{
			Path folder = root.resolve("requester");
			List<String> launch = new ArrayList<>(List.of("--project", requestedProject.toString(), "--workspace",
				requestedWorkspace.toString(), "--results", root.resolve("requester-results").toString(), "--model",
				"sonnet", "--effort", "low"));
			launch.addAll(further);
			if (byServer)
			{
				// The server keeps the files that the options name while the requested session is open
				served = RequestingServedSession.request("claude", folder, writable, requesterReadDenials, launch);
				return served.arguments();
			}
			try (RequestingNestedSession requester = RequestingNestedSession.sandboxed(folder, jvm.fileLocks(), 1,
				requesterReadDenials, requesterOptions, requesterLoginFiles))
			{
				// The requested session reads the CAT that the requester runs
				Files.createDirectories(requester.plugin());
				SessionRequestForwarder.serve("The test", "claude", Files.createDirectories(root.resolve("own")), launch,
					new StringReader("{\"type\":\"complete\"}\n"), new StringWriter(), requester.requests(), Thread::yield);
				return requester.launches().getFirst();
			}
		}

		/**
		 * Runs the launch of a requested session through {@link ClaudeRunnerCli#serve} with the stand-in for the
		 * {@code claude} program, in a results folder of the fixture's own, with input that completes the session without
		 * a turn.
		 *
		 * @param requested  the options that the broker gave the runner
		 * @param sourceHome the home folder whose Claude authentication the session takes
		 * @return the directory of the nested session
		 * @throws IOException if a file cannot be written or the launch fails
		 */
		Path serveRequested(List<String> requested, Path sourceHome) throws IOException
		{
			List<String> options = new ArrayList<>(requested);
			// The results folder, receipt, startup permit and bound that the server or broker chose name the requester's side
			for (String option : List.of("--results", "--slot-id", "--startup-permit", "--receipt", PolicyBoundFile.OPTION,
				RunnerInputFile.digestOption(PolicyBoundFile.OPTION)))
			{
				int index = options.indexOf(option);
				if (index >= 0)
					options.subList(index, index + 2).clear();
			}
			// The requester's stand-in runner left a transcript at the output path, where a runner refuses to find one
			int output = options.indexOf("--output");
			if (output >= 0)
				Files.deleteIfExists(Path.of(options.get(output + 1)));
			options.addAll(List.of("--artifact", root.resolve("artifact").toString(), "--results", results.toString(),
				AuthenticationOptions.HOME_OPTION, sourceHome.toString()));
			List<String> arguments = PolicyBoundFile.boundArguments(jvm.json(), options, root.resolve("request-bound"),
				new ChildPolicy(List.of(root), List.of(), List.of(), List.of(), Set.of("api.anthropic.com"), false).
					withParentWrites(requesterWrites));
			Files.move(Path.of(fakeClaude()), programs.resolve("claude"));
			HarnessCapacity capacity = HarnessCapacity.of(jvm.fileLocks(), root.resolve("locks"), 1, () ->
			{
				throw new AssertionError("The only session waits for no capacity");
			}, Clock.systemUTC());

			ClaudeRunnerCli.serve(jvm, arguments.toArray(String[]::new), new StringReader("{\"type\":\"complete\"}\n"),
				new StringWriter(), new PrintWriter(Writer.nullWriter()), environment(), _ -> capacity,
				new ClaudeRunner(Yielding.waiting(), artifact -> artifact,
				new PrintWriter(Writer.nullWriter())));

			try (Stream<Path> sessions = Files.list(results.resolve("claude")))
			{
				return sessions.filter(Files::isDirectory).findFirst().orElseThrow();
			}
		}

		/**
		 * Returns a bound of a sandboxed session whose commands may write the fixture's folder and reach the model host.
		 *
		 * @param readDenials the paths that the bound's commands may not read
		 * @return the bound
		 */
		ChildPolicy boundDenying(List<Path> readDenials)
		{
			return new ChildPolicy(List.of(root), List.of(), readDenials, List.of(), Set.of(GATEWAY_HOST), false);
		}

		/**
		 * Returns the runner's environment.
		 *
		 * @return the environment, which finds the programs on the {@code PATH} and has a home folder of its own
		 * @throws IOException if the home folder cannot be created
		 */
		private Map<String, String> environment() throws IOException
		{
			Map<String, String> environment = new HashMap<>();
			String path = System.getenv("PATH");
			if (programs != null)
				path = programs + ":" + path;
			environment.put("PATH", path);
			environment.put(Platform.current().homeVariable(), Files.createDirectories(runnerHome).toString());
			environment.putAll(runnerVariables);
			return environment;
		}

		/**
		 * Gives the sessions that start a sandbox: no policy bounds them, and stand-ins for the programs with which Claude
		 * Code starts its sandbox come first on the caller's command search path.
		 *
		 * @throws IOException if a stand-in cannot be written
		 */
		void confine() throws IOException
		{
			sandboxed = true;
			programs = Files.createDirectories(root.resolve("programs"));
			for (String name : List.of("bwrap", "socat"))
			{
				Path program = Files.writeString(programs.resolve(name), "#!/bin/sh\nexit 0\n");
				Files.setPosixFilePermissions(program, PosixFilePermissions.fromString("rwxr-xr-x"));
			}
		}

		/**
		 * Issues the permit with which a request server starts the runner that continues a session. The process of the
		 * session's first runner, which is this test's process, stands for that server.
		 *
		 * @param manifest the session's manifest as the first runner wrote it
		 * @return the permit's generation, which the runner presents
		 * @throws IOException if the permit cannot be written
		 */
		String issuePermit(JsonNode manifest) throws IOException
		{
			String generation = UUID.randomUUID().toString();
			Files.writeString(results.resolve("startup-permit.json"), jvm.json().createObjectNode().
				put("format_version", 1).put("generation", generation).put("state", "pending").put("manual_resume", false).
				put("broker_pid", manifest.path("owner_pid").asLong()).
				put("broker_started_at", manifest.path("owner_started_at").asString()).put("runner_pid", 0).
				putNull("runner_started_at").toString());
			return generation;
		}

		/**
		 * Continues the nested session in {@link #slot} through {@link ClaudeRunnerCli#serve}, with input that completes
		 * the bridge without a turn, under a bound that leaves the session's own commands unconfined.
		 *
		 * @param boundFolder  the name of a new folder of the fixture that receives the bound's file
		 * @param parentWrites what the commands of the sandboxed sessions above the launch may write
		 * @param permit       the generation of the startup permit that {@link #issuePermit(JsonNode)} issued
		 * @throws IOException if a file cannot be written or the launch fails
		 */
		void resume(String boundFolder, List<ParentWrites> parentWrites, String permit) throws IOException
		{
			ChildPolicy bound = new ChildPolicy(List.of(root), List.of(), List.of(), List.of(), Set.of(), false).
				unsandboxed().withParentWrites(parentWrites);
			HarnessCapacity capacity = HarnessCapacity.of(jvm.fileLocks(), root.resolve("locks"), 1, () ->
			{
				throw new AssertionError("The only session waits for no capacity");
			}, Clock.systemUTC());
			List<String> options = new ArrayList<>(List.of("--artifact", root.resolve("artifact").toString(), "--results",
				results.toString(), "--model", "sonnet", "--effort", "low", "--slot-id", slot, "--resume-slot",
				HARNESS_SESSION, "--startup-permit", permit));
			// The folder of SourceHomes.keyHelper, whose login the session started with
			if (isolatedHome)
			{
				options.addAll(List.of(AuthenticationOptions.HOME_OPTION,
					SourceHomes.create(root, "key-helper-source").toString()));
			}
			if (requesterProject != null)
			{
				options.addAll(List.of(RunnerArguments.SANDBOXED_REQUESTER_PROJECT_OPTION,
					requesterProject.toString()));
			}
			List<String> arguments = PolicyBoundFile.boundArguments(jvm.json(), options, root.resolve(boundFolder), bound);

			ClaudeRunnerCli.serve(jvm, arguments.toArray(String[]::new), new StringReader("{\"type\":\"complete\"}\n"),
				new StringWriter(), new PrintWriter(Writer.nullWriter()), environment(), _ -> capacity,
				new ClaudeRunner(Yielding.waiting(), artifact -> artifact,
				new PrintWriter(Writer.nullWriter())));
		}

		/**
		 * Returns the settings that the runner gave a session's Claude Code.
		 *
		 * @param session the session
		 * @return the settings file's text
		 * @throws IOException if the file cannot be read
		 */
		String settings(LiveNestedSession session) throws IOException
		{
			Path directory = session.nestedSession().directory();
			if (isolatedHome)
				return Files.readString(directory.resolve("home/.claude/settings.json"));
			return Files.readString(settingsFile(directory));
		}

		/**
		 * Returns the file of the settings that the runner gives the Claude Code of a session in a harness home.
		 *
		 * @param sessionDirectory the nested session's directory
		 * @return the settings file's path
		 */
		static Path settingsFile(Path sessionDirectory)
		{
			return sessionDirectory.resolve("home/cat-session-settings.json");
		}

		/**
		 * Gives the sessions that start the workspace directory {@code tools} as their stub directory, which holds a stub
		 * of {@code cat-fixture-tool}, and puts a program of that name first on the caller's command search path.
		 *
		 * @param workspace the workspace that receives the stub
		 * @return the program that the stub stands in for
		 * @throws IOException if a file cannot be written
		 */
		Path addStubbedTool(Path workspace) throws IOException
		{
			stubDirectory = "tools";
			Files.writeString(Files.createDirectories(workspace.resolve(stubDirectory)).resolve("cat-fixture-tool"),
				"#!/bin/sh\nexit 9\n");
			programs = Files.createDirectories(root.resolve("programs"));
			return Files.writeString(programs.resolve("cat-fixture-tool"), "real");
		}

		/**
		 * Makes a nested session's manifest record an owner that ended, so that a later start can continue the session.
		 * The test's process ran the runner that owns the session and still runs.
		 *
		 * @param sessionDirectory the nested session's directory
		 * @throws IOException if the manifest cannot be rewritten
		 */
		static void endOwner(Path sessionDirectory) throws IOException
		{
			Path manifest = NestedSessionManager.manifestFile(sessionDirectory);
			Files.writeString(manifest, Files.readString(manifest).replaceFirst("\"owner_started_at\": \"[^\"]+\"",
				"\"owner_started_at\": \"0\""));
		}

		@Override
		public void close() throws IOException
		{
			if (served != null)
				served.close();
			cleanup.close();
			jvm.close();
		}
	}
}
