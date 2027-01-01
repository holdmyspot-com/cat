package com.holdmyspot.cat.codex.runner.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static java.nio.charset.StandardCharsets.ISO_8859_1;
import static org.testng.Assert.expectThrows;

import com.holdmyspot.cat.codex.optimizer.CodexSessions;
import com.holdmyspot.cat.codex.runner.CodexAuthentication;
import com.holdmyspot.cat.codex.runner.CodexRunner;
import com.holdmyspot.cat.codex.runner.CodexRunnerCli;
import com.holdmyspot.cat.codex.runner.CodexSessionLogin;
import com.holdmyspot.cat.codex.secrets.CodexSessionsSecrets;
import com.holdmyspot.cat.common.Platform;
import com.holdmyspot.cat.common.StubbedPrograms;
import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.fakes.test.GitWorkTrees;
import com.holdmyspot.cat.common.fakes.test.GitWorkTrees.Holding;
import com.holdmyspot.cat.common.fakes.test.TestJvmScope;
import com.holdmyspot.cat.common.fakes.test.Yielding;
import com.holdmyspot.cat.common.git.Git;
import com.holdmyspot.cat.common.optimizer.adapter.RunnerSessions;
import com.holdmyspot.cat.common.optimizer.contract.Part;
import com.holdmyspot.cat.common.optimizer.contract.TestWorkspace;
import com.holdmyspot.cat.common.optimizer.contract.TrialProfile;
import com.holdmyspot.cat.common.optimizer.inventory.Sha256;
import com.holdmyspot.cat.common.optimizer.port.SessionRequest;
import com.holdmyspot.cat.common.optimizer.port.SessionResult;
import com.holdmyspot.cat.common.optimizer.port.SessionRole;
import com.holdmyspot.cat.common.runner.AuthenticationOptions;
import com.holdmyspot.cat.common.runner.HarnessCapacity;
import com.holdmyspot.cat.common.runner.HarnessRunnerOptions;
import com.holdmyspot.cat.common.runner.HarnessTemporaryRoot;
import com.holdmyspot.cat.common.runner.LiveNestedSession;
import com.holdmyspot.cat.common.runner.NestedSession;
import com.holdmyspot.cat.common.runner.NestedSessionManager;
import com.holdmyspot.cat.common.runner.SessionRequestAccess;
import com.holdmyspot.cat.common.runner.SessionRequestForwarder;
import com.holdmyspot.cat.common.runner.fakes.test.RequestingNestedSession;
import com.holdmyspot.cat.common.runner.fakes.test.RequestingServedSession;
import com.holdmyspot.cat.common.runner.fakes.test.ScriptedHarness.Turn;
import com.holdmyspot.cat.common.runner.fakes.test.ScriptedHarness;
import com.holdmyspot.cat.common.runner.launcher.RunnerArguments;
import com.holdmyspot.cat.common.runner.login.CodexLoginService;
import com.holdmyspot.cat.common.runner.policy.CheckedProgramFile;
import com.holdmyspot.cat.common.runner.policy.ChildPolicy;
import com.holdmyspot.cat.common.runner.policy.ExtraPermissions;
import com.holdmyspot.cat.common.runner.policy.ParentPolicy;
import com.holdmyspot.cat.common.runner.policy.ParentWrites;
import com.holdmyspot.cat.common.runner.policy.PolicyBoundFile;
import com.holdmyspot.cat.common.runner.policy.RunnerInputFile;
import com.holdmyspot.cat.common.runner.policy.SessionRefusedException;
import com.holdmyspot.cat.common.test.RelativePathEntries;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintWriter;
import java.io.StringReader;
import java.io.StringWriter;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.PosixFilePermission;
import java.nio.file.attribute.PosixFilePermissions;
import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.stream.Stream;
import org.testng.SkipException;
import org.testng.annotations.DataProvider;
import org.testng.annotations.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;
import tools.jackson.dataformat.toml.TomlMapper;

/**
 * Starts Codex sessions in a harness home of the caller's choice through {@link CodexRunner#start}, with a stand-in for
 * the Codex app-server, and shows that the runner leaves the folder as it was: the login, the configuration, the key
 * file's name and a marker that the user keeps there, however the session ends. It also shows that the project that
 * such a launch prepares commits the workspace's files in its baseline commit, apart from those of a
 * stub directory, which {@code codex} program a sandboxed session's launch starts, and what a session's
 * configuration, which a session in a harness home takes on its command line, records about trust in the working
 * directory that the stand-in receives, by whether the session that requests it has a sandbox.
 */
public final class CodexHarnessHomeLaunchTest
{
	/**
	 * The ID of the thread that the stand-in for the app-server reports, which a later start continues.
	 */
	private static final String THREAD = "thread-1";

	/**
	 * The text that each file that a test denies reading holds, and that no other file holds.
	 */
	private static final String WITHHELD = "withheld-content";

	/**
	 * Creates the test.
	 */
	public CodexHarnessHomeLaunchTest()
	{
	}

	/**
	 * Verifies that a session that ends normally leaves the harness home as it was, apart from the rollout that the
	 * session's Codex writes below the folder's {@code sessions} directory.
	 *
	 * @throws IOException if a fixture cannot be created
	 */
	// Requirement: R-I108
	@Test(timeOut = 60_000)
	public void endingSessionLeavesHome() throws IOException
	{
		try (Launch launch = new Launch())
		{
			Map<String, String> before = snapshot(launch.home);

			try (LiveNestedSession session = launch.start(launch.fakeCodex(true)))
			{
				requireThat(session.processIsAlive(), "alive").isTrue();
			}

			requireThat(Files.readString(launch.homeLog), "codexHome").isEqualTo(launch.home + "\n");
			requireThat(Files.readString(launch.arguments), "arguments").contains("-c").contains("app-server");
			requireThat(snapshot(launch.home), "afterEnd").isEqualTo(before);
		}
	}

	/**
	 * Verifies that a launch that fails after its nested session exists, because the app-server ends before it answers,
	 * leaves the harness home as it was and does not delete the key file's name, which is the user's own file there.
	 *
	 * @throws IOException if a fixture cannot be created
	 */
	// Requirement: R-I108
	@Test(timeOut = 60_000)
	public void failedLaunchLeavesHome() throws IOException
	{
		try (Launch launch = new Launch())
		{
			Map<String, String> before = snapshot(launch.home);

			try
			{
				launch.start(launch.fakeCodex(false));
				throw new AssertionError("The launch started");
			}
			catch (IOException _)
			{
				// The app-server ended before it answered
			}

			requireThat(Files.isDirectory(launch.results.resolve("codex")), "nestedSessionCreated").isTrue();
			requireThat(snapshot(launch.home), "afterFailure").isEqualTo(before);
			requireThat(Files.readString(CodexAuthentication.keyFile(launch.home)), "keyFile").
				isEqualTo(Launch.KEY_FILE_CONTENT);
		}
	}

	/**
	 * Verifies that a session that is interrupted while its app-server runs, and then closed, leaves the harness home as
	 * it was.
	 *
	 * @throws IOException if a fixture cannot be created
	 */
	// Requirement: R-I108
	@Test(timeOut = 60_000)
	public void interruptedSessionLeavesHome() throws IOException
	{
		try (Launch launch = new Launch())
		{
			Map<String, String> before = snapshot(launch.home);

			try (LiveNestedSession session = launch.start(launch.fakeCodex(true)))
			{
				try
				{
					session.interrupt();
				}
				catch (IOException _)
				{
					// The stand-in has no turn to interrupt
				}
			}

			requireThat(snapshot(launch.home), "afterInterrupt").isEqualTo(before);
		}
	}

	/**
	 * Verifies that a launch is refused with the refusal status, naming the folder's configuration file and the setting,
	 * before any session starts, when the harness home's {@code config.toml} has entries in the permission profile that
	 * CAT gives the session, and that the refusal leaves the folder as it was.
	 *
	 * @throws IOException if a fixture cannot be created
	 */
	// Requirement: R-I108
	@Test(timeOut = 60_000)
	public void refusesWideningConfiguration() throws IOException
	{
		try (Launch launch = new Launch())
		{
			Path configuration = Files.writeString(launch.home.resolve("config.toml"), """
				[permissions.cat-runner.filesystem]
				"/" = "write"
				""");
			Map<String, String> before = snapshot(launch.home);
			StringWriter errors = new StringWriter();

			int status = launch.run(List.of("--harness-home", launch.home.toString()), errors);

			requireThat(status, "status").isEqualTo(HarnessRunnerOptions.REFUSED_LAUNCH_STATUS);
			requireThat(errors.toString(), "errors").contains(configuration.toString()).
				contains("permissions.cat-runner.filesystem");
			requireThat(Files.exists(launch.results), "results").isFalse();
			requireThat(snapshot(launch.home), "afterRefusal").isEqualTo(before);
		}
	}

	/**
	 * Verifies that a launch that continues a nested session whose recorded harness home no longer exists is refused
	 * with the refusal status and a message that names the folder, and that nothing starts.
	 *
	 * @throws IOException if a fixture cannot be created
	 */
	// Requirement: R-I108
	@Test(timeOut = 60_000)
	public void resumeRefusesMissingHome() throws IOException
	{
		try (Launch launch = new Launch())
		{
			Path gone = launch.root.resolve("gone-home");
			String slot = NestedSessionManager.newSlotId(Clock.systemUTC());
			Path recorded = Files.createDirectories(launch.results.resolve("codex").resolve(slot));
			Files.writeString(recorded.resolve("launch.json"), """
				{"schema_version": 1, "arguments": ["--project", "%s", "--harness-home", "%s"]}
				""".formatted(launch.project, gone));
			StringWriter errors = new StringWriter();

			int status = launch.run(List.of("--slot-id", slot, "--resume-slot", "thread-1"), errors);

			requireThat(status, "status").isEqualTo(HarnessRunnerOptions.REFUSED_LAUNCH_STATUS);
			requireThat(errors.toString(), "errors").contains(gone.toString()).contains("existing folder");
			requireThat(Files.exists(gone), "goneCreated").isFalse();
		}
	}

