package com.holdmyspot.cat.codex.runner.test;

import com.holdmyspot.cat.codex.layout.CodexSystemFolder;
import com.holdmyspot.cat.codex.optimizer.CodexHookProcess;
import com.holdmyspot.cat.codex.runner.CodexHookConfinement;
import com.holdmyspot.cat.codex.runner.CodexStartupHookComparison;
import com.holdmyspot.cat.common.ExecutableFiles;
import com.holdmyspot.cat.common.Platform;
import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.fakes.test.ManualClock;
import com.holdmyspot.cat.common.fakes.test.TestJvmScope;
import com.holdmyspot.cat.common.runner.AbstractHarnessRunnerScope;
import com.holdmyspot.cat.common.runner.HeartbeatTicker;
import com.holdmyspot.cat.common.runner.TrialPluginInput;
import com.holdmyspot.cat.common.runner.policy.HostAccess;
import com.holdmyspot.cat.common.runner.policy.ParentPolicy;
import com.holdmyspot.cat.common.secrets.ExecutableFilesSecrets;
import com.holdmyspot.cat.common.test.ExitedProcess;
import com.holdmyspot.cat.common.test.NpmInstalls;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.testng.SkipException;
import org.testng.annotations.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static org.testng.Assert.expectThrows;

/**
 * Verifies the filesystem view used by native startup-hook comparison processes.
 */
