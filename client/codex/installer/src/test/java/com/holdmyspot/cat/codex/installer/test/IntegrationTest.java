package com.holdmyspot.cat.codex.installer.test;

import static com.holdmyspot.cat.common.installer.contract.test.HarnessIntegrationContract.permissionEnvironment;
import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.codex.layout.CodexSystemFolder;
import com.holdmyspot.cat.codex.installer.CodexIntegration;
import com.holdmyspot.cat.codex.installer.CodexPluginCommand;
import com.holdmyspot.cat.codex.installer.InstallerRules;
import com.holdmyspot.cat.common.FileReplacer;
import com.holdmyspot.cat.common.Platform;
import com.holdmyspot.cat.common.SandboxWrites;
import com.holdmyspot.cat.common.WriteGrant;
import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.installation.PluginVersion;
import com.holdmyspot.cat.common.installer.activation.CommandResult;
import com.holdmyspot.cat.common.installer.activation.EntryEffect;
import com.holdmyspot.cat.common.installer.activation.EntryGroup;
import com.holdmyspot.cat.common.installer.activation.HarnessIntegration;
import com.holdmyspot.cat.common.installer.activation.SessionProgram;
import com.holdmyspot.cat.common.runner.policy.ProcessDescription;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.ServiceLoader;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.testng.annotations.DataProvider;
import org.testng.annotations.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Tests the Codex harness integration through its installer contract.
 */
public final class IntegrationTest
{
	/**
	 * Quotes paths as the rules file writes them.
	 */
	private static final JsonMapper MAPPER = JsonMapper.builder().build();
	/**
	 * Matches one rule of a Codex execution-policy file: its pattern and its decision.
	 */
	private static final Pattern PREFIX_RULE = Pattern.compile(
		"prefix_rule\\(pattern=(\\[.*]), decision=(\"[^\"]*\")\\)");

	/**
	 * The release's marketplace metadata in the fixtures.
	 */
	private static final String METADATA = "{\"name\":\"cat\",\"plugins\":[]}\n";

	/**
	 * The plugin version of the activated release, which names its build.
	 */
	private static final String VERSION = "1.0+b0123456789ab";

	/**
	 * The plugin version of an earlier build of the same release.
	 */
	private static final String EARLIER_VERSION = "1.0+bfedcba987654";

	/**
	 * Setup finds the Codex command-line program {@code codex}.
	 */
	@Test
	public void namesCodexProgram()
	{
		// Requirement: R-I24
		requireThat(provider().programName(), "programName").isEqualTo("codex");
	}

	/**
	 * Install warns when the first {@code codex} on the search path is not the recorded program.
	 */
	@Test
	public void warnsOfOtherProgramOnPath()
	{
		requireThat(provider().warnsOfOtherProgram(), "warnsOfOtherProgram").isTrue();
	}

	/**
	 * The program of the session that runs the installer is that of the nearest parent process named {@code codex},
	 * skipping Codex's sandbox helper.
	 */
	@Test
	public void sessionProgramIsNearestCodexParent()
	{
		List<ProcessDescription> ancestors = List.of(parent("/bin/sh", "sh"),
			parent("/opt/codex/bin/codex", "codex-linux-sandbox"), parent("/opt/codex/bin/codex", "codex"),
			parent("/usr/local/bin/codex", "codex"));

		Optional<SessionProgram> session = provider().sessionProgram(ancestors, Map.of("CODEX_THREAD_ID", "a"));

		requireThat(session, "session").
			isEqualTo(Optional.of(new SessionProgram(Optional.of(Path.of("/opt/codex/bin/codex")))));
	}

	/**
	 * A Codex thread runs the installer when {@code CODEX_THREAD_ID} is set, so without a parent process named
	 * {@code codex} the session's program cannot be identified.
	 */
	@Test
	public void threadWithoutCodexParentIsUnidentified()
	{
		Optional<SessionProgram> session = provider().sessionProgram(List.of(parent("/bin/sh", "sh")),
			Map.of("CODEX_THREAD_ID", "a"));

		requireThat(session, "session").isEqualTo(Optional.of(new SessionProgram(Optional.empty())));
	}

	/**
	 * Without a parent process named {@code codex} and without a thread, no Codex session runs the installer.
	 */
	@Test
	public void terminalRunsNoCodexSession()
	{
		Optional<SessionProgram> session = provider().sessionProgram(List.of(parent("/bin/bash", "bash")), Map.of());

		requireThat(session, "session").isEmpty();
	}

	/**
	 * Returns a parent process.
	 *
	 * @param command      the program that the process runs
	 * @param argumentZero the first word of its command line
	 * @return the process
	 */
	private static ProcessDescription parent(String command, String argumentZero)
	{
		return new ProcessDescription(1, Optional.empty(), Optional.of(command), Optional.of(argumentZero),
			Optional.of(List.of()));
	}

