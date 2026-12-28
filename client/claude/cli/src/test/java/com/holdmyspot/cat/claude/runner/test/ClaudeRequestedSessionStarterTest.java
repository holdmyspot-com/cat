package com.holdmyspot.cat.claude.runner.test;

import static com.holdmyspot.cat.claude.ClaudePluginInfo.HARNESS_ID;
import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.claude.runner.ClaudeAuthentication;
import com.holdmyspot.cat.claude.runner.ClaudeRequestServerCli;
import com.holdmyspot.cat.claude.runner.ClaudeRunner;
import com.holdmyspot.cat.claude.runner.ClaudeRunnerCli;
import com.holdmyspot.cat.common.ExecutableFiles;
import com.holdmyspot.cat.common.Platform;
import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.fakes.test.FakeProcessLauncher;
import com.holdmyspot.cat.common.fakes.test.ManualClock;
import com.holdmyspot.cat.common.fakes.test.TestJvmScope;
import com.holdmyspot.cat.common.runner.AuthenticationOptions;
import com.holdmyspot.cat.common.runner.HarnessDependencyCaches;
import com.holdmyspot.cat.common.runner.HarnessRunnerScope;
import com.holdmyspot.cat.common.runner.RequestedSessionStarter;
import com.holdmyspot.cat.common.runner.contract.test.RequestedSessionStarterContract;
import com.holdmyspot.cat.common.runner.fakes.test.TestHarnessRunnerScope;
import com.holdmyspot.cat.common.runner.login.CodexLoginService;
import com.holdmyspot.cat.common.runner.policy.ChildPolicy;
import com.holdmyspot.cat.common.secrets.ExecutableFilesSecrets;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.testng.annotations.Test;
import tools.jackson.databind.json.JsonMapper;

/**
 * Runs the {@link RequestedSessionStarter} contract against the starter of the Claude Code request server, which
 * starts the {@code claude-runner} launcher of its plugin for a Claude session. A stand-in for the operating system
 * records the runner process that the starter starts, and no runner starts.
 */
public final class ClaudeRequestedSessionStarterTest extends RequestedSessionStarterContract
{
	/**
	 * Creates the test.
	 */
	public ClaudeRequestedSessionStarterTest()
	{
	}

	@Override
	protected String harness()
	{
		return HARNESS_ID;
	}

	@Override
	protected Starts starts() throws IOException
	{
		return new LauncherStarts(Map.of());
	}

