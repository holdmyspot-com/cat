package com.holdmyspot.cat.claude.policy.test;

import com.holdmyspot.cat.claude.policy.ClaudePolicyReader;
import com.holdmyspot.cat.claude.policy.ClaudePolicyReading;
import com.holdmyspot.cat.claude.policy.ClaudeSession;
import com.holdmyspot.cat.claude.runner.ClaudeRequestServerCli;
import com.holdmyspot.cat.common.Platform;
import com.holdmyspot.cat.common.runner.launcher.ChildBound;
import com.holdmyspot.cat.common.runner.login.KeyringReach;
import com.holdmyspot.cat.common.runner.policy.HostAccess;
import com.holdmyspot.cat.common.runner.policy.ParentPolicy;
import com.holdmyspot.cat.common.runner.policy.PolicyRefusal;
import com.holdmyspot.cat.common.runner.policy.SessionRefusedException;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.testng.SkipException;
import org.testng.annotations.Test;

import static com.holdmyspot.cat.claude.policy.test.ClaudeSessionFixture.json;
import static com.holdmyspot.cat.claude.policy.test.ClaudeSessionFixture.rule;
import static com.holdmyspot.cat.claude.policy.test.ClaudeSessionFixture.write;
import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static org.testng.Assert.expectThrows;

/**
 * Tests that CAT reads a Claude Code session's sandbox policy from its command line and settings as Claude Code
 * applies them, and refuses each source that it cannot read safely.
 */
public final class ClaudePolicyReaderTest
{
	/**
	 * The start of each refusal that the user sees.
	 */
	private static final String REFUSAL = "CAT cannot start the session: it cannot read this Claude Code session's " +
		"sandbox policy safely: ";
	/**
	 * User settings that enable the sandbox and nothing else.
	 */
	private static final String ENABLED = """
		{"sandbox": {"enabled": true}}""";
	/**
	 * Settings that turn the sandbox off and nothing else.
	 */
	private static final String OFF = """
		{"sandbox": {"enabled": false}}""";
	/**
	 * The variable through which Claude Code hands a restart of itself the state of its sandbox.
	 */
	private static final String HOLD = "CLAUDE_CODE_RELAUNCH_SANDBOX_HOLD";

	/**
	 * Creates the test.
	 */
	public ClaudePolicyReaderTest()
	{
	}

	/**
	 * Returns settings that let commands write a folder.
	 *
	 * @param folder the folder
	 * @return the settings as JSON
	 */
	private static String allowWrite(Path folder)
	{
		return """
			{"sandbox": {"filesystem": {"allowWrite": ["%s"]}}}""".formatted(json(folder));
	}

	/**
	 * Verifies that a session without sandbox settings, or with the sandbox turned off, is an unsandboxed parent.
	 *
	 * @throws IOException   if the fixture cannot be created
	 * @throws PolicyRefusal if the policy is refused
	 */
	@Test
	public void disabledSandboxIsUnsandboxed() throws IOException, PolicyRefusal
	{
		// Requirement: R-I11, R-I43
		try (ClaudeSessionFixture fixture = new ClaudeSessionFixture())
		{
			requireThat(fixture.policy().sandboxed(), "sandboxedWithoutSettings").isFalse();
			fixture.userSettings(ENABLED);
			requireThat(fixture.policy().sandboxed(), "sandboxedWhenEnabled").isTrue();
			fixture.localSettings("""
				{"sandbox": {"enabled": false}}""");
			requireThat(fixture.policy(), "policy").isEqualTo(ParentPolicy.UNSANDBOXED);
		}
	}

	/**
	 * Verifies that a session on native Windows whose settings leave Claude Code's sandbox off is an unsandboxed
	 * parent, and that one whose settings turn it on is refused, because CAT cannot read Claude Code's Windows sandbox,
	 * while the same settings on Linux and macOS give a sandboxed parent.
	 *
	 * @throws IOException   if the fixture cannot be created
	 * @throws PolicyRefusal if the policy is refused
	 */
	@Test
	public void nativeWindowsSandboxIsRefused() throws IOException, PolicyRefusal
	{
		// Requirement: R-I42, R-I112
		try (ClaudeSessionFixture fixture = new ClaudeSessionFixture())
		{
			fixture.userSettings("""
				{"sandbox": {"enabled": false}}""");
			for (Platform platform : List.of(Platform.WINDOWS_X64, Platform.WINDOWS_ARM64))
			{
				requireThat(fixture.reader(platform).read(fixture.session()).policy(), "policy").
					withContext(platform, "platform").isEqualTo(ParentPolicy.UNSANDBOXED);
			}
			fixture.userSettings(ENABLED);
			for (Platform platform : Platform.values())
			{
				if (platform.isWindows())
				{
					PolicyRefusal refusal = expectThrows(PolicyRefusal.class,
						() -> fixture.reader(platform).read(fixture.session()));
					requireThat(refusal.messageFor(ClaudePolicyReader.HARNESS_NAME), "message").
						withContext(platform, "platform").contains("Windows sandbox").contains("WSL2");
				}
				else
				{
					ParentPolicy policy = fixture.reader(platform).read(fixture.session()).policy();
					requireThat(policy.sandboxed(), "sandboxed").withContext(platform, "platform").isTrue();
				}
			}
		}
	}