	/**
	 * Codex's uninstall leaves CAT's Claude credential file of the user's home folder, which serves Claude sessions,
	 * and removes nothing else of the home folder as a secret either.
	 *
	 * @throws IOException if the fixture home cannot be written or read
	 */
	@Test
	public void leavesClaudeCredentialFile() throws IOException
	{
		// Requirement: R-I18
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path userHome = cleanup.add(Files.createTempDirectory(testRoot(), "codex-uninstall-")).toRealPath();
			Path credential = Files.writeString(Files.createDirectories(userHome.resolve(".cat/claude")).
				resolve(".credentials.json"), """
				{"format_version": 1, "token": "sk-ant-oat01-fixture"}
				""");

			List<Path> removed = provider().removeUserSecrets(userHome);

			requireThat(removed, "removed").isEmpty();
			requireThat(credential, "credential").isRegularFile();
		}
	}

	/**
	 * Codex's uninstall in an environment that names no home folder for the user says nothing about the home folder,
	 * because it removes no file of it.
	 */
	@Test
	public void describesNoUnsearchedSecrets()
	{
		// Requirement: R-I18
		requireThat(provider().describeUnsearchedUserSecrets(), "sentences").isEmpty();
	}

	/**
	 * Codex runs the version folder with the greatest name, so a version folder whose name is greater than the
	 * registered version's would run instead of it, and one whose name is smaller would not.
	 */
	@Test
	public void greaterVersionFolderRunsInstead()
	{
		HarnessIntegration provider = provider();
		// The names are not semantic versions, so Codex compares them character by character
		PluginVersion smaller = PluginVersion.parse("1.0+b0123456789ab");
		PluginVersion greater = PluginVersion.parse("1.0+bfedcba987654");
		PluginVersion later = PluginVersion.parse("1.1+b000000000001");

		requireThat(provider.runsInstead(greater, smaller), "greaterBuild").isTrue();
		requireThat(provider.runsInstead(smaller, greater), "smallerBuild").isFalse();
		requireThat(provider.runsInstead(later, greater), "laterRelease").isTrue();
		requireThat(provider.runsInstead(greater, later), "earlierRelease").isFalse();
	}

	/**
	 * The recorded environment holds the user's home variable as given and names a home other than Codex's default
	 * in {@code CODEX_HOME}.
	 *
	 * @throws IOException if the environment is refused
	 */
	@Test
	public void environmentRecordsCodexHome() throws IOException
	{
		// Requirement: R-I24
		Path userHome = absoluteTestPath("user");
		Path home = absoluteTestPath("codex-home");

		Map<String, String> variables = provider().programEnvironment(home, Map.of(userHomeVariable(),
			userHome.toString(), "CODEX_SECRET", "not recorded"));

		requireThat(variables, "variables").isEqualTo(Map.of(userHomeVariable(), userHome.toString(), "CODEX_HOME",
			home.toString()));
	}

	/**
	 * The recorded environment leaves {@code CODEX_HOME} unset when the home is Codex's default,
	 * {@code <user home>/.codex}.
	 *
	 * @throws IOException if the environment is refused
	 */
	@Test
	public void environmentOmitsDefaultCodexHome() throws IOException
	{
		Path userHome = absoluteTestPath("user");

		Map<String, String> variables = provider().programEnvironment(userHome.resolve(".codex"),
			Map.of(userHomeVariable(), userHome.toString()));

		requireThat(variables, "variables").isEqualTo(Map.of(userHomeVariable(), userHome.toString()));
	}

	/**
	 * A program that answers {@code --version} with status 0 is accepted as Codex.
	 *
	 * @throws IOException if the answer is refused
	 */
	@Test
	public void identityAcceptsWorkingCodex() throws IOException
	{
		// Requirement: R-I24
		provider().requireIdentity(new CommandResult(0, "codex-cli 0.130.0\n"));
	}

	/**
	 * A program whose {@code --version} fails is refused, naming what the user must reinstall.
	 *
	 * @throws IOException if the answer is refused
	 */
	@Test(expectedExceptions = IOException.class,
		expectedExceptionsMessageRegExp = "(?s).*failed with status 3; reinstall Codex.*")
	public void identityRefusesFailingCodex() throws IOException
	{
		// Requirement: R-I24
		provider().requireIdentity(new CommandResult(3, "broken\n"));
	}

	/**
	 * Registration adds the marketplace, then the plugin, through Codex.
	 *
	 * @throws IOException if the test directory cannot be created
	 */
	@Test
	public void registrationAddsMarketplaceThenPlugin() throws IOException
	{
		Path root = testRoot().resolve("marketplace");

		List<CodexPluginCommand> commands = CodexPluginCommand.registration(root);

		requireThat(commands.stream().map(CodexPluginCommand::arguments).toList(), "arguments").isEqualTo(List.of(
			List.of("plugin", "marketplace", "add", root.toString()), List.of("plugin", "add", "cat@cat")));
	}

	/**
	 * Registration writes the marketplace metadata from the activated release.
	 *
	 * @throws IOException if a fixture cannot be written or read
	 */
	@Test
	public void preparationWritesMarketplaceMetadata() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path home = cleanup.add(Files.createTempDirectory(testRoot(), "home-"));
			activate(home);

			CodexIntegration.prepareRegistration(home, PluginVersion.parse(VERSION), replacer());

			requireThat(Files.readString(home.resolve("plugins/cat-marketplace/.agents/plugins/marketplace.json")),
				"marketplace").isEqualTo(METADATA);
		}
	}

	/**
	 * Registration replaces an outdated marketplace manifest although the file system refuses the first attempt, as
	 * Windows does while another process reads the file.
	 *
	 * @throws IOException if a fixture cannot be written or read
	 */
	@Test
	public void preparationRetriesRefusedManifest() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path home = cleanup.add(Files.createTempDirectory(testRoot(), "home-"));
			activate(home);
			Path manifest = home.resolve("plugins/cat-marketplace/.agents/plugins/marketplace.json");
			write(manifest, "{\"name\": \"outdated\"}\n");
			TransientRefusal refusal = new TransientRefusal(manifest);

			CodexIntegration.prepareRegistration(home, PluginVersion.parse(VERSION), refusal.replacer());

			requireThat(Files.readString(manifest), "marketplace").isEqualTo(METADATA);
			requireThat(refusal.pauses(), "pauses").isEqualTo(1);
		}
	}

	/**
	 * Registration refuses, before it runs Codex, when CAT's marketplace source holds another version than the one
	 * that it is asked to register, because Codex copies the source into the folder of the version that it states.
	 *
	 * @throws IOException if a fixture cannot be written or read
	 */
	@Test
	public void refusesSourceOfOtherVersion() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path home = cleanup.add(Files.createTempDirectory(testRoot(), "home-"));
			activate(home);

			try
			{
				CodexIntegration.prepareRegistration(home, PluginVersion.parse(EARLIER_VERSION), replacer());
				throw new AssertionError("Registration accepted a source of another version");
			}
			catch (IOException e)
			{
				requireThat(e.getMessage(), "message").contains(EARLIER_VERSION).contains(VERSION);
			}
		}
	}

	/**
	 * Registration accepts a cache copy that equals the marketplace source.
	 *
	 * @throws IOException if a fixture cannot be written or read
	 */
	@Test
	public void acceptsCacheEqualToSource() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path home = cleanup.add(Files.createTempDirectory(testRoot(), "home-"));
			activate(home);
			cacheAsCodexLeavesIt(home, "");

			CodexIntegration.requireLoaded(home, PluginVersion.parse(VERSION));
		}
	}

	/**
	 * Registration fails when Codex's cache copy differs from the validated release, and leaves unregistering CAT to
	 * the installer, which does so only when the failed registration was part of an install.
	 *
	 * @throws IOException if a fixture cannot be written or read
	 */
	@Test
	public void refusesDivergentCache() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path home = cleanup.add(Files.createTempDirectory(testRoot(), "home-"));
			activate(home);
			cacheAsCodexLeavesIt(home, "skills/added-by-codex/SKILL.md");

			try
			{
				CodexIntegration.requireLoaded(home, PluginVersion.parse(VERSION));
				throw new AssertionError("Registration accepted a divergent cache");
			}
			catch (IOException e)
			{
				requireThat(e.getMessage(), "message").contains("differs from the validated release");
			}
		}
	}

	/**
	 * A failed registration command reports Codex's output.
	 *
	 * @param index the position of the failed command among the registration commands
	 * @throws IOException if Codex's failure is reported
	 */
	@Test(dataProvider = "commandPositions", expectedExceptions = IOException.class,
		expectedExceptionsMessageRegExp = "(?s).*config.toml is read-only.*")
	public void reportsFailedRegistrationCommand(int index) throws IOException
	{
		CodexPluginCommand.registration(testRoot().resolve("marketplace")).get(index).
			requireAccepted(new CommandResult(1, "config.toml is read-only"));
	}

	/**
	 * Supplies the position of each of the two commands that register or unregister CAT.
	 *
	 * @return the first and the second command's position
	 */
	@DataProvider
	public Object[][] commandPositions()
	{
		return new Object[][] {{0}, {1}};
	}

	/**
	 * Unregistration removes the plugin, then the marketplace, and treats Codex's "not installed" and "not
	 * configured" answers as success. Codex's plain {@code plugin remove} keeps the plugin's data directory, so the
	 * commands are the same when the data is kept.
	 *
	 * @throws IOException if an answer is refused
	 */
	@Test
	public void unregistersAbsentPlugin() throws IOException
	{
		List<CodexPluginCommand> commands = CodexPluginCommand.unregistration();

		requireThat(commands.stream().map(CodexPluginCommand::arguments).toList(), "arguments").isEqualTo(List.of(
			List.of("plugin", "remove", "cat@cat"), List.of("plugin", "marketplace", "remove", "cat")));
		commands.get(0).requireAccepted(new CommandResult(1, "Error: plugin `cat@cat` is not installed"));
		commands.get(1).requireAccepted(new CommandResult(1, "Error: marketplace `cat` is not configured or installed"));
	}

	/**
	 * Unregistration reports any other Codex failure.
	 *
	 * @param index the position of the failed command among the unregistration commands
	 * @throws IOException if Codex's failure is reported
	 */
	@Test(dataProvider = "commandPositions", expectedExceptions = IOException.class,
		expectedExceptionsMessageRegExp = ".*permission denied.*")
	public void reportsFailedUnregistration(int index) throws IOException
	{
		CodexPluginCommand.unregistration().get(index).requireAccepted(new CommandResult(1, "permission denied"));
	}

	/**
	 * Registration fails when Codex leaves the earlier build's version folder in place of the new one.
	 *
	 * @throws IOException if a fixture cannot be written or read
	 */
	@Test(expectedExceptions = IOException.class,
		expectedExceptionsMessageRegExp = ".*does not load CAT 1\\.0\\+b0123456789ab.*")
	public void refusesKeptEarlierVersion() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path home = cleanup.add(Files.createTempDirectory(testRoot(), "home-"));
			activate(home);
			Path versions = home.resolve("plugins/cache/cat/cat");
			TemporaryDirectories.deleteRecursively(versions.resolve(VERSION));
			write(versions.resolve(EARLIER_VERSION).resolve(".codex-plugin/plugin.json"),
				"{\"name\":\"cat\",\"version\":\"" + EARLIER_VERSION + "\"}\n");

			CodexIntegration.requireLoaded(home, PluginVersion.parse(VERSION));
		}
	}

	/**
	 * Supplies two builds of one release in both orders, with whether Codex loads the registered build when it keeps
	 * the other build's folder: it does only when the registered build's name sorts last as text.
	 *
	 * @return the registered build, the kept build and whether registration succeeds
	 */
	@DataProvider
	public Object[][] keptBuilds()
	{
		return new Object[][] {{EARLIER_VERSION, VERSION, true}, {VERSION, EARLIER_VERSION, false}};
	}

	/**
	 * When Codex keeps another build's folder beside the registered build's, registration accepts the result only when
	 * Codex loads the registered build, and never reports the other build as registered.
	 *
	 * @param registered the build to register
	 * @param kept       the other build, whose folder Codex keeps
	 * @param loaded     whether Codex loads the registered build
	 * @throws IOException if a fixture cannot be written or read
	 */
	@Test(dataProvider = "keptBuilds")
	public void registersOnlyLoadedBuild(String registered, String kept, boolean loaded) throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path home = cleanup.add(Files.createTempDirectory(testRoot(), "home-"));
			Path plugin = home.resolve("plugins/cat-marketplace/plugins/cat");
			write(plugin.resolve(".codex-plugin/plugin.json"), "{\"name\":\"cat\",\"version\":\"" + registered +
				"\"}\n");
			write(plugin.resolve("install/codex-marketplace.json"), METADATA);
			Path versions = home.resolve("plugins/cache/cat/cat");
			write(versions.resolve(kept).resolve(".codex-plugin/plugin.json"),
				"{\"name\":\"cat\",\"version\":\"" + kept + "\"}\n");
			copy(plugin, versions.resolve(registered));

			try
			{
				CodexIntegration.requireLoaded(home, PluginVersion.parse(registered));
				requireThat(loaded, "loaded").isTrue();
			}
			catch (IOException e)
			{
				requireThat(loaded, "loaded").isFalse();
				requireThat(e.getMessage(), "message").contains("does not load CAT " + registered);
			}
		}
	}

	/**
	 * The rules file permits installing into Codex and status without asking, names no uninstall, lets the request
	 * server beside the installer, and no runner launcher, run without asking and outside the sandbox, reports the
	 * server among the operations it lets run that way, and is reported as added only by the call that wrote it. On
	 * Windows the server is its {@code .cmd} launcher alone.
	 *
	 * @throws IOException if a fixture cannot be written or read
	 */
	@Test
	public void writesExactRules() throws IOException
	{
		// Requirement: R-I36
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path home = cleanup.add(Files.createTempDirectory(testRoot(), "home-"));
			Path launcher = installer(home, VERSION);
			String expected = rules(launcher);

			Map<String, List<String>> added = provider().installPermissions(permissionEnvironment(home),
				home, launcher, replacer(),
					entries ->
					{
					});
			requireThat(added, "added").isEqualTo(Map.of("rules/cat-installer.rules#", List.of(expected)));
			requireThat(Files.readString(home.resolve("rules/cat-installer.rules")), "content").isEqualTo(expected).
				doesNotContain("-runner");
			for (EntryGroup group : provider().describeEntries(added, launcher))
			{
				if (group.effect() == EntryEffect.RUNS_WITHOUT_ASKING || group.effect() == EntryEffect.RUNS_OUTSIDE_SANDBOX)
				{
					if (Platform.current().isWindows())
						requireThat(group.items(), "items").contains("request-server.cmd").doesNotContain("prompt-optimizer");
					else
						requireThat(group.items(), "items").contains("request-server").contains("prompt-optimizer");
				}
			}
			requireThat(provider().installPermissions(permissionEnvironment(home),
				home, launcher, replacer(),
					entries ->
					{
					}), "repeated").isEmpty();
			provider().validateConfiguration(home);
		}
	}

	/**
	 * Preparing another version keeps both recovery commands permitted until final installation retires the
	 * prepared rules, and records ownership before writing.
	 *
	 * @throws IOException if configuration cannot be written
	 */
	@Test
	public void preparedRulesPreserveRecoveryCommands() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path home = cleanup.add(Files.createTempDirectory(testRoot(), "codex-prepared-rules-"));
			HarnessIntegration integration = provider();
			Path previous = installer(home, EARLIER_VERSION);
			Path incoming = installer(home, VERSION);
			Map<String, String> environment = permissionEnvironment(home);
			integration.installPermissions(environment, home, previous, replacer(),
				entries ->
				{
				});
			Map<String, List<String>> recorded = new TreeMap<>();
			Path pending = home.resolve("rules/cat-installer-pending-" + VERSION + ".rules");

			integration.preparePermissions(environment, home, incoming, replacer(), entries ->
			{
				requireThat(Files.exists(pending), "writtenBeforeRecording").isFalse();
				recorded.putAll(entries);
			});

			requireThat(integration.updatePermitted(environment, home, previous), "previousPermitted").isTrue();
			requireThat(integration.updatePermitted(environment, home, incoming), "incomingPermitted").isTrue();
			requireThat(integration.permissionsInstalled(environment, home, incoming), "complete").isFalse();
			integration.installPermissions(environment, home, incoming, replacer(),
				entries ->
				{
				});
			integration.removePermissions(home, recorded, replacer());
			requireThat(integration.permissionsInstalled(environment, home, incoming), "completed").isTrue();
			requireThat(integration.updatePermitted(environment, home, previous), "previousRetired").isFalse();
		}
	}

	/**
	 * Same-version repair records an exact generated main file left without ownership by an earlier installer.
	 *
	 * @throws IOException if configuration cannot be written
	 */
	@Test
	public void repairReconcilesUnrecordedMainRules() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path home = cleanup.add(Files.createTempDirectory(testRoot(), "codex-rule-ownership-"));
			HarnessIntegration integration = provider();
			Path launcher = installer(home, VERSION);
			Map<String, String> environment = permissionEnvironment(home);
			integration.installPermissions(environment, home, launcher, replacer(), _ ->
			{
			});
			Map<String, List<String>> recorded = new TreeMap<>();
			Map<String, List<String>> added = integration.installPermissions(environment, home, launcher, replacer(),
				recorded::putAll);
			requireThat(added, "added").isEmpty();
			requireThat(recorded.get("rules/cat-installer.rules#"), "recorded").
				isEqualTo(List.of(Files.readString(home.resolve("rules/cat-installer.rules"))));
		}
	}

	/**
	 * A rejected ownership record prevents preparation from changing permission files.
	 *
	 * @throws IOException if configuration cannot be written or the record is rejected
	 */
	@Test(expectedExceptions = IOException.class, expectedExceptionsMessageRegExp = "record rejected")
	public void rejectedRecordPreventsPreparation() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path home = cleanup.add(Files.createTempDirectory(testRoot(), "codex-rejected-record-"));
			Path pending = home.resolve("rules/cat-installer-pending-" + VERSION + ".rules");
			try
			{
				provider().preparePermissions(permissionEnvironment(home), home, installer(home, VERSION), replacer(),
					entries ->
					{
						throw new IOException("record rejected");
					});
			}
			finally
			{
				requireThat(Files.exists(pending), "pendingExists").isFalse();
			}
		}
	}

	/**
	 * Preparation for another target preserves earlier recovery permissions; uninstall preserves an edited pending
	 * file while deleting unchanged owned files.
	 *
	 * @throws IOException if configuration cannot be written
	 */
	@Test
	public void preparationRetryPreservesPriorTarget() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path home = cleanup.add(Files.createTempDirectory(testRoot(), "codex-prepared-retry-"));
			HarnessIntegration integration = provider();
			Map<String, String> environment = permissionEnvironment(home);
			Map<String, List<String>> recorded = new TreeMap<>();
			integration.preparePermissions(environment, home, installer(home, VERSION), replacer(), recorded::putAll);
			Path alias = home.resolve("rules/CAT-INSTALLER-PENDING-" + VERSION + ".rules");
			Files.move(home.resolve("rules/cat-installer-pending-" + VERSION + ".rules"), alias);
			integration.preparePermissions(environment, home, installer(home, EARLIER_VERSION), replacer(),
				recorded::putAll);
			requireThat(integration.updatePermitted(environment, home, installer(home, VERSION)), "firstTarget").isTrue();
			requireThat(integration.updatePermitted(environment, home, installer(home, EARLIER_VERSION)), "nextTarget").
				isTrue();

			Path edited = home.resolve("rules/cat-installer-pending-" + EARLIER_VERSION + ".rules");
			Files.writeString(edited, Files.readString(edited) + "# user edit\n");
			integration.removePermissions(home, recorded, replacer());
			requireThat(edited, "edited").isRegularFile();
			requireThat(Files.exists(alias), "ownedAliasExists").isFalse();
		}
	}

	/**
	 * The rules file gives no uninstall command a decision, with or without {@code --delete-data} or {@code --json}:
	 * the user uninstalls from a terminal outside Codex, so Codex never runs an uninstall outside its sandbox.
	 *
	 * @throws IOException if a fixture cannot be written or read
	 */
	@Test
	public void rulesOmitUninstall() throws IOException
	{
		// Requirement: R-I81
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path home = cleanup.add(Files.createTempDirectory(testRoot(), "home-"));
			List<String> launcher = launcherCommand(installer(home, VERSION));
			provider().installPermissions(permissionEnvironment(home), home, installer(home, VERSION), replacer(),
				entries ->
				{
				});
			String content = Files.readString(home.resolve("rules/cat-installer.rules"));

			for (List<String> operation : List.of(List.of("uninstall", "--harness", "codex"),
				List.of("uninstall", "--harness", "codex", "--delete-data"),
				List.of("uninstall", "--harness", "codex", "--json"),
				List.of("uninstall", "--harness", "codex", "--delete-data", "--json")))
			{
				requireThat(decisions(content, command(launcher, operation.toArray(String[]::new))), "decisions").
					withContext(operation, "operation").isEmpty();
			}
			requireThat(content, "content").doesNotContain("\"uninstall\"");
		}
	}

	/**
	 * Install accepts the rules file that an earlier CAT wrote with the rule that asks before the uninstall, and
	 * replaces it with one that names no uninstall.
	 *
	 * @throws IOException if a fixture cannot be written or read
	 */
	@Test
	public void replacesRulesWithUninstall() throws IOException
	{
		// Requirement: R-I81
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path home = cleanup.add(Files.createTempDirectory(testRoot(), "home-"));
			Path launcher = installer(home, VERSION);
			write(home.resolve("rules/cat-installer.rules"), uninstallRules(launcher));
			provider().validateConfiguration(home);

			provider().installPermissions(permissionEnvironment(home), home, launcher, replacer(),
				entries ->
				{
				});

			requireThat(Files.readString(home.resolve("rules/cat-installer.rules")), "content").
				isEqualTo(rules(launcher));
			requireThat(provider().permissionsInstalled(permissionEnvironment(home), home, launcher), "installed").
				isTrue();
		}
	}

	/**
	 * A pending rules file that an earlier CAT prepared with the rule that asks before the uninstall still counts as
	 * CAT's, so that install neither refuses it nor keeps it once the update completes.
	 *
	 * @throws IOException if a fixture cannot be written or read
	 */
	@Test
	public void acceptsPendingRulesWithUninstall() throws IOException
	{
		// Requirement: R-I81
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path home = cleanup.add(Files.createTempDirectory(testRoot(), "home-"));
			Path launcher = installer(home, VERSION);
			Path pending = home.resolve("rules/cat-installer-pending-" + VERSION + ".rules");
			write(pending, uninstallRules(launcher));
			provider().validateConfiguration(home);
			Map<String, List<String>> recorded = new TreeMap<>();

			provider().preparePermissions(permissionEnvironment(home), home, launcher, replacer(), recorded::putAll);
			provider().installPermissions(permissionEnvironment(home), home, launcher, replacer(),
				entries ->
				{
				});
			provider().removePermissions(home, recorded, replacer());

			requireThat(Files.exists(pending), "pendingExists").isFalse();
			requireThat(Files.readString(home.resolve("rules/cat-installer.rules")), "content").
				isEqualTo(rules(launcher));
		}
	}

	/**
	 * Bare installer commands receive no install exemption, including named releases and another harness.
	 *
	 * @throws IOException if a fixture cannot be written or read
	 */
	@Test
	public void otherHarnessInstallPrompts() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path home = cleanup.add(Files.createTempDirectory(testRoot(), "home-"));
			List<String> launcher = launcherCommand(installer(home, VERSION));
			provider().installPermissions(permissionEnvironment(home), home, installer(home, VERSION), replacer(),
				entries ->
				{
				});
			String content = Files.readString(home.resolve("rules/cat-installer.rules"));

			requireThat(decisions(content, command(launcher, "install", "--harness", "claude")), "otherHarness").
				isEmpty();
			requireThat(decisions(content, command(launcher, "install", "--harness", "codex")), "ownHarness").
				isEmpty();
			requireThat(decisions(content, command(launcher, "install", "--harness", "codex", "v1.2")),
				"namedRelease").isEmpty();
			requireThat(decisions(content, command(launcher, "update", "--harness", "codex")), "update").isEmpty();
		}
	}

	/**
	 * The permission file names the complete latest-update command, which runs the installer launcher itself.
	 *
	 * @throws IOException if a fixture cannot be written or read
	 */
	@Test
	public void latestUpdateUsesFrozenScript() throws IOException
	{
		if (Platform.current().isWindows())
			return;
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path home = cleanup.add(Files.createTempDirectory(testRoot(), "home-"));
			Path launcher = installer(home, VERSION);
			provider().installPermissions(permissionEnvironment(home), home, launcher, replacer(),
				entries ->
				{
				});
			String content = Files.readString(home.resolve("rules/cat-installer.rules"));
			String script = "PATH=/usr/bin:/bin '" + launcher + "' install --harness codex --json";
			requireThat(decisions(content, List.of("/bin/bash", "-lc", script)), "latestUpdate").
				isEqualTo(List.of("allow"));
			requireThat(decisions(content, List.of("/bin/bash", "-lc", script.replace("--json", "v1.2 --json"))),
				"namedVersion").isEmpty();
			requireThat(decisions(content, List.of(launcher.resolveSibling("run-part").toString())), "wrapper").isEmpty();
		}
	}

	/**
	 * Neither the latest-update command nor any rule of the permission file names {@code run-part}, which is in the
	 * version folder that the update deletes.
	 *
	 * @throws IOException if a fixture cannot be written or read
	 */
	@Test
	public void latestUpdateRunsNoRunPart() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path home = cleanup.add(Files.createTempDirectory(testRoot(), "home-"));
			Path launcher = installer(home, VERSION);
			Map<String, String> environment = permissionEnvironment(home);
			for (boolean windows : List.of(false, true))
			{
				requireThat(InstallerRules.latestUpdateCommand(environment, launcher, windows), "script").
					doesNotContain("run-part");
				requireThat(InstallerRules.render(environment, launcher, windows), "rules").doesNotContain("run-part");
			}
		}
	}

	/**
	 * The latest-update command needs no launcher of the version folder but the installer's.
	 *
	 * @throws IOException if the test directory cannot be resolved
	 */
	@Test
	public void updateLaunchersNameOnlyInstaller() throws IOException
	{
		Path launcher = installer(testRoot().toAbsolutePath().normalize(), VERSION);
		requireThat(provider().updateLaunchers(launcher), "launchers").isEqualTo(List.of(launcher));
	}

	/**
	 * A rules file whose update rules run the command through {@code run-part}, as an earlier installer wrote it, is
	 * still CAT's, so that the installer may replace it, and is described as letting the installer install. The same
	 * file with another change is not CAT's.
	 *
	 * @throws IOException if a fixture cannot be written or read
	 */
	@Test
	public void earlierRunPartRulesStayOurs() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path home = cleanup.add(Files.createTempDirectory(testRoot(), "home-"));
			Path launcher = installer(home, VERSION);
			Map<String, String> environment = permissionEnvironment(home);
			for (boolean windows : List.of(false, true))
			{
				String earlier = runPartRules(environment, launcher, windows);
				requireThat(earlier, "earlier").contains("run-part");
				requireThat(InstallerRules.isWrittenByCat(earlier, windows), "ownership").isTrue();
				requireThat(InstallerRules.isForLauncher(earlier, launcher, windows), "forLauncher").isTrue();
				String modified = earlier.replace("--json", "v1.2 --json");
				requireThat(InstallerRules.isWrittenByCat(modified, windows), "modifiedOwnership").isFalse();
				requireThat(InstallerRules.isForLauncher(modified, launcher, windows), "modifiedForLauncher").isFalse();
			}

			boolean windows = Platform.current().isWindows();
			String earlier = runPartRules(environment, launcher, windows);
			List<EntryGroup> groups = provider().describeEntries(
				Map.of("rules/cat-installer.rules#", List.of(earlier)), launcher);
			requireThat(groups.stream().filter(group -> group.effect() == EntryEffect.RUNS_WITHOUT_ASKING).
				flatMap(group -> group.items().stream()).toList(), "runsWithoutAsking").contains("installer install");

			Path file = home.resolve("rules/cat-installer.rules");
			write(file, earlier);
			provider().installPermissions(environment, home, launcher, replacer(), entries ->
			{
			});
			requireThat(Files.readString(file), "replaced").isEqualTo(InstallerRules.render(environment, launcher,
				windows));
		}
	}

	/**
	 * Update permissions name trusted absolute shells and never a shell selected solely by its basename.
	 *
	 * @throws IOException if a fixture cannot be written or read
	 */
	@Test
	public void updateRulesBindOuterShell() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path home = cleanup.add(Files.createTempDirectory(testRoot(), "home-"));
			Path launcher = installer(home, VERSION);
			Map<String, String> environment = permissionEnvironment(home);
			String script = InstallerRules.latestUpdateCommand(environment, launcher, false);
			String content = InstallerRules.render(environment, launcher, false);
			requireThat(decisions(content, List.of("bash", "-lc", script)), "basename").isEmpty();
			requireThat(decisions(content, List.of("/bin/bash", "-lc", script)), "systemShell").
				isEqualTo(List.of("allow"));
		}
	}

	/**
	 * A current Windows permission file with missing required bindings is foreign content.
	 *
	 * @throws IOException if a fixture cannot be written or read
	 */
	@Test
	public void missingBindingsAreForeign() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path home = cleanup.add(Files.createTempDirectory(testRoot(), "home-"));
			String content = InstallerRules.render(permissionEnvironment(home), installer(home, VERSION), true);
			String[] lines = content.split("\n", -1);
			lines[2] = "# Update bindings: {}";
			requireThat(InstallerRules.isWrittenByCat(String.join("\n", lines), true), "ownership").isFalse();
		}
	}

	/**
	 * The Windows rules let the request server's command launcher beside the installer run without asking and outside
	 * the sandbox, spelled exactly as Codex matches it, and let no other launcher beside the installer run that way.
	 *
	 * @throws IOException if a fixture cannot be written or read
	 */
	@Test
	public void windowsRulesAllowRequestServerLauncher() throws IOException
	{
		// Requirement: R-I36
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path home = cleanup.add(Files.createTempDirectory(testRoot(), "home-"));
			Path launcher = installer(home, VERSION);
			String content = InstallerRules.render(permissionEnvironment(home), launcher, true);

			requireThat(decisions(content, List.of(launcher.resolveSibling("request-server.cmd").toString())),
				"requestServer").isEqualTo(List.of("allow"));
			requireThat(decisions(content, List.of(launcher.resolveSibling("request-server").toString())),
				"posixName").isEmpty();
			requireThat(decisions(content, List.of(launcher.resolveSibling("prompt-optimizer.cmd").toString())),
				"promptOptimizer").isEmpty();
			requireThat(decisions(content, List.of(launcher.resolveSibling("claude-runner.cmd").toString())),
				"runner").isEmpty();
			requireThat(InstallerRules.isWrittenByCat(content, true), "ownership").isTrue();
		}
	}

	/**
	 * The installer still recognizes as its own, and so replaces, the Windows rules that an earlier installer wrote
	 * without the request server's rule and with the rule that asks before the uninstall, and refuses the same rules
	 * once anything else changed in them.
	 *
	 * @throws IOException if a fixture cannot be written or read
	 */
	@Test
	public void windowsEarlierRulesStayOurs() throws IOException
	{
		// Requirement: R-I36
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path home = cleanup.add(Files.createTempDirectory(testRoot(), "home-"));
			Path launcher = installer(home, VERSION);
			// The installer that wrote this form ran the update through run-part
			String content = runPartRules(permissionEnvironment(home), launcher, true);
			String rule = "prefix_rule(pattern=[" +
				MAPPER.writeValueAsString(launcher.resolveSibling("request-server.cmd").toString()) +
				"], decision=\"allow\")\n";
			requireThat(content, "content").endsWith(rule);
			List<String> uninstall = new ArrayList<>(List.of("powershell.exe", "-NoProfile", "-NonInteractive",
				"-ExecutionPolicy", "Bypass", "-File", launcher.toString(), "uninstall", "--harness", "codex"));
			List<String> quoted = new ArrayList<>();
			for (String token : uninstall)
				quoted.add(MAPPER.writeValueAsString(token));
			String earlier = content.substring(0, content.length() - rule.length()) + "prefix_rule(pattern=[" +
				String.join(", ", quoted) + "], decision=\"prompt\")\n";

			requireThat(InstallerRules.isWrittenByCat(earlier, true), "earlierOwnership").isTrue();
			requireThat(InstallerRules.isWrittenByCat(earlier + "prefix_rule(pattern=[\"rm\"], decision=\"allow\")\n",
				true), "modifiedOwnership").isFalse();
			requireThat(InstallerRules.isForLauncher(earlier, launcher, true), "earlierIsCurrent").isFalse();
			requireThat(InstallerRules.isForLauncher(InstallerRules.render(permissionEnvironment(home), launcher, true),
				launcher, true), "currentIsCurrent").isTrue();
		}
	}

	/**
	 * Uninstall removes the rules file that CAT wrote for Windows, which names the request server's command launcher,
	 * while it still holds the recorded content, and keeps it once it was edited.
	 *
	 * @throws IOException if a fixture cannot be written or read
	 */
	@Test
	public void uninstallRemovesWindowsRules() throws IOException
	{
		// Requirement: R-I36
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path home = cleanup.add(Files.createTempDirectory(testRoot(), "home-"));
			Path launcher = installer(home, VERSION);
			Path file = home.resolve("rules/cat-installer.rules");
			String content = InstallerRules.render(permissionEnvironment(home), launcher, true);
			Map<String, List<String>> recorded = Map.of("rules/cat-installer.rules#", List.of(content));

			write(file, content + "# edited\n");
			provider().removePermissions(home, recorded, replacer());
			requireThat(file, "editedFile").exists();

			write(file, content);
			provider().removePermissions(home, recorded, replacer());
			requireThat(Files.exists(file, LinkOption.NOFOLLOW_LINKS), "fileExists").isFalse();
		}
	}

	/**
	 * The Windows update script uses recorded bootstrap bindings and a trusted absolute outer PowerShell path.
	 *
	 * @throws IOException if a fixture cannot be written or read
	 */
	@Test
	public void windowsUpdateUsesRecordedBindings() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path home = cleanup.add(Files.createTempDirectory(testRoot(), "home-"));
			Path launcher = installer(home, VERSION);
			Map<String, String> environment = permissionEnvironment(home);
			String script = InstallerRules.latestUpdateCommand(environment, launcher, true);
			String powershell = Path.of(environment.get("SystemRoot")).
				resolve("System32/WindowsPowerShell/v1.0/powershell.exe").toString();
			String content = InstallerRules.render(environment, launcher, true);
			String modified = content.replace("--json", "v1.2 --json");

			requireThat(script, "script").contains("$env:SystemRoot = '" + environment.get("SystemRoot") + "'").
				contains("$env:PATH = '" + environment.get("PATH") + "'").
				contains("$env:NoDefaultCurrentDirectoryInExePath = '1'").
				endsWith("\n$env:NoDefaultCurrentDirectoryInExePath = '1'\n& '" + powershell +
					"' -NoProfile -NonInteractive -ExecutionPolicy Bypass -File '" + launcher +
					"' install --harness codex --json\nexit $LASTEXITCODE;\n};\nexit 1;\n");
			requireThat(decisions(content, List.of(powershell, "-NoProfile", "-Command", script)), "systemShell").
				isEqualTo(List.of("allow"));
			requireThat(decisions(content, List.of("powershell.exe", "-NoProfile", "-Command", script)), "basename").
				isEmpty();
			requireThat(InstallerRules.isWrittenByCat(content, true), "ownership").isTrue();
			requireThat(InstallerRules.isWrittenByCat(modified, true), "modifiedOwnership").isFalse();
		}
	}

	/**
	 * A recorded Windows binding containing a line break cannot become part of an exempt script.
	 *
	 * @throws IOException if the test directory cannot be resolved
	 */
	@Test(expectedExceptions = IllegalArgumentException.class,
		expectedExceptionsMessageRegExp = ".*line breaks.*")
	public void rejectsLineBreakInUpdateBinding() throws IOException
	{
		Path launcher = testRoot().toAbsolutePath().normalize().resolve("plugin/bin/installer.ps1");
		Map<String, String> environment = new TreeMap<>(permissionEnvironment(launcher));
		environment.put("PATHEXT", ".EXE;\n.CMD");
		InstallerRules.latestUpdateCommand(environment, launcher, true);
	}

	/**
	 * No rule lets an agent run, without asking, an install that gives the user's permission to create a permission
	 * profile or names another harness home, because those options come before the operation.
	 *
	 * @throws IOException if a fixture cannot be written or read
	 */
	@Test
	public void consentOptionsPrompt() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path home = cleanup.add(Files.createTempDirectory(testRoot(), "home-"));
			List<String> launcher = launcherCommand(installer(home, VERSION));
			provider().installPermissions(permissionEnvironment(home), home, installer(home, VERSION), replacer(),
				entries ->
				{
				});
			String content = Files.readString(home.resolve("rules/cat-installer.rules"));
			String other = home.resolveSibling("other-home").toString();

			for (List<String> options : List.of(List.of("--create-profile"), List.of("--home", other),
				List.of("--home", other, "--create-profile")))
			{
				for (List<String> release : List.of(List.<String>of(), List.of("v1.2")))
				{
					List<String> command = new ArrayList<>(launcher);
					command.addAll(options);
					command.addAll(List.of("install", "--harness", "codex"));
					command.addAll(release);
					requireThat(decisions(content, command), "decisions").withContext(command, "command").isEmpty();
				}
			}
		}
	}

	/**
	 * A command that a program that parses the result runs, with {@code --json} as its last argument, still starts with
	 * the pattern of the rule for its operation, so that it gets the decision of the same command without
	 * {@code --json}. The same command with {@code --json} before the operation starts with no rule's pattern, so
	 * Codex asks the user.
	 *
	 * @throws IOException if a fixture cannot be written or read
	 */
	@Test
	public void trailingJsonKeepsDecisions() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path home = cleanup.add(Files.createTempDirectory(testRoot(), "home-"));
			List<String> launcher = launcherCommand(installer(home, VERSION));
			provider().installPermissions(permissionEnvironment(home), home, installer(home, VERSION), replacer(),
				entries ->
				{
				});
			String content = Files.readString(home.resolve("rules/cat-installer.rules"));

			for (List<String> operation : List.of(List.of("status"), List.of("status", "--harness", "codex")))
			{
				List<String> trailing = new ArrayList<>(launcher);
				trailing.addAll(operation);
				trailing.add("--json");
				requireThat(decisions(content, trailing), "trailingJson").withContext(operation, "operation").
					isEqualTo(List.of("allow"));
				List<String> leading = new ArrayList<>(launcher);
				leading.add("--json");
				leading.addAll(operation);
				requireThat(decisions(content, leading), "leadingJson").withContext(operation, "operation").isEmpty();
			}
		}
	}

	/**
	 * Install deletes the {@code rules/cat-updater.rules} file that an earlier CAT wrote before the installer was
	 * renamed, because the launcher it names is gone.
	 *
	 * @throws IOException if a fixture cannot be written or read
	 */
	@Test
	public void removesLeftoverUpdaterRules() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path home = cleanup.add(Files.createTempDirectory(testRoot(), "home-"));
			Path leftover = home.resolve("rules/cat-updater.rules");
			write(leftover, updaterRules(home.resolveSibling(".local/share/cat-updater/codex/bin/cat-updater")));

			provider().installPermissions(permissionEnvironment(home), home, installer(home, VERSION), replacer(),
				entries ->
				{
				});
			requireThat(Files.exists(leftover), "leftoverExists").isFalse();
			requireThat(Files.readString(home.resolve("rules/cat-installer.rules")), "content").
				isEqualTo(rules(installer(home, VERSION)));
		}
	}

	/**
	 * Install keeps a {@code rules/cat-updater.rules} file whose content CAT did not write, including one that asks
	 * before the removed rollback operation.
	 *
	 * @param content the file's content
	 * @throws IOException if a fixture cannot be written or read
	 */
	@Test(dataProvider = "foreignUpdaterRules")
	public void keepsForeignUpdaterRules(String content) throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path home = cleanup.add(Files.createTempDirectory(testRoot(), "home-"));
			Path file = home.resolve("rules/cat-updater.rules");
			write(file, content);

			provider().validateConfiguration(home);
			provider().installPermissions(permissionEnvironment(home), home, installer(home, VERSION), replacer(),
				entries ->
				{
				});
			requireThat(Files.readString(file), "content").isEqualTo(content);
		}
	}

	/**
	 * Supplies {@code rules/cat-updater.rules} contents that CAT did not write.
	 *
	 * @return file contents
	 */
	@DataProvider
	public Object[][] foreignUpdaterRules()
	{
		Path launcher = Path.of(System.getProperty("cat.installer.test.directory")).toAbsolutePath().
			resolve(".local/share/cat-updater/codex/bin/cat-updater");
		String rules = updaterRules(launcher);
		return new Object[][]{{rules + "prefix_rule(pattern=[\"rm\"], decision=\"allow\")\n"},
			{withRollback(rules, launcher)}, {"prefix_rule(pattern=[\"git\"], decision=\"allow\")\n"}};
	}

	/**
	 * Replacing the rules file that CAT wrote for another launcher succeeds although the file system refuses the
	 * first attempt, as Windows does while another process reads the file.
	 *
	 * @throws IOException if a fixture cannot be written or read
	 */
	@Test
	public void rulesRetryRefusedReplacement() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path home = cleanup.add(Files.createTempDirectory(testRoot(), "home-"));
			provider().installPermissions(permissionEnvironment(home), home, installer(home, EARLIER_VERSION), replacer(),
				entries ->
				{
				});
			Path launcher = installer(home, VERSION);
			TransientRefusal refusal = new TransientRefusal(home.resolve("rules/cat-installer.rules"));

			provider().installPermissions(permissionEnvironment(home), home, launcher, refusal.replacer(),
				entries ->
				{
				});

			requireThat(Files.readString(home.resolve("rules/cat-installer.rules")), "content").
				isEqualTo(rules(launcher));
			requireThat(refusal.pauses(), "pauses").isEqualTo(1);
		}
	}

	/**
	 * Installing a new version rewrites the rules to name the new version folder's installer, and reports them as
	 * added.
	 *
	 * @throws IOException if a fixture cannot be written or read
	 */
	@Test
	public void rewritesRulesForNewVersion() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path home = cleanup.add(Files.createTempDirectory(testRoot(), "home-"));
			provider().installPermissions(permissionEnvironment(home), home, installer(home, EARLIER_VERSION), replacer(),
				entries ->
				{
				});
			Path launcher = installer(home, VERSION);

			requireThat(provider().installPermissions(permissionEnvironment(home), home, launcher, replacer(),
				entries ->
				{
				}), "added").
				isEqualTo(Map.of("rules/cat-installer.rules#", List.of(rules(launcher))));
			requireThat(Files.readString(home.resolve("rules/cat-installer.rules")), "content").
				isEqualTo(rules(launcher));
			requireThat(provider().permissions(permissionEnvironment(launcher), launcher), "maintained").
				isEqualTo(Map.of("rules/cat-installer.rules#", List.of(rules(launcher))));
		}
	}

	/**
	 * Install accepts the rules file that an earlier CAT wrote without the request server's rule, and replaces it with
	 * one that holds it.
	 *
	 * @throws IOException if a fixture cannot be written or read
	 */
	@Test
	public void replacesRulesWithoutServer() throws IOException
	{
		// Requirement: R-I36
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path home = cleanup.add(Files.createTempDirectory(testRoot(), "home-"));
			Path launcher = installer(home, EARLIER_VERSION);
			write(home.resolve("rules/cat-installer.rules"), earlierRules(launcher));
			provider().validateConfiguration(home);

			provider().installPermissions(permissionEnvironment(home), home, launcher, replacer(),
				entries ->
				{
				});

			requireThat(Files.readString(home.resolve("rules/cat-installer.rules")), "content").
				isEqualTo(rules(launcher));
		}
	}

	/**
	 * Install accepts the rules file that an earlier CAT wrote with the runner launchers' rules, and replaces it with
	 * one that lets only the request server run outside the sandbox, so that no runner launcher's rule remains.
	 *
	 * @throws IOException if a fixture cannot be written or read
	 */
	@Test
	public void replacesRunnerRules() throws IOException
	{
		if (Platform.current().isWindows())
			return;
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path home = cleanup.add(Files.createTempDirectory(testRoot(), "home-"));
			Path launcher = installer(home, VERSION);
			write(home.resolve("rules/cat-installer.rules"), runnerRules(launcher));
			provider().validateConfiguration(home);

			provider().installPermissions(permissionEnvironment(home), home, launcher, replacer(),
				entries ->
				{
				});

			requireThat(Files.readString(home.resolve("rules/cat-installer.rules")), "content").
				isEqualTo(rules(launcher));
		}
	}

	/**
	 * Install refuses, changing nothing, a rules file that CAT did not write, including a CAT file that was edited and
	 * one that asks before the removed rollback operation.
	 *
	 * @param content the existing file content
	 * @throws IOException if a fixture cannot be written or read
	 */
	@Test(dataProvider = "foreignRules")
	public void refusesForeignRules(String content) throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path home = cleanup.add(Files.createTempDirectory(testRoot(), "home-"));
			Path file = home.resolve("rules/cat-installer.rules");
			Files.createDirectories(file.getParent());
			Files.writeString(file, content);

			for (int attempt = 0; attempt < 2; ++attempt)
			{
				try
				{
					if (attempt == 0)
						provider().validateConfiguration(home);
					else
						provider().installPermissions(permissionEnvironment(home), home, installer(home, VERSION), replacer(),
							entries ->
							{
							});
					throw new AssertionError("Accepted a rules file that CAT did not write");
				}
				catch (IOException e)
				{
					requireThat(e.getMessage(), "message").contains("CAT did not write");
				}
			}
			requireThat(Files.readString(file), "content").isEqualTo(content);
		}
	}

	/**
	 * Supplies rules files that CAT did not write.
	 *
	 * @return file contents
	 * @throws IOException if the expected update command cannot be rendered
	 */
	@DataProvider
	public Object[][] foreignRules() throws IOException
	{
		Path launcher = Path.of(System.getProperty("cat.installer.test.directory")).toAbsolutePath().
			resolve("plugins/cache/cat/cat/" + VERSION + "/bin/installer");
		return new Object[][]{{"prefix_rule(pattern=[\"rm\"], decision=\"allow\")\n"},
			{rules(launcher) + "prefix_rule(pattern=[\"rm\"], decision=\"allow\")\n"}, {""},
			{withRollback(uninstallRules(launcher), launcher)}};
	}

	/**
	 * Install refuses a rules directory or rules file that is a symbolic link.
	 *
	 * @param linked the path replaced with a symbolic link, relative to the home
	 * @throws IOException if a fixture cannot be written or read
	 */
	@Test(dataProvider = "linkedRules", expectedExceptions = IOException.class,
		expectedExceptionsMessageRegExp = ".*symbolic link.*")
	public void refusesLinkedRules(String linked) throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path home = cleanup.add(Files.createTempDirectory(testRoot(), "home-"));
			Path link = home.resolve(linked);
			Files.createDirectories(link.getParent());
			Path target = Files.createDirectories(home.resolve("elsewhere"));
			Files.createSymbolicLink(link, target);

			provider().validateConfiguration(home);
		}
	}

	/**
	 * Supplies the rules paths that must not be symbolic links.
	 *
	 * @return paths relative to the home
	 */
	@DataProvider
	public Object[][] linkedRules()
	{
		return new Object[][]{{"rules"}, {"rules/cat-installer.rules"}};
	}

	/**
	 * Removal deletes the rules file only while it holds the recorded content, and keeps the user's rules.
	 *
	 * @throws IOException if a fixture cannot be written or read
	 */
	@Test
	public void removesRecordedRules() throws IOException
	{
		// Requirement: R-I36
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path home = cleanup.add(Files.createTempDirectory(testRoot(), "home-"));
			Path file = home.resolve("rules/cat-installer.rules");
			Path userRules = home.resolve("rules/default.rules");
			Map<String, List<String>> added = provider().installPermissions(permissionEnvironment(home),
				home, installer(home, VERSION), replacer(),
					entries ->
					{
					});
			Files.writeString(userRules, "prefix_rule(pattern=[\"git\", \"status\"], decision=\"allow\")\n");
			Files.writeString(file, Files.readString(file) + "# edited\n");

			provider().removePermissions(home, added, replacer());
			requireThat(file, "file").exists();
			Files.writeString(file, added.get("rules/cat-installer.rules#").getFirst());
			provider().removePermissions(home, added, replacer());
			requireThat(Files.exists(file), "fileExists").isFalse();
			requireThat(userRules, "userRules").isRegularFile();
		}
	}

	/**
	 * Uninstall's removal of the recorded entries completes when the rules folder and {@code config.toml} are already
	 * gone, creates neither, and reports nothing that it left in place.
	 *
	 * @throws IOException if a fixture cannot be written or read
	 */
	@Test
	public void removesEntriesFromAbsentConfiguration() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path home = cleanup.add(Files.createTempDirectory(testRoot(), "home-"));
			Map<String, List<String>> added = provider().installPermissions(permissionEnvironment(home),
				home, installer(home, VERSION), replacer(),
					entries ->
					{
					});
			Path rules = home.resolve("rules");
			Path configuration = home.resolve("config.toml");
			TemporaryDirectories.deleteRecursively(rules);
			Files.deleteIfExists(configuration);

			provider().removePermissions(home, added, replacer());
			List<String> retained = provider().describeRetained(home, added);

			requireThat(Files.exists(rules, LinkOption.NOFOLLOW_LINKS), "rules").isFalse();
			requireThat(Files.exists(configuration, LinkOption.NOFOLLOW_LINKS), "configuration").isFalse();
			requireThat(retained, "retained").isEmpty();
		}
	}

	/**
	 * Uninstall leaves the request server rule that the user wrote into {@code rules/cat.rules}, as it leaves every
	 * rule that CAT did not record, and says nothing about it.
	 *
	 * @throws IOException if a fixture cannot be written or read
	 */
	@Test
	public void uninstallKeepsUserServerRule() throws IOException
	{
		// Requirement: R-I36
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path home = cleanup.add(Files.createTempDirectory(testRoot(), "home-"));
			Path userRules = home.resolve("rules/cat.rules");
			String content = """
				prefix_rule(
					pattern = [%s],
					decision = "allow",
					justification = "CAT's request server starts the sessions that this session requests",
				)
				""".formatted(MAPPER.writeValueAsString(installer(home, VERSION).resolveSibling("request-server").
				toString()));
			write(userRules, content);
			Map<String, List<String>> added = provider().installPermissions(permissionEnvironment(home),
				home, installer(home, VERSION), replacer(),
					entries ->
					{
					});

			provider().removePermissions(home, added, replacer());
			List<String> retained = provider().describeRetained(home, added);

			requireThat(Files.readString(userRules), "userRules").isEqualTo(content);
			requireThat(retained, "retained").isEmpty();
		}
	}

	/**
	 * Returns the rules file that CAT writes for a launcher on the platform that runs the test.
	 *
	 * @param launcher the installer launcher in the version folder
	 * @return the file content
	 * @throws IOException if the update command cannot be rendered
	 */
	private static String rules(Path launcher) throws IOException
	{
		return rules(launcher, false);
	}

	/**
	 * Returns the rules file that an earlier CAT wrote for a launcher on the platform that runs the test, when it let
	 * Codex run the uninstall outside its sandbox once the user agreed.
	 *
	 * @param launcher the installer launcher in the version folder
	 * @return the file content
	 * @throws IOException if the update command cannot be rendered
	 */
	private static String uninstallRules(Path launcher) throws IOException
	{
		return rules(launcher, true);
	}

	/**
	 * Returns the rules file that CAT writes for a launcher on the platform that runs the test.
	 *
	 * @param launcher  the installer launcher in the version folder
	 * @param uninstall {@code true} to add the rule that asks before the uninstall, as an earlier CAT wrote it
	 * @return the file content
	 * @throws IOException if the update command cannot be rendered
	 */
	private static String rules(Path launcher, boolean uninstall) throws IOException
	{
		boolean windows = Platform.current().isWindows();
		Map<String, String> environment = Map.of();
		if (windows)
			environment = new TreeMap<>(permissionEnvironment(launcher));
		StringBuilder content = new StringBuilder("""
			# Written by CAT's installer, which replaces or deletes this file. Do not edit it.
			prefix_rule(pattern=[%s, "status"], decision="allow")
			# Update bindings: %s
			""".formatted(quotedCommand(launcher), MAPPER.writeValueAsString(environment)));
		String script = provider().latestUpdateCommand(permissionEnvironment(launcher), launcher);
		List<String> shells = List.of("/bin/bash", "/usr/bin/bash", "/bin/sh", "/usr/bin/sh", "/bin/zsh", "/usr/bin/zsh");
		if (windows)
		{
			shells = List.of(Path.of(environment.get("SystemRoot")).
				resolve("System32/WindowsPowerShell/v1.0/powershell.exe").toString());
		}
		for (String shell : shells)
		{
			List<String> flags = List.of("-c", "-lc");
			if (windows)
				flags = List.of("", "-NoProfile");
			for (String flag : flags)
			{
				List<String> command = new ArrayList<>(List.of(shell));
				if (!flag.isEmpty())
					command.add(flag);
				if (windows)
					command.add("-Command");
				command.add(script);
				List<String> quoted = command.stream().map(MAPPER::writeValueAsString).toList();
				content.append("prefix_rule(pattern=[").append(String.join(", ", quoted)).
					append("], decision=\"allow\")\n");
			}
		}
		if (uninstall)
		{
			content.append("prefix_rule(pattern=[").append(quotedCommand(launcher)).
				append(", \"uninstall\", \"--harness\", \"codex\"], decision=\"prompt\")\n");
		}
		if (windows)
		{
			return content + """
				prefix_rule(pattern=[%s], decision="allow")
				""".formatted(MAPPER.writeValueAsString(launcher.resolveSibling("request-server.cmd").toString()));
		}
		return content + """
			prefix_rule(pattern=[%s], decision="allow")
			prefix_rule(pattern=[%s], decision="allow")
			""".formatted(MAPPER.writeValueAsString(launcher.resolveSibling("request-server").toString()),
				MAPPER.writeValueAsString(launcher.resolveSibling("prompt-optimizer").toString()));
	}

	/**
	 * Returns the rules file that an earlier CAT wrote for a launcher when its latest-update command ran through
	 * {@code run-part}: today's rules with that command in the shell rules.
	 *
	 * @param environment the recorded harness environment
	 * @param launcher    the installer launcher
	 * @param windows     {@code true} for the Windows form
	 * @return the file content
	 */
	private static String runPartRules(Map<String, String> environment, Path launcher, boolean windows)
	{
		return InstallerRules.render(environment, launcher, windows).replace(
			MAPPER.writeValueAsString(InstallerRules.latestUpdateCommand(environment, launcher, windows)),
			MAPPER.writeValueAsString(runPartCommand(environment, launcher, windows)));
	}

	/**
	 * Returns the latest-update command that ran the installer through {@code run-part}.
	 *
	 * @param environment the recorded harness environment
	 * @param launcher    the installer launcher
	 * @param windows     {@code true} for the PowerShell command
	 * @return the command
	 */
	private static String runPartCommand(Map<String, String> environment, Path launcher, boolean windows)
	{
		if (!windows)
		{
			return """
				PATH=/usr/bin:/bin '%s' <<'EOF'
				'%s' install --harness codex --json
				EOF""".formatted(launcher.resolveSibling("run-part"), launcher);
		}
		Path systemRoot = Path.of(environment.get("SystemRoot"));
		return """
			& {
			trap { exit 1 }
			$ErrorActionPreference = 'Stop'
			$env:SystemRoot = '%1$s'
			$env:ComSpec = '%2$s'
			$env:PATH = '%3$s'
			$env:PATHEXT = '%4$s'
			$env:NoDefaultCurrentDirectoryInExePath = '1'
			$OutputEncoding = [Text.UTF8Encoding]::new()
			@'
			& '%5$s' -NoProfile -NonInteractive -ExecutionPolicy Bypass -File '%6$s' install --harness codex --json
			'@ | & '%7$s'
			exit $LASTEXITCODE;
			};
			exit 1;
			""".formatted(systemRoot, systemRoot.resolve("System32").resolve("cmd.exe"), environment.get("PATH"),
				environment.getOrDefault("PATHEXT", ".EXE;.CMD"),
				systemRoot.resolve("System32").resolve("WindowsPowerShell/v1.0/powershell.exe"), launcher,
				launcher.resolveSibling("run-part.cmd"));
	}

	/**
	 * Returns the rules file that an earlier CAT wrote for a POSIX launcher when it let the runner launchers run
	 * outside the sandbox.
	 *
	 * @param launcher the installer launcher in the version folder
	 * @return the file content
	 */
	private static String runnerRules(Path launcher)
	{
		return earlierRules(launcher) + """
			prefix_rule(pattern=[%s], decision="allow")
			prefix_rule(pattern=[%s], decision="allow")
			""".formatted(MAPPER.writeValueAsString(launcher.resolveSibling("claude-runner").toString()),
			MAPPER.writeValueAsString(launcher.resolveSibling("codex-runner").toString()));
	}

	/**
	 * Returns the rules file that CAT wrote for a launcher on the platform that runs the test before it let any launcher
	 * beside the installer run outside the sandbox.
	 *
	 * @param launcher the installer launcher in the version folder
	 * @return the file content
	 */
	private static String earlierRules(Path launcher)
	{
		String quoted = quotedCommand(launcher);
		return """
			# Written by CAT's installer, which replaces or deletes this file. Do not edit it.
			prefix_rule(pattern=[%1$s, "install", "--harness", "codex"], decision="allow")
			prefix_rule(pattern=[%1$s, "status"], decision="allow")
			prefix_rule(pattern=[%1$s, "uninstall", "--harness", "codex"], decision="prompt")
			""".formatted(quoted);
	}

	/**
	 * Returns the {@code rules/cat-updater.rules} file that CAT wrote for a launcher on the platform that runs the test
	 * before the installer was renamed.
	 *
	 * @param launcher the launcher of the earlier layout
	 * @return the file content
	 */
	private static String updaterRules(Path launcher)
	{
		String quoted = quotedCommand(launcher);
		String status = "prefix_rule(pattern=[" + quoted + ", \"status\"]";
		return earlierRules(launcher).replace("CAT's installer", "CAT's updater").replace(status, "prefix_rule(pattern=[" +
			quoted + ", \"update\", \"--harness\", \"codex\"], decision=\"allow\")\n" + status);
	}

	/**
	 * Adds a rule that asks before the removed rollback operation, before the uninstall rule.
	 *
	 * @param rules    a rules file's content
	 * @param launcher the launcher that the rules name
	 * @return the changed content
	 */
	private static String withRollback(String rules, Path launcher)
	{
		String quoted = quotedCommand(launcher);
		String uninstall = "prefix_rule(pattern=[" + quoted + ", \"uninstall\"";
		return rules.replace(uninstall, "prefix_rule(pattern=[" + quoted +
			", \"rollback\", \"--harness\", \"codex\"], decision=\"prompt\")\n" + uninstall);
	}

	/**
	 * Returns a command that runs a launcher with arguments.
	 *
	 * @param launcher  the tokens that run the launcher
	 * @param arguments the arguments
	 * @return the command's tokens
	 */
	private static List<String> command(List<String> launcher, String... arguments)
	{
		List<String> command = new ArrayList<>(launcher);
		command.addAll(List.of(arguments));
		return command;
	}

	/**
	 * Returns the decisions of the rules whose pattern starts a command, as Codex matches a prefix rule.
	 *
	 * @param rules   a rules file's content
	 * @param command the command's tokens
	 * @return the decisions in file order
	 */
	private static List<String> decisions(String rules, List<String> command)
	{
		List<String> decisions = new ArrayList<>();
		Matcher matcher = PREFIX_RULE.matcher(rules);
		while (matcher.find())
		{
			List<String> pattern = new ArrayList<>();
			for (JsonNode token : MAPPER.readTree(matcher.group(1)))
				pattern.add(token.stringValue());
			if (pattern.size() <= command.size() && command.subList(0, pattern.size()).equals(pattern))
				decisions.add(MAPPER.readTree(matcher.group(2)).stringValue());
		}
		return decisions;
	}

	/**
	 * Returns the installer launcher of a version folder, as the platform that runs the test names it:
	 * {@code bin/installer.ps1} on Windows and {@code bin/installer} elsewhere.
	 *
	 * @param home    the Codex home
	 * @param version the plugin version
	 * @return the launcher
	 */
	private static Path installer(Path home, String version)
	{
		String name = "bin/installer";
		if (Platform.current().isWindows())
			name += ".ps1";
		return home.resolve("plugins/cache/cat/cat").resolve(version).resolve(name);
	}

	/**
	 * Returns the tokens of the command that runs a launcher on the platform that runs the test.
	 *
	 * @param launcher the launcher
	 * @return on Windows, PowerShell's fixed non-interactive form for the launcher script; elsewhere, the launcher
	 */
	private static List<String> launcherCommand(Path launcher)
	{
		List<String> command = new ArrayList<>();
		if (Platform.current().isWindows())
		{
			command.addAll(List.of("powershell.exe", "-NoProfile", "-NonInteractive", "-ExecutionPolicy", "Bypass",
				"-File"));
		}
		command.add(launcher.toString());
		return command;
	}

	/**
	 * Returns the tokens of the command that runs a launcher, as a rule's pattern lists them.
	 *
	 * @param launcher the launcher
	 * @return the string literals of {@link #launcherCommand(Path)}, separated by {@code ", "}
	 */
	private static String quotedCommand(Path launcher)
	{
		List<String> quoted = new ArrayList<>();
		for (String token : launcherCommand(launcher))
			quoted.add(MAPPER.writeValueAsString(token));
		return String.join(", ", quoted);
	}

	/**
	 * Creates the files that activation leaves before registration: the marketplace source and its cache copy.
	 *
	 * @param home the harness home
	 * @throws IOException if a fixture cannot be written
	 */
	private static void activate(Path home) throws IOException
	{
		Path plugin = home.resolve("plugins/cat-marketplace/plugins/cat");
		write(plugin.resolve(".codex-plugin/plugin.json"), "{\"name\":\"cat\",\"version\":\"" + VERSION + "\"}\n");
		write(plugin.resolve("install/codex-marketplace.json"), METADATA);
		write(plugin.resolve("client/runtime-binding"), "/runtime\n");
		copy(plugin, home.resolve("plugins/cache/cat/cat").resolve(VERSION));
	}

	/**
	 * Writes the cache that {@code codex plugin add} leaves: it replaces the plugin's cache directory with a copy of
	 * the marketplace source.
	 *
	 * @param home  the harness home
	 * @param extra a relative file that the copy adds, or empty for an exact copy
	 * @throws IOException if the copy fails
	 */
	private static void cacheAsCodexLeavesIt(Path home, String extra) throws IOException
	{
		Path cache = home.resolve("plugins/cache/cat/cat");
		TemporaryDirectories.deleteRecursively(cache);
		copy(home.resolve("plugins/cat-marketplace/plugins/cat"), cache.resolve(VERSION));
		if (!extra.isEmpty())
			write(cache.resolve(VERSION).resolve(extra), "extra");
	}

	/**
	 * Copies a directory tree.
	 *
	 * @param source      the tree
	 * @param destination the new directory
	 * @throws IOException if the copy fails
	 */
	private static void copy(Path source, Path destination) throws IOException
	{
		try (Stream<Path> paths = Files.walk(source))
		{
			for (Path path : (Iterable<Path>) paths::iterator)
			{
				Path target = destination.resolve(source.relativize(path).toString());
				if (Files.isDirectory(path))
					Files.createDirectories(target);
				else
					Files.copy(path, target);
			}
		}
	}

	/**
	 * Writes a fixture file, creating its parent directories.
	 *
	 * @param file    the file
	 * @param content its content
	 * @throws IOException if the file cannot be written
	 */
	private static void write(Path file, String content) throws IOException
	{
		Files.createDirectories(file.getParent());
		Files.writeString(file, content);
	}

	/**
	 * Returns the variable that names the user's home directory, from which Codex derives its default home.
	 *
	 * @return {@code USERPROFILE} on Windows, {@code HOME} elsewhere
	 */
	private static String userHomeVariable()
	{
		if (System.getProperty("os.name").startsWith("Windows"))
			return "USERPROFILE";
		return "HOME";
	}

	/**
	 * Returns an absolute path beneath this module's test directory without creating it.
	 *
	 * @param relative the path relative to the test directory
	 * @return the absolute, normalized path
	 * @throws IOException if the test directory cannot be created
	 */
	private static Path absoluteTestPath(String relative) throws IOException
	{
		return testRoot().resolve(relative).normalize();
	}

	/**
	 * Locates build-owned fixture storage passed explicitly by Maven.
	 *
	 * @return a directory beneath this module's target directory
	 * @throws IOException if the directory cannot be created
	 */
	private static Path testRoot() throws IOException
	{
		return Files.createDirectories(Path.of(System.getProperty("cat.installer.test.directory")).toAbsolutePath());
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
	 * The installer reads the writable roots of the user's configuration, the machine-wide configuration and the
	 * working directory's project configuration, and marks each grant possible, because it cannot tell which session
	 * the grant will apply to.
	 *
	 * @throws IOException if the test directory cannot be used
	 */
	@Test
	public void readsWritableRoots() throws IOException
	{
		// Requirement: R-I28
		// Requirement: R-I26
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path userHome = cleanup.add(Files.createTempDirectory(testRoot(), "integration-")).toRealPath();
			Path home = Files.createDirectories(userHome.resolve(".codex"));
			Path system = Files.createDirectories(userHome.resolve("etc-codex"));
			Path work = Files.createDirectories(userHome.resolve("work"));
			Path tools = userHome.resolve("tools");
			Path machineTools = userHome.resolve("machine-tools");
			Path projectTools = userHome.resolve("project-tools");
			Path configuration = home.resolve("config.toml");
			Files.writeString(configuration, "sandbox_mode = \"workspace-write\"\n[sandbox_workspace_write]\n" +
				"writable_roots = [" + MAPPER.writeValueAsString(tools.toString()) + "]\n");
			Files.writeString(system.resolve("config.toml"), "[sandbox_workspace_write]\nwritable_roots = [" +
				MAPPER.writeValueAsString(machineTools.toString()) + "]\n");
			Files.createDirectories(work.resolve(".codex"));
			Files.writeString(work.resolve(".codex/config.toml"), "[sandbox_workspace_write]\nwritable_roots = [" +
				MAPPER.writeValueAsString(projectTools.toString()) + "]\n");

			SandboxWrites writes = new CodexIntegration(CodexSystemFolder.at(system)).
				sandboxWrites(home, userHome, work, Optional.empty());

			Map<Path, WriteGrant> byPath = new TreeMap<>();
			for (WriteGrant grant : writes.grants())
				byPath.putIfAbsent(grant.path(), grant);
			requireThat(byPath.get(tools).setting(), "setting").
				contains("sandbox_workspace_write.writable_roots").contains(configuration.toString());
			requireThat(byPath.get(tools).possible(), "possible").isTrue();
			requireThat(byPath.get(machineTools).setting(), "machine").contains(system.resolve("config.toml").toString());
			requireThat(byPath.get(projectTools).setting(), "project").
				contains(work.resolve(".codex/config.toml").toString());
			requireThat(writes.problems(), "problems").isEmpty();
		}
	}

	/**
	 * On native Windows the install recommends Codex's {@code mxc} sandbox implementation when the user's configuration
	 * selects another one, and recommends nothing when it selects {@code mxc} or off Windows.
	 *
	 * @throws IOException if the test directory cannot be used
	 */
	@Test
	public void recommendsMxcOnWindows() throws IOException
	{
		// Requirement: R-I47
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path userHome = cleanup.add(Files.createTempDirectory(testRoot(), "integration-")).toRealPath();
			Path home = Files.createDirectories(userHome.resolve(".codex"));
			Path system = Files.createDirectories(userHome.resolve("etc-codex"));
			CodexIntegration integration = new CodexIntegration(CodexSystemFolder.at(system));
			Files.writeString(home.resolve("config.toml"), "[windows]\nsandbox = \"elevated\"\n");

			requireThat(integration.sandboxRecommendation(Platform.WINDOWS_X64, home).orElse(""), "elevated").
				contains("[windows] sandbox = \"mxc\"");
			requireThat(integration.sandboxRecommendation(Platform.LINUX_X64, home), "linux").isEmpty();

			Files.writeString(home.resolve("config.toml"), "[windows]\nsandbox = \"mxc\"\n");
			requireThat(integration.sandboxRecommendation(Platform.WINDOWS_X64, home), "mxc").isEmpty();
		}
	}

	/**
	 * On Windows the installer reads the machine-wide configuration from the program data folder, so that the
	 * check of {@code PATH} runs there, and reads no machine-wide managed configuration, which Codex does not read.
	 *
	 * @throws IOException if the test directory cannot be used
	 */
	@Test
	public void readsWindowsMachineFolder() throws IOException
	{
		// Requirement: R-I31
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path userHome = cleanup.add(Files.createTempDirectory(testRoot(), "integration-")).toRealPath();
			Path home = Files.createDirectories(userHome.resolve(".codex"));
			Path work = Files.createDirectories(userHome.resolve("work"));
			Path programData = userHome.resolve("ProgramData");
			CodexSystemFolder windows = CodexSystemFolder.of(Platform.WINDOWS_X64,
				Map.of("ProgramData", programData.toString()),
				(key, name) -> Optional.empty());
			Path machineTools = userHome.resolve("machine-tools");
			Path managedTools = userHome.resolve("managed-tools");
			Files.createDirectories(windows.folder());
			Files.writeString(home.resolve("config.toml"), "sandbox_mode = \"workspace-write\"\n");
			Files.writeString(windows.config(), "[sandbox_workspace_write]\nwritable_roots = [" +
				MAPPER.writeValueAsString(machineTools.toString()) + "]\n");
			Files.writeString(windows.folder().resolve("managed_config.toml"), "[sandbox_workspace_write]\n" +
				"writable_roots = [" + MAPPER.writeValueAsString(managedTools.toString()) + "]\n");

			SandboxWrites writes = new CodexIntegration(windows).sandboxWrites(home, userHome, work, Optional.empty());

			Map<Path, WriteGrant> byPath = new TreeMap<>();
			for (WriteGrant grant : writes.grants())
				byPath.putIfAbsent(grant.path(), grant);
			requireThat(byPath.get(machineTools).setting(), "machine").contains(windows.config().toString());
			requireThat(byPath.containsKey(managedTools), "managedGranted").isFalse();
			requireThat(writes.problems(), "problems").isEmpty();
		}
	}

	/**
	 * Configurations that list writable roots but set no sandbox mode, and one that sets {@code danger-full-access}, give
	 * no grant to warn of, because with no sandbox nothing is protected to begin with, and the working directory and the
	 * temporary folders are not reported either.
	 *
	 * @throws IOException if the test directory cannot be used
	 */
	@Test
	public void readsNoWritableRootsWhenNoSandboxIsSet() throws IOException
	{
		// Requirement: R-I26
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path userHome = cleanup.add(Files.createTempDirectory(testRoot(), "integration-")).toRealPath();
			Path home = Files.createDirectories(userHome.resolve(".codex"));
			Path system = Files.createDirectories(userHome.resolve("etc-codex"));
			Path work = Files.createDirectories(userHome.resolve("work"));
			Files.writeString(home.resolve("config.toml"), "[sandbox_workspace_write]\nwritable_roots = [" +
				MAPPER.writeValueAsString(userHome.resolve("tools").toString()) + "]\n");
			Files.writeString(system.resolve("config.toml"), "[sandbox_workspace_write]\nwritable_roots = [" +
				MAPPER.writeValueAsString(userHome.resolve("machine-tools").toString()) + "]\n");
			Files.createDirectories(work.resolve(".codex"));
			Files.writeString(work.resolve(".codex/config.toml"), "[sandbox_workspace_write]\nwritable_roots = [" +
				MAPPER.writeValueAsString(userHome.resolve("project-tools").toString()) + "]\n");
			CodexIntegration integration = new CodexIntegration(CodexSystemFolder.at(system));

			SandboxWrites unset = integration.sandboxWrites(home, userHome, work, Optional.empty());

			requireThat(unset.grants(), "unsetGrants").isEmpty();
			requireThat(unset.problems(), "unsetProblems").isEmpty();

			Files.writeString(home.resolve("config.toml"), "sandbox_mode = \"danger-full-access\"\n" +
				"[sandbox_workspace_write]\nwritable_roots = [" +
				MAPPER.writeValueAsString(userHome.resolve("tools").toString()) + "]\n");
			Files.delete(system.resolve("config.toml"));
			Files.delete(work.resolve(".codex/config.toml"));

			requireThat(integration.
				sandboxWrites(home, userHome, work, Optional.empty()).grants(), "unrestrictedGrants").isEmpty();
		}
	}

	/**
	 * A home with no {@code config.toml} gives no configured grant and no problem, and one that is not TOML gives a
	 * problem that names the file, because the reading must not leave out what it cannot read without saying so.
	 *
	 * @throws IOException if the test directory cannot be used
	 */
	@Test
	public void listsBadConfigurationAsProblem() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path userHome = cleanup.add(Files.createTempDirectory(testRoot(), "integration-")).toRealPath();
			Path home = Files.createDirectories(userHome.resolve(".codex"));
			Path system = Files.createDirectories(userHome.resolve("etc-codex"));
			CodexIntegration integration = new CodexIntegration(CodexSystemFolder.at(system));

			requireThat(integration.
				sandboxWrites(home, userHome, userHome, Optional.empty()).problems(), "missing").isEmpty();

			Files.writeString(home.resolve("config.toml"), "writable_roots = [");

			SandboxWrites malformed = integration.sandboxWrites(home, userHome, userHome, Optional.empty());
			requireThat(malformed.problems().size(), "problems").isEqualTo(1);
			requireThat(malformed.problems().get(0), "problem").contains(home.resolve("config.toml").toString());
		}
	}

	/**
	 * The installer's report to a person names the harness by the name that its users know.
	 */
	@Test
	public void namesCodex()
	{
		requireThat(provider().productName(), "productName").isEqualTo("Codex");
	}

	/**
	 * The variable that moves the Codex home is the one that Codex reads.
	 */
	@Test
	public void namesCodexHomeVariable()
	{
		// Requirement: R-I106
		requireThat(provider().homeVariable(), "homeVariable").isEqualTo("CODEX_HOME");
	}

	/**
	 * Finds the Codex integration through the same registration that the installer consumes.
	 *
	 * @return the Codex integration
	 */
	private static HarnessIntegration provider()
	{
		return ServiceLoader.load(HarnessIntegration.class).stream().map(ServiceLoader.Provider::get).
			filter(provider -> provider.harness().equals("codex")).findFirst().
			orElseThrow(() -> new AssertionError("The Codex harness integration service is missing"));
	}
}
