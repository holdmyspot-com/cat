package com.holdmyspot.cat.codex.optimizer.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static org.testng.Assert.expectThrows;

import com.holdmyspot.cat.codex.layout.CodexSystemFolder;
import com.holdmyspot.cat.codex.optimizer.CodexHookProcess;
import com.holdmyspot.cat.codex.runner.TomlStrings;
import com.holdmyspot.cat.codex.secrets.CodexHookProcessSecrets;
import com.holdmyspot.cat.common.CommandLineArguments;
import com.holdmyspot.cat.common.ExecutableFiles;
import com.holdmyspot.cat.common.Platform;
import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.optimizer.cli.HookCheck;
import com.holdmyspot.cat.common.optimizer.port.HookInspection;
import com.holdmyspot.cat.common.optimizer.port.HookInvocation;
import com.holdmyspot.cat.common.optimizer.port.HookPair;
import com.holdmyspot.cat.common.optimizer.proposal.HookReport;
import com.holdmyspot.cat.common.test.ExitedProcess;
import com.holdmyspot.cat.common.test.NpmInstalls;
import com.holdmyspot.cat.common.runner.launcher.ProcessIdentity;
import com.holdmyspot.cat.common.runner.policy.HostAccess;
import com.holdmyspot.cat.common.runner.policy.ParentPolicy;
import com.holdmyspot.cat.common.runner.policy.PolicyRefusal;
import com.holdmyspot.cat.common.runner.policy.ProcessDescription;
import com.holdmyspot.cat.common.runner.policy.SessionRefusedException;
import com.holdmyspot.cat.common.runner.policy.WriteUncertainty;
import com.holdmyspot.cat.common.secrets.ExecutableFilesSecrets;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

import org.testng.SkipException;
import org.testng.annotations.DataProvider;
import org.testng.annotations.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Tests {@link CodexHookProcess}.
 */
public final class CodexHookProcessTest
{
	private static final JsonMapper JSON = JsonMapper.builder().build();
	/**
	 * The variable that names a POSIX hook's home folder, which Codex hooks also receive on Windows.
	 */
	private static final String HOME = Platform.LINUX_X64.homeVariable();
	private static final List<String> HOOK = List.of("hook-program", "--flag", "a \"quoted\" value");

	/**
	 * Creates the test.
	 */
	public CodexHookProcessTest()
	{
	}

	/**
	 * Returns every platform family on which CAT confines a startup hook.
	 *
	 * @return the platforms
	 */
	@DataProvider
	public static Object[][] platforms()
	{
		return new Object[][]
		{
			{Platform.LINUX_X64},
			{Platform.MACOS_ARM64},
			{Platform.WINDOWS_X64}
		};
	}