	/**
	 * Verifies that the managed {@code sandbox.enabledPlatforms} turns Claude Code's sandbox off on each platform that
	 * it leaves out, so that a native Windows session whose managed list leaves out Windows is an unsandboxed parent
	 * rather than refused, while a list that Claude Code may not read, a managed source that may rank first and sets no
	 * list, or a list outside the managed settings leaves the sandbox on.
	 *
	 * @throws IOException   if the fixture cannot be created
	 * @throws PolicyRefusal if the policy is refused
	 */
	@Test
	public void managedPlatformListTurnsSandboxOff() throws IOException, PolicyRefusal
	{
		// Requirement: R-I112
		try (ClaudeSessionFixture fixture = new ClaudeSessionFixture())
		{
			fixture.userSettings(ENABLED);
			Path managedFile = fixture.managed.resolve("managed-settings.json");

			write(managedFile, """
				{"sandbox": {"enabledPlatforms": ["linux", "macos"]}}""");
			requireThat(fixture.reader(Platform.WINDOWS_X64).read(fixture.session()).policy(), "windowsLeftOut").
				isEqualTo(ParentPolicy.UNSANDBOXED);
			requireThat(fixture.reader(Platform.LINUX_X64).read(fixture.session()).policy().sandboxed(),
				"linuxListed").isTrue();
			requireThat(fixture.reader(Platform.MACOS_ARM64).read(fixture.session()).policy().sandboxed(),
				"macosListed").isTrue();

			write(managedFile, """
				{"sandbox": {"enabledPlatforms": ["windows"]}}""");
			expectThrows(PolicyRefusal.class, () -> fixture.reader(Platform.WINDOWS_X64).read(fixture.session()));
			requireThat(fixture.reader(Platform.LINUX_X64).read(fixture.session()).policy(), "linuxLeftOut").
				isEqualTo(ParentPolicy.UNSANDBOXED);
			requireThat(fixture.reader(Platform.MACOS_ARM64).read(fixture.session()).policy(), "macosLeftOut").
				isEqualTo(ParentPolicy.UNSANDBOXED);

			write(managedFile, """
				{"sandbox": {"enabledPlatforms": []}}""");
			for (Platform platform : List.of(Platform.WINDOWS_X64, Platform.LINUX_X64, Platform.MACOS_ARM64))
			{
				requireThat(fixture.reader(platform).read(fixture.session()).policy(), "emptyList").
					withContext(platform, "platform").isEqualTo(ParentPolicy.UNSANDBOXED);
			}

			write(managedFile, """
				{"sandbox": {"enabledPlatforms": ["wsl"]}}""");
			requireThat(fixture.reader(Platform.LINUX_X64).read(fixture.session()).policy().sandboxed(),
				"wslListed").isTrue();

			write(managedFile, """
				{"sandbox": {"enabledPlatforms": "linux"}}""");
			expectThrows(PolicyRefusal.class, () -> fixture.reader(Platform.WINDOWS_X64).read(fixture.session()));

			write(managedFile, """
				{"sandbox": {"enabledPlatforms": ["linux"]}}""");
			Path dropIn = write(fixture.managed.resolve("managed-settings.d/10-windows.json"), """
				{"sandbox": {"enabledPlatforms": ["windows"]}}""");
			expectThrows(PolicyRefusal.class, () -> fixture.reader(Platform.WINDOWS_X64).read(fixture.session()));
			Files.delete(dropIn);

			Path remote = write(fixture.configuration.resolve("remote-settings.json"), "{}");
			expectThrows(PolicyRefusal.class, () -> fixture.reader(Platform.WINDOWS_X64).read(fixture.session()));
			Files.delete(remote);
			Files.delete(managedFile);

			fixture.userSettings("""
				{"sandbox": {"enabled": true, "enabledPlatforms": ["linux"]}}""");
			expectThrows(PolicyRefusal.class, () -> fixture.reader(Platform.WINDOWS_X64).read(fixture.session()));
		}
	}

	/**
	 * Verifies that the user's {@code sandbox.enabled: true} keeps the sandbox on although the local and project
	 * settings turn it off, while the managed settings or {@code --settings} forbid unsandboxed commands and neither
	 * sets {@code sandbox.enabled}, and that the local settings decide otherwise.
	 *
	 * @throws IOException   if the fixture cannot be created
	 * @throws PolicyRefusal if the policy is refused
	 */
	@Test
	public void userEnableOutranksLocalWhenForbidden() throws IOException, PolicyRefusal
	{
		// Requirement: R-I112
		try (ClaudeSessionFixture fixture = new ClaudeSessionFixture())
		{
			fixture.userSettings(ENABLED);
			fixture.localSettings(OFF);
			fixture.projectSettings(OFF);
			requireThat(fixture.policy(), "notForbidden").isEqualTo(ParentPolicy.UNSANDBOXED);

			Path managedFile = write(fixture.managed.resolve("managed-settings.json"), """
				{"sandbox": {"allowUnsandboxedCommands": false}}""");
			requireThat(fixture.policy().sandboxed(), "managedForbids").isTrue();
			write(managedFile, """
				{"sandbox": {"network": {"allowManagedDomainsOnly": true}}}""");
			requireThat(fixture.policy().sandboxed(), "managedDomainsOnly").isTrue();
			write(managedFile, """
				{"sandbox": {"enabled": false, "allowUnsandboxedCommands": false}}""");
			requireThat(fixture.policy(), "managedTurnsOff").isEqualTo(ParentPolicy.UNSANDBOXED);
			Files.delete(managedFile);

			fixture.arguments.addAll(List.of("--settings", """
				{"sandbox": {"allowUnsandboxedCommands": false}}"""));
			requireThat(fixture.policy().sandboxed(), "flagForbids").isTrue();
			fixture.arguments.addAll(List.of("--setting-sources", "project,local"));
			requireThat(fixture.policy(), "userNotLoaded").isEqualTo(ParentPolicy.UNSANDBOXED);
			fixture.arguments.clear();
			fixture.arguments.addAll(List.of("--settings", """
				{"sandbox": {"enabled": false, "allowUnsandboxedCommands": false}}"""));
			requireThat(fixture.policy(), "flagTurnsOff").isEqualTo(ParentPolicy.UNSANDBOXED);
		}
	}

	/**
	 * Verifies that a session whose process started with a relaunch hold that may keep Claude Code's sandbox on is
	 * refused while its settings turn the sandbox off, because whether the hold applies depends on a switch that Claude
	 * Code's servers set, and that the reader asks the process's environment for that one variable only.
	 *
	 * @throws IOException   if the fixture cannot be created
	 * @throws PolicyRefusal if the policy is refused
	 */
	@Test
	public void relaunchHoldIsRefused() throws IOException, PolicyRefusal
	{
		// Requirement: R-I112
		try (ClaudeSessionFixture fixture = new ClaudeSessionFixture())
		{
			fixture.userSettings(OFF);
			fixture.environment = Map.of(HOLD, "on,isStrict,isRequired");
			requireThat(fixture.refusal(), "refusal").startsWith(REFUSAL).contains(HOLD);
			requireThat(fixture.requestedVariables, "requestedVariables").isEqualTo(Set.of(HOLD));
			requireThat(expectThrows(PolicyRefusal.class,
				() -> fixture.reader(Platform.WINDOWS_X64).read(fixture.session())).messageFor(
				ClaudePolicyReader.HARNESS_NAME), "windows").contains(HOLD);

			fixture.environment = Map.of(HOLD, "on,isOnLeftToSettings");
			requireThat(fixture.policy(), "leftToSettings").isEqualTo(ParentPolicy.UNSANDBOXED);
			fixture.environment = Map.of(HOLD, "");
			requireThat(fixture.policy(), "emptyHold").isEqualTo(ParentPolicy.UNSANDBOXED);
			fixture.environment = Map.of("OTHER", "on");
			requireThat(fixture.policy(), "noHold").isEqualTo(ParentPolicy.UNSANDBOXED);

			fixture.environment = Map.of(HOLD, "on");
			fixture.userSettings(ENABLED);
			requireThat(fixture.policy().sandboxed(), "settingsTurnOn").isTrue();
			fixture.userSettings(OFF);
			Path managedFile = write(fixture.managed.resolve("managed-settings.json"), """
				{"sandbox": {"enabled": false}}""");
			requireThat(fixture.policy(), "managedTurnsOff").isEqualTo(ParentPolicy.UNSANDBOXED);
			write(managedFile, """
				{"sandbox": {"enabledPlatforms": ["macos"]}}""");
			requireThat(fixture.policy(), "platformLeftOut").isEqualTo(ParentPolicy.UNSANDBOXED);
			Files.delete(managedFile);
			fixture.arguments.addAll(List.of("--settings", """
				{"sandbox": {"enabled": false}}"""));
			requireThat(fixture.policy(), "flagTurnsOff").isEqualTo(ParentPolicy.UNSANDBOXED);
		}
	}