public final class CodexStartupHookComparisonTest
{
	/**
	 * Requires the owner-denied directory and file masks after the trial-home mount in both plugin setup and
	 * native hook inspection.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void masksOwnerDenialsInNativeProcesses() throws IOException
	{
		try (Fixture fixture = new Fixture(true))
		{
			Path deniedDirectory = Files.createDirectory(fixture.home.resolve("private"));
			Path deniedFile = Files.writeString(fixture.root.resolve("denied.txt"), "dummy\n");
			Path alias = Files.createSymbolicLink(fixture.root.resolve("alias"), deniedFile);
			Path allowed = Files.writeString(fixture.root.resolve("allowed.txt"), "dummy\n");
			IOException stopped = expectThrows(IOException.class, () -> fixture.resolve(
				List.of(deniedDirectory, alias, allowed), List.of(allowed)));

			requireThat(stopped.getMessage(), "message").isEqualTo("Reached the app-server launch");
			requireThat(fixture.commands.size(), "launches").isEqualTo(3);
			for (List<String> command : fixture.commands)
			{
				int writable = Collections.indexOfSubList(command,
					List.of("--bind", fixture.home.toString(), fixture.home.toString()));
				int denied = Collections.indexOfSubList(command,
					List.of("--tmpfs", deniedDirectory.toString(), "--remount-ro", deniedDirectory.toString()));
				int fileDestination = command.indexOf(deniedFile.toString());
				requireThat(writable, "writableHomeMount").isGreaterThanOrEqualTo(0);
				requireThat(denied, "directoryMask").isGreaterThan(writable);
				requireThat(fileDestination, "fileMask").isGreaterThan(writable + 2);
				requireThat(command.get(fileDestination - 2), "fileMaskMode").isEqualTo("--ro-bind");
				requireThat(command.contains(allowed.toString()), "allowedPathRemounted").isFalse();
				requireThat(command.contains("--unshare-pid"), "privateProcessView").isTrue();
			}
		}
	}

	/**
	 * Refuses a native comparison before launch if a denied subtree has a partial read exception.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void refusesUnrepresentableReadPolicy() throws IOException
	{
		try (Fixture fixture = new Fixture(true))
		{
			Path deniedDirectory = Files.createDirectory(fixture.root.resolve("private"));
			Path allowed = Files.writeString(deniedDirectory.resolve("allowed.txt"), "dummy\n");

			IOException refused = expectThrows(IOException.class, () -> fixture.resolve(List.of(deniedDirectory),
				List.of(allowed)));

			requireThat(refused.getMessage(), "message").contains("cannot represent").contains(deniedDirectory.toString());
			requireThat(fixture.commands.isEmpty(), "launchedProcess").isTrue();
		}
	}

	/**
	 * Refuses a comparison whose owner cannot read the sandbox launcher itself.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void refusesUnreadableSandboxLauncher() throws IOException
	{
		try (Fixture fixture = new Fixture(true))
		{
			Path denied = fixture.bin.resolve("bwrap");
			IOException refused = expectThrows(IOException.class, () -> fixture.resolve(List.of(denied), List.of()));

			requireThat(refused.getMessage(), "message").contains("cannot read").contains(denied.toString());
			requireThat(fixture.commands.isEmpty(), "launchedProcess").isTrue();
		}
	}

	/**
	 * Under Codex's own sandbox, as on macOS, the sandbox's Codex installs the frozen plugin with no network, writing
	 * only the comparison's new home.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void installsUnderCodexSandbox() throws IOException
	{
		// Requirement: R-I53
		try (Fixture fixture = new Fixture(false))
		{
			Path codex = fixture.bin.resolve("codex");
			CodexHookConfinement sandbox = new CodexHookConfinement.CodexSandbox(new CodexHookProcess.Sandbox(
				Platform.MACOS_ARM64, codex, Map.of(), CodexSystemFolder.at(fixture.root)));
			IOException stopped = expectThrows(IOException.class, () -> fixture.resolve(List.of(), List.of(),
				Optional.of(sandbox)));

			requireThat(stopped.getMessage(), "message").isEqualTo("Reached the app-server launch");
			requireThat(fixture.commands.size(), "launches").isEqualTo(3);
			JsonMapper json = JsonMapper.builder().build();
			for (List<String> command : fixture.commands.subList(0, 2))
			{
				requireThat(command.subList(0, 2), "sandboxCommand").isEqualTo(List.of(codex.toString(), "sandbox"));
				int separator = command.indexOf("--");
				requireThat(command.get(separator + 1), "installer").isEqualTo(codex.toString());
				JsonNode profile = json.readTree(command.get(command.indexOf("--sandbox-state-json") + 1)).
					path("permissionProfile");
				requireThat(profile.path("network").asString(""), "network").isEqualTo("restricted");
				List<String> writable = new ArrayList<>();
				for (JsonNode entry : profile.path("file_system").path("entries"))
				{
					if ("write".equals(entry.path("access").asString("")))
						writable.add(entry.path("path").path("path").asString());
				}
				requireThat(writable, "writable").isEqualTo(List.of(fixture.home.toString()));
			}
		}
	}

	/**
	 * When {@code codex} on the search path is npm's launcher, bubblewrap starts the native program of its platform
	 * package for each installation step and for the hook inspection, with the variables that npm's launcher sets.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void startsNpmCodexNativelyUnderBubblewrap() throws IOException
	{
		// Requirement: R-I62
		try (Fixture fixture = new Fixture(true))
		{
			NpmInstalls.Codex codex = NpmInstalls.codex(fixture.bin, fixture.root.resolve("lib/node_modules"),
				Platform.current());

			IOException stopped = expectThrows(IOException.class, () -> fixture.resolve(List.of(), List.of()));

			requireThat(stopped.getMessage(), "message").isEqualTo("Reached the app-server launch");
			requireThat(fixture.commands.size(), "launches").isEqualTo(3);
			for (List<String> command : fixture.commands)
			{
				requireThat(command, "command").contains(codex.program().toString()).
					doesNotContain(codex.command().toString()).
					doesNotContain(codex.root().resolve("bin/codex.js").toString());
				requireThat(Collections.indexOfSubList(command, List.of("--setenv", "CODEX_MANAGED_PACKAGE_ROOT",
					codex.root().toString())), "packageRoot").isGreaterThanOrEqualTo(0);
				requireThat(Collections.indexOfSubList(command, List.of("--setenv", "CODEX_MANAGED_BY_NPM", "1")),
					"managedBy").isGreaterThanOrEqualTo(0);
			}
		}
	}

	/**
	 * When the Codex executable whose own sandbox confines the comparison is npm's launcher, the native program of its
	 * platform package starts the sandbox and installs the plugin inside it, with the variables that npm's launcher
	 * sets.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void startsNpmCodexNativelyUnderCodexSandbox() throws IOException
	{
		// Requirement: R-I62
		try (Fixture fixture = new Fixture(false))
		{
			NpmInstalls.Codex codex = NpmInstalls.codex(fixture.bin, fixture.root.resolve("lib/node_modules"),
				Platform.MACOS_ARM64);
			CodexHookConfinement sandbox = new CodexHookConfinement.CodexSandbox(new CodexHookProcess.Sandbox(
				Platform.MACOS_ARM64, codex.command(), Map.of(), CodexSystemFolder.at(fixture.root)));

			IOException stopped = expectThrows(IOException.class, () -> fixture.resolve(List.of(), List.of(),
				Optional.of(sandbox)));

			requireThat(stopped.getMessage(), "message").isEqualTo("Reached the app-server launch");
			requireThat(fixture.commands.size(), "launches").isEqualTo(3);
			for (int i = 0; i < fixture.commands.size(); ++i)
			{
				List<String> command = fixture.commands.get(i);
				requireThat(command.subList(0, 2), "sandboxCommand").isEqualTo(List.of(codex.program().toString(),
					"sandbox"));
				requireThat(command.get(command.indexOf("--") + 1), "confined").isEqualTo(codex.program().toString());
				Map<String, String> environment = fixture.environments.get(i);
				requireThat(environment.get("CODEX_MANAGED_PACKAGE_ROOT"), "packageRoot").
					isEqualTo(codex.root().toString());
				requireThat(environment.get("CODEX_MANAGED_BY_NPM"), "managedBy").isEqualTo("1");
			}
		}
	}

	/**
	 * When the platform package of npm's Codex is missing, the comparison refuses with Codex's own reason before it
	 * starts any process.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void refusesNpmCodexWithoutPlatformPackage() throws IOException
	{
		// Requirement: R-I62
		try (Fixture fixture = new Fixture(false))
		{
			NpmInstalls.Codex codex = NpmInstalls.codex(fixture.bin, fixture.root.resolve("lib/node_modules"),
				Platform.MACOS_ARM64);
			Files.delete(codex.program());
			CodexHookConfinement sandbox = new CodexHookConfinement.CodexSandbox(new CodexHookProcess.Sandbox(
				Platform.MACOS_ARM64, codex.command(), Map.of(), CodexSystemFolder.at(fixture.root)));

			IOException refused = expectThrows(IOException.class, () -> fixture.resolve(List.of(), List.of(),
				Optional.of(sandbox)));

			requireThat(refused.getMessage(), "message").isEqualTo("Missing optional dependency " +
				"@openai/codex-darwin-arm64. Reinstall Codex: npm install -g @openai/codex@latest");
			requireThat(fixture.commands.isEmpty(), "launchedProcess").isTrue();
		}
	}

	/**
	 * A frozen plugin and a fresh comparison home, with native process launches recorded instead of executed.
	 */
	private static final class Fixture implements AutoCloseable
	{
		private final TemporaryDirectories cleanup = new TemporaryDirectories();
		private final List<List<String>> commands = new ArrayList<>();
		private final List<Map<String, String>> environments = new ArrayList<>();
		private final Path root;
		private final Path home;
		private final Path trial;
		private final Path source;
		private final Path bin;
		private final AbstractHarnessRunnerScope scope;