	/**
	 * Verifies that the runner of a requested session receives the caller's Claude authentication variable, so that
	 * the requested session authenticates as its requester does, and not the marker that would make it take itself
	 * for the session that requested it.
	 *
	 * @throws IOException if the starter fails
	 */
	@Test
	public void requestedRunnerReceivesLoginVariable() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories();
			TestJvmScope jvm = new TestJvmScope();
			LauncherStarts starts = new LauncherStarts(Map.of("CLAUDE_CODE_OAUTH_TOKEN", "fake-token",
				"CLAUDECODE", "1")))
		{
			Path directory = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "requested-runner-"));

			try (Process runner = starts.starter().start(HARNESS_ID, List.of("--model", "model-a"), directory))
			{
				List<Map<String, String>> environments = starts.environments();
				requireThat(environments.size(), "started").isEqualTo(1);
				requireThat(environments.getFirst().get("CLAUDE_CODE_OAUTH_TOKEN"), "token").isEqualTo("fake-token");
				requireThat(environments.getFirst().keySet(), "variables").doesNotContain("CLAUDECODE");
				runner.destroy();
			}
		}
	}

	/**
	 * Verifies that a requested session, and a session that a requested session requests in turn, take their credential
	 * from the source home of the user whose session runs the request server: the runner of each receives the user's
	 * home folder, never a nested session's own, so a launch that names no source home reads CAT's credential file
	 * there, writes its token into the session's key file, gives the session no {@code CLAUDE_SECURESTORAGE_CONFIG_DIR},
	 * and states no class of login in a variable, whatever the runner's own values of the other variables say.
	 *
	 * @throws IOException if the starter or an environment fails
	 */
	@Test
	public void requestedSessionsUseUserSourceHome() throws IOException
	{
		// Requirement: R-I118
		try (TemporaryDirectories cleanup = new TemporaryDirectories();
			TestJvmScope jvm = new TestJvmScope();
			HarnessRunnerScope runner = new TestHarnessRunnerScope())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "requested-login-")).
				toRealPath();
			Path userHome = Files.createDirectory(root.resolve("user"));
			Path userConfiguration = Files.createDirectory(root.resolve("claude-config"));
			SourceHomes.ownerOnly(Files.writeString(userConfiguration.resolve(".credentials.json"), "{}"));
			SourceHomes.catCredential(userHome, SourceHomes.SETUP_TOKEN);
			Path sessionHome = Files.createDirectory(root.resolve("session-home"));
			Path claudeFolder = Files.createDirectory(sessionHome.resolve(".claude"));
			Path directory = Files.createDirectory(root.resolve("requested"));
			Path nestedDirectory = Files.createDirectory(root.resolve("nested"));
			Map<String, String> userEnvironment = new HashMap<>(Map.of("PATH", "", Platform.current().homeVariable(),
				userHome.toString(), "CLAUDE_CONFIG_DIR", userConfiguration.toString(), "CLAUDECODE", "1",
				"CLAUDE_SECURESTORAGE_CONFIG_DIR", root.resolve("other-store").toString()));
			try (LauncherStarts starts = new LauncherStarts(userEnvironment);
				Process requested = starts.starter().start(HARNESS_ID, List.of("--model", "model-a"), directory))
			{
				Map<String, String> requestedRunner = starts.environments().getFirst();
				requested.destroy();
				// A requested session's runner starts the runners of the sessions that its session requests with its own
				// environment, without the harness markers, as the request server's starter starts them
				try (LauncherStarts nestedStarts = new LauncherStarts(requestedRunner);
					Process nested = nestedStarts.starter().start(HARNESS_ID, List.of("--model", "model-a"),
						nestedDirectory))
				{
					Map<String, String> nestedRunner = nestedStarts.environments().getFirst();
					nested.destroy();
					for (Map<String, String> environment : List.of(requestedRunner, nestedRunner))
					{
						ClaudeAuthentication authentication = ClaudeAuthentication.read(JsonMapper.builder().build(),
							AuthenticationOptions.DEFAULT, environment, Platform.current(), SourceHomes.PLUGIN);
						Map<String, String> session = ClaudeRunner.processEnvironment(runner, environment,
							HarnessDependencyCaches.NONE, root.resolve("missing-settings.json"), sessionHome, null,
							authentication);
						authentication.writeKeyFile(claudeFolder);
						requireThat(session.keySet(), "variables").doesNotContain("CLAUDE_SECURESTORAGE_CONFIG_DIR");
						requireThat(session.keySet().stream().filter(name -> name.endsWith("_LOGIN")).toList(),
							"loginVariables").isEmpty();
						requireThat(Files.readString(ClaudeAuthentication.keyFile(claudeFolder)), "keyFile").
							isEqualTo(SourceHomes.SETUP_TOKEN);
					}
				}
			}
		}
	}

	/**
	 * Verifies that the runner that a session's {@code claude-runner} starts for the session's request receives the
	 * folder of the Codex login service's socket that the session's runner received from the request server, so that it
	 * denies that folder to its own session too.
	 *
	 * @throws IOException if a starter fails
	 */
	@Test
	public void laterRunnerReceivesLoginFolder() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories();
			TestJvmScope jvm = new TestJvmScope();
			LauncherStarts starts = new LauncherStarts(Map.of(CodexLoginService.FOLDER_VARIABLE, "/run/login-1",
				"CLAUDECODE", "1")))
		{
			Path directory = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "requested-folder-"));
			Path nestedDirectory = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "nested-folder-"));

			try (Process runner = starts.starter().start(HARNESS_ID, List.of("--model", "model-a"), directory))
			{
				runner.destroy();
			}
			RequestedSessionStarter sessionStarter = starts.sessionStarter(starts.environments().getFirst(), directory);
			try (Process later = sessionStarter.start(HARNESS_ID, List.of("--model", "model-a"), nestedDirectory))
			{
				later.destroy();
			}

			List<Map<String, String>> environments = starts.environments();
			requireThat(environments.size(), "started").isEqualTo(2);
			requireThat(environments.getLast().get(CodexLoginService.FOLDER_VARIABLE), "folder").
				isEqualTo("/run/login-1");
		}
	}

	/**
	 * The request server's starter over a stand-in for the operating system's process start.
	 */
	private static final class LauncherStarts implements Starts
	{
		private final FakeProcessLauncher processes = new FakeProcessLauncher(RUNNER_STDERR);
		private final TestJvmScope build = new TestJvmScope();
		private final TestJvmScope jvm;
		private final Path artifact;
		private final RequestedSessionStarter starter;
		private final Path launcher;

		/**
		 * Creates a starter that has started nothing.
		 *
		 * @param environment the environment that the request server holds
		 * @throws IOException if the scope's temporary folder cannot be created
		 */
		LauncherStarts(Map<String, String> environment) throws IOException
		{
			ExecutableFiles executables = ExecutableFilesSecrets.getExecutableFilesAccess().create(() ->
			{
			}, new ManualClock(Instant.EPOCH), processes);
			this.jvm = new TestJvmScope(build.temporaryDirectory(), executables);
			this.artifact = Path.of("/plugins/cat/1.0").toAbsolutePath();
			this.starter = ClaudeRequestServerCli.starter(jvm, artifact, environment, Map.of());
			this.launcher = artifact.resolve("bin/claude-runner");
		}

		@Override
		public RequestedSessionStarter starter()
		{
			return starter;
		}

		/**
		 * Returns the starter with which the {@code claude-runner} of a session starts the runners of the sessions that
		 * its session requests, over the same stand-in as {@link #starter()}.
		 *
		 * @param environment the environment that the session's runner holds
		 * @param project     the session's project, which its sandbox lets it write
		 * @return the starter
		 */
		RequestedSessionStarter sessionStarter(Map<String, String> environment, Path project)
		{
			ChildPolicy policy = new ChildPolicy(List.of(project), List.of(), List.of(), List.of(), Set.of(), false);
			return ClaudeRunnerCli.requestedStarter(jvm, artifact, environment, null, () -> policy);
		}

		@Override
		public List<StartedRunner> started()
		{
			return processes.started().stream().map(builder ->
			{
				List<String> command = builder.command();
				String harness = "the program " + command.getFirst();
				if (command.getFirst().equals(launcher.toString()))
					harness = HARNESS_ID;
				return new StartedRunner(harness, List.copyOf(command.subList(1, command.size())),
					builder.directory().toPath());
			}).toList();
		}

		/**
		 * Returns the environment of each runner that the starter has started.
		 *
		 * @return the environments, in start order
		 */
		List<Map<String, String>> environments()
		{
			return processes.started().stream().map(builder -> Map.copyOf(builder.environment())).toList();
		}

		@Override
		public void close()
		{
			jvm.close();
			build.close();
		}
	}
}