	/**
	 * Verifies that a session whose process's starting environment the operating system does not report is refused
	 * while its settings turn the sandbox off on a platform where the sandbox may run, because CAT cannot tell whether
	 * the process started with a relaunch hold that keeps the sandbox on, and that managed settings, {@code --settings}
	 * or a platform that the managed settings leave out still decide such a session.
	 *
	 * @throws IOException   if the fixture cannot be created
	 * @throws PolicyRefusal if the policy is refused
	 */
	@Test
	public void unreportedEnvironmentIsRefused() throws IOException, PolicyRefusal
	{
		// Requirement: R-I112
		try (ClaudeSessionFixture fixture = new ClaudeSessionFixture())
		{
			fixture.userSettings(OFF);
			fixture.environment = null;
			requireThat(fixture.refusal(), "refusal").startsWith(REFUSAL).contains(HOLD).
				contains("Start a new Claude Code session");
			requireThat(expectThrows(PolicyRefusal.class,
				() -> fixture.reader(Platform.WINDOWS_X64).read(fixture.session())).messageFor(
				ClaudePolicyReader.HARNESS_NAME), "windows").contains(HOLD);

			Path managedFile = write(fixture.managed.resolve("managed-settings.json"), """
				{"sandbox": {"enabled": false}}""");
			requireThat(fixture.policy(), "managedTurnsOff").isEqualTo(ParentPolicy.UNSANDBOXED);
			write(managedFile, """
				{"sandbox": {"enabledPlatforms": ["macos"]}}""");
			requireThat(fixture.policy(), "platformLeftOut").isEqualTo(ParentPolicy.UNSANDBOXED);
			Files.delete(managedFile);
			fixture.arguments.addAll(List.of("--settings", OFF));
			requireThat(fixture.policy(), "flagTurnsOff").isEqualTo(ParentPolicy.UNSANDBOXED);
			fixture.arguments.clear();
			fixture.userSettings(ENABLED);
			requireThat(fixture.policy().sandboxed(), "settingsTurnOn").isTrue();
		}
	}

	/**
	 * Verifies that the options that the reading of where a session's sandbox lets commands write takes from the
	 * session's process say whether the process started with a relaunch hold that may keep the sandbox on.
	 *
	 * @throws IOException   if the fixture cannot be created
	 * @throws PolicyRefusal if the process cannot be read
	 */
	@Test
	public void launchReportsRelaunchHold() throws IOException, PolicyRefusal
	{
		// Requirement: R-I112
		try (ClaudeSessionFixture fixture = new ClaudeSessionFixture())
		{
			ClaudePolicyReader reader = fixture.reader();
			requireThat(reader.readLaunch(fixture.session()).sandboxMayBeHeld(), "noHold").isFalse();
			fixture.environment = null;
			requireThat(reader.readLaunch(fixture.session()).sandboxMayBeHeld(), "unreported").isTrue();
			fixture.environment = Map.of(HOLD, "on,isAutoAllowOff");
			requireThat(reader.readLaunch(fixture.session()).sandboxMayBeHeld(), "held").isTrue();
			fixture.environment = Map.of(HOLD, "on,isOnLeftToSettings");
			requireThat(reader.readLaunch(fixture.session()).sandboxMayBeHeld(), "leftToSettings").isFalse();
		}
	}

	/**
	 * Verifies that a setting that more than one layer gives takes the value of the layer that Claude Code ranks
	 * highest: managed settings, whose later drop-in files override earlier ones, then {@code --settings}, then
	 * local, project and user settings.
	 *
	 * @throws IOException   if the fixture cannot be created
	 * @throws PolicyRefusal if the policy is refused
	 */
	@Test
	public void higherLayerSettingWins() throws IOException, PolicyRefusal
	{
		// Requirement: R-I11
		try (ClaudeSessionFixture fixture = new ClaudeSessionFixture())
		{
			String bind = """
				{"sandbox": {"enabled": true, "network": {"allowLocalBinding": true}}}""";
			String noBind = """
				{"sandbox": {"network": {"allowLocalBinding": false}}}""";
			fixture.userSettings(bind);
			requireThat(fixture.policy().allowLocalBinding(), "user").isTrue();
			fixture.projectSettings(noBind);
			requireThat(fixture.policy().allowLocalBinding(), "project").isFalse();
			fixture.localSettings(bind);
			requireThat(fixture.policy().allowLocalBinding(), "local").isTrue();
			Path flagFile = write(fixture.root.resolve("flag/settings.json"), noBind);
			fixture.arguments.addAll(List.of("--settings", flagFile.toString()));
			requireThat(fixture.policy().allowLocalBinding(), "flag").isFalse();
			write(fixture.managed.resolve("managed-settings.json"), bind);
			requireThat(fixture.policy().allowLocalBinding(), "managed").isTrue();
			write(fixture.managed.resolve("managed-settings.d/20-late.json"), noBind);
			write(fixture.managed.resolve("managed-settings.d/10-early.json"), bind);
			requireThat(fixture.policy().allowLocalBinding(), "dropIn").isFalse();
		}
	}

	/**
	 * Verifies that a sandboxed Claude Code session on macOS reaches the Keychain whatever its network settings say,
	 * with or without {@code sandbox.network.allowedDomains}, because Claude Code's Seatbelt profile lets commands
	 * reach the Keychain's service, and that the same settings on native Windows are refused, because CAT cannot read
	 * Claude Code's Windows sandbox.
	 *
	 * @throws IOException   if the fixture cannot be created
	 * @throws PolicyRefusal if the policy is refused
	 */
	@Test
	public void sandboxedMacosSessionReachesKeychain() throws IOException, PolicyRefusal
	{
		// Requirement: R-I19
		List<String> networks = List.of("""
			{"sandbox": {"enabled": true}}""", """
			{"sandbox": {"enabled": true, "network": {"allowedDomains": ["api.anthropic.com"]}}}""", """
			{"sandbox": {"enabled": true, "network": {"allowAllUnixSockets": false}}}""");
		try (ClaudeSessionFixture fixture = new ClaudeSessionFixture())
		{
			for (Platform platform : List.of(Platform.MACOS_ARM64, Platform.MACOS_X64))
			{
				for (String settings : networks)
				{
					fixture.userSettings(settings);
					ParentPolicy policy = fixture.reader(platform).read(fixture.session()).policy();
					requireThat(policy.sandboxed(), "sandboxed").withContext(platform, "platform").
						withContext(settings, "settings").isTrue();
					requireThat(policy.allowLocalServices(), "allowLocalServices").withContext(platform, "platform").
						withContext(settings, "settings").isTrue();
					requireThat(KeyringReach.unreachable(policy, platform, Map.of()).isEmpty(), "reachesKeychain").
						withContext(platform, "platform").withContext(settings, "settings").isTrue();
				}
			}
			fixture.userSettings(networks.get(0));
			expectThrows(PolicyRefusal.class, () -> fixture.reader(Platform.WINDOWS_X64).read(fixture.session()));
		}
	}

