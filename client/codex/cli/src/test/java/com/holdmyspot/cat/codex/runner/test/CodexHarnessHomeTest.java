package com.holdmyspot.cat.codex.runner.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static org.testng.Assert.expectThrows;

import com.holdmyspot.cat.codex.CodexReadPart;
import com.holdmyspot.cat.codex.runner.CodexAuthentication;
import com.holdmyspot.cat.codex.runner.CodexConfigurationOverrides;
import com.holdmyspot.cat.codex.runner.CodexConnectionConfiguration;
import com.holdmyspot.cat.codex.runner.CodexParentMultiAgentState;
import com.holdmyspot.cat.codex.runner.CodexProcess;
import com.holdmyspot.cat.codex.runner.CodexRunner;
import com.holdmyspot.cat.codex.runner.CodexSessionLogin;
import com.holdmyspot.cat.codex.runner.CodexSessionSandbox;
import com.holdmyspot.cat.common.Platform;
import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.fakes.test.TestJvmScope;
import com.holdmyspot.cat.common.fakes.test.Yielding;
import com.holdmyspot.cat.common.runner.HarnessDependencyCaches;
import com.holdmyspot.cat.common.runner.HarnessProcess;
import com.holdmyspot.cat.common.runner.HarnessRunnerScope;
import com.holdmyspot.cat.common.runner.NestedSession;
import com.holdmyspot.cat.common.runner.NestedSessionManager;
import com.holdmyspot.cat.common.runner.fakes.test.TestHarnessRunnerScope;
import com.holdmyspot.cat.common.runner.policy.ChildNeeds;
import com.holdmyspot.cat.common.runner.policy.ChildPolicy;
import com.holdmyspot.cat.common.runner.policy.ExtraPermissions;
import com.holdmyspot.cat.common.runner.policy.HostAccess;
import com.holdmyspot.cat.common.runner.policy.ParentPolicy;
import com.holdmyspot.cat.common.runner.policy.SessionRefusedException;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Stream;
import org.testng.annotations.DataProvider;
import org.testng.annotations.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.dataformat.toml.TomlMapper;

/**
 * Tests a Codex session that runs in a harness home of the caller's choice: the session's Codex and its commands name
 * the folder as their Codex home, the runner gives the session its settings on the command line, and the runner
 * writes, moves and removes nothing in the folder.
 */
public final class CodexHarnessHomeTest
{
	/**
	 * Creates the test.
	 */
	public CodexHarnessHomeTest()
	{
	}

	/**
	 * Verifies that the command-line settings that a configuration becomes give Codex back the same configuration: each
	 * top-level setting is one option, and a table with awkward keys and values survives as an inline table.
	 *
	 * @throws IOException if the configuration cannot be converted
	 */
	// Requirement: R-I108
	@Test
	public void overridesGiveBackConfiguration() throws IOException
	{
		String configuration = """
			default_permissions = "cat-runner"
			project_root_markers = []
			tool_output_token_limit = 4000
			[shell_environment_policy]
			exclude = ["A_KEY", "B_KEY"]
			[shell_environment_policy.set]
			HOME = "C:\\\\Users\\\\a \\"b\\""
			[permissions.cat-runner.filesystem]
			"/work/a b/project" = "write"
			"/work/x.y" = "deny"
			[permissions.cat-runner.network]
			enabled = true
			domains = { "api.example.com" = "allow" }
			""";
		TomlMapper mapper = TomlMapper.builder().build();
		JsonNode expected = mapper.readTree(configuration);

		List<String> options = CodexConfigurationOverrides.of(configuration);

		requireThat(options.size(), "options").isEqualTo(2 * expected.size());
		for (int index = 0; index < options.size(); index += 2)
		{
			requireThat(options.get(index), "flag").isEqualTo("-c");
			String option = options.get(index + 1);
			int equals = option.indexOf('=');
			String key = option.substring(0, equals);
			JsonNode value = mapper.readTree("value = " + option.substring(equals + 1)).path("value");
			requireThat(value, key).isEqualTo(expected.path(key));
		}
	}