	/**
	 * Verifies that a launch that continues a nested session is refused, with a {@link SessionRefusedException} that
	 * names the recorded harness home, before the runner runs Codex, when the commands of a sandboxed session above it
	 * may write that folder in one reading of their policy, and that the nested session continues when they may write it
	 * in no reading.
	 *
	 * @throws IOException if a fixture cannot be created
	 */
	@Test(timeOut = 60_000)
	public void refusesResumeInWritableHarnessHome() throws IOException
	{
		try (Launch launch = new Launch())
		{
			launch.slot = NestedSessionManager.newSlotId(Clock.systemUTC());
			String codex = launch.fakeCodex(true);
			Path sessionDirectory;
			try (LiveNestedSession session = launch.start(codex))
			{
				launch.manager.recordHarnessSession(session.nestedSession(), THREAD);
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
			Files.delete(launch.runLog);

			try
			{
				launch.resume("writable", Path.of(codex), List.of(elsewhere, overHome), launch.issuePermit(manifest));
				throw new AssertionError("The launch was not refused");
			}
			catch (SessionRefusedException e)
			{
				requireThat(e.getMessage(), "message").
					contains("Deny the session's commands writes to " + launch.home + ",");
			}
			requireThat(Files.exists(launch.runLog), "codexRanForWritableHome").isFalse();

			launch.resume("unwritable", Path.of(codex), List.of(elsewhere), launch.issuePermit(manifest));
			requireThat(Files.exists(launch.runLog), "codexRanForUnwritableHome").isTrue();
		}
	}

	/**
	 * Verifies that a launch that continues a nested session is refused, with a {@link SessionRefusedException} that
	 * names the recorded trial plugin, before the runner runs Codex, when the commands of a sandboxed session above it
	 * may write that plugin's folder in one reading of their policy, and that the nested session continues when they
	 * may write it in no reading.
	 *
	 * @throws IOException if a fixture cannot be created
	 */
	@Test(timeOut = 60_000)
	public void refusesResumeWithWritablePlugin() throws IOException
	{
		try (Launch launch = new Launch())
		{
			// A harness home takes no plugin
			launch.unsandboxedInOwnHome = true;
			launch.slot = NestedSessionManager.newSlotId(Clock.systemUTC());
			String codex = launch.fakeCodex(true);
			Path plugin = launch.root.resolve("own-plugin");
			Files.writeString(Files.createDirectories(plugin.resolve(".codex-plugin")).resolve("plugin.json"), """
				{"name": "own"}
				""");
			Path sessionDirectory;
			try (LiveNestedSession session = launch.start(codex))
			{
				launch.manager.recordHarnessSession(session.nestedSession(), THREAD);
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
			Files.delete(launch.runLog);
			// The login that the continued session takes, since it has no harness home
			CodexSourceHomes.apiKeyLogin(launch.root.resolve("runner-home/.codex"));

			try
			{
				launch.resume("writable", Path.of(codex), List.of(elsewhere, overPlugin), launch.issuePermit(manifest));
				throw new AssertionError("The launch was not refused");
			}
			catch (SessionRefusedException e)
			{
				requireThat(e.getMessage(), "message").contains("CAT does not run the plugin " + plugin);
			}
			requireThat(Files.exists(launch.runLog), "codexRanForWritablePlugin").isFalse();

			launch.resume("unwritable", Path.of(codex), List.of(elsewhere), launch.issuePermit(manifest));
			requireThat(Files.exists(launch.runLog), "codexRanForUnwritablePlugin").isTrue();
		}
	}

	/**
	 * Verifies that a session started with a workspace holds the workspace's files in its project's baseline commit,
	 * because the runner copies them before it commits, so that a worktree added from that commit, as a child agent's
	 * is, holds them too. A workspace file that the workspace's {@code .gitignore} ignores reaches the project but
	 * stays out of the commit and so out of the worktree.
	 *
	 * @throws IOException if a fixture cannot be created
	 */
	// Requirement: R-I122
	@Test(timeOut = 60_000)
	public void baselineCommitHoldsWorkspace() throws IOException
	{
		try (Launch launch = new Launch())
		{
			Path workspace = launch.root.resolve("workspace");
			Path queues = Files.createDirectories(workspace.resolve("queues"));
			Files.writeString(queues.resolve("alpha.md"), "alpha queue\n");
			Files.writeString(workspace.resolve(".gitignore"), "scratch.log\n");
			Files.writeString(workspace.resolve("scratch.log"), "ignored\n");

			try (LiveNestedSession session = launch.start(launch.fakeCodex(true), workspace))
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
	 * Verifies that a key file that the source's token command names by a relative path, also when it names the file by
	 * an absolute path too, is in the session's project, where the session's commands cannot read it and no commit holds
	 * it. A key file of the project or a workspace that the command names only by an absolute path or a path under
	 * {@code ~/} is neither in the session's project, nor in a commit of it, nor in the copy that the session's file
	 * changes are compared with. The same holds for the login files of a source home that lies in the project.
	 *
	 * @throws IOException          if a fixture cannot be created
	 * @throws InterruptedException if the test is interrupted
	 */
	@Test(timeOut = 60_000)
	public void deniesCopiesOfKeyFiles() throws IOException, InterruptedException
	{
		try (Launch launch = new Launch();
			TemporaryDirectories cleanup = new TemporaryDirectories();
			CodexLoginService service = CodexLoginServices.start(cleanup, new CodexLoginServices.Keyring(null)))
		{
			launch.sandboxed = true;
			launch.loginService = service;
			Path workspace = launch.root.resolve("workspace");
			// A source home inside the project, so that a ~/ path of the command leads into the project
			launch.sourceHome = CodexSourceHomes.create(launch.project, "agent-home");
			CodexSourceHomes.secret(launch.project.resolve("relative.key"));
			Path absoluteKey = CodexSourceHomes.secret(Files.createDirectories(launch.project.resolve("keys")).
				resolve("absolute.key"));
			CodexSourceHomes.secret(Files.createDirectories(launch.sourceHome.resolve("keys")).resolve("home.key"));
			Path workspaceKey = CodexSourceHomes.secret(Files.createDirectories(workspace.resolve("keys")).
				resolve("workspace.key"));
			Path codexFolder = launch.sourceHome.resolve(".codex");
			CodexSourceHomes.apiKeyLogin(codexFolder);
			CodexSourceHomes.secret(Files.createDirectories(codexFolder.resolve("secrets")).resolve("codex_auth.age"));
			CodexSourceHomes.configuration(codexFolder, """
				model_provider = "gateway"
				[model_providers.gateway]
				base_url = "https://gateway.example/v1"
				[model_providers.gateway.auth]
				command = "cat"
				args = ["relative.key", "%s", "%s", "~/keys/home.key", "%s"]
				cwd = "%s"
				[model_providers.other]
				base_url = "https://other.example/v1"
				experimental_bearer_token = "inline-token"
				""".formatted(launch.project.resolve("relative.key"), absoluteKey, workspaceKey, launch.project));

			try (LiveNestedSession session = launch.start(launch.fakeCodex(true), workspace))
			{
				Path sessionDirectory = session.nestedSession().directory();
				Path project = sessionDirectory.resolve("project");
				JsonNode configuration = TomlMapper.builder().build().readTree(Files.readString(sessionDirectory.
					resolve("home/.codex/config.toml")));
				// The profile that the thread names holds the session's denials
				String profile = launch.requestedParameters("thread/start").path("permissions").asString("");
				JsonNode filesystem = configuration.path("permissions").path(profile).path("filesystem");
				Path initialProject = sessionDirectory.resolve("initial-project");
				requireThat(Files.exists(initialProject.resolve("relative.key")), "initialCopyExists").isTrue();
				// Either the profile denies the folder that holds the copy, or the app-server's mounts hide the copy. A
				// list shows the second only if it holds a file of the session's project, which proves that find
				// searched the session's folder
				String sessionFiles = Files.readString(launch.sessionFilesLog);
				boolean mountsHideInitialProject = sessionFiles.contains("/../../project/README.md\n") &&
					!sessionFiles.contains("/../../initial-project/");
				boolean initialProjectHidden = isUnderDenial(filesystem, initialProject) || mountsHideInitialProject;
				requireThat(initialProjectHidden, "initialProjectHidden").isTrue();
				Path relativeCopy = project.resolve("relative.key");
				requireThat(Files.readString(relativeCopy), "copy").isEqualTo(CodexSourceHomes.SECRET);
				// The session may write its project, so only an entry of the copy's own denies reading it
				requireThat(filesystem.path(relativeCopy.toString()).asString(""), "access").isEqualTo("deny");
				expectThrows(IOException.class, () -> new Git(project).run("show", "HEAD:relative.key"));
				for (String key : List.of("keys/absolute.key", "agent-home/keys/home.key", "keys/workspace.key",
					"agent-home/.codex/auth.json", "agent-home/.codex/secrets/codex_auth.age",
					"agent-home/.codex/config.toml"))
				{
					requireNoCopy(project, key);
				}
			}
		}
	}

	/**
	 * Returns configurations of a harness home, with and without a token.
	 *
	 * @return the content of each {@code config.toml}
	 */
	@DataProvider
	public static Object[][] harnessConfigurations()
	{
		return new Object[][]
		{
			{"""
				model_provider = "gateway"
				[model_providers.gateway]
				base_url = "https://gateway.example/v1"
				experimental_bearer_token = "inline-token"
				"""},
			// A token in a table that CAT does not read the login from
			{"""
				model = "mine"
				[mcp_servers.other]
				command = "cat"
				env = {SERVICE_TOKEN = "inline-token"}
				"""}
		};
	}

	/**
	 * Verifies that a sandboxed session of a harness home that lies in the project has in its project no copy of a file
	 * of the home that can hold a login, whatever the file holds, neither at its start nor after a resume that finds
	 * copies which an earlier launch left: {@code auth.json}, the keyring's encrypted file, and {@code config.toml}. No
	 * commit of its project holds them, another file of the home stays, and its Codex takes the login from the harness
	 * home. Its commands cannot read the keyring's encrypted file where it is.
	 *
	 * @param configuration the content of the home's {@code config.toml}
	 * @throws IOException          if a fixture cannot be created or a launch fails
	 * @throws InterruptedException if the test is interrupted
	 */
	@Test(dataProvider = "harnessConfigurations", timeOut = 60_000)
	public void keepsNoCopyOfHarnessLogin(String configuration) throws IOException, InterruptedException
	{
		try (Launch launch = new Launch())
		{
			launch.sandboxed = true;
			launch.sandboxedInHarnessHome = true;
			launch.slot = NestedSessionManager.newSlotId(Clock.systemUTC());
			launch.home = Files.move(launch.home, launch.project.resolve("agent-home"));
			CodexSourceHomes.secret(Files.createDirectories(launch.home.resolve("secrets")).
				resolve("codex_auth.age"));
			Files.writeString(launch.home.resolve("config.toml"), configuration);
			List<String> loginFiles = List.of("agent-home/auth.json", "agent-home/secrets/codex_auth.age",
				"agent-home/config.toml");
			Path sessionDirectory;
			try (LiveNestedSession session = launch.start(launch.fakeCodex(true)))
			{
				launch.manager.recordHarnessSession(session.nestedSession(), THREAD);
				sessionDirectory = session.nestedSession().directory();
				requireThat(Files.readString(launch.homeLog), "codexHome").isEqualTo(launch.home + "\n");
				Path project = sessionDirectory.resolve("project");
				for (String file : loginFiles)
					requireNoCopy(project, file);
				requireThat(Files.readString(project.resolve("agent-home/marker")), "otherFile").isEqualTo("kept");
				JsonNode filesystem = launch.readCommandLineSetting("permissions").path("permissions").
					path(launch.requestedParameters("thread/start").path("permissions").asString("")).path("filesystem");
				requireThat(isUnderDenial(filesystem, launch.home.resolve("secrets/codex_auth.age")), "isDenied").isTrue();
			}
			Launch.endOwner(sessionDirectory);
			leaveCopies(sessionDirectory, launch.project, loginFiles);
			launch.resumedSession = THREAD;

			try (LiveNestedSession session = launch.start(launch.fakeCodex(true)))
			{
				requireThat(Files.readString(launch.homeLog), "codexHome").isEqualTo(launch.home + "\n");
				for (String file : loginFiles)
					requireNoCopy(session.nestedSession().directory().resolve("project"), file);
			}
		}
	}

	/**
	 * Verifies that a sandboxed session whose source home lies in the project has in its project no copy of a file of
	 * that home that can hold a login of either harness, whatever the file holds, and that it cannot read such a file
	 * where it is.
	 *
	 * @throws IOException          if a fixture cannot be created or the launch fails
	 * @throws InterruptedException if the test is interrupted
	 */
	@Test(timeOut = 60_000)
	public void keepsNoCopyOfSourceLogins() throws IOException, InterruptedException
	{
		try (Launch launch = new Launch();
			TemporaryDirectories cleanup = new TemporaryDirectories();
			CodexLoginService service = CodexLoginServices.start(cleanup, new CodexLoginServices.Keyring(null)))
		{
			launch.sandboxed = true;
			launch.loginService = service;
			launch.sourceHome = CodexSourceHomes.create(launch.project, "agent-home");
			Files.writeString(launch.sourceHome.resolve("marker"), "kept");
			List<String> loginFiles = List.of(".codex/auth.json", ".codex/config.toml", ".codex/secrets/codex_auth.age",
				".claude/.credentials.json", ".claude/settings.json", ".claude/settings.local.json",
				".claude/.claude.json", ".claude/backups/.claude.json.backup.1767225600000", ".claude.json",
				".cat/claude/.credentials.json");
			for (String file : loginFiles)
			{
				Path original = launch.sourceHome.resolve(file);
				Files.createDirectories(original.getParent());
				CodexSourceHomes.secret(original);
			}
			Path codexFolder = launch.sourceHome.resolve(".codex");
			CodexSourceHomes.apiKeyLogin(codexFolder);
			CodexSourceHomes.configuration(codexFolder, "model = \"mine\"\n");

			try (LiveNestedSession session = launch.start(launch.fakeCodex(true)))
			{
				Path sessionDirectory = session.nestedSession().directory();
				JsonNode filesystem = TomlMapper.builder().build().
					readTree(Files.readString(sessionDirectory.resolve("home/.codex/config.toml"))).
					path("permissions").
					path(launch.requestedParameters("thread/start").path("permissions").asString("")).
					path("filesystem");
				Path project = sessionDirectory.resolve("project");
				for (String file : loginFiles)
				{
					requireNoCopy(project, "agent-home/" + file);
					Path original = launch.sourceHome.resolve(file);
					requireThat(isUnderDenial(filesystem, original), "isDenied(" + file + ")").isTrue();
				}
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
	 * cannot read such a file where it is. This holds wherever the session's own login comes from.
	 *
	 * @param origin where the session's login comes from
	 * @throws IOException          if a fixture cannot be created or a launch fails
	 * @throws InterruptedException if the test is interrupted
	 */
	@Test(dataProvider = "loginOrigins", timeOut = 60_000)
	public void keepsNoCopyOfRunnerLogins(LoginOrigin origin) throws IOException, InterruptedException
	{
		try (Launch launch = new Launch();
			TemporaryDirectories cleanup = new TemporaryDirectories();
			CodexLoginService service = CodexLoginServices.start(cleanup, new CodexLoginServices.Keyring(null)))
		{
			launch.sandboxed = true;
			launch.slot = NestedSessionManager.newSlotId(Clock.systemUTC());
			launch.runnerHome = CodexSourceHomes.create(launch.project, "runner-home");
			launch.runnerVariables = Map.of("CLAUDE_CONFIG_DIR", launch.project.resolve("runner-claude").toString(),
				"CODEX_HOME", launch.project.resolve("runner-codex").toString());
			List<String> loginFiles = writeRunnerLogins(launch.project);
			switch (origin)
			{
				case HARNESS_HOME -> launch.sandboxedInHarnessHome = true;
				case SOURCE_HOME ->
				{
					launch.loginService = service;
					launch.sourceHome = CodexSourceHomes.create(launch.root, "source-home");
					CodexSourceHomes.apiKeyLogin(launch.sourceHome.resolve(".codex"));
				}
				case RUNNER ->
				{
					launch.loginService = service;
					launch.usesRunnerLogin = true;
				}
			}

			Path sessionDirectory;
			try (LiveNestedSession session = launch.start(launch.fakeCodex(true)))
			{
				launch.manager.recordHarnessSession(session.nestedSession(), THREAD);
				sessionDirectory = session.nestedSession().directory();
				for (String file : loginFiles)
					requireNoCopy(sessionDirectory.resolve("project"), file);
				requireLoginsDenied(launch, sessionDirectory, "thread/start", origin, loginFiles);
			}
			Launch.endOwner(sessionDirectory);
			leaveCopies(sessionDirectory, launch.project, loginFiles);
			launch.resumedSession = THREAD;

			try (LiveNestedSession session = launch.start(launch.fakeCodex(true)))
			{
				Path resumedDirectory = session.nestedSession().directory();
				for (String file : loginFiles)
					requireNoCopy(resumedDirectory.resolve("project"), file);
				requireLoginsDenied(launch, resumedDirectory, "thread/resume", origin, loginFiles);
			}
		}
	}

	/**
	 * Writes, into the home folder {@code runner-home} and the configuration folders {@code runner-claude} and
	 * {@code runner-codex} of a project, each file that can hold a login of either harness.
	 *
	 * @param project the project
	 * @return the files, relative to the project
	 * @throws IOException if a file cannot be written
	 */
	private static List<String> writeRunnerLogins(Path project) throws IOException
	{
		List<String> files = List.of("runner-home/.codex/auth.json", "runner-home/.codex/config.toml",
			"runner-home/.codex/secrets/codex_auth.age", "runner-home/.claude/.credentials.json",
			"runner-home/.claude/settings.json", "runner-home/.claude/settings.local.json",
			"runner-home/.claude/.claude.json", "runner-home/.claude/backups/.claude.json.backup.1767225600000",
			"runner-home/.claude.json", "runner-home/.cat/claude/.credentials.json", "runner-claude/.credentials.json",
			"runner-claude/settings.json", "runner-claude/settings.local.json", "runner-claude/.claude.json",
			"runner-claude/backups/.claude.json.backup.1767225600000", "runner-codex/auth.json",
			"runner-codex/config.toml", "runner-codex/secrets/codex_auth.age");
		for (String file : files)
		{
			Path original = project.resolve(file);
			Files.createDirectories(original.getParent());
			CodexSourceHomes.secret(original);
		}
		Path codexFolder = project.resolve("runner-codex");
		CodexSourceHomes.apiKeyLogin(codexFolder);
		CodexSourceHomes.configuration(codexFolder, "model = \"mine\"\n");
		return files;
	}

	/**
	 * Requires that the permission profile that a session's thread names denies reading each login file where it is.
	 * A session in a harness home receives that profile on its command line, and any other session in the configuration
	 * of its own Codex home.
	 *
	 * @param launch           the launch
	 * @param sessionDirectory the session's directory
	 * @param method           the method of the request that started or continued the session's thread
	 * @param origin           where the session's login comes from
	 * @param loginFiles       the login files, relative to the project
	 * @throws IOException if what the session received cannot be read
	 */
	private static void requireLoginsDenied(Launch launch, Path sessionDirectory, String method, LoginOrigin origin,
		List<String> loginFiles) throws IOException
	{
		JsonNode configuration;
		if (origin == LoginOrigin.HARNESS_HOME)
			configuration = launch.readCommandLineSetting("permissions");
		else
		{
			configuration = TomlMapper.builder().build().
				readTree(Files.readString(sessionDirectory.resolve("home/.codex/config.toml")));
		}
		JsonNode filesystem = configuration.path("permissions").
			path(launch.requestedParameters(method).path("permissions").asString("")).path("filesystem");
		for (String file : loginFiles)
			requireThat(isUnderDenial(filesystem, launch.project.resolve(file)), "isDenied(" + file + ")").isTrue();
	}

	/**
	 * Verifies that no copy of a session holds a key file that the launch denies reading, also when the source's token
	 * command names the file by a relative path, and that a resume is refused that denies reading a key file that the
	 * session's project holds.
	 *
	 * @throws IOException          if a fixture cannot be created or a launch fails
	 * @throws InterruptedException if the test is interrupted
	 */
	@Test(timeOut = 60_000)
	public void leavesOutDeniedTokenKey() throws IOException, InterruptedException
	{
		// The launch closes before the service: the login that a refused resume opened still needs the service
		try (TemporaryDirectories cleanup = new TemporaryDirectories();
			CodexLoginService service = CodexLoginServices.start(cleanup, new CodexLoginServices.Keyring(null));
			Launch launch = new Launch())
		{
			launch.sandboxed = true;
			launch.loginService = service;
			launch.slot = NestedSessionManager.newSlotId(Clock.systemUTC());
			launch.sourceHome = CodexSourceHomes.create(launch.root, "agent-home");
			Path key = CodexSourceHomes.secret(launch.project.resolve("relative.key"));
			CodexSourceHomes.configuration(launch.sourceHome.resolve(".codex"), """
				model_provider = "gateway"
				[model_providers.gateway]
				base_url = "https://gateway.example/v1"
				[model_providers.gateway.auth]
				command = "cat"
				args = ["relative.key"]
				cwd = "%s"
				""".formatted(launch.project));
			launch.deniedReads = List.of(key);
			try (LiveNestedSession session = launch.start(launch.fakeCodex(true)))
			{
				requireNoCopy(session.nestedSession().directory().resolve("project"), "relative.key");
			}

			launch.deniedReads = List.of();
			launch.slot = NestedSessionManager.newSlotId(Clock.systemUTC());
			Path sessionDirectory;
			try (LiveNestedSession session = launch.start(launch.fakeCodex(true)))
			{
				launch.manager.recordHarnessSession(session.nestedSession(), THREAD);
				sessionDirectory = session.nestedSession().directory();
			}
			Launch.endOwner(sessionDirectory);
			launch.resumedSession = THREAD;
			launch.deniedReads = List.of(key);
			SessionRefusedException refusal = expectThrows(SessionRefusedException.class,
				() -> launch.start(launch.fakeCodex(true)));

			requireThat(refusal.getMessage(), "message").contains(key.toString());
		}
	}

	/**
	 * Verifies that the runner starts no session under Codex's {@code unelevated} Windows sandbox, which cannot deny a
	 * read, while the asking session is denied reading a path, and that the refused launch creates no nested session.
	 *
	 * @throws IOException if a fixture cannot be created
	 */
	@Test(timeOut = 60_000)
	public void unelevatedRefusesDeniedNewSession() throws IOException
	{
		// Requirement: R-I49
		try (Launch launch = new Launch())
		{
			launch.sandboxed = true;
			launch.platform = Platform.WINDOWS_X64;
			launch.sandboxSelection = Map.of("windows.sandbox", "unelevated");
			launch.policyDenials = List.of(launch.root.resolve("inherited-denial"));
			Files.createDirectories(launch.results);
			Map<String, String> before = snapshot(launch.results);

			SessionRefusedException refusal = expectThrows(SessionRefusedException.class,
				() -> launch.start(launch.fakeCodex(true)));

			requireThat(refusal.getMessage(), "message").contains("unelevated").contains("inherited-denial");
			requireThat(snapshot(launch.results), "results").isEqualTo(before);
		}
	}

	/**
	 * Verifies that the runner resumes no session under Codex's {@code unelevated} Windows sandbox while the asking
	 * session is denied reading a path, and that the refused resume changes nothing of the nested session.
	 *
	 * @throws IOException if a fixture cannot be created or the first launch fails
	 */
	@Test(timeOut = 60_000)
	public void unelevatedRefusesDeniedResume() throws IOException
	{
		// Requirement: R-I49
		try (Launch launch = new Launch())
		{
			launch.sandboxed = true;
			launch.slot = NestedSessionManager.newSlotId(Clock.systemUTC());
			Path sessionDirectory;
			try (LiveNestedSession session = launch.start(launch.fakeCodex(true)))
			{
				launch.manager.recordHarnessSession(session.nestedSession(), THREAD);
				sessionDirectory = session.nestedSession().directory();
			}
			Launch.endOwner(sessionDirectory);
			launch.resumedSession = THREAD;
			launch.platform = Platform.WINDOWS_X64;
			launch.sandboxSelection = Map.of("windows.sandbox", "unelevated");
			launch.policyDenials = List.of(launch.root.resolve("inherited-denial"));
			Map<String, String> before = snapshot(launch.results);

			SessionRefusedException refusal = expectThrows(SessionRefusedException.class,
				() -> launch.start(launch.fakeCodex(true)));

			requireThat(refusal.getMessage(), "message").contains("unelevated").contains("inherited-denial");
			requireThat(snapshot(launch.results), "results").isEqualTo(before);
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
					() -> launch.start(launch.fakeCodex(true), workspace));
				requireThat(refusal.getMessage(), "message").contains(folder.toString()).contains("all of the folder");
			}
			launch.deniedReads = List.of();
			launch.catDeniedReads = List.of(launch.project);
			Path sessionDirectory;
			try (LiveNestedSession session = launch.start(launch.fakeCodex(true), workspace))
			{
				launch.manager.recordHarnessSession(session.nestedSession(), THREAD);
				sessionDirectory = session.nestedSession().directory();
			}
			Launch.endOwner(sessionDirectory);
			launch.resumedSession = THREAD;
			launch.start(launch.fakeCodex(true), workspace).close();
			for (Path folder : folders)
			{
				launch.deniedReads = List.of(folder);
				SessionRefusedException refusal = expectThrows(SessionRefusedException.class,
					() -> launch.start(launch.fakeCodex(true), workspace));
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

			try (LiveNestedSession session = launch.start(launch.fakeCodex(true), workspace))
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
	 * Verifies that a resumed session cannot read a copy that its start hid, also when the source's token command no
	 * longer names the copied file, and that its project holds no copy of a login file of the source home that an
	 * earlier launch left.
	 *
	 * @throws IOException          if a fixture cannot be created or a launch fails
	 * @throws InterruptedException if the test is interrupted
	 */
	@Test(timeOut = 60_000)
	public void resumeDeniesCopiesOfRemovedKeys() throws IOException, InterruptedException
	{
		try (Launch launch = new Launch();
			TemporaryDirectories cleanup = new TemporaryDirectories();
			CodexLoginService service = CodexLoginServices.start(cleanup, new CodexLoginServices.Keyring(null)))
		{
			launch.sandboxed = true;
			launch.loginService = service;
			launch.slot = NestedSessionManager.newSlotId(Clock.systemUTC());
			launch.sourceHome = CodexSourceHomes.create(launch.project, "agent-home");
			Path codexFolder = launch.sourceHome.resolve(".codex");
			CodexSourceHomes.secret(launch.project.resolve("relative.key"));
			String configuration = """
				model_provider = "gateway"
				[model_providers.gateway]
				base_url = "https://gateway.example/v1"
				[model_providers.gateway.auth]
				command = "cat"
				args = ["%s"]
				cwd = "%s"
				""";
			CodexSourceHomes.configuration(codexFolder, configuration.formatted("relative.key", launch.project));
			Path sessionDirectory;
			try (LiveNestedSession session = launch.start(launch.fakeCodex(true)))
			{
				launch.manager.recordHarnessSession(session.nestedSession(), THREAD);
				sessionDirectory = session.nestedSession().directory();
			}
			Launch.endOwner(sessionDirectory);
			Path otherKey = CodexSourceHomes.secret(launch.root.resolve("other.key"));
			CodexSourceHomes.configuration(codexFolder, configuration.formatted(otherKey, launch.project));
			CodexSourceHomes.apiKeyLogin(codexFolder);
			leaveCopies(sessionDirectory, launch.project, List.of("agent-home/.codex/auth.json"));
			launch.resumedSession = THREAD;

			try (LiveNestedSession session = launch.start(launch.fakeCodex(true)))
			{
				JsonNode filesystem = TomlMapper.builder().build().
					readTree(Files.readString(sessionDirectory.resolve("home/.codex/config.toml"))).
					path("permissions").
					path(launch.requestedParameters("thread/resume").path("permissions").asString("")).
					path("filesystem");
				Path project = session.nestedSession().directory().resolve("project");
				requireThat(filesystem.path(project.resolve("relative.key").toString()).asString(""), "access").
					isEqualTo("deny");
				requireNoCopy(project, "agent-home/.codex/auth.json");
			}
		}
	}

	/**
	 * Returns the ways in which the session's project repository can hold a key file at the resume.
	 *
	 * @return for each case, what the session's commands do to the repository before the resume: nothing, delete the
	 *   file in a new commit, or add a file that the start did not commit
	 */
	@DataProvider
	public static Object[][] heldKeys()
	{
		return new Object[][]
			{
				{"committed_by_start"},
				{"deleted_later"},
				{"staged"},
				{"staged_in_linked_worktree"}
			};
	}

	/**
	 * Verifies that a resume is refused whose token command first names a key file that the session's project
	 * repository holds: in its current commit, only in an earlier one, or only in an index.
	 *
	 * @param holding what the session's commands do to the repository before the resume
	 * @throws IOException          if a fixture cannot be created or a launch fails
	 * @throws InterruptedException if the test is interrupted
	 */
	@Test(dataProvider = "heldKeys", timeOut = 60_000)
	public void resumeRefusesKeyInRepository(String holding) throws IOException, InterruptedException
	{
		try (Launch launch = new Launch();
			TemporaryDirectories cleanup = new TemporaryDirectories();
			CodexLoginService service = CodexLoginServices.start(cleanup, new CodexLoginServices.Keyring(null)))
		{
			launch.sandboxed = true;
			launch.loginService = service;
			launch.slot = NestedSessionManager.newSlotId(Clock.systemUTC());
			launch.sourceHome = CodexSourceHomes.create(launch.root, "agent-home");
			Path codexFolder = launch.sourceHome.resolve(".codex");
			Path key = CodexSourceHomes.secret(launch.project.resolve("later.key"));
			if (holding.startsWith("staged"))
				Files.writeString(launch.project.resolve(".gitignore"), "later.key\n");
			String configuration = """
				model_provider = "gateway"
				[model_providers.gateway]
				base_url = "https://gateway.example/v1"
				[model_providers.gateway.auth]
				command = "cat"
				args = ["%s"]
				""";
			CodexSourceHomes.configuration(codexFolder,
				configuration.formatted(CodexSourceHomes.secret(launch.root.resolve("outside.key"))));
			Path sessionDirectory;
			try (LiveNestedSession session = launch.start(launch.fakeCodex(true)))
			{
				launch.manager.recordHarnessSession(session.nestedSession(), THREAD);
				sessionDirectory = session.nestedSession().directory();
			}
			Launch.endOwner(sessionDirectory);
			Path project = sessionDirectory.resolve("project");
			switch (holding)
			{
				case "committed_by_start" ->
				{
				}
				case "deleted_later" ->
				{
					Git git = GitWorkTrees.inTestRepository(project);
					git.run("rm", "--quiet", "--", "later.key");
					git.run("-c", "user.name=test", "-c", "user.email=test@example.com", "-c", "commit.gpgSign=false",
						"commit", "--quiet", "--message", "delete");
				}
				case "staged" -> GitWorkTrees.hold(project, "later.key", Holding.INDEX);
				case "staged_in_linked_worktree" -> GitWorkTrees.hold(project, "later.key", Holding.LINKED_INDEX);
				default -> throw new AssertionError(holding);
			}
			CodexSourceHomes.configuration(codexFolder, configuration.formatted(key));
			launch.resumedSession = THREAD;

			SessionRefusedException refusal = expectThrows(SessionRefusedException.class,
				() -> launch.start(launch.fakeCodex(true)));
			// The refused launch leaves its login open, which can end only while the login service still runs
			launch.login.close();

			requireThat(refusal.getMessage(), "message").contains(key.toString()).contains("Start a new session");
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
				{"notes", Holding.INDEX, "staged"}
			};
	}

	/**
	 * Verifies that a resume is refused whose {@code --deny-read} names a file, or a folder of a file, that the
	 * session's project repository holds in an earlier commit or in its index, although no copy of the session holds it.
	 *
	 * @param denied  the denied path, relative to the project
	 * @param holding what the session's commands do to the repository
	 * @param where   the words with which the refusal says where the file is
	 * @throws IOException if a fixture cannot be created or a launch fails
	 */
	@Test(dataProvider = "namedPathsInRepository", timeOut = 60_000)
	public void resumeRefusesNamedPathInRepository(String denied, Holding holding, String where) throws IOException
	{
		try (Launch launch = new Launch())
		{
			launch.slot = NestedSessionManager.newSlotId(Clock.systemUTC());
			Path workspace = Files.createDirectories(launch.root.resolve("workspace"));
			Path sessionDirectory;
			try (LiveNestedSession session = launch.start(launch.fakeCodex(true), workspace))
			{
				launch.manager.recordHarnessSession(session.nestedSession(), THREAD);
				sessionDirectory = session.nestedSession().directory();
			}
			Launch.endOwner(sessionDirectory);
			Path project = sessionDirectory.resolve("project");
			Path own = project.resolve("notes/private.txt");
			Files.createDirectories(own.getParent());
			Files.writeString(own, "private");
			GitWorkTrees.hold(project, "notes/private.txt", holding);
			Files.delete(own);
			Files.delete(own.getParent());
			Path notes = Files.createDirectories(launch.project.resolve("notes"));
			CodexSourceHomes.secret(notes.resolve("private.txt"));
			launch.resumedSession = THREAD;
			launch.deniedReads = List.of(launch.project.resolve(denied));

			SessionRefusedException refusal = expectThrows(SessionRefusedException.class,
				() -> launch.start(launch.fakeCodex(true), workspace));

			requireThat(refusal.getMessage(), "message").contains(launch.project.resolve(denied).toString()).
				contains(where).contains("Start a new session");
		}
	}

	/**
	 * Verifies that a resume whose {@code --deny-read} names a file that no copy of the session holds is refused when
	 * CAT cannot read the index of the session's project repository.
	 *
	 * @throws IOException if a fixture cannot be created or a launch fails
	 */
	@Test(timeOut = 60_000)
	public void resumeRefusesUnreadableIndex() throws IOException
	{
		try (Launch launch = new Launch())
		{
			launch.slot = NestedSessionManager.newSlotId(Clock.systemUTC());
			Path workspace = Files.createDirectories(launch.root.resolve("workspace"));
			Path sessionDirectory;
			try (LiveNestedSession session = launch.start(launch.fakeCodex(true), workspace))
			{
				launch.manager.recordHarnessSession(session.nestedSession(), THREAD);
				sessionDirectory = session.nestedSession().directory();
			}
			Launch.endOwner(sessionDirectory);
			Path added = CodexSourceHomes.secret(launch.project.resolve("added.key"));
			launch.resumedSession = THREAD;
			launch.deniedReads = List.of(added);
			Path index = sessionDirectory.resolve("project/.git/index");
			Set<PosixFilePermission> originalMode = Files.getPosixFilePermissions(index);
			Files.setPosixFilePermissions(index, Set.of());
			if (Files.isReadable(index))
			{
				requireThat(Files.getPosixFilePermissions(index), "indexMode").isEmpty();
				throw new SkipException("This user reads what a mode grants no read access to");
			}
			try
			{
				SessionRefusedException refusal = expectThrows(SessionRefusedException.class,
					() -> launch.start(launch.fakeCodex(true), workspace));

				requireThat(refusal.getMessage(), "message").contains("Cannot tell").contains(added.toString());
			}
			finally
			{
				Files.setPosixFilePermissions(index, originalMode);
			}
		}
	}

	/**
	 * Returns the places where a session's project repository can hold a file that the session's commands added.
	 *
	 * @return for each case, where the repository holds the file and the words with which a refusal says so
	 */
	@DataProvider
	public static Object[][] addedFilePlaces()
	{
		return new Object[][]
			{
				{Holding.EARLIER_COMMIT, "in a commit"},
				{Holding.INDEX, "staged"}
			};
	}

	/**
	 * Verifies that a sandboxed resume is refused whose token command names by its absolute path a key file that a
	 * session without a sandbox, started with the file's relative path, put in its project repository, although no copy
	 * of the session holds the file any more.
	 *
	 * @param holding what the session's commands do to the repository
	 * @param where   the words with which the refusal says where the file is
	 * @throws IOException if a fixture cannot be created or a launch fails
	 */
	@Test(dataProvider = "addedFilePlaces", timeOut = 60_000)
	public void resumeRefusesHeldKeyCopy(Holding holding, String where) throws IOException
	{
		try (Launch launch = new Launch();
			TemporaryDirectories cleanup = new TemporaryDirectories();
			CodexLoginService service = CodexLoginServices.start(cleanup, new CodexLoginServices.Keyring(null)))
		{
			launch.loginService = service;
			// A session that runs in a harness home keeps no configuration that a sandboxed resume could continue from
			launch.unsandboxedInOwnHome = true;
			launch.slot = NestedSessionManager.newSlotId(Clock.systemUTC());
			launch.sourceHome = CodexSourceHomes.create(launch.root, "agent-home");
			Path codexFolder = launch.sourceHome.resolve(".codex");
			Path key = CodexSourceHomes.secret(launch.project.resolve("relative.key"));
			CodexSourceHomes.configuration(codexFolder, tokenConfiguration("relative.key", launch.project));
			Path workspace = Files.createDirectories(launch.root.resolve("workspace"));
			Path sessionDirectory = startResumable(launch, workspace);
			Path project = sessionDirectory.resolve("project");
			GitWorkTrees.hold(project, "relative.key", holding);
			Files.delete(project.resolve("relative.key"));
			Files.delete(sessionDirectory.resolve("initial-project/relative.key"));
			// The key has changed since the start, so only its place shows that the repository holds it
			Files.writeString(key, "the changed key\n");

			launch.sandboxed = true;
			CodexSourceHomes.configuration(codexFolder, tokenConfiguration(key.toString(), launch.project));
			SessionRefusedException refusal = expectThrows(SessionRefusedException.class,
				() -> launch.start(launch.fakeCodex(true), workspace));
			// The refused launch leaves its login open, which can end only while the login service still runs
			launch.login.close();

			requireThat(refusal.getMessage(), "message").contains(key.toString()).contains(where);
		}
	}

	/**
	 * Verifies that a resume goes ahead whose token command names a key file whose copy the start removed, also when the
	 * session has since committed and staged its own file at that place.
	 *
	 * @throws IOException if a fixture cannot be created or a launch fails
	 */
	@Test(timeOut = 60_000)
	public void resumeKeepsKeyRemovedAtStart() throws IOException
	{
		try (Launch launch = new Launch();
			TemporaryDirectories cleanup = new TemporaryDirectories();
			CodexLoginService service = CodexLoginServices.start(cleanup, new CodexLoginServices.Keyring(null)))
		{
			launch.sandboxed = true;
			launch.loginService = service;
			launch.slot = NestedSessionManager.newSlotId(Clock.systemUTC());
			launch.sourceHome = CodexSourceHomes.create(launch.root, "agent-home");
			Path key = CodexSourceHomes.secret(launch.project.resolve("later.key"));
			CodexSourceHomes.configuration(launch.sourceHome.resolve(".codex"),
				tokenConfiguration(key.toString(), launch.project));
			Path workspace = Files.createDirectories(launch.root.resolve("workspace"));
			Path project = startResumable(launch, workspace).resolve("project");
			holdOwnFile(project, "later.key");

			try (LiveNestedSession _ = launch.start(launch.fakeCodex(true), workspace))
			{
				requireThat(new Git(project).run("show", ":later.key"), "staged").contains("staged own file");
			}
		}
	}

	/**
	 * Verifies that a resume goes ahead whose {@code --deny-read} newly names the folder of a key file whose copy the
	 * start removed, after the session has committed its own file at that place. The resume searches the repository for
	 * the folder, and what it finds there is the session's own.
	 *
	 * @throws IOException if a fixture cannot be created or a launch fails
	 */
	@Test(timeOut = 60_000)
	public void resumeKeepsRemovedKeyUnderNewDenial() throws IOException
	{
		try (Launch launch = new Launch();
			TemporaryDirectories cleanup = new TemporaryDirectories();
			CodexLoginService service = CodexLoginServices.start(cleanup, new CodexLoginServices.Keyring(null)))
		{
			launch.sandboxed = true;
			launch.loginService = service;
			launch.slot = NestedSessionManager.newSlotId(Clock.systemUTC());
			launch.sourceHome = CodexSourceHomes.create(launch.root, "agent-home");
			Path keys = Files.createDirectories(launch.project.resolve("keys"));
			Path key = CodexSourceHomes.secret(keys.resolve("hidden.key"));
			CodexSourceHomes.configuration(launch.sourceHome.resolve(".codex"),
				tokenConfiguration(key.toString(), launch.project));
			Path workspace = Files.createDirectories(launch.root.resolve("workspace"));
			Path project = startResumable(launch, workspace).resolve("project");
			holdOwnFile(project, "keys/hidden.key");
			// A folder that a copy still holds, even an empty one, refuses the resume that denies it
			Files.delete(project.resolve("keys/hidden.key"));
			Files.delete(project.resolve("keys"));
			Files.deleteIfExists(project.resolveSibling("initial-project").resolve("keys"));
			launch.deniedReads = List.of(keys);

			try (LiveNestedSession _ = launch.start(launch.fakeCodex(true), workspace))
			{
				requireThat(new Git(project).run("show", "HEAD:keys/hidden.key"), "committed").
					contains("committed own file");
			}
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
			launch.sandboxed = true;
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

			launch.start(launch.fakeCodex(true), workspace).close();
		}
	}

	/**
	 * Verifies that a resume goes ahead whose {@code --deny-read} names the folder of a file that the start's
	 * {@code --deny-read} left out, also when the session has since committed and staged its own file at that file's
	 * place. The test removes the folder from both copies, because a folder in a copy at a newly denied place refuses
	 * the resume.
	 *
	 * @throws IOException if a fixture cannot be created or a launch fails
	 */
	@Test(timeOut = 60_000)
	public void resumeKeepsNamedPathLeftOut() throws IOException
	{
		try (Launch launch = new Launch())
		{
			launch.slot = NestedSessionManager.newSlotId(Clock.systemUTC());
			Path workspace = Files.createDirectories(launch.root.resolve("workspace"));
			Path notes = Files.createDirectories(launch.project.resolve("notes"));
			Path denied = Files.writeString(notes.resolve("private.txt"), "the source's notes");
			launch.deniedReads = List.of(denied);
			Path project = startResumable(launch, workspace).resolve("project");
			holdOwnFile(project, "notes/private.txt");
			Files.delete(project.resolve("notes/private.txt"));
			Files.delete(project.resolve("notes"));
			// A folder that a copy still holds, even an empty one, refuses the resume that denies it
			Files.delete(project.resolveSibling("initial-project").resolve("notes"));

			launch.deniedReads = List.of(notes);

			try (LiveNestedSession _ = launch.start(launch.fakeCodex(true), workspace))
			{
				requireThat(new Git(project).run("show", ":notes/private.txt"), "staged").contains("staged own file");
			}
		}
	}

	/**
	 * Returns ways in which the history of a session's project repository can become unreadable.
	 *
	 * @return the ways
	 */
	@DataProvider
	public static Object[][] unreadableHistories()
	{
		return new Object[][]{{"missing_objects"}, {"unreadable_head_reflog"}};
	}

	/**
	 * Verifies that a resume whose token command first names a key file in the project is refused when CAT cannot read
	 * the history of the session's project repository, and says that the session can be resumed once it is repaired.
	 *
	 * @param damage what keeps the history from being read
	 * @throws IOException if a fixture cannot be created or a launch fails
	 */
	@Test(dataProvider = "unreadableHistories", timeOut = 60_000)
	public void resumeRefusesUnreadableHistory(String damage) throws IOException
	{
		try (Launch launch = new Launch();
			TemporaryDirectories cleanup = new TemporaryDirectories();
			CodexLoginService service = CodexLoginServices.start(cleanup, new CodexLoginServices.Keyring(null)))
		{
			launch.sandboxed = true;
			launch.loginService = service;
			launch.slot = NestedSessionManager.newSlotId(Clock.systemUTC());
			launch.sourceHome = CodexSourceHomes.create(launch.root, "agent-home");
			Path codexFolder = launch.sourceHome.resolve(".codex");
			Files.writeString(launch.project.resolve(".gitignore"), "later.key\n");
			Path key = CodexSourceHomes.secret(launch.project.resolve("later.key"));
			CodexSourceHomes.configuration(codexFolder, tokenConfiguration(
				CodexSourceHomes.secret(launch.root.resolve("outside.key")).toString(), launch.project));
			Path workspace = Files.createDirectories(launch.root.resolve("workspace"));
			Path repository = startResumable(launch, workspace).resolve("project/.git");
			CodexSourceHomes.configuration(codexFolder, tokenConfiguration(key.toString(), launch.project));
			Path damaged = repository.resolve("logs/HEAD");
			if (damage.equals("missing_objects"))
				damaged = repository.resolve("objects");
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
					() -> launch.start(launch.fakeCodex(true), workspace));
				// The refused launch leaves its login open, which can end only while the login service still runs
				launch.login.close();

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
	 * Verifies that a resume is refused whose token command first names a key file whose content the session's project
	 * repository holds under another name.
	 *
	 * @throws IOException if a fixture cannot be created or a launch fails
	 */
	@Test(timeOut = 60_000)
	public void resumeRefusesKeyContent() throws IOException
	{
		try (Launch launch = new Launch();
			TemporaryDirectories cleanup = new TemporaryDirectories();
			CodexLoginService service = CodexLoginServices.start(cleanup, new CodexLoginServices.Keyring(null)))
		{
			launch.sandboxed = true;
			launch.loginService = service;
			launch.slot = NestedSessionManager.newSlotId(Clock.systemUTC());
			launch.sourceHome = CodexSourceHomes.create(launch.root, "agent-home");
			Path codexFolder = launch.sourceHome.resolve(".codex");
			Files.writeString(launch.project.resolve(".gitignore"), "later.key\n");
			Path key = CodexSourceHomes.secret(launch.project.resolve("later.key"));
			CodexSourceHomes.configuration(codexFolder, tokenConfiguration(
				CodexSourceHomes.secret(launch.root.resolve("outside.key")).toString(), launch.project));
			Path workspace = Files.createDirectories(launch.root.resolve("workspace"));
			Path project = startResumable(launch, workspace).resolve("project");
			Files.writeString(project.resolve("notes.txt"), Files.readString(key));
			new Git(project).run("add", "--", "notes.txt");

			CodexSourceHomes.configuration(codexFolder, tokenConfiguration(key.toString(), launch.project));
			SessionRefusedException refusal = expectThrows(SessionRefusedException.class,
				() -> launch.start(launch.fakeCodex(true), workspace));
			// The refused launch leaves its login open, which can end only while the login service still runs
			launch.login.close();

			requireThat(refusal.getMessage(), "message").contains(key.toString()).
				contains("holds its content in its project's repository");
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
				() -> launch.start(launch.fakeCodex(true), workspace));

			requireThat(refusal.getMessage(), "message").contains(secret.toString()).
				contains("holds its content in its project's repository");
		}
	}

	/**
	 * Verifies that a resume goes ahead whose denials are those of the start, with a key that the token command names by
	 * a relative path and a denied folder outside the project that holds an unreadable file.
	 *
	 * @throws IOException if a fixture cannot be created or a launch fails
	 */
	@Test(timeOut = 60_000)
	public void resumeIgnoresUnreadableFileDeniedAtStart() throws IOException
	{
		try (Launch launch = new Launch();
			TemporaryDirectories cleanup = new TemporaryDirectories();
			CodexLoginService service = CodexLoginServices.start(cleanup, new CodexLoginServices.Keyring(null)))
		{
			launch.loginService = service;
			launch.unsandboxedInOwnHome = true;
			launch.slot = NestedSessionManager.newSlotId(Clock.systemUTC());
			launch.sourceHome = CodexSourceHomes.create(launch.root, "agent-home");
			CodexSourceHomes.secret(launch.project.resolve("relative.key"));
			CodexSourceHomes.configuration(launch.sourceHome.resolve(".codex"),
				tokenConfiguration("relative.key", launch.project));
			Path workspace = Files.createDirectories(launch.root.resolve("workspace"));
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

			launch.start(launch.fakeCodex(true), workspace).close();
		}
	}

	/**
	 * Verifies that a sandboxed resume is refused that denies a file outside the project whose content a session
	 * without a sandbox committed to its project repository, although that session's start named the same file: nothing
	 * kept the session from reading it.
	 *
	 * @throws IOException if a fixture cannot be created or a launch fails
	 */
	@Test(timeOut = 60_000)
	public void resumeRefusesDenialUnenforcedAtStart() throws IOException
	{
		try (Launch launch = new Launch();
			TemporaryDirectories cleanup = new TemporaryDirectories();
			CodexLoginService service = CodexLoginServices.start(cleanup, new CodexLoginServices.Keyring(null)))
		{
			launch.loginService = service;
			// A session that runs in a harness home keeps no configuration that a sandboxed resume could continue from
			launch.unsandboxedInOwnHome = true;
			launch.slot = NestedSessionManager.newSlotId(Clock.systemUTC());
			launch.sourceHome = CodexSourceHomes.create(launch.root, "agent-home");
			CodexSourceHomes.configuration(launch.sourceHome.resolve(".codex"), tokenConfiguration(
				CodexSourceHomes.secret(launch.root.resolve("outside.key")).toString(), launch.project));
			Path workspace = Files.createDirectories(launch.root.resolve("workspace"));
			Path secret = Files.writeString(launch.root.resolve("outside.secret"), "the outside secret\n");
			launch.deniedReads = List.of(secret);
			Path project = startResumable(launch, workspace).resolve("project");
			Files.writeString(project.resolve("notes.txt"), Files.readString(secret));
			Git git = GitWorkTrees.inTestRepository(project);
			git.run("add", "--", "notes.txt");
			git.run("-c", "user.name=test", "-c", "user.email=test@example.com", "-c", "commit.gpgSign=false", "commit",
				"--quiet", "--message", "notes");

			launch.sandboxed = true;
			SessionRefusedException refusal = expectThrows(SessionRefusedException.class,
				() -> launch.start(launch.fakeCodex(true), workspace));
			// The refused launch leaves its login open, which can end only while the login service still runs
			launch.login.close();

			requireThat(refusal.getMessage(), "message").contains(secret.toString()).
				contains("holds its content in its project's repository");
		}
	}

	/**
	 * Verifies that a resume is refused that denies again a file outside the project that the start denied, an earlier
	 * resume let the session read and the session then committed to its project repository.
	 *
	 * @throws IOException if a fixture cannot be created or a launch fails
	 */
	@Test(timeOut = 60_000)
	public void resumeSearchesFileAllowedInBetween() throws IOException
	{
		try (Launch launch = new Launch();
			TemporaryDirectories cleanup = new TemporaryDirectories();
			CodexLoginService service = CodexLoginServices.start(cleanup, new CodexLoginServices.Keyring(null)))
		{
			launch.loginService = service;
			launch.sandboxed = true;
			launch.slot = NestedSessionManager.newSlotId(Clock.systemUTC());
			launch.sourceHome = CodexSourceHomes.create(launch.root, "agent-home");
			CodexSourceHomes.configuration(launch.sourceHome.resolve(".codex"), tokenConfiguration(
				CodexSourceHomes.secret(launch.root.resolve("outside.key")).toString(), launch.project));
			Path workspace = Files.createDirectories(launch.root.resolve("workspace"));
			Path secret = Files.writeString(launch.root.resolve("outside.secret"), "the outside secret\n");
			launch.deniedReads = List.of(secret);
			Path project = startResumable(launch, workspace).resolve("project");
			launch.deniedReads = List.of();
			launch.start(launch.fakeCodex(true), workspace).close();
			Launch.endOwner(project.getParent());
			Files.writeString(project.resolve("notes.txt"), Files.readString(secret));
			Git git = GitWorkTrees.inTestRepository(project);
			git.run("add", "--", "notes.txt");
			git.run("-c", "user.name=test", "-c", "user.email=test@example.com", "-c", "commit.gpgSign=false", "commit",
				"--quiet", "--message", "notes");

			launch.deniedReads = List.of(secret);
			SessionRefusedException refusal = expectThrows(SessionRefusedException.class,
				() -> launch.start(launch.fakeCodex(true), workspace));
			// The refused launch leaves its login open, which can end only while the login service still runs
			launch.login.close();

			requireThat(refusal.getMessage(), "message").contains(secret.toString()).
				contains("holds its content in its project's repository");
		}
	}

	/**
	 * Verifies that a resume is refused whose login first names a key file of the project that the session's repository
	 * holds, although the start's {@code --cat-folder-deny-read} named a folder that holds the project. A session can be
	 * given paths to read inside a folder that CAT names, so the start's record does not count it.
	 *
	 * @throws IOException          if a fixture cannot be created or a launch fails
	 * @throws InterruptedException if the test is interrupted
	 */
	@Test(timeOut = 60_000)
	public void resumeSearchesKeyUnderCatFolder() throws IOException, InterruptedException
	{
		try (Launch launch = new Launch();
			TemporaryDirectories cleanup = new TemporaryDirectories();
			CodexLoginService service = CodexLoginServices.start(cleanup, new CodexLoginServices.Keyring(null)))
		{
			launch.loginService = service;
			launch.unsandboxedInOwnHome = true;
			launch.slot = NestedSessionManager.newSlotId(Clock.systemUTC());
			launch.sourceHome = CodexSourceHomes.create(launch.root, "agent-home");
			Path codexFolder = launch.sourceHome.resolve(".codex");
			CodexSourceHomes.configuration(codexFolder, tokenConfiguration(
				CodexSourceHomes.secret(launch.root.resolve("outside.key")).toString(), launch.project));
			Path workspace = Files.createDirectories(launch.root.resolve("workspace"));
			launch.catFolders = List.of(launch.root);
			Path project = startResumable(launch, workspace).resolve("project");
			holdOwnFile(project, "keys/late.key");
			Files.delete(project.resolve("keys/late.key"));
			Files.createDirectories(launch.project.resolve("keys"));
			Path key = CodexSourceHomes.secret(launch.project.resolve("keys/late.key"));

			CodexSourceHomes.configuration(codexFolder, tokenConfiguration(key.toString(), launch.project));
			SessionRefusedException refusal = expectThrows(SessionRefusedException.class,
				() -> launch.start(launch.fakeCodex(true), workspace));
			// The refused launch leaves its login open, which can end only while the login service still runs
			launch.login.close();

			requireThat(refusal.getMessage(), "message").contains(key.toString()).contains("Start a new session");
		}
	}

	/**
	 * Verifies that a resume is refused whose login first names a key file that the session committed in its own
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
			TemporaryDirectories cleanup = new TemporaryDirectories();
			CodexLoginService service = CodexLoginServices.start(cleanup, new CodexLoginServices.Keyring(null)))
		{
			launch.loginService = service;
			launch.unsandboxedInOwnHome = true;
			launch.slot = NestedSessionManager.newSlotId(Clock.systemUTC());
			launch.sourceHome = CodexSourceHomes.create(launch.root, "agent-home");
			Path codexFolder = launch.sourceHome.resolve(".codex");
			CodexSourceHomes.configuration(codexFolder, tokenConfiguration(
				CodexSourceHomes.secret(launch.root.resolve("outside.key")).toString(), launch.project));
			Path workspace = Files.createDirectories(launch.root.resolve("workspace"));
			launch.deniedReads = List.of(Files.createDirectories(launch.results));
			Path project = startResumable(launch, workspace).resolve("project");
			holdOwnFile(project, "keys/late.key");
			Path key = project.resolve("keys/late.key");
			// A command's key file that others can read is refused for that reason alone
			Files.setPosixFilePermissions(key, PosixFilePermissions.fromString("rw-------"));

			CodexSourceHomes.configuration(codexFolder, tokenConfiguration(key.toString(), launch.project));
			SessionRefusedException refusal = expectThrows(SessionRefusedException.class,
				() -> launch.start(launch.fakeCodex(true), workspace));
			// The refused launch leaves its login open, which can end only while the login service still runs
			launch.login.close();

			requireThat(refusal.getMessage(), "message").contains(key.toString()).contains("Start a new session");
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
		try (Launch launch = new Launch();
			TemporaryDirectories cleanup = new TemporaryDirectories();
			CodexLoginService service = CodexLoginServices.start(cleanup, new CodexLoginServices.Keyring(null)))
		{
			launch.loginService = service;
			launch.unsandboxedInOwnHome = true;
			launch.slot = NestedSessionManager.newSlotId(Clock.systemUTC());
			launch.sourceHome = CodexSourceHomes.create(launch.root, "agent-home");
			CodexSourceHomes.configuration(launch.sourceHome.resolve(".codex"), tokenConfiguration(
				CodexSourceHomes.secret(launch.root.resolve("outside.key")).toString(), launch.project));
			Path workspace = Files.createDirectories(launch.root.resolve("workspace"));
			Path responses = Files.createDirectories(launch.root.resolve("responses"));
			Path answer = Files.writeString(responses.resolve("answer.txt"), "a sibling's answer\n");
			Path project = startResumable(launch, workspace).resolve("project");
			Files.writeString(project.resolve("notes.txt"), Files.readString(answer));
			Git git = GitWorkTrees.inTestRepository(project);
			git.run("add", "--", "notes.txt");
			git.run("-c", "user.name=test", "-c", "user.email=test@example.com", "-c", "commit.gpgSign=false", "commit",
				"--quiet", "--message", "notes");

			launch.sandboxed = true;
			launch.catFolders = List.of(responses);
			SessionRefusedException refusal = expectThrows(SessionRefusedException.class,
				() -> launch.start(launch.fakeCodex(true), workspace));
			// The refused launch leaves its login open, which can end only while the login service still runs
			launch.login.close();

			requireThat(refusal.getMessage(), "message").contains(responses.toString()).
				contains("holds its content in its project's repository");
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
		try (Launch launch = new Launch();
			TemporaryDirectories cleanup = new TemporaryDirectories();
			CodexLoginService service = CodexLoginServices.start(cleanup, new CodexLoginServices.Keyring(null)))
		{
			launch.loginService = service;
			launch.unsandboxedInOwnHome = true;
			launch.slot = NestedSessionManager.newSlotId(Clock.systemUTC());
			launch.sourceHome = CodexSourceHomes.create(launch.root, "agent-home");
			CodexSourceHomes.configuration(launch.sourceHome.resolve(".codex"), tokenConfiguration(
				CodexSourceHomes.secret(launch.root.resolve("outside.key")).toString(), launch.project));
			Path workspace = Files.createDirectories(launch.root.resolve("workspace"));
			Path response = Files.createDirectories(launch.root.resolve("responses/request"));
			Path input = Files.writeString(Files.createDirectory(response.resolve("inputs")).resolve("task.md"),
				"the request's own input\n");
			Path project = startResumable(launch, workspace).resolve("project");
			Files.writeString(project.resolve("notes.txt"), Files.readString(input));
			Git git = GitWorkTrees.inTestRepository(project);
			git.run("add", "--", "notes.txt");
			git.run("-c", "user.name=test", "-c", "user.email=test@example.com", "-c", "commit.gpgSign=false", "commit",
				"--quiet", "--message", "notes");

			launch.sandboxed = true;
			launch.catFolders = List.of(launch.root.resolve("responses"));
			launch.transcript = response.resolve("transcript.jsonl");
			launch.start(launch.fakeCodex(true), workspace).close();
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
		try (Launch launch = new Launch();
			TemporaryDirectories cleanup = new TemporaryDirectories();
			CodexLoginService service = CodexLoginServices.start(cleanup, new CodexLoginServices.Keyring(null)))
		{
			launch.loginService = service;
			launch.sandboxed = true;
			launch.slot = NestedSessionManager.newSlotId(Clock.systemUTC());
			launch.sourceHome = CodexSourceHomes.create(launch.root, "agent-home");
			CodexSourceHomes.configuration(launch.sourceHome.resolve(".codex"), tokenConfiguration(
				CodexSourceHomes.secret(launch.root.resolve("outside.key")).toString(), launch.project));
			Path workspace = Files.createDirectories(launch.root.resolve("workspace"));
			Path responses = Files.createDirectories(launch.root.resolve("responses"));
			Path evidence = Files.writeString(responses.resolve("evidence.md"), "the evidence\n");
			Path sibling = Files.writeString(responses.resolve("sibling.txt"), "a sibling's answer\n");
			Files.setPosixFilePermissions(sibling, Set.of());
			requireThat(Files.isReadable(sibling), "readable").isFalse();
			launch.catFolders = List.of(responses);
			launch.readOnlyEvidence = List.of(evidence);
			Path project = startResumable(launch, workspace).resolve("project");
			Files.writeString(project.resolve("notes.txt"), Files.readString(evidence));
			Git git = GitWorkTrees.inTestRepository(project);
			git.run("add", "--", "notes.txt");
			git.run("-c", "user.name=test", "-c", "user.email=test@example.com", "-c", "commit.gpgSign=false", "commit",
				"--quiet", "--message", "notes");

			launch.start(launch.fakeCodex(true), workspace).close();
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
		try (Launch launch = new Launch();
			TemporaryDirectories cleanup = new TemporaryDirectories();
			CodexLoginService service = CodexLoginServices.start(cleanup, new CodexLoginServices.Keyring(null)))
		{
			launch.loginService = service;
			launch.sandboxed = true;
			launch.slot = NestedSessionManager.newSlotId(Clock.systemUTC());
			launch.sourceHome = CodexSourceHomes.create(launch.root, "agent-home");
			CodexSourceHomes.configuration(launch.sourceHome.resolve(".codex"), tokenConfiguration(
				CodexSourceHomes.secret(launch.root.resolve("outside.key")).toString(), launch.project));
			Path workspace = Files.createDirectories(launch.root.resolve("workspace"));
			Path folder = launch.root;
			if (inProject)
				folder = launch.project;
			Path secret = Files.writeString(folder.resolve("late.secret"), "the late secret\n");
			Path project = startResumable(launch, workspace).resolve("project");
			if (!inProject)
			{
				Files.writeString(project.resolve("notes.txt"), Files.readString(secret));
				Git git = GitWorkTrees.inTestRepository(project);
				git.run("add", "--", "notes.txt");
				git.run("-c", "user.name=test", "-c", "user.email=test@example.com", "-c", "commit.gpgSign=false", "commit",
					"--quiet", "--message", "notes");
			}

			launch.policyDenials = List.of(secret);
			SessionRefusedException refusal = expectThrows(SessionRefusedException.class,
				() -> launch.start(launch.fakeCodex(true), workspace));
			// The refused launch leaves its login open, which can end only while the login service still runs
			launch.login.close();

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
		try (Launch launch = new Launch();
			TemporaryDirectories cleanup = new TemporaryDirectories();
			CodexLoginService service = CodexLoginServices.start(cleanup, new CodexLoginServices.Keyring(null)))
		{
			launch.loginService = service;
			launch.sandboxed = true;
			launch.slot = NestedSessionManager.newSlotId(Clock.systemUTC());
			launch.sourceHome = CodexSourceHomes.create(launch.root, "agent-home");
			CodexSourceHomes.configuration(launch.sourceHome.resolve(".codex"), tokenConfiguration(
				CodexSourceHomes.secret(launch.root.resolve("outside.key")).toString(), launch.project));
			Path workspace = Files.createDirectories(launch.root.resolve("workspace"));
			Path kept = Files.writeString(launch.root.resolve("kept.secret"), "the kept secret\n");
			Path folder = Files.createDirectories(launch.project.resolve("data"));
			Path allowed = Files.writeString(folder.resolve("allowed.txt"), "the allowed data\n");
			launch.policyDenials = List.of(kept);
			Path project = startResumable(launch, workspace).resolve("project");
			Files.writeString(project.resolve("notes.txt"), Files.readString(kept));
			Git git = GitWorkTrees.inTestRepository(project);
			git.run("add", "--", "notes.txt");
			git.run("-c", "user.name=test", "-c", "user.email=test@example.com", "-c", "commit.gpgSign=false", "commit",
				"--quiet", "--message", "notes");

			launch.policyDenials = List.of(kept, folder);
			launch.policyReallowances = List.of(allowed);
			launch.start(launch.fakeCodex(true), workspace).close();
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
		try (Launch launch = new Launch();
			TemporaryDirectories cleanup = new TemporaryDirectories();
			CodexLoginService service = CodexLoginServices.start(cleanup, new CodexLoginServices.Keyring(null)))
		{
			launch.loginService = service;
			launch.sandboxed = true;
			launch.slot = NestedSessionManager.newSlotId(Clock.systemUTC());
			launch.sourceHome = CodexSourceHomes.create(launch.root, "agent-home");
			CodexSourceHomes.configuration(launch.sourceHome.resolve(".codex"), tokenConfiguration(
				CodexSourceHomes.secret(launch.root.resolve("outside.key")).toString(), launch.project));
			Path workspace = Files.createDirectories(launch.root.resolve("workspace"));
			Path secret = Files.writeString(launch.root.resolve("outside.secret"), "the outside secret\n");
			launch.policyDenials = List.of(secret);
			Path session = startResumable(launch, workspace);
			removeFromRecord(session, secret);
			if (namedByCat)
				launch.catDeniedReads = List.of(secret);

			SessionRefusedException withoutContent = expectThrows(SessionRefusedException.class,
				() -> launch.start(launch.fakeCodex(true), workspace));
			// The refused launch leaves its login open, which can end only while the login service still runs
			launch.login.close();

			Path project = session.resolve("project");
			Files.writeString(project.resolve("notes.txt"), Files.readString(secret));
			Git git = GitWorkTrees.inTestRepository(project);
			git.run("add", "--", "notes.txt");
			git.run("-c", "user.name=test", "-c", "user.email=test@example.com", "-c", "commit.gpgSign=false", "commit",
				"--quiet", "--message", "notes");

			SessionRefusedException withContent = expectThrows(SessionRefusedException.class,
				() -> launch.start(launch.fakeCodex(true), workspace));
			launch.login.close();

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
	 * Returns the ways in which a folder can be hidden from the session that asks for a resume, and the ways in which the
	 * resume can name what that folder holds.
	 *
	 * @return for each case, whether the asking session is confined to its own folder, rather than denied the folder by
	 *   its sandbox, whether CAT's {@code --cat-folder-deny-read} names the folder, and whether
	 *   {@code --cat-deny-read} names the folder, rather than the file in it
	 */
	@DataProvider
	public static Object[][] hiddenFromRequester()
	{
		return new Object[][]{{false, true, false}, {false, true, true}, {true, false, false}};
	}

	/**
	 * Verifies that a resume that names a file in a folder that is hidden from the session that asks for it is refused
	 * with one message, whether or not the session's project repository holds the file's content, so that the asking
	 * session cannot test a guess of it.
	 *
	 * @param confined          indicates whether the asking session is confined to its own folder from the start, rather
	 *                          than denied the folder by its sandbox after the start
	 * @param namedAsCatFolder  indicates whether CAT's {@code --cat-folder-deny-read} names the folder
	 * @param namesWholeFolder  indicates whether {@code --cat-deny-read} names the folder, rather than the file in it
	 * @throws IOException          if a fixture cannot be created or a launch fails
	 * @throws InterruptedException if the test is interrupted
	 */
	@Test(dataProvider = "hiddenFromRequester", timeOut = 60_000)
	public void resumeRefusesGuessOfHiddenFile(boolean confined, boolean namedAsCatFolder, boolean namesWholeFolder)
		throws IOException, InterruptedException
	{
		try (Launch launch = new Launch();
			TemporaryDirectories cleanup = new TemporaryDirectories();
			CodexLoginService service = CodexLoginServices.start(cleanup, new CodexLoginServices.Keyring(null)))
		{
			launch.loginService = service;
			launch.sandboxed = true;
			launch.slot = NestedSessionManager.newSlotId(Clock.systemUTC());
			launch.sourceHome = CodexSourceHomes.create(launch.root, "agent-home");
			CodexSourceHomes.configuration(launch.sourceHome.resolve(".codex"), tokenConfiguration(
				CodexSourceHomes.secret(launch.root.resolve("outside.key")).toString(), launch.project));
			Path workspace = Files.createDirectories(launch.root.resolve("workspace"));
			Path sessions = Files.createDirectories(launch.root.resolve(".cat/nested/codex"));
			Path hidden = Files.createDirectories(sessions.resolve("other/session"));
			Path guessed = Files.writeString(hidden.resolve("guess.txt"), "the hidden answer\n");
			if (confined)
				launch.confiningFolders = List.of(Files.createDirectories(sessions.resolve("requester/session")));
			Path project = startResumable(launch, workspace).resolve("project");
			// The sandbox comes to deny the folder only now, so the resume newly denies it
			if (!confined)
				launch.policyDenials = List.of(hidden);
			Path named = guessed;
			if (namesWholeFolder)
				named = hidden;
			launch.catDeniedReads = List.of(named);
			if (namedAsCatFolder)
				launch.catFolders = List.of(hidden);

			SessionRefusedException wrongGuess = expectThrows(SessionRefusedException.class,
				() -> launch.start(launch.fakeCodex(true), workspace));
			// The refused launch leaves its login open, which can end only while the login service still runs
			launch.login.close();

			commitNotes(project, Files.readString(guessed));
			SessionRefusedException rightGuess = expectThrows(SessionRefusedException.class,
				() -> launch.start(launch.fakeCodex(true), workspace));
			launch.login.close();

			requireThat(rightGuess.getMessage(), "rightGuess").isEqualTo(wrongGuess.getMessage()).
				contains(named.toString()).contains("may not read");
		}
	}

	/**
	 * Verifies that a resume is accepted whose asking session is confined to its own folder, and whose
	 * {@code --cat-folder-deny-read} names a folder that the start did not name and that the asking session may not read,
	 * although the session's project repository holds the content of a file of that folder, which CAT neither reads nor
	 * compares.
	 *
	 * @throws IOException          if a fixture cannot be created or a launch fails
	 * @throws InterruptedException if the test is interrupted
	 */
	@Test(timeOut = 60_000)
	public void resumeSkipsNewHiddenCatFolder() throws IOException, InterruptedException
	{
		try (Launch launch = new Launch();
			TemporaryDirectories cleanup = new TemporaryDirectories();
			CodexLoginService service = CodexLoginServices.start(cleanup, new CodexLoginServices.Keyring(null)))
		{
			launch.loginService = service;
			launch.sandboxed = true;
			launch.slot = NestedSessionManager.newSlotId(Clock.systemUTC());
			launch.sourceHome = CodexSourceHomes.create(launch.root, "agent-home");
			CodexSourceHomes.configuration(launch.sourceHome.resolve(".codex"), tokenConfiguration(
				CodexSourceHomes.secret(launch.root.resolve("outside.key")).toString(), launch.project));
			Path workspace = Files.createDirectories(launch.root.resolve("workspace"));
			Path sessions = Files.createDirectories(launch.root.resolve(".cat/nested/codex"));
			launch.confiningFolders = List.of(Files.createDirectories(sessions.resolve("requester/session")));
			Path responses = sessions.resolve("server/responses");
			launch.catFolders = List.of(Files.createDirectories(responses.resolve("first")));
			Path project = startResumable(launch, workspace).resolve("project");
			Path second = Files.createDirectories(responses.resolve("second"));
			Path answer = Files.writeString(second.resolve("answer.txt"), "a sibling's answer\n");
			commitNotes(project, Files.readString(answer));

			launch.catFolders = List.of(second);
			launch.start(launch.fakeCodex(true), workspace).close();
		}
	}

	/**
	 * Verifies that a resume that a nested Codex session asks for does not read a file that the asking session's own
	 * launch denies it, and that the refusal is the same whether the resumed session's project repository holds the
	 * file's content or not, so that the asking session cannot test a guess of it. Nothing above the asking session
	 * denies the file, and the asking session started the resumed one before its launch denied it.
	 *
	 * @throws IOException          if a fixture cannot be created or a launch fails
	 * @throws InterruptedException if the test is interrupted
	 */
	@Test(timeOut = 60_000)
	public void resumeRefusesGuessUnderOwnDenial() throws IOException, InterruptedException
	{
		try (Launch launch = new Launch())
		{
			launch.sandboxed = true;
			Path workspace = Files.createDirectories(launch.root.resolve("workspace"));
			String content = "the hidden answer\n";
			Path guessed = Files.writeString(launch.root.resolve("guess.txt"), content);
			launch.deniedReads = List.of(guessed);
			launch.start(launch.fakeCodex(true), workspace).close();
			ChildPolicy asking = launch.reportedPolicy.boundForRequestedSession();

			launch.deniedReads = List.of();
			launch.slot = NestedSessionManager.newSlotId(Clock.systemUTC());
			Path project = startResumable(launch, workspace).resolve("project");
			launch.requesterPolicy = asking;
			launch.deniedReads = List.of(guessed);

			SessionRefusedException wrongGuess = expectThrows(SessionRefusedException.class,
				() -> launch.start(launch.fakeCodex(true), workspace));
			commitNotes(project, content);
			SessionRefusedException rightGuess = expectThrows(SessionRefusedException.class,
				() -> launch.start(launch.fakeCodex(true), workspace));

			requireThat(rightGuess.getMessage(), "rightGuess").isEqualTo(wrongGuess.getMessage()).
				contains(guessed.toString()).contains("may not read");
		}
	}

	/**
	 * Verifies that the policy that a Codex session's runner reports for the sessions that the session requests denies
	 * reading what the session's launch keeps from it: the paths that its caller denies, its login's files and what CAT
	 * hides from it, such as the folder of the login service. The evidence that the session reads from inside a folder
	 * that only CAT's options deny stays readable.
	 *
	 * @throws IOException if a fixture cannot be created or a launch fails
	 */
	@Test(timeOut = 60_000)
	public void reportedPolicyDeniesLaunchDenials() throws IOException
	{
		try (Launch launch = new Launch();
			TemporaryDirectories cleanup = new TemporaryDirectories();
			CodexLoginService service = CodexLoginServices.start(cleanup, new CodexLoginServices.Keyring(null)))
		{
			launch.loginService = service;
			launch.sandboxed = true;
			launch.sourceHome = CodexSourceHomes.create(launch.root, "agent-home");
			CodexSourceHomes.configuration(launch.sourceHome.resolve(".codex"), tokenConfiguration(
				CodexSourceHomes.secret(launch.root.resolve("outside.key")).toString(), launch.project));
			Path notes = Files.writeString(launch.root.resolve("notes.txt"), "the caller's notes");
			launch.deniedReads = List.of(notes);
			Path runs = Files.createDirectories(launch.root.resolve("runs"));
			Path evidence = Files.writeString(runs.resolve("evidence.txt"), "evidence");
			Path otherRun = Files.writeString(runs.resolve("other.txt"), "another run");
			launch.catDeniedReads = List.of(runs);
			launch.readOnlyEvidence = List.of(evidence);

			launch.start(launch.fakeCodex(true)).close();
			launch.login.close();

			ParentPolicy reported = launch.reportedPolicy.asParentPolicy();
			requireThat(reported.readDenial(notes), "callerDenial").isNotEqualTo(Optional.empty());
			requireThat(reported.readDenial(launch.sourceHome.resolve(".codex/config.toml")), "loginFileDenial").
				isNotEqualTo(Optional.empty());
			requireThat(reported.readDenial(CodexLoginService.findFolder(launch.environment()).orElseThrow()),
				"loginServiceDenial").isNotEqualTo(Optional.empty());
			requireThat(reported.readDenial(otherRun), "catDenial").isNotEqualTo(Optional.empty());
			requireThat(reported.readDenial(evidence), "evidenceDenial").isEqualTo(Optional.empty());
		}
	}

	/**
	 * Returns whether the session that asks for a resume is itself resumed, with a further folder that it may not read,
	 * before it asks.
	 *
	 * @return {@code relaunched}
	 */
	@DataProvider
	public static Object[][] askingSessionRelaunched()
	{
		return new Object[][]{{false}, {true}};
	}

	/**
	 * Verifies that the policy that a Codex session's runner reports starts a session that the asking session requests,
	 * and resumes it. The resume succeeds both under the policy of the start and under the policy that the runner reports
	 * when it resumes the asking session with a further {@code --cat-folder-deny-read}, although the folder that the
	 * option names holds the content of a file of the requested session's project repository.
	 *
	 * @param relaunched indicates whether the asking session is resumed before it asks for the resume
	 * @throws IOException          if a fixture cannot be created or a launch fails
	 * @throws InterruptedException if the test is interrupted
	 */
	@Test(dataProvider = "askingSessionRelaunched", timeOut = 60_000)
	public void reportedPolicyResumesRequested(boolean relaunched) throws IOException, InterruptedException
	{
		try (Launch launch = new Launch();
			TemporaryDirectories cleanup = new TemporaryDirectories();
			CodexLoginService service = CodexLoginServices.start(cleanup, new CodexLoginServices.Keyring(null)))
		{
			launch.loginService = service;
			launch.sandboxed = true;
			launch.sourceHome = CodexSourceHomes.create(launch.root, "agent-home");
			CodexSourceHomes.configuration(launch.sourceHome.resolve(".codex"), tokenConfiguration(
				CodexSourceHomes.secret(launch.root.resolve("outside.key")).toString(), launch.project));
			Path workspace = Files.createDirectories(launch.root.resolve("workspace"));
			List<Path> callerDenials = List.of(Files.writeString(launch.root.resolve("secret.txt"), "the caller's"));
			Path responses = Files.createDirectories(launch.root.resolve("responses"));
			List<Path> startFolders = List.of(Files.createDirectories(responses.resolve("first")));
			String askingSlot = NestedSessionManager.newSlotId(Clock.systemUTC());

			launch.deniedReads = callerDenials;
			launch.catFolders = startFolders;
			launch.sessionRequests = 1;
			launch.slot = askingSlot;
			Path asking = startResumable(launch, workspace);
			ChildPolicy askingPolicy = launch.reportedPolicy.boundForRequestedSession();
			ParentPolicy reported = askingPolicy.asParentPolicy();
			requireThat(reported.readDenial(callerDenials.getFirst()), "callerDenial").isNotEqualTo(Optional.empty());
			requireThat(reported.readDenial(launch.sourceHome.resolve(".codex/config.toml")), "loginFileDenial").
				isNotEqualTo(Optional.empty());

			// The asking session's broker keeps a requested session in a slot inside the asking session's folder, and gives
			// each runner of it the asking session's denials as options of its own. A resume receives those of the caller as
			// --inherited-deny-read, which reaches the runner as --deny-read does
			String requestedSlot = NestedSessionManager.newSlotId(Clock.systemUTC());
			Path requestedResults = SessionRequestAccess.requestedSlotsDirectory(
				new NestedSession("codex", asking.getFileName().toString(), asking)).resolve(requestedSlot);
			launch.results = requestedResults;
			launch.slot = requestedSlot;
			launch.sessionRequests = 0;
			launch.resumedSession = null;
			launch.requesterPolicy = askingPolicy;
			Path requested = startResumable(launch, workspace);
			String content = "the project's notes\n";
			commitNotes(requested.resolve("project"), content);

			if (relaunched)
			{
				Path sibling = Files.createDirectories(responses.resolve("sibling"));
				Files.writeString(sibling.resolve("notes.txt"), content);
				launch.results = asking.getParent().getParent();
				launch.slot = askingSlot;
				launch.sessionRequests = 1;
				launch.requesterPolicy = null;
				launch.catFolders = List.of(startFolders.getFirst(), sibling);
				try (LiveNestedSession resumed = launch.start(launch.fakeCodex(true), workspace))
				{
					requireThat(resumed.nestedSession().directory(), "askingDirectory").isEqualTo(asking);
				}
				askingPolicy = launch.reportedPolicy.boundForRequestedSession();
				requireThat(askingPolicy.asParentPolicy().readDenial(sibling), "siblingDenial").
					isNotEqualTo(Optional.empty());
				launch.results = requestedResults;
				launch.slot = requestedSlot;
				launch.sessionRequests = 0;
				launch.requesterPolicy = askingPolicy;
			}
			try (LiveNestedSession resumed = launch.start(launch.fakeCodex(true), workspace))
			{
				requireThat(resumed.nestedSession().directory(), "resumedDirectory").isEqualTo(requested);
			}
		}
	}

	/**
	 * Commits a file with some content to a session's project repository.
	 *
	 * @param project the session's project folder
	 * @param content the file's content
	 * @throws IOException if the file cannot be written or Git fails
	 */
	private static void commitNotes(Path project, String content) throws IOException
	{
		Files.writeString(project.resolve("notes.txt"), content);
		Git git = GitWorkTrees.inTestRepository(project);
		git.run("add", "--", "notes.txt");
		git.run("-c", "user.name=test", "-c", "user.email=test@example.com", "-c", "commit.gpgSign=false", "commit",
			"--quiet", "--message", "notes");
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
				() -> launch.start(launch.fakeCodex(true), workspace));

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
			holdOwnFile(project, "d/x");

			launch.deniedReads = List.of(project.resolve("d/x"));
			launch.start(launch.fakeCodex(true), workspace).close();
			Launch.endOwner(project.getParent());

			Path supplied = project.resolve("d/y");
			launch.deniedReads = List.of(supplied);
			SessionRefusedException refusal = expectThrows(SessionRefusedException.class,
				() -> launch.start(launch.fakeCodex(true), workspace));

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
			Path keys = Files.createDirectories(launch.project.resolve("keys"));
			Path login = CodexSourceHomes.secret(keys.resolve("later.key"));

			if (owner.equals("requester"))
				launch.catLoginDeniedReads = List.of(login);
			else
				launch.runnerLoginFiles = List.of(login);
			SessionRefusedException refusal = expectThrows(SessionRefusedException.class,
				() -> launch.start(launch.fakeCodex(true), workspace));

			requireThat(refusal.getMessage(), "message").contains(login.toString()).contains("in a commit");
		}
	}

	/**
	 * Returns which kind of denied file does not exist when the session starts.
	 *
	 * @return {@code login} for a login file of the runner's own home, and {@code named} for a file that the launch's
	 *   caller names as unreadable
	 */
	@DataProvider
	public static Object[][] absentFiles()
	{
		return new Object[][]{{"login"}, {"named"}};
	}

	/**
	 * Verifies that a resume is refused when the session has committed what a denied file holds that did not exist when
	 * the session started: Codex's sandbox skips a path with no file, so the session could read the file.
	 *
	 * @param kind which denied file does not exist at the start
	 * @throws IOException if a fixture cannot be created or a launch fails
	 */
	@Test(dataProvider = "absentFiles", timeOut = 60_000)
	public void resumeRefusesFileCreatedAfterStart(String kind) throws IOException
	{
		try (Launch launch = new Launch())
		{
			launch.slot = NestedSessionManager.newSlotId(Clock.systemUTC());
			Path workspace = Files.createDirectories(launch.root.resolve("workspace"));
			Path named = launch.root.resolve("later.key");
			if (kind.equals("named"))
				launch.deniedReads = List.of(named);
			Path project = startResumable(launch, workspace).resolve("project");
			Path file = named;
			if (kind.equals("login"))
				file = launch.runnerHome.resolve(".codex/auth.json");
			Files.createDirectories(file.getParent());
			CodexSourceHomes.secret(file);
			Files.copy(file, project.resolve("notes.txt"));
			GitWorkTrees.hold(project, "notes.txt", Holding.EARLIER_COMMIT);
			Files.delete(project.resolve("notes.txt"));

			SessionRefusedException refusal = expectThrows(SessionRefusedException.class,
				() -> launch.start(launch.fakeCodex(true), workspace));

			requireThat(refusal.getMessage(), "message").contains(file.toString()).contains("holds its content");
		}
	}

	/**
	 * Verifies that a resume searches the repository of the session's project for a login file that did not exist at the
	 * start only once the file exists. A search would refuse that repository here, so the first resume, which the file
	 * is still missing for, goes ahead, and the next one, after the file was created, is refused.
	 *
	 * @throws IOException if a fixture cannot be created or a launch fails
	 */
	@Test(timeOut = 60_000)
	public void resumeSearchesAbsentLoginOnceItExists() throws IOException
	{
		try (Launch launch = new Launch())
		{
			launch.slot = NestedSessionManager.newSlotId(Clock.systemUTC());
			Path workspace = Files.createDirectories(launch.root.resolve("workspace"));
			Path login = launch.root.resolve("later.key");
			launch.runnerLoginFiles = List.of(login);
			Path sessionDirectory = startResumable(launch, workspace);
			// A search refuses a repository that has a link below its .git folder
			Files.createSymbolicLink(sessionDirectory.resolve("project/.git/planted"), launch.root);

			launch.start(launch.fakeCodex(true), workspace).close();
			Launch.endOwner(sessionDirectory);
			CodexSourceHomes.secret(login);
			SessionRefusedException refusal = expectThrows(SessionRefusedException.class,
				() -> launch.start(launch.fakeCodex(true), workspace));

			requireThat(refusal.getMessage(), "message").contains(login.toString()).contains("Cannot tell");
		}
	}

	/**
	 * Returns whether the caller's command search path has bubblewrap.
	 *
	 * @return the two answers
	 */
	@DataProvider
	public static Object[][] bubblewrapAvailability()
	{
		return new Object[][]{{true}, {false}};
	}

	/**
	 * Verifies that a link in a sandboxed session's project to the login file of its source home, or to the key file
	 * that the source's token command names outside the project, gives the session no access to that file, at its start
	 * and after it is continued, while the target of a link beside them is granted.
	 *
	 * @param hasBubblewrap {@code true} if the caller's command search path has bubblewrap
	 * @throws IOException          if a fixture cannot be created or a launch fails
	 * @throws InterruptedException if the test is interrupted
	 */
	@Test(dataProvider = "bubblewrapAvailability", timeOut = 60_000)
	public void linksToSourceLoginAreNotGranted(boolean hasBubblewrap) throws IOException, InterruptedException
	{
		// Requirement: R-I261
		try (Launch launch = new Launch();
			TemporaryDirectories cleanup = new TemporaryDirectories();
			CodexLoginService service = CodexLoginServices.start(cleanup, new CodexLoginServices.Keyring(null)))
		{
			launch.sandboxed = true;
			launch.loginService = service;
			launch.slot = NestedSessionManager.newSlotId(Clock.systemUTC());
			// Outside the folder that the caller may write, so that a link's target is one that the session only reads
			Path outside = cleanup.add(Files.createTempDirectory(launch.jvm.temporaryDirectory(), "cat-codex-outside-")).
				toRealPath();
			useToolsFolder(launch, outside, hasBubblewrap);
			launch.sourceHome = CodexSourceHomes.create(outside, "source-home");
			Path codexFolder = launch.sourceHome.resolve(".codex");
			Path key = CodexSourceHomes.secret(outside.resolve("token.key"));
			CodexSourceHomes.configuration(codexFolder, """
				model_provider = "gateway"
				[model_providers.gateway]
				base_url = "https://gateway.example/v1"
				[model_providers.gateway.auth]
				command = "cat"
				args = ["%s"]
				cwd = "%s"
				""".formatted(key, outside));
			Path login = CodexSourceHomes.apiKeyLogin(codexFolder);
			Path shared = Files.createDirectories(outside.resolve("shared"));
			Files.writeString(shared.resolve("notes.md"), "notes");
			Files.createSymbolicLink(launch.project.resolve("login"), login);
			Files.createSymbolicLink(launch.project.resolve("key"), key);
			Files.createSymbolicLink(launch.project.resolve("shared"), shared);
			List<Path> hidden = List.of(login, key);

			Path sessionDirectory;
			try (LiveNestedSession session = launch.start(launch.fakeCodex(true)))
			{
				sessionDirectory = session.nestedSession().directory();
				requireOnlySharedGranted(launch, sessionDirectory, "thread/start", hidden, shared);
				launch.manager.recordHarnessSession(session.nestedSession(), THREAD);
			}
			Launch.endOwner(sessionDirectory);
			launch.resumedSession = THREAD;

			try (LiveNestedSession session = launch.start(launch.fakeCodex(true)))
			{
				requireOnlySharedGranted(launch, session.nestedSession().directory(), "thread/resume", hidden, shared);
			}
		}
	}

	/**
	 * Verifies that a link in a sandboxed session's project to a file that the launch's caller denies reading, or into
	 * a folder that the caller denies reading, gives the session no access to that file, at its start and after it is
	 * continued, while the target of a link beside them is granted.
	 *
	 * @param hasBubblewrap {@code true} if the caller's command search path has bubblewrap
	 * @throws IOException if a fixture cannot be created or a launch fails
	 */
	@Test(dataProvider = "bubblewrapAvailability", timeOut = 60_000)
	public void linkToDeniedFileIsNotGranted(boolean hasBubblewrap) throws IOException
	{
		// Requirement: R-I261
		try (Launch launch = new Launch();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			launch.sandboxed = true;
			launch.slot = NestedSessionManager.newSlotId(Clock.systemUTC());
			Path outside = cleanup.add(Files.createTempDirectory(launch.jvm.temporaryDirectory(), "cat-codex-outside-")).
				toRealPath();
			useToolsFolder(launch, outside, hasBubblewrap);
			// Inside the folder that the caller may write, so that a link could give both reading and writing
			Path denied = CodexSourceHomes.secret(Files.createDirectories(launch.root.resolve("host")).
				resolve("secret.txt"));
			// Outside what the caller may write, so that the link gives reading alone
			Path deniedFolder = Files.createDirectories(outside.resolve("host-project"));
			Path copy = Files.writeString(deniedFolder.resolve("copy.txt"), "copy");
			Files.createSymbolicLink(launch.project.resolve("secret"), denied);
			Files.createSymbolicLink(launch.project.resolve("copy"), copy);
			Path shared = Files.createDirectories(outside.resolve("shared"));
			Files.createSymbolicLink(launch.project.resolve("shared"), shared);
			launch.deniedReads = List.of(denied, deniedFolder);

			Path sessionDirectory;
			try (LiveNestedSession session = launch.start(launch.fakeCodex(true)))
			{
				sessionDirectory = session.nestedSession().directory();
				requireOnlySharedGranted(launch, sessionDirectory, "thread/start", List.of(denied, copy), shared);
				launch.manager.recordHarnessSession(session.nestedSession(), THREAD);
			}
			Launch.endOwner(sessionDirectory);
			launch.resumedSession = THREAD;

			try (LiveNestedSession session = launch.start(launch.fakeCodex(true)))
			{
				requireOnlySharedGranted(launch, session.nestedSession().directory(), "thread/resume", List.of(denied, copy),
					shared);
			}
		}
	}

	/**
	 * Returns each combination of a caller's search path with or without bubblewrap and of a folder that the launch's
	 * {@code --deny-read} names or that the asking session's sandbox denies reading.
	 *
	 * @return for each case, whether the search path has bubblewrap and whether the asking session's sandbox denies
	 */
	@DataProvider
	public Object[][] denialSources()
	{
		return new Object[][]{{true, false}, {true, true}, {false, false}, {false, true}};
	}

	/**
	 * Verifies that a folder that the launch denies reading covers everything below it: neither evidence nor what a
	 * link of the project leads to inside the folder, writable for the caller or not, is granted, while evidence and a
	 * link's target outside it are, at the session's start and after it is continued.
	 *
	 * @param hasBubblewrap {@code true} if the caller's command search path has bubblewrap
	 * @param byPolicy      {@code true} if the asking session's sandbox denies the folder, {@code false} if the launch's
	 *                      {@code --deny-read} names it
	 * @throws IOException if a fixture cannot be created or a launch fails
	 */
	@Test(dataProvider = "denialSources", timeOut = 60_000)
	public void deniedFolderCoversWhatLiesInside(boolean hasBubblewrap, boolean byPolicy) throws IOException
	{
		try (Launch launch = new Launch();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			launch.sandboxed = true;
			launch.slot = NestedSessionManager.newSlotId(Clock.systemUTC());
			Path outside = cleanup.add(Files.createTempDirectory(launch.jvm.temporaryDirectory(), "cat-codex-outside-")).
				toRealPath();
			useToolsFolder(launch, outside, hasBubblewrap);
			Path deniedFolder = Files.createDirectories(outside.resolve("host-project"));
			Path evidence = Files.writeString(deniedFolder.resolve("evidence.md"), "evidence");
			Path copy = Files.writeString(deniedFolder.resolve("copy.txt"), "copy");
			// Inside the folder that the caller may write, so that a link could give both reading and writing
			Path writableFolder = Files.createDirectories(launch.root.resolve("host"));
			Path writableCopy = Files.writeString(writableFolder.resolve("copy.txt"), "copy");
			Path openEvidence = Files.writeString(outside.resolve("open-evidence.md"), "evidence");
			Path shared = Files.createDirectories(outside.resolve("shared"));
			Files.createSymbolicLink(launch.project.resolve("copy"), copy);
			Files.createSymbolicLink(launch.project.resolve("writable"), writableCopy);
			Files.createSymbolicLink(launch.project.resolve("shared"), shared);
			launch.readOnlyEvidence = List.of(evidence, openEvidence);
			if (byPolicy)
				launch.policyDenials = List.of(deniedFolder, writableFolder);
			else
				launch.deniedReads = List.of(deniedFolder, writableFolder);
			List<Path> covered = List.of(evidence, copy, writableCopy);
			List<Path> open = List.of(openEvidence, shared);

			Path sessionDirectory;
			try (LiveNestedSession session = launch.start(launch.fakeCodex(true)))
			{
				sessionDirectory = session.nestedSession().directory();
				requireAccess(launch, sessionDirectory, "thread/start", covered, "deny");
				requireAccess(launch, sessionDirectory, "thread/start", open, "read");
				launch.manager.recordHarnessSession(session.nestedSession(), THREAD);
			}
			Launch.endOwner(sessionDirectory);
			launch.resumedSession = THREAD;

			try (LiveNestedSession session = launch.start(launch.fakeCodex(true)))
			{
				requireAccess(launch, session.nestedSession().directory(), "thread/resume", covered, "deny");
				requireAccess(launch, session.nestedSession().directory(), "thread/resume", open, "read");
			}
		}
	}

	/**
	 * Verifies that a shared dependency cache inside a folder that the launch denies reading takes no entry that lets
	 * the session write it, and so read it.
	 *
	 * @param hasBubblewrap {@code true} if the caller's command search path has bubblewrap
	 * @param byPolicy      {@code true} if the asking session's sandbox denies the folder, {@code false} if the launch's
	 *                      {@code --deny-read} names it
	 * @throws IOException if a fixture cannot be created or a launch fails
	 */
	@Test(dataProvider = "denialSources", timeOut = 60_000)
	public void deniedFolderKeepsDependencyCachesClosed(boolean hasBubblewrap, boolean byPolicy) throws IOException
	{
		try (Launch launch = new Launch();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			launch.sandboxed = true;
			launch.slot = NestedSessionManager.newSlotId(Clock.systemUTC());
			Path outside = cleanup.add(Files.createTempDirectory(launch.jvm.temporaryDirectory(), "cat-codex-outside-")).
				toRealPath();
			useToolsFolder(launch, outside, hasBubblewrap);
			Path home = Files.createDirectories(launch.runnerHome);
			if (byPolicy)
				launch.policyDenials = List.of(home);
			else
				launch.deniedReads = List.of(home);

			try (LiveNestedSession session = launch.start(launch.fakeCodex(true)))
			{
				requireAccess(launch, session.nestedSession().directory(), "thread/start",
					List.of(home.resolve(".m2"), home.resolve(".npm")), "deny");
			}
		}
	}

	/**
	 * Verifies that a launch whose extra permissions let the session write inside a folder that the launch denies
	 * reading is refused with a message that names the write, the folder and what to change.
	 *
	 * @param hasBubblewrap {@code true} if the caller's command search path has bubblewrap
	 * @param byPolicy      {@code true} if the asking session's sandbox denies the folder, {@code false} if the launch's
	 *                      {@code --deny-read} names it
	 * @throws IOException if a fixture cannot be created, or a launch fails without being refused
	 */
	@Test(dataProvider = "denialSources", timeOut = 60_000)
	public void refusesWriteInsideDeniedFolder(boolean hasBubblewrap, boolean byPolicy) throws IOException
	{
		try (Launch launch = new Launch();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			launch.sandboxed = true;
			Path outside = cleanup.add(Files.createTempDirectory(launch.jvm.temporaryDirectory(), "cat-codex-outside-")).
				toRealPath();
			useToolsFolder(launch, outside, hasBubblewrap);
			Path deniedFolder = Files.createDirectories(launch.root.resolve("host"));
			Path written = Files.createDirectories(deniedFolder.resolve("output"));
			launch.extraPermissions = new ExtraPermissions(List.of(written), Set.of());
			String source = "--deny-read";
			if (byPolicy)
			{
				launch.policyDenials = List.of(deniedFolder);
				source = "sandbox";
			}
			else
				launch.deniedReads = List.of(deniedFolder);

			try (LiveNestedSession _ = launch.start(launch.fakeCodex(true)))
			{
				throw new AssertionError("The launch was not refused");
			}
			catch (SessionRefusedException e)
			{
				requireThat(e.getMessage(), "message").contains(written.toString()).contains(deniedFolder.toString()).
					contains("--extra-permissions").contains(source);
			}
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
	public Object[][] requestDenials()
	{
		return new Object[][]
		{
			{"subfolder", false}, {"subfolder", true}, {"folder", false}, {"folder", true}, {"link", false},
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
	 * @throws IOException if a fixture cannot be created or a launch fails
	 */
	@Test(dataProvider = "requestDenials", timeOut = 60_000)
	public void requestDenialOpensNothing(String kind, boolean byPolicy) throws IOException
	{
		try (Launch launch = new Launch();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			launch.sandboxed = true;
			Path outside = cleanup.add(Files.createTempDirectory(launch.jvm.temporaryDirectory(), "cat-codex-outside-")).
				toRealPath();
			useToolsFolder(launch, outside, true);
			Path deniedFolder = Files.createDirectories(launch.root.resolve("host")).toRealPath();
			Path named = switch (kind)
			{
				case "subfolder" -> Files.createDirectories(deniedFolder.resolve("part"));
				case "link" -> Files.createSymbolicLink(outside.resolve("alias"), deniedFolder);
				default -> deniedFolder;
			};
			Path inside = named.toRealPath();
			Path written = Files.createDirectories(inside.resolve("output"));
			Path evidence = Files.writeString(inside.resolve("evidence.md"), "evidence");
			Path copy = Files.writeString(inside.resolve("copy.txt"), "copy");
			Files.createSymbolicLink(launch.project.resolve("copy"), copy);
			Path openEvidence = Files.writeString(outside.resolve("open-evidence.md"), "evidence");
			if (byPolicy)
				launch.policyDenials = List.of(deniedFolder);
			else
				launch.deniedReads = List.of(deniedFolder);
			launch.catDeniedReads = List.of(named);
			launch.extraPermissions = new ExtraPermissions(List.of(written), Set.of());

			SessionRefusedException refusal = expectThrows(SessionRefusedException.class,
				() -> launch.start(launch.fakeCodex(true)));

			requireThat(refusal.getMessage(), "message").contains(written.toString()).contains("--extra-permissions");
			launch.extraPermissions = ExtraPermissions.NONE;
			launch.readOnlyEvidence = List.of(evidence, openEvidence);
			try (LiveNestedSession session = launch.start(launch.fakeCodex(true)))
			{
				Path sessionDirectory = session.nestedSession().directory();
				requireAccess(launch, sessionDirectory, "thread/start", List.of(evidence, copy), "deny");
				requireAccess(launch, sessionDirectory, "thread/start", List.of(openEvidence), "read");
			}
		}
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
			Path sourceHome = launch.gatewayHome();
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
	 * @throws IOException if a fixture cannot be created, or the request or the launch fails
	 */
	@Test(dataProvider = "requestDenialKinds", timeOut = 60_000)
	public void requestedDenialCoversWhatLiesInside(String kind, boolean byServer) throws IOException
	{
		try (Launch launch = new Launch();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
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
			Path sourceHome = launch.gatewayHome();
			List<String> requested = launch.requestedLaunch(byServer, List.of(), requestedProject,
				Files.createDirectories(launch.root.resolve("requested-workspace")),
				List.of("--deny-read", deniedFolder.toString(), RunnerArguments.CAT_DENY_READ_OPTION, named.toString(),
					"--read-only-evidence", openEvidence.toString(), "--read-only-evidence", evidence.toString(),
					RunnerArguments.OPTIMIZER_SESSION_OPTION));

			launch.serveRequested(requested, sourceHome);

			Path openCopy = Path.of(requested.get(requested.indexOf("--read-only-evidence") + 1));
			requireConfiguredAccess(launch, launch.configurationCopy, "thread/start", List.of(openCopy), "read");
			requireConfiguredAccess(launch, launch.configurationCopy, "thread/start", List.of(evidence, target), "deny");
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
	public Object[][] requestDenialKinds()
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
	 * Returns what a sandboxed session asks for another session.
	 *
	 * @return {@code false} for the broker of its nested session and {@code true} for the request server
	 */
	@DataProvider
	public Object[][] requestedBy()
	{
		return new Object[][]{{false}, {true}};
	}

	/**
	 * Verifies that a prompt optimizer's session that a sandboxed session requests reads its evidence, the request's
	 * copy, although its launch names with {@code --cat-deny-read} a folder that holds the copy.
	 *
	 * @param byServer {@code true} if the session asks the request server, {@code false} if it asks the broker of its
	 *                 nested session
	 * @throws IOException if a fixture cannot be created, or the request or the launch fails
	 */
	@Test(dataProvider = "requestedBy", timeOut = 60_000)
	public void requestedOptimizerReadsItsEvidence(boolean byServer) throws IOException
	{
		try (Launch launch = new Launch())
		{
			Path heldOut = Files.createDirectories(launch.root.resolve("held-out"));
			Path evidence = Files.writeString(launch.root.resolve("trial-output.md"), "output");
			// The requester's folder holds its broker's results folder, and so the request's copy of the evidence
			Path requester = Files.createDirectories(launch.root.resolve("requester"));
			Path sourceHome = launch.gatewayHome();
			List<String> requested = launch.requestedLaunch(byServer, List.of(),
				Files.createDirectories(launch.root.resolve("requested-project")),
				Files.createDirectories(launch.root.resolve("requested-workspace")),
				List.of("--deny-read", heldOut.toString(), RunnerArguments.CAT_DENY_READ_OPTION, requester.toString(),
					"--read-only-evidence", evidence.toString(), RunnerArguments.OPTIMIZER_SESSION_OPTION));

			launch.serveRequested(requested, sourceHome);

			Path copy = Path.of(requested.get(requested.indexOf("--read-only-evidence") + 1));
			requireThat(copy.startsWith(requester), "copyUnderDenial").withContext(copy, "copy").isTrue();
			requireConfiguredAccess(launch, launch.configurationCopy, "thread/start", List.of(copy), "read");
		}
	}

	/**
	 * Returns which folder that was chosen for a launch has moved since.
	 *
	 * @return {@code false} for a folder that a request server or a broker chose, {@code true} for the results folder,
	 *   which holds the session's folder
	 */
	@DataProvider
	public Object[][] movedFolders()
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
	@Test(dataProvider = "movedFolders", timeOut = 60_000)
	public void movedFolderIsRefused(boolean results) throws IOException
	{
		try (Launch launch = new Launch();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			launch.sandboxed = true;
			Path outside = cleanup.add(Files.createTempDirectory(launch.jvm.temporaryDirectory(), "cat-codex-outside-")).
				toRealPath();
			useToolsFolder(launch, outside, true);
			Path deniedFolder = Files.createDirectories(launch.root.resolve("host")).toRealPath();
			Path target = Files.createDirectories(deniedFolder.resolve("part"));
			Path chosen = launch.root.resolve("responses");
			if (results)
				chosen = launch.results;
			else
				launch.catFolders = List.of(chosen);
			// The path was chosen while it named a folder of its own
			Files.createSymbolicLink(chosen, target);
			launch.deniedReads = List.of(deniedFolder);

			SessionRefusedException refusal = expectThrows(SessionRefusedException.class,
				() -> launch.start(launch.fakeCodex(true)));

			requireThat(refusal.getMessage(), "message").contains(chosen.toString()).contains(target.toString());
		}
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
			Path alias = Files.createSymbolicLink(launch.root.resolve("alias"), launch.root);
			Path sourceHome = launch.gatewayHome();
			List<String> requested = new ArrayList<>(launch.requestedLaunch(false, List.of(),
				Files.createDirectories(launch.root.resolve("requested-project")),
				Files.createDirectories(launch.root.resolve("requested-workspace")), List.of()));
			int project = requested.indexOf("--project") + 1;
			requested.set(project, alias.resolve(launch.root.relativize(Path.of(requested.get(project)))).toString());
			launch.results = alias.resolve("results");
			launch.runnerHome = alias.resolve("runner-home");

			Path session = launch.serveRequested(requested, alias.resolve(launch.root.relativize(sourceHome)));

			requireThat(session, "session").exists();
		}
	}

	/**
	 * Verifies that a {@code --deny-read} of the folder that holds the folders of requested sessions stays closed to a
	 * session whose own folder lies there: the session reads neither evidence nor a link target in another session's
	 * folder and may write nothing there, while its own folder stays usable.
	 *
	 * @throws IOException if a fixture cannot be created or a launch fails
	 */
	@Test(timeOut = 60_000)
	public void deniedRequestedRootStaysClosed() throws IOException
	{
		try (Launch launch = new Launch();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			launch.sandboxed = true;
			Path outside = cleanup.add(Files.createTempDirectory(launch.jvm.temporaryDirectory(), "cat-codex-outside-")).
				toRealPath();
			useToolsFolder(launch, outside, true);
			// The stand-in records the options that it receives around the app server, which hold the mounts
			Path record = outside.resolve("bubblewrap-options");
			writeScript(launch.programs.resolve("bwrap"), "case \" $* \" in *' app-server '*) printf '%s\\n' \"$@\" > '" +
				record + "' ;; esac\nwhile [ \"$1\" != -- ]; do shift; done\nshift\nexec \"$@\"");
			Path state = launch.root.resolve(".cat");
			launch.results = state.resolve("nested/codex/requester/results");
			Path other = Files.createDirectories(state.resolve("nested/codex/other"));
			Path written = Files.createDirectories(other.resolve("output"));
			Path evidence = Files.writeString(other.resolve("evidence.md"), "evidence");
			Path target = Files.writeString(other.resolve("target.txt"), "target");
			Files.createSymbolicLink(launch.project.resolve("link"), target);
			launch.deniedReads = List.of(state);
			launch.extraPermissions = new ExtraPermissions(List.of(written), Set.of());

			SessionRefusedException refusal = expectThrows(SessionRefusedException.class,
				() -> launch.start(launch.fakeCodex(true)));

			requireThat(refusal.getMessage(), "message").contains(written.toString());
			launch.extraPermissions = ExtraPermissions.NONE;
			launch.readOnlyEvidence = List.of(evidence);
			try (LiveNestedSession session = launch.start(launch.fakeCodex(true)))
			{
				Path sessionDirectory = session.nestedSession().directory();
				// The mounts hide the denied folder, so the thread's profile need not name it
				List<String> options = Files.readAllLines(record);
				for (Path file : List.of(evidence, target))
					requireThat(isHidden(options, file), "hidden").withContext(file, "file").isTrue();
				Path project = sessionDirectory.resolve("project");
				requireThat(isHidden(options, project), "hidden").withContext(project, "project").isFalse();
				requireAccess(launch, sessionDirectory, "thread/start", List.of(sessionDirectory.resolve("home")), "write");
				// No entry names the project, the working folder, which the built-in base of the profile lets the session write
				requireAccess(launch, sessionDirectory, "thread/start", List.of(project), "");
			}
		}
	}

	/**
	 * Verifies that a launch that denies reading is not refused because its results folder held a link to another folder
	 * for the harness before the launch: the session lies below the folder that the link leads to, where it reads its own
	 * project and neither another session's file there nor one below a further link of the results folder.
	 *
	 * @throws IOException if a fixture cannot be created or the launch fails
	 */
	@Test(timeOut = 60_000)
	public void launchesBelowLinkedHarnessFolder() throws IOException
	{
		try (Launch launch = new Launch();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			launch.sandboxed = true;
			Path outside = cleanup.add(Files.createTempDirectory(launch.jvm.temporaryDirectory(), "cat-codex-outside-")).
				toRealPath();
			useToolsFolder(launch, outside, true);
			// The stand-in records the options that it receives around the app server, which hold the mounts
			Path record = outside.resolve("bubblewrap-options");
			writeScript(launch.programs.resolve("bwrap"), "case \" $* \" in *' app-server '*) printf '%s\\n' \"$@\" > '" +
				record + "' ;; esac\nwhile [ \"$1\" != -- ]; do shift; done\nshift\nexec \"$@\"");
			Path stored = Files.createDirectories(launch.root.resolve("stored")).toRealPath();
			Path other = Files.createDirectories(launch.root.resolve("stored-other")).toRealPath();
			Path earlier = Files.writeString(Files.createDirectories(stored.resolve("earlier")).resolve("transcript.md"),
				"earlier");
			Path further = Files.writeString(other.resolve("transcript.md"), "further");
			Files.createDirectories(launch.results);
			Files.createSymbolicLink(launch.results.resolve("codex"), stored);
			Files.createSymbolicLink(launch.results.resolve("claude"), other);
			launch.deniedReads = List.of(Files.createDirectories(launch.root.resolve("host")));

			try (LiveNestedSession session = launch.start(launch.fakeCodex(true)))
			{
				Path sessionDirectory = session.nestedSession().directory();
				requireThat(sessionDirectory.getParent(), "sessionParent").isEqualTo(stored);
				List<String> options = Files.readAllLines(record);
				requireThat(isHidden(options, earlier), "hidden").withContext(earlier, "file").isTrue();
				// The further folder holds nothing that the session reads, so the profile denies it without a mount
				requireAccess(launch, sessionDirectory, "thread/start", List.of(further), "deny");
				Path project = sessionDirectory.resolve("project");
				requireThat(isHidden(options, project), "hidden").withContext(project, "project").isFalse();
			}
		}
	}

	/**
	 * Verifies that a launch that denies reading does not resume a session whose harness folder was moved and replaced
	 * with a link since the session started.
	 *
	 * @throws IOException if a fixture cannot be created or a launch fails
	 */
	@Test(timeOut = 60_000)
	public void refusesResumeOfMovedSessionFolder() throws IOException
	{
		try (Launch launch = new Launch())
		{
			launch.sandboxed = true;
			launch.deniedReads = List.of(Files.createDirectories(launch.root.resolve("host")));

			requireMovedFolderNotResumed(launch);
		}
	}

	/**
	 * Verifies that a launch whose own command line denies nothing, asked for by a session whose sandbox denies reading,
	 * does not resume a session whose harness folder was moved and replaced with a link since the session started.
	 *
	 * @throws IOException if a fixture cannot be created or a launch fails
	 */
	@Test(timeOut = 60_000)
	public void refusesMovedFolderForDeniedCaller() throws IOException
	{
		try (Launch launch = new Launch())
		{
			launch.sandboxed = true;
			// The command line denies each of these files of the harness home that exists, which would refuse the resume
			// whatever the asking session may read
			Files.delete(launch.home.resolve("auth.json"));
			Files.delete(launch.home.resolve("config.toml"));
			launch.policyDenials = List.of(Files.createDirectories(launch.root.resolve("host")));

			requireMovedFolderNotResumed(launch);

			requireThat(launch.commandLineDenials, "commandLineDenials").isEmpty();
		}
	}

	/**
	 * Starts a session in a slot, moves its harness folder and leaves a link in the folder's place, and requires that
	 * the launch refuses to resume the session.
	 *
	 * @param launch the fixture, set to deny reading
	 * @throws IOException if a fixture cannot be created or the first launch fails
	 */
	private static void requireMovedFolderNotResumed(Launch launch) throws IOException
	{
		launch.slot = NestedSessionManager.newSlotId(Clock.systemUTC());
		Path sessionDirectory;
		try (LiveNestedSession session = launch.start(launch.fakeCodex(true)))
		{
			launch.manager.recordHarnessSession(session.nestedSession(), THREAD);
			sessionDirectory = session.nestedSession().directory();
		}
		Launch.endOwner(sessionDirectory);
		Path harnessFolder = sessionDirectory.getParent();
		Path stored = Files.move(harnessFolder, launch.root.resolve("stored"));
		Files.createSymbolicLink(harnessFolder, stored);
		launch.resumedSession = THREAD;

		SessionRefusedException refusal = expectThrows(SessionRefusedException.class,
			() -> launch.start(launch.fakeCodex(true)));

		requireThat(refusal.getMessage(), "message").contains(sessionDirectory.toString());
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
	public Object[][] deniedEvidence()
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
	 * @param hasBubblewrap {@code true} if the caller's command search path has bubblewrap
	 * @throws IOException if a fixture cannot be created or a launch fails
	 */
	@Test(dataProvider = "bubblewrapAvailability", timeOut = 60_000)
	public void resumeGrantsNoNewLinkTarget(boolean hasBubblewrap) throws IOException
	{
		try (Launch launch = new Launch();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			launch.sandboxed = true;
			launch.slot = NestedSessionManager.newSlotId(Clock.systemUTC());
			Path outside = cleanup.add(Files.createTempDirectory(launch.jvm.temporaryDirectory(), "cat-codex-outside-")).
				toRealPath();
			useToolsFolder(launch, outside, hasBubblewrap);
			Path deniedFolder = Files.createDirectories(outside.resolve("host-project"));
			Path copy = Files.writeString(deniedFolder.resolve("copy.txt"), "copy");
			Path added = Files.createDirectories(outside.resolve("added"));
			Path shared = Files.createDirectories(outside.resolve("shared"));
			Files.createSymbolicLink(launch.project.resolve("shared"), shared);
			launch.deniedReads = List.of(deniedFolder);

			Path sessionDirectory;
			try (LiveNestedSession session = launch.start(launch.fakeCodex(true)))
			{
				sessionDirectory = session.nestedSession().directory();
				requireAccess(launch, sessionDirectory, "thread/start", List.of(shared), "read");
				launch.manager.recordHarnessSession(session.nestedSession(), THREAD);
			}
			Launch.endOwner(sessionDirectory);
			launch.resumedSession = THREAD;
			Files.createSymbolicLink(sessionDirectory.resolve("project/copy"), copy);
			Files.createSymbolicLink(sessionDirectory.resolve("project/added"), added);

			try (LiveNestedSession session = launch.start(launch.fakeCodex(true)))
			{
				Path resumed = session.nestedSession().directory();
				requireAccess(launch, resumed, "thread/resume", List.of(shared), "read");
				requireAccess(launch, resumed, "thread/resume", List.of(copy), "deny");
				requireAccess(launch, resumed, "thread/resume", List.of(added), "");
			}
		}
	}

	/**
	 * Requires that the thread's permission profile gives the session one access to each of some files: that of the
	 * closest path that holds the file and that the profile or a profile that it extends names, where a profile's entry
	 * replaces that of the profile that it extends for the same path.
	 *
	 * @param launch           the fixture
	 * @param sessionDirectory the nested session's directory
	 * @param method           the request that started or continued the thread
	 * @param files            the real paths
	 * @param access           {@code read}, {@code write} or {@code deny}, or an empty string if no profile may name a
	 *                         path that holds the file
	 * @throws IOException if the configuration or the request cannot be read
	 */
	private static void requireAccess(Launch launch, Path sessionDirectory, String method, List<Path> files,
		String access) throws IOException
	{
		requireConfiguredAccess(launch, sessionDirectory.resolve("home/.codex/config.toml"), method, files, access);
	}

	/**
	 * Requires what {@link #requireAccess} requires, of the profiles that a configuration file defines, such as the
	 * fixture's copy of the configuration of a session that has ended.
	 *
	 * @param launch        the fixture
	 * @param configuration the Codex configuration file
	 * @param method        the request that started or continued the thread
	 * @param files         the real paths
	 * @param access        {@code read}, {@code write} or {@code deny}, or an empty string if no profile may name a path
	 *                      that holds the file
	 * @throws IOException if the configuration or the request cannot be read
	 */
	private static void requireConfiguredAccess(Launch launch, Path configuration, String method, List<Path> files,
		String access) throws IOException
	{
		JsonNode permissions = TomlMapper.builder().build().readTree(Files.readString(configuration)).path("permissions");
		String profile = launch.requestedParameters(method).path("permissions").asString("");
		for (Path file : files)
		{
			String effective = "";
			for (Path holder = file; holder != null && effective.isEmpty(); holder = holder.getParent())
			{
				for (String name = profile; permissions.has(name) && effective.isEmpty();
					name = permissions.path(name).path("extends").asString(""))
				{
					effective = permissions.path(name).path("filesystem").path(holder.toString()).asString("");
				}
			}
			requireThat(effective, "access").withContext(method, "method").withContext(file, "file").isEqualTo(access);
		}
	}

	/**
	 * Indicates whether the mounts of a bubblewrap command hide a file: an empty folder covers it, and no later bind of a
	 * path inside that folder shows it again.
	 *
	 * @param options the command's arguments, in their order
	 * @param file    a real path
	 * @return {@code true} if the command's program cannot read the file
	 */
	private static boolean isHidden(List<String> options, Path file)
	{
		Optional<Path> hiding = Optional.empty();
		for (int i = 0; i < options.size(); ++i)
		{
			String option = options.get(i);
			if (option.equals("--tmpfs"))
			{
				Path covered = Path.of(options.get(i + 1));
				if (file.startsWith(covered))
					hiding = Optional.of(covered);
			}
			boolean binds = option.equals("--bind") || option.equals("--ro-bind");
			if (binds && hiding.isPresent())
			{
				Path shown = Path.of(options.get(i + 2));
				if (file.startsWith(shown) && shown.startsWith(hiding.get()))
					hiding = Optional.empty();
			}
		}
		return hiding.isPresent();
	}

	/**
	 * Verifies that on Linux without bubblewrap a sandboxed session that may request sessions, and whose folder lies
	 * below the folder of requested sessions, starts and is continued.
	 *
	 * @throws IOException if a fixture cannot be created or a launch fails
	 */
	@Test(timeOut = 60_000)
	public void requestingSessionStartsWithoutBubblewrap() throws IOException
	{
		// Requirement: R-I323
		try (Launch launch = new Launch();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			launch.sandboxed = true;
			launch.sessionRequests = 1;
			launch.results = launch.root.resolve(".cat/nested/codex/requester/slots");
			Path outside = cleanup.add(Files.createTempDirectory(launch.jvm.temporaryDirectory(), "cat-codex-outside-")).
				toRealPath();
			useToolsFolder(launch, outside, false);
			launch.slot = NestedSessionManager.newSlotId(Clock.systemUTC());
			Path sessionDirectory;
			try (LiveNestedSession session = launch.start(launch.fakeCodex(true)))
			{
				sessionDirectory = session.nestedSession().directory();
				launch.manager.recordHarnessSession(session.nestedSession(), THREAD);
			}
			Launch.endOwner(sessionDirectory);
			launch.resumedSession = THREAD;

			try (LiveNestedSession session = launch.start(launch.fakeCodex(true)))
			{
				requireThat(session.nestedSession().directory(), "directory").isEqualTo(sessionDirectory);
			}
		}
	}

	/**
	 * Gives the sessions that start a command search path that holds the programs of
	 * {@link #toolsWithoutBubblewrap(Path)} and, if requested, a stand-in for bubblewrap.
	 *
	 * @param launch        the fixture
	 * @param outside       the folder that receives the programs, which the caller may not write
	 * @param hasBubblewrap {@code true} to put a stand-in for bubblewrap on the search path
	 * @throws IOException if a program cannot be created
	 */
	private static void useToolsFolder(Launch launch, Path outside, boolean hasBubblewrap) throws IOException
	{
		launch.systemPath = toolsWithoutBubblewrap(outside.resolve("tools")).toString();
		if (hasBubblewrap)
		{
			launch.programs = Files.createDirectories(outside.resolve("programs"));
			// The stand-in mounts nothing and runs the command that follows bubblewrap's options
			writeScript(launch.programs.resolve("bwrap"), "while [ \"$1\" != -- ]; do shift; done\nshift\nexec \"$@\"");
		}
	}

	/**
	 * Creates a command search path of one folder that holds the programs that a launch and the stand-in for the
	 * {@code codex} program run, and no bubblewrap.
	 *
	 * @param folder the folder to create
	 * @return the folder
	 * @throws IOException if a link cannot be created
	 */
	private static Path toolsWithoutBubblewrap(Path folder) throws IOException
	{
		Files.createDirectories(folder);
		for (String tool : List.of("cat", "cp", "find", "git", "mkdir", "sh"))
		{
			Path program = Path.of("/usr/bin").resolve(tool);
			if (!Files.exists(program))
				program = Path.of("/bin").resolve(tool);
			Files.createSymbolicLink(folder.resolve(tool), program);
		}
		return folder;
	}

	/**
	 * Requires that the thread's permission profile and the profiles that it extends grant no hidden file and deny each
	 * one, and grant the shared folder.
	 *
	 * @param launch           the fixture
	 * @param sessionDirectory the nested session's directory
	 * @param method           the request that started or continued the thread
	 * @param hidden           the files that the session must not read
	 * @param shared           the folder that a link of the project leads to and the session may read
	 * @throws IOException if the configuration or the request cannot be read
	 */
	private static void requireOnlySharedGranted(Launch launch, Path sessionDirectory, String method, List<Path> hidden,
		Path shared) throws IOException
	{
		JsonNode permissions = TomlMapper.builder().build().
			readTree(Files.readString(sessionDirectory.resolve("home/.codex/config.toml"))).
			path("permissions");
		String profile = launch.requestedParameters(method).path("permissions").asString("");
		List<String> sharedAccesses = new ArrayList<>();
		for (String name = profile; permissions.has(name);
			name = permissions.path(name).path("extends").asString(""))
		{
			JsonNode filesystem = permissions.path(name).path("filesystem");
			sharedAccesses.add(filesystem.path(shared.toString()).asString(""));
			for (Path file : hidden)
			{
				requireThat(filesystem.path(file.toString()).asString(""), "grant").withContext(method, "method").
					withContext(file, "file").isNotEqualTo("read").isNotEqualTo("write");
			}
		}
		for (Path file : hidden)
		{
			requireThat(isUnderDenial(permissions.path(profile).path("filesystem"), file), "denied").
				withContext(method, "method").withContext(file, "file").isTrue();
		}
		requireThat(sharedAccesses, "sharedAccesses").withContext(method, "method").contains("read");
	}

	/**
	 * Verifies that a session that a sandboxed session requests has in its project neither a copy of a key file that
	 * the source's token command names by the file's absolute path in the requested project or workspace, nor a commit
	 * that holds it, and that it cannot read the request's own copy of the file. The request carries copies of both
	 * folders, from which the runner prepares the project.
	 *
	 * @throws IOException          if a fixture cannot be created, or the request or the launch fails
	 * @throws InterruptedException if the test is interrupted
	 */
	@Test(timeOut = 60_000)
	public void deniesRequestedKeyCopies() throws IOException, InterruptedException
	{
		try (Launch launch = new Launch();
			TemporaryDirectories cleanup = new TemporaryDirectories();
			CodexLoginService service = CodexLoginServices.start(cleanup, new CodexLoginServices.Keyring(null)))
		{
			launch.loginService = service;
			Path project = launch.root.resolve("requested-project");
			Path projectKey = CodexSourceHomes.secret(Files.createDirectories(project.resolve("keys")).
				resolve("project.key"));
			Path workspace = launch.root.resolve("requested-workspace");
			Path workspaceKey = CodexSourceHomes.secret(Files.createDirectories(workspace.resolve("keys")).
				resolve("workspace.key"));
			Path sourceHome = CodexSourceHomes.create(launch.root, "helper-home");
			CodexSourceHomes.configuration(sourceHome.resolve(".codex"), """
				model_provider = "gateway"
				[model_providers.gateway]
				base_url = "https://gateway.example/v1"
				[model_providers.gateway.auth]
				command = "cat"
				args = ["%s", "%s"]
				""".formatted(projectKey, workspaceKey));

			List<String> requested = new ArrayList<>(launch.requestedLaunch(false, List.of(), project, workspace, List.of()));
			// The broker of a requesting session denies that session's results folder, which holds the request's copies.
			// A request server denies no folder that holds them, so the runner serves the launch without that denial
			int denial = requested.indexOf(RunnerArguments.CAT_FOLDER_DENY_READ_OPTION);
			requested.subList(denial, denial + 2).clear();
			Path sessionDirectory = launch.serveRequested(requested, sourceHome);

			JsonNode configuration = TomlMapper.builder().build().readTree(Files.readString(launch.configurationCopy));
			String profile = launch.requestedParameters("thread/start").path("permissions").asString("");
			JsonNode filesystem = configuration.path("permissions").path(profile).path("filesystem");
			Map<String, Path> received = Map.of(
				"keys/project.key", Path.of(requested.get(requested.indexOf("--project") + 1)),
				"keys/workspace.key", Path.of(requested.get(requested.indexOf("--workspace") + 1)));
			for (Map.Entry<String, Path> entry : received.entrySet())
			{
				String key = entry.getKey();
				Path requestCopy = entry.getValue().resolve(key);
				requireThat(filesystem.path(requestCopy.toString()).asString(""), "requestAccess(" + key + ")").
					isEqualTo("deny");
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
			Path workspace = launch.root.resolve("workspace");
			launch.deniedReads = writeDeniedFiles(launch.project, workspace);

			try (LiveNestedSession session = launch.start(launch.fakeCodex(true), workspace))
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
			Path project = launch.root.resolve("requested-project");
			writeRepository(project.resolve("lib"), "kept.txt", "kept");
			Path workspace = Files.createDirectories(launch.root.resolve("requested-workspace"));
			Path denied = Files.writeString(launch.root.resolve("login.key"), WITHHELD);
			if (named)
				launch.requesterOptions = List.of("--deny-read", denied.toString());
			else
				launch.requesterLoginFiles = List.of(denied);
			Path sourceHome = launch.gatewayHome();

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
			Path project = launch.root.resolve("requested-project");
			Path key = writeRepository(project.resolve("lib"), "key.txt", WITHHELD);
			Path workspace = Files.createDirectories(launch.root.resolve("requested-workspace"));
			launch.requesterLoginFiles = List.of(key);
			Path sourceHome = launch.gatewayHome();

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
		try (Launch launch = new Launch())
		{
			Path project = launch.root.resolve("requested-project");
			Path workspace = launch.root.resolve("requested-workspace");
			List<String> denials = new ArrayList<>();
			for (Path path : writeDeniedFiles(project, workspace))
				denials.addAll(List.of("--deny-read", path.toString()));
			Path sourceHome = launch.gatewayHome();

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
			JsonNode configuration = TomlMapper.builder().build().readTree(Files.readString(launch.configurationCopy));
			String profile = launch.requestedParameters("thread/start").path("permissions").asString("");
			JsonNode filesystem = configuration.path("permissions").path(profile).path("filesystem");
			for (Path copy : requestCopies)
				requireThat(filesystem.path(copy.toString()).asString(""), "access(" + copy + ")").isEqualTo("deny");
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
			launch.slot = NestedSessionManager.newSlotId(Clock.systemUTC());
			Path workspace = launch.root.resolve("workspace");
			launch.deniedReads = writeDeniedFiles(launch.project, workspace);
			Path sessionDirectory;
			try (LiveNestedSession session = launch.start(launch.fakeCodex(true), workspace))
			{
				launch.manager.recordHarnessSession(session.nestedSession(), THREAD);
				sessionDirectory = session.nestedSession().directory();
			}
			Launch.endOwner(sessionDirectory);
			launch.resumedSession = THREAD;
			// A file of the session's own at a path whose source file its start left out
			Path ownFile = Files.writeString(sessionDirectory.resolve("project/project-denied.txt"), "the session's own");

			launch.start(launch.fakeCodex(true), workspace).close();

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
					() -> launch.start(launch.fakeCodex(true), workspace).close());

				requireThat(refusal.getMessage(), "message").contains(path.toString()).contains("Start a new session");
			}
			requireThat(Files.readString(manifest), "manifest").isEqualTo(recorded);
		}
	}

	/**
	 * Verifies that a resume that denies reading a file that the session has removed from its project is refused: the
	 * copy of the project as the session received it, which no profile of the session lets it write, still holds the
	 * file.
	 *
	 * @throws IOException if a fixture cannot be created or the start fails
	 */
	@Test(timeOut = 60_000)
	public void resumeRefusesDenialOfRemovedCopy() throws IOException
	{
		try (Launch launch = new Launch())
		{
			launch.sandboxed = true;
			launch.slot = NestedSessionManager.newSlotId(Clock.systemUTC());
			Path workspace = Files.createDirectories(launch.root.resolve("workspace"));
			Path notes = Files.writeString(launch.project.resolve("notes.txt"), "notes");
			Path outside = Files.writeString(launch.root.resolve("outside.txt"), "outside").toRealPath();
			launch.deniedReads = List.of(outside);
			Path sessionDirectory;
			try (LiveNestedSession session = launch.start(launch.fakeCodex(true), workspace))
			{
				launch.manager.recordHarnessSession(session.nestedSession(), THREAD);
				sessionDirectory = session.nestedSession().directory();
				Path snapshot = sessionDirectory.resolve("initial-project").toRealPath();
				// The denied file shows that the profile under test is the one that names what the session reaches. The
				// built-in base of the profile lets the session write its workspace roots besides what the profile names
				requireConfiguredAccess(launch, launch.configurationCopy, "thread/start", List.of(outside), "deny");
				requireConfiguredAccess(launch, launch.configurationCopy, "thread/start", List.of(snapshot), "");
				requireThat(launch.requestedParameters("thread/start").path("runtimeWorkspaceRoots").valueStream().
					map(root -> Path.of(root.asString())).filter(snapshot::startsWith).toList(),
					"writableHoldersOfSnapshot").isEmpty();
			}
			Launch.endOwner(sessionDirectory);
			launch.resumedSession = THREAD;
			Files.delete(sessionDirectory.resolve("project/notes.txt"));
			launch.deniedReads = List.of(notes);

			SessionRefusedException refusal = expectThrows(SessionRefusedException.class,
				() -> launch.start(launch.fakeCodex(true), workspace).close());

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
			launch.start(launch.fakeCodex(true), workspace).close();
		}
	}

	/**
	 * Verifies that a start whose login reads a file that a repository in a folder of the project has committed, and that
	 * no {@code --deny-read} names, leaves no file or Git object with its content in the session's project or in the copy
	 * that the session's file changes are compared with.
	 *
	 * @throws IOException if a fixture cannot be created or a launch fails
	 */
	@Test(timeOut = 60_000)
	public void startLeavesOutHistoryOfLoginFile() throws IOException
	{
		try (Launch launch = new Launch())
		{
			launch.slot = NestedSessionManager.newSlotId(Clock.systemUTC());
			Path workspace = Files.createDirectories(launch.root.resolve("workspace"));
			launch.sourceHome = writeHomeRepository(launch.project.resolve("lib"));

			Path sessionDirectory = startResumable(launch, workspace);

			requireNoWithheldContent(sessionDirectory.resolve("project"));
			requireNoWithheldContent(sessionDirectory.resolve("initial-project"));
			launch.start(launch.fakeCodex(true), workspace).close();
		}
	}

	/**
	 * Verifies that a start whose only login files lie outside the project and the workspace keeps the history of a
	 * repository in a folder of the project, and that a resume is refused whose login then reads a file that this
	 * repository has committed.
	 *
	 * @throws IOException if a fixture cannot be created or a launch fails
	 */
	@Test(timeOut = 60_000)
	public void resumeRefusesHistoryOfLoginFile() throws IOException
	{
		try (Launch launch = new Launch())
		{
			launch.slot = NestedSessionManager.newSlotId(Clock.systemUTC());
			Path workspace = Files.createDirectories(launch.root.resolve("workspace"));
			Path insideHome = writeHomeRepository(launch.project.resolve("lib"));
			launch.sourceHome = CodexSourceHomes.create(launch.root, "agent-home");
			CodexSourceHomes.apiKeyLogin(launch.sourceHome.resolve(".codex"));
			Path sessionDirectory = startResumable(launch, workspace);
			requireThat(Files.exists(sessionDirectory.resolve("project/lib/.git")), "gitExists").isTrue();

			launch.sourceHome = insideHome;
			SessionRefusedException refusal = expectThrows(SessionRefusedException.class,
				() -> launch.start(launch.fakeCodex(true), workspace));

			requireThat(refusal.getMessage(), "message").contains(insideHome.resolve(".codex/auth.json").toString()).
				contains("Start a new session");
		}
	}

	/**
	 * Verifies that a resume is refused that denies, as a login file of the requesting session's launch, the
	 * {@code auth.json} of the session's own Codex login, which the session's copy of the project holds.
	 *
	 * @throws IOException if a fixture cannot be created or a launch fails
	 */
	@Test(timeOut = 60_000)
	public void resumeRefusesCopiedRequesterLogin() throws IOException
	{
		try (Launch launch = new Launch())
		{
			launch.slot = NestedSessionManager.newSlotId(Clock.systemUTC());
			Path workspace = Files.createDirectories(launch.root.resolve("workspace"));
			Path insideHome = CodexSourceHomes.create(launch.project, "agent-home");
			Path key = CodexSourceHomes.apiKeyLogin(insideHome.resolve(".codex"));
			launch.sourceHome = CodexSourceHomes.create(launch.root, "agent-home");
			CodexSourceHomes.apiKeyLogin(launch.sourceHome.resolve(".codex"));
			startResumable(launch, workspace);

			launch.sourceHome = insideHome;
			launch.catLoginDeniedReads = List.of(key);
			SessionRefusedException refusal = expectThrows(SessionRefusedException.class,
				() -> launch.start(launch.fakeCodex(true), workspace));

			requireThat(refusal.getMessage(), "message").contains(key.toString()).contains("already holds it");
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
			launch.slot = NestedSessionManager.newSlotId(Clock.systemUTC());
			Path workspace = Files.createDirectories(launch.root.resolve("workspace"));
			startResumable(launch, workspace);
			launch.deniedReads = List.of(Files.writeString(launch.project.resolve("later.txt"), "later"),
				workspace.resolve("missing.txt"), Files.writeString(launch.root.resolve("outside.txt"), "outside"));

			launch.start(launch.fakeCodex(true), workspace).close();
		}
	}

	/**
	 * Verifies that a session with a stub directory has a baseline commit without that directory's files, which Git
	 * does not list as untracked, and so a worktree added from the commit, as a child agent's is, lacks them. The files
	 * stay in the project, whose directory is first on the session's command search path, and in the copy that the
	 * session's file changes are compared with. A runner that continues the session leaves all of that as it was.
	 *
	 * @throws IOException if a fixture cannot be created
	 */
	@Test(timeOut = 60_000)
	public void baselineCommitLeavesStubDirectoryOut() throws IOException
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
			try (LiveNestedSession session = launch.start(launch.fakeCodex(true), workspace))
			{
				launch.manager.recordHarnessSession(session.nestedSession(), THREAD);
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
			launch.resumedSession = THREAD;
			try (LiveNestedSession session = launch.start(launch.fakeCodex(true), workspace))
			{
				requireThat(session.nestedSession().directory().resolve("project"), "resumedProject").isEqualTo(project);
				requireThat(GitWorkTrees.status(project), "resumedStatus").
					isEmpty();
			}
			requireThat(Files.readString(launch.pathLog), "resumedPath").startsWith(project.resolve("tools") + ":");
		}
	}

	/**
	 * Verifies that a sandboxed session whose stub directory holds stubs of {@code codex} and of another program starts
	 * the real {@code codex} that the caller's command search path finds, and not the stub, and that its permission
	 * profile denies reading, and so running, the real program of the other stub. Codex's own program is not denied,
	 * because Codex starts each sandboxed command through it. A session without a stub directory denies neither.
	 *
	 * @throws IOException if a fixture cannot be created
	 */
	@Test(timeOut = 60_000)
	public void deniesRealProgramsOfStubs() throws IOException
	{
		try (Launch launch = new Launch())
		{
			Path workspace = launch.root.resolve("workspace");
			Path stubs = Files.createDirectories(workspace.resolve("tools"));
			for (String name : List.of("codex", "cat-fixture-tool"))
			{
				Path stub = Files.writeString(stubs.resolve(name), "#!/bin/sh\nexit 9\n");
				Files.setPosixFilePermissions(stub, PosixFilePermissions.fromString("rwxr-xr-x"));
			}
			launch.sandboxed = true;
			launch.programs = Files.createDirectories(launch.root.resolve("programs"));
			Path codex = Files.move(Path.of(launch.fakeCodex(true)), launch.programs.resolve("codex"));
			Path tool = Files.writeString(launch.programs.resolve("cat-fixture-tool"), "real");

			String withoutStubs;
			try (LiveNestedSession session = launch.start("codex", workspace))
			{
				withoutStubs = configuration(session);
			}
			requireThat(withoutStubs, "withoutStubs").doesNotContain(codex.toString()).doesNotContain(tool.toString());

			Files.delete(launch.pathLog);
			launch.stubDirectory = "tools";
			String withStubs;
			try (LiveNestedSession session = launch.start("codex", workspace))
			{
				withStubs = configuration(session);
			}
			requireThat(Files.exists(launch.pathLog), "realCodexStarted").isTrue();
			requireThat(withStubs, "withStubs").contains("\"" + tool + "\" = \"deny\"").
				doesNotContain(codex.toString());
		}
	}

	/**
	 * Verifies that a resumed session takes its stubs from its workspace and not from its project's copy of them: it
	 * denies the real program of a stub although the session added, to its copy, the line that keeps a real program
	 * runnable.
	 *
	 * @throws IOException if a fixture cannot be created
	 */
	@Test(timeOut = 60_000)
	public void resumeKeepsStubDenial() throws IOException
	{
		try (Launch launch = new Launch())
		{
			Path workspace = launch.root.resolve("workspace");
			Path tool = launch.addStubbedTool(workspace);
			launch.sandboxed = true;
			launch.slot = NestedSessionManager.newSlotId(Clock.systemUTC());

			Path sessionDirectory;
			try (LiveNestedSession session = launch.start(launch.fakeCodex(true), workspace))
			{
				launch.manager.recordHarnessSession(session.nestedSession(), THREAD);
				sessionDirectory = session.nestedSession().directory();
			}
			Files.writeString(sessionDirectory.resolve("project/tools/cat-fixture-tool"),
				"# " + StubbedPrograms.ALLOW_REAL_PROGRAM_MARKER + "\n");
			// A configuration that the first start left would show the denial whatever the resumed start decides. The
			// resumed start reads the file, so it stays, empty
			Files.writeString(configurationFile(sessionDirectory), "");
			Launch.endOwner(sessionDirectory);
			launch.resumedSession = THREAD;

			try (LiveNestedSession session = launch.start(launch.fakeCodex(true), workspace))
			{
				requireThat(configuration(session), "resumedConfiguration").contains("\"" + tool + "\" = \"deny\"");
			}
		}
	}

	/**
	 * Verifies that a launch whose stub stands in for a link to a program that another command name also runs is refused
	 * before the runner runs Codex.
	 *
	 * @throws IOException if a fixture cannot be created
	 */
	@Test(timeOut = 60_000)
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
			launch.sandboxed = true;

			try
			{
				launch.start(launch.fakeCodex(true), workspace);
				throw new AssertionError("The launch was not refused");
			}
			catch (IOException e)
			{
				requireThat(e.getMessage(), "message").contains("cat-fixture-other");
			}

			requireThat(Files.exists(launch.runLog), "codexRan").isFalse();
		}
	}

	/**
	 * Returns the configuration that the runner gave the Codex of a session in a Codex home of its own.
	 *
	 * @param session the session
	 * @return the configuration file's text
	 * @throws IOException if the file cannot be read
	 */
	private static String configuration(LiveNestedSession session) throws IOException
	{
		return Files.readString(configurationFile(session.nestedSession().directory()));
	}

	/**
	 * Returns the configuration file of the Codex of a session in a Codex home of its own.
	 *
	 * @param sessionDirectory the nested session's directory
	 * @return the file's path
	 */
	private static Path configurationFile(Path sessionDirectory)
	{
		return sessionDirectory.resolve("home/.codex/config.toml");
	}

	/**
	 * Verifies that a launch is refused, with a {@link SessionRefusedException} that names the {@code bwrap} on the
	 * launcher's {@code PATH}, before the runner runs Codex, when the limits that bound the launch say that the commands
	 * of a session above it may write that program's folder.
	 *
	 * @throws IOException if a fixture cannot be created
	 */
	@Test
	public void refusesBubblewrapParentMayWrite() throws IOException
	{
		try (Launch launch = new Launch())
		{
			launch.sandboxed = true;
			// Without a harness home, the runner also checks bwrap when it binds hooks, after it has run Codex
			launch.sandboxedInHarnessHome = true;
			launch.programs = Files.createDirectories(launch.root.resolve("programs"));
			Path bubblewrap = Files.writeString(launch.programs.resolve("bwrap"), "#!/bin/sh\nexit 1\n");
			Files.setPosixFilePermissions(bubblewrap, PosixFilePermissions.fromString("rwxr-xr-x"));
			launch.parentWrites = List.of(new ParentWrites(List.of(launch.programs), List.of(), List.of(), Set.of()));
			String codex = launch.fakeCodex(true);

			// A session that started is closed before the assertion fails
			SessionRefusedException refusal = expectThrows(SessionRefusedException.class,
				() -> launch.start(codex).close());

			requireThat(refusal.getMessage(), "message").contains("CAT will not run " + bubblewrap);
			requireThat(Files.exists(launch.runLog), "codexRan").isFalse();
		}
	}

	/**
	 * Verifies that a sandboxed launch keeps the output of each Codex command that it runs in a file of its own although
	 * the command's arguments, which hold the session's settings and their paths, are longer than a file's name may be.
	 *
	 * @throws IOException if a fixture cannot be created
	 */
	@Test(timeOut = 60_000)
	public void keepsOutputOfLongCommands() throws IOException
	{
		try (Launch launch = new Launch())
		{
			launch.sandboxed = true;
			// A harness home's session takes its settings on the command line
			launch.sandboxedInHarnessHome = true;
			// The runner then also asks for Codex's version, and refuses the launch
			launch.networkProxyRow = "network_proxy removed false";
			launch.slot = NestedSessionManager.newSlotId(Clock.systemUTC());
			String codex = launch.fakeCodex(true);

			// A session that started is closed before the assertion fails
			SessionRefusedException refusal = expectThrows(SessionRefusedException.class,
				() -> launch.start(codex).close());

			requireThat(refusal.getMessage(), "message").contains("Codex 0.1.0 no longer limits");
			List<String> outputs = new ArrayList<>();
			try (Stream<Path> files = Files.list(launch.results.resolve("codex").resolve(launch.slot).
				resolve("artifacts")))
			{
				for (Path file : files.filter(file -> file.toString().endsWith(".stdout")).toList())
					outputs.add(Files.readString(file));
			}
			requireThat(outputs, "outputs").containsExactly(List.of("codex-cli 0.1.0\n",
				"network_proxy removed false\n"));
		}
	}

	/**
	 * Verifies that a launch under a sandboxed session that names the Codex program {@code codex} starts the real file
	 * of the link that the caller's command search path finds, for every Codex command of the session, so that the
	 * runner starts the file that it checked and not whatever the name finds when a command starts.
	 *
	 * @throws IOException if a fixture cannot be created
	 */
	@Test(timeOut = 60_000)
	public void startsCheckedCodexFile() throws IOException
	{
		try (Launch launch = new Launch())
		{
			Path codex = launch.installNamedCodex(launch.root.resolve("installed"));
			Files.createSymbolicLink(launch.programs.resolve("codex"), codex);
			launch.sandboxed = true;
			launch.parentWrites = List.of(new ParentWrites(List.of(launch.project), List.of(), List.of(), Set.of()));

			try (LiveNestedSession session = launch.start("codex"))
			{
				requireThat(session.processIsAlive(), "alive").isTrue();
			}

			requireThat(Set.copyOf(Files.readAllLines(launch.programLog)), "startedPrograms").
				isEqualTo(Set.of(codex.toString()));
		}
	}

	/**
	 * Verifies that a launch under a sandboxed session that passes the Codex program that a request server checked, run
	 * through {@link CodexRunnerCli#serve}, starts that file for every Codex command of the session and no other,
	 * although the caller's command search path finds a different {@code codex}.
	 *
	 * @throws IOException if a fixture cannot be created or the launch fails
	 */
	@Test(timeOut = 60_000)
	public void startsOnlyPassedCheckedCodex() throws IOException
	{
		try (Launch launch = new Launch())
		{
			launch.installNamedCodex(launch.root.resolve("programs"));
			Path checked = Files.move(Path.of(launch.fakeCodex(true)),
				Files.createDirectories(launch.root.resolve("checked-codex")).resolve("codex"));
			launch.sandboxed = true;

			launch.serve(checked, true, List.of());

			requireThat(Set.copyOf(Files.readAllLines(launch.programLog)), "startedPrograms").
				isEqualTo(Set.of(checked.toString()));
		}
	}

	/**
	 * Verifies that a launch that names the Codex program {@code codex} is refused, naming the program, before the
	 * runner runs it, when the commands of the sandboxed session above may write the folder of the program that the
	 * caller's command search path finds.
	 *
	 * @throws IOException if a fixture cannot be created
	 */
	@Test(timeOut = 60_000)
	public void refusesNamedCodexParentMayWrite() throws IOException
	{
		try (Launch launch = new Launch())
		{
			Path codex = launch.installNamedCodex(launch.root.resolve("programs"));
			launch.sandboxed = true;
			launch.parentWrites = List.of(new ParentWrites(List.of(launch.programs), List.of(), List.of(), Set.of()));

			// A session that started is closed before the assertion fails
			SessionRefusedException refusal = expectThrows(SessionRefusedException.class,
				() -> launch.start("codex").close());

			requireThat(refusal.getMessage(), "message").contains(codex.toString());
			requireThat(Files.exists(launch.runLog), "codexRan").isFalse();
		}
	}

	/**
	 * Verifies that a launch under a sandboxed session that names the Codex program {@code codex}, which only a relative
	 * folder of the caller's command search path holds, is refused, naming the program, since the folder that a command
	 * is run from would decide which file starts.
	 *
	 * @throws IOException if a fixture cannot be created
	 */
	@Test(timeOut = 60_000)
	public void refusesNamedCodexOnRelativePath() throws IOException
	{
		try (Launch launch = new Launch())
		{
			launch.installNamedCodex(launch.root.resolve("programs"));
			launch.programs = Path.of(RelativePathEntries.naming(launch.programs));
			launch.sandboxed = true;
			launch.parentWrites = List.of(new ParentWrites(List.of(launch.project), List.of(), List.of(), Set.of()));

			// A session that started is closed before the assertion fails
			SessionRefusedException refusal = expectThrows(SessionRefusedException.class,
				() -> launch.start("codex").close());

			requireThat(refusal.getMessage(), "message").contains("which file codex names");
			requireThat(Files.exists(launch.runLog), "codexRan").isFalse();
		}
	}

	/**
	 * Verifies that the configuration of a session that a sandboxed session requests marks as untrusted exactly the
	 * working directory that the app-server receives, when the session starts and when it resumes over a configuration
	 * that records that directory as trusted.
	 *
	 * @throws IOException if a fixture cannot be created or a launch fails
	 */
	@Test(timeOut = 60_000)
	public void marksUntrustedForSandboxedRequester() throws IOException
	{
		try (Launch launch = new Launch())
		{
			launch.sandboxed = true;

			Configurations configurations = startThenResume(launch);

			String workingDirectory = configurations.workingDirectory();
			requireOnlyProject(configurations.started(), workingDirectory, "untrusted", "startedProjects");
			requireOnlyProject(configurations.resumed(), workingDirectory, "untrusted", "resumedProjects");
		}
	}

	/**
	 * Verifies that the configuration of a session that a session without a sandbox requests records no trust level at
	 * its start, and keeps, when the session resumes, the trust that its home's configuration records for its working
	 * directory.
	 *
	 * @throws IOException if a fixture cannot be created or a launch fails
	 */
	@Test(timeOut = 60_000)
	public void addsNoMarkForUnsandboxedRequester() throws IOException
	{
		try (Launch launch = new Launch())
		{
			launch.unsandboxedInOwnHome = true;

			Configurations configurations = startThenResume(launch);

			requireThat(configurations.started().has("projects"), "startedHasProjects").isFalse();
			requireOnlyProject(configurations.resumed(), configurations.workingDirectory(), "trusted",
				"resumedProjects");
		}
	}

	/**
	 * Verifies that a session that a sandboxed session requests through {@link CodexRunnerCli#serve} marks its working
	 * directory as untrusted when it starts and when a launch resumes it.
	 *
	 * @throws IOException if a fixture cannot be created or a launch fails
	 */
	@Test(timeOut = 60_000)
	public void marksUntrustedWhenServed() throws IOException
	{
		try (Launch launch = new Launch())
		{
			Configurations configurations = serveThenResume(launch, List.of());

			String workingDirectory = configurations.workingDirectory();
			requireOnlyProject(configurations.started(), workingDirectory, "untrusted", "startedProjects");
			requireOnlyProject(configurations.resumed(), workingDirectory, "untrusted", "resumedProjects");
		}
	}

	/**
	 * Verifies that a prompt optimizer's trial that a sandboxed session requests, launched with the options that the
	 * optimizer gives a trial, marks its working directory as untrusted when it starts and when a launch resumes it.
	 *
	 * @throws IOException          if a fixture cannot be created or a launch fails
	 * @throws InterruptedException if the wait for the optimizer's launch is interrupted
	 * @throws ExecutionException   if the optimizer's session cannot determine a result
	 * @throws TimeoutException     if the optimizer's session does not finish
	 */
	@Test(timeOut = 60_000)
	public void marksTrialUntrustedWhenServed()
		throws IOException, InterruptedException, ExecutionException, TimeoutException
	{
		try (Launch launch = new Launch())
		{
			Configurations configurations = serveThenResume(launch, trialOptions(launch));

			String workingDirectory = configurations.workingDirectory();
			requireOnlyProject(configurations.started(), workingDirectory, "untrusted", "startedProjects");
			requireOnlyProject(configurations.resumed(), workingDirectory, "untrusted", "resumedProjects");
		}
	}

	/**
	 * Verifies that a session that a sandboxed session requests with {@code --harness-home}, in a harness home whose
	 * {@code config.toml} records the session's working directory as trusted, receives on its Codex command line a
	 * {@code projects} setting that marks exactly that directory as untrusted, when it starts and when a launch resumes
	 * it.
	 *
	 * @throws IOException if a fixture cannot be created or a launch fails
	 */
	@Test(timeOut = 60_000)
	public void marksUntrustedInHarnessHome() throws IOException
	{
		try (Launch launch = new Launch())
		{
			launch.sandboxed = true;
			launch.sandboxedInHarnessHome = true;
			launch.systemPath = "/usr/bin:/bin";
			String slot = NestedSessionManager.newSlotId(Clock.systemUTC());
			String workingDirectory = launch.results.resolve("codex").resolve(slot).resolve("project").toString();
			Files.writeString(launch.home.resolve("config.toml"), """
				[projects."%s"]
				trust_level = "trusted"
				""".formatted(workingDirectory), StandardOpenOption.APPEND);
			Path codex = Path.of(launch.fakeCodex(true));

			serveAbandonedStart(launch, codex, slot, List.of("--harness-home", launch.home.toString()));
			requireThat(launch.requestedDirectory("thread/start"), "startedDirectory").isEqualTo(workingDirectory);
			requireOnlyProject(launch.readCommandLineProjects(), workingDirectory, "untrusted", "startedProjects");

			// The arguments that the start recorded must not stand in for those of the resume
			Files.delete(launch.arguments);
			serveResume(launch, codex, slot);
			requireThat(launch.requestedDirectory("thread/resume"), "resumedDirectory").isEqualTo(workingDirectory);
			requireOnlyProject(launch.readCommandLineProjects(), workingDirectory, "untrusted", "resumedProjects");
		}
	}

	/**
	 * Verifies that a session that a sandboxed session requests with {@code --harness-home}, in a harness home whose
	 * token command reads a key file in the project by a relative path, receives on its Codex command line the command's
	 * program and working folder as CAT checked them, and cannot read the key file or its copy in the session's project.
	 *
	 * @throws IOException if a fixture cannot be created or the launch fails
	 */
	@Test(timeOut = 60_000)
	public void hidesKeyOfHarnessHomeCommand() throws IOException
	{
		try (Launch launch = new Launch())
		{
			launch.sandboxed = true;
			launch.sandboxedInHarnessHome = true;
			launch.systemPath = "/usr/bin:/bin";
			String slot = NestedSessionManager.newSlotId(Clock.systemUTC());
			Path key = CodexSourceHomes.secret(launch.project.resolve("api.key"));
			setTokenCommand(launch.home, launch.project);
			Path codex = Path.of(launch.fakeCodex(true));

			serveAbandonedStart(launch, codex, slot, List.of("--harness-home", launch.home.toString()));

			JsonNode command = launch.readCommandLineSetting("model_providers").path("model_providers").path("gateway").
				path("auth");
			// env starts the program that the runner's PATH leads to, with that PATH
			requireThat(command.path("command").asString(), "command").endsWith("/env");
			List<String> words = new ArrayList<>();
			for (JsonNode word : command.path("args"))
				words.add(word.asString());
			requireThat(words.get(1), "program").endsWith("/cat");
			requireThat(words.subList(2, words.size()), "programArguments").isEqualTo(List.of("api.key"));
			requireThat(command.path("cwd").asString(), "cwd").isEqualTo(launch.project.toString());
			String profile = launch.requestedParameters("thread/start").path("permissions").asString("");
			JsonNode filesystem = launch.readCommandLineSetting("permissions").path("permissions").path(profile).
				path("filesystem");
			Path copy = launch.results.resolve("codex").resolve(slot).resolve("project/api.key");
			requireThat(filesystem.path(copy.toString()).asString(""), "copyAccess").isEqualTo("deny");
			requireThat(filesystem.path(key.toString()).asString(""), "keyAccess").isEqualTo("deny");
		}
	}

	/**
	 * Provides the token commands that look up a program on their command search path.
	 *
	 * @return for each case, {@code false} if the command is the bare name of a program on the runner's {@code PATH}, or
	 *   {@code true} if it is a script that runs that program by its bare name
	 */
	@DataProvider
	public static Object[][] tokenCommandForms()
	{
		return new Object[][]
		{
			{false},
			{true}
		};
	}

	/**
	 * Verifies that the token command of a harness home in a sandboxed session, which no sandboxed session requested,
	 * runs the runner's program although the session's command search path leads to a stub of the same name first.
	 *
	 * @param scripted {@code true} if the command is a script that runs the program by its bare name
	 * @throws IOException          if a fixture cannot be created or the launch fails
	 * @throws InterruptedException if the wait for the command is interrupted
	 */
	@Test(dataProvider = "tokenCommandForms", timeOut = 60_000)
	public void runsHarnessCommandOnRunnerPath(boolean scripted) throws IOException, InterruptedException
	{
		if (Platform.current().isWindows())
			throw new SkipException("The token command of this test is a shell script");
		try (Launch launch = new Launch())
		{
			launch.sandboxed = true;
			launch.sandboxedInHarnessHome = true;
			launch.systemPath = "/usr/bin:/bin";
			launch.programs = Files.createDirectories(launch.root.resolve("programs"));
			Path workspace = launch.root.resolve("workspace");
			writeScript(Files.createDirectories(workspace.resolve("tools")).resolve("cat-fixture-token"), "echo stub");
			writeScript(launch.programs.resolve("cat-fixture-token"), "echo real");
			String tokenCommand = "cat-fixture-token";
			if (scripted)
				tokenCommand = writeScript(launch.programs.resolve("token.sh"), "cat-fixture-token").toString();
			Files.writeString(launch.home.resolve("config.toml"), """
				model_provider = "gateway"
				[model_providers.gateway]
				base_url = "https://api.openai.com/v1"
				[model_providers.gateway.auth]
				command = "%s"
				cwd = "%s"
				""".formatted(tokenCommand, launch.project), StandardOpenOption.APPEND);
			String slot = NestedSessionManager.newSlotId(Clock.systemUTC());
			Path codex = Path.of(launch.fakeCodex(true));

			serveAbandonedStart(launch, codex, slot, List.of("--harness-home", launch.home.toString(), "--workspace",
				workspace.toString(), "--stub-directory", "tools"));

			String sessionPath = Files.readString(launch.pathLog).strip();
			Path stubFolder = launch.results.resolve("codex").resolve(slot).resolve("project/tools");
			requireThat(sessionPath, "sessionPath").startsWith(stubFolder + ":");
			JsonNode auth = launch.readCommandLineSetting("model_providers").path("model_providers").path("gateway").
				path("auth");
			requireThat(runTokenCommand(auth, sessionPath), "printed").isEqualTo("real");
		}
	}

	/**
	 * Writes a shell script that every user may run.
	 *
	 * @param file the script
	 * @param body the script's command
	 * @return the script
	 * @throws IOException if the script cannot be written
	 */
	private static Path writeScript(Path file, String body) throws IOException
	{
		Files.writeString(file, "#!/bin/sh\n" + body + "\n");
		return Files.setPosixFilePermissions(file, PosixFilePermissions.fromString("rwxr-xr-x"));
	}

	/**
	 * Runs a provider's token command as the session's Codex does: with the session's command search path, on which it
	 * also looks up the command's program.
	 *
	 * @param auth        the provider's {@code auth} table as the session's Codex receives it
	 * @param sessionPath the {@code PATH} of the session's Codex
	 * @return what the command printed, without surrounding whitespace
	 * @throws IOException          if the command cannot be started
	 * @throws InterruptedException if the wait for the command is interrupted
	 */
	private static String runTokenCommand(JsonNode auth, String sessionPath) throws IOException, InterruptedException
	{
		List<String> command = new ArrayList<>();
		command.add(Platform.current().findProgram(auth.path("command").asString(), Map.of("PATH", sessionPath)));
		for (JsonNode argument : auth.path("args"))
			command.add(argument.asString());
		ProcessBuilder builder = new ProcessBuilder(command).directory(Path.of(auth.path("cwd").asString()).toFile());
		builder.environment().put("PATH", sessionPath);
		try (Process process = builder.start())
		{
			String printed = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
			requireThat(process.waitFor(), "exitStatus").isEqualTo(0);
			return printed.strip();
		}
	}

	/**
	 * Verifies that a session with {@code --harness-home} that neither has a sandbox nor comes from a session with one
	 * receives no setting of the provider of the harness home's token command, so it runs the command as the folder sets
	 * it.
	 *
	 * @throws IOException if a fixture cannot be created or the launch fails
	 */
	@Test(timeOut = 60_000)
	public void keepsHarnessCommandUnsandboxed() throws IOException
	{
		try (Launch launch = new Launch())
		{
			launch.systemPath = "/usr/bin:/bin";
			String slot = NestedSessionManager.newSlotId(Clock.systemUTC());
			setTokenCommand(launch.home, launch.project);
			Path codex = Path.of(launch.fakeCodex(true));

			serveAbandonedStart(launch, codex, slot, List.of("--harness-home", launch.home.toString()));

			requireThat(launch.commandLineSettings("model_providers"), "providerSettings").isEmpty();
		}
	}

	/**
	 * Adds to a harness home's configuration a provider whose token command reads {@code api.key}.
	 *
	 * @param harnessHome the harness home
	 * @param directory   the folder that the command runs in
	 * @throws IOException if the configuration cannot be written
	 */
	private static void setTokenCommand(Path harnessHome, Path directory) throws IOException
	{
		Files.writeString(harnessHome.resolve("config.toml"), """
			model_provider = "gateway"
			[model_providers.gateway]
			base_url = "https://api.openai.com/v1"
			[model_providers.gateway.auth]
			command = "cat"
			args = ["api.key"]
			cwd = "%s"
			""".formatted(directory), StandardOpenOption.APPEND);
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
		try (LiveNestedSession session = launch.start(launch.fakeCodex(true), workspace))
		{
			launch.manager.recordHarnessSession(session.nestedSession(), THREAD);
			sessionDirectory = session.nestedSession().directory();
		}
		Launch.endOwner(sessionDirectory);
		launch.resumedSession = THREAD;
		return sessionDirectory;
	}

	/**
	 * Returns a Codex configuration whose token command prints a key file.
	 *
	 * @param key    the key file, as the command names it
	 * @param folder the folder that the command runs in
	 * @return the configuration
	 */
	private static String tokenConfiguration(String key, Path folder)
	{
		return """
			model_provider = "gateway"
			[model_providers.gateway]
			base_url = "https://gateway.example/v1"
			[model_providers.gateway.auth]
			command = "cat"
			args = ["%s"]
			cwd = "%s"
			""".formatted(key, folder);
	}

	/**
	 * Writes the session's own file at a place in its project, commits it, and then stages a changed version of it.
	 *
	 * @param project the session's project
	 * @param file    the file, relative to the project
	 * @throws IOException if the file cannot be written or Git fails
	 */
	private static void holdOwnFile(Path project, String file) throws IOException
	{
		Path own = project.resolve(file);
		Files.createDirectories(own.getParent());
		Files.writeString(own, "committed own file");
		Git git = GitWorkTrees.inTestRepository(project);
		git.run("add", "--force", "--", file);
		git.run("-c", "user.name=test", "-c", "user.email=test@example.com", "-c", "commit.gpgSign=false", "commit",
			"--quiet", "--message", "own file");
		Files.writeString(own, "staged own file");
		git.run("add", "--force", "--", file);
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
		try (Stream<Path> entries = Files.walk(folder))
		{
			files = entries.filter(Files::isRegularFile).toList();
		}
		for (Path file : files)
			Files.delete(file);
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
	 * Creates a home folder whose Codex login holds the withheld text, inside a new repository that has committed it.
	 *
	 * @param home the home folder, which is created
	 * @return the home folder
	 * @throws IOException if the repository cannot be written
	 */
	private static Path writeHomeRepository(Path home) throws IOException
	{
		Path login = CodexSourceHomes.apiKeyLogin(home.resolve(".codex"));
		Files.writeString(login, Files.readString(login).replace(CodexSourceHomes.SECRET, WITHHELD));
		writeRepository(home, "kept.txt", "kept");
		return home;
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
	 * Indicates whether a permission profile denies reading a path or a folder above it.
	 *
	 * @param filesystem the profile's filesystem entries
	 * @param path       the absolute path
	 * @return {@code true} if an entry of the path or of a folder above it denies it
	 */
	private static boolean isUnderDenial(JsonNode filesystem, Path path)
	{
		for (Path covered = path; covered != null; covered = covered.getParent())
		{
			if (filesystem.path(covered.toString()).asString("").equals("deny"))
				return true;
		}
		return false;
	}

	/**
	 * Returns the options that the prompt optimizer gives the runner that starts a trial, apart from the artifact, the
	 * project, the results folder, the model and the effort, which {@link Launch#serve} names for the fixture.
	 *
	 * @param launch the fixture
	 * @return the options
	 * @throws IOException          if a fixture cannot be created
	 * @throws InterruptedException if the wait for the trial is interrupted
	 * @throws ExecutionException   if the trial cannot determine a result
	 * @throws TimeoutException     if the trial does not finish
	 */
	private static List<String> trialOptions(Launch launch)
		throws IOException, InterruptedException, ExecutionException, TimeoutException
	{
		Path trial = Files.createDirectory(launch.root.resolve("trial"));
		Path source = Files.createDirectory(trial.resolve("source"));
		Path artifact = Files.createDirectory(trial.resolve("artifact"));
		RunnerSessions.Settings settings = new RunnerSessions.Settings(launch.jvm, artifact, trial.resolve("results"),
			List::of, true, Map.of(), Files.createDirectory(trial.resolve("configuration")), HarnessCapacity.unlimited(),
			Clock.systemUTC(), Yielding.fileReplacer());
		List<List<String>> launches = new CopyOnWriteArrayList<>();
		CodexSessions sessions = CodexSessionsSecrets.getCodexSessionsAccess().
			newCodexSessions(settings, (options, input, output) ->
		{
			launches.add(options);
			ScriptedHarness.serve(Path.of(ScriptedHarness.optionValue(options, "--results")), "codex",
				List.of(Turn.replies("ok")), input, output);
		});

		SessionResult result = sessions.start(new SessionRequest(SessionRole.TRIAL, Part.DEVELOPMENT, source,
			List.of("brief"), List.of(), Duration.ofSeconds(30), new TrialProfile("gpt-6-luna", "low"),
			TestWorkspace.NONE, List.of())).completion().toCompletableFuture().get(30, TimeUnit.SECONDS);
		requireThat(result, "result").isInstanceOf(SessionResult.Completed.class);

		Set<String> namedByFixture = Set.of("--artifact", "--project", "--results", "--model", "--effort");
		List<String> options = launches.getFirst();
		List<String> kept = new ArrayList<>();
		for (int index = 0; index < options.size(); ++index)
		{
			if (namedByFixture.contains(options.get(index)))
				++index;
			else
				kept.add(options.get(index));
		}
		return kept;
	}

	/**
	 * Starts a session in a Codex home of its own and, after its owner ends, resumes it over a configuration in that
	 * home which records the session's working directory as trusted.
	 *
	 * @param launch the fixture, set to run the session in a Codex home of its own
	 * @return the working directory and the configurations
	 * @throws IOException if a fixture cannot be created or a launch fails
	 */
	private static Configurations startThenResume(Launch launch) throws IOException
	{
		launch.systemPath = "/usr/bin:/bin";
		launch.slot = NestedSessionManager.newSlotId(Clock.systemUTC());
		String codex = launch.fakeCodex(true);

		Path sessionDirectory;
		String workingDirectory;
		JsonNode started;
		try (LiveNestedSession session = launch.start(codex))
		{
			launch.manager.recordHarnessSession(session.nestedSession(), THREAD);
			sessionDirectory = session.nestedSession().directory();
			workingDirectory = launch.requestedDirectory("thread/start");
			started = parsedConfiguration(sessionDirectory);
		}
		recordTrust(sessionDirectory, workingDirectory);
		Launch.endOwner(sessionDirectory);
		launch.resumedSession = THREAD;

		try (LiveNestedSession _ = launch.start(codex))
		{
			requireThat(launch.requestedDirectory("thread/resume"), "resumedDirectory").isEqualTo(workingDirectory);
			JsonNode resumed = parsedConfiguration(sessionDirectory);
			// The file that the resume read lacks this key, so the resume wrote the configuration read here
			requireThat(resumed.has("project_root_markers"), "resumeWroteConfiguration").isTrue();
			return new Configurations(workingDirectory, started, resumed);
		}
	}

	/**
	 * Serves a session that a sandboxed session requests and whose requester goes away before completing it, then serves
	 * a launch that resumes it, as a request server starts one, over a configuration in its home which records the
	 * session's working directory as trusted. That launch names the session's slot and thread and a startup permit, and
	 * none of the options that the session's start fixed.
	 *
	 * @param launch       the fixture
	 * @param startOptions the options that the start adds, which the resume does not repeat
	 * @return the working directory and the configurations
	 * @throws IOException if a fixture cannot be created or a launch fails
	 */
	private static Configurations serveThenResume(Launch launch, List<String> startOptions) throws IOException
	{
		launch.sandboxed = true;
		launch.systemPath = "/usr/bin:/bin";
		String slot = NestedSessionManager.newSlotId(Clock.systemUTC());
		Path codex = Path.of(launch.fakeCodex(true));

		serveAbandonedStart(launch, codex, slot, startOptions);
		Path sessionDirectory = launch.results.resolve("codex").resolve(slot);
		String workingDirectory = launch.requestedDirectory("thread/start");
		JsonNode started = parsedConfiguration(sessionDirectory);
		recordTrust(sessionDirectory, workingDirectory);

		serveResume(launch, codex, slot);
		requireThat(launch.requestedDirectory("thread/resume"), "resumedDirectory").isEqualTo(workingDirectory);
		JsonNode resumed = parsedConfiguration(sessionDirectory);
		// The file that the resume read lacks this key, so the resume wrote the configuration read here
		requireThat(resumed.has("project_root_markers"), "resumeWroteConfiguration").isTrue();
		return new Configurations(workingDirectory, started, resumed);
	}

	/**
	 * Serves a launch that starts a session for a sandboxed requester that goes away before completing it, which leaves
	 * the session in its slot resumable.
	 *
	 * @param launch       the fixture, set to start a session that a sandboxed session requests
	 * @param codex        the Codex program that the launch passes
	 * @param slot         the slot of the session
	 * @param startOptions the options that the start adds
	 * @throws IOException if a file cannot be written, or the launch fails for a reason other than the requester going
	 *                     away
	 */
	private static void serveAbandonedStart(Launch launch, Path codex, String slot, List<String> startOptions)
		throws IOException
	{
		List<String> options = new ArrayList<>(List.of("--slot-id", slot));
		options.addAll(startOptions);

		// A session that its input completes has ended and cannot be resumed
		try
		{
			launch.serve(codex, false, options);
			throw new AssertionError("The input of the session ended without a complete message, and serving succeeded");
		}
		catch (IOException e)
		{
			requireThat(e.getMessage(), "message").isEqualTo("Bridge input ended without a complete message");
		}
	}

	/**
	 * Serves a launch that resumes the session that {@link #serveAbandonedStart} left, as a request server starts one.
	 * The launch names the session's slot and thread and a startup permit, and none of the options that the session's
	 * start fixed.
	 *
	 * @param launch the fixture
	 * @param codex  the Codex program that the launch passes
	 * @param slot   the slot of the session
	 * @throws IOException if a file cannot be written or the launch fails
	 */
	private static void serveResume(Launch launch, Path codex, String slot) throws IOException
	{
		Path sessionDirectory = launch.results.resolve("codex").resolve(slot);
		// The permit keeps the resume from treating the session whose runner ended as abandoned
		JsonNode manifest = launch.jvm.json().readTree(Files.readString(
			NestedSessionManager.manifestFile(sessionDirectory)));
		String permit = launch.issuePermit(manifest);
		Launch.endOwner(sessionDirectory);

		launch.serve(codex, true, List.of("--slot-id", slot, "--resume-slot", THREAD,
			RunnerArguments.STARTUP_PERMIT_OPTION, permit));
	}

	/**
	 * Replaces the configuration in the home of a session in a Codex home of its own with one that records nothing but
	 * a project as trusted.
	 *
	 * @param sessionDirectory the nested session's directory
	 * @param project          the project's directory
	 * @throws IOException if the file cannot be written
	 */
	private static void recordTrust(Path sessionDirectory, String project) throws IOException
	{
		Files.writeString(configurationFile(sessionDirectory), """
			[projects."%s"]
			trust_level = "trusted"
			""".formatted(project));
	}

	/**
	 * Returns the parsed configuration file of the Codex of a session in a Codex home of its own.
	 *
	 * @param sessionDirectory the nested session's directory
	 * @return the configuration
	 * @throws IOException if the file cannot be read
	 */
	private static JsonNode parsedConfiguration(Path sessionDirectory) throws IOException
	{
		return TomlMapper.builder().build().readTree(Files.readString(configurationFile(sessionDirectory)));
	}

	/**
	 * Requires that a configuration records a trust level for one project alone.
	 *
	 * @param configuration    the parsed configuration
	 * @param workingDirectory the project's directory
	 * @param trustLevel       the level that the configuration records for the project
	 * @param name             the name of the projects table in a failure's message
	 */
	private static void requireOnlyProject(JsonNode configuration, String workingDirectory, String trustLevel,
		String name)
	{
		JsonNode projects = configuration.path("projects");
		requireThat(projects.propertyNames(), name).containsExactly(List.of(workingDirectory));
		requireThat(projects.path(workingDirectory).path("trust_level").asString(), name + ".trust_level").
			isEqualTo(trustLevel);
	}

	/**
	 * Returns the content of every file of a folder, except those below its {@code sessions} directory, which the
	 * session's Codex writes, and a marker for every directory and link. A file's content maps each of its bytes to one
	 * character, so that a file that holds no text is compared too.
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
				if (relative.startsWith("sessions") && !relative.equals(Path.of("sessions")))
					continue;
				String name = relative.toString();
				if (Files.isSymbolicLink(path))
					entries.put(name, "<link " + Files.readSymbolicLink(path) + ">");
				else if (Files.isDirectory(path, LinkOption.NOFOLLOW_LINKS))
					entries.put(name, "<directory>");
				else
					entries.put(name, Files.readString(path, ISO_8859_1) + "|" + Files.getLastModifiedTime(path));
			}
		}
		return entries;
	}

	/**
	 * What the start and the resume of one session gave the app-server and its Codex.
	 *
	 * @param workingDirectory the directory that the app-server received as the thread's {@code cwd}, the same at both
	 * @param started          the configuration that the start wrote
	 * @param resumed          the configuration that the resume wrote
	 */
	private record Configurations(String workingDirectory, JsonNode started, JsonNode resumed)
	{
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
		 * The content of the key file's name in the harness home.
		 */
		static final String KEY_FILE_CONTENT = "the user's own file";
		private final TestJvmScope jvm = new TestJvmScope();
		private final TemporaryDirectories cleanup = new TemporaryDirectories();
		private final Path root;
		private Path home;
		private final Path project;
		private Path results;
		private final Path pathLog;
		/**
		 * The file to which the stand-in for the {@code codex} program adds a line each time it runs.
		 */
		private final Path runLog;
		/**
		 * The file to which the stand-in for the app-server writes the request that starts or continues its thread,
		 * replacing the request that an earlier run received.
		 */
		private final Path threadRequestLog;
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
		 * A directory of programs that the caller's command search path names first, or {@code null} for none.
		 */
		private Path programs;
		/**
		 * {@code true} if Codex confines the commands of the sessions that start, which then run in a Codex home of
		 * their own instead of the harness home.
		 */
		private boolean sandboxed;
		/**
		 * {@code true} to run the sandboxed sessions that start in the harness home instead.
		 */
		private boolean sandboxedInHarnessHome;
		/**
		 * {@code true} to run the sessions without a sandbox that start in a Codex home of their own instead of the
		 * harness home.
		 */
		private boolean unsandboxedInOwnHome;
		/**
		 * What the commands of the sessions above the sessions that start may write.
		 */
		private List<ParentWrites> parentWrites = List.of();
		/**
		 * The file to which the stand-in for the {@code codex} program adds, each time it runs, the path by which it
		 * started.
		 */
		private final Path programLog;
		/**
		 * The folders of system programs on the caller's command search path, or {@code null} for the test process's
		 * whole search path.
		 */
		private String systemPath;
		/**
		 * The row that the stand-in for the {@code codex} program lists for the feature that limits a session's network.
		 */
		private String networkProxyRow = "network_proxy stable true";
		/**
		 * The slot of the nested sessions that start, or {@code null} to give each a new one.
		 */
		private String slot;
		/**
		 * How many sessions each session that starts may request.
		 */
		private int sessionRequests;
		/**
		 * The session that the next start continues, or {@code null} to start a new one.
		 */
		private String resumedSession;
		/**
		 * The platform that the runner of the sessions that start is told that it runs on. A launch that the runner does
		 * not refuse needs this machine's platform.
		 */
		private Platform platform = Platform.current();
		/**
		 * The settings by which the asking session selects how Codex implements the sandbox of the sessions that start,
		 * by name, such as {@code windows.sandbox}.
		 */
		private Map<String, String> sandboxSelection = Map.of();
		/**
		 * The manager of the nested session that started last.
		 */
		private NestedSessionManager manager;
		private final Path homeLog;
		/**
		 * The file to which the stand-in for the {@code codex} program writes the arguments of a run that is neither a
		 * version nor a feature query, one to a line, replacing those of an earlier run.
		 */
		private final Path arguments;
		/**
		 * The file to which the stand-in for the app-server lists the files that it sees in the session's folder.
		 */
		private final Path sessionFilesLog;
		/**
		 * The copy of the {@code config.toml} that the stand-in for the {@code codex} program found in its Codex home,
		 * which the runner removes with the session's home folder once a retained session completes.
		 */
		private final Path configurationCopy;
		private CodexSessionLogin login;
		/**
		 * The source home whose login the sessions that start receive, or {@code null} for the harness home's.
		 */
		private Path sourceHome;
		/**
		 * The login service that serves a source home's token command, or {@code null} for none.
		 */
		private CodexLoginService loginService;
		/**
		 * The home folder of the runner's environment.
		 */
		private Path runnerHome;
		/**
		 * Further variables of the runner's environment, such as those that name the runner's own configuration folders.
		 */
		private Map<String, String> runnerVariables = Map.of();
		/**
		 * {@code true} to give the sessions that start the login of the runner's own home folder and configuration
		 * folders, as a launch whose caller names no home does.
		 */
		private boolean usesRunnerLogin;
		/**
		 * The files and folders that the command line of the sessions that start denies reading.
		 */
		private List<Path> deniedReads = List.of();
		/**
		 * The files and folders that the command line of the session that started or was refused last denied reading:
		 * {@link #deniedReads} and the files that its authentication names.
		 */
		private List<Path> commandLineDenials = List.of();
		/**
		 * The files and folders that the sandbox of the session that asks for the sessions that start denies reading.
		 */
		private List<Path> policyDenials = List.of();
		/**
		 * The files and folders that the same sandbox allows below a folder that it denies.
		 */
		private List<Path> policyReallowances = List.of();
		/**
		 * The folders to which the sandbox of the session that asks for the sessions that start is confined, or none.
		 */
		private List<Path> confiningFolders = List.of();
		/**
		 * The policy that the runner of the session that started last reported, which bounds the sessions that the
		 * session requests, or {@code null} before a start.
		 */
		private ChildPolicy reportedPolicy;
		/**
		 * The policy that bounds the sessions that start, in place of the one that the fields about the sandbox of the
		 * asking session describe, such as the one that a nested session's runner reported, or {@code null}.
		 */
		private ChildPolicy requesterPolicy;
		/**
		 * The read-only evidence of the sessions that start.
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
		 * The extra permissions of the sessions that start.
		 */
		private ExtraPermissions extraPermissions = ExtraPermissions.NONE;

		/**
		 * Creates the fixture.
		 *
		 * @throws IOException if a folder cannot be created
		 */
		Launch() throws IOException
		{
			if (!Platform.current().isLinux())
				throw new SkipException("The stand-in for the app-server is a shell script");
			root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "cat-codex-launch-home-")).
				toRealPath();
			home = Files.createDirectories(root.resolve("harness-home"));
			project = Files.createDirectories(root.resolve("project"));
			Files.writeString(project.resolve("README.md"), "project");
			results = root.resolve("results");
			pathLog = root.resolve("search-path");
			runLog = root.resolve("codex-runs");
			threadRequestLog = root.resolve("thread-request");
			programLog = root.resolve("codex-programs");
			homeLog = root.resolve("codex-home");
			arguments = root.resolve("codex-arguments");
			sessionFilesLog = root.resolve("session-files");
			configurationCopy = root.resolve("session-config.toml");
			runnerHome = root.resolve("runner-home");
			Files.writeString(home.resolve("config.toml"), "model = \"mine\"\n");
			CodexSourceHomes.apiKeyLogin(home);
			Files.writeString(CodexAuthentication.keyFile(home), KEY_FILE_CONTENT);
			Files.writeString(home.resolve("marker"), "kept");
			Files.writeString(Files.createDirectories(home.resolve("plugins/cache")).resolve("hook.sh"), "echo hook");
			Files.createDirectories(home.resolve("rules"));
			Files.createDirectories(home.resolve("sessions"));
		}

		/**
		 * Writes a stand-in for the {@code codex} program that records each of its runs, lists the feature that limits a
		 * session's network, prints a version, and otherwise records its arguments, one to a line, and its Codex home,
		 * answers the app-server handshake, keeping the request that starts or continues the thread, writes a rollout
		 * there as Codex does, and runs until its input closes.
		 *
		 * @param answers {@code true} if the stand-in answers the handshake, {@code false} if it ends at once
		 * @return the program's path
		 * @throws IOException if the file cannot be written
		 */
		String fakeCodex(boolean answers) throws IOException
		{
			StringBuilder script = new StringBuilder(768).append("#!/bin/sh\n").
				append("echo \"$*\" >> '").append(runLog).append("'\n").
				append("echo \"$0\" >> '").append(programLog).append("'\n").
				append("case \"$*\" in *'features list'*) echo '").append(networkProxyRow).append("'; exit;; esac\n").
				append("case \"$*\" in *'--version') echo 'codex-cli 0.1.0'; exit;; esac\n").
				append("echo \"$CODEX_HOME\" > '").append(homeLog).append("'\n").
				append("echo \"$PATH\" > '").append(pathLog).append("'\n").
				append("printf '%s\\n' \"$@\" > '").append(arguments).append("'\n");
			if (answers)
			{
				script.append("find \"$CODEX_HOME/../..\" -type f > '").append(sessionFilesLog).
					append("' 2>/dev/null\n").
					append("if [ -f \"$CODEX_HOME/config.toml\" ]; then cp \"$CODEX_HOME/config.toml\" '").
					append(configurationCopy).append("'; fi\n").
					append("read line\n").
					append("echo '{\"id\":1,\"result\":{}}'\n").
					append("read line\n").
					append("read -r request\n").
					append("printf '%s\\n' \"$request\" > '").append(threadRequestLog).append("'\n").
					append("echo '{\"id\":2,\"result\":{\"thread\":{\"id\":\"").append(THREAD).append("\"}}}'\n").
					append("mkdir -p \"$CODEX_HOME/sessions\"\n").
					append("echo '{}' > \"$CODEX_HOME/sessions/rollout.jsonl\"\n").
					append("cat > /dev/null\n");
			}
			Path program = Files.writeString(root.resolve("codex-fixture.sh"), script);
			Files.setPosixFilePermissions(program, PosixFilePermissions.fromString("rwxr-xr-x"));
			return program.toString();
		}

		/**
		 * Installs the stand-in for the {@code codex} program as the {@code codex} of a folder, and gives the sessions
		 * that start a command search path that names {@link #programs} first and holds no other {@code codex}, so that a
		 * launch that names {@code codex} cannot start an installed Codex.
		 *
		 * @param folder the folder that receives the program
		 * @return the program's path
		 * @throws IOException if a file cannot be written
		 */
		Path installNamedCodex(Path folder) throws IOException
		{
			programs = Files.createDirectories(root.resolve("programs"));
			systemPath = "/usr/bin:/bin";
			return Files.move(Path.of(fakeCodex(true)), Files.createDirectories(folder).resolve("codex"));
		}

		/**
		 * Starts a session in the harness home.
		 *
		 * @param executable the Codex program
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
		 * @param executable the Codex program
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
			CodexAuthentication authentication;
			if (sourceHome == null && !usesRunnerLogin)
				authentication = CodexAuthentication.ofHarnessHome(home, environment);
			else
			{
				authentication = CodexAuthentication.read(
					new AuthenticationOptions(Optional.ofNullable(sourceHome), false), environment, Platform.current());
			}
			List<String> commandLine = new ArrayList<>(List.of("serve", "--artifact", root.resolve("artifact").toString(),
				"--results", results.toString(), "--model", "gpt-6-luna", "--effort", "low"));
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
			// The command line also denies every launch's session the files that its authentication names
			HarnessRunnerOptions options = authentication.withDeniedReads(CodexRunnerCli.options(
				commandLine.toArray(String[]::new), HarnessTemporaryRoot.withoutSession("no session")));
			if (!runnerLoginFiles.isEmpty())
				options = options.withDeniedReads(runnerLoginFiles);
			commandLineDenials = options.deniedReads();
			login = authentication.open(environment);
			ChildPolicy bound = new ChildPolicy(List.of(root), List.of(), policyDenials, policyReallowances,
				login.modelHosts(), false).withParentWrites(parentWrites).withSandboxSelection(sandboxSelection);
			if (!confiningFolders.isEmpty())
				bound = bound.confinedTo(confiningFolders);
			boolean usesHarnessHome = sandboxedInHarnessHome;
			if (!sandboxed)
			{
				bound = bound.unsandboxed();
				usesHarnessHome = !unsandboxedInOwnHome;
			}
			Path harnessHome = null;
			if (usesHarnessHome)
				harnessHome = home;
			if (requesterPolicy != null)
				bound = requesterPolicy;
			return new CodexRunner(Yielding.waiting(), artifact -> artifact, platform,
				new PrintWriter(Writer.nullWriter())).start(root.resolve("artifact"), project,
				workspace, List.of(), manager, executable, environment, "gpt-6-luna", "low", false, null, readOnlyEvidence,
				options.deniedReads(), 0, false, sessionRequests, bound, policy -> reportedPolicy = policy,
				extraPermissions, resumedSession, login, false, harnessHome, stubDirectory, null, options.catDenials());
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
				"gpt-6-luna", "--effort", "low"));
			launch.addAll(further);
			if (byServer)
			{
				// The server keeps the files that the options name while the requested session is open
				served = RequestingServedSession.request("codex", folder, writable, requesterReadDenials, launch);
				return served.arguments();
			}
			try (RequestingNestedSession requester = RequestingNestedSession.sandboxed(folder, jvm.fileLocks(), 1,
				requesterReadDenials, requesterOptions, requesterLoginFiles))
			{
				// The requested session reads the CAT that the requester runs
				Files.createDirectories(requester.plugin());
				SessionRequestForwarder.serve("The test", "codex", Files.createDirectories(root.resolve("own")), launch,
					new StringReader("{\"type\":\"complete\"}\n"), new StringWriter(), requester.requests(), Thread::yield);
				return requester.launches().getFirst();
			}
		}

		/**
		 * Runs the launch of a requested session through {@link CodexRunnerCli#serve} with the stand-in for the
		 * {@code codex} program, in a results folder of the fixture's own, with input that completes the session without a
		 * turn.
		 *
		 * @param requested  the options that the broker gave the runner
		 * @param sourceHome the home folder whose Codex authentication the session takes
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
			options.addFirst("serve");
			// The requester's stand-in runner left a transcript at the output path, where a runner refuses to find one
			int output = options.indexOf("--output");
			if (output >= 0)
				Files.deleteIfExists(Path.of(options.get(output + 1)));
			options.addAll(List.of("--artifact", root.resolve("artifact").toString(), "--results", results.toString(),
				AuthenticationOptions.HOME_OPTION, sourceHome.toString()));
			List<String> arguments = PolicyBoundFile.boundArguments(jvm.json(), options, root.resolve("request-bound"),
				new ChildPolicy(List.of(root), List.of(), List.of(), List.of(), Set.of("gateway.example"), false));
			Path checkedProgram = Path.of(fakeCodex(true));
			HarnessCapacity capacity = HarnessCapacity.of(jvm.fileLocks(), root.resolve("locks"), 1, () ->
			{
				throw new AssertionError("The only session waits for no capacity");
			}, Clock.systemUTC());

			CodexRunnerCli.serve(jvm, artifact -> artifact,
				CheckedProgramFile.runnerArguments(arguments, Files.createTempDirectory(root, "checked-program-"),
					checkedProgram).toArray(String[]::new),
				new StringReader("{\"type\":\"complete\"}\n"), new StringWriter(), new PrintWriter(Writer.nullWriter()),
				environment(), _ -> capacity);

			try (Stream<Path> sessions = Files.list(results.resolve("codex")))
			{
				return sessions.filter(Files::isDirectory).findFirst().orElseThrow();
			}
		}

		/**
		 * Returns a new source home of the fixture whose Codex provider signs in with a token that its configuration holds,
		 * and names the model host that the bound of {@link #serveRequested} allows.
		 *
		 * @return the home folder
		 * @throws IOException if a file cannot be written
		 */
		Path gatewayHome() throws IOException
		{
			Path sourceHome = CodexSourceHomes.create(root, "helper-home");
			Path configuration = CodexSourceHomes.configuration(sourceHome.resolve(".codex"), """
				model_provider = "gateway"
				[model_providers.gateway]
				base_url = "https://gateway.example/v1"
				experimental_bearer_token = "test-token"
				""");
			CodexSourceHomes.ownerOnly(configuration);
			return sourceHome;
		}

		/**
		 * Returns the working directory that the stand-in for the app-server received in its last request to start or
		 * continue a thread.
		 *
		 * @param method the method that the request must name
		 * @return the request's {@code cwd}
		 * @throws IOException if no stand-in received such a request
		 */
		String requestedDirectory(String method) throws IOException
		{
			return requestedParameters(method).path("cwd").asString();
		}

		/**
		 * Returns the parameters that the stand-in for the app-server received in its last request to start or continue a
		 * thread.
		 *
		 * @param method the method that the request must name
		 * @return the request's {@code params}
		 * @throws IOException if no stand-in received such a request
		 */
		JsonNode requestedParameters(String method) throws IOException
		{
			JsonNode request = jvm.json().readTree(Files.readString(threadRequestLog));
			requireThat(request.path("method").asString(), "method").isEqualTo(method);
			return request.path("params");
		}

		/**
		 * Returns the {@code projects} setting that the stand-in for the {@code codex} program received on its command line
		 * in its last run that recorded its arguments. The test fails unless that run received exactly one such setting.
		 *
		 * @return a configuration that holds the setting alone
		 * @throws IOException if the recorded arguments cannot be read, such as when no run recorded any
		 */
		JsonNode readCommandLineProjects() throws IOException
		{
			return readCommandLineSetting("projects");
		}

		/**
		 * Returns the setting of a table that the stand-in for the {@code codex} program received on its command line in
		 * its last run that recorded its arguments. The test fails unless that run received exactly one such setting.
		 *
		 * @param table the name of the table
		 * @return a configuration that holds the setting alone
		 * @throws IOException if the recorded arguments cannot be read, such as when no run recorded any
		 */
		JsonNode readCommandLineSetting(String table) throws IOException
		{
			List<String> settings = commandLineSettings(table);
			requireThat(settings, "settings").size().isEqualTo(1);
			return TomlMapper.builder().build().readTree(settings.getFirst());
		}

		/**
		 * Returns the settings of a table that the stand-in for the {@code codex} program received on its command line in
		 * its last run that recorded its arguments.
		 *
		 * @param table the name of the table
		 * @return the values of the {@code -c} options that set the table
		 * @throws IOException if the recorded arguments cannot be read, such as when no run recorded any
		 */
		List<String> commandLineSettings(String table) throws IOException
		{
			List<String> options = Files.readAllLines(arguments);
			List<String> settings = new ArrayList<>();
			for (int index = 1; index < options.size(); ++index)
			{
				String option = options.get(index);
				boolean setsTable = options.get(index - 1).equals("-c") && option.startsWith(table);
				if (setsTable)
					settings.add(option);
			}
			return settings;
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

		/**
		 * Returns the runner's environment.
		 *
		 * @return the environment, which finds the programs on the {@code PATH} and has a home folder of its own
		 * @throws IOException if the home folder cannot be created
		 */
		private Map<String, String> environment() throws IOException
		{
			Map<String, String> environment = new HashMap<>();
			String path = systemPath;
			if (path == null)
				path = System.getenv("PATH");
			if (programs != null)
				path = programs + ":" + path;
			environment.put("PATH", path);
			environment.put(Platform.current().homeVariable(), Files.createDirectories(runnerHome).toString());
			environment.putAll(runnerVariables);
			if (loginService != null)
				environment.putAll(loginService.runnerVariables(List.of(ParentPolicy.UNSANDBOXED)));
			return environment;
		}

		/**
		 * Runs a launch through the command line, as CAT's own starter starts it, with the harness home and the options
		 * given, and returns its exit status.
		 *
		 * @param options the options beyond the project, the results folder, the profile and the bound
		 * @param errors  receives why the launch was refused
		 * @return the exit status
		 * @throws IOException if the launch fails without being refused
		 */
		int run(List<String> options, StringWriter errors) throws IOException
		{
			boolean resumes = options.contains("--resume-slot");
			List<String> arguments = new ArrayList<>(List.of("serve"));
			if (!resumes)
				arguments.addAll(List.of("--project", project.toString()));
			arguments.addAll(List.of("--results", results.toString(), "--model", "gpt-6-luna", "--effort", "low"));
			arguments.addAll(boundOptions());
			arguments.addAll(options);
			PrintWriter writer = new PrintWriter(errors, true);
			Map<String, String> environment = environment();
			return HarnessRunnerOptions.refusingInvalidArguments(() -> CodexRunnerCli.launch(
				arguments.toArray(String[]::new), environment, Yielding.waiting(), new StringReader(""),
				new ByteArrayOutputStream(), writer, () -> root.resolve("plugin"), List::of, _ ->
				{
					throw new AssertionError("No session's tool scope is opened");
				}), writer);
		}

		/**
		 * Writes the limits of a launch, which let a session's commands write the fixture's directory, and which confine
		 * the commands and let them reach OpenAI's API if {@link #sandboxed} is set, and ChatGPT's host too if
		 * {@link #sandboxedInHarnessHome} is also set.
		 *
		 * @return the options that name the limits' file and its digest
		 * @throws IOException if the file cannot be written
		 */
		private List<String> boundOptions() throws IOException
		{
			String hosts = "";
			if (sandboxed)
			{
				hosts = "\"api.openai.com\"";
				// The runner cannot tell which kind of login a harness home holds, so it requires both model hosts
				if (sandboxedInHarnessHome)
					hosts += ", \"chatgpt.com\"";
			}
			Path bound = Files.writeString(root.resolve("bound.json"), """
				{"format_version": 5, "sandboxed": %s, "write_roots": ["%s"], "write_denials": [],
				 "read_denials": [], "parent_read_denials": [], "read_reallowances": [],
				 "parent_read_reallowances": [], "hosts": [%s], "allow_local_binding": false, "sandbox_selection": {},
				 "confining_session_folders": [], "parent_writes": []}
				""".formatted(sandboxed, root, hosts));
			return List.of(PolicyBoundFile.OPTION, bound.toString(), RunnerInputFile.digestOption(PolicyBoundFile.OPTION),
				Sha256.of(Files.readAllBytes(bound)).hex());
		}

		/**
		 * Serves a launch through {@link CodexRunnerCli#serve} with input that asks for no turn. The launch passes a
		 * checked Codex program, as a request server does, and takes its login from the Codex folder of the runner's home.
		 * It names the project, unless the options resume a session, whose start fixed the project.
		 *
		 * @param checkedProgram the Codex program that the launch passes
		 * @param completes      {@code true} if the input holds a complete message, so that the session starts and then
		 *                       ends, or {@code false} if the input ends without one, as when the requester goes away,
		 *                       which fails the launch and leaves a session in a slot resumable
		 * @param options        the options beyond the artifact, the project, the results folder, the model, the effort
		 *                       and the bound
		 * @throws IOException if a file cannot be written or the launch fails
		 */
		void serve(Path checkedProgram, boolean completes, List<String> options) throws IOException
		{
			String records = "";
			if (completes)
				records = "{\"type\":\"complete\"}\n";

			List<String> arguments = new ArrayList<>(List.of("serve", "--artifact", root.resolve("artifact").toString(),
				"--results", results.toString(), "--model", "gpt-6-luna", "--effort", "low"));
			if (!options.contains("--resume-slot"))
				arguments.addAll(List.of("--project", project.toString()));
			arguments.addAll(boundOptions());
			arguments.addAll(options);
			Map<String, String> environment = environment();
			CodexSourceHomes.apiKeyLogin(root.resolve("runner-home/.codex"));
			HarnessCapacity capacity = HarnessCapacity.of(jvm.fileLocks(), root.resolve("locks"), 1, () ->
			{
				throw new AssertionError("The only session waits for no capacity");
			}, Clock.systemUTC());

			CodexRunnerCli.serve(jvm, artifact -> artifact,
				CheckedProgramFile.runnerArguments(arguments, Files.createTempDirectory(root, "checked-program-"),
					checkedProgram).toArray(String[]::new),
				new StringReader(records), new StringWriter(), new PrintWriter(Writer.nullWriter()),
				environment, _ -> capacity);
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
		 * Continues the nested session in {@link #slot} through {@link CodexRunnerCli#serve}, with input that completes
		 * the bridge without a turn, under a bound that leaves the session's own commands unconfined.
		 *
		 * @param boundFolder    the name of a new folder of the fixture that receives the bound's file
		 * @param checkedProgram the Codex program that the launch passes
		 * @param parentWrites   what the commands of the sandboxed sessions above the launch may write
		 * @param permit         the generation of the startup permit that {@link #issuePermit(JsonNode)} issued
		 * @throws IOException if a file cannot be written or the launch fails
		 */
		void resume(String boundFolder, Path checkedProgram, List<ParentWrites> parentWrites, String permit)
			throws IOException
		{
			ChildPolicy bound = new ChildPolicy(List.of(root), List.of(), List.of(), List.of(), Set.of("api.openai.com"),
				false).unsandboxed().withParentWrites(parentWrites);
			HarnessCapacity capacity = HarnessCapacity.of(jvm.fileLocks(), root.resolve("locks"), 1, () ->
			{
				throw new AssertionError("The only session waits for no capacity");
			}, Clock.systemUTC());
			List<String> arguments = PolicyBoundFile.boundArguments(jvm.json(), List.of("serve", "--artifact",
				root.resolve("artifact").toString(), "--results", results.toString(), "--model", "gpt-6-luna", "--effort",
				"low", "--slot-id", slot, "--resume-slot", THREAD, "--startup-permit", permit), root.resolve(boundFolder),
				bound);

			CodexRunnerCli.serve(jvm, artifact -> artifact,
				CheckedProgramFile.runnerArguments(arguments, root.resolve(boundFolder + "/checked-program-file"),
					checkedProgram).toArray(String[]::new),
				new StringReader("{\"type\":\"complete\"}\n"), new StringWriter(), new PrintWriter(Writer.nullWriter()),
				environment(), _ -> capacity);
		}

		@Override
		public void close() throws IOException
		{
			if (served != null)
				served.close();
			if (login != null)
				login.close();
			cleanup.close();
			jvm.close();
		}
	}
}