	/**
	 * Verifies that a sandboxed Claude Code session's commands may reach the operating system's local services, such as
	 * the session bus, on Linux only when {@code sandbox.network.allowAllUnixSockets} is true, and that project settings
	 * cannot turn it on where they cannot turn on {@code allowLocalBinding}.
	 *
	 * @throws IOException   if the fixture cannot be created
	 * @throws PolicyRefusal if the policy is refused
	 */
	@Test
	public void localServicesNeedAllUnixSockets() throws IOException, PolicyRefusal
	{
		// Requirement: R-I19
		try (ClaudeSessionFixture fixture = new ClaudeSessionFixture())
		{
			fixture.userSettings("""
				{"sandbox": {"enabled": true}}""");
			requireThat(fixture.policy().allowLocalServices(), "unset").isFalse();
			fixture.userSettings("""
				{"sandbox": {"enabled": true, "network": {"allowAllUnixSockets": false}}}""");
			requireThat(fixture.policy().allowLocalServices(), "false").isFalse();
			fixture.userSettings("""
				{"sandbox": {"enabled": true, "network": {"allowAllUnixSockets": true}}}""");
			ParentPolicy reaching = fixture.policy();
			requireThat(reaching.allowLocalServices(), "true").isTrue();
			Path bus = fixture.root.resolve("run/user/bus");
			requireThat(KeyringReach.unreachable(reaching, Platform.detect("Linux", "amd64"),
				Map.of(KeyringReach.BUS_ADDRESS_VARIABLE, "unix:path=" + bus)).isEmpty(), "reachesKeyring").
				isTrue();
			fixture.userSettings("""
				{"sandbox": {"enabled": true}}""");
			fixture.projectSettings("""
				{"sandbox": {"network": {"allowAllUnixSockets": true}}}""");
			requireThat(fixture.policy().allowLocalServices(), "project").isTrue();
			write(fixture.managed.resolve("managed-settings.json"), """
				{"sandbox": {"allowUnsandboxedCommands": false}}""");
			requireThat(fixture.policy().allowLocalServices(), "restrictedProject").isFalse();
		}
	}

	/**
	 * Verifies that the sandbox's lists merge across every layer: managed settings and their drop-in files, the file
	 * of {@code --settings}, and the local, project and user settings.
	 *
	 * @throws IOException   if the fixture cannot be created
	 * @throws PolicyRefusal if the policy is refused
	 */
	@Test
	public void sandboxListsMergeAcrossLayers() throws IOException, PolicyRefusal
	{
		// Requirement: R-I11
		try (ClaudeSessionFixture fixture = new ClaudeSessionFixture())
		{
			Path root = fixture.root;
			fixture.userSettings("""
				{"sandbox": {"enabled": true, "filesystem": {"allowWrite": ["%s"]},
				  "network": {"allowedDomains": ["user.example.com"]}}}""".formatted(json(root.resolve("w-user"))));
			fixture.projectSettings(allowWrite(root.resolve("w-project")));
			fixture.localSettings(allowWrite(root.resolve("w-local")));
			Path flagFile = write(root.resolve("flag/settings.json"), allowWrite(root.resolve("w-flag")));
			fixture.arguments.addAll(List.of("--settings", flagFile.toString()));
			write(fixture.managed.resolve("managed-settings.json"), """
				{"sandbox": {"filesystem": {"allowWrite": ["%s"]},
				  "network": {"allowedDomains": ["*.managed.example.com"]}}}""".formatted(json(root.resolve("w-managed"))));
			write(fixture.managed.resolve("managed-settings.d/10-drop-in.json"),
				allowWrite(root.resolve("w-drop-in")));

			ParentPolicy policy = fixture.policy();
			requireThat(policy.writeRoots(), "writeRoots").containsAll(List.of(fixture.project,
				root.resolve("w-user"), root.resolve("w-project"), root.resolve("w-local"), root.resolve("w-flag"),
				root.resolve("w-managed"), root.resolve("w-drop-in")));
			requireThat(policy.hosts().allows("user.example.com"), "userHost").isTrue();
			requireThat(policy.hosts().allows("api.managed.example.com"), "managedHost").isTrue();
			requireThat(policy.hosts().allows("other.example.com"), "otherHost").isFalse();
		}
	}

	/**
	 * Verifies that settings that {@code --settings} gives as JSON apply like a settings file.
	 *
	 * @throws IOException   if the fixture cannot be created
	 * @throws PolicyRefusal if the policy is refused
	 */
	@Test
	public void inlineSettingsApply() throws IOException, PolicyRefusal
	{
		// Requirement: R-I11
		try (ClaudeSessionFixture fixture = new ClaudeSessionFixture())
		{
			Path folder = fixture.root.resolve("w-inline");
			fixture.arguments.addAll(List.of("-p", "a prompt", "--settings", """
				{"sandbox": {"enabled": true, "filesystem": {"allowWrite": ["%s"]}}}""".formatted(json(folder)),
				"--output-format", "text"));
			requireThat(fixture.policy().writeRoots(), "writeRoots").contains(folder);
		}
	}

	/**
	 * Verifies that {@code --setting-sources user} keeps the user's settings and drops the project's.
	 *
	 * @throws IOException   if the fixture cannot be created
	 * @throws PolicyRefusal if the policy is refused
	 */
	@Test
	public void settingSourcesUserDropsProject() throws IOException, PolicyRefusal
	{
		// Requirement: R-I11
		try (ClaudeSessionFixture fixture = new ClaudeSessionFixture())
		{
			Path root = fixture.root;
			fixture.userSettings("""
				{"sandbox": {"enabled": true, "filesystem": {"allowWrite": ["%s"]}}}""".formatted(
				json(root.resolve("w-user"))));
			fixture.projectSettings(allowWrite(root.resolve("w-project")));
			fixture.localSettings(allowWrite(root.resolve("w-local")));
			fixture.arguments.addAll(List.of("--setting-sources", "user"));

			ParentPolicy policy = fixture.policy();
			requireThat(policy.writeRoots(), "writeRoots").contains(root.resolve("w-user"));
			requireThat(policy.writeRoots(), "writeRoots").doesNotContain(root.resolve("w-project"));
			requireThat(policy.writeRoots(), "writeRoots").doesNotContain(root.resolve("w-local"));
		}
	}