		/**
		 * Prepares the fresh workspaces and inert executable paths.
		 *
		 * @param bubblewrap {@code true} if the comparison runs under bubblewrap, which runs only on Linux, or
		 *                   {@code false} for Codex's own sandbox
		 * @throws IOException if the fixture cannot be created
		 */
		private Fixture(boolean bubblewrap) throws IOException
		{
			if (bubblewrap && !Platform.current().isLinux())
				throw new SkipException("Native startup-hook inspection uses the Linux filesystem view");
			if (!bubblewrap && Platform.current().isWindows())
				throw new SkipException("The fixture spells its paths as POSIX paths");
			try (TestJvmScope build = new TestJvmScope())
			{
				root = cleanup.add(Files.createTempDirectory(build.temporaryDirectory(), "hook-read-policy-")).toRealPath();
			}
			home = Files.createDirectories(root.resolve("comparison/home"));
			trial = Files.createDirectory(root.resolve("comparison/project"));
			source = Files.createDirectories(root.resolve("plugin/.codex-plugin")).getParent();
			Files.writeString(source.resolve(".codex-plugin/plugin.json"), "{\"name\":\"example\"}");
			bin = Files.createDirectory(root.resolve("bin"));
			for (String program : List.of("bwrap", "codex"))
			{
				Path file = Files.createFile(bin.resolve(program));
				requireThat(file.toFile().setExecutable(true), "setExecutable").isTrue();
			}
			Clock clock = new ManualClock(Instant.EPOCH);
			ExecutableFiles executables = ExecutableFilesSecrets.getExecutableFilesAccess().create(() -> {}, clock,
				builder ->
				{
					commands.add(List.copyOf(builder.command()));
					environments.add(Map.copyOf(builder.environment()));
					if (builder.command().contains("app-server"))
						throw new IOException("Reached the app-server launch");
					return new ExitedProcess(builder, 0, "", "");
				});
			scope = new AbstractHarnessRunnerScope(new TestJvmScope(root, executables))
			{
				@Override
				public Clock clock()
				{
					return clock;
				}

				@Override
				protected HeartbeatTicker tickerEvery(Duration period)
				{
					throw new AssertionError("Startup-hook inspection never starts a ticker");
				}
			};
		}

		/**
		 * Runs the comparison until it tries to inspect native hook state.
		 *
		 * @param denied directories or files the owner cannot read
		 * @param allowed explicit owner read exceptions
		 * @throws IOException if the policy cannot be enforced or inspection reaches the recorded launch
		 * @throws InterruptedException if setup is interrupted
		 */
		private void resolve(List<Path> denied, List<Path> allowed) throws IOException, InterruptedException
		{
			resolve(denied, allowed, Optional.empty());
		}

		/**
		 * Runs the comparison under a sandbox until it tries to inspect native hook state.
		 *
		 * @param denied directories or files the owner cannot read
		 * @param allowed explicit owner read exceptions
		 * @param confinement the sandbox that confines Codex, or empty for bubblewrap from the search path
		 * @throws IOException if the policy cannot be enforced or inspection reaches the recorded launch
		 * @throws InterruptedException if setup is interrupted
		 */
		private void resolve(List<Path> denied, List<Path> allowed, Optional<CodexHookConfinement> confinement)
			throws IOException, InterruptedException
		{
			ParentPolicy policy = new ParentPolicy(true, List.of(home.getParent()), List.of(), denied, allowed,
				HostAccess.NONE, false, List.of());
			CodexStartupHookComparison.Context context = new CodexStartupHookComparison.Context(trial,
				root.resolve("host"), "codex", Map.of("PATH", bin.toString()), policy, scope, confinement);
			CodexStartupHookComparison.resolve(context, List.of(new TrialPluginInput(source, Optional.empty())), trial,
				trial, home, "compare");
		}

		@Override
		public void close() throws IOException
		{
			try (TemporaryDirectories _ = cleanup)
			{
				scope.close();
			}
		}
	}
}
