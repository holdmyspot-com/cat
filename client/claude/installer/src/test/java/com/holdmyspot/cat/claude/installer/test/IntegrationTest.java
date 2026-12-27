package com.holdmyspot.cat.claude.installer.test;

import static com.holdmyspot.cat.common.installer.contract.test.HarnessIntegrationContract.permissionEnvironment;
import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static org.testng.Assert.expectThrows;

import com.holdmyspot.cat.claude.installer.Integration;
import com.holdmyspot.cat.claude.installer.PluginCommand;
import com.holdmyspot.cat.claude.layout.ClaudeInstallation;
import com.holdmyspot.cat.codex.layout.CodexInstallation;
import com.holdmyspot.cat.common.FileReplacer;
import com.holdmyspot.cat.common.Platform;
import com.holdmyspot.cat.common.SandboxWrites;
import com.holdmyspot.cat.common.WriteGrant;
import com.holdmyspot.cat.common.ShellQuoting;
import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.Waiting;
import com.holdmyspot.cat.common.facts.HarnessRelease;
import com.holdmyspot.cat.common.installation.HarnessInstallation;
import com.holdmyspot.cat.common.installation.PluginVersion;
import com.holdmyspot.cat.common.installer.activation.CommandResult;
import com.holdmyspot.cat.common.installer.activation.EntryEffect;
import com.holdmyspot.cat.common.installer.activation.EntryGroup;
import com.holdmyspot.cat.common.installer.activation.HarnessCli;
import com.holdmyspot.cat.common.installer.activation.HarnessIntegration;
import com.holdmyspot.cat.common.installer.activation.SessionProgram;
import com.holdmyspot.cat.common.installer.engine.InstallerState;
import com.holdmyspot.cat.common.installer.engine.PermissionRecord;
import com.holdmyspot.cat.common.installer.engine.PluginInstall;
import com.holdmyspot.cat.common.runner.policy.ProcessDescription;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.time.Clock;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.ServiceLoader;
import java.util.Set;
import java.util.StringJoiner;
import org.testng.annotations.DataProvider;
import org.testng.annotations.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Tests Claude Code's {@link HarnessIntegration} service.
 */
public final class IntegrationTest
{
	/**
	 * Waits for nothing, so that a deletion that fails is not retried at length.
	 */
	private static final Waiting NO_WAIT = interval -> () ->
	{
	};
	/**
	 * The answer that Claude Code 2.1.318 printed, with exit status 1, to {@code plugin uninstall cat@cat} when CAT
	 * was not installed.
	 */
	private static final String PLUGIN_NOT_FOUND = "✘ Failed to uninstall plugin \"cat@cat\": Plugin \"cat@cat\" not " +
		"found in installed plugins\n";
	/**
	 * The message that Claude Code 2.1.337 builds, and its answer with exit status 1 holds, when
	 * {@code plugin uninstall cat@cat} finds no installed CAT.
	 */
	private static final String PLUGIN_NOT_INSTALLED = "Plugin \"cat@cat\" not found in installed plugins\n";
	/**
	 * The answer that Claude Code 2.1.318 printed, with exit status 1, to {@code plugin marketplace remove cat} when
	 * the marketplace was not added.
	 */
	private static final String MARKETPLACE_NOT_FOUND = "✘ Failed to remove marketplace: Marketplace 'cat' not found\n";
	private static final JsonMapper MAPPER = JsonMapper.builder().build();
	private static final String SETTINGS_KEY_EXCLUDED = "settings.json#sandbox.excludedCommands";
	private static final String SETTINGS_KEY_ALLOW = "settings.json#permissions.allow";
	private static final String SETTINGS_KEY_DENY_WRITE = "settings.json#sandbox.filesystem.denyWrite";
	private static final String SETTINGS_KEY_ALLOW_WRITE = "settings.json#sandbox.filesystem.allowWrite";
	/**
	 * The plugin version that registration installs first.
	 */
	private static final PluginVersion VERSION = PluginVersion.parse("1.0+b0123456789ab");
	/**
	 * A later build of the same release.
	 */
	private static final PluginVersion NEW_VERSION = PluginVersion.parse("1.0+bfedcba987654");

	/**
	 * Creates a test instance.
	 */
	public IntegrationTest()
	{
	}

	/**
	 * Service loading finds exactly one Claude Code integration.
	 */
	@Test
	public void selectsClaudeIntegration()
	{
		List<HarnessIntegration> providers = ServiceLoader.load(HarnessIntegration.class).stream().
			map(ServiceLoader.Provider::get).filter(provider -> provider.harness().equals("claude")).toList();

		requireThat(providers, "providers").size().isEqualTo(1);
	}

	/**
	 * The installer's report to a person names the harness by the name that its users know.
	 */
	@Test
	public void namesClaudeCode()
	{
		requireThat(new Integration(Platform.LINUX_X64).productName(), "productName").isEqualTo("Claude Code");
	}

	/**
	 * The variable that moves the Claude Code home is the one that Claude Code reads.
	 */
	@Test
	public void namesClaudeHomeVariable()
	{
		// Requirement: R-I106
		requireThat(new Integration(Platform.LINUX_X64).homeVariable(), "homeVariable").isEqualTo("CLAUDE_CONFIG_DIR");
	}

	/**
	 * Setup finds Claude Code's {@code claude} program.
	 */
	@Test
	public void namesClaudeProgram()
	{
		// Requirement: R-I24
		requireThat(new Integration(Platform.LINUX_X64).programName(), "programName").isEqualTo("claude");
	}

	/**
	 * Install does not warn when the first {@code claude} on the search path is not the recorded program.
	 */
	@Test
	public void doesNotWarnOfOtherProgramOnPath()
	{
		requireThat(new Integration(Platform.LINUX_X64).warnsOfOtherProgram(), "warnsOfOtherProgram").
			isFalse();
	}

	/**
	 * An update that a Claude Code session runs compares no program of the session, so it gives no warning of one.
	 */
	@Test
	public void updateGivesNoSessionProgramWarning()
	{
		ProcessDescription claude = new ProcessDescription(1, Optional.empty(), Optional.of("/opt/claude/claude"),
			Optional.of("claude"), Optional.of(List.of()));
		Integration integration = new Integration(Platform.LINUX_X64);

		Optional<SessionProgram> session = integration.sessionProgram(List.of(claude), Map.of("CLAUDECODE", "1"));

		requireThat(session, "session").isEmpty();
		requireThat(integration.warnsOfOtherProgram(), "warnsOfOtherProgram").isFalse();
	}

	/**
	 * The recorded environment names the user's home directory and leaves {@code CLAUDE_CONFIG_DIR} unset for the
	 * default configuration directory, so that Claude Code finds its {@code .claude.json} in the user's home.
	 *
	 * @param platform the platform, whose home directory variable differs
	 * @throws IOException if the environment is refused
	 */
	@Test(dataProvider = "platforms")
	public void environmentForDefaultDirectory(Platform platform) throws IOException
	{
		Path userHome = absoluteTestPath("user");

		Map<String, String> variables = new Integration(platform).programEnvironment(userHome.resolve(".claude"),
			Map.of(platform.homeVariable(), userHome.toString(), "UNRELATED", "value"));

		requireThat(variables, "variables").isEqualTo(Map.of(platform.homeVariable(), userHome.toString()));
	}

	/**
	 * Supplies platforms with different home directory variables.
	 *
	 * @return a POSIX and a Windows platform
	 */
	@DataProvider
	public Object[][] platforms()
	{
		return new Object[][] {{Platform.LINUX_X64}, {Platform.WINDOWS_X64}};
	}

	/**
	 * A configuration directory other than the default one is recorded in {@code CLAUDE_CONFIG_DIR}, which also moves
	 * Claude Code's {@code .claude.json}.
	 *
	 * @throws IOException if the environment is refused
	 */
	@Test
	public void environmentRecordsConfigDirectory() throws IOException
	{
		// Requirement: R-I24
		Path userHome = absoluteTestPath("user");
		Path home = absoluteTestPath("configurations/claude");

		Map<String, String> variables = new Integration(Platform.LINUX_X64).programEnvironment(home,
			Map.of("HOME", userHome.toString()));

		requireThat(variables, "variables").isEqualTo(Map.of("HOME", userHome.toString(), "CLAUDE_CONFIG_DIR",
			home.toString()));
	}

	/**
	 * Setup cannot tell Claude Code's default configuration directory without the user's home directory.
	 *
	 * @throws IOException if the environment is refused
	 */
	@Test(expectedExceptions = IOException.class, expectedExceptionsMessageRegExp = "HOME is not set.*")
	public void environmentRequiresUserHome() throws IOException
	{
		new Integration(Platform.LINUX_X64).programEnvironment(absoluteTestPath("user/.claude"),
			Map.of());
	}

	/**
	 * A program that answers {@code --version} with Claude Code's version line is Claude Code.
	 *
	 * @throws IOException if the answer is refused
	 */
	@Test
	public void identityAcceptsClaudeCode() throws IOException
	{
		// Requirement: R-I24
		new Integration(Platform.LINUX_X64).requireIdentity(new CommandResult(0, "2.1.318 (Claude Code)\n"));
	}

	/**
	 * A program named {@code claude} that does not answer as a working Claude Code is refused, naming what the user
	 * must install.
	 *
	 * @param output     what the program printed
	 * @param exitStatus the program's exit status
	 * @throws IOException if the answer is refused
	 */
	@Test(dataProvider = "brokenPrograms", expectedExceptions = IOException.class,
		expectedExceptionsMessageRegExp = "(?s)claude --version did not identify Claude Code.*Install Claude Code.*")
	public void identityRefusesOtherProgram(String output, int exitStatus) throws IOException
	{
		// Requirement: R-I24
		new Integration(Platform.LINUX_X64).requireIdentity(new CommandResult(exitStatus, output));
	}

	/**
	 * Supplies answers of programs named {@code claude} that are not a working Claude Code.
	 *
	 * @return each program's output and exit status
	 */
	@DataProvider
	public Object[][] brokenPrograms()
	{
		return new Object[][] {{"2.1.318 (Claude Code)", 1}, {"other program 1.0", 0}};
	}

	/**
	 * The marketplace manifest names the folder of the version that registration is asked for as CAT's source, although
	 * another version's folder is also present, so that Claude Code loads the plugin in place from the folder of the
	 * version that was registered. Claude Code 2.1.318 loads a directory marketplace's plugin in place from the folder
	 * that the manifest's source names.
	 *
	 * @param other      the version whose folder is also present
	 * @param registered the version to register
	 * @throws IOException if the fixture cannot be created or the manifest cannot be written
	 */
	@Test(dataProvider = "buildPairs")
	public void manifestNamesRegisteredVersionFolder(PluginVersion other, PluginVersion registered) throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path home = cleanup.add(testDirectory());
			writeVersionFolder(home, other);
			Path registeredFolder = writeVersionFolder(home, registered);

			Integration.writeMarketplaceManifest(home, registered, replacer());