	/**
	 * Verifies that {@code --add-dir} takes every following folder up to the next option, and that each lets
	 * commands write it.
	 *
	 * @throws IOException   if the fixture cannot be created
	 * @throws PolicyRefusal if the policy is refused
	 */
	@Test
	public void addDirTakesEveryFolder() throws IOException, PolicyRefusal
	{
		// Requirement: R-I11
		try (ClaudeSessionFixture fixture = new ClaudeSessionFixture())
		{
			fixture.userSettings(ENABLED);
			Path first = fixture.root.resolve("first");
			fixture.arguments.addAll(List.of("--add-dir", first.toString(), "../second", "--unknown-after"));
			requireThat(fixture.refusal(), "refusal").contains("--unknown-after");

			fixture.arguments.removeLast();
			fixture.arguments.add("-c");
			ParentPolicy policy = fixture.policy();
			requireThat(policy.writeRoots(), "writeRoots").containsAll(List.of(first,
				fixture.root.resolve("second")));
		}
	}

	/**
	 * Verifies that an entry that spells a path that the file system cannot name, such as a name with a character that
	 * Windows does not allow in a path, neither grants nor denies a folder, and does not stop the reading of the
	 * other entries. No file has such a name, so the entry names no file that a command could write.
	 *
	 * @throws IOException   if the fixture cannot be created
	 * @throws PolicyRefusal if the policy is refused
	 */
	@Test
	public void entryThatIsNotAPathNamesNothing() throws IOException, PolicyRefusal
	{
		// Requirement: R-I11
		try (ClaudeSessionFixture fixture = new ClaudeSessionFixture())
		{
			Path granted = fixture.root.resolve("granted");
			Path denied = fixture.root.resolve("denied");
			// The character that no file system accepts in a name, as a JSON string escapes it
			String notAPath = json(fixture.root) + "/broken\\u0000name";
			fixture.userSettings("""
				{"sandbox": {"enabled": true, "filesystem": {"allowWrite": ["%s", "%s"],
				  "denyWrite": ["%s", "%s"]}},
				  "permissions": {"additionalDirectories": ["%s"], "allow": ["Edit(%s)"], "deny": ["Edit(%s)"]}}""".
				formatted(notAPath, json(granted), notAPath, json(denied), notAPath, notAPath, notAPath));
			fixture.arguments.addAll(List.of("--add-dir", "broken\0name"));

			ParentPolicy policy = fixture.policy();

			requireThat(policy.sandboxed(), "sandboxed").isTrue();
			requireThat(policy.writeRoots(), "writeRoots").contains(granted);
			requireThat(policy.writeDenials(), "writeDenials").contains(denied);
		}
	}

	/**
	 * Verifies that a denied pattern that the file system cannot match denies the folder that its literal part names,
	 * because CAT cannot tell which files the release means by it.
	 *
	 * @throws IOException   if the fixture cannot be created
	 * @throws PolicyRefusal if the policy is refused
	 */
	@Test
	public void unmatchablePatternDeniesItsFolder() throws IOException, PolicyRefusal
	{
		// Requirement: R-I11
		// Requirement: R-I27
		try (ClaudeSessionFixture fixture = new ClaudeSessionFixture())
		{
			Path folder = fixture.root.resolve("folder");
			String unterminated = json(folder) + "/name[";
			fixture.userSettings("""
				{"sandbox": {"enabled": true, "filesystem": {"denyWrite": ["%s"]}}}""".formatted(unterminated));
			Files.createDirectories(folder);

			ParentPolicy policy = fixture.policy();

			requireThat(policy.writeDenials(), "writeDenials").contains(folder);
		}
	}

	/**
	 * Verifies that a settings file named by {@code --settings} whose name is not a path is refused as a file that does
	 * not exist.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void settingsOptionThatIsNotAPathIsRefused() throws IOException
	{
		// Requirement: R-I11
		try (ClaudeSessionFixture fixture = new ClaudeSessionFixture())
		{
			fixture.userSettings(ENABLED);
			fixture.arguments.addAll(List.of("--settings", "broken\0name"));

			requireThat(fixture.refusal(), "refusal").contains("--settings").contains("does not exist");
		}
	}

	/**
	 * Verifies that {@code Read(...)} deny rules of the settings and of {@code --disallowedTools} deny reads, in each
	 * spelling of a rule's path.
	 *
	 * @throws IOException   if the fixture cannot be created
	 * @throws PolicyRefusal if the policy is refused
	 */
	@Test
	public void readDenyRulesDenyReads() throws IOException, PolicyRefusal
	{
		// Requirement: R-I11
		try (ClaudeSessionFixture fixture = new ClaudeSessionFixture())
		{
			Path secret = write(fixture.project.resolve("deep/er/.env"), "");
			fixture.userSettings("""
				{"sandbox": {"enabled": true, "filesystem": {"denyRead": ["%s"]}},
				 "permissions": {"deny": ["Read(%s)", "Read(~/keys)", "Read(.env)", "Bash(rm:*)"]}}""".formatted(
				json(fixture.root.resolve("sandbox-denied")), rule(fixture.root.resolve("absolute"))));
			fixture.projectSettings("""
				{"permissions": {"deny": ["Read(./private/**)"]}}""");
			fixture.arguments.addAll(List.of("--disallowedTools", "Read(./cli-denied) Edit(./x)"));

			List<Path> readDenials = fixture.policy().readDenials();
			requireThat(readDenials, "readDenials").containsAll(List.of(fixture.root.resolve("sandbox-denied"),
				fixture.root.resolve("absolute"), fixture.home.resolve("keys"), secret,
				fixture.project.resolve("cli-denied")));
			requireThat(readDenials, "readDenials").doesNotContain(fixture.project);
		}
	}

	/**
	 * Verifies how permission rules for the {@code Edit} and {@code WebFetch} tools map onto the sandbox: an
	 * {@code Edit} allow rule lets commands write its path and a deny rule keeps them from it, a
	 * {@code WebFetch(domain:...)} allow rule lets them reach the host and a deny rule removes every allowed pattern
	 * that may match the host.
	 *
	 * @throws IOException   if the fixture cannot be created
	 * @throws PolicyRefusal if the policy is refused
	 */
	@Test
	public void editAndWebFetchRulesMap() throws IOException, PolicyRefusal
	{
		// Requirement: R-I11
		try (ClaudeSessionFixture fixture = new ClaudeSessionFixture())
		{
			Path editable = fixture.root.resolve("editable");
			fixture.userSettings("""
				{"sandbox": {"enabled": true, "network": {"allowedDomains": ["*.example.com", "example.org"]}},
				 "permissions": {"allow": ["Edit(%s/**)", "WebFetch(domain:fetch.example.net)"],
				   "deny": ["Edit(./generated)", "WebFetch(domain:bad.example.com)"]}}""".formatted(rule(editable)));

			ParentPolicy policy = fixture.policy();
			requireThat(policy.writeRoots(), "writeRoots").contains(editable);
			requireThat(policy.writeDenials(), "writeDenials").contains(fixture.project.resolve("generated"));
			requireThat(policy.hosts().allows("fetch.example.net"), "fetchHost").isTrue();
			requireThat(policy.hosts().allows("example.org"), "allowedHost").isTrue();
			requireThat(policy.hosts().allows("good.example.com"), "overlappingHost").isFalse();
			requireThat(policy.hosts().allows("bad.example.com"), "deniedHost").isFalse();
		}
	}