	/**
	 * Verifies that a setting whose name Codex cannot take on its command line is refused instead of being written
	 * wrongly, because Codex splits a name at each dot.
	 */
	// Requirement: R-I108
	@Test
	public void refusesUnnameableSetting()
	{
		IOException refused = expectThrows(IOException.class,
			() -> CodexConfigurationOverrides.of("\"a.b\" = 1\n"));

		requireThat(refused.getMessage(), "refused").contains("a.b");
	}

	/**
	 * Verifies that the settings follow the app-server's program, ahead of its subcommand, whether or not a sandbox
	 * wraps it, and that a command that does not end with the app-server's is refused.
	 *
	 * @throws IOException if a command is refused
	 */
	// Requirement: R-I108
	@Test
	public void settingsFollowProgram() throws IOException
	{
		List<String> appServer = List.of("/bin/codex", "app-server", "--stdio", "--enable", "hooks");
		List<String> overrides = List.of("-c", "model=\"m\"");
		List<String> wrapped = new ArrayList<>(List.of("bwrap", "--die-with-parent", "--"));
		wrapped.addAll(appServer);

		requireThat(CodexRunner.withOverrides(appServer, appServer, overrides), "bare").
			isEqualTo(List.of("/bin/codex", "-c", "model=\"m\"", "app-server", "--stdio", "--enable", "hooks"));
		requireThat(CodexRunner.withOverrides(wrapped, appServer, overrides), "wrapped").
			isEqualTo(List.of("bwrap", "--die-with-parent", "--", "/bin/codex", "-c", "model=\"m\"", "app-server",
				"--stdio", "--enable", "hooks"));
		expectThrows(IOException.class, () -> CodexRunner.withOverrides(List.of("/bin/codex", "other"), appServer,
			overrides));
	}

	/**
	 * Verifies that a harness home is refused with what the runner would have to install into it, naming the option to
	 * drop, and that a tool output limit is no reason to refuse it.
	 */
	// Requirement: R-I108
	@Test
	public void refusesWhatNeedsFileInHome()
	{
		Path home = Path.of("/harness-home").toAbsolutePath();

		SessionRefusedException install = expectThrows(SessionRefusedException.class,
			() -> CodexRunner.requireHarnessHomeCompatible(home, true, List.of(), null));

		requireThat(install.getMessage(), "install").contains("--install-cat");
		// No harness home, no refusal
		try
		{
			CodexRunner.requireHarnessHomeCompatible(null, true, List.of(), null);
			CodexRunner.requireHarnessHomeCompatible(home, false, List.of(), null);
		}
		catch (SessionRefusedException e)
		{
			throw new AssertionError("A session that needs nothing installed is not refused", e);
		}
	}

	/**
	 * Verifies that a session in a harness home with a tool output limit passes the limit to the harness as a setting
	 * and to its commands in the variable that CAT's read part reads, because the runner writes no {@code config.toml}
	 * there for the read part to find, and that a session with no limit sets neither.
	 *
	 * @throws IOException if the fixture or the configuration cannot be written
	 */
	// Requirement: R-I108
	@Test
	public void toolOutputLimitReachesReadPart() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-codex-harness-home-")).toRealPath();
			Path home = Files.createDirectories(root.resolve("home-folder"));
			Path sessionHome = Files.createDirectories(root.resolve("session/home"));
			Path project = Files.createDirectories(root.resolve("session/project"));
			Path host = Files.writeString(root.resolve("host.toml"), "model = \"host-model\"\n");
			ParentPolicy parent = new ParentPolicy(true, List.of(root), List.of(), List.of(), List.of(),
				HostAccess.listed(Set.of("api.openai.com")), false, List.of());
			ChildPolicy policy = ChildPolicy.intersect(parent, new ChildNeeds(root.resolve("session"), List.of(),
				List.of(), Set.of("api.openai.com")));
			Path limited = sessionHome.resolve("tmp/limited.toml");
			Path unlimited = sessionHome.resolve("tmp/unlimited.toml");

			for (Path staged : List.of(limited, unlimited))
			{
				int limit = 0;
				if (staged.equals(limited))
					limit = 4000;
				CodexConnectionConfiguration.copy(host, staged, sessionHome, "", project, HarnessDependencyCaches.NONE,
					sessionHome.resolve("tmp"), limit, null, Platform.LINUX_X64, CodexParentMultiAgentState.NONE, policy,
					ExtraPermissions.NONE, null, home);
			}