			requireThat(manifestSource(home), "source").isEqualTo(registeredFolder);
		}
	}

	/**
	 * Supplies two builds of one release, in both orders: the build whose folder is also present and the build that
	 * registration names.
	 *
	 * @return the other and the registered version
	 */
	@DataProvider
	public Object[][] buildPairs()
	{
		return new Object[][]
		{
			{VERSION, NEW_VERSION},
			{NEW_VERSION, VERSION}
		};
	}

	/**
	 * Registration refuses a version folder that lacks the marketplace metadata which the manifest is written from.
	 *
	 * @throws IOException if the fixture cannot be created or the failure is returned
	 */
	@Test(expectedExceptions = IOException.class,
		expectedExceptionsMessageRegExp = "The plugin version folder lacks its marketplace metadata: .*")
	public void manifestRequiresMetadata() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path home = cleanup.add(testDirectory());

			Integration.writeMarketplaceManifest(home, VERSION, replacer());
		}
	}

	/**
	 * Registration replaces an outdated marketplace manifest although the file system refuses the first attempt, as
	 * Windows does while another process reads the file.
	 *
	 * @throws IOException if the fixture cannot be created or the manifest cannot be written
	 */
	@Test
	public void manifestRetriesRefusedReplacement() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path home = cleanup.add(testDirectory());
			Path versionFolder = writeVersionFolder(home, VERSION);
			Path manifest = Files.createDirectories(new ClaudeInstallation(home).marketplaceRoot().
				resolve(".claude-plugin")).resolve("marketplace.json");
			Files.writeString(manifest, "{\"name\": \"outdated\"}\n");
			TransientRefusal refusal = new TransientRefusal(manifest);

			Integration.writeMarketplaceManifest(home, VERSION, refusal.replacer());

			requireThat(manifestSource(home), "source").isEqualTo(versionFolder);
			requireThat(refusal.pauses(), "pauses").isEqualTo(1);
		}
	}

	/**
	 * Registration adds CAT's marketplace, the directory that holds the manifest, to Claude Code.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void addsMarketplaceFromItsRoot() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path home = cleanup.add(testDirectory());
			Path root = new ClaudeInstallation(home).marketplaceRoot();

			requireThat(PluginCommand.addMarketplace(root).arguments(), "arguments").
				isEqualTo(List.of("plugin", "marketplace", "add", root.toString()));
		}
	}

	/**
	 * A first registration installs CAT, because Claude Code records no CAT installation.
	 *
	 * @throws IOException if the fixture cannot be created or the command cannot be chosen
	 */
	@Test
	public void firstRegistrationInstalls() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path home = cleanup.add(testDirectory());

			requireThat(Integration.registrationCommand(home).arguments(), "arguments").
				isEqualTo(List.of("plugin", "install", "cat@cat"));
		}
	}

	/**
	 * Registering a new version of an installed CAT updates CAT, because Claude Code's install leaves an installed
	 * plugin unchanged.
	 *
	 * @throws IOException if the fixture cannot be created or the command cannot be chosen
	 */
	@Test
	public void laterRegistrationUpdates() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path home = cleanup.add(testDirectory());
			InstalledPluginRecord.write(home, VERSION.toString());

			requireThat(Integration.registrationCommand(home).arguments(), "arguments").
				isEqualTo(List.of("plugin", "update", "cat@cat"));
		}
	}

	/**
	 * Registration succeeds when Claude Code records the registered version as CAT's installed version.
	 *
	 * @throws IOException if the fixture cannot be created or the check fails
	 */
	@Test
	public void acceptsSwitchedVersion() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path home = cleanup.add(testDirectory());
			InstalledPluginRecord.write(home, NEW_VERSION.toString());

			Integration.requireSwitched(home, NEW_VERSION, PluginCommand.registerPlugin(true));
		}
	}

	/**
	 * Registration fails, naming both versions, when Claude Code answers success but still records another version, so
	 * that install does not report a version that Claude Code does not load.
	 *
	 * @throws IOException if the fixture cannot be created or the failure is returned
	 */
	@Test(expectedExceptions = IOException.class,
		expectedExceptionsMessageRegExp = "(?s).*1\\.0\\+bfedcba987654.*1\\.0\\+b0123456789ab.*")
	public void refusesUnswitchedVersion() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path home = cleanup.add(testDirectory());
			InstalledPluginRecord.write(home, VERSION.toString());

			Integration.requireSwitched(home, NEW_VERSION, PluginCommand.registerPlugin(true));
		}
	}

	/**
	 * Adding and removing permission entries rewrite {@code settings.json} although the file system refuses each
	 * first attempt, as Windows does while another process reads the file.
	 *
	 * @throws IOException if the fixture cannot be created or the settings cannot be written
	 */
	@Test
	public void permissionsRetryRefusedSettings() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path home = cleanup.add(testDirectory());
			Path settings = Files.writeString(home.resolve("settings.json"), "{}\n");
			Path launcher = launcher(home);
			TransientRefusal adding = new TransientRefusal(settings);

			Map<String, List<String>> added = integration().installPermissions(permissionEnvironment(home), home, launcher,
				adding.replacer(),
					entries ->
					{
					});

			requireThat(added, "added").isEqualTo(platformEntries(launcher));
			requireThat(Files.readString(settings), "settings").contains("excludedCommands");
			requireThat(adding.pauses(), "addingPauses").isEqualTo(1);
			TransientRefusal removing = new TransientRefusal(settings);

			integration().removePermissions(home, added, removing.replacer());

			requireThat(Files.readString(settings), "settings").doesNotContain(launcher.toString());
			requireThat(removing.pauses(), "removingPauses").isEqualTo(1);
		}
	}

	/**
	 * Registration accepts Claude Code's answers to its commands when they succeed. The answers are those that Claude
	 * Code 2.1.318 printed.
	 *
	 * @param command the registration command
	 * @param answer  Claude Code's answer, with exit status 0
	 * @throws IOException if the answer is refused
	 */
	@Test(dataProvider = "registrationSuccesses")
	public void acceptsRegistrationSuccess(PluginCommand command, String answer) throws IOException
	{
		command.requireAccepted(new CommandResult(0, answer));
	}

	/**
	 * Supplies each registration command with the answer that Claude Code 2.1.318 printed when it succeeded.
	 *
	 * @return each command and its answer
	 */
	@DataProvider
	public Object[][] registrationSuccesses()
	{
		Path root = absoluteTestPath("marketplace");
		return new Object[][]
		{
			{PluginCommand.addMarketplace(root), "✔ Successfully added marketplace: cat (declared in user settings)\n"},
			{PluginCommand.registerPlugin(false), "✔ Successfully installed plugin: cat@cat (scope: user)\n"},
			{PluginCommand.registerPlugin(true), "✔ Plugin \"cat\" updated. Restart to apply changes.\n"}
		};
	}

	/**
	 * Registration fails, naming Claude Code's answer, when a command fails.
	 *
	 * @param command the registration command that Claude Code refuses
	 * @throws IOException if the failure is returned
	 */
	@Test(dataProvider = "registrationCommands", expectedExceptions = IOException.class,
		expectedExceptionsMessageRegExp = "(?s).*network unavailable.*")
	public void registrationFailsOnRefusal(PluginCommand command) throws IOException
	{
		command.requireAccepted(new CommandResult(1, "✘ network unavailable\n"));
	}

	/**
	 * Supplies the registration commands that can fail.
	 *
	 * @return each command
	 */
	@DataProvider
	public Object[][] registrationCommands()
	{
		return new Object[][]
		{
			{PluginCommand.addMarketplace(absoluteTestPath("marketplace"))},
			{PluginCommand.registerPlugin(false)},
			{PluginCommand.registerPlugin(true)}
		};
	}

	/**
	 * Uninstall's removal of the user's secrets deletes CAT's Claude credential file of the user's home folder and the
	 * {@code .cat/claude} folder that this leaves empty, keeps the user's other CAT files, such as {@code .cat/rules},
	 * and names the removed file.
	 *
	 * @throws IOException if the fixture home cannot be written or read
	 */
	@Test
	public void removesClaudeCredentialFile() throws IOException
	{
		// Requirement: R-I18
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path userHome = cleanup.add(testDirectory()).toRealPath();
			Path credential = Files.writeString(Files.createDirectories(userHome.resolve(".cat/claude")).
				resolve(".credentials.json"), """
				{"format_version": 1, "token": "sk-ant-oat01-fixture"}
				""");
			Path rule = Files.writeString(Files.createDirectories(userHome.resolve(".cat/rules")).resolve("rule.md"),
				"rule");

			List<Path> removed = new Integration(Platform.current()).removeUserSecrets(userHome);

			requireThat(removed, "removed").isEqualTo(List.of(credential));
			requireThat(Files.exists(credential.getParent(), LinkOption.NOFOLLOW_LINKS), "claudeFolder").isFalse();
			requireThat(rule, "rule").isRegularFile();
		}
	}

	/**
	 * Uninstall's removal of the user's secrets removes nothing from a home folder without CAT's Claude credential file.
	 *
	 * @throws IOException if the fixture home cannot be created
	 */
	@Test
	public void removesNothingWithoutCredentialFile() throws IOException
	{
		// Requirement: R-I18
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path userHome = cleanup.add(testDirectory()).toRealPath();

			requireThat(new Integration(Platform.current()).removeUserSecrets(userHome), "removed").isEmpty();
		}
	}

	/**
	 * An uninstall in an environment that names no home folder for the user tells the user, in one sentence, that it
	 * could not look for CAT's Claude credential file, which variable names the home folder, and the two ways to remove
	 * the file: deleting it, or {@code claude-credential remove --home} from a CAT installation that stays.
	 */
	@Test
	public void describesUnsearchedCredentialFile()
	{
		// Requirement: R-I18
		String variable = Platform.current().homeVariable();

		List<String> sentences = new Integration(Platform.current()).describeUnsearchedUserSecrets();

		requireThat(sentences, "sentences").isEqualTo(List.of("CAT could not look for its Claude credential file, " +
			"which may hold a long-lived token, because " + variable + " is not set. If .cat/claude/.credentials.json " +
			"exists in your home folder, delete it, or run claude-credential remove --home <your home folder> from a CAT " +
			"installation that you keep."));
	}

	/**
	 * Uninstall's removal of the recorded entries completes when {@code settings.json} is already gone, and creates no
	 * settings file.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void removesEntriesFromAbsentSettings() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path home = cleanup.add(testDirectory());
			Path launcher = launcher(home);

			integration().removePermissions(home, platformEntries(launcher), replacer());

			requireThat(Files.exists(home.resolve("settings.json"), LinkOption.NOFOLLOW_LINKS), "settings").isFalse();
		}
	}

	/**
	 * Unregistration uninstalls CAT and then removes its marketplace, treating Claude Code's not-found answers as
	 * success.
	 *
	 * @throws IOException if an answer is refused
	 */
	@Test
	public void unregisterAcceptsAbsence() throws IOException
	{
		List<PluginCommand> commands = PluginCommand.unregistration(false, null);

		requireThat(commands.stream().map(PluginCommand::arguments).toList(), "arguments").isEqualTo(List.of(
			List.of("plugin", "uninstall", "cat@cat"), List.of("plugin", "marketplace", "remove", "cat")));
		commands.get(0).requireAccepted(new CommandResult(1, PLUGIN_NOT_FOUND));
		commands.get(1).requireAccepted(new CommandResult(1, MARKETPLACE_NOT_FOUND));
	}

	/**
	 * Unregistration counts as absence only Claude Code 2.1.337's answer that no CAT is installed. The answers that
	 * name a plugin that its settings do not list come from {@code plugin enable} and {@code plugin disable} for a
	 * name without a marketplace, and the answer that CAT is installed in no scope but listed in the settings leaves
	 * the listing behind, so none of them is absence.
	 *
	 * @throws IOException if the answer of an absent CAT is refused
	 */
	@Test
	public void uninstallAbsenceIsNotInstalledOnly() throws IOException
	{
		// Requirement: R-I112
		PluginCommand uninstall = PluginCommand.unregistration(false, null).getFirst();
		uninstall.requireAccepted(new CommandResult(1, PLUGIN_NOT_INSTALLED));
		for (String answer : List.of(
			"Plugin \"cat@cat\" not found in settings. Use plugin@marketplace format.\n",
			"Plugin \"cat@cat\" not found in any editable settings scope. Use plugin@marketplace format.\n",
			"Plugin \"cat@cat\" is not installed in user scope. Use --scope to specify the correct scope.\n"))
		{
			IOException refusal = expectThrows(IOException.class,
				() -> uninstall.requireAccepted(new CommandResult(1, answer)));
			requireThat(refusal.getMessage(), "message").contains(answer.strip());
		}
	}

	/**
	 * Unregistration reads Claude Code's answer by the release that gives it: before 2.1.337, {@code not found} alone
	 * says that CAT is not installed, and from 2.1.337 on only the answer that names the installed plugins does.
	 *
	 * @throws IOException if the answer of an older release is refused
	 */
	@Test
	public void absenceAnswerFollowsRelease() throws IOException
	{
		CommandResult shortAnswer = new CommandResult(1, "✘ Failed to uninstall plugin: Plugin \"cat@cat\" not found\n");
		PluginCommand.unregistration(false, HarnessRelease.of("2.1.318")).getFirst().requireAccepted(shortAnswer);

		expectThrows(IOException.class, () -> PluginCommand.unregistration(false, HarnessRelease.of("2.1.337")).
			getFirst().requireAccepted(shortAnswer));
	}

	/**
	 * Unregistration that keeps the data asks Claude Code to keep the plugin's data directory, which its uninstall
	 * deletes otherwise.
	 */
	@Test
	public void unregisterKeepsData()
	{
		requireThat(PluginCommand.unregistration(true, null).stream().map(PluginCommand::arguments).toList(), "arguments").
			isEqualTo(List.of(List.of("plugin", "uninstall", "--keep-data", "cat@cat"),
				List.of("plugin", "marketplace", "remove", "cat")));
	}

	/**
	 * Unregistration fails on any other refusal, so uninstall does not report a registration it left behind.
	 *
	 * @param index the position of the refused command among the unregistration commands
	 * @throws IOException if the failure is returned
	 */
	@Test(dataProvider = "unregistrationCommands", expectedExceptions = IOException.class,
		expectedExceptionsMessageRegExp = "(?s).*settings are locked.*")
	public void unregisterFailsOnRefusal(int index) throws IOException
	{
		PluginCommand.unregistration(false, null).get(index).requireAccepted(new CommandResult(1, "✘ settings are locked"));
	}

	/**
	 * Supplies the position of each unregistration command.
	 *
	 * @return the uninstall command's and the marketplace removal's position
	 */
	@DataProvider
	public Object[][] unregistrationCommands()
	{
		return new Object[][] {{0}, {1}};
	}

	/**
	 * Missing unrelated permissions make the installation incomplete while its update command remains permitted.
	 *
	 * @throws IOException if settings cannot be written
	 */
	@Test
	public void updateNeedsOnlyInstallPermissions() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path home = cleanup.add(testDirectory());
			Path launcher = launcher(home);
			Map<String, List<String>> expected = platformEntries(launcher);
			List<String> excluded = expected.get(SETTINGS_KEY_EXCLUDED).stream().
				filter(entry -> entry.contains(" install --harness claude")).toList();
			List<String> allowed = expected.get(SETTINGS_KEY_ALLOW).stream().
				filter(entry -> entry.contains(" install --harness claude")).toList();
			Files.writeString(home.resolve("settings.json"), new JsonMapper().writeValueAsString(Map.of(
				"sandbox", Map.of("excludedCommands", excluded), "permissions", Map.of("allow", allowed))));
			requireThat(integration().permissionsInstalled(permissionEnvironment(home), home, launcher), "complete").
				isFalse();
			requireThat(integration().updatePermitted(permissionEnvironment(home), home, launcher), "updatePermitted").
				isTrue();
		}
	}

	/**
	 * Recording failure leaves settings unchanged and does not claim a permission that the user already supplied.
	 *
	 * @throws IOException if settings cannot be written or recording is rejected
	 */
	@Test(expectedExceptions = IOException.class, expectedExceptionsMessageRegExp = "record rejected")
	public void preparationRecordsBeforeWrite() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path home = cleanup.add(testDirectory());
			Path launcher = launcher(home);
			String supplied = platformEntries(launcher).get(SETTINGS_KEY_ALLOW).getFirst();
			String settings = new JsonMapper().writeValueAsString(Map.of("permissions",
				Map.of("allow", List.of(supplied, "Bash(user-command)"))));
			Files.writeString(home.resolve("settings.json"), settings);
			try
			{
				integration().preparePermissions(permissionEnvironment(home), home, launcher, replacer(), entries ->
				{
					requireThat(entries.getOrDefault(SETTINGS_KEY_ALLOW, List.of()), "claimed").doesNotContain(supplied);
					requireThat(Files.readString(home.resolve("settings.json")), "beforeWrite").isEqualTo(settings);
					throw new IOException("record rejected");
				});
			}
			finally
			{
				requireThat(Files.readString(home.resolve("settings.json")), "settings").isEqualTo(settings);
			}
		}
	}

	/**
	 * Permission installation creates {@code settings.json} with exactly the entries for the agent operations, in
	 * Claude Code's two-space layout, and returns every entry as added.
	 *
	 * @throws IOException if the fixture cannot be created or the settings cannot be written
	 */
	@Test
	public void permissionsCreateSettings() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path home = cleanup.add(testDirectory());
			Path launcher = launcher(home);
			Map<String, List<String>> expected = platformEntries(launcher);

			Map<String, List<String>> added = integration().installPermissions(permissionEnvironment(home),
				home, launcher, replacer(),
					entries ->
					{
					});

			requireThat(added, "added").isEqualTo(expected);
			StringJoiner excluded = new StringJoiner(",\n", "", "\n");
			for (String entry : expected.get(SETTINGS_KEY_EXCLUDED))
				excluded.add("      " + json(entry));
			StringJoiner allowed = new StringJoiner(",\n", "", "\n");
			for (String entry : expected.get(SETTINGS_KEY_ALLOW))
				allowed.add("      " + json(entry));
			requireThat(Files.readString(home.resolve("settings.json")), "settings").isEqualTo("{\n" +
				"  \"sandbox\": {\n" +
				"    \"excludedCommands\": [\n" + excluded +
				"    ]\n" +
				"  },\n" +
				"  \"permissions\": {\n" +
				"    \"allow\": [\n" + allowed +
				"    ]\n" +
				"  }\n" +
				"}\n");
		}
	}

	/**
	 * No entry names uninstall on any platform: the user uninstalls from a terminal outside Claude Code, so Claude Code
	 * never runs an uninstall outside its sandbox or without asking. Only status and install into Claude Code, of the
	 * latest or a named release, run without a prompt, and neither setup nor update is named.
	 *
	 * @param platform the platform, whose launcher form differs
	 * @throws IOException if the launcher path cannot be named in an entry
	 */
	@Test(dataProvider = "platforms")
	public void permissionsOmitUninstall(Platform platform) throws IOException
	{
		// Requirement: R-I81
		Path launcher = launcher(absoluteTestPath("claude"));
		String quoted = ShellQuoting.posix(launcher.toString());
		if (platform.isWindows())
		{
			launcher = launcher.resolveSibling("installer.ps1");
			quoted = "powershell.exe -NoProfile -NonInteractive -ExecutionPolicy Bypass -File \"" + launcher + "\"";
		}

		Map<String, List<String>> maintained = new Integration(platform).permissions(permissionEnvironment(launcher),
			launcher);

		requireThat(maintained.get(SETTINGS_KEY_ALLOW).subList(0, 6), "installerAllowed").isEqualTo(List.of(
			"Bash(" + quoted + " install --harness claude)",
			"Bash(" + pattern(quoted + " install --harness claude") + ")",
			"Bash(" + quoted + " status)",
			"Bash(" + quoted + " status --harness claude)",
			"Bash(" + quoted + " status --json)",
			"Bash(" + quoted + " status --harness claude --json)"));
		for (List<String> entries : maintained.values())
		{
			for (String entry : entries)
			{
				requireThat(entry, "entry").doesNotContain(" uninstall").doesNotContain("setup").
					doesNotContain(" update ");
			}
		}
	}

	/**
	 * A reinstall after an earlier install let Claude Code run the uninstall outside its sandbox removes those recorded
	 * entries, while the install and status entries stay and the user's own entry is kept.
	 *
	 * @throws IOException if the fixture cannot be created or the settings cannot be written
	 */
	@Test
	public void reinstallRemovesRecordedUninstallEntries() throws IOException
	{
		// Requirement: R-I81
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path userHome = cleanup.add(testDirectory());
			Path home = Files.createDirectories(userHome.resolve(".claude"));
			HarnessInstallation claude = new ClaudeInstallation(home);
			HarnessInstallation codex = CodexInstallation.fromEnvironment(Map.of(), userHome);
			Path launcher = claude.versionFolder(VERSION).resolve("bin/installer");
			String quoted = posixCommand(launcher);
			List<String> uninstall = List.of(quoted + " uninstall --harness claude",
				quoted + " uninstall --harness claude --delete-data", quoted + " uninstall --harness claude --json",
				quoted + " uninstall --harness claude --delete-data --json");
			List<String> excluded = new ArrayList<>(uninstall);
			excluded.add("ls");
			JsonMapper mapper = JsonMapper.builder().build();
			Files.writeString(home.resolve("settings.json"), mapper.writeValueAsString(Map.of(
				"sandbox", Map.of("excludedCommands", excluded))));
			PermissionRecord.add(InstallerState.of(claude.dataDirectory(), "claude").permissions(),
				Map.of(SETTINGS_KEY_EXCLUDED, uninstall));
			PluginInstall install = new PluginInstall(new Integration(Platform.LINUX_X64), ClaudeProgram.cli(home),
				replacer(), NO_WAIT);

			PluginInstall.InstalledEntries entries = install.installEntries(permissionEnvironment(home),
				home, launcher, claude, List.of(codex),
				userHome.resolve(".cat/locks"), userHome.resolve(".cat/sessions"), List.of(), false);

			String settings = Files.readString(home.resolve("settings.json"));
			requireThat(settings, "settings").doesNotContain(" uninstall").
				contains(json(quoted + " install --harness claude")).contains(json(quoted + " status")).
				contains(json("ls"));
			for (List<String> recorded : entries.recorded().values())
				requireThat(recorded, "recorded").doesNotContainAny(uninstall).doesNotContain("ls");
		}
	}

	/**
	 * The only installer exclusion with a wildcard is the one for {@code install --harness claude} followed by a
	 * release argument, so that an install of a named release runs outside the sandbox without a prompt. Claude Code
	 * 2.1.277 and later keep a call in the sandbox unless every command in it matches an exclusion; earlier versions
	 * ran the whole call outside it when one command matched a wildcard exclusion, so CAT requires 2.1.277 or later.
	 * Every other installer exclusion is one exact command, because no other operation takes a release. Except on
	 * Windows, the request server beside the installer runs outside the sandbox and without a prompt as exactly its
	 * absolute path, and no runner launcher does.
	 *
	 * @throws IOException if the fixture cannot be created or the settings cannot be written
	 */
	@Test
	public void onlyInstallExclusionHasWildcard() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path home = cleanup.add(testDirectory());
			Path launcher = launcher(home);

			Map<String, List<String>> added = integration().installPermissions(permissionEnvironment(home),
				home, launcher, replacer(),
					entries ->
					{
					});

			String quoted = launcherCommand(launcher);
			String installWildcard = pattern(quoted + " install --harness claude");
			List<String> excluded = added.get(SETTINGS_KEY_EXCLUDED);
			List<String> servers = List.of();
			if (!Platform.current().isWindows())
				servers = serverEntries(launcher);
			requireThat(excluded.stream().filter(entry -> entry.contains("*")).toList(), "wildcards").
				isEqualTo(List.of(installWildcard));
			List<String> expected = new ArrayList<>(List.of(quoted + " install --harness claude",
				quoted + " install --harness claude latest", installWildcard, quoted + " status",
				quoted + " status --harness claude", quoted + " status --json",
				quoted + " status --harness claude --json"));
			expected.addAll(servers);
			requireThat(excluded, "excluded").containsExactly(expected);
			requireThat(added.get(SETTINGS_KEY_ALLOW), "allowed").contains("Bash(" + installWildcard + ")");
			for (String server : servers)
				requireThat(added.get(SETTINGS_KEY_ALLOW), "allowed").contains("Bash(" + server + ")");
		}
	}

	/**
	 * Installing a new version replaces the entries that name the earlier version folder's launcher with entries that
	 * name the new one: install removes the recorded entries that it no longer maintains, then adds the new ones.
	 *
	 * @throws IOException if the fixture cannot be created or the settings cannot be written
	 */
	@Test
	public void versionBumpRewritesEntries() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path home = cleanup.add(testDirectory());
			Path earlier = launcher(home);
			Path next = launcher(home, NEW_VERSION);
			Integration integration = integration();
			Map<String, List<String>> recorded = integration.installPermissions(permissionEnvironment(home),
				home, earlier, replacer(),
					entries ->
					{
					});

			integration.removePermissions(home, recorded, replacer());
			Map<String, List<String>> added = integration.installPermissions(permissionEnvironment(home),
				home, next, replacer(),
					entries ->
					{
					});

			requireThat(added, "added").isEqualTo(platformEntries(next));
			String settings = Files.readString(home.resolve("settings.json"));
			requireThat(settings, "settings").doesNotContain(earlier.toString());
			for (List<String> entries : added.values())
			{
				for (String entry : entries)
					requireThat(settings, "settings").contains(json(entry));
			}
		}
	}

	/**
	 * No entry lets an agent run the installer's install into the other harness without the user's approval. An entry
	 * is taken to match a command when the command equals it, or starts with it and a space once a trailing wildcard is
	 * removed; that covers Claude Code's exact, prefix and wildcard matching.
	 *
	 * @param platform the platform, whose launcher form differs
	 * @throws IOException if the launcher path cannot be named in an entry
	 */
	@Test(dataProvider = "platforms")
	public void otherHarnessInstallPrompts(Platform platform) throws IOException
	{
		Path home = absoluteTestPath("claude");
		Path launcher = launcher(home);
		String command = ShellQuoting.posix(launcher.toString()) + " install --harness codex";
		if (platform.isWindows())
		{
			launcher = launcher.resolveSibling("installer.ps1");
			command = "powershell.exe -NoProfile -NonInteractive -ExecutionPolicy Bypass -File \"" + launcher +
				"\" install --harness codex";
		}

		Map<String, List<String>> maintained = new Integration(platform).permissions(permissionEnvironment(launcher),
			launcher);

		for (String entry : maintained.get(SETTINGS_KEY_EXCLUDED))
			requireThat(matches(entry, command), "matches").withContext(entry, "entry").isFalse();
		for (String entry : maintained.get(SETTINGS_KEY_ALLOW))
		{
			String rule = entry.substring("Bash(".length(), entry.length() - ")".length());
			requireThat(matches(rule, command), "matches").withContext(entry, "entry").isFalse();
		}
	}

	/**
	 * No permission entry lets an agent run, without asking, an install that gives the user's permission to create a
	 * permission profile or names another harness home, because those options come before the operation.
	 *
	 * @param platform the platform, whose launcher form differs
	 * @throws IOException if the launcher path cannot be named in an entry
	 */
	@Test(dataProvider = "platforms")
	public void consentOptionsPrompt(Platform platform) throws IOException
	{
		Path home = absoluteTestPath("claude");
		Path launcher = launcher(home);
		String prefix = ShellQuoting.posix(launcher.toString());
		if (platform.isWindows())
		{
			launcher = launcher.resolveSibling("installer.ps1");
			prefix = "powershell.exe -NoProfile -NonInteractive -ExecutionPolicy Bypass -File \"" + launcher + "\"";
		}
		String other = ShellQuoting.posix(home.resolveSibling("other-home").toString());

		Map<String, List<String>> maintained = new Integration(platform).permissions(permissionEnvironment(launcher),
			launcher);

		for (String options : List.of("--create-profile", "--home " + other, "--home " + other + " --create-profile"))
		{
			for (String release : List.of("", " v1.2"))
			{
				String command = prefix + " " + options + " install --harness claude" + release;
				for (String entry : maintained.get(SETTINGS_KEY_ALLOW))
				{
					String rule = entry.substring("Bash(".length(), entry.length() - ")".length());
					requireThat(matches(rule, command), "matches").withContext(entry, "entry").
						withContext(command, "command").isFalse();
				}
			}
		}
	}

	/**
	 * Every installer command that a program that parses the result runs, with {@code --json} as its last argument, runs
	 * outside the sandbox and without a prompt, as the same command without {@code --json} does.
	 * Claude Code matches each entry exactly, except an entry that ends with {@code " *"}, which also matches any
	 * arguments after its text. The same commands with {@code --json} before the operation match no entry.
	 *
	 * @param platform the platform, whose launcher form differs
	 * @throws IOException if the launcher path cannot be named in an entry
	 */
	@Test(dataProvider = "platforms")
	public void jsonCommandsMatchEntries(Platform platform) throws IOException
	{
		Path home = absoluteTestPath("claude");
		Path launcher = launcher(home);
		String prefix = ShellQuoting.posix(launcher.toString());
		if (platform.isWindows())
		{
			launcher = launcher.resolveSibling("installer.ps1");
			prefix = "powershell.exe -NoProfile -NonInteractive -ExecutionPolicy Bypass -File \"" + launcher + "\"";
		}
		Map<String, List<String>> maintained = new Integration(platform).permissions(permissionEnvironment(launcher),
			launcher);
		List<String> excluded = maintained.get(SETTINGS_KEY_EXCLUDED);
		List<String> allowed = maintained.get(SETTINGS_KEY_ALLOW).stream().
			map(entry -> entry.substring("Bash(".length(), entry.length() - ")".length())).toList();
		List<String> operations = List.of("install --harness claude", "install --harness claude latest",
			"install --harness claude v1.2", "status", "status --harness claude");

		for (String operation : operations)
		{
			String command = prefix + " " + operation + " --json";
			requireThat(excluded.stream().anyMatch(entry -> matchesExactly(entry, command)), "excluded").
				withContext(command, "command").isTrue();
			requireThat(allowed.stream().anyMatch(entry -> matchesExactly(entry, command)), "allowed").
				withContext(command, "command").isTrue();
			String leading = prefix + " --json " + operation;
			requireThat(excluded.stream().anyMatch(entry -> matchesExactly(entry, leading)), "leadingExcluded").
				withContext(leading, "command").isFalse();
			requireThat(allowed.stream().anyMatch(entry -> matchesExactly(entry, leading)), "leadingAllowed").
				withContext(leading, "command").isFalse();
		}
	}

	/**
	 * Returns whether an entry matches a command as Claude Code matches it: exactly, or, for an entry that ends with
	 * {@code " *"}, as any command that continues the entry's text before the star with at least one more character.
	 *
	 * @param entry   the entry, whose trailing {@code " *"} is a wildcard and whose other stars are escaped
	 * @param command the command
	 * @return true if the entry matches the command
	 */
	private static boolean matchesExactly(String entry, String command)
	{
		if (!entry.endsWith(" *"))
			return entry.equals(command);
		String literal = entry.substring(0, entry.length() - 1).replace("\\*", "*").replace("\\\\", "\\");
		return command.startsWith(literal) && command.length() > literal.length();
	}

	/**
	 * Returns whether a permission or sandbox exclusion entry could match a command under exact, prefix or trailing
	 * wildcard matching.
	 *
	 * @param entry   the entry, whose trailing {@code " *"} is a wildcard and whose other stars are escaped
	 * @param command the command
	 * @return true if the entry could match the command
	 */
	private static boolean matches(String entry, String command)
	{
		String literal = entry;
		if (literal.endsWith(" *"))
			literal = literal.substring(0, literal.length() - " *".length()).replace("\\*", "*").replace("\\\\", "\\");
		return command.equals(literal) || command.startsWith(literal + " ");
	}

	/**
	 * The sandbox entries deny sandboxed writes to the other harness's CAT folders, found through its own home
	 * variable, and allow writes to the capacity locks, in Claude Code's two-space layout; repeating the call adds
	 * nothing.
	 *
	 * @throws IOException if the fixture cannot be created or the settings cannot be written
	 */
	@Test
	public void sandboxEntriesProtectOtherHarness() throws IOException
	{
		// Requirement: R-I11
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path userHome = cleanup.add(testDirectory());
			Path home = Files.createDirectories(userHome.resolve(".claude"));
			Path codexHome = userHome.resolve("configurations/codex");
			HarnessInstallation codex = CodexInstallation.fromEnvironment(Map.of("CODEX_HOME", codexHome.toString()),
				userHome);
			Path catLocks = userHome.resolve(".cat/locks");
			Integration integration = integration();

			Map<String, List<String>> added = integration.installSandboxEntries(home, codex, catLocks, replacer());
			Map<String, List<String>> repeated = integration.installSandboxEntries(home, codex, catLocks, replacer());

			List<String> denied = List.of(codexHome.resolve("plugins/cat-marketplace").toString(),
				codexHome.resolve("plugins/cache/cat/cat").toString(),
				codexHome.resolve("plugins/data/cat-cat").toString());
			Map<String, List<String>> expected = Map.of(SETTINGS_KEY_DENY_WRITE, denied, SETTINGS_KEY_ALLOW_WRITE,
				List.of(catLocks.toString()));
			requireThat(added, "added").isEqualTo(expected);
			requireThat(integration.sandboxEntries(home, codex, catLocks), "maintained").isEqualTo(expected);
			requireThat(repeated, "repeated").isEmpty();
			StringJoiner deniedLines = new StringJoiner(",\n", "", "\n");
			for (String entry : denied)
				deniedLines.add("        " + json(entry));
			requireThat(Files.readString(home.resolve("settings.json")), "settings").isEqualTo("{\n" +
				"  \"sandbox\": {\n" +
				"    \"filesystem\": {\n" +
				"      \"denyWrite\": [\n" + deniedLines +
				"      ],\n" +
				"      \"allowWrite\": [\n" +
				"        " + json(catLocks.toString()) + "\n" +
				"      ]\n" +
				"    }\n" +
				"  }\n" +
				"}\n");
		}
	}

	/**
	 * A settings file that lacks an entry for the other harness's CAT folders, the capacity locks or the startup files
	 * has them reported as missing, whatever the order in which the other harness installed CAT, nothing is written
	 * to find out, and an install adds exactly what was reported.
	 *
	 * @throws IOException if the fixture cannot be created or the settings cannot be written
	 */
	@Test
	public void missingEntriesReportWhatSettingsLack() throws IOException
	{
		// Requirement: R-I22
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path userHome = cleanup.add(testDirectory());
			Path home = Files.createDirectories(userHome.resolve(".claude"));
			Path codexHome = userHome.resolve(".codex");
			HarnessInstallation codex = CodexInstallation.fromEnvironment(Map.of(), userHome);
			Path catLocks = userHome.resolve(".cat/locks");
			List<Path> startupFiles = List.of(userHome.resolve(".bashrc"));
			Integration integration = integration();
			Map<String, List<String>> expected = merged(integration.sandboxEntries(home, codex, catLocks),
				integration.readOnlyEntries(home, startupFiles));

			Map<String, List<String>> missingBefore = integration.missingEntries(home, List.of(codex), catLocks,
				startupFiles);

			requireThat(missingBefore, "missingBefore").isEqualTo(expected);
			requireThat(missingBefore.get(SETTINGS_KEY_DENY_WRITE), "deniedBefore").
				contains(codexHome.resolve("plugins/cache/cat/cat").toString());
			requireThat(Files.exists(home.resolve("settings.json")), "settingsCreated").isFalse();
			Map<String, List<String>> added = merged(integration.installSandboxEntries(home, codex, catLocks,
				replacer()), integration.installReadOnlyEntries(home, startupFiles, replacer()));
			requireThat(added, "added").isEqualTo(missingBefore);
			requireThat(integration.missingEntries(home, List.of(codex), catLocks, startupFiles), "missingAfter").
				isEmpty();

			Map<String, List<String>> lost = Map.of(SETTINGS_KEY_DENY_WRITE,
				List.of(codexHome.resolve("plugins/data/cat-cat").toString()));
			integration.removePermissions(home, lost, replacer());
			String settings = Files.readString(home.resolve("settings.json"));

			requireThat(integration.missingEntries(home, List.of(codex), catLocks, startupFiles), "missingLost").
				isEqualTo(lost);
			requireThat(Files.readString(home.resolve("settings.json")), "settingsAfterCheck").isEqualTo(settings);
			requireThat(integration.missingEntries(home, List.of(), catLocks, List.of()), "noOthers").isEmpty();
		}
	}

	/**
	 * Install puts the entries for the other harness's CAT folders, the capacity locks and the startup files into the
	 * settings in the same way whether or not the other harness has installed CAT, so the order of the two installs
	 * does not matter, and the settings of a Codex that installed CAT first hold the folders that it uses.
	 *
	 * @throws IOException if the fixture cannot be created or the settings cannot be written
	 */
	@Test
	public void entriesIgnoreOtherHarnessInstall() throws IOException
	{
		// Requirement: R-I22
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			for (boolean codexInstalled : List.of(false, true))
			{
				Path userHome = cleanup.add(testDirectory());
				Path home = Files.createDirectories(userHome.resolve(".claude"));
				Path codexHome = userHome.resolve(".codex");
				if (codexInstalled)
				{
					Files.createDirectories(codexHome.resolve("plugins/cat-marketplace"));
					Files.createDirectories(codexHome.resolve("plugins/cache/cat/cat/1.0+b0123456789ab"));
					Files.createDirectories(codexHome.resolve("plugins/data/cat-cat/state"));
				}
				HarnessInstallation codex = CodexInstallation.fromEnvironment(Map.of(), userHome);
				Path catLocks = userHome.resolve(".cat/locks");
				Path startupFile = userHome.resolve(".bashrc");
				Integration integration = integration();

				integration.installSandboxEntries(home, codex, catLocks, replacer());
				integration.installReadOnlyEntries(home, List.of(startupFile), replacer());

				JsonNode filesystem = MAPPER.readTree(Files.readString(home.resolve("settings.json"))).
					at("/sandbox/filesystem");
				List<String> denied = strings(filesystem.path("denyWrite"));
				requireThat(denied, "denied").withContext(codexInstalled, "codexInstalled").
					contains(codexHome.resolve("plugins/cat-marketplace").toString()).
					contains(codexHome.resolve("plugins/cache/cat/cat").toString()).
					contains(codexHome.resolve("plugins/data/cat-cat").toString());
				requireThat(strings(filesystem.path("allowWrite")), "allowed").
					withContext(codexInstalled, "codexInstalled").contains(catLocks.toString());
				if (!Platform.current().isWindows())
				{
					requireThat(denied, "deniedStartup").withContext(codexInstalled, "codexInstalled").
						contains(startupFile.toString());
					requireThat(strings(MAPPER.readTree(Files.readString(home.resolve("settings.json"))).
						at("/permissions/deny")), "deniedEdits").withContext(codexInstalled, "codexInstalled").
						contains("Edit(/" + startupFile + ")");
				}
				requireThat(integration.missingEntries(home, List.of(codex), catLocks, List.of(startupFile)),
					"missing").withContext(codexInstalled, "codexInstalled").isEmpty();
			}
		}
	}

	/**
	 * Status finds that a settings file lacks any one entry that install maintains, whether it is one of the other
	 * harness's CAT folders, the capacity locks or a startup file, and reports exactly that entry without writing.
	 *
	 * @throws IOException if the fixture cannot be created or the settings cannot be written
	 */
	@Test
	public void eachMissingEntryIsReported() throws IOException
	{
		// Requirement: R-I22
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path userHome = cleanup.add(testDirectory());
			Path home = Files.createDirectories(userHome.resolve(".claude"));
			HarnessInstallation codex = CodexInstallation.fromEnvironment(Map.of(), userHome);
			Path catLocks = userHome.resolve(".cat/locks");
			List<Path> startupFiles = List.of(userHome.resolve(".bashrc"), userHome.resolve(".profile"));
			Integration integration = integration();
			integration.installSandboxEntries(home, codex, catLocks, replacer());
			integration.installReadOnlyEntries(home, startupFiles, replacer());
			Map<String, List<String>> maintained = merged(integration.sandboxEntries(home, codex, catLocks),
				integration.readOnlyEntries(home, startupFiles));
			requireThat(maintained.get(SETTINGS_KEY_ALLOW_WRITE), "allowWrite").isEqualTo(List.of(catLocks.toString()));

			for (Map.Entry<String, List<String>> entry : maintained.entrySet())
			{
				for (String value : entry.getValue())
				{
					Map<String, List<String>> lost = Map.of(entry.getKey(), List.of(value));
					integration.removePermissions(home, lost, replacer());
					String settings = Files.readString(home.resolve("settings.json"));

					Map<String, List<String>> missing = integration.missingEntries(home, List.of(codex), catLocks,
						startupFiles);

					requireThat(missing, "missing").withContext(entry.getKey(), "key").withContext(value, "value").
						isEqualTo(lost);
					requireThat(Files.readString(home.resolve("settings.json")), "settingsAfterCheck").
						isEqualTo(settings);
					integration.installSandboxEntries(home, codex, catLocks, replacer());
					integration.installReadOnlyEntries(home, startupFiles, replacer());
					requireThat(integration.missingEntries(home, List.of(codex), catLocks, startupFiles),
						"missingAfterInstall").isEmpty();
				}
			}
		}
	}

	/**
	 * Returns the strings of a JSON array.
	 *
	 * @param array the array
	 * @return its elements
	 */
	private static List<String> strings(JsonNode array)
	{
		List<String> strings = new ArrayList<>();
		for (JsonNode element : array)
			strings.add(element.asString());
		return strings;
	}

	/**
	 * Merges two sets of entries, listing the entries that both hold for one key once.
	 *
	 * @param first  the first entries
	 * @param second the second entries
	 * @return the merged entries
	 */
	private static Map<String, List<String>> merged(Map<String, List<String>> first,
		Map<String, List<String>> second)
	{
		Map<String, List<String>> merged = new LinkedHashMap<>();
		for (Map<String, List<String>> entries : List.of(first, second))
		{
			for (Map.Entry<String, List<String>> entry : entries.entrySet())
			{
				List<String> values = merged.computeIfAbsent(entry.getKey(), _ -> new ArrayList<>());
				for (String value : entry.getValue())
				{
					if (!values.contains(value))
						values.add(value);
				}
			}
		}
		return merged;
	}

	/**
	 * Sandbox entries keep the user's own entries, do not report an entry that the user already had, and their removal
	 * deletes only what was added, so the user's entry for the capacity locks stays.
	 *
	 * @throws IOException if the fixture cannot be created or the settings cannot be written
	 */
	@Test
	public void sandboxEntriesRemoveOnlyAdded() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path userHome = cleanup.add(testDirectory());
			Path home = Files.createDirectories(userHome.resolve(".claude"));
			HarnessInstallation codex = CodexInstallation.fromEnvironment(Map.of(), userHome);
			Path catLocks = userHome.resolve(".cat/locks");
			String userSettings = "{\"sandbox\":{\"enabled\":true,\"filesystem\":{\"allowWrite\":[" +
				json(userHome.toString()) + "," + json(catLocks.toString()) + "],\"denyWrite\":[\"/etc\"]}}}";
			Path settings = Files.writeString(home.resolve("settings.json"), userSettings);
			Integration integration = integration();

			Map<String, List<String>> added = integration.installSandboxEntries(home, codex, catLocks, replacer());
			integration.removePermissions(home, added, replacer());

			requireThat(added.keySet(), "addedKeys").isEqualTo(Set.of(SETTINGS_KEY_DENY_WRITE));
			requireThat(Files.readString(settings), "settings").isEqualTo("{\n" +
				"  \"sandbox\": {\n" +
				"    \"enabled\": true,\n" +
				"    \"filesystem\": {\n" +
				"      \"allowWrite\": [\n" +
				"        " + json(userHome.toString()) + ",\n" +
				"        " + json(catLocks.toString()) + "\n" +
				"      ],\n" +
				"      \"denyWrite\": [\n" +
				"        \"/etc\"\n" +
				"      ]\n" +
				"    }\n" +
				"  }\n" +
				"}\n");
		}
	}

	/**
	 * A reinstall after CAT granted sandboxed writes to another capacity locks folder, as an earlier installer did
	 * from a wrong user home, leaves the settings granting only the new folder, keeps the user's own entry, and
	 * records the new grant.
	 *
	 * @throws IOException if the fixture cannot be created or the settings cannot be written
	 */
	@Test
	public void reinstallReplacesEarlierLocksGrant() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path userHome = cleanup.add(testDirectory());
			Path home = Files.createDirectories(userHome.resolve(".claude"));
			HarnessInstallation claude = new ClaudeInstallation(home);
			HarnessInstallation codex = CodexInstallation.fromEnvironment(Map.of(), userHome);
			Path wrongLocks = userHome.resolve("account/.cat/locks");
			Path catLocks = userHome.resolve(".cat/locks");
			Path userEntry = userHome.resolve("shared");
			Files.writeString(home.resolve("settings.json"), "{\"sandbox\":{\"filesystem\":{\"allowWrite\":[" +
				json(userEntry.toString()) + "]}}}");
			PluginInstall install = new PluginInstall(integration(), ClaudeProgram.cli(home), replacer(), NO_WAIT);
			install.installEntries(permissionEnvironment(home), home, launcher(home), claude, List.of(codex), wrongLocks,
				userHome.resolve("account/.cat/sessions"), List.of(), false);
			requireThat(Files.readString(home.resolve("settings.json")), "granted").contains(json(wrongLocks.toString()));

			PluginInstall.InstalledEntries entries = install.installEntries(permissionEnvironment(home),
				home, launcher(home), claude,
				List.of(codex), catLocks, userHome.resolve(".cat/sessions"), List.of(), false);

			requireThat(Files.readString(home.resolve("settings.json")), "settings").
				contains(json(userEntry.toString())).contains(json(catLocks.toString())).
				doesNotContain(json(wrongLocks.toString()));
			requireThat(entries.recorded().get(SETTINGS_KEY_ALLOW_WRITE), "recorded").
				isEqualTo(List.of(catLocks.toString()));
		}
	}

	/**
	 * A reinstall after an earlier install denied sandboxed writes to the session launcher's state folder removes that
	 * recorded denial and the folder, and keeps the user's own denial.
	 *
	 * @throws IOException if the fixture cannot be created or the settings cannot be written
	 */
	@Test
	public void reinstallRemovesLauncherState() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path userHome = cleanup.add(testDirectory());
			Path home = Files.createDirectories(userHome.resolve(".claude"));
			HarnessInstallation claude = new ClaudeInstallation(home);
			HarnessInstallation codex = CodexInstallation.fromEnvironment(Map.of(), userHome);
			Path launcherState = PluginInstall.formerLauncherState(userHome);
			Files.createDirectories(launcherState.resolve("claude/launchers/1234"));
			Files.writeString(launcherState.resolve("claude/launchers/1234/heartbeat"), "1");
			Path userEntry = userHome.resolve("private");
			Files.writeString(home.resolve("settings.json"), "{\"sandbox\":{\"filesystem\":{\"denyWrite\":[" +
				json(userEntry.toString()) + "," + json(launcherState.toString()) + "]}}}");
			PermissionRecord.add(InstallerState.of(claude.dataDirectory(), "claude").permissions(),
				Map.of(SETTINGS_KEY_DENY_WRITE, List.of(launcherState.toString())));
			PluginInstall install = new PluginInstall(integration(), ClaudeProgram.cli(home), replacer(), NO_WAIT);

			PluginInstall.InstalledEntries entries = install.installEntries(permissionEnvironment(home),
				home, launcher(home), claude,
				List.of(codex), userHome.resolve(".cat/locks"), launcherState, List.of(), false);

			requireThat(Files.readString(home.resolve("settings.json")), "settings").
				contains(json(userEntry.toString())).doesNotContain(json(launcherState.toString()));
			requireThat(entries.recorded().get(SETTINGS_KEY_DENY_WRITE), "recorded").
				doesNotContain(launcherState.toString()).doesNotContain(userEntry.toString());
			requireThat(Files.exists(launcherState, LinkOption.NOFOLLOW_LINKS), "launcherStateExists").isFalse();
			requireThat(Files.isDirectory(launcherState.getParent()), "catFolderExists").isTrue();
		}
	}

	/**
	 * A reinstall after an earlier install let the runner launchers run outside the sandbox removes those recorded
	 * entries, adds the request server's, and keeps the user's own entry.
	 *
	 * @throws IOException if the fixture cannot be created or the settings cannot be written
	 */
	@Test
	public void reinstallRemovesRecordedRunnerEntries() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path userHome = cleanup.add(testDirectory());
			Path home = Files.createDirectories(userHome.resolve(".claude"));
			HarnessInstallation claude = new ClaudeInstallation(home);
			HarnessInstallation codex = CodexInstallation.fromEnvironment(Map.of(), userHome);
			Path launcher = claude.versionFolder(VERSION).resolve("bin/installer");
			List<String> runners = List.of(pattern(posixCommand(launcher.resolveSibling("claude-runner"))),
				pattern(posixCommand(launcher.resolveSibling("codex-runner"))));
			List<String> allowedRunners = runners.stream().map(runner -> "Bash(" + runner + ")").toList();
			List<String> allowed = new ArrayList<>(allowedRunners);
			allowed.add("Bash(ls)");
			JsonMapper mapper = JsonMapper.builder().build();
			Files.writeString(home.resolve("settings.json"), mapper.writeValueAsString(Map.of(
				"sandbox", Map.of("excludedCommands", runners), "permissions", Map.of("allow", allowed))));
			PermissionRecord.add(InstallerState.of(claude.dataDirectory(), "claude").permissions(),
				Map.of(SETTINGS_KEY_EXCLUDED, runners, SETTINGS_KEY_ALLOW, allowedRunners));
			PluginInstall install = new PluginInstall(new Integration(Platform.LINUX_X64), ClaudeProgram.cli(home),
				replacer(), NO_WAIT);

			PluginInstall.InstalledEntries entries = install.installEntries(permissionEnvironment(home),
				home, launcher, claude, List.of(codex),
				userHome.resolve(".cat/locks"), userHome.resolve(".cat/sessions"), List.of(), false);

			String settings = Files.readString(home.resolve("settings.json"));
			for (String runner : runners)
				requireThat(settings, "settings").doesNotContain(json(runner));
			String server = posixCommand(launcher.resolveSibling("request-server"));
			requireThat(settings, "settings").contains(json(server)).contains(json("Bash(" + server + ")")).
				contains(json("Bash(ls)"));
			requireThat(entries.recorded().get(SETTINGS_KEY_EXCLUDED), "recordedExcluded").contains(server).
				doesNotContainAny(runners);
			requireThat(entries.recorded().get(SETTINGS_KEY_ALLOW), "recordedAllowed").
				contains("Bash(" + server + ")").doesNotContainAny(allowedRunners).doesNotContain("Bash(ls)");
		}
	}

	/**
	 * The read-only entries deny sandboxed commands and Claude Code's file tools writing each file, are reported as
	 * paths that the sandbox may not write, keep a user's own entry of the same setting, and are removed completely;
	 * repeating the call adds nothing.
	 *
	 * @throws IOException if the fixture cannot be created or the settings cannot be written
	 */
	@Test
	public void readOnlyEntriesDenyWritingFiles() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path userHome = cleanup.add(testDirectory());
			Path home = Files.createDirectories(userHome.resolve(".claude"));
			Path settings = Files.writeString(home.resolve("settings.json"),
				"{\"permissions\":{\"deny\":[\"Bash(rm *)\"]}}\n");
			List<Path> files = List.of(userHome.resolve(".bashrc"), userHome.resolve(".zshenv"));
			Integration integration = new Integration(Platform.LINUX_X64);

			Map<String, List<String>> added = integration.installReadOnlyEntries(home, files, replacer());

			Map<String, List<String>> expected = Map.of(
				SETTINGS_KEY_DENY_WRITE, List.of(files.get(0).toString(), files.get(1).toString()),
				"settings.json#permissions.deny", List.of("Edit(/" + files.get(0) + ")", "Edit(/" + files.get(1) + ")"));
			requireThat(added, "added").isEqualTo(expected);
			requireThat(integration.readOnlyEntries(home, files), "maintained").isEqualTo(expected);
			requireThat(integration.installReadOnlyEntries(home, files, replacer()), "repeated").isEmpty();
			requireThat(MAPPER.readTree(Files.readString(settings)).path("permissions").path("deny").toString(),
				"denied").isEqualTo(MAPPER.writeValueAsString(List.of("Bash(rm *)", "Edit(/" + files.get(0) + ")",
					"Edit(/" + files.get(1) + ")")));
			List<EntryGroup> groups = integration.describeEntries(added, launcher(home));
			requireThat(groups, "groups").containsExactly(List.of(
				new EntryGroup(EntryEffect.SANDBOX_MAY_NOT_WRITE, Path.of("settings.json"), "sandbox.filesystem.denyWrite",
					expected.get(SETTINGS_KEY_DENY_WRITE), expected.get(SETTINGS_KEY_DENY_WRITE)),
				new EntryGroup(EntryEffect.SANDBOX_MAY_NOT_WRITE, Path.of("settings.json"), "permissions.deny",
					expected.get(SETTINGS_KEY_DENY_WRITE), expected.get("settings.json#permissions.deny"))));

			integration.removePermissions(home, added, replacer());

			requireThat(Files.readString(settings), "settings").isEqualTo("""
				{
				  "permissions": {
				    "deny": [
				      "Bash(rm *)"
				    ]
				  },
				  "sandbox": {
				    "filesystem": {
				      "denyWrite": []
				    }
				  }
				}
				""");
		}
	}

	/**
	 * Claude Code may run its sandbox on Windows, where the installer's own commands run outside it, so the read-only
	 * entries deny sandboxed commands writing each file there too, and deny Claude Code's file tools the file by its
	 * path as it is, which Claude Code reads as absolute when it starts with a drive.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void readOnlyEntriesDenyWritingOnWindows() throws IOException
	{
		// Requirement: R-I112
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path userHome = cleanup.add(testDirectory());
			Path home = Files.createDirectories(userHome.resolve(".claude"));
			Integration integration = new Integration(Platform.WINDOWS_X64);
			List<Path> files = List.of(userHome.resolve(".bashrc"));

			Map<String, List<String>> expected = Map.of(
				SETTINGS_KEY_DENY_WRITE, List.of(files.getFirst().toString()),
				"settings.json#permissions.deny", List.of("Edit(" + files.getFirst() + ")"));
			requireThat(integration.installReadOnlyEntries(home, files, replacer()), "added").isEqualTo(expected);
			requireThat(integration.readOnlyEntries(home, files), "maintained").isEqualTo(expected);
		}
	}

	/**
	 * The report names the entries that match a version even when the launcher's path holds a backslash, which those
	 * entries escape.
	 *
	 * @throws IOException if the fixture cannot be created or the settings cannot be written
	 */
	@Test
	public void reportNamesEscapedVersionEntries() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path home = cleanup.add(testDirectory());
			Path launcher = home.resolve("plugins\\cache/bin/installer");
			Integration integration = new Integration(Platform.LINUX_X64);
			Map<String, List<String>> added = integration.installPermissions(permissionEnvironment(home),
				home, launcher, replacer(),
					entries ->
					{
					});

			List<EntryGroup> groups = integration.describeEntries(added, launcher);

			Map<String, List<String>> items = new HashMap<>();
			for (EntryGroup group : groups)
				items.put(group.setting(), group.items());
			requireThat(items, "items").isEqualTo(Map.of(
				"sandbox.excludedCommands", List.of("installer install", "installer install", "installer install",
					"installer status", "installer status", "installer status", "installer status", "request-server"),
				"permissions.allow", List.of("installer install", "installer install", "installer status",
					"installer status", "installer status", "installer status", "request-server")));
		}
	}

	/**
	 * The report names each installer operation and the request server that the recorded entries let Claude Code run
	 * outside its sandbox and without asking.
	 *
	 * @throws IOException if the fixture cannot be created or the settings cannot be written
	 */
	@Test
	public void reportNamesRequestServer() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path home = cleanup.add(testDirectory());
			Path launcher = home.resolve("plugins/cache/cat/cat/1.0/bin/installer");
			Integration integration = new Integration(Platform.LINUX_X64);
			Map<String, List<String>> added = integration.installPermissions(permissionEnvironment(home),
				home, launcher, replacer(),
					entries ->
					{
					});

			List<EntryGroup> groups = integration.describeEntries(added, launcher);

			Map<String, List<String>> items = new HashMap<>();
			for (EntryGroup group : groups)
				items.put(group.setting(), group.items());
			requireThat(items, "items").isEqualTo(Map.of(
				"sandbox.excludedCommands", List.of("installer install", "installer install", "installer install",
					"installer status", "installer status", "installer status", "installer status", "request-server"),
				"permissions.allow", List.of("installer install", "installer install", "installer status",
					"installer status", "installer status", "installer status", "request-server")));
		}
	}

	/**
	 * On Windows, every entry names the version folder's PowerShell launcher through PowerShell's fixed
	 * non-interactive form.
	 *
	 * @throws IOException if the fixture cannot be created or the settings cannot be written
	 */
	@Test
	public void permissionsUsePowerShellOnWindows() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path home = cleanup.add(testDirectory());
			Path launcher = launcher(home).resolveSibling("installer.ps1");
			Integration integration = new Integration(Platform.WINDOWS_X64);

			Map<String, List<String>> added = integration.installPermissions(permissionEnvironment(home),
				home, launcher, replacer(),
					entries ->
					{
					});

			String prefix = "powershell.exe -NoProfile -NonInteractive -ExecutionPolicy Bypass -File \"" + launcher +
				"\"";
			requireThat(added.get(SETTINGS_KEY_EXCLUDED), "excluded").isEqualTo(List.of(
				prefix + " install --harness claude", prefix + " install --harness claude latest",
				pattern(prefix + " install --harness claude"), prefix + " status", prefix + " status --harness claude",
				prefix + " status --json", prefix + " status --harness claude --json"));
		}
	}

	/**
	 * Supplies shell-sensitive launcher names; a literal star is supplied only on file systems that accept it.
	 *
	 * @return launcher paths
	 */
	@DataProvider
	public Object[][] launcherNames()
	{
		Path base = Path.of(System.getProperty("cat.installer.test.directory"));
		List<Object[]> cases = new ArrayList<>();
		for (String name : List.of("installer data", "installer $payload;echo hi", "installer's data"))
			cases.add(new Object[] {base.resolve(name + "/bin/installer")});
		try
		{
			cases.add(new Object[] {base.resolve("installer*data/bin/installer")});
		}
		catch (InvalidPathException _)
		{
			// Windows cannot supply a launcher path containing a literal star.
		}
		return cases.toArray(Object[][]::new);
	}

	/**
	 * Entries quote one executable path and keep its literal characters out of the version wildcard.
	 *
	 * @param launcher the absolute installed launcher path
	 * @throws IOException if the fixture cannot be created or the settings cannot be written
	 */
	@Test(dataProvider = "launcherNames")
	public void permissionsQuoteLauncher(Path launcher) throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path home = cleanup.add(testDirectory());

			Map<String, List<String>> added = new Integration(Platform.LINUX_X64).
				installPermissions(permissionEnvironment(home), home, launcher, replacer(),
					entries ->
					{
					});

			requireThat(added, "added").isEqualTo(posixEntries(launcher));
		}
	}

	/**
	 * Permission installation keeps every other member and entry, adds only missing entries, returns only those, and
	 * changes nothing when repeated.
	 *
	 * @throws IOException if the fixture cannot be created or the settings cannot be written
	 */
	@Test
	public void permissionsMergeIdempotently() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path home = cleanup.add(testDirectory());
			Path launcher = launcher(home);
			Map<String, List<String>> expected = platformEntries(launcher);
			String existing = expected.get(SETTINGS_KEY_ALLOW).getFirst();
			Path settings = Files.writeString(home.resolve("settings.json"), "{\"model\":\"opus\"," +
				"\"permissions\":{\"allow\":[\"Bash(ls)\"," + json(existing) + "],\"deny\":[\"Read(.env)\"]}," +
				"\"sandbox\":{\"enabled\":true}}");
			Integration integration = integration();

			Map<String, List<String>> added = integration.installPermissions(permissionEnvironment(home),
				home, launcher, replacer(),
					entries ->
					{
					});
			String merged = Files.readString(settings);
			FileTime modified = Files.getLastModifiedTime(settings);
			Map<String, List<String>> repeated = integration.installPermissions(permissionEnvironment(home),
				home, launcher, replacer(),
					entries ->
					{
					});

			List<String> expectedAllowed = new ArrayList<>(expected.get(SETTINGS_KEY_ALLOW));
			expectedAllowed.removeFirst();
			requireThat(added, "added").isEqualTo(Map.of(SETTINGS_KEY_EXCLUDED, expected.get(SETTINGS_KEY_EXCLUDED),
				SETTINGS_KEY_ALLOW, expectedAllowed));
			requireThat(repeated, "repeated").isEmpty();
			requireThat(Files.getLastModifiedTime(settings), "modified").isEqualTo(modified);
			requireThat(merged, "merged").startsWith("{\n  \"model\": \"opus\",\n  \"permissions\": {\n" +
				"    \"allow\": [\n      \"Bash(ls)\",\n      " + json(existing) + ",\n");
			requireThat(merged, "merged").contains("\"deny\": [\n      \"Read(.env)\"\n    ]");
			requireThat(merged, "merged").contains("\"sandbox\": {\n    \"enabled\": true,\n" +
				"    \"excludedCommands\": [\n");
		}
	}

	/**
	 * Permission removal deletes only the recorded entries that are still present, keeping the user's entries,
	 * members and entries that someone else removed.
	 *
	 * @throws IOException if the fixture cannot be created or the settings cannot be written
	 */
	@Test
	public void removePermissionsKeepsOthers() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path home = cleanup.add(testDirectory());
			Path launcher = launcher(home);
			Path settings = Files.writeString(home.resolve("settings.json"),
				"{\"permissions\":{\"allow\":[\"Bash(ls)\"]},\"theme\":\"dark\"}");
			Integration integration = integration();
			Map<String, List<String>> added = integration.installPermissions(permissionEnvironment(home),
				home, launcher, replacer(),
					entries ->
					{
					});
			String removedByUser = added.get(SETTINGS_KEY_ALLOW).getFirst();
			Files.writeString(settings, Files.readString(settings).replace(json(removedByUser) + ",", ""));

			integration.removePermissions(home, added, replacer());

			requireThat(Files.readString(settings), "settings").isEqualTo("""
				{
				  "permissions": {
				    "allow": [
				      "Bash(ls)"
				    ]
				  },
				  "theme": "dark",
				  "sandbox": {
				    "excludedCommands": []
				  }
				}
				""");
		}
	}

	/**
	 * Permission removal without a settings file changes nothing.
	 *
	 * @throws IOException if the fixture cannot be created or removal fails
	 */
	@Test
	public void removePermissionsAcceptsAbsence() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path home = cleanup.add(testDirectory());

			integration().removePermissions(home, Map.of(SETTINGS_KEY_ALLOW, List.of("Bash(ls)")), replacer());

			requireThat(Files.exists(home.resolve("settings.json")), "settingsCreated").isFalse();
		}
	}

	/**
	 * Install leaves the request server entries that the user added before it, which equal its own, unrecorded, so
	 * uninstall leaves them, as it leaves every entry that CAT did not record, and says nothing about them.
	 *
	 * @throws IOException if the fixture cannot be created or the settings cannot be written
	 */
	@Test
	public void uninstallKeepsUserServerExceptions() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path home = cleanup.add(testDirectory());
			String server = new ClaudeInstallation(home).versionFolder(VERSION).resolve("bin/request-server").
				toString();
			Path settings = Files.writeString(home.resolve("settings.json"), "{\"sandbox\":{\"excludedCommands\":[" +
				json(server) + "]},\"permissions\":{\"allow\":[" + json("Bash(" + server + ")") + "]}}");
			Integration integration = integration();
			Map<String, List<String>> added = integration.installPermissions(permissionEnvironment(home),
				home, launcher(home), replacer(),
					entries ->
					{
					});

			integration.removePermissions(home, added, replacer());
			List<String> retained = integration.describeRetained(home, added);

			requireThat(Files.readString(settings), "settings").isEqualTo("""
				{
				  "sandbox": {
				    "excludedCommands": [
				      %s
				    ]
				  },
				  "permissions": {
				    "allow": [
				      %s
				    ]
				  }
				}
				""".formatted(json(server), json("Bash(" + server + ")")));
			requireThat(retained, "retained").isEmpty();
		}
	}

	/**
	 * Validation accepts an absent settings file and one whose target members are absent or arrays.
	 *
	 * @throws IOException if the fixture cannot be created or validation fails
	 */
	@Test
	public void validationAcceptsChangeable() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path home = cleanup.add(testDirectory());
			Integration integration = integration();
			integration.validateConfiguration(home);
			Files.writeString(home.resolve("settings.json"),
				"{\"sandbox\":{\"excludedCommands\":[]},\"permissions\":{}}");

			integration.validateConfiguration(home);
		}
	}

	/**
	 * Supplies settings that permission installation cannot change safely.
	 *
	 * @return each settings file's content
	 */
	@DataProvider
	public Object[][] malformedSettings()
	{
		return new Object[][] {{"[]"}, {"\"text\""}, {"{"}, {"{} {}"}, {"{\"sandbox\":[]}"}, {"{\"permissions\":1}"},
			{"{\"sandbox\":{\"excludedCommands\":{}}}"}, {"{\"permissions\":{\"allow\":\"Bash(ls)\"}}"},
			{"{\"permissions\":{},\"permissions\":{}}"}, {"{\"sandbox\":{\"filesystem\":[]}}"},
			{"{\"sandbox\":{\"filesystem\":{\"denyWrite\":{}}}}"}};
	}

	/**
	 * Validation and permission installation refuse settings they cannot change safely, changing nothing.
	 *
	 * @param content the settings file's content
	 * @throws IOException if the fixture cannot be created
	 */
	@Test(dataProvider = "malformedSettings")
	public void validationRefusesMalformed(String content) throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path home = cleanup.add(testDirectory());
			Path settings = Files.writeString(home.resolve("settings.json"), content);
			Integration integration = integration();

			requireRefusal(() -> integration.validateConfiguration(home));
			requireRefusal(() -> integration.installPermissions(permissionEnvironment(home),
				home, launcher(home), replacer(),
					entries ->
					{
					}));
			requireRefusal(() -> integration.installSandboxEntries(home, new CodexInstallation(home.resolve("codex")),
				home.resolve("locks"), replacer()));
			requireThat(Files.readString(settings), "settings").isEqualTo(content);
		}
	}

	/**
	 * Validation refuses a settings file that is a symbolic link, which could redirect the change elsewhere.
	 *
	 * @throws IOException if the fixture cannot be created or the refusal is returned
	 */
	@Test(expectedExceptions = IOException.class, expectedExceptionsMessageRegExp = ".*symbolic link.*")
	public void validationRefusesLink() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path home = cleanup.add(testDirectory());
			Path target = Files.writeString(home.resolve("elsewhere.json"), "{}");
			Files.createSymbolicLink(home.resolve("settings.json"), target);

			integration().validateConfiguration(home);
		}
	}

	/**
	 * Runs an operation that must refuse with an {@link IOException}.
	 *
	 * @param operation the operation
	 */
	private static void requireRefusal(Operation operation)
	{
		try
		{
			operation.run();
		}
		catch (IOException _)
		{
			return;
		}
		throw new AssertionError("The operation accepted settings that it cannot change safely");
	}

	/**
	 * An operation that may fail with an {@link IOException}.
	 */
	@FunctionalInterface
	private interface Operation
	{
		/**
		 * Runs the operation.
		 *
		 * @throws IOException if the operation fails
		 */
		void run() throws IOException;
	}

	/**
	 * Returns the entries that a POSIX launcher receives.
	 *
	 * @param launcher the launcher's absolute path
	 * @return the entries keyed as {@link HarnessIntegration#installPermissions} returns them
	 */
	private static Map<String, List<String>> posixEntries(Path launcher)
	{
		return entries(posixCommand(launcher), serverEntries(launcher));
	}

	/**
	 * Returns the entries that the launcher of the platform that runs the test receives.
	 *
	 * @param launcher the launcher's absolute path
	 * @return the entries keyed as {@link HarnessIntegration#installPermissions} returns them
	 */
	private static Map<String, List<String>> platformEntries(Path launcher)
	{
		if (Platform.current().isWindows())
			return entries(launcherCommand(launcher), List.of());
		return entries(launcherCommand(launcher), serverEntries(launcher));
	}

	/**
	 * Returns the entries that let the request server beside a POSIX installer launcher run.
	 *
	 * @param launcher the installer launcher's absolute path
	 * @return the server's entry, without {@code Bash(...)}
	 */
	private static List<String> serverEntries(Path launcher)
	{
		return List.of(posixCommand(launcher.resolveSibling("request-server")));
	}

	/**
	 * Returns the entries for a launcher command.
	 *
	 * @param command the shell text that runs the launcher
	 * @param servers the entries of the request server beside it, without {@code Bash(...)}
	 * @return the entries keyed as {@link HarnessIntegration#installPermissions} returns them
	 */
	private static Map<String, List<String>> entries(String command, List<String> servers)
	{
		String install = command + " install --harness claude";
		List<String> excluded = new ArrayList<>(List.of(install, install + " latest", pattern(install),
			command + " status", command + " status --harness claude", command + " status --json",
			command + " status --harness claude --json"));
		excluded.addAll(servers);
		List<String> allowed = new ArrayList<>(List.of("Bash(" + install + ")", "Bash(" + pattern(install) + ")",
			"Bash(" + command + " status)", "Bash(" + command + " status --harness claude)",
			"Bash(" + command + " status --json)", "Bash(" + command + " status --harness claude --json)"));
		for (String server : servers)
			allowed.add("Bash(" + server + ")");
		return Map.of(SETTINGS_KEY_EXCLUDED, List.copyOf(excluded), SETTINGS_KEY_ALLOW, List.copyOf(allowed));
	}

	/**
	 * Returns the shell text that runs a POSIX launcher.
	 *
	 * @param launcher the launcher's absolute path
	 * @return the quoted path
	 */
	private static String posixCommand(Path launcher)
	{
		// Claude's wildcard classification ignores shell quotes, so a literal star outside the quoted path is escaped.
		return ShellQuoting.posix(launcher.toString()).replace("*", "'\\*'");
	}

	/**
	 * Returns the shell text that runs a launcher on the platform that runs the test.
	 *
	 * @param launcher the launcher's absolute path
	 * @return on Windows, PowerShell's fixed non-interactive form for the launcher script; elsewhere, the quoted path
	 */
	private static String launcherCommand(Path launcher)
	{
		if (Platform.current().isWindows())
			return "powershell.exe -NoProfile -NonInteractive -ExecutionPolicy Bypass -File \"" + launcher + "\"";
		return posixCommand(launcher);
	}

	/**
	 * Returns the matcher pattern that accepts one exact command followed by a version argument.
	 *
	 * @param command the exact command
	 * @return the pattern, whose escapes keep the command's characters literal
	 */
	private static String pattern(String command)
	{
		return command.replace("\\", "\\\\").replace("*", "\\*") + " *";
	}

	/**
	 * Returns a string as a JSON string literal.
	 *
	 * @param value the string
	 * @return the quoted, escaped literal
	 */
	private static String json(String value)
	{
		return "\"" + value.replace("\\", "\\\\").replace("\"", "\\\"") + "\"";
	}

	/**
	 * Returns a replacer whose test-owned files never need a retry wait.
	 *
	 * @return the replacer
	 */
	private static FileReplacer replacer()
	{
		return new FileReplacer(Platform.current(), () ->
		{
		}, Clock.systemUTC());
	}

	/**
	 * Creates an integration for the current platform.
	 *
	 * @return the integration
	 */
	private static Integration integration()
	{
		return new Integration(Platform.current());
	}

	/**
	 * Writes a plugin version's folder, as install copies it from the plugin archive, with the marketplace metadata
	 * that the archive ships: a {@code cat} entry stamped with the plugin version.
	 *
	 * @param home    the configuration directory
	 * @param version the plugin version
	 * @return the version folder
	 * @throws IOException if the files cannot be written
	 */
	private static Path writeVersionFolder(Path home, PluginVersion version) throws IOException
	{
		Path versionFolder = new ClaudeInstallation(home).versionFolder(version);
		Path metadata = versionFolder.resolve("install/claude-marketplace.json");
		Files.createDirectories(metadata.getParent());
		Files.writeString(metadata, """
			{"name": "cat", "owner": {"name": "cowwoc"}, "plugins": [{"name": "cat", "source": "./plugins/cat",
			"version": "%s"}]}
			""".formatted(version));
		return versionFolder;
	}

	/**
	 * Returns the folder that the marketplace manifest names as CAT's source.
	 *
	 * @param home the configuration directory
	 * @return the absolute folder: the manifest's source for the {@code cat} plugin, resolved against the marketplace
	 * 	directory
	 * @throws IOException if the manifest cannot be read or has no {@code cat} plugin
	 */
	private static Path manifestSource(Path home) throws IOException
	{
		ClaudeInstallation installation = new ClaudeInstallation(home);
		JsonNode manifest = MAPPER.readTree(Files.readString(installation.marketplaceManifest()));
		for (JsonNode plugin : manifest.path("plugins"))
		{
			if (plugin.path("name").asString().equals("cat"))
				return installation.marketplaceRoot().resolve(plugin.path("source").asString()).normalize();
		}
		throw new AssertionError("The marketplace manifest has no cat plugin: " + manifest);
	}

	/**
	 * Returns the installer launcher in a configuration directory's version folder of {@link #VERSION}, as the
	 * platform that runs the test names it.
	 *
	 * @param home the configuration directory
	 * @return the launcher's absolute path
	 */
	private static Path launcher(Path home)
	{
		return launcher(home, VERSION);
	}

	/**
	 * Returns the installer launcher in a configuration directory's version folder, as the platform that runs the
	 * test names it: {@code bin/installer.ps1} on Windows and {@code bin/installer} elsewhere.
	 *
	 * @param home    the configuration directory
	 * @param version the plugin version
	 * @return the launcher's absolute path
	 */
	private static Path launcher(Path home, PluginVersion version)
	{
		String name = "bin/installer";
		if (Platform.current().isWindows())
			name += ".ps1";
		return new ClaudeInstallation(home).versionFolder(version).resolve(name);
	}

	/**
	 * The user-level settings' write grants and denials are what the installer warns of: the {@code allowWrite} and
	 * {@code additionalDirectories} entries are grants that name the setting and the file that holds them, an entry
	 * that holds a wildcard grants nothing on Linux, where the sandbox drops it, a relative entry of the user's settings
	 * is a certain grant of the folder below the configuration folder, and {@code denyWrite} entries are denials.
	 *
	 * @throws IOException if the test directory cannot be used
	 */
	@Test
	public void readsUserSandboxWrites() throws IOException
	{
		// Requirement: R-I28
		// Requirement: R-I26
		// Requirement: R-I55
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path userHome = cleanup.add(testDirectory()).toRealPath();
			Path home = Files.createDirectories(userHome.resolve(".claude"));
			Path settings = home.resolve("settings.json");
			Files.writeString(settings, """
				{"sandbox":{"enabled":true,"filesystem":{"allowWrite":["~/tools","bin","~/*.glob"],
				"denyWrite":["~/tools/private"]}},
				"permissions":{"additionalDirectories":["~/extra"]}}
				""");

			SandboxWrites writes = noManagedSettings().sandboxWrites(home, userHome, null, Optional.empty());

			WriteGrant tools = grant(writes, userHome.resolve("tools"));
			requireThat(tools.possible(), "toolsPossible").isFalse();
			requireThat(tools.setting(), "setting").contains("sandbox.filesystem.allowWrite").
				contains(settings.toString());
			requireThat(grant(writes, userHome.resolve("extra")).setting(), "additionalSetting").
				contains("permissions.additionalDirectories").contains(settings.toString());
			requireThat(grant(writes, home.resolve("bin")).possible(), "relativePossible").isFalse();
			requireThat(writes.grants().stream().anyMatch(grant -> grant.path().equals(userHome)), "wildcard").isFalse();
			requireThat(writes.denials(), "denials").contains(userHome.resolve("tools/private"));
			requireThat(writes.problems(), "problems").isEmpty();
		}
	}

	/**
	 * The reading applies the facts of the release that the installed Claude Code names: 2.1.318 lets the sandbox
	 * write no folder of the user's home without a setting, and 2.1.337 lets it write {@code .npm/_logs}.
	 *
	 * @param release             the release that the program names
	 * @param grantsNpmLogFolder {@code true} if the release's sandbox may write the folder without a setting
	 * @throws IOException if the test directory cannot be used
	 */
	@Test(dataProvider = "releasesByBuiltInWrites")
	public void readsSandboxWritesByInstalledRelease(String release, boolean grantsNpmLogFolder) throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path userHome = cleanup.add(testDirectory()).toRealPath();
			Path home = Files.createDirectories(userHome.resolve(".claude"));
			Files.writeString(home.resolve("settings.json"), "{\"sandbox\":{\"enabled\":true}}");

			SandboxWrites writes = noManagedSettings().sandboxWrites(home, userHome, null,
				Optional.of(answering(new CommandResult(0, release + " (Claude Code)\n"))));

			requireThat(writes.grants().stream().anyMatch(grant -> grant.path().equals(userHome.resolve(".npm/_logs"))),
				"grantsNpmLogFolder").isEqualTo(grantsNpmLogFolder);
		}
	}

	/**
	 * Returns releases whose sandboxes differ in the folders that they let commands write without a setting.
	 *
	 * @return each release, and whether its sandbox may write {@code .npm/_logs}
	 */
	@DataProvider
	public static Object[][] releasesByBuiltInWrites()
	{
		return new Object[][]{{"2.1.318", false}, {"2.1.337", true}};
	}

	/**
	 * A program whose release cannot be read, because it fails, names none or cannot be run, leaves the reading to the
	 * newest facts.
	 *
	 * @param answer the program's answer to {@code --version}, or empty if the program cannot be run
	 * @throws IOException if the test directory cannot be used
	 */
	@Test(dataProvider = "unreadableReleases")
	public void readsWritesByNewestFactsWithoutRelease(Optional<CommandResult> answer) throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path userHome = cleanup.add(testDirectory()).toRealPath();
			Path home = Files.createDirectories(userHome.resolve(".claude"));
			Files.writeString(home.resolve("settings.json"), "{\"sandbox\":{\"enabled\":true}}");

			SandboxWrites writes = noManagedSettings().sandboxWrites(home, userHome, null,
				Optional.of(answering(answer.orElse(null))));

			grant(writes, userHome.resolve(".npm/_logs"));
		}
	}

	/**
	 * Returns the answers that name no release.
	 *
	 * @return each answer
	 */
	@DataProvider
	public static Object[][] unreadableReleases()
	{
		return new Object[][]
		{
			{Optional.of(new CommandResult(1, "2.1.318 (Claude Code)\n"))},
			{Optional.of(new CommandResult(0, "Claude Code\n"))},
			{Optional.empty()}
		};
	}

	/**
	 * Returns a program that gives one answer to every command.
	 *
	 * @param answer the answer, or {@code null} for a program that cannot be run
	 * @return the program
	 */
	private static HarnessCli answering(CommandResult answer)
	{
		return new HarnessCli()
		{
			@Override
			public CommandResult run(List<String> arguments) throws IOException
			{
				if (answer == null)
					throw new IOException("The program cannot be run");
				return answer;
			}

			@Override
			public Process start(List<String> arguments) throws IOException
			{
				throw new IOException("The write reading starts no conversation");
			}
		};
	}

	/**
	 * Settings that never enable the sandbox give no grant to warn of, in the user's settings, the managed settings
	 * and the project's settings alike, because with no sandbox nothing is protected to begin with.
	 *
	 * @throws IOException if the test directory cannot be used
	 */
	@Test
	public void readsNoWritesWhenNoSandboxIsSet() throws IOException
	{
		// Requirement: R-I26
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path userHome = cleanup.add(testDirectory()).toRealPath();
			Path home = Files.createDirectories(userHome.resolve(".claude"));
			Files.writeString(home.resolve("settings.json"), "{\"sandbox\":{\"filesystem\":{\"allowWrite\":[" +
				json(userHome.resolve("tools")) + "]}},\"permissions\":{\"additionalDirectories\":[" +
				json(userHome.resolve("extra")) + "]}}");
			Path managed = Files.createDirectories(userHome.resolve("managed"));
			Files.writeString(managed.resolve("managed-settings.json"), "{\"sandbox\":{\"filesystem\":" +
				"{\"allowWrite\":[" + json(userHome.resolve("from-managed")) + "]}}}");
			Path repository = Files.createDirectories(userHome.resolve("repository"));
			Files.createDirectories(repository.resolve(".git"));
			Path projectFile = repository.resolve(".claude/settings.json");
			Files.createDirectories(projectFile.getParent());
			Files.writeString(projectFile, "{\"sandbox\":{\"filesystem\":{\"allowWrite\":[" +
				json(userHome.resolve("from-project")) + "]}}}");

			SandboxWrites writes = new Integration(Platform.LINUX_X64, List.of(managed)).
				sandboxWrites(home, userHome, repository, Optional.empty());

			requireThat(writes.grants(), "grants").isEmpty();
			requireThat(writes.problems(), "problems").isEmpty();
		}
	}

	/**
	 * Claude Code may run its sandbox on native Windows, so settings that enable its sandbox and grant writes to a
	 * folder give the grants there, in the user's settings, the managed settings and the project's settings alike, as
	 * the same settings do on Linux and macOS.
	 *
	 * @throws IOException if the test directory cannot be used
	 */
	@Test
	public void readsWritesOnNativeWindows() throws IOException
	{
		// Requirement: R-I26
		// Requirement: R-I112
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path userHome = cleanup.add(testDirectory()).toRealPath();
			Path home = Files.createDirectories(userHome.resolve(".claude"));
			Files.writeString(home.resolve("settings.json"), "{\"sandbox\":{\"enabled\":true,\"filesystem\":" +
				"{\"allowWrite\":[" + json(userHome.resolve("tools")) + "]}}}");
			Path managed = Files.createDirectories(userHome.resolve("managed"));
			Files.writeString(managed.resolve("managed-settings.json"), "{\"sandbox\":{\"enabled\":true," +
				"\"filesystem\":{\"allowWrite\":[" + json(userHome.resolve("from-managed")) + "]}}}");
			Path repository = Files.createDirectories(userHome.resolve("repository"));
			Files.createDirectories(repository.resolve(".git"));
			Path projectFile = repository.resolve(".claude/settings.json");
			Files.createDirectories(projectFile.getParent());
			Files.writeString(projectFile, "{\"sandbox\":{\"enabled\":true,\"filesystem\":{\"allowWrite\":[" +
				json(userHome.resolve("from-project")) + "]}}}");

			for (Platform platform : List.of(Platform.WINDOWS_X64, Platform.WINDOWS_ARM64))
			{
				SandboxWrites writes = new Integration(platform, List.of(managed)).
					sandboxWrites(home, userHome, repository, Optional.empty());

				requireThat(writes.grants().stream().map(WriteGrant::path).toList(), "paths").
					withContext(platform, "platform").
					contains(userHome.resolve("tools")).contains(userHome.resolve("from-managed")).
					contains(userHome.resolve("from-project"));
				requireThat(writes.problems(), "problems").withContext(platform, "platform").isEmpty();
			}
			// The Linux and macOS platforms name the managed settings' Unix locations, which are not absolute paths on
			// a Windows host
			if (Platform.current().isWindows())
				return;
			for (Platform platform : List.of(Platform.LINUX_X64, Platform.MACOS_ARM64))
			{
				SandboxWrites writes = new Integration(platform, List.of(managed)).
					sandboxWrites(home, userHome, repository, Optional.empty());

				requireThat(writes.grants().stream().map(WriteGrant::path).toList(), "paths").
					withContext(platform, "platform").
					contains(userHome.resolve("tools")).contains(userHome.resolve("from-managed")).
					contains(userHome.resolve("from-project"));
			}
		}
	}

	/**
	 * A home with no settings file gives no grants and no problem, and a settings file that is not JSON is a problem
	 * that names the file, so that the user does not take a missing warning for a folder that is safe.
	 *
	 * @throws IOException if the test directory cannot be used
	 */
	@Test
	public void reportsBadSettingsAsProblems() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path userHome = cleanup.add(testDirectory()).toRealPath();
			Path home = Files.createDirectories(userHome.resolve(".claude"));
			Integration integration = noManagedSettings();

			SandboxWrites missing = integration.sandboxWrites(home, userHome, null, Optional.empty());

			requireThat(missing.grants(), "missingGrants").isEmpty();
			requireThat(missing.problems(), "missingProblems").isEmpty();

			Path settings = Files.writeString(home.resolve("settings.json"), "{not json");

			SandboxWrites malformed = integration.sandboxWrites(home, userHome, null, Optional.empty());

			requireThat(malformed.grants(), "malformedGrants").isEmpty();
			requireThat(String.join("\n", malformed.problems()), "malformedProblems").contains(settings.toString());
		}
	}

	/**
	 * The installer also reads the managed settings of the machine and the settings of the project that holds its
	 * working directory: a managed grant is a grant, and a project grant is a possible grant, because the installer
	 * cannot tell that the session's project is that folder. The project is the folders from the working directory up
	 * to the nearest folder that holds a {@code .git} entry.
	 *
	 * @throws IOException if the test directory cannot be used
	 */
	@Test
	public void readsManagedAndProjectSettings() throws IOException
	{
		// Requirement: R-I28
		// Requirement: R-I26
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path userHome = cleanup.add(testDirectory()).toRealPath();
			Path home = Files.createDirectories(userHome.resolve(".claude"));
			Path managed = Files.createDirectories(userHome.resolve("managed"));
			Path managedFile = Files.writeString(managed.resolve("managed-settings.json"),
				"{\"sandbox\":{\"enabled\":true,\"filesystem\":{\"allowWrite\":[" + json(userHome.resolve("from-managed")) +
				"]}}}");
			Path repository = Files.createDirectories(userHome.resolve("repository"));
			Files.createDirectories(repository.resolve(".git"));
			Path inner = Files.createDirectories(repository.resolve("modules/inner"));
			Path projectFile = repository.resolve(".claude/settings.json");
			Files.createDirectories(projectFile.getParent());
			Files.writeString(projectFile, "{\"sandbox\":{\"filesystem\":{\"allowWrite\":[" +
				json(userHome.resolve("from-project")) + "]}}}");

			SandboxWrites writes = new Integration(Platform.LINUX_X64, List.of(managed)).
				sandboxWrites(home, userHome, inner, Optional.empty());

			WriteGrant fromManaged = grant(writes, userHome.resolve("from-managed"));
			requireThat(fromManaged.possible(), "managedPossible").isFalse();
			requireThat(fromManaged.setting(), "managedSetting").contains(managedFile.toString());
			WriteGrant fromProject = grant(writes, userHome.resolve("from-project"));
			requireThat(fromProject.possible(), "projectPossible").isTrue();
			requireThat(fromProject.setting(), "projectSetting").contains(projectFile.toString());
		}
	}

	/**
	 * The installer reads project settings only from the folders between its working directory and the nearest
	 * repository root, so that it does not read the settings of unrelated folders above them.
	 *
	 * @throws IOException if the test directory cannot be used
	 */
	@Test
	public void readsProjectSettingsToRepositoryRoot() throws IOException
	{
		// Requirement: R-I28
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path userHome = cleanup.add(testDirectory()).toRealPath();
			Path home = Files.createDirectories(userHome.resolve(".claude"));
			Files.writeString(home.resolve("settings.json"), "{\"sandbox\":{\"enabled\":true}}");
			Path outer = Files.createDirectories(userHome.resolve("outer"));
			Path repository = Files.createDirectories(outer.resolve("repository"));
			Files.createDirectories(repository.resolve(".git"));
			Files.createDirectories(outer.resolve(".claude"));
			Files.writeString(outer.resolve(".claude/settings.json"), "{\"sandbox\":{\"filesystem\":" +
				"{\"allowWrite\":[" + json(userHome.resolve("from-outer")) + "]}}}");
			Files.createDirectories(repository.resolve(".claude"));
			Files.writeString(repository.resolve(".claude/settings.json"), "{\"sandbox\":{\"filesystem\":" +
				"{\"allowWrite\":[" + json(userHome.resolve("from-repository")) + "]}}}");

			SandboxWrites writes = noManagedSettings().sandboxWrites(home, userHome, repository, Optional.empty());

			requireThat(writes.grants().stream().map(WriteGrant::path).toList(), "paths").
				contains(userHome.resolve("from-repository")).doesNotContain(userHome.resolve("from-outer"));
		}
	}

	/**
	 * Returns an integration that finds no managed settings, whatever the machine holds.
	 *
	 * @return the integration
	 */
	private static Integration noManagedSettings()
	{
		return new Integration(Platform.LINUX_X64, List.of());
	}

	/**
	 * Returns the grant of a folder.
	 *
	 * @param writes the sandbox writes
	 * @param folder the folder
	 * @return the first grant of the folder
	 */
	private static WriteGrant grant(SandboxWrites writes, Path folder)
	{
		List<WriteGrant> grants = writes.grants().stream().filter(candidate -> candidate.path().equals(folder)).toList();
		requireThat(grants, "grants").withContext(folder, "folder").withContext(writes, "writes").isNotEmpty();
		return grants.getFirst();
	}

	/**
	 * Returns a path as a JSON string.
	 *
	 * @param path the path
	 * @return the JSON string, with its quotes
	 */
	private static String json(Path path)
	{
		return MAPPER.writeValueAsString(path.toString());
	}

	/**
	 * Returns an absolute path beneath this module's test directory without creating it.
	 *
	 * @param relative the path relative to the test directory
	 * @return the absolute, normalized path
	 */
	private static Path absoluteTestPath(String relative)
	{
		return Path.of(System.getProperty("cat.installer.test.directory")).toAbsolutePath().resolve(relative).
			normalize();
	}

	/**
	 * Creates a test-owned directory beneath this module's build directory.
	 *
	 * @return the new directory, registered by the caller with its cleanup scope
	 * @throws IOException if the directory cannot be created
	 */
	private static Path testDirectory() throws IOException
	{
		Path base = Path.of(System.getProperty("cat.installer.test.directory"));
		Files.createDirectories(base);
		return Files.createTempDirectory(base, "integration-");
	}
}