	/**
	 * Verifies that the allowed domain {@code *}, which lets commands reach every host, gives every host when no
	 * setting denies one, and none of its hosts when a setting denies one, since CAT cannot tell which of them the
	 * denial leaves.
	 *
	 * @throws IOException   if the fixture cannot be created
	 * @throws PolicyRefusal if the policy is refused
	 */
	@Test
	public void everyDomainAllowsEveryHost() throws IOException, PolicyRefusal
	{
		// Requirement: R-I11
		try (ClaudeSessionFixture fixture = new ClaudeSessionFixture())
		{
			fixture.userSettings("""
				{"sandbox": {"enabled": true, "network": {"allowedDomains": ["*", "localhost:2455"]}}}""");
			requireThat(fixture.policy().hosts(), "hosts").isEqualTo(HostAccess.ALL);
		}
		try (ClaudeSessionFixture fixture = new ClaudeSessionFixture())
		{
			fixture.userSettings("""
				{"sandbox": {"enabled": true, "network": {"allowedDomains": ["*", "api.example.com"],
				 "deniedDomains": ["bad.example.com"]}}}""");
			HostAccess hosts = fixture.policy().hosts();
			requireThat(hosts.allows("api.example.com"), "listedHost").isTrue();
			requireThat(hosts.allows("other.example.org"), "otherHost").isFalse();
		}
	}

	/**
	 * Verifies that an allowed domain that limits a host to one port gives no host, since the commands that the policy
	 * bounds reach a host on every port, and that the reading names the entry instead of dropping it unseen. A domain
	 * without a port gives its host.
	 *
	 * @throws IOException   if the fixture cannot be created
	 * @throws PolicyRefusal if the policy is refused
	 */
	@Test
	public void portLimitedDomainGivesNoHost() throws IOException, PolicyRefusal
	{
		// Requirement: R-I11
		try (ClaudeSessionFixture fixture = new ClaudeSessionFixture())
		{
			fixture.userSettings("""
				{"sandbox": {"enabled": true, "network": {"allowedDomains": ["gateway.example:2455", "*.Example.com:8443",
				 "[::1]:443", "api.example.org"]}}}""");

			ClaudePolicyReading reading = fixture.read();

			HostAccess hosts = reading.policy().hosts();
			requireThat(hosts.allows("gateway.example"), "limitedHost").isFalse();
			requireThat(hosts.allows("a.example.com"), "subdomain").isFalse();
			requireThat(hosts.allows("api.example.org"), "unlimitedHost").isTrue();
			requireThat(reading.portLimitedDomains(), "portLimitedDomains").
				isEqualTo(Set.of("gateway.example:2455", "*.Example.com:8443", "[::1]:443"));
		}
	}

	/**
	 * Verifies that an option that Claude Code does not list is refused by its name, and that the refusal names the
	 * Claude Code release whose options CAT knows.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void unknownOptionIsRefusedByName() throws IOException
	{
		// Requirement: R-I11, R-I112
		try (ClaudeSessionFixture fixture = new ClaudeSessionFixture())
		{
			fixture.userSettings(ENABLED);
			fixture.arguments.addAll(List.of("-p", "--no-such-option", "value"));
			String refusal = fixture.refusal();
			requireThat(refusal, "refusal").startsWith(REFUSAL);
			requireThat(refusal, "refusal").contains("--no-such-option");
			requireThat(refusal, "refusal").contains("Claude Code 2.1.337 does not list");
			requireThat(refusal, "refusal").endsWith(".");
		}
	}

	/**
	 * Verifies that a resumed session that was started with the unlisted {@code --reply-on-resume} flag, which a
	 * session's {@code /background} command adds, has its sandbox policy read rather than refused, and that the flag
	 * takes no value.
	 *
	 * @throws IOException   if the fixture cannot be created
	 * @throws PolicyRefusal if the policy is refused
	 */
	@Test
	public void replyOnResumeIsReadAsAFlag() throws IOException, PolicyRefusal
	{
		// Requirement: R-I112
		try (ClaudeSessionFixture fixture = new ClaudeSessionFixture())
		{
			fixture.userSettings(ENABLED);
			fixture.arguments.addAll(List.of("--resume", "session", "--reply-on-resume", "--settings",
				"{\"sandbox\": {\"enabled\": false}}"));
			requireThat(fixture.policy(), "policy").isEqualTo(ParentPolicy.UNSANDBOXED);
		}
	}

	/**
	 * Verifies that the policy keeps commands from writing what Claude Code's sandbox keeps them from writing in the
	 * project folder's ancestors, which no write root holds itself: {@code .mcp.json}, the settings and extensions in
	 * {@code .claude}, and a repository's hooks and configuration.
	 *
	 * @throws IOException   if the fixture cannot be created
	 * @throws PolicyRefusal if the policy is refused
	 */
	@Test
	public void deniesWritesInProjectAncestors() throws IOException, PolicyRefusal
	{
		// Requirement: R-I112
		try (ClaudeSessionFixture fixture = new ClaudeSessionFixture())
		{
			fixture.userSettings(ENABLED);

			ParentPolicy policy = fixture.policy();

			requireThat(policy.writeDenials(), "writeDenials").contains(fixture.project.resolve(".mcp.json")).
				contains(fixture.root.resolve(".mcp.json")).contains(fixture.root.resolve(".claude")).
				contains(fixture.root.resolve(".git/hooks")).contains(fixture.root.resolve(".git/config"));
		}
	}

	/**
	 * Verifies that commands may write the built-in folders in the user's home folder, apart from one that a setting
	 * keeps them from reading.
	 *
	 * @throws IOException   if the fixture cannot be created
	 * @throws PolicyRefusal if the policy is refused
	 */
	@Test
	public void homeWriteFoldersUnlessUnreadable() throws IOException, PolicyRefusal
	{
		// Requirement: R-I112
		try (ClaudeSessionFixture fixture = new ClaudeSessionFixture())
		{
			fixture.userSettings("""
				{"sandbox": {"enabled": true, "filesystem": {"denyRead": ["%s"]}}}""".formatted(
				json(fixture.home.resolve(".npm"))));

			ParentPolicy policy = fixture.policy();

			requireThat(policy.writeRoots(), "writeRoots").contains(fixture.home.resolve(".claude/debug")).
				doesNotContain(fixture.home.resolve(".npm/_logs"));
		}
	}

	/**
	 * Verifies that the session of a macOS user whose name is {@code ..} lists only the device's managed property
	 * list, because no folder of the user's own has that name.
	 */
	@Test
	public void oddUserNameListsDevicePropertyList()
	{
		// Requirement: R-I112
		if (!Path.of("/Library").isAbsolute())
			throw new SkipException("A macOS property list is not an absolute path on this platform");
		ClaudeSession session = ClaudeSession.of(Map.of(), 1, Path.of("/project"), Path.of("/home/.claude"),
			Path.of("/home"), "..", Platform.MACOS_ARM64);

		requireThat(session.unreadableManagedSources(), "unreadableManagedSources").isEqualTo(List.of(
			Path.of("/Library/Managed Preferences/com.anthropic.claudecode.plist")));
	}