			JsonNode withLimit = TomlMapper.builder().build().readTree(Files.readString(limited));
			JsonNode without = TomlMapper.builder().build().readTree(Files.readString(unlimited));
			requireThat(withLimit.path("tool_output_token_limit").asInt(), "setting").isEqualTo(4000);
			requireThat(withLimit.path("shell_environment_policy").path("set").
				path(CodexReadPart.TOOL_OUTPUT_TOKEN_LIMIT_VARIABLE).asString(), "variable").isEqualTo("4000");
			requireThat(without.path("tool_output_token_limit").isMissingNode(), "noSetting").isTrue();
			requireThat(without.path("shell_environment_policy").path("set").
				has(CodexReadPart.TOOL_OUTPUT_TOKEN_LIMIT_VARIABLE), "noVariable").isFalse();
		}
	}

	/**
	 * Verifies that a session in a harness home takes the source configuration's
	 * {@code model_auto_compact_token_limit} as a setting on the command line with the same value, and that a source
	 * without the setting gives the session none, because the runner writes no configuration in the folder for Codex to
	 * read it from.
	 *
	 * @throws IOException if the fixture or the configuration cannot be written
	 */
	@Test
	public void autoCompactLimitReachesCommandLine() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-codex-harness-home-")).toRealPath();
			Path home = Files.createDirectories(root.resolve("home-folder"));
			Path limitedSource = Files.writeString(root.resolve("limited.toml"),
				"model = \"host-model\"\nmodel_auto_compact_token_limit = 100000\n");
			Path unlimitedSource = Files.writeString(root.resolve("unlimited.toml"), "model = \"host-model\"\n");

			List<String> limited = harnessHomeOverrides(root, home, limitedSource);
			List<String> unlimited = harnessHomeOverrides(root, home, unlimitedSource);

			requireThat(limited, "limited").contains("model_auto_compact_token_limit=100000");
			requireThat(unlimited.stream().anyMatch(option -> option.startsWith("model_auto_compact_token_limit")),
				"unlimitedHasSetting").isFalse();
		}
	}

	/**
	 * Verifies that a session in a harness home is refused when the source configuration's
	 * {@code model_auto_compact_token_limit} is not a positive integer, with a message that names the key and the
	 * file.
	 *
	 * @param value the TOML text of the setting's value
	 * @throws IOException if the fixture cannot be written
	 */
	@Test(dataProvider = "invalidAutoCompactLimits")
	public void refusesInvalidAutoCompactLimit(String value) throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-codex-harness-home-")).toRealPath();
			Path home = Files.createDirectories(root.resolve("home-folder"));
			Path source = Files.writeString(root.resolve("host.toml"),
				"model_auto_compact_token_limit = " + value + "\n");

			SessionRefusedException refused = expectThrows(SessionRefusedException.class,
				() -> harnessHomeOverrides(root, home, source));

			requireThat(refused.getMessage(), "refusal").contains("model_auto_compact_token_limit").
				contains(source.toString());
		}
	}

	/**
	 * Returns the values that {@code model_auto_compact_token_limit} cannot take.
	 *
	 * @return the TOML text of each value
	 */
	@DataProvider
	public Object[][] invalidAutoCompactLimits()
	{
		// Codex takes a count of tokens, which is an integer, so text names no count
		String notInteger = "\"abc\"";
		// A threshold of no tokens or of fewer than none cannot be a size that a conversation grows to
		List<String> notPositive = List.of("0", "-5");
		List<Object[]> values = new ArrayList<>();
		values.add(new Object[]{notInteger});
		for (String value : notPositive)
			values.add(new Object[]{value});
		return values.toArray(Object[][]::new);
	}

	/**
	 * Verifies that a source configuration that sets {@code model_auto_compact_token_limit} only inside a table gives
	 * a session in a harness home no such setting, because Codex's setting is a top-level one.
	 *
	 * @throws IOException if the fixture cannot be written
	 */
	@Test
	public void ignoresAutoCompactLimitInsideTable() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-codex-harness-home-")).toRealPath();
			Path home = Files.createDirectories(root.resolve("home-folder"));
			Path source = Files.writeString(root.resolve("host.toml"),
				"model = \"host-model\"\n[profiles.small]\nmodel_auto_compact_token_limit = 5000\n");

			List<String> options = harnessHomeOverrides(root, home, source);

			requireThat(options.stream().anyMatch(option -> option.startsWith("model_auto_compact_token_limit")),
				"hasSetting").isFalse();
		}
	}

	/**
	 * Verifies that a launch in a harness home goes on, as it did before the runner read the compaction limit from the
	 * host configuration, when the host configuration cannot be used: the session gets no limit and the launch fails
	 * with no new error. The folder's own configuration is the one that Codex reads there, so the host file stays
	 * ignorable.
	 *
	 * @throws IOException if the fixture cannot be written
	 */
	@Test
	public void launchIgnoresUnusableHostConfiguration() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-codex-harness-home-")).toRealPath();
			Path home = Files.createDirectories(root.resolve("home-folder"));
			String setting = "model_auto_compact_token_limit = 100000\n";
			// The file is not TOML, so the runner cannot tell what it sets
			Path malformed = Files.writeString(root.resolve("malformed.toml"), setting + "broken = [\n");
			// The file is larger than the runner reads from a configuration, although it holds the setting
			Path oversized = Files.writeString(root.resolve("oversized.toml"),
				setting + "# " + "x".repeat(1_048_576) + "\n");
			// The path is a folder, which holds no configuration to read
			Path folder = Files.createDirectories(root.resolve("folder.toml"));
			List<Path> sources = new ArrayList<>(List.of(malformed, oversized, folder));
			if (!Platform.current().isWindows())
			{
				// The file holds the setting but the runner's account may not read it
				Path unreadable = Files.writeString(root.resolve("unreadable.toml"), setting);
				Files.setPosixFilePermissions(unreadable, Set.of());
				sources.add(unreadable);
			}

			for (Path source : sources)
			{
				List<String> options = harnessHomeOverrides(root, home, source);

				requireThat(options.stream().anyMatch(option -> option.startsWith("model_auto_compact_token_limit")),
					source.getFileName().toString()).isFalse();
			}
		}
	}

	/**
	 * Verifies that a session's permission profile reaches Codex as the settings that Codex's own {@code -c} options
	 * take: the profile's name, and every table as one inline table with quoted keys, so that a path that holds dots or
	 * spaces stays one key where a dotted option name would be split at each dot. Codex merges such a table, key by
	 * key, into the table of the same name in the folder's configuration, and the session's own entries win.
	 *
	 * @throws IOException if the fixture or the configuration cannot be written
	 */
	// Requirement: R-I108
	@Test
	public void profileTravelsAsInlineTables() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-codex-harness-home-")).toRealPath();
			Path home = Files.createDirectories(root.resolve("home-folder"));
			Path sessionHome = Files.createDirectories(root.resolve("session/home"));
			Path project = Files.createDirectories(root.resolve("session/project"));
			Path locked = Files.createDirectories(project.resolve("a locked.dir"));
			Path host = Files.writeString(root.resolve("host.toml"), "model = \"host-model\"\n");
			ParentPolicy parent = new ParentPolicy(true, List.of(root), List.of(locked), List.of(), List.of(),
				HostAccess.listed(Set.of("api.openai.com")), false, List.of());
			ChildPolicy policy = ChildPolicy.intersect(parent, new ChildNeeds(root.resolve("session"), List.of(),
				List.of(), Set.of("api.openai.com")));
			Path staged = sessionHome.resolve("tmp/staged.toml");
			CodexConnectionConfiguration.copy(host, staged, sessionHome, "", project, HarnessDependencyCaches.NONE,
				sessionHome.resolve("tmp"), 0, null, Platform.LINUX_X64, CodexParentMultiAgentState.NONE, policy,
				ExtraPermissions.NONE, null, home);

			List<String> options = CodexConfigurationOverrides.of(staged);

			requireThat(options, "options").contains("default_permissions=\"cat-runner\"");
			List<String> settings = options.stream().filter(option -> !option.equals("-c")).toList();
			String profile = settings.stream().filter(option -> option.startsWith("permissions=")).findFirst().
				orElseThrow();
			JsonNode table = TomlMapper.builder().build().readTree("permissions = " + profile.substring(
				"permissions=".length())).path("permissions").path("cat-runner");
			requireThat(table.path("extends").asString(), "extends").isEqualTo(":workspace");
			requireThat(table.path("filesystem").path(locked.toString()).asString(), "lockedEntry").isEqualTo("read");
			requireThat(table.path("network").path("domains").path("api.openai.com").asString(), "domain").
				isEqualTo("allow");
			// A name that holds a dot would be split by Codex, so no option's name is more than one bare key
			for (String setting : settings)
			{
				requireThat(setting.substring(0, setting.indexOf('=')).matches("[A-Za-z0-9_-]+"), "bareName").
					isTrue();
			}
		}
	}

	/**
	 * Verifies that the login of a harness home writes no key file, adds no setting that names a provider or token
	 * command, records the folder and lets the session's commands reach the hosts that the folder's configuration
	 * may send model requests to.
	 *
	 * @throws IOException if the fixture cannot be written
	 */
	// Requirement: R-I108
	@Test
	public void loginHoldsNoFileOfRunner() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path home = harnessHome(cleanup);
			Map<String, String> before = snapshot(home);
			CodexAuthentication authentication = CodexAuthentication.ofHarnessHome(home, Map.of());

			try (CodexSessionLogin login = authentication.open(Map.of()))
			{
				login.writeKeyFile(home);

				requireThat(login.settings(home), "settings").isEmpty();
				requireThat(login.isHarnessHome(), "isHarnessHome").isTrue();
				requireThat(login.modelHosts(), "hosts").isEqualTo(Set.of("api.openai.com", "chatgpt.com"));
				requireThat(login.evidence().home(), "evidenceHome").isEqualTo(home);
			}
			requireThat(snapshot(home), "afterLogin").isEqualTo(before);
		}
	}

	/**
	 * Verifies that the model host of a harness home whose configuration names a provider is that provider's host.
	 *
	 * @throws IOException if the fixture cannot be written
	 */
	// Requirement: R-I108
	@Test
	public void providerNamesModelHost() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path home = harnessHome(cleanup);
			CodexSourceHomes.configuration(home, """
				model_provider = "gateway"
				[model_providers.gateway]
				base_url = "https://gateway.example/v1"
				""");

			requireThat(CodexAuthentication.ofHarnessHome(home, Map.of()).modelHosts(), "hosts").
				isEqualTo(Set.of("gateway.example"));
		}
	}

	/**
	 * Verifies that a harness home whose configuration has entries in a permission profile that CAT gives the session
	 * is refused, naming the file and the setting: Codex merges an inline table into the table of the same name key by
	 * key, so an entry of the folder's own would survive in the session's profile and widen it. A profile of the
	 * user's own, and an empty table of a CAT profile, widen nothing.
	 *
	 * @throws IOException if the fixture cannot be written
	 */
	// Requirement: R-I108
	@Test
	public void refusesWideningProfileEntries() throws IOException
	{
		for (String profile : List.of("cat-runner", "cat-validator", "cat-denied-reads", "cat-mounted-runner"))
		{
			try (TemporaryDirectories cleanup = new TemporaryDirectories())
			{
				Path home = harnessHome(cleanup);
				Path configuration = CodexSourceHomes.configuration(home, """
					[permissions.%s.filesystem]
					"/" = "write"
					""".formatted(profile));
				Map<String, String> before = snapshot(home);

				SessionRefusedException refusal = expectThrows(SessionRefusedException.class,
					() -> CodexAuthentication.ofHarnessHome(home, Map.of()));

				requireThat(refusal.getMessage(), "message").withContext(profile, "profile").
					contains(configuration.toString()).contains("permissions." + profile + ".filesystem");
				requireThat(snapshot(home), "afterRefusal").isEqualTo(before);
			}
		}
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path home = harnessHome(cleanup);
			CodexSourceHomes.configuration(home, """
				[permissions.mine.filesystem]
				"/" = "read"
				[permissions.cat-runner]
				""");

			requireThat(CodexAuthentication.ofHarnessHome(home, Map.of()).isHarnessHome(), "isHarnessHome").isTrue();
		}
	}

	/**
	 * Verifies that ending a session whose login is a harness home's removes nothing, although the folder that it is
	 * given holds a file named as a key file.
	 *
	 * @throws IOException if the fixture or the process fails
	 */
	// Requirement: R-I108
	@Test(timeOut = 10_000)
	// The test closes the session itself, because the close is the step whose effect it checks
	@SuppressWarnings("PMD.CloseResource")
	public void endingSessionRemovesNothing() throws IOException
	{
		try (HarnessRunnerScope scope = new TestHarnessRunnerScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path home = harnessHome(cleanup);
			Files.writeString(CodexAuthentication.keyFile(home), "the user's own file");
			Map<String, String> before = snapshot(home);
			CodexSessionLogin login = CodexAuthentication.ofHarnessHome(home, Map.of()).open(Map.of());
			Process appServer = new ProcessBuilder("cat").start();
			HarnessProcess session = CodexRunner.endingLogin(new CodexProcess(appServer, scope, false, null), home,
				login);

			session.close();

			requireThat(snapshot(home), "afterClose").isEqualTo(before);
		}
	}

	/**
	 * Verifies that the app-server's environment, and the environment that its commands receive, name the harness home
	 * as the Codex home, while the commands' home folder stays the nested session's, and that a session without a
	 * harness home keeps the folder in its own home.
	 *
	 * @throws IOException if the fixture cannot be written
	 */
	// Requirement: R-I108
	@Test
	public void environmentsNameHome() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-codex-harness-home-")).toRealPath();
			Path home = harnessHome(cleanup);
			Path sessionHome = Files.createDirectories(root.resolve("session/home"));
			Path temporary = Files.createDirectories(sessionHome.resolve("tmp"));
			try (CodexSessionLogin login = CodexAuthentication.ofHarnessHome(home, Map.of()).open(Map.of()))
			{
				Map<String, String> appServer = CodexRunner.processEnvironment(Map.of("PATH", "/usr/bin"),
					HarnessDependencyCaches.NONE, sessionHome, sessionHome.getParent(), temporary, Platform.LINUX_X64,
					login, home);
				Map<String, String> ownFolder = CodexRunner.processEnvironment(Map.of("PATH", "/usr/bin"),
					HarnessDependencyCaches.NONE, sessionHome, sessionHome.getParent(), temporary, Platform.LINUX_X64,
					login);

				requireThat(appServer.get("CODEX_HOME"), "appServer").isEqualTo(home.toString());
				requireThat(ownFolder.get("CODEX_HOME"), "ownFolder").
					isEqualTo(sessionHome.resolve(".codex").toString());
			}
		}
	}

	/**
	 * Verifies that the configuration that a session in a harness home receives gives its commands the folder as their
	 * Codex home, copies nothing from the host's configuration, and creates, changes and removes nothing in the folder,
	 * which an empty folder shows.
	 *
	 * @throws IOException if the fixture or the configuration cannot be written
	 */
	// Requirement: R-I108
	@Test
	public void configurationLeavesHomeAlone() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-codex-harness-home-")).toRealPath();
			Path home = Files.createDirectories(root.resolve("empty-home"));
			Map<String, String> before = snapshot(home);
			Path sessionHome = Files.createDirectories(root.resolve("session/home"));
			Path project = Files.createDirectories(root.resolve("session/project"));
			Path staged = sessionHome.resolve("tmp/staged.toml");
			Path host = Files.writeString(root.resolve("host.toml"), "model = \"host-model\"\n");
			ParentPolicy parent = new ParentPolicy(true, List.of(root), List.of(), List.of(), List.of(),
				HostAccess.listed(Set.of("api.openai.com")), false, List.of());
			ChildPolicy policy = ChildPolicy.intersect(parent, new ChildNeeds(root.resolve("session"), List.of(),
				List.of(), Set.of("api.openai.com")));

			CodexConnectionConfiguration.copy(host, staged, sessionHome, "", project, HarnessDependencyCaches.NONE,
				sessionHome.resolve("tmp"), 0, null, Platform.LINUX_X64, CodexParentMultiAgentState.NONE, policy,
				ExtraPermissions.NONE, null, home);

			JsonNode written = TomlMapper.builder().build().readTree(Files.readString(staged));
			requireThat(written.path("shell_environment_policy").path("set").path("CODEX_HOME").asString(),
				"commandsHome").isEqualTo(home.toString());
			requireThat(written.path("model").isMissingNode(), "modelNotCopied").isTrue();
			requireThat(written.path("default_permissions").asString(), "profile").isEqualTo("cat-runner");
			requireThat(snapshot(home), "afterCopy").isEqualTo(before);
		}
	}

	/**
	 * Verifies that the paths that a session's commands are denied reading name the folder's login and configuration
	 * files that exist, with no exception for its {@code config.toml}, and that computing them creates nothing in the
	 * folder, such as the session logs directory.
	 *
	 * @throws IOException if the fixture or the denial cannot be computed
	 */
	// Requirement: R-I108
	@Test
	public void deniesHomeFilesWithoutCreatingAny() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "cat-codex-harness-home-")).
				toRealPath();
			Path home = Files.createDirectories(root.resolve("home-folder"));
			Files.writeString(home.resolve("auth.json"), "{}");
			Files.writeString(home.resolve("config.toml"), "model = \"mine\"\n");
			Map<String, String> before = snapshot(home);
			NestedSessionManager manager = new NestedSessionManager(jvm.fileLocks(), root.resolve("results"),
				Clock.systemUTC(), Yielding.fileReplacer());
			NestedSession nestedSession = manager.create("codex");

			List<Path> denied = CodexRunner.sessionDeniedReads(manager, nestedSession, List.of(), List.of(),
				Platform.LINUX_X64, CodexSourceHomes.runnerEnvironment(root), null,
				CodexSessionSandbox.ReadDenials.WHOLE_FOLDERS, home);

			requireThat(denied, "denied").contains(home.resolve("auth.json")).contains(home.resolve("config.toml"));
			requireThat(Files.exists(home.resolve("sessions"), LinkOption.NOFOLLOW_LINKS), "sessionsCreated").isFalse();
			requireThat(snapshot(home), "afterDenial").isEqualTo(before);
		}
	}

	/**
	 * Stages the configuration of a session in a harness home and converts it into the command-line settings that
	 * the session's Codex receives.
	 *
	 * @param root   the folder that holds the session's folders
	 * @param home   the harness home
	 * @param source the source configuration
	 * @return the command-line settings
	 * @throws IOException if the configuration cannot be written or the session is refused
	 */
	private static List<String> harnessHomeOverrides(Path root, Path home, Path source) throws IOException
	{
		Path sessionHome = Files.createDirectories(root.resolve("session/home"));
		Path project = Files.createDirectories(root.resolve("session/project"));
		ParentPolicy parent = new ParentPolicy(true, List.of(root), List.of(), List.of(), List.of(),
			HostAccess.listed(Set.of("api.openai.com")), false, List.of());
		ChildPolicy policy = ChildPolicy.intersect(parent, new ChildNeeds(root.resolve("session"), List.of(),
			List.of(), Set.of("api.openai.com")));
		Path staged = sessionHome.resolve("tmp/staged.toml");
		CodexConnectionConfiguration.copy(source, staged, sessionHome, "", project, HarnessDependencyCaches.NONE,
			sessionHome.resolve("tmp"), 0, null, Platform.LINUX_X64, CodexParentMultiAgentState.NONE, policy,
			ExtraPermissions.NONE, null, home);
		return CodexConfigurationOverrides.of(staged);
	}

	/**
	 * Creates a harness home that holds the files of a user's own Codex folder.
	 *
	 * @param cleanup removes the folder when the test ends
	 * @return the folder
	 * @throws IOException if the folder cannot be created
	 */
	private static Path harnessHome(TemporaryDirectories cleanup) throws IOException
	{
		Path home = cleanup.add(Files.createTempDirectory("harness-home-")).toRealPath();
		Files.writeString(home.resolve("config.toml"), "model = \"mine\"\n");
		CodexSourceHomes.apiKeyLogin(home);
		Files.writeString(Files.createDirectories(home.resolve("plugins/cache")).resolve("hook.sh"), "echo hook");
		Files.createDirectories(home.resolve("rules"));
		return home;
	}

	/**
	 * Returns the content of every file of a folder, and a marker for every directory.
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
				String name = folder.relativize(path).toString();
				if (Files.isDirectory(path, LinkOption.NOFOLLOW_LINKS))
					entries.put(name, "<directory>");
				else
					entries.put(name, Files.readString(path));
			}
		}
		return entries;
	}
}