	/**
	 * Verifies that on native Windows the hook starts under the sandbox of the owner's own Codex executable, in the
	 * Windows implementation that the owner's settings select, with its variables set and removed by Codex, instead of
	 * being refused. Each argument that CAT adds is quoted the way that Windows programs split their command line,
	 * since Java would otherwise pass a double quote inside it unescaped and Codex would receive the argument without it.
	 *
	 * @throws IOException   if the fixture cannot be created
	 * @throws PolicyRefusal if the owner could replace the executable
	 */
	@Test
	public void windowsHookRunsUnderOwnersSelection() throws IOException, PolicyRefusal
	{
		// Requirement: R-I51
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = new Fixture(cleanup);
			ProcessBuilder builder = fixture.builder();
			builder.environment().put("PATH", "C:\\Tools;C:\\Windows\\System32");
			builder.environment().put(HOME, "C:\\Users\\owner");
			builder.environment().remove("CODEX_HOME");
			Map<String, String> selection = Map.of("windows.sandbox", "elevated", "windows.allow_mxc", "true");

			CodexHookProcess.prepare(builder, fixture.scratch, Optional.empty(),
				fixture.sandbox(Platform.WINDOWS_X64, selection), fixture.policy(List.of()), JSON);

			List<String> command = builder.command();
			requireThat(command.getFirst(), "executable").isEqualTo(fixture.codex.toString());
			requireThat(command.subList(1, 3), "sandbox").isEqualTo(
				List.of(CommandLineArguments.quote("sandbox"), CommandLineArguments.quote("--sandbox-state-json")));
			requireThat(JSON.readTree(received(Platform.WINDOWS_X64, command).get(3)).isObject(), "state").isTrue();
			List<String> expected = new ArrayList<>(List.of(
				"-c", "project_root_markers=[]",
				"-c", "projects={\"" + TomlStrings.escape(fixture.workspace.toString()) +
					"\"={trust_level=\"untrusted\"}}",
				"-c", "features.network_proxy=false",
				"-c", "shell_environment_policy.inherit=\"all\"",
				"-c", "windows.allow_mxc=true",
				"-c", "windows.sandbox=\"elevated\"",
				"-c", "shell_environment_policy.set.HOME=\"C:\\\\Users\\\\owner\"",
				"-c", "shell_environment_policy.set.PATH=\"C:\\\\Tools;C:\\\\Windows\\\\System32\"",
				"-c", "shell_environment_policy.exclude=[\"CODEX_HOME\"]",
				"--")).stream().map(CommandLineArguments::quote).collect(Collectors.toList());
			// The hook's own arguments are already as Java starts the hook, and Codex starts it with the same words
			expected.addAll(HOOK);
			requireThat(command.subList(4, command.size()), "command").isEqualTo(expected);
			// Codex finds its Windows helpers beside its own executable, so the search path is left to the hook
			requireThat(builder.environment().get("PATH"), "PATH").isEqualTo("C:\\Tools;C:\\Windows\\System32");
			Path sandboxHome = Path.of(builder.environment().get("CODEX_HOME"));
			requireThat(sandboxHome.getParent(), "sandboxHome").isEqualTo(fixture.scratch);
			requireThat(builder.environment().get(HOME), HOME).isEqualTo(sandboxHome.toString());
		}
	}

	/**
	 * Verifies that on every platform Codex itself gives the hook its own variables, so that no other program runs
	 * inside the sandbox before the hook.
	 *
	 * @param platform the host platform
	 * @throws IOException   if the fixture cannot be created
	 * @throws PolicyRefusal if the owner could replace the executable
	 */
	@Test(dataProvider = "platforms")
	public void hookGetsItsVariablesFromCodex(Platform platform) throws IOException, PolicyRefusal
	{
		// Requirement: R-I51
		requireSearchPathOnHost(platform);
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = new Fixture(cleanup);
			ProcessBuilder builder = fixture.builder();
			builder.environment().put(HOME, "/home/owner");
			builder.environment().put("CODEX_HOME", "/home/owner/.codex");
			builder.environment().remove("PATH");

			CodexHookProcess.prepare(builder, fixture.scratch, Optional.empty(), fixture.sandbox(platform, Map.of()),
				fixture.policy(List.of()), JSON);

			List<String> command = received(platform, builder.command());
			int separator = command.lastIndexOf("--");
			requireThat(command.subList(separator + 1, command.size()), "hook").isEqualTo(HOOK);
			requireThat(command.subList(4, separator), "options").containsAll(List.of(
				"shell_environment_policy.set.HOME=\"/home/owner\"",
				"shell_environment_policy.set.CODEX_HOME=\"/home/owner/.codex\"",
				"shell_environment_policy.exclude=[\"PATH\"]"));
			requireThat(command.stream().filter(argument -> argument.endsWith("env")).toList(), "env").isEmpty();
		}
	}

	/**
	 * Verifies that the hook may read every filesystem root, which Codex's unelevated Windows implementation requires
	 * and which lets a hook read a project on another Windows drive.
	 *
	 * @param platform the host platform
	 * @throws IOException   if the fixture cannot be created
	 * @throws PolicyRefusal if the owner could replace the executable
	 */
	@Test(dataProvider = "platforms")
	public void hookReadsEveryRoot(Platform platform) throws IOException, PolicyRefusal
	{
		requireSearchPathOnHost(platform);
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = new Fixture(cleanup);
			ProcessBuilder builder = fixture.builder();

			CodexHookProcess.prepare(builder, fixture.scratch, Optional.empty(), fixture.sandbox(platform, Map.of()),
				fixture.policy(List.of()), JSON);

			JsonNode entry = entries(builder).getFirst();
			requireThat(entry.path("path").path("type").asString(), "type").isEqualTo("special");
			requireThat(entry.path("path").path("value").path("kind").asString(), "kind").isEqualTo("root");
			requireThat(entry.path("access").asString(), "access").isEqualTo("read");
		}
	}

	/**
	 * Verifies that on Linux and macOS the Codex launcher keeps the search path from which it takes {@code bwrap},
	 * which the owner cannot replace.
	 *
	 * @throws IOException   if the fixture cannot be created
	 * @throws PolicyRefusal if the owner could replace the executable
	 */
	@Test
	public void linuxLauncherSearchesSystemFolders() throws IOException, PolicyRefusal
	{
		// Requirement: R-I51
		requireSearchPathOnHost(Platform.LINUX_X64);
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = new Fixture(cleanup);
			ProcessBuilder builder = fixture.builder();
			builder.environment().put("PATH", "/opt/tools/bin:/usr/bin");

			CodexHookProcess.prepare(builder, fixture.scratch, Optional.empty(),
				fixture.sandbox(Platform.LINUX_X64, Map.of()), fixture.policy(List.of()), JSON);

			requireThat(builder.environment().get("PATH"), "PATH").isEqualTo("/usr/bin:/bin");
			requireThat(builder.command(), "command").contains("shell_environment_policy.set.PATH=" +
				"\"/opt/tools/bin:/usr/bin\"");
		}
	}

	/**
	 * Verifies that when the Codex executable is npm's launcher, the native program of its platform package starts the
	 * hook's sandbox, with the variables that npm's launcher sets, and the hook's own command is unchanged.
	 *
	 * @param platform the platform that the hook runs on
	 * @throws IOException   if the fixture cannot be created
	 * @throws PolicyRefusal if the owner could replace the executable
	 */
	@Test(dataProvider = "platforms")
	public void npmCodexStartsItsNativeProgram(Platform platform) throws IOException, PolicyRefusal
	{
		// Requirement: R-I62
		requireSearchPathOnHost(platform);
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = new Fixture(cleanup);
			NpmInstalls.Codex codex = NpmInstalls.codex(fixture.codex.getParent().resolveSibling("npm-bin"),
				fixture.codex.getParent().resolveSibling("npm-packages"), platform);
			ProcessBuilder builder = fixture.builder();
			CodexHookProcess.Sandbox sandbox = new CodexHookProcess.Sandbox(platform, codex.command(), Map.of(),
				CodexSystemFolder.at(fixture.system));

			CodexHookProcess.prepare(builder, fixture.scratch, Optional.empty(), sandbox, fixture.policy(List.of()),
				JSON);

			List<String> command = received(platform, builder.command());
			requireThat(command.subList(0, 2), "sandbox").isEqualTo(List.of(codex.program().toString(), "sandbox"));
			requireThat(command.subList(command.lastIndexOf("--") + 1, command.size()), "hook").isEqualTo(HOOK);
			requireThat(builder.environment().get("CODEX_MANAGED_PACKAGE_ROOT"), "packageRoot").
				isEqualTo(codex.root().toString());
			requireThat(builder.environment().get("CODEX_MANAGED_BY_NPM"), "managedBy").isEqualTo("1");
		}
	}

	/**
	 * Verifies that a hook of an owner that is denied a read does not start under {@code unelevated}, which cannot deny
	 * a read, and that the process is left without a command that runs it without the denial.
	 *
	 * @throws IOException   if the fixture cannot be created
	 * @throws PolicyRefusal if the owner could replace the executable
	 */
	@Test
	public void unelevatedRefusesDeniedHook() throws IOException, PolicyRefusal
	{
		// Requirement: R-I51
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = new Fixture(cleanup);
			ProcessBuilder builder = fixture.builder();

			SessionRefusedException refusal = expectThrows(SessionRefusedException.class, () ->
				CodexHookProcess.prepare(builder, fixture.scratch, Optional.empty(),
					fixture.sandbox(Platform.WINDOWS_X64, Map.of("windows.sandbox", "unelevated")),
					fixture.policy(List.of(fixture.denied)), JSON));

			requireThat(refusal.getMessage(), "message").contains("unelevated").contains(fixture.denied.toString());
			requireThat(builder.command(), "command").isEqualTo(HOOK);
		}
	}

	/**
	 * Verifies that the launcher of a comparison's hooks starts no process for an owner that is denied a read under
	 * {@code unelevated}.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void unelevatedLaunchesNoDeniedHook() throws IOException
	{
		// Requirement: R-I51
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = new Fixture(cleanup);
			List<ProcessBuilder> started = new ArrayList<>();
			ExecutableFiles executables = ExecutableFilesSecrets.getExecutableFilesAccess().create(() ->
			{
			}, Clock.systemUTC(), builder ->
			{
				started.add(builder);
				return new ExitedProcess(builder, 0, "", "");
			});
			HookCheck.Launcher launcher = CodexHookProcess.launcher(
				fixture.sandbox(Platform.WINDOWS_X64, Map.of("windows.sandbox", "unelevated")),
				fixture.policy(List.of(fixture.denied)), JSON, executables);

			expectThrows(SessionRefusedException.class, () ->
				launcher.start(fixture.builder(), fixture.scratch, Optional.empty()));

			requireThat(started, "started").isEmpty();
		}
	}

	/**
	 * Verifies that a hook of an owner that is denied no read starts in the sandbox under {@code unelevated}.
	 *
	 * @throws IOException   if the fixture cannot be created
	 * @throws PolicyRefusal if the owner could replace the executable
	 */
	@Test
	public void unelevatedRunsHookWithoutDenials() throws IOException, PolicyRefusal
	{
		// Requirement: R-I51
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = new Fixture(cleanup);
			ProcessBuilder builder = fixture.builder();

			CodexHookProcess.prepare(builder, fixture.scratch, Optional.empty(),
				fixture.sandbox(Platform.WINDOWS_X64, Map.of("windows.sandbox", "unelevated")),
				fixture.policy(List.of()), JSON);

			List<String> command = received(Platform.WINDOWS_X64, builder.command());
			requireThat(command.get(1), "subcommand").isEqualTo("sandbox");
			requireThat(command.subList(command.lastIndexOf("--") + 1, command.size()), "hook").isEqualTo(HOOK);
			requireThat(accesses(builder), "accesses").doesNotContain("deny");
		}
	}

	/**
	 * Verifies that a hook that Windows runs under another implementation, and a hook on Linux, keep the owner's denied
	 * reads.
	 *
	 * @throws IOException   if the fixture cannot be created
	 * @throws PolicyRefusal if the owner could replace the executable
	 */
	@Test
	public void elevatedAndLinuxHooksKeepDeniedReads() throws IOException, PolicyRefusal
	{
		// Requirement: R-I52
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = new Fixture(cleanup);
			List<CodexHookProcess.Sandbox> sandboxes = new ArrayList<>();
			sandboxes.add(fixture.sandbox(Platform.WINDOWS_X64, Map.of("windows.sandbox", "elevated")));
			// The Linux launcher's search path exists only on a POSIX host
			if (!Platform.current().isWindows())
				sandboxes.add(fixture.sandbox(Platform.LINUX_X64, Map.of("windows.sandbox", "unelevated")));
			for (CodexHookProcess.Sandbox sandbox : sandboxes)
			{
				ProcessBuilder builder = fixture.builder();
				CodexHookProcess.prepare(builder, fixture.scratch, Optional.empty(), sandbox,
					fixture.policy(List.of(fixture.denied)), JSON);

				requireThat(accesses(builder), "accesses").contains("deny");
			}
		}
	}

	/**
	 * Verifies that a hook that Windows runs under {@code elevated}, whose denial of a folder its contents inherit, is
	 * denied the entries of a denied folder that holds its working folder beside the chain to that folder, instead of
	 * the whole folder, which would make its commands fail; a Linux hook keeps the whole folder denied.
	 *
	 * @throws IOException   if the fixture cannot be created
	 * @throws PolicyRefusal if the owner could replace the executable
	 */
	@Test
	public void elevatedDeniesBesideTheChain() throws IOException, PolicyRefusal
	{
		// Requirement: R-I52
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = new Fixture(cleanup);
			Path secret = Files.createDirectories(fixture.scratch.resolve("secret"));
			ParentPolicy policy = new ParentPolicy(true, List.of(fixture.scratch), List.of(),
				List.of(fixture.scratch), List.of(fixture.workspace), HostAccess.NONE, false, List.of());

			ProcessBuilder elevated = fixture.builder();
			CodexHookProcess.prepare(elevated, fixture.scratch, Optional.empty(),
				fixture.sandbox(Platform.WINDOWS_X64, Map.of("windows.sandbox", "elevated")), policy, JSON);
			requireThat(deniedPaths(elevated), "elevated").isEqualTo(List.of(secret.toString()));

			// The Linux launcher's search path exists only on a POSIX host
			if (!Platform.current().isWindows())
			{
				ProcessBuilder linux = fixture.builder();
				CodexHookProcess.prepare(linux, fixture.scratch, Optional.empty(),
					fixture.sandbox(Platform.LINUX_X64, Map.of()), policy, JSON);
				requireThat(deniedPaths(linux), "linux").isEqualTo(List.of(fixture.scratch.toString()));
			}
		}
	}

	/**
	 * Verifies that the hook gets the owner's network permission on every platform: no network where the owner has
	 * none, the whole network where the owner has it and may listen locally, and a refusal, before any hook starts,
	 * for a permission that the sandbox cannot express, such as a list of hosts.
	 *
	 * @param platform the host platform
	 * @throws IOException   if the fixture cannot be created
	 * @throws PolicyRefusal if the owner could replace the executable
	 */
	@Test(dataProvider = "platforms")
	public void hookGetsOwnersNetworkPermission(Platform platform) throws IOException, PolicyRefusal
	{
		// Requirement: R-I51
		requireSearchPathOnHost(platform);
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = new Fixture(cleanup);
			Map<String, ParentPolicy> policies = Map.of(
				"restricted", fixture.policy(List.of()),
				"enabled", new ParentPolicy(true, List.of(fixture.scratch), List.of(), List.of(), List.of(),
					HostAccess.ALL, true, List.of()));
			for (Map.Entry<String, ParentPolicy> permission : policies.entrySet())
			{
				ProcessBuilder builder = fixture.builder();

				CodexHookProcess.prepare(builder, fixture.scratch, Optional.empty(), fixture.sandbox(platform, Map.of()),
					permission.getValue(), JSON);

				requireThat(network(builder), "network").isEqualTo(permission.getKey());
			}
			ParentPolicy listed = new ParentPolicy(true, List.of(fixture.scratch), List.of(), List.of(), List.of(),
				HostAccess.listed(Set.of("example.com")), false, List.of());
			ProcessBuilder builder = fixture.builder();

			IOException refused = expectThrows(IOException.class, () -> CodexHookProcess.prepare(builder,
				fixture.scratch, Optional.empty(), fixture.sandbox(platform, Map.of()), listed, JSON));

			requireThat(refused.getMessage(), "message").contains("network");
			requireThat(builder.command(), "command").isEqualTo(HOOK);
		}
	}

	/**
	 * Verifies that the hook writes only inside the comparison's folder: its working folder, and the trial's new home
	 * when it has one, each of which must lie inside the comparison, with the owner's protected paths inside them left
	 * read-only. A folder outside the comparison is refused before any hook starts.
	 *
	 * @param platform the host platform
	 * @throws IOException   if the fixture cannot be created
	 * @throws PolicyRefusal if the owner could replace the executable
	 */
	@Test(dataProvider = "platforms")
	public void hookWritesOnlyInsideComparison(Platform platform) throws IOException, PolicyRefusal
	{
		// Requirement: R-I51
		requireSearchPathOnHost(platform);
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = new Fixture(cleanup);
			Path trialHome = Files.createDirectories(fixture.scratch.resolve("trial-home"));
			Path protectedPath = Files.createDirectories(fixture.workspace.resolve(".git"));
			ParentPolicy policy = new ParentPolicy(true, List.of(fixture.scratch), List.of(protectedPath), List.of(),
				List.of(), HostAccess.NONE, false, List.of());
			ProcessBuilder production = fixture.builder();
			ProcessBuilder trial = fixture.builder();

			CodexHookProcess.prepare(production, fixture.scratch, Optional.empty(), fixture.sandbox(platform, Map.of()),
				policy, JSON);
			CodexHookProcess.prepare(trial, fixture.scratch, Optional.of(trialHome), fixture.sandbox(platform, Map.of()),
				policy, JSON);

			requireThat(accessiblePaths(production, "write"), "productionWrites").isEqualTo(
				List.of(fixture.workspace.toString()));
			requireThat(accessiblePaths(trial, "write"), "trialWrites").isEqualTo(
				List.of(fixture.workspace.toString(), trialHome.toString()));
			requireThat(accessiblePaths(trial, "read"), "trialProtected").contains(protectedPath.toString());

			Path outside = Files.createDirectories(fixture.denied.resolveSibling("outside"));
			ParentPolicy owner = new ParentPolicy(true, List.of(fixture.scratch, outside), List.of(), List.of(),
				List.of(), HostAccess.NONE, false, List.of());
			ProcessBuilder elsewhere = fixture.builder().directory(outside.toFile());
			IOException workspace = expectThrows(IOException.class, () -> CodexHookProcess.prepare(elsewhere,
				fixture.scratch, Optional.empty(), fixture.sandbox(platform, Map.of()), owner, JSON));
			ProcessBuilder homeOutside = fixture.builder();
			IOException home = expectThrows(IOException.class, () -> CodexHookProcess.prepare(homeOutside,
				fixture.scratch, Optional.of(outside), fixture.sandbox(platform, Map.of()), owner, JSON));

			requireThat(workspace.getMessage(), "workspaceMessage").contains(outside.toString());
			requireThat(home.getMessage(), "homeMessage").contains(outside.toString());
			requireThat(homeOutside.command(), "command").isEqualTo(HOOK);
		}
	}

	/**
	 * Verifies that the owner's {@code [windows] sandbox}, {@code [windows] allow_mxc} and {@code features.prefer_mxc}
	 * reach the hook's sandbox on native Windows as configuration overrides, and that no other platform gets them.
	 *
	 * @throws IOException   if the fixture cannot be created
	 * @throws PolicyRefusal if the owner could replace the executable
	 */
	@Test
	public void hookGetsOwnersWindowsSelection() throws IOException, PolicyRefusal
	{
		// Requirement: R-I51
		Map<String, String> selection = Map.of("windows.sandbox", "elevated", "windows.allow_mxc", "true",
			"features.prefer_mxc", "false");
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = new Fixture(cleanup);
			ProcessBuilder windows = fixture.builder();

			CodexHookProcess.prepare(windows, fixture.scratch, Optional.empty(),
				fixture.sandbox(Platform.WINDOWS_X64, selection), fixture.policy(List.of()), JSON);

			requireThat(received(Platform.WINDOWS_X64, windows.command()), "windows").containsAll(List.of(
				"windows.sandbox=\"elevated\"", "windows.allow_mxc=true", "features.prefer_mxc=false"));
			// The Linux launcher's search path exists only on a POSIX host
			if (!Platform.current().isWindows())
			{
				ProcessBuilder linux = fixture.builder();
				CodexHookProcess.prepare(linux, fixture.scratch, Optional.empty(),
					fixture.sandbox(Platform.LINUX_X64, selection), fixture.policy(List.of()), JSON);

				requireThat(linux.command().stream().filter(argument -> argument.startsWith("windows.") ||
					argument.startsWith("features.prefer_mxc")).toList(), "linux").isEmpty();
			}
		}
	}

	/**
	 * Returns the cases of the folders that a hook is denied: the Windows selection or platform, and whether the hook
	 * is denied the entries beside the chain instead of the whole folders.
	 *
	 * @return the cases
	 */
	@DataProvider
	public static Object[][] deniedFolders()
	{
		return new Object[][]
		{
			{Platform.WINDOWS_X64, Map.of("windows.sandbox", "elevated"), true},
			{Platform.WINDOWS_X64, Map.of("windows.sandbox", "mxc"), false},
			{Platform.WINDOWS_X64, Map.of(), false},
			{Platform.MACOS_ARM64, Map.of("windows.sandbox", "elevated"), false},
			{Platform.LINUX_X64, Map.of("windows.sandbox", "elevated"), false}
		};
	}

	/**
	 * Verifies that only under {@code elevated} on native Windows is an owner's denied folder that holds the hook's
	 * working folder and the trial's new home, which the owner's read exceptions reopen, denied entry by entry beside
	 * the chain to them, and that a denied folder that holds nothing that the hook reads or writes stays whole; under
	 * the other implementations and platforms every denied folder stays whole.
	 *
	 * @param platform the host platform
	 * @param selection the owner's Windows selection
	 * @param besideTheChain whether the hook is denied the entries beside the chain
	 * @throws IOException   if the fixture cannot be created
	 * @throws PolicyRefusal if the owner could replace the executable
	 */
	@Test(dataProvider = "deniedFolders")
	public void deniesBesideTheChainUnderElevatedOnly(Platform platform, Map<String, String> selection,
		boolean besideTheChain) throws IOException, PolicyRefusal
	{
		// Requirement: R-I52
		requireSearchPathOnHost(platform);
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = new Fixture(cleanup);
			Path trialHome = Files.createDirectories(fixture.scratch.resolve("trial-home"));
			Path secret = Files.createDirectories(fixture.scratch.resolve("secret"));
			ParentPolicy policy = new ParentPolicy(true, List.of(fixture.scratch), List.of(),
				List.of(fixture.scratch, fixture.denied), List.of(fixture.workspace, trialHome), HostAccess.NONE, false,
				List.of());
			ProcessBuilder builder = fixture.builder();

			CodexHookProcess.prepare(builder, fixture.scratch, Optional.of(trialHome), fixture.sandbox(platform, selection),
				policy, JSON);

			List<String> denied = deniedPaths(builder).stream().sorted().toList();
			List<String> expected = List.of(fixture.denied.toString(), fixture.scratch.toString());
			if (besideTheChain)
				expected = List.of(fixture.denied.toString(), secret.toString());
			requireThat(denied, "denied").isEqualTo(expected.stream().sorted().toList());
		}
	}

	/**
	 * Verifies that on native Windows the hook is refused when the owner's commands could replace the helpers that
	 * Codex takes from its executable's folder.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void refusesWritableWindowsCodexFolder() throws IOException
	{
		// Requirement: R-I51
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = new Fixture(cleanup);
			ParentPolicy policy = new ParentPolicy(true, List.of(fixture.scratch, fixture.codex.getParent()), List.of(),
				List.of(), List.of(), HostAccess.NONE, false, List.of());

			expectThrows(PolicyRefusal.class, () -> CodexHookProcess.prepare(fixture.builder(), fixture.scratch,
				Optional.empty(), fixture.sandbox(Platform.WINDOWS_X64, Map.of()), policy, JSON));
		}
	}

	/**
	 * Verifies that a session whose sandbox may let its commands write more than CAT read, and so may change the
	 * Codex executable, gets no hook sandbox, although no write root that CAT read holds the executable.
	 *
	 * @param platform the platform that the hook runs on
	 * @throws IOException if the fixture cannot be created
	 */
	@Test(dataProvider = "platforms")
	public void refusesCodexThatUnreadWritesReach(Platform platform) throws IOException
	{
		requireSearchPathOnHost(platform);
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = new Fixture(cleanup);
			ParentPolicy policy = fixture.policy(List.of()).
				withWriteUncertainties(Set.of(WriteUncertainty.MAY_WRITE_MORE));

			PolicyRefusal refused = expectThrows(PolicyRefusal.class, () -> CodexHookProcess.prepare(fixture.builder(),
				fixture.scratch, Optional.empty(), fixture.sandbox(platform, Map.of()), policy, JSON));

			requireThat(refused.getMessage(), "message").contains(fixture.codex.toString());
		}
	}

	/**
	 * Verifies that a hook gets no sandbox from a Codex executable that is a link the owner's commands can replace,
	 * although the link leads to a program that they cannot write.
	 *
	 * @param platform the platform that the hook runs on
	 * @throws IOException if the fixture cannot be created
	 */
	@Test(dataProvider = "platforms")
	public void refusesCodexThroughWritableLink(Platform platform) throws IOException
	{
		requireSearchPathOnHost(platform);
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = new Fixture(cleanup);
			Path link = fixture.linkToCodex();
			CodexHookProcess.Sandbox sandbox = new CodexHookProcess.Sandbox(platform, link, Map.of(),
				CodexSystemFolder.at(fixture.system));

			expectThrows(PolicyRefusal.class, () -> CodexHookProcess.prepare(fixture.builder(), fixture.scratch,
				Optional.empty(), sandbox, fixture.policyWithLinks(link), JSON));
		}
	}

	/**
	 * Verifies that the owner session gets no sandbox when its {@code PATH} names {@code codex} through a link that its
	 * commands can replace, although the link leads to a program that they cannot write.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void refusesOwnerCodexThroughWritableLink() throws IOException
	{
		if (Platform.current().isWindows())
			throw new SkipException("On native Windows the sandbox starts from the owner's own program, not from PATH");
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = new Fixture(cleanup);
			Path link = fixture.linkToCodex();
			// Off Windows the owner's process is not read
			ProcessIdentity owner = new ProcessIdentity(1, "1");

			expectThrows(PolicyRefusal.class, () -> CodexHookProcessSecrets.getCodexHookProcessAccess().ownerSandbox(
				Platform.current(), Map.of("PATH", link.getParent().toString()), fixture.policyWithLinks(link), Map.of(),
				owner));
		}
	}

	/**
	 * Verifies that the owner's Codex executable is the program of the owner's own process.
	 *
	 * @throws IOException if the process cannot be read
	 */
	@Test
	public void ownerExecutableIsTheOwnersProcess() throws IOException
	{
		// Requirement: R-I51
		ProcessIdentity owner = new ProcessIdentity(42, "started");
		Path executable = CodexHookProcess.ownerExecutable(processId -> Optional.of(new ProcessDescription(
			processId, Optional.of("started"), Optional.of("C:\\codex\\codex.exe"), Optional.empty(),
			Optional.empty())), owner);

		requireThat(executable, "executable").isEqualTo(Path.of("C:\\codex\\codex.exe"));
	}

	/**
	 * Verifies that a process that took the owner's identifier after the owner ended does not supply the executable.
	 */
	@Test
	public void refusesReusedOwnerProcessId()
	{
		// Requirement: R-I51
		ProcessIdentity owner = new ProcessIdentity(42, "started");
		IOException failure = expectThrows(IOException.class, () -> CodexHookProcess.ownerExecutable(
			processId -> Optional.of(new ProcessDescription(processId, Optional.of("later"),
				Optional.of("C:\\other.exe"), Optional.empty(), Optional.empty())), owner));

		requireThat(failure.getMessage(), "message").contains("Codex");
	}

	/**
	 * Verifies that preparing a hook for its sandbox keeps the files into which the builder redirects the hook's standard
	 * output and standard error, through which the comparison reads them.
	 *
	 * @param platform the platform that the hook is confined on
	 * @throws IOException   if the fixture cannot be created
	 * @throws PolicyRefusal if the owner could replace the executable
	 */
	@Test(dataProvider = "platforms")
	public void keepsOutputRedirects(Platform platform) throws IOException, PolicyRefusal
	{
		requireSearchPathOnHost(platform);
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = new Fixture(cleanup);
			ProcessBuilder.Redirect output = ProcessBuilder.Redirect.to(fixture.scratch.resolve("output").toFile());
			ProcessBuilder.Redirect error = ProcessBuilder.Redirect.to(fixture.scratch.resolve("error").toFile());
			ProcessBuilder builder = fixture.builder().redirectOutput(output).redirectError(error);

			CodexHookProcess.prepare(builder, fixture.scratch, Optional.empty(), fixture.sandbox(platform, Map.of()),
				fixture.policy(List.of()), JSON);

			requireThat(builder.redirectOutput(), "output").isEqualTo(output);
			requireThat(builder.redirectError(), "error").isEqualTo(error);
		}
	}

	/**
	 * Verifies that the two outputs of a hook that Codex's launcher starts reach the comparison through the pipes that
	 * CAT creates.
	 *
	 * @throws IOException          if the fixture cannot be created
	 * @throws InterruptedException if the comparison is interrupted
	 */
	@Test(timeOut = 10_000)
	public void launcherDeliversBothOutputs() throws IOException, InterruptedException
	{
		if (Platform.current().isWindows())
			throw new SkipException("Needs a POSIX shell");
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = new Fixture(cleanup);
			Path trial = Files.createDirectory(fixture.scratch.resolve("trial"));
			Path trialHome = Files.createDirectory(fixture.scratch.resolve("trial-home"));
			// Stands for Codex's sandbox command, which starts the hook's command that follows the end of its options
			ExecutableFiles executables = ExecutableFilesSecrets.getExecutableFilesAccess().create(() ->
			{
			}, Clock.systemUTC(), prepared ->
			{
				List<String> command = prepared.command();
				List<String> hook = List.copyOf(command.subList(command.lastIndexOf("--") + 1, command.size()));
				return prepared.command(hook).start();
			});
			HookPair printing = new HookPair(
				new HookInvocation("The printing hook", List.of("sh", "-c", "echo in-session"), Map.of(), "{}",
					Duration.ofSeconds(5)),
				new HookInvocation("The printing hook", List.of("sh", "-c", "echo in-trial"), Map.of(), "{}",
					Duration.ofSeconds(5)));
			HookPair failing = new HookPair(
				new HookInvocation("The failing hook", List.of("sh", "-c", "exit 0"), Map.of(), "{}",
					Duration.ofSeconds(5)),
				new HookInvocation("The failing hook", List.of("sh", "-c", "echo broken >&2; exit 1"), Map.of(), "{}",
					Duration.ofSeconds(5)));
			HookCheck.Launcher launcher = CodexHookProcess.launcher(fixture.sandbox(Platform.current(), Map.of()),
				fixture.policy(List.of()), JSON, executables);

			HookCheck.Result result = HookCheck.comparePrepared(new HookInspection(List.of(printing, failing),
				Optional.empty()), launcher, fixture.workspace, trial, trialHome, fixture.scratch, System::nanoTime,
				HookCheck.OutputSource.OWNED_PIPES);

			requireThat(result.report().differences(), "differences").isEqualTo(List.of(
				new HookReport.HookDifference("The printing hook", List.of("in-trial"), List.of("in-session"))));
			requireThat(result.failures(), "failures").isEqualTo(List.of("The failing hook exits with status 1 in " +
				"a trial's workspace, and its error output ends with: broken"));
		}
	}

	/**
	 * Skips a case whose platform searches {@code /usr/bin:/bin}, which a Windows host lacks.
	 *
	 * @param platform the platform that the case confines a hook on
	 */
	private static void requireSearchPathOnHost(Platform platform)
	{
		if (!platform.isWindows() && Platform.current().isWindows())
			throw new SkipException("The Linux and macOS launcher's search path /usr/bin:/bin exists only on a " +
				"POSIX host");
	}

	/**
	 * Returns the words that Codex receives from a prepared command line: on Windows, each argument that CAT adds,
	 * up to and including the one that ends Codex's options, is split the way that Windows programs split their
	 * command line; the hook's own arguments and every argument on other platforms are received as they are.
	 *
	 * @param platform the platform that the command starts on
	 * @param command  the prepared command
	 * @return the received words
	 */
	private static List<String> received(Platform platform, List<String> command)
	{
		if (!platform.isWindows())
			return command;
		int separator = command.indexOf(CommandLineArguments.quote("--"));
		requireThat(separator, "separator").isNotNegative();
		List<String> words = new ArrayList<>(command);
		for (int i = 1; i <= separator; ++i)
			words.set(i, unquoted(command.get(i)));
		return words;
	}

	/**
	 * Splits one quoted argument the way that Windows programs split their command line: the outer quotes group the
	 * word, backslashes before a quote escape it in pairs, and other backslashes are plain characters.
	 *
	 * @param argument a quoted argument
	 * @return the word that the program receives
	 */
	private static String unquoted(String argument)
	{
		requireThat(argument, "argument").startsWith("\"").endsWith("\"");
		String inner = argument.substring(1, argument.length() - 1);
		StringBuilder word = new StringBuilder();
		int backslashes = 0;
		for (int i = 0; i < inner.length(); ++i)
		{
			char c = inner.charAt(i);
			if (c == '\\')
			{
				++backslashes;
				continue;
			}
			if (c == '"')
			{
				requireThat(backslashes % 2, "unescapedQuote").isEqualTo(1);
				word.repeat('\\', backslashes / 2);
			}
			else
				word.repeat('\\', backslashes);
			word.append(c);
			backslashes = 0;
		}
		requireThat(backslashes % 2, "trailingBackslashes").isEqualTo(0);
		return word.repeat('\\', backslashes / 2).toString();
	}

	/**
	 * Returns the access mode of every filesystem entry of the hook's sandbox state.
	 *
	 * @param builder the prepared hook builder
	 * @return the access modes
	 */
	private static List<String> accesses(ProcessBuilder builder)
	{
		return entries(builder).stream().map(entry -> entry.path("access").asString()).toList();
	}

	/**
	 * Returns the network permission of the hook's sandbox state.
	 *
	 * @param builder the prepared hook builder
	 * @return the permission
	 */
	private static String network(ProcessBuilder builder)
	{
		List<String> command = builder.command();
		Platform platform = Platform.LINUX_X64;
		if (command.contains(CommandLineArguments.quote("--")))
			platform = Platform.WINDOWS_X64;
		return JSON.readTree(received(platform, command).get(3)).path("permissionProfile").path("network").asString();
	}

	/**
	 * Returns the paths with one access mode in the hook's sandbox state.
	 *
	 * @param builder the prepared hook builder
	 * @param access  the access mode
	 * @return the paths, in the state's order
	 */
	private static List<String> accessiblePaths(ProcessBuilder builder, String access)
	{
		return entries(builder).stream().filter(entry -> entry.path("access").asString().equals(access) &&
			entry.path("path").path("type").asString().equals("path")).
			map(entry -> entry.path("path").path("path").asString()).toList();
	}

	/**
	 * Returns the paths that the hook's sandbox state denies reading.
	 *
	 * @param builder the prepared hook builder
	 * @return the denied paths
	 */
	private static List<String> deniedPaths(ProcessBuilder builder)
	{
		return entries(builder).stream().filter(entry -> entry.path("access").asString().equals("deny")).
			map(entry -> entry.path("path").path("path").asString()).toList();
	}

	/**
	 * Returns every filesystem entry of the hook's sandbox state.
	 *
	 * @param builder the prepared hook builder
	 * @return the entries
	 */
	private static List<JsonNode> entries(ProcessBuilder builder)
	{
		List<String> command = builder.command();
		Platform platform = Platform.LINUX_X64;
		if (command.contains(CommandLineArguments.quote("--")))
			platform = Platform.WINDOWS_X64;
		JsonNode state = JSON.readTree(received(platform, command).get(3));
		List<JsonNode> entries = new ArrayList<>();
		for (JsonNode entry : state.path("permissionProfile").path("file_system").path("entries"))
			entries.add(entry);
		return entries;
	}

	/**
	 * The comparison folder, its workspace, a Codex executable outside the owner's writable folders and a folder that
	 * the owner may be denied.
	 */
	private static final class Fixture
	{
		private final Path scratch;
		private final Path workspace;
		private final Path codex;
		private final Path denied;
		private final Path system;

		/**
		 * Creates the folders and the executable.
		 *
		 * @param cleanup the scope that removes them
		 * @throws IOException if a file cannot be created
		 */
		Fixture(TemporaryDirectories cleanup) throws IOException
		{
			Path root = cleanup.add(Files.createTempDirectory("codex-hook-process-")).toRealPath();
			scratch = Files.createDirectories(root.resolve("comparison"));
			workspace = Files.createDirectories(scratch.resolve("production"));
			codex = Files.createFile(Files.createDirectories(root.resolve("codex")).resolve("codex.exe"));
			denied = Files.createDirectories(root.resolve("denied"));
			system = Files.createDirectories(root.resolve("system"));
		}

		/**
		 * Creates a folder that holds a link named {@code codex} to an executable outside that folder.
		 *
		 * @return the link
		 * @throws IOException if the files cannot be created
		 */
		Path linkToCodex() throws IOException
		{
			Path program = Files.createFile(codex.resolveSibling("codex"));
			requireThat(program.toFile().setExecutable(true), "setExecutable").isTrue();
			Path links = Files.createDirectory(scratch.resolveSibling("links"));
			return Files.createSymbolicLink(links.resolve("codex"), program);
		}

		/**
		 * Returns an owner policy that may write the comparison folder and the folder that holds a link.
		 *
		 * @param link the link
		 * @return the policy
		 */
		ParentPolicy policyWithLinks(Path link)
		{
			return new ParentPolicy(true, List.of(scratch, link.getParent()), List.of(), List.of(), List.of(),
				HostAccess.NONE, false, List.of());
		}

		/**
		 * Returns a builder for the hook in the workspace.
		 *
		 * @return the builder
		 */
		ProcessBuilder builder()
		{
			return new ProcessBuilder(HOOK).directory(workspace.toFile());
		}

		/**
		 * Returns an owner policy that may write the comparison folder.
		 *
		 * @param readDenials the paths that the owner may not read
		 * @return the policy
		 */
		ParentPolicy policy(List<Path> readDenials)
		{
			return new ParentPolicy(true, List.of(scratch), List.of(), readDenials, List.of(), HostAccess.NONE, false,
				List.of());
		}

		/**
		 * Returns the sandbox that starts from the fixture's executable.
		 *
		 * @param platform  the host platform
		 * @param selection the owner's Windows sandbox selection
		 * @return the sandbox
		 */
		CodexHookProcess.Sandbox sandbox(Platform platform, Map<String, String> selection)
		{
			return new CodexHookProcess.Sandbox(platform, codex, selection, CodexSystemFolder.at(system));
		}
	}
}