	/**
	 * Verifies that a working folder that is a linked work tree of git keeps commands from writing the hooks and the
	 * configuration of the shared git folder that its {@code .git} file and its git folder's {@code commondir} file
	 * lead to, and from changing either file.
	 *
	 * @throws IOException   if the fixture cannot be created
	 * @throws PolicyRefusal if the policy is refused
	 */
	@Test
	public void deniesLinkedWorkTreeHooks() throws IOException, PolicyRefusal
	{
		// Requirement: R-I112
		try (ClaudeSessionFixture fixture = new ClaudeSessionFixture())
		{
			fixture.userSettings(ENABLED);
			Path common = Files.createDirectories(fixture.root.resolve("repository/.git/hooks")).getParent();
			Path gitDirectory = write(common.resolve("worktrees/project/commondir"), "../..\n").getParent();
			write(gitDirectory.resolve("gitdir"), fixture.project.resolve(".git") + "\n");
			write(fixture.project.resolve(".git"), "gitdir: " + gitDirectory + "\n");

			ParentPolicy policy = fixture.policy();

			requireThat(policy.writeDenials(), "writeDenials").contains(common.resolve("hooks")).
				contains(common.resolve("config")).contains(gitDirectory.resolve("commondir")).
				contains(fixture.project.resolve(".git"));
		}
	}

	/**
	 * Verifies that a folder that commands may write inside a linked work tree, whose {@code .git} file names its git
	 * folder relative to the work tree and whose git folder has no {@code commondir} file, keeps commands from writing
	 * the hooks and the configuration of that git folder, which git then uses as the shared one.
	 *
	 * @throws IOException   if the fixture cannot be created
	 * @throws PolicyRefusal if the policy is refused
	 */
	@Test
	public void deniesHooksOfRelativeWorkTreeLink() throws IOException, PolicyRefusal
	{
		// Requirement: R-I112
		try (ClaudeSessionFixture fixture = new ClaudeSessionFixture())
		{
			Path inside = Files.createDirectories(fixture.root.resolve("tree/inside"));
			fixture.userSettings("""
				{"sandbox": {"enabled": true, "filesystem": {"allowWrite": ["%s"]}}}""".formatted(json(inside)));
			Path gitDirectory = Files.createDirectories(fixture.root.resolve("shared/tree"));
			write(fixture.root.resolve("tree/.git"), "gitdir: ../shared/tree\r\n");

			ParentPolicy policy = fixture.policy();

			requireThat(policy.writeDenials(), "writeDenials").contains(gitDirectory.resolve("hooks")).
				contains(gitDirectory.resolve("config")).contains(gitDirectory.resolve("commondir")).
				contains(fixture.root.resolve("tree/.git"));
		}
	}

	/**
	 * Verifies that a {@code .git} file that git cannot read as a link to a git folder keeps commands from changing it,
	 * so that git keeps refusing the work tree, and does not refuse the policy.
	 *
	 * @throws IOException   if the fixture cannot be created
	 * @throws PolicyRefusal if the policy is refused
	 */
	@Test
	public void malformedGitFileIsDenied() throws IOException, PolicyRefusal
	{
		// Requirement: R-I112
		try (ClaudeSessionFixture fixture = new ClaudeSessionFixture())
		{
			fixture.userSettings(ENABLED);
			write(fixture.project.resolve(".git"), "not a link\n");

			ParentPolicy policy = fixture.policy();

			requireThat(policy.writeDenials(), "writeDenials").contains(fixture.project.resolve(".git"));
		}
	}

	/**
	 * Verifies that a {@code .git} file that CAT cannot read refuses the policy, because the shared git folder that it
	 * may lead to is unknown.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void unreadableGitFileIsRefused() throws IOException
	{
		// Requirement: R-I112
		try (ClaudeSessionFixture fixture = new ClaudeSessionFixture())
		{
			fixture.userSettings(ENABLED);
			Path link = write(fixture.project.resolve(".git"), "gitdir: /elsewhere\n");
			if (Files.getFileStore(link).supportsFileAttributeView("posix"))
				Files.setPosixFilePermissions(link, Set.of());
			if (Files.isReadable(link))
				throw new SkipException("The file system lets this user read a file that has no permissions");

			requireThat(fixture.refusal(), "refusal").contains(link.toString());
		}
	}

	/**
	 * Verifies that a settings file that is not JSON is refused by its path.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void unparseableFileIsRefusedByPath() throws IOException
	{
		// Requirement: R-I11
		try (ClaudeSessionFixture fixture = new ClaudeSessionFixture())
		{
			fixture.userSettings(ENABLED);
			Path file = write(fixture.managed.resolve("managed-settings.d/50-broken.json"), "{\"sandbox\": ");
			String refusal = fixture.refusal();
			requireThat(refusal, "refusal").startsWith(REFUSAL);
			requireThat(refusal, "refusal").contains(file.toString());
		}
	}

	/**
	 * Verifies that an empty settings file, such as the one that Claude Code's Linux sandbox leaves in the project
	 * while it hides a local settings file that does not exist, holds no settings rather than being refused.
	 *
	 * @throws IOException   if the fixture cannot be created
	 * @throws PolicyRefusal if the policy is refused
	 */
	@Test
	public void emptyFileHoldsNoSettings() throws IOException, PolicyRefusal
	{
		// Requirement: R-I11
		try (ClaudeSessionFixture fixture = new ClaudeSessionFixture())
		{
			fixture.userSettings("""
				{"sandbox": {"enabled": true, "network": {"allowedDomains": ["api.example.com"]}}}""");
			fixture.localSettings("");
			ParentPolicy policy = fixture.policy();
			requireThat(policy.sandboxed(), "sandboxed").isTrue();
			requireThat(policy.hosts().allows("api.example.com"), "userHost").isTrue();
		}
	}

	/**
	 * Verifies that a proxy port, which sends the commands' traffic through a proxy that CAT cannot read, is refused.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void proxyPortIsRefused() throws IOException
	{
		// Requirement: R-I11
		try (ClaudeSessionFixture fixture = new ClaudeSessionFixture())
		{
			fixture.userSettings("""
				{"sandbox": {"enabled": true, "network": {"httpProxyPort": 8888}}}""");
			requireThat(fixture.refusal(), "refusal").contains("httpProxyPort");
		}
	}

	/**
	 * Verifies that a process that is not running, or that started at another instant than the session's process,
	 * is refused, and that the reason for a process that is not running names the session's process without naming a
	 * hook, since a runner launcher's reading gives it as well.
	 *
	 * @throws IOException   if the fixture cannot be created
	 * @throws PolicyRefusal if the first reading is refused
	 */
	@Test
	public void otherProcessIsRefused() throws IOException, PolicyRefusal
	{
		// Requirement: R-I11
		try (ClaudeSessionFixture fixture = new ClaudeSessionFixture())
		{
			fixture.userSettings(ENABLED);
			ClaudePolicyReading snapshot = fixture.read();
			fixture.reportedStart = "0f1e2d3c4b5a69788796a5b4c3d2e1f0t4300000";
			try
			{
				ParentPolicy policy = fixture.reader().reread(fixture.session(), snapshot);
				throw new AssertionError("The reread was not refused: " + policy);
			}
			catch (PolicyRefusal e)
			{
				requireThat(e.getMessage(), "refusal").contains("another process");
			}
			fixture.running = false;
			requireThat(fixture.refusal(), "refusal").contains("the session's Claude Code process").
				contains("is not running").doesNotContain("hook");
		}
	}

	/**
	 * Verifies that a project settings file that appears after CAT first read the policy narrows the policy that a
	 * later reading gives, but does not widen it.
	 *
	 * @throws IOException   if the fixture cannot be created
	 * @throws PolicyRefusal if the policy is refused
	 */
	@Test
	public void laterProjectFileOnlyNarrows() throws IOException, PolicyRefusal
	{
		// Requirement: R-I11
		// Requirement: R-I27
		try (ClaudeSessionFixture fixture = new ClaudeSessionFixture())
		{
			fixture.userSettings("""
				{"sandbox": {"enabled": true, "network": {"allowedDomains": ["api.example.com"]}}}""");
			ClaudePolicyReading snapshot = fixture.read();
			Path widened = fixture.root.resolve("widened");
			Path denied = fixture.project.resolve("denied");
			fixture.projectSettings("""
				{"sandbox": {"filesystem": {"allowWrite": ["%s"], "denyWrite": ["%s"], "denyRead": ["%s"]},
				  "network": {"allowedDomains": ["new.example.com"], "allowLocalBinding": true}}}""".formatted(
				json(widened), json(denied), json(denied)));

			ParentPolicy policy = fixture.reader().reread(fixture.session(), snapshot);
			requireThat(policy.sandboxed(), "sandboxed").isTrue();
			requireThat(policy.writeRoots(), "writeRoots").doesNotContain(widened);
			requireThat(policy.writeDenials(), "writeDenials").contains(denied);
			requireThat(policy.readDenials(), "readDenials").contains(denied);
			requireThat(policy.hosts().allows("api.example.com"), "snapshotHost").isTrue();
			requireThat(policy.hosts().allows("new.example.com"), "newHost").isFalse();
			requireThat(policy.allowLocalBinding(), "allowLocalBinding").isFalse();
		}
	}

	/**
	 * Verifies that the request server checks a runner's sources against both readings. The narrowed command policy
	 * allows writing neither path, but a file in either location could have been modified by the owner.
	 *
	 * @throws IOException if the fixture cannot be created or its policy cannot be read
	 */
	@Test
	public void checksPeerSourcesBeforeIntersection() throws IOException
	{
		// Requirement: R-L7
		try (ClaudeSessionFixture fixture = new ClaudeSessionFixture())
		{
			Path startupOnly = fixture.root.resolve("startup-writable");
			Path currentOnly = fixture.root.resolve("current-writable");
			String settings = """
				{"sandbox": {"enabled": true, "filesystem": {"allowWrite": ["%s"]}}}""";
			fixture.userSettings(settings.formatted(json(startupOnly)));
			ChildBound bound = new ChildBound(ClaudeRequestServerCli.policySource(fixture.reader(), fixture::session,
				fixture.root.resolve("transcript.jsonl"), Optional.empty()));
			requireThat(bound.parentPolicy(Optional.empty()).mayWrite(startupOnly), "startup").isTrue();
			fixture.userSettings(settings.formatted(json(currentOnly)));

			ParentPolicy narrowed = bound.parentPolicy(Optional.empty());
			requireThat(narrowed.mayWrite(startupOnly), "narrowedStartupPath").isFalse();
			requireThat(narrowed.mayWrite(currentOnly), "narrowedCurrentPath").isFalse();
			for (Path source : List.of(startupOnly, currentOnly))
			{
				SessionRefusedException refused = expectThrows(SessionRefusedException.class, () ->
					bound.parentPolicy(Optional.empty(), policies ->
					{
						for (ParentPolicy policy : policies)
							policy.requireTrustedTree(source);
					}));
				requireThat(refused.getMessage(), "refusal").contains(source.toString());
			}
		}
	}

	/**
	 * Verifies that a managed source whose precedence CAT does not know contributes only the entries that narrow
	 * the policy, and that managed settings in a form that CAT cannot read are refused.
	 *
	 * @throws IOException   if the fixture cannot be created
	 * @throws PolicyRefusal if the policy is refused
	 */
	@Test
	public void uncertainManagedSourceNarrows() throws IOException, PolicyRefusal
	{
		// Requirement: R-I11
		// Requirement: R-I27
		try (ClaudeSessionFixture fixture = new ClaudeSessionFixture())
		{
			fixture.userSettings(ENABLED);
			Path widened = fixture.root.resolve("widened");
			Path denied = fixture.project.resolve("denied");
			write(fixture.configuration.resolve("remote-settings.json"), """
				{"sandbox": {"filesystem": {"allowWrite": ["%s"], "denyWrite": ["%s"]}}}""".formatted(json(widened),
				json(denied)));
			ParentPolicy policy = fixture.policy();
			requireThat(policy.writeRoots(), "writeRoots").doesNotContain(widened);
			requireThat(policy.writeDenials(), "writeDenials").contains(denied);

			write(fixture.unreadableManaged, "<plist/>");
			requireThat(fixture.refusal(), "refusal").contains(fixture.unreadableManaged.toString());
		}
	}

	/**
	 * Verifies that the settings files that CAT reads are protected sources of the policy, and that a settings file
	 * that the session's commands may change, because the settings lift the sandbox's file restrictions, is
	 * refused.
	 *
	 * @throws IOException   if the fixture cannot be created
	 * @throws PolicyRefusal if the policy is refused
	 */
	@Test
	public void writableSettingsFileIsRefused() throws IOException, PolicyRefusal
	{
		// Requirement: R-I11
		try (ClaudeSessionFixture fixture = new ClaudeSessionFixture())
		{
			fixture.userSettings(ENABLED);
			requireThat(fixture.policy().protectedSources(), "protectedSources").containsAll(List.of(
				fixture.project.resolve(".claude/settings.json"),
				fixture.project.resolve(".claude/settings.local.json"),
				fixture.configuration.resolve("settings.json")));

			Path flagFile = write(fixture.project.resolve("flags/settings.json"), "{}");
			fixture.arguments.addAll(List.of("--settings", flagFile.toString()));
			requireThat(fixture.policy().protectedSources(), "protectedSources").contains(flagFile);

			fixture.arguments.clear();
			fixture.userSettings("""
				{"sandbox": {"enabled": true, "filesystem": {"disabled": true}}}""");
			requireThat(fixture.refusal(), "refusal").startsWith(REFUSAL).
				contains(fixture.configuration.resolve("settings.json").toString());
		}
	}
}
