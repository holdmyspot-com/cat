package com.holdmyspot.cat.codex.runner.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static java.nio.charset.StandardCharsets.UTF_8;
import static org.testng.Assert.expectThrows;

import com.holdmyspot.cat.codex.installer.CodexIntegration;
import com.holdmyspot.cat.codex.layout.CodexInstallation;
import com.holdmyspot.cat.codex.layout.CodexSystemFolder;
import com.holdmyspot.cat.codex.optimizer.RolloutInterruptSignal;
import com.holdmyspot.cat.codex.runner.CodexAuthentication;
import com.holdmyspot.cat.codex.runner.CodexConnectionConfiguration;
import com.holdmyspot.cat.codex.runner.CodexParentMultiAgentState;
import com.holdmyspot.cat.codex.runner.CodexProcess;
import com.holdmyspot.cat.codex.runner.CodexRunner.SessionSandbox;
import com.holdmyspot.cat.codex.runner.CodexRunner;
import com.holdmyspot.cat.codex.runner.CodexRunnerCli;
import com.holdmyspot.cat.codex.runner.CodexSessionSandbox;
import com.holdmyspot.cat.codex.runner.CodexSessionSandbox.ReadDenials;
import com.holdmyspot.cat.codex.runner.CodexSessionLogin;
import com.holdmyspot.cat.codex.runner.CodexTokenCommand;
import com.holdmyspot.cat.codex.runner.TomlStrings;
import com.holdmyspot.cat.common.Platform;
import com.holdmyspot.cat.common.PortableFiles;
import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.fakes.test.TestJvmScope;
import com.holdmyspot.cat.common.fakes.test.Yielding;
import com.holdmyspot.cat.common.release.fakes.test.FakeRelease;
import com.holdmyspot.cat.common.runner.AuthenticationOptions;
import com.holdmyspot.cat.common.runner.CatDenials;
import com.holdmyspot.cat.common.runner.HarnessDependencyCaches;
import com.holdmyspot.cat.common.runner.HarnessEnvironment;
import com.holdmyspot.cat.common.runner.HarnessProcess;
import com.holdmyspot.cat.common.runner.HarnessRunnerOptions;
import com.holdmyspot.cat.common.runner.HarnessRunnerScope;
import com.holdmyspot.cat.common.runner.HarnessTemporaryRoot;
import com.holdmyspot.cat.common.runner.InstalledRuntime;
import com.holdmyspot.cat.common.runner.LauncherArgumentFile;
import com.holdmyspot.cat.common.runner.LocalMarketplace;
import com.holdmyspot.cat.common.runner.NestedSession;
import com.holdmyspot.cat.common.runner.NestedSessionManager;
import com.holdmyspot.cat.common.runner.PluginDirectory;
import com.holdmyspot.cat.common.runner.RuntimeBinding;
import com.holdmyspot.cat.common.runner.SessionRequestAccess;
import com.holdmyspot.cat.common.runner.SessionRequestBroker;
import com.holdmyspot.cat.common.runner.SetupCommands;
import com.holdmyspot.cat.common.runner.fakes.test.FakeHarnessCli;
import com.holdmyspot.cat.common.runner.fakes.test.TestHarnessRunnerScope;
import com.holdmyspot.cat.common.runner.launcher.RunnerChildNeeds;
import com.holdmyspot.cat.common.runner.login.CodexLoginService;
import com.holdmyspot.cat.common.runner.policy.ChildNeeds;
import com.holdmyspot.cat.common.runner.policy.ChildNeedsReport;
import com.holdmyspot.cat.common.runner.policy.ChildPolicy;
import com.holdmyspot.cat.common.runner.policy.ParentWrites;
import com.holdmyspot.cat.common.runner.policy.ExtraPermissions;
import com.holdmyspot.cat.common.runner.policy.HostAccess;
import com.holdmyspot.cat.common.runner.policy.ParentPolicy;
import com.holdmyspot.cat.common.runner.policy.PolicyRefusal;
import com.holdmyspot.cat.common.runner.policy.SessionRefusedException;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.PrintStream;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.PosixFilePermissions;
import java.time.Clock;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Stream;
import org.testng.annotations.DataProvider;
import org.testng.annotations.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.dataformat.toml.TomlMapper;

/**
 * Tests {@link CodexRunner}.
 */
public final class CodexRunnerTest
{
	/**
	 * Quotes the paths that the rules name.
	 */
	private static final JsonMapper JSON = JsonMapper.builder().build();
	/**
	 * A release's template of the launcher argument file.
	 */
	private static final String ARGUMENT_TEMPLATE = """
		# CAT launcher options for {bin}
		--module-path "{bin}/runtime/modules"
		""";

	/**
	 * Verifies CAT is installed from this nested session's marketplace into the fresh isolated home.
	 */
	@Test
	public void reinstallsCatFromTheSessionMarketplace()
	{
		requireThat(CodexRunner.pluginSetupCommands("codex", Path.of("marketplace")), "commands").isEqualTo(List.of(
			List.of("codex", "plugin", "marketplace", "add", "marketplace"),
			List.of("codex", "plugin", "add", "cat@cat")));
	}

	/**
	 * Verifies a trial plugin is installed from its own session-local marketplace, which bears its name.
	 */
	@Test
	public void installsTrialPluginByName()
	{
		// Requirement: R-W12
		requireThat(CodexRunner.pluginSetupCommands("codex", Path.of("marketplace"), "release-docs"), "commands").
			isEqualTo(List.of(
				List.of("codex", "plugin", "marketplace", "add", "marketplace"),
				List.of("codex", "plugin", "add", "release-docs@release-docs")));
	}

	/**
	 * Verifies that a trial installs exactly its listed plugin, from a marketplace of its own, and neither CAT nor any
	 * other plugin.
	 *
	 * @throws IOException if the fixture cannot be written
	 */
	@Test
	public void installsExactlyListedPlugin() throws IOException
	{
		// Requirement: R-W12
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-codex-plugins-"));
			Path home = root.resolve("isolated");
			List<String> steps = new ArrayList<>();
			List<List<String>> commands = new ArrayList<>();

			CodexRunner.installPlugins("codex", artifact(root), false, List.of(plugin(root, "release-docs")),
				root.resolve("host"), home, Map.of(), Yielding.executableFiles(), Yielding.fileReplacer(),
				(command, step) ->
				{
					commands.add(command);
					steps.add(step);
				}, new PrintWriter(Writer.nullWriter()));

			Path marketplace = home.resolve("plugins/release-docs-marketplace");
			requireThat(steps, "steps").isEqualTo(List.of("trial-plugin-release-docs-marketplace-add",
				"trial-plugin-release-docs-add"));
			requireThat(commands, "commands").isEqualTo(CodexRunner.pluginSetupCommands("codex", marketplace,
				"release-docs"));
			requireThat(Files.readString(marketplace.resolve("plugins/release-docs/README.md")), "copy").
				isEqualTo("release-docs");
			requireThat(Files.notExists(home.resolve("agents")), "catAgents").isTrue();
			requireThat(Files.notExists(home.resolve("rules")), "rules").isTrue();
		}
	}

	/**
	 * Verifies that a trial with two plugins installs both, in their listed order, each from its own marketplace.
	 *
	 * @throws IOException if the fixture cannot be written
	 */
	@Test
	public void installsTwoPlugins() throws IOException
	{
		// Requirement: R-W12
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-codex-plugins-"));
			Path home = root.resolve("isolated");
			List<String> steps = new ArrayList<>();
			List<List<String>> commands = new ArrayList<>();

			CodexRunner.installPlugins("codex", artifact(root), false, List.of(plugin(root, "release-docs"),
				plugin(root, "tools")), root.resolve("host"), home, Map.of(), Yielding.executableFiles(),
				Yielding.fileReplacer(), (command, step) ->
				{
					steps.add(step);
					commands.add(List.copyOf(command));
				}, new PrintWriter(Writer.nullWriter()));

			requireThat(steps, "steps").isEqualTo(List.of("trial-plugin-release-docs-marketplace-add",
				"trial-plugin-release-docs-add", "trial-plugin-tools-marketplace-add", "trial-plugin-tools-add"));
			requireThat(commands, "commands").isEqualTo(List.of(
				List.of("codex", "plugin", "marketplace", "add", home.resolve("plugins/release-docs-marketplace").toString()),
				List.of("codex", "plugin", "add", "release-docs@release-docs"),
				List.of("codex", "plugin", "marketplace", "add", home.resolve("plugins/tools-marketplace").toString()),
				List.of("codex", "plugin", "add", "tools@tools")));
			requireThat(Files.readString(home.resolve("plugins/tools-marketplace/plugins/tools/README.md")), "copy").
				isEqualTo("tools");
		}
	}

	/**
	 * Verifies that CAT is installed only when the trial lists it: a trial that lists no plugin installs nothing, and
	 * one that lists CAT installs CAT and its agents from the artifact.
	 *
	 * @throws IOException if the fixture cannot be written
	 */
	@Test
	public void installsCatOnlyWhenListed() throws IOException
	{
		// Requirement: R-W12
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-codex-plugins-"));
			Path artifact = artifact(root);
			List<String> steps = new ArrayList<>();

			Path withoutCat = root.resolve("without");
			CodexRunner.installPlugins("codex", artifact, false, List.of(), root.resolve("host"), withoutCat, Map.of(),
				Yielding.executableFiles(), Yielding.fileReplacer(), (_, step) -> steps.add(step),
				new PrintWriter(Writer.nullWriter()));
			requireThat(steps, "withoutCatSteps").isEmpty();
			requireThat(Files.notExists(withoutCat), "withoutCatHome").isTrue();

			Path withCat = root.resolve("with");
			SetupCommands codex = codexAdds(withCat, "1.0+b0123456789ab");
			CodexRunner.installPlugins("codex", artifact, true, List.of(), root.resolve("host"), withCat,
				installationEnvironment(root),
				Yielding.executableFiles(), Yielding.fileReplacer(), (command, step) ->
				{
					steps.add(step);
					codex.execute(command, step);
				}, new PrintWriter(Writer.nullWriter()));
			requireThat(steps, "withCatSteps").isEqualTo(List.of("marketplace-add", "plugin-add"));
			requireThat(withCat.resolve("agents/cat-worker.toml"), "agent").isRegularFile();
			CodexInstallation isolated = new CodexInstallation(withCat.toAbsolutePath());
			requireThat(isolated.runnerMarker(), "runnerMarker").isRegularFile();
			requireThat(Files.exists(isolated.policy()), "policy").isFalse();
			requireThat(Files.exists(new CodexInstallation(withoutCat.toAbsolutePath()).runnerMarker()),
				"markerWithoutCat").isFalse();
		}
	}

	/**
	 * Verifies that CAT's marketplace is written where Codex's layout puts it for the Codex home that {@code CODEX_HOME}
	 * names: the plugin in the marketplace's plugin folder and the manifest that Codex reads to find it.
	 *
	 * @throws IOException if the fixture cannot be written
	 */
	@Test
	public void writesMarketplaceUnderCodexHome() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-codex-home-"));
			Path home = root.resolve("custom-codex-home");
			CodexInstallation installation = CodexInstallation.fromEnvironment(Map.of("CODEX_HOME", home.toString()),
				root.resolve("user"));

			CodexRunner.installPlugins("codex", artifact(root), true, List.of(), root.resolve("host"), home,
				installationEnvironment(root),
				Yielding.executableFiles(), Yielding.fileReplacer(), codexAdds(home, "1.0+b0123456789ab"),
				new PrintWriter(Writer.nullWriter()));

			requireThat(installation.marketplacePlugin().resolve("README.md"), "plugin").isRegularFile();
			requireThat(installation.marketplaceManifest(), "manifest").isRegularFile();
			requireThat(installation.marketplaceRoot().startsWith(home), "underCodexHome").isTrue();
			String source = JsonMapper.builder().build().readTree(Files.readString(installation.marketplaceManifest())).
				path("plugins").path(0).path("source").path("path").asString();
			requireThat(installation.marketplaceRoot().resolve(source).normalize(), "manifestSource").
				isEqualTo(installation.marketplacePlugin());
		}
	}

	/**
	 * Verifies that the isolated installation can still start its original Java after the owner removes its runtime.
	 *
	 * @throws IOException if the fixture cannot be written or the isolated plugin's runtime cannot be used
	 */
	@Test
	public void retainsJavaAfterOwnerRuntimeIsRemoved() throws IOException
	{
		// Requirement: R-I12
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-codex-retained-runtime-"));
			Platform platform = Platform.current();
			Path ownerHome = root.resolve("owner");
			Path artifact = artifact(ownerHome);
			Path ownerRuntime = FakeRelease.runtime(artifact.resolve(PluginDirectory.RUNTIME), platform);
			Files.createFile(artifact.resolve(RuntimeBinding.BUNDLED_PATH));
			RuntimeBinding.write(artifact, ownerRuntime);
			String originalIdentity = InstalledRuntime.identity(ownerRuntime);
			Path home = root.resolve("isolated");
			CodexRunner.installPlugins("codex", artifact, true, List.of(), ownerHome, home, installationEnvironment(root),
				Yielding.executableFiles(), Yielding.fileReplacer(), codexAdds(home, "1.0+b0123456789ab"),
				new PrintWriter(Writer.nullWriter()));

			Files.move(ownerRuntime, root.resolve("removed-runtime"));

			Path installed = CodexRunner.installedCat(home);
			requireThat(Files.readString(installed.resolve(RuntimeBinding.PATH)), "retainedBinding").
				isEqualTo(ownerRuntime + "\n");
			Path runtime = RuntimeBinding.readUsable(installed, platform);
			requireThat(runtime, "runtime").isEqualTo(installed.resolve(PluginDirectory.RUNTIME));
			requireThat(InstalledRuntime.identity(runtime), "runtimeIdentity").isEqualTo(originalIdentity);
		}
	}

	/**
	 * Verifies path-only plugin installation cannot inherit approvals by manifest name.
	 *
	 * @throws IOException if the fixture cannot be written
	 */
	@Test
	public void withholdsUnboundPluginApprovals() throws IOException
	{
		// Requirement: R-W12
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-codex-plugins-"));
			Path host = Files.createDirectories(root.resolve("host"));
			Files.writeString(host.resolve("config.toml"), """
				[hooks.state."release-docs@acme:hooks/hooks.json:session_start:0:0"]
				trusted_hash = "sha256:%1$s"

				[hooks.state."tools@acme:hooks/hooks.json:session_start:0:0"]
				trusted_hash = "sha256:%2$s"

				[hooks.state."other@acme:hooks/hooks.json:session_start:0:0"]
				trusted_hash = "sha256:%3$s"

				[hooks.state."cat@cat:hooks/hooks.json:session_start:0:0"]
				trusted_hash = "sha256:%4$s"
				""".formatted("a".repeat(64), "b".repeat(64), "c".repeat(64), "d".repeat(64)));
			Path home = root.resolve("isolated");

			CodexRunner.installPlugins("codex", artifact(root), true, List.of(plugin(root, "release-docs"),
				plugin(root, "tools")), host, home, installationEnvironment(root), Yielding.executableFiles(),
				Yielding.fileReplacer(),
				codexAdds(home, "1.0+b0123456789ab"), new PrintWriter(Writer.nullWriter()));

			String configuration = Files.readString(home.resolve("config.toml"));
			requireThat(configuration, "configuration").
				doesNotContain("release-docs@release-docs").doesNotContain("tools@tools").
				contains(approval("cat@cat", "d")).
				doesNotContain("other@").doesNotContain("c".repeat(64));
		}
	}

	/**
	 * Verifies that installing CAT writes into the isolated home the entries that CAT's installer writes for the
	 * installed version: the execution-policy rules for its installer and request server, and the hash of each of its
	 * hooks, which replaces a copied approval of another hash. The runner's own configuration stays.
	 *
	 * @throws IOException if the fixture cannot be written
	 */
	@Test
	public void installsCatRulesAndHookHashes() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-codex-rules-"));
			Path host = Files.createDirectories(root.resolve("host"));
			Files.writeString(host.resolve("config.toml"), """
				[hooks.state."cat@cat:hooks/hooks.json:session_start:0:0"]
				trusted_hash = "sha256:%s"
				""".formatted("d".repeat(64)));
			Path home = Files.createDirectories(root.resolve("isolated"));
			Path artifact = artifact(root);
			Files.createDirectories(artifact.resolve("hooks"));
			Files.writeString(artifact.resolve("hooks/hooks.json"), """
				{"hooks": {"SessionStart": [{"hooks": [{"type": "command", "command": "run-session-start"}]}]}}
				""");
			CodexConnectionConfiguration.copy(host.resolve("config.toml"), home.resolve("config.toml"),
				root.resolve("project"), HarnessDependencyCaches.NONE, home.resolve("tmp"), 0, Platform.current());

			Map<String, String> environment = installationEnvironment(root);
			CodexRunner.installPlugins("codex", artifact, true, List.of(), host, home, environment,
				Yielding.executableFiles(), Yielding.fileReplacer(), codexAdds(home, "1.0+b0123456789ab"),
				new PrintWriter(Writer.nullWriter()));

			Path installer = home.resolve("plugins/cache/cat/cat/1.0+b0123456789ab").
				resolve(PluginDirectory.INSTALLER);
			Map<String, List<String>> entries = new CodexIntegration().permissions(environment, installer);
			String rules = Files.readString(home.resolve("rules/cat-installer.rules"));
			requireThat(rules, "rules").isEqualTo(entries.get("rules/cat-installer.rules#").get(0));
			if (!Platform.current().isWindows())
			{
				requireThat(rules, "rules").contains("prefix_rule(pattern=[" +
					JSON.writeValueAsString(installer.resolveSibling("request-server").toString()) +
					"], decision=\"allow\")");
			}
			String hash = null;
			for (Map.Entry<String, List<String>> entry : entries.entrySet())
			{
				if (entry.getKey().startsWith("config.toml#hooks.state."))
					hash = entry.getValue().get(0);
			}
			requireThat(hash, "hash").isNotNull();
			JsonNode configuration = TomlMapper.builder().build().readTree(Files.readString(home.resolve("config.toml")));
			requireThat(configuration.path("hooks").path("state").path("cat@cat:hooks/hooks.json:session_start:0:0").
				path("trusted_hash").asString(), "trustedHash").isEqualTo(hash);
			requireThat(configuration.path("default_permissions").asString(), "defaultPermissions").isNotEmpty();
		}
	}

	/**
	 * Verifies that installing CAT fails, and writes no rules, unless Codex's cache holds exactly one copy of it.
	 *
	 * @throws IOException if the fixture cannot be written
	 */
	@Test
	public void requiresOneCachedCatCopy() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-codex-rules-"));
			for (String[] versions : new String[][]
				{
					{},
					{"1.0+b0123456789ab", "1.1+b0123456789ab"}
				})
			{
				Path home = root.resolve("isolated" + versions.length);
				IOException e = expectThrows(IOException.class, () -> CodexRunner.installPlugins("codex", artifact(root),
					true, List.of(), root.resolve("host"), home, Map.of(), Yielding.executableFiles(),
					Yielding.fileReplacer(), codexAdds(home, versions), new PrintWriter(Writer.nullWriter())));

				requireThat(e.getMessage(), "message").contains("Codex did not install exactly one copy of cat@cat");
				requireThat(Files.notExists(home.resolve("rules")), "rules").isTrue();
			}
		}
	}

	/**
	 * Verifies that installing plugins writes the launcher argument file into the copy of each plugin that Codex's cache
	 * holds, and that each file names its own copy's {@code bin/} folder.
	 *
	 * @throws IOException if the fixture cannot be written
	 */
	@Test
	public void writesArgumentFileIntoEachCopy() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-codex-arguments-"));
			Path home = root.resolve("isolated");
			SetupCommands cat = codexAdds(home, "1.0+b0123456789ab");

			CodexRunner.installPlugins("codex", templated(artifact(root)), true,
				List.of(templated(plugin(root, "release-docs"))), root.resolve("host"), home, installationEnvironment(root),
				Yielding.executableFiles(), Yielding.fileReplacer(), (command, step) ->
				{
					cat.execute(command, step);
					if (step.equals("trial-plugin-release-docs-add"))
					{
						LocalMarketplace.copy(home.resolve("plugins/release-docs-marketplace/plugins/release-docs"),
							home.resolve("plugins/cache/release-docs/release-docs/1.0"));
						register(home, "release-docs@release-docs");
					}
				}, new PrintWriter(Writer.nullWriter()));

			for (String copy : List.of("cat/cat/1.0+b0123456789ab", "release-docs/release-docs/1.0"))
			{
				Path installed = home.resolve("plugins/cache").resolve(copy);
				String expected = LauncherArgumentFile.content(ARGUMENT_TEMPLATE,
					installed.resolve(PluginDirectory.BIN).toRealPath(), false, Platform.current()).orElseThrow();
				requireThat(Files.readString(installed.resolve(LauncherArgumentFile.PATH)), "argumentFile").
					isEqualTo(expected);
			}
		}
	}

	/**
	 * Verifies that a copy whose launcher argument file cannot be written does not stop the installation, which reports
	 * the file.
	 *
	 * @throws IOException if the fixture cannot be written
	 */
	@Test
	public void reportsCopyWithoutArgumentFile() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-codex-arguments-"));
			Path home = root.resolve("isolated");
			SetupCommands cat = codexAdds(home, "1.0+b0123456789ab");
			Path argumentFile = home.resolve("plugins/cache/cat/cat/1.0+b0123456789ab").
				resolve(LauncherArgumentFile.PATH);
			StringWriter notices = new StringWriter();

			CodexRunner.installPlugins("codex", templated(artifact(root)), true, List.of(), root.resolve("host"), home,
				installationEnvironment(root), Yielding.executableFiles(), Yielding.fileReplacer(), (command, step) ->
				{
					cat.execute(command, step);
					// A folder holds the file's place, so the file cannot be written
					if (step.equals("plugin-add"))
						Files.createDirectory(argumentFile);
				}, new PrintWriter(notices, true));

			requireThat(notices.toString(), "notices").contains(argumentFile.toString());
			requireThat(new CodexInstallation(home.toAbsolutePath()).runnerMarker(), "runnerMarker").isRegularFile();
		}
	}

	/**
	 * Verifies that install records that cannot be read, or that record no copy of an installed plugin, do not stop the
	 * installation, which reports the plugin whose launcher argument file it did not write.
	 *
	 * @throws IOException if the fixture cannot be written
	 */
	@Test
	public void reportsPluginWithoutFoundCopy() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-codex-arguments-"));
			for (String records : List.of("", "[plugins"))
			{
				Path home = Files.createDirectories(root.resolve("isolated" + records.length()));
				Files.writeString(home.resolve("config.toml"), records);
				StringWriter notices = new StringWriter();

				CodexRunner.installPlugins("codex", artifact(root), false, List.of(plugin(root, "release-docs")),
					root.resolve("host"), home, Map.of(), Yielding.executableFiles(), Yielding.fileReplacer(), (_, _) ->
					{
					}, new PrintWriter(notices, true));

				requireThat(notices.toString(), "notices").contains("release-docs@release-docs");
			}
		}
	}

	/**
	 * Adds a release's template of the launcher argument file to a plugin directory.
	 *
	 * @param plugin the plugin directory
	 * @return {@code plugin}
	 * @throws IOException if the template cannot be written
	 */
	private static Path templated(Path plugin) throws IOException
	{
		Files.createDirectories(plugin.resolve(PluginDirectory.BIN));
		Files.writeString(plugin.resolve(LauncherArgumentFile.TEMPLATE), ARGUMENT_TEMPLATE);
		return plugin;
	}

	/**
	 * Returns test-owned installer bindings, including the Windows system and executable paths.
	 *
	 * @param root the fixture root containing the bound paths
	 * @return the installer environment
	 */
	private static Map<String, String> installationEnvironment(Path root)
	{
		return Map.of("SystemRoot", root.resolve("bound-system").toString(),
			"PATH", root.resolve("bound-tools").toString(), "PATHEXT", ".EXE;.CMD");
	}

	/**
	 * Returns the setup commands of a Codex that installs CAT: {@code plugin add} copies CAT from its marketplace into
	 * the cache folder of each version, and records CAT as installed in {@code config.toml}.
	 *
	 * @param home the isolated Codex home
	 * @param versions the names of the version folders that Codex's cache ends up holding
	 * @return the setup commands, which change nothing for any other step
	 */
	private static SetupCommands codexAdds(Path home, String... versions)
	{
		return (_, step) ->
		{
			if (!step.equals("plugin-add"))
				return;
			for (String version : versions)
				LocalMarketplace.copy(home.resolve("plugins/cat-marketplace/plugins/cat"),
					home.resolve("plugins/cache/cat/cat").resolve(version));
			register(home, "cat@cat");
		};
	}

	/**
	 * Records a plugin as installed in a Codex home's {@code config.toml}, as Codex's {@code plugin add} does.
	 *
	 * @param home the Codex home
	 * @param plugin the plugin and marketplace, {@code <plugin>@<marketplace>}
	 * @throws IOException if the configuration cannot be written
	 */
	private static void register(Path home, String plugin) throws IOException
	{
		Files.writeString(home.resolve("config.toml"), System.lineSeparator() + "[plugins.\"" + plugin + "\"]" +
			System.lineSeparator() + "enabled = true" + System.lineSeparator(), StandardOpenOption.CREATE,
			StandardOpenOption.APPEND);
	}

	/**
	 * Returns an approval of a plugin's session-start hook as the isolated configuration holds it.
	 *
	 * @param plugin the plugin and marketplace, {@code <plugin>@<marketplace>}
	 * @param digit the hexadecimal digit that the approved hash repeats
	 * @return the approval's table
	 */
	private static String approval(String plugin, String digit)
	{
		return "[hooks.state.\"" + plugin + ":hooks/hooks.json:session_start:0:0\"]" + System.lineSeparator() +
			"trusted_hash = \"sha256:" + digit.repeat(64) + "\"";
	}

	/**
	 * Creates a CAT artifact that holds the Codex manifest and one custom agent.
	 *
	 * @param root the directory to create the artifact in
	 * @return the artifact directory
	 * @throws IOException if the artifact cannot be written
	 */
	private static Path artifact(Path root) throws IOException
	{
		Path artifact = plugin(root, "cat");
		Files.createDirectories(artifact.resolve("agents"));
		Files.writeString(artifact.resolve("agents/worker.toml"), "name = \"worker\"\n");
		return artifact;
	}

	/**
	 * Creates a Codex plugin directory, named after the plugin, that holds a manifest and a readme.
	 *
	 * @param root the directory to create the plugin in
	 * @param name the manifest's plugin name, which the readme also holds
	 * @return the plugin directory
	 * @throws IOException if the plugin cannot be written
	 */
	private static Path plugin(Path root, String name) throws IOException
	{
		Path plugin = root.resolve("sources").resolve(name);
		Files.createDirectories(plugin.resolve(".codex-plugin"));
		Files.writeString(plugin.resolve(".codex-plugin/plugin.json"), "{\"name\": \"" + name + "\"}\n");
		Files.writeString(plugin.resolve("README.md"), name);
		return plugin;
	}

	/**
	 * Verifies the app-server runs CAT's hooks when CAT is installed, and loads no plugin when it is not.
	 */
	@Test
	public void startsAppServerForInstallation()
	{
		requireThat(CodexRunner.appServerCommand("codex", true), "withCat").isEqualTo(
			List.of("codex", "app-server", "--stdio", "--enable", "hooks"));
		requireThat(CodexRunner.appServerCommand("codex", false), "withoutCat").isEqualTo(
			List.of("codex", "app-server", "--stdio", "--disable", "plugins"));
	}

	/**
	 * Verifies that on Linux a trial's app-server starts with the {@code TMPDIR} that the trial's configuration sets
	 * for its shell commands, rather than the caller's, so that the filesystem helpers that the app-server starts and
	 * the shell commands' sandboxes share Codex's record of the directories that they mount over.
	 *
	 * @throws IOException if the fixture cannot be written
	 */
	@Test
	public void appServerSharesShellTemporaryDirectory() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-codex-tmpdir-"));
			Path sessionFolder = Files.createDirectories(root.resolve("session"));
			Path home = Files.createDirectories(sessionFolder.resolve("home"));
			Path temporaryDirectory = Files.createDirectories(home.resolve("tmp"));
			Path configuration = home.resolve(".codex/config.toml");
			CodexConnectionConfiguration.copy(root.resolve("host.toml"), configuration, sessionFolder.resolve("project"),
				HarnessDependencyCaches.NONE, temporaryDirectory, 0, Platform.LINUX_X64);
			String shellTemporaryDirectory = TomlMapper.builder().build().readTree(Files.readString(configuration)).
				path("shell_environment_policy").path("set").path("TMPDIR").asString();

			Map<String, String> appServer = CodexRunner.processEnvironment(Map.of("PATH", "/usr/bin",
				"TMPDIR", root.resolve("host-tmp").toString()), HarnessDependencyCaches.NONE, home, sessionFolder,
				temporaryDirectory, Platform.LINUX_X64, apiKeyLogin(root, "source"));

			requireThat(shellTemporaryDirectory, "shellTemporaryDirectory").isEqualTo(temporaryDirectory.toString());
			requireThat(appServer.get("TMPDIR"), "appServerTemporaryDirectory").isEqualTo(shellTemporaryDirectory);
		}
	}

	/**
	 * Verifies that a Codex child needs the host of its source configuration's base URL, the shared caches, and the
	 * source files that the runner reads for its credential, whatever the caller's own Codex folder names.
	 *
	 * @throws IOException if the fixture or the report cannot be built
	 */
	@Test
	public void childNeedsSourceHostCachesAndFiles() throws IOException
	{
		// Requirement: R-I15
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path home = cleanup.add(Files.createTempDirectory("cat-codex-child-needs-")).toRealPath();
			Path codexHome = Files.createDirectory(home.resolve(".codex"));
			Files.writeString(codexHome.resolve("config.toml"), "openai_base_url = \"https://runner.example/v1\"\n");
			Path source = CodexSourceHomes.create(home, "source");
			Path configuration = CodexSourceHomes.configuration(source.resolve(".codex"),
				"openai_base_url = \"https://Gateway.Example/v1\"\n");
			Path login = CodexSourceHomes.apiKeyLogin(source.resolve(".codex"));
			Map<String, String> environment = Map.of("PATH", "", Platform.current().homeVariable(), home.toString(),
				"CODEX_HOME", codexHome.toString());
			CodexAuthentication authentication = CodexAuthentication.read(new AuthenticationOptions(
				Optional.of(source), false), environment, Platform.current());

			ChildNeedsReport needs = CodexRunner.childNeeds(environment, authentication);

			requireThat(needs.hosts(), "hosts").isEqualTo(Set.of("gateway.example"));
			requireThat(needs.writes(), "writes").isEqualTo(List.of(home.resolve(".npm"), home.resolve(".m2")));
			requireThat(needs.logins(), "logins").isEqualTo(List.of(configuration, login));
		}
	}

	/**
	 * Verifies that a Codex child of a launch that names a source home needs that home's {@code config.toml} and
	 * {@code auth.json}, whether or not they exist, and its keyring file when the keyring keeps the login, so that the
	 * request server refuses a requester that may change them; and that a child of the runner's own home, or of a
	 * harness home, names none.
	 *
	 * @throws IOException if the fixture or the report cannot be built
	 */
	@Test
	public void childNeedsSourceHomeFiles() throws IOException
	{
		// Requirement: R-I15
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-codex-source-files-")).toRealPath();
			Map<String, String> environment = new HashMap<>(CodexSourceHomes.runnerEnvironment(root));
			environment.put("OPENAI_API_KEY", CodexSourceHomes.SECRET);

			Path empty = CodexSourceHomes.create(root, "empty");
			ChildNeedsReport keyNeeds = CodexRunner.childNeeds(environment, CodexAuthentication.read(
				new AuthenticationOptions(Optional.of(empty), false), environment, Platform.current()));
			requireThat(keyNeeds.sourceHomeFiles(), "keyFiles").
				isEqualTo(List.of(empty.resolve(".codex/config.toml"), empty.resolve(".codex/auth.json")));

			Path keyring = CodexSourceHomes.create(root, "keyring");
			CodexSourceHomes.configuration(keyring.resolve(".codex"), "cli_auth_credentials_store = \"keyring\"\n");
			ChildNeedsReport keyringNeeds = CodexRunner.childNeeds(environment, CodexAuthentication.read(
				new AuthenticationOptions(Optional.of(keyring), false), environment, Platform.current()));
			requireThat(keyringNeeds.sourceHomeFiles(), "keyringFiles").
				contains(keyring.resolve(".codex/config.toml")).contains(keyring.resolve(".codex/auth.json")).
				contains(keyring.resolve(".codex/secrets/codex_auth.age"));

			ChildNeedsReport ownNeeds = CodexRunner.childNeeds(environment, CodexAuthentication.read(
				new AuthenticationOptions(Optional.empty(), false), environment, Platform.current()));
			requireThat(ownNeeds.sourceHomeFiles(), "ownFiles").isEmpty();
			ChildNeedsReport harnessNeeds = CodexRunner.childNeeds(environment,
				CodexAuthentication.ofHarnessHome(keyring.resolve(".codex"), Map.of()));
			requireThat(harnessNeeds.sourceHomeFiles(), "harnessFiles").isEmpty();
		}
	}

	/**
	 * Verifies that a requesting session whose commands may write another folder of a named source home gets a Codex
	 * child of that home, because each file that the child's runner reads from the home is checked, not the home as a
	 * whole; and that a session whose commands may write the home's {@code .codex} folder is refused with the
	 * {@code config.toml} file's name.
	 *
	 * @throws IOException   if the fixture or the report cannot be built
	 * @throws PolicyRefusal if the first session is refused, which fails the test
	 */
	@Test
	public void acceptsRequesterWritingBesideHomeFiles() throws IOException, PolicyRefusal
	{
		// Requirement: R-I15
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-codex-source-sibling-")).toRealPath();
			Map<String, String> environment = new HashMap<>(CodexSourceHomes.runnerEnvironment(root));
			environment.put("OPENAI_API_KEY", CodexSourceHomes.SECRET);
			Path source = CodexSourceHomes.create(root, "source");
			Path configuration = CodexSourceHomes.configuration(source.resolve(".codex"), "");
			Path project = Files.createDirectory(source.resolve("project"));
			ChildNeedsReport report = CodexRunner.childNeeds(environment, CodexAuthentication.read(
				new AuthenticationOptions(Optional.of(source), false), environment, Platform.current()));
			Path sessionFolder = root.resolve("request/session");
			ParentPolicy projectWriter = new ParentPolicy(true, List.of(project), List.of(), List.of(), List.of(),
				HostAccess.ALL, false, List.of());
			ParentPolicy configurationWriter = new ParentPolicy(true, List.of(source.resolve(".codex")), List.of(),
				List.of(), List.of(), HostAccess.ALL, false, List.of());

			RunnerChildNeeds.needs("codex", report, sessionFolder, List.of(), projectWriter, List.of(projectWriter));

			PolicyRefusal refusal = expectThrows(PolicyRefusal.class, () -> RunnerChildNeeds.needs("codex", report,
				sessionFolder, List.of(), configurationWriter, List.of(configurationWriter)));
			requireThat(refusal.reason(), "reason").contains(configuration.toString());
		}
	}

	/**
	 * Verifies that the app-server's environment marks the session as a nested session, so that the session's commands
	 * send their sessions to the nested session's runner.
	 *
	 * @throws IOException if the fixture cannot be written
	 */
	@Test
	public void marksNestedSession() throws IOException
	{
		// Requirement: R-I13
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-codex-marker-")).toRealPath();
			Path home = root.resolve("session/home");
			Map<String, String> appServer = CodexRunner.processEnvironment(Map.of("PATH", "/usr/bin",
				HarnessEnvironment.NESTED_SESSION_VARIABLE, ""), HarnessDependencyCaches.NONE, home, home.getParent(),
				home.resolve("tmp"), Platform.LINUX_X64, apiKeyLogin(root, "source"));

			requireThat(appServer.get(HarnessEnvironment.NESTED_SESSION_VARIABLE), "marker").isEqualTo("1");
		}
	}

	/**
	 * Verifies that the app-server receives neither of the runner's {@code CODEX_API_KEY} and {@code OPENAI_API_KEY},
	 * nor any fixture secret as a variable's value, and that it states no class of the source's login and names the
	 * session home's {@code .codex} folder as its {@code CODEX_HOME}.
	 *
	 * @throws IOException if the fixture cannot be written
	 */
	@Test
	public void appServerGetsNoRunnerKeys() throws IOException
	{
		// Requirement: R-I118
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-codex-keys-")).toRealPath();
			Path home = root.resolve("session/home");

			Map<String, String> appServer = CodexRunner.processEnvironment(Map.of("PATH", "/usr/bin", "CODEX_API_KEY",
				CodexSourceHomes.SECRET, "OPENAI_API_KEY", CodexSourceHomes.SECRET), HarnessDependencyCaches.NONE, home,
				home.getParent(), home.resolve("tmp"), Platform.LINUX_X64, apiKeyLogin(root, "source"));

			requireThat(appServer.keySet(), "variables").doesNotContain("CODEX_API_KEY").doesNotContain("OPENAI_API_KEY");
			requireThat(appServer.values(), "values").doesNotContain(CodexSourceHomes.SECRET);
			requireThat(appServer.keySet().stream().filter(name -> name.endsWith("_LOGIN")).toList(), "loginVariables").
				isEmpty();
			requireThat(appServer.get("CODEX_HOME"), "codexHome").isEqualTo(home.resolve(".codex").toString());
		}
	}

	/**
	 * Verifies that the session's commands get the session home's {@code .codex} folder as their {@code CODEX_HOME},
	 * and the session home as their home folder, and that they receive neither {@code CODEX_API_KEY} nor
	 * {@code OPENAI_API_KEY}.
	 *
	 * @throws IOException if the fixture cannot be written
	 */
	@Test
	public void commandsUseCodexFolder() throws IOException
	{
		// Requirement: R-I15
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-codex-folder-")).toRealPath();
			Path home = Files.createDirectories(root.resolve("session/home"));
			Path temporaryDirectory = Files.createDirectories(home.resolve("tmp"));
			Path configuration = home.resolve(".codex/config.toml");

			CodexConnectionConfiguration.copy(root.resolve("host.toml"), configuration, home,
				apiKeyLogin(root, "source").settings(home.resolve(".codex")), root.resolve("session/project"),
				HarnessDependencyCaches.NONE, temporaryDirectory, 0, null, Platform.LINUX_X64,
				CodexParentMultiAgentState.NONE, ChildPolicy.intersect(ParentPolicy.UNSANDBOXED,
					new ChildNeeds(root, List.of(), List.of(), Set.of())), ExtraPermissions.NONE, null);

			JsonNode policy = TomlMapper.builder().build().readTree(Files.readString(configuration)).
				path("shell_environment_policy");
			requireThat(policy.path("set").path("CODEX_HOME").asString(), "codexHome").
				isEqualTo(home.resolve(".codex").toString());
			requireThat(policy.path("set").path("HOME").asString(), "home").isEqualTo(home.toString());
			List<String> excluded = new ArrayList<>();
			for (JsonNode variable : policy.path("exclude"))
				excluded.add(variable.asString());
			requireThat(excluded, "excluded").contains("CODEX_API_KEY").contains("OPENAI_API_KEY");
		}
	}

	/**
	 * Verifies that once a session's app-server ends, its key file is gone and the login service no longer serves its
	 * credential, while the app-server ran it did; and that a resume, which opens the login again, writes a key file
	 * whose new credential is served. The stand-in for the app-server is {@code cat}, which exits when its input
	 * closes.
	 *
	 * @throws IOException if the fixture or the process fails
	 */
	@Test(timeOut = 30_000)
	// The test closes the session itself, because the close is the step whose effect it checks
	@SuppressWarnings("PMD.CloseResource")
	public void endsLoginWhenAppServerEnds() throws IOException
	{
		// Requirement: R-I15, R-I19
		try (HarnessRunnerScope scope = new TestHarnessRunnerScope();
			TemporaryDirectories cleanup = new TemporaryDirectories();
			CodexLoginService service = CodexLoginServices.start(cleanup, new CodexLoginServices.Keyring(null)))
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-codex-login-end-")).toRealPath();
			Path codexFolder = Files.createDirectories(root.resolve("session/home/.codex"));
			Path source = CodexSourceHomes.create(root, "source");
			CodexSourceHomes.ownerOnly(Files.writeString(source.resolve(".codex/auth.json"),
				CodexLoginServices.signIn()));
			Map<String, String> environment = CodexLoginServices.runnerEnvironment(service, Map.of());
			CodexAuthentication authentication = CodexAuthentication.read(named(source), environment,
				Platform.current());
			CodexSessionLogin login = authentication.open(environment);
			login.writeKeyFile(codexFolder);
			Path keyFile = CodexAuthentication.keyFile(codexFolder);
			Path saved = Files.writeString(root.resolve("saved-key-file"), Files.readString(keyFile));
			Process appServer = new ProcessBuilder("cat").start();
			HarnessProcess session = CodexRunner.endingLogin(new CodexProcess(appServer, scope, false, null),
				codexFolder, login);
			requireThat(token(saved), "whileRunning").isEqualTo(CodexLoginServices.ACCESS_TOKEN);

			session.close();

			requireThat(appServer.isAlive(), "appServerAlive").isFalse();
			requireThat(Files.exists(keyFile, LinkOption.NOFOLLOW_LINKS), "keyFileExists").isFalse();
			requireThat(token(saved), "afterEnd").isNull();

			try (CodexSessionLogin resumed = authentication.open(environment))
			{
				resumed.writeKeyFile(codexFolder);
				requireThat(token(keyFile), "resumed").isEqualTo(CodexLoginServices.ACCESS_TOKEN);
				requireThat(Files.readString(keyFile), "newCredential").isNotEqualTo(Files.readString(saved));
			}
		}
	}

	/**
	 * Returns the token that a session's token command prints for a key file.
	 *
	 * @param keyFile the key file
	 * @return the token, or {@code null} if the command fails
	 */
	private static String token(Path keyFile)
	{
		ByteArrayOutputStream output = new ByteArrayOutputStream();
		ByteArrayOutputStream errors = new ByteArrayOutputStream();
		int status = CodexTokenCommand.run(new String[]{keyFile.toString()}, output,
			new PrintStream(errors, true, UTF_8));
		if (status != 0)
		{
			requireThat(errors.toString(UTF_8), "errors").doesNotContain(CodexLoginServices.ACCESS_TOKEN);
			return null;
		}
		return output.toString(UTF_8);
	}

	/**
	 * Verifies that a session's Codex folder receives the rules that refuse {@code codex login} and
	 * {@code codex logout} to its commands, and that writing them again leaves the same rules.
	 *
	 * @throws IOException if the fixture cannot be written
	 */
	@Test
	public void refusesNestedLoginCommands() throws IOException
	{
		// Requirement: R-I15, R-I19
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-codex-login-rules-")).toRealPath();
			Path codexFolder = Files.createDirectories(root.resolve("session/home/.codex"));

			CodexRunner.writeLoginRules(codexFolder);
			CodexRunner.writeLoginRules(codexFolder);

			List<String> rules = new ArrayList<>();
			try (Stream<Path> files = Files.list(codexFolder.resolve("rules")))
			{
				for (Path file : files.toList())
					rules.addAll(Files.readAllLines(file));
			}
			requireThat(rules, "rules").isEqualTo(List.of(
				"prefix_rule(pattern=[\"codex\", \"login\"], decision=\"forbidden\")",
				"prefix_rule(pattern=[\"codex\", \"logout\"], decision=\"forbidden\")"));
		}
	}

	/**
	 * Verifies that a resume of a session whose Codex files are in the earlier layout, directly in its home, moves them
	 * into its {@code .codex} folder first, so that its thread's rollout, its configuration and the paths that the
	 * configuration names are found there, while the home's temporary directory stays; and that a session already in
	 * the new layout is left as it is.
	 *
	 * @throws IOException if the fixture cannot be written
	 */
	@Test
	public void movesEarlierLayoutIntoCodexFolder() throws IOException
	{
		// Requirement: R-I15
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-codex-layout-")).toRealPath();
			Path home = Files.createDirectories(root.resolve("session/home"));
			Files.createDirectories(home.resolve("tmp"));
			Path marketplace = Files.createDirectories(home.resolve("marketplaces/cat"));
			Files.writeString(home.resolve("config.toml"), """
				model = "gpt-6-luna"
				[marketplaces.cat]
				source = "%s"
				""".formatted(TomlStrings.escape(marketplace.toString())));
			String thread = "019a0000-0000-7000-8000-000000000001";
			Path rollouts = Files.createDirectories(home.resolve("sessions/2026/11/25"));
			Files.writeString(rollouts.resolve("rollout-2026-11-25T00-00-00-" + thread + ".jsonl"), "{}\n");

			CodexRunner.moveEarlierLayout(home);

			Path codexFolder = home.resolve(".codex");
			requireThat(RolloutInterruptSignal.locate(codexFolder, thread).isPresent(), "rolloutFound").isTrue();
			JsonNode configuration = TomlMapper.builder().build().readTree(Files.readString(
				codexFolder.resolve("config.toml")));
			requireThat(configuration.path("model").asString(), "model").isEqualTo("gpt-6-luna");
			requireThat(configuration.path("marketplaces").path("cat").path("source").asString(), "marketplace").
				isEqualTo(codexFolder.resolve("marketplaces/cat").toString());
			requireThat(Files.isDirectory(codexFolder.resolve("marketplaces/cat")), "marketplaceMoved").isTrue();
			requireThat(Files.exists(home.resolve("config.toml")), "earlierConfiguration").isFalse();
			requireThat(Files.isDirectory(home.resolve("tmp")), "temporaryDirectoryKept").isTrue();

			Files.writeString(home.resolve("config.toml"), "model = \"later\"\n");
			CodexRunner.moveEarlierLayout(home);
			requireThat(Files.exists(home.resolve("config.toml")), "newLayoutKept").isTrue();
		}
	}

	/**
	 * Verifies that the evidence of a source home names the home and the settings and files that the session takes,
	 * with no class of login, that the nested session's {@code session.json} records it, and that neither it, the
	 * session's settings nor the descriptions of the authentication and the session's login hold a fixture secret.
	 *
	 * @throws IOException if the fixture cannot be written
	 */
	@Test
	public void recordsSourceEvidenceWithoutSecrets() throws IOException
	{
		// Requirement: R-I118
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories();
			CodexLoginService service = CodexLoginServices.start(cleanup, new CodexLoginServices.Keyring(null)))
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "cat-codex-evidence-")).
				toRealPath();
			Path source = CodexSourceHomes.create(root, "source");
			CodexSourceHomes.apiKeyLogin(source.resolve(".codex"));
			CodexSourceHomes.secret(source.resolve("key"));
			CodexSourceHomes.configuration(source.resolve(".codex"), """
				model_provider = "gateway"
				openai_base_url = "https://openai-proxy.example/v1"
				forced_login_method = "api"
				[model_providers.gateway]
				base_url = "https://gateway.example/v1"
				[model_providers.gateway.auth]
				command = "sh"
				args = ["-c", "cat ~/key"]
				""");
			CodexAuthentication authentication = CodexAuthentication.read(named(source), Map.of(),
				Platform.current());
			NestedSessionManager manager = new NestedSessionManager(jvm.fileLocks(), root.resolve("results"),
				Clock.systemUTC(), Yielding.fileReplacer());
			NestedSession nestedSession = manager.create("codex");

			manager.initialize(nestedSession, root.resolve("artifact"), root.resolve("project"), "codex_app_server",
				List.of("codex", "app-server"), authentication.evidence());

			requireThat(authentication.evidence().home(), "home").isEqualTo(source);
			requireThat(authentication.evidence().parts(), "parts").isEqualTo(List.of("model_provider",
				"openai_base_url", "forced_login_method", "model_providers.gateway", "model_providers.gateway.auth"));
			String recorded = Files.readString(nestedSession.directory().resolve("control/session.json"));
			requireThat(JSON.readTree(recorded).path("authentication").propertyNames(), "recordedFields").
				containsExactly(List.of("home", "parts"));
			requireThat(recorded, "recorded").contains("model_providers.gateway").
				doesNotContain(CodexSourceHomes.SECRET);
			requireThat(authentication.toString(), "description").doesNotContain(CodexSourceHomes.SECRET);
			Map<String, String> environment = CodexLoginServices.runnerEnvironment(service, Map.of());
			try (CodexSessionLogin login = authentication.open(environment))
			{
				requireThat(login.evidence(), "loginEvidence").isEqualTo(authentication.evidence());
				requireThat(login.settings(root.resolve("session/home/.codex")), "settings").
					doesNotContain(CodexSourceHomes.SECRET).doesNotContain("cat ~/key");
				requireThat(login.toString(), "loginDescription").doesNotContain(CodexSourceHomes.SECRET);
			}
		}
	}

	/**
	 * Verifies that a nested session's transcripts are the rollouts that its Codex writes under its home's
	 * {@code .codex} folder, which the prompt optimizer reads from the nested session's session transcripts.
	 *
	 * @throws IOException if the fixture cannot be written or the rollouts cannot be copied
	 */
	@Test
	public void copiesRolloutsFromCodexFolder() throws IOException
	{
		// Requirement: R-I15
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "cat-codex-rollouts-")).
				toRealPath();
			NestedSessionManager manager = new NestedSessionManager(jvm.fileLocks(), root.resolve("results"),
				Clock.systemUTC(), Yielding.fileReplacer());
			NestedSession nestedSession = manager.create("codex");
			Path rollouts = Files.createDirectories(nestedSession.directory().resolve("home/.codex/sessions/2026/11/25"));
			Files.writeString(rollouts.resolve("rollout-thread.jsonl"), "{}\n");

			CodexRunner.sessionTranscripts(nestedSession).copy();

			List<String> copied = new ArrayList<>();
			try (Stream<Path> files = Files.walk(nestedSession.sessionTranscripts()))
			{
				files.filter(Files::isRegularFile).forEach(file -> copied.add(file.getFileName().toString()));
			}
			requireThat(copied, "copied").isEqualTo(List.of("rollout-thread.jsonl"));
		}
	}

	/**
	 * Verifies that a file that the source provider's token command names, an {@code auth.json} that an earlier launch
	 * left in the session's Codex folder and the folder of the login service's socket are in the session's denied
	 * reads and its permission profile's denied paths, that the source's file is in the denied reads of every session
	 * that it requests, and that the session's own {@code config.toml} stays readable.
	 *
	 * @throws IOException if the fixture or the configuration cannot be built
	 */
	@Test
	public void deniesSourceSecretsAndLoginService() throws IOException
	{
		// Requirement: R-I15, R-I19
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories();
			CodexLoginService service = CodexLoginServices.start(cleanup, new CodexLoginServices.Keyring(null)))
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "cat-codex-denials-")).
				toRealPath();
			Path source = CodexSourceHomes.create(root, "source");
			Path key = CodexSourceHomes.secret(source.resolve("key"));
			CodexSourceHomes.configuration(source.resolve(".codex"), """
				model_provider = "gateway"
				[model_providers.gateway]
				base_url = "https://gateway.example/v1"
				[model_providers.gateway.auth]
				command = "sh"
				args = ["-c", "cat ~/key"]
				""");
			Map<String, String> environment = new HashMap<>(CodexSourceHomes.runnerEnvironment(root));
			environment.putAll(service.runnerVariables(List.of(ParentPolicy.UNSANDBOXED)));
			Path socketFolder = service.socket().getParent();
			CodexAuthentication authentication = CodexAuthentication.read(named(source), environment,
				Platform.current());
			HarnessRunnerOptions options = authentication.withDeniedReads(CodexRunnerCli.options(new String[]{"serve",
				"--artifact", root.resolve("artifact").toString(), "--results", root.resolve("results").toString(),
				"--model", "gpt-6-luna", "--effort", "low"}, HarnessTemporaryRoot.withoutSession("no session")));
			NestedSessionManager manager = new NestedSessionManager(jvm.fileLocks(), root.resolve("results"),
				Clock.systemUTC(), Yielding.fileReplacer());
			NestedSession nestedSession = manager.create("codex");
			Path codexFolder = Files.createDirectories(nestedSession.directory().resolve("home/.codex"));
			CodexSourceHomes.apiKeyLogin(codexFolder);
			Path configuration = codexFolder.resolve("config.toml");
			CodexConnectionConfiguration.copy(root.resolve("missing.toml"), configuration,
				nestedSession.directory().resolve("project"));

			List<Path> deniedReads = CodexRunner.sessionDeniedReads(manager, nestedSession, List.of(),
				options.deniedReads(), Platform.LINUX_X64, environment);
			CodexConnectionConfiguration.addSessionProfile(configuration, List.of(), deniedReads);

			requireThat(options.deniedReads(), "requestedSessionDenials").contains(key);
			requireThat(deniedReads, "deniedReads").contains(key).contains(codexFolder.resolve("auth.json")).
				contains(socketFolder).doesNotContain(configuration);
			String profile = Files.readString(configuration);
			// The profile names each denied path by its real path, which on macOS differs from the temporary folder's
			for (Path denied : List.of(key, codexFolder.resolve("auth.json"), socketFolder))
				requireThat(profile, "profile").
					contains("\"" + TomlStrings.escape(denied.toRealPath().toString()) + "\" = \"deny\"");
		}
	}

	/**
	 * Verifies that a session whose runner gets no socket and no key from the login service, because the commands of the
	 * session that runs the request server may write the folder that holds the service's folder, is still denied the
	 * service's folder.
	 *
	 * @throws IOException if the fixture cannot be built
	 */
	@Test
	public void deniesLoginFolderWithoutService() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories();
			CodexLoginService service = CodexLoginServices.start(cleanup, new CodexLoginServices.Keyring(null)))
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "cat-codex-denials-")).
				toRealPath();
			Path socketFolder = service.socket().getParent();
			ParentPolicy parentWriter = new ParentPolicy(true, List.of(socketFolder.getParent()), List.of(), List.of(),
				List.of(), HostAccess.listed(Set.of()), false, List.of());
			Map<String, String> environment = new HashMap<>(CodexSourceHomes.runnerEnvironment(root));
			environment.putAll(service.runnerVariables(List.of(parentWriter)));
			requireThat(environment.get(CodexLoginService.SOCKET_VARIABLE), "socket").isEmpty();
			requireThat(environment.get(CodexLoginService.KEY_VARIABLE), "key").isEmpty();
			NestedSessionManager manager = new NestedSessionManager(jvm.fileLocks(), root.resolve("results"),
				Clock.systemUTC(), Yielding.fileReplacer());
			NestedSession nestedSession = manager.create("codex");

			List<Path> deniedReads = CodexRunner.sessionDeniedReads(manager, nestedSession, List.of(), List.of(),
				Platform.LINUX_X64, environment);

			requireThat(deniedReads, "deniedReads").contains(socketFolder);
		}
	}

	/**
	 * Verifies bubblewrap is the first executable {@code bwrap} file on the caller's {@code PATH}, skipping a directory
	 * of that name and, where the file system has permission bits, a file of that name that is not executable, and
	 * that it is absent when no directory on the {@code PATH} has one.
	 *
	 * @throws IOException if the fixture cannot be written
	 */
	@Test
	public void findsBubblewrapOnPath() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path empty = cleanup.add(Files.createTempDirectory("cat-path-"));
			Path notFile = cleanup.add(Files.createTempDirectory("cat-path-"));
			Files.createDirectory(notFile.resolve("bwrap"));
			Path notExecutable = cleanup.add(Files.createTempDirectory("cat-path-"));
			Path usable = cleanup.add(Files.createTempDirectory("cat-path-"));
			Path bwrap = Files.createFile(usable.resolve("bwrap"));
			if (PortableFiles.hasModes(usable))
			{
				Files.createFile(notExecutable.resolve("bwrap"), PosixFilePermissions.asFileAttribute(
					PosixFilePermissions.fromString("rw-r--r--")));
				Files.setPosixFilePermissions(bwrap, PosixFilePermissions.fromString("rwxr-xr-x"));
			}
			String path = String.join(File.pathSeparator, empty.toString(), notFile.toString(), notExecutable.toString(),
				usable.toString());

			requireThat(CodexRunner.bubblewrap(Map.of("PATH", path)), "found").isEqualTo(Optional.of(bwrap));
			requireThat(CodexRunner.bubblewrap(Map.of("PATH", empty.toString())), "absent").isEmpty();
			requireThat(CodexRunner.bubblewrap(Map.of()), "withoutPath").isEmpty();
		}
	}

	/**
	 * Verifies that the app-server's bubblewrap replaces each hidden directory with an empty, read-only one and mounts
	 * back inside it, after the paths that contain them, the paths that the session writes and then those that it
	 * only reads, so that a read-only path inside a writable one stays read-only. A path outside every hidden
	 * directory needs no mount.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void hidesDirectoriesAroundSessionPaths() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path hidden = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "cat-hidden-")).toRealPath();
			Path project = Files.createDirectories(hidden.resolve("results/session/project"));
			Path home = Files.createDirectories(hidden.resolve("results/session/home"));
			Path responses = Files.createDirectories(home.resolve("responses"));
			Path evidence = Files.createDirectories(hidden.resolve("results/trial/artifacts"));
			Path outside = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "cat-outside-")).toRealPath();
			Path bwrap = Path.of("/usr/bin/bwrap").toAbsolutePath();
			List<String> command = CodexRunner.appServerCommand("codex", false);

			requireThat(CodexRunner.withHiddenDirectories(command, bwrap, List.of(hidden), List.of(project, home),
				List.of(responses, evidence, outside)), "command").isEqualTo(List.of(
				bwrap.toString(), "--dev-bind", "/", "/",
				"--tmpfs", hidden.toString(),
				"--bind", home.toString(), home.toString(),
				"--bind", project.toString(), project.toString(),
				"--ro-bind", evidence.toString(), evidence.toString(),
				"--ro-bind", responses.toString(), responses.toString(),
				"--remount-ro", hidden.toString(),
				"--die-with-parent", "--", "codex", "app-server", "--stdio", "--disable", "plugins"));
		}
	}

	/**
	 * Verifies that a folder that the caller denies both through a symbolic link and by its real path, and that holds
	 * read-only evidence, is listed once among the folders that bubblewrap hides.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void hidesFolderDeniedByTwoNamesOnce() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "cat-twice-denied-")).toRealPath();
			Path denied = Files.createDirectory(root.resolve("denied"));
			Path evidence = Files.createDirectory(denied.resolve("evidence"));
			Path link = Files.createSymbolicLink(root.resolve("link"), denied);
			Path programs = Files.createDirectory(root.resolve("programs"));
			Path bwrap = Files.writeString(programs.resolve("bwrap"), "");
			requireThat(bwrap.toFile().setExecutable(true), "setExecutable").isTrue();
			NestedSessionManager manager = new NestedSessionManager(jvm.fileLocks(), root.resolve("results"),
				Clock.systemUTC(), Yielding.fileReplacer());

			List<Path> hidden = CodexRunner.hiddenDirectories(manager, List.of(evidence), List.of(link, denied),
				Platform.LINUX_X64, Map.of("PATH", programs.toString()));

			requireThat(hidden, "hidden").isEqualTo(List.of(denied));
		}
	}

	/**
	 * Verifies that Codex does not protect trial hook bindings with a {@code bwrap} that the {@code PATH} names through a
	 * link the parent session's commands can replace, although the link leads to a program that they cannot write.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test(expectedExceptions = IOException.class,
		expectedExceptionsMessageRegExp = "Codex cannot protect trial hook bindings with an untrusted sandbox")
	public void refusesBubblewrapThroughWritableLink() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("codex-bwrap-link-")).toRealPath();
			Path programs = Files.createDirectory(root.resolve("programs"));
			Path program = Files.writeString(root.resolve("bwrap"), "");
			requireThat(program.toFile().setExecutable(true), "setExecutable").isTrue();
			Files.createSymbolicLink(programs.resolve("bwrap"), program);
			Path bindings = Files.writeString(root.resolve("bindings.toml"), "");
			ChildPolicy bound = new ChildPolicy(List.of(programs), List.of(), List.of(), List.of(), Set.of(), false);

			CodexRunner.protectHookBindings(List.of("codex", "app-server"), bindings, bound,
				Map.of("PATH", programs.toString()));
		}
	}

	/**
	 * Verifies that Codex does not protect trial hook bindings with a {@code bwrap} that the commands of a sandboxed
	 * session above the launch may change.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test(expectedExceptions = SessionRefusedException.class,
		expectedExceptionsMessageRegExp = "CAT will not run .*bwrap outside the sandbox.*")
	public void bindingsRefuseBubblewrapParentWrites() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("codex-bwrap-parent-")).toRealPath();
			Path programs = Files.createDirectory(root.resolve("programs"));
			Path program = Files.writeString(programs.resolve("bwrap"), "");
			requireThat(program.toFile().setExecutable(true), "setExecutable").isTrue();
			Path bindings = Files.writeString(root.resolve("bindings.toml"), "");
			ChildPolicy bound = new ChildPolicy(List.of(root.resolve("session")), List.of(), List.of(), List.of(), Set.of(),
				false).withParentWrites(List.of(new ParentWrites(List.of(programs), List.of(), List.of(), Set.of())));

			CodexRunner.protectHookBindings(List.of("codex", "app-server"), bindings, bound,
				Map.of("PATH", programs.toString()));
		}
	}

	/**
	 * Verifies that on Linux a session's app-server is not run under a {@code bwrap} that the commands of a sandboxed
	 * session above the launch may change.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test(expectedExceptions = SessionRefusedException.class,
		expectedExceptionsMessageRegExp = "CAT will not run .*bwrap outside the sandbox.*")
	public void sandboxRefusesBubblewrapParentWrites() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path temporary = jvm.temporaryDirectory();
			Path root = cleanup.add(Files.createTempDirectory(temporary, "cat-results-"));
			NestedSessionManager manager = new NestedSessionManager(jvm.fileLocks(), root,
				Clock.systemUTC(), Yielding.fileReplacer());
			NestedSession nestedSession = manager.create("codex");
			manager.snapshotProject(nestedSession);
			Path bin = cleanup.add(Files.createTempDirectory(temporary, "cat-bin-"));
			Path bwrap = Files.writeString(bin.resolve("bwrap"), "");
			requireThat(bwrap.toFile().setExecutable(true), "setExecutable").isTrue();
			Path configuration = nestedSession.directory().resolve("home/config.toml");
			CodexConnectionConfiguration.copy(nestedSession.directory().resolve("missing.toml"), configuration,
				nestedSession.directory().resolve("project"));
			ChildPolicy policy = new ChildPolicy(List.of(nestedSession.directory()), List.of(), List.of(), List.of(),
				Set.of(), false).withParentWrites(List.of(new ParentWrites(List.of(bin), List.of(), List.of(), Set.of())));

			CodexRunner.sessionSandbox(configuration, manager, nestedSession, List.of(), List.of(), Platform.LINUX_X64,
				Map.of("PATH", bin.toString()), null, CodexRunner.appServerCommand("codex", false), policy);
		}
	}

	/**
	 * Verifies that a trial session, which reads no evidence, keeps the sandbox that it had before evaluators could read
	 * evidence, with bubblewrap on the {@code PATH}: its app-server runs without bubblewrap, which would hide nothing,
	 * and its permission profile denies the whole results folder and the paths that the caller denies.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void trialSandboxHidesNothingMore() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path temporary = jvm.temporaryDirectory();
			Path root = cleanup.add(Files.createTempDirectory(temporary, "cat-results-"));
			NestedSessionManager manager = new NestedSessionManager(jvm.fileLocks(), root,
				Clock.systemUTC(), Yielding.fileReplacer());
			NestedSession nestedSession = manager.create("codex");
			manager.snapshotProject(nestedSession);
			manager.create("codex");
			Path heldOut = cleanup.add(Files.createTempDirectory(temporary, "cat-held-out-"));
			Path bin = cleanup.add(Files.createTempDirectory(temporary, "cat-bin-"));
			Path bwrap = Files.writeString(bin.resolve("bwrap"), "");
			requireThat(bwrap.toFile().setExecutable(true), "setExecutable").isTrue();
			Path configuration = nestedSession.directory().resolve("home/config.toml");
			CodexConnectionConfiguration.copy(nestedSession.directory().resolve("missing.toml"), configuration,
				nestedSession.directory().resolve("project"));
			List<String> appServer = CodexRunner.appServerCommand("codex", false);
			Map<String, String> environment = Map.of("PATH", bin.toString());

			SessionSandbox sandbox = CodexRunner.sessionSandbox(configuration, manager, nestedSession, List.of(),
				List.of(heldOut), Platform.LINUX_X64, environment, null, appServer);

			requireThat(sandbox.command(), "command").isEqualTo(appServer);
			JsonNode denied = TomlMapper.builder().build().readTree(Files.readString(configuration)).
				path("permissions").path(sandbox.profile()).path("filesystem");
			for (Path path : List.of(root, heldOut))
			{
				requireThat(denied.path(path.toRealPath().toString()).stringValue(""), "access(" + path + ")").
					isEqualTo("deny");
			}
		}
	}

	/**
	 * Returns Codex's Windows sandbox implementations that a parent may select, each with whether a child under it
	 * keeps its denied reads.
	 *
	 * @return each implementation
	 */
	@DataProvider
	public Object[][] windowsImplementations()
	{
		return new Object[][]
			{
				{"unelevated", false},
				{"elevated", true},
				{"mxc", true}
			};
	}

	/**
	 * Verifies that a Windows child that Codex runs in its {@code unelevated} implementation, which refuses a
	 * configuration that denies any read, starts when the asking session is denied no read: it gets no denied read in
	 * any permission profile of its configuration, neither CAT's own nor the runner's for the session, and its policy
	 * reports none. A child under another implementation keeps those and the asking session's.
	 *
	 * @param implementation the implementation that the parent selects
	 * @param keepsDenials   {@code true} if the child keeps its denied reads
	 * @throws IOException if the fixture cannot be created
	 */
	@Test(dataProvider = "windowsImplementations")
	public void unelevatedChildDeniesNoReads(String implementation, boolean keepsDenials) throws IOException
	{
		// Requirement: R-I49
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path temporary = jvm.temporaryDirectory();
			Path root = cleanup.add(Files.createTempDirectory(temporary, "cat-results-"));
			NestedSessionManager manager = new NestedSessionManager(jvm.fileLocks(), root,
				Clock.systemUTC(), Yielding.fileReplacer());
			NestedSession nestedSession = manager.create("codex");
			manager.snapshotProject(nestedSession);
			manager.create("codex");
			Path heldOut = cleanup.add(Files.createTempDirectory(temporary, "cat-held-out-"));
			Path parentDenial = cleanup.add(Files.createTempDirectory(temporary, "cat-parent-denial-"));
			CodexSystemFolder system = CodexSystemFolder.at(Files.createDirectories(root.resolve("system")));
			// A child that cannot be denied a read starts only under a parent that is denied none
			List<Path> parentDenials = List.of();
			if (keepsDenials)
				parentDenials = List.of(parentDenial);
			ChildPolicy bound = ChildPolicy.intersect(new ParentPolicy(true, List.of(root), List.of(),
				parentDenials, List.of(), HostAccess.ALL, false, List.of()),
				new ChildNeeds(nestedSession.directory(), List.of(), List.of(root), Set.of())).
				withSandboxSelection(Map.of("windows.sandbox", implementation));
			Path configuration = nestedSession.directory().resolve("home/.codex/config.toml");
			Path temporaryDirectory = Files.createDirectories(nestedSession.directory().resolve("home/tmp"));
			List<String> appServer = CodexRunner.appServerCommand("codex", false);

			ReadDenials denials = CodexSessionSandbox.launchReadDenials(Platform.WINDOWS_X64, bound, system);
			ChildPolicy policy = bound;
			if (denials == ReadDenials.NONE)
				policy = bound.withoutReadDenials();
			CodexConnectionConfiguration.copy(nestedSession.directory().resolve("missing.toml"), configuration,
				nestedSession.directory().resolve("project"), HarnessDependencyCaches.NONE, temporaryDirectory, 0, null,
				Platform.WINDOWS_X64, CodexParentMultiAgentState.NONE, policy);
			SessionSandbox sandbox = CodexRunner.sessionSandbox(configuration, manager, nestedSession, List.of(),
				List.of(heldOut), Platform.WINDOWS_X64, Map.of(), null, appServer, policy, denials);

			requireThat(denials != ReadDenials.NONE, "deniesReads").isEqualTo(keepsDenials);
			requireThat(policy.readDenials().isEmpty(), "noReadDenials").isEqualTo(!keepsDenials);
			JsonNode permissions = TomlMapper.builder().build().readTree(Files.readString(configuration)).
				path("permissions");
			List<String> denied = new ArrayList<>();
			for (String profile : permissions.propertyNames())
			{
				for (Map.Entry<String, JsonNode> entry : permissions.path(profile).path("filesystem").properties())
				{
					if (entry.getValue().asString("").equals("deny"))
						denied.add(entry.getKey());
				}
			}
			if (keepsDenials)
			{
				JsonNode session = permissions.path(sandbox.profile()).path("filesystem");
				for (Path path : List.of(root, heldOut))
				{
					requireThat(session.path(path.toRealPath().toString()).stringValue(""), "access(" + path + ")").
						isEqualTo("deny");
				}
				requireThat(denied, "denied").contains(parentDenial.toRealPath().toString());
			}
			else
				requireThat(denied, "denied").isEmpty();
		}
	}

	/**
	 * Verifies that a Windows session that Codex runs in its {@code unelevated} implementation, which refuses a
	 * configuration that denies any read, starts when the asking session is denied no read and gets no {@code deny}
	 * entry in any permission profile, neither for the paths that the launch denies nor the runner's own for the results
	 * folder, and that a session under {@code elevated} keeps these and the asking session's.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void unelevatedSessionDeniesNoReads() throws IOException
	{
		// Requirement: R-I49
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path temporary = jvm.temporaryDirectory();
			Path root = cleanup.add(Files.createTempDirectory(temporary, "cat-results-"));
			Path heldOut = cleanup.add(Files.createTempDirectory(temporary, "cat-held-out-"));
			Path parentDenial = cleanup.add(Files.createTempDirectory(temporary, "cat-parent-denial-"));
			CodexSystemFolder system = CodexSystemFolder.at(cleanup.add(Files.createTempDirectory(temporary,
				"cat-codex-system-")));
			NestedSessionManager manager = new NestedSessionManager(jvm.fileLocks(), root,
				Clock.systemUTC(), Yielding.fileReplacer());
			Path launchDenial = cleanup.add(Files.createTempDirectory(temporary, "cat-launch-denial-"));
			List<String> appServer = CodexRunner.appServerCommand("codex", false);
			for (String implementation : List.of("unelevated", "elevated"))
			{
				List<Path> parentDenials = List.of();
				if (implementation.equals("elevated"))
					parentDenials = List.of(parentDenial);
				ParentPolicy parent = new ParentPolicy(true, List.of(temporary), List.of(), parentDenials, List.of(),
					HostAccess.ALL, false, List.of());
				NestedSession nestedSession = manager.create("codex");
				manager.snapshotProject(nestedSession);
				Path home = nestedSession.directory().resolve("home");
				Path configuration = home.resolve(".codex/config.toml");
				Map<String, String> selection = Map.of("windows.sandbox", implementation);
				ChildPolicy policy = CodexRunner.sessionPolicy(parent, new ChildNeeds(nestedSession.directory(),
					List.of(), List.of(launchDenial), Set.of()), null).withSandboxSelection(selection);
				ReadDenials denials = CodexSessionSandbox.launchReadDenials(Platform.WINDOWS_X64, policy, system);
				if (denials == ReadDenials.NONE)
					policy = policy.withoutReadDenials();

				CodexConnectionConfiguration.copy(nestedSession.directory().resolve("missing.toml"), configuration,
					home, "", nestedSession.directory().resolve("project"), HarnessDependencyCaches.NONE,
					Files.createDirectories(home.resolve("tmp")), 0, null, Platform.WINDOWS_X64,
					CodexParentMultiAgentState.NONE, policy, ExtraPermissions.NONE, null);
				SessionSandbox sandbox = CodexRunner.sessionSandbox(configuration, manager, nestedSession, List.of(),
					List.of(heldOut), Platform.WINDOWS_X64, Map.of(), null, appServer, policy, denials);

				JsonNode permissions = TomlMapper.builder().build().readTree(Files.readString(configuration)).
					path("permissions");
				List<String> denied = new ArrayList<>();
				for (Map.Entry<String, JsonNode> profile : permissions.properties())
				{
					for (Map.Entry<String, JsonNode> entry : profile.getValue().path("filesystem").properties())
					{
						if (entry.getValue().asString("").equals("deny"))
							denied.add(profile.getKey() + ": " + entry.getKey());
					}
				}
				if (implementation.equals("unelevated"))
				{
					requireThat(denied, "denied").isEmpty();
					requireThat(policy.readDenials(), "policy.readDenials()").isEmpty();
					continue;
				}
				JsonNode session = permissions.path(sandbox.profile()).path("filesystem");
				for (Path path : List.of(root, heldOut))
				{
					requireThat(session.path(path.toRealPath().toString()).stringValue(""), "access(" + path + ")").
						isEqualTo("deny");
				}
				requireThat(policy.readDenials(), "policy.readDenials()").contains(parentDenial.toRealPath()).
					contains(launchDenial.toRealPath());
				requireThat(denied.toString(), "denied").contains(parentDenial.toRealPath().toString());
			}
		}
	}

	/**
	 * Returns whether the path that the asking session is denied reading exists.
	 *
	 * @return each case
	 */
	@DataProvider
	public Object[][] deniedPathExists()
	{
		return new Object[][]
			{
				{true},
				{false}
			};
	}

	/**
	 * Verifies that CAT refuses a Windows launch that Codex would run in its {@code unelevated} implementation, which
	 * cannot deny a read, while the asking session is denied reading a path, whether or not the path exists.
	 *
	 * @param exists {@code true} if the denied path exists
	 * @throws IOException if the fixture cannot be created
	 */
	@Test(dataProvider = "deniedPathExists", expectedExceptions = SessionRefusedException.class,
		expectedExceptionsMessageRegExp = ".*unelevated Windows sandbox cannot deny a read.*asking session is denied " +
			"reading .*inherited-denial.*sandbox = \"mxc\".*")
	public void unelevatedRefusesInheritedReadDenial(boolean exists) throws IOException
	{
		// Requirement: R-I49
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-unelevated-")).toRealPath();
			Path denied = root.resolve("inherited-denial");
			if (exists)
				Files.createDirectory(denied);
			Path session = Files.createDirectory(root.resolve("session"));
			CodexSystemFolder system = CodexSystemFolder.at(Files.createDirectory(root.resolve("system")));
			ChildPolicy bound = ChildPolicy.intersect(new ParentPolicy(true, List.of(root), List.of(), List.of(denied),
				List.of(), HostAccess.ALL, false, List.of()), new ChildNeeds(session, List.of(), List.of(), Set.of())).
				withSandboxSelection(Map.of("windows.sandbox", "unelevated"));

			CodexSessionSandbox.launchReadDenials(Platform.WINDOWS_X64, bound, system);
		}
	}

	/**
	 * Returns how each sandbox type denies the results folder of a session: the platform, how Codex denies reads, whether
	 * the nested session's manager has a fixed slot, and whether the results folder is denied beside the chain.
	 *
	 * @return the cases
	 */
	@DataProvider(name = "resultsDenials")
	public Object[][] resultsDenials()
	{
		return new Object[][]
			{
				// elevated, whose denial of an ancestor makes Codex's commands fail with error 267
				{Platform.WINDOWS_X64, ReadDenials.BESIDE_THE_CHAIN, true, true},
				{Platform.WINDOWS_ARM64, ReadDenials.BESIDE_THE_CHAIN, true, true},
				// a root that other nested sessions share keeps its denial, as a later session cannot be listed
				{Platform.WINDOWS_X64, ReadDenials.BESIDE_THE_CHAIN, false, false},
				// mxc, bubblewrap and Seatbelt deny by path or mask the folder, so entries that appear later are denied
				{Platform.WINDOWS_X64, ReadDenials.WHOLE_FOLDERS, true, false},
				{Platform.LINUX_X64, ReadDenials.WHOLE_FOLDERS, true, false},
				{Platform.MACOS_ARM64, ReadDenials.WHOLE_FOLDERS, true, false}
			};
	}

	/**
	 * Verifies that a session under Codex's {@code elevated} implementation whose nested session has a fixed slot is
	 * denied each existing entry beside the chain from the slot's root to its working folder, home and requests, and not
	 * the root or the harness folder, including the {@code control} folder that holds the files that the runner replaces
	 * later, and that every other sandbox type keeps its denial of the root.
	 *
	 * @param platform       the platform that the session runs on
	 * @param denials        how Codex denies reads in the session
	 * @param fixedSlot      {@code true} if the manager has a fixed slot
	 * @param besideTheChain {@code true} if the results folder is denied beside the chain
	 * @throws IOException if the fixture cannot be created
	 */
	@Test(dataProvider = "resultsDenials")
	public void deniesResultsBesideTheChain(Platform platform, ReadDenials denials,
		boolean fixedSlot, boolean besideTheChain) throws IOException
	{
		// Requirement: R-I50
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path temporary = jvm.temporaryDirectory();
			Path root = cleanup.add(Files.createTempDirectory(temporary, "cat-results-")).toRealPath();
			NestedSessionManager manager = new NestedSessionManager(jvm.fileLocks(), root, Clock.systemUTC(),
				Yielding.fileReplacer());
			if (fixedSlot)
				manager = manager.withFixedSlotId("slot-1");
			NestedSession nestedSession = manager.create("codex");
			Path directory = nestedSession.directory().toRealPath();
			Path launchRequest = Files.writeString(root.resolve("launch-request.json"), "{}");
			Path otherHarness = Files.createDirectories(root.resolve("claude"));
			Path otherSession = Files.createDirectories(root.resolve("codex/other"));
			Path configuration = directory.resolve("home/.codex/config.toml");
			CodexConnectionConfiguration.copy(directory.resolve("missing.toml"), configuration,
				directory.resolve("project"));
			ChildPolicy policy = ChildPolicy.intersect(new ParentPolicy(true, List.of(root), List.of(), List.of(),
				List.of(), HostAccess.ALL, false, List.of()),
				new ChildNeeds(directory, List.of(), List.of(root), Set.of()));

			SessionSandbox sandbox = CodexRunner.sessionSandbox(configuration, manager, nestedSession, List.of(),
				List.of(), platform, Map.of(), null, CodexRunner.appServerCommand("codex", false), policy, denials);

			JsonNode permissions = TomlMapper.builder().build().readTree(Files.readString(configuration)).
				path("permissions");
			Set<String> denied = new HashSet<>();
			for (Map.Entry<String, JsonNode> entry : permissions.path(sandbox.profile()).path("filesystem").properties())
			{
				if (entry.getValue().asString("").equals("deny"))
					denied.add(entry.getKey());
			}
			Set<String> beside = Set.of(launchRequest.toString(), otherHarness.toString(), otherSession.toString(),
				directory.resolve("control").toString(), directory.resolve("artifacts").toString(),
				directory.resolve(".lock").toString());
			Set<String> chain = Set.of(root.toString(), root.resolve("codex").toString(), directory.toString(),
				directory.resolve("project").toString(), directory.resolve("home").toString());
			if (besideTheChain)
			{
				requireThat(denied, "denied").containsAll(beside);
				for (String path : chain)
					requireThat(denied.contains(path), "denies(" + path + ")").isFalse();
			}
			else
			{
				requireThat(denied, "denied").contains(root.toString());
				for (String path : beside)
					requireThat(denied.contains(path), "denies(" + path + ")").isFalse();
			}
		}
	}

	/**
	 * Verifies that on Linux a session that may read evidence inside a directory that it is denied, here the results
	 * folder, is refused when the caller's {@code PATH} has no bubblewrap, with a message that names the missing
	 * program, why the session needs it and how to install it, before the session's configuration receives a permission
	 * profile.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void refusesEvidenceWithoutBubblewrapOnLinux() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path temporary = jvm.temporaryDirectory();
			Path root = cleanup.add(Files.createTempDirectory(temporary, "cat-results-"));
			NestedSessionManager manager = new NestedSessionManager(jvm.fileLocks(), root,
				Clock.systemUTC(), Yielding.fileReplacer());
			NestedSession nestedSession = manager.create("codex");
			manager.snapshotProject(nestedSession);
			NestedSession trial = manager.create("codex");
			Path evidence = Files.createDirectories(trial.directory().resolve("artifacts"));
			Path bin = cleanup.add(Files.createTempDirectory(temporary, "cat-bin-"));
			Path configuration = nestedSession.directory().resolve("home/config.toml");
			CodexConnectionConfiguration.copy(nestedSession.directory().resolve("missing.toml"), configuration,
				nestedSession.directory().resolve("project"));
			String before = Files.readString(configuration);

			List<String> appServer = CodexRunner.appServerCommand("codex", false);
			Map<String, String> environment = Map.of("PATH", bin.toString());

			try
			{
				CodexRunner.sessionSandbox(configuration, manager, nestedSession, List.of(evidence), List.of(),
					Platform.LINUX_X64, environment, null, appServer);
				throw new AssertionError("The session started without bubblewrap");
			}
			catch (IOException e)
			{
				requireThat(e.getMessage(), "message").
					startsWith("On Linux, a Codex session that reads evidence needs bubblewrap (bwrap)").
					contains(evidence.toRealPath().toString()).contains(root.toRealPath().toString()).
					contains(bin.toString()).contains("bubblewrap package");
			}
			requireThat(Files.readString(configuration), "configuration").isEqualTo(before);
		}
	}

	/**
	 * Verifies that on Linux a session that reads no evidence, such as a trial, starts without bubblewrap on the
	 * caller's {@code PATH}: its app-server command is not wrapped and its permission profile denies the whole results
	 * folder and the paths that the caller denies.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void startsTrialWithoutBubblewrapOnLinux() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path temporary = jvm.temporaryDirectory();
			Path root = cleanup.add(Files.createTempDirectory(temporary, "cat-results-"));
			NestedSessionManager manager = new NestedSessionManager(jvm.fileLocks(), root,
				Clock.systemUTC(), Yielding.fileReplacer());
			NestedSession nestedSession = manager.create("codex");
			manager.snapshotProject(nestedSession);
			manager.create("codex");
			Path heldOut = cleanup.add(Files.createTempDirectory(temporary, "cat-held-out-"));
			Path bin = cleanup.add(Files.createTempDirectory(temporary, "cat-bin-"));
			Path configuration = nestedSession.directory().resolve("home/config.toml");
			CodexConnectionConfiguration.copy(nestedSession.directory().resolve("missing.toml"), configuration,
				nestedSession.directory().resolve("project"));
			List<String> appServer = CodexRunner.appServerCommand("codex", false);

			SessionSandbox sandbox = CodexRunner.sessionSandbox(configuration, manager, nestedSession, List.of(),
				List.of(heldOut), Platform.LINUX_X64, Map.of("PATH", bin.toString()), null, appServer);

			requireThat(sandbox.command(), "command").isEqualTo(appServer);
			JsonNode denied = TomlMapper.builder().build().readTree(Files.readString(configuration)).
				path("permissions").path(sandbox.profile()).path("filesystem");
			for (Path path : List.of(root, heldOut))
			{
				requireThat(denied.path(path.toRealPath().toString()).stringValue(""), "access(" + path + ")").
					isEqualTo("deny");
			}
		}
	}

	/**
	 * Verifies that on Linux a file and a folder that the caller both passes as read-only evidence and denies the session
	 * reading, under the same name or through a symbolic link, stay denied: the session's profile denies each one, and
	 * the bubblewrap around the app-server mounts neither back. Evidence that the caller does not deny stays readable.
	 *
	 * @param platform the session's platform: on Linux, the command of the app-server is wrapped in bubblewrap; on macOS,
	 *   only the permission profile denies a read
	 * @param denials  how that platform's sandbox denies a folder
	 * @throws IOException if the fixture cannot be created
	 */
	@Test(dataProvider = "platformsAndTheirReadDenials")
	public void deniesEvidenceThatCallerDenies(Platform platform, ReadDenials denials) throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path temporary = jvm.temporaryDirectory();
			Path root = cleanup.add(Files.createTempDirectory(temporary, "cat-results-"));
			NestedSessionManager manager = new NestedSessionManager(jvm.fileLocks(), root,
				Clock.systemUTC(), Yielding.fileReplacer());
			NestedSession nestedSession = manager.create("codex");
			manager.snapshotProject(nestedSession);
			Path held = cleanup.add(Files.createTempDirectory(temporary, "cat-held-out-")).toRealPath();
			Path answers = Files.writeString(held.resolve("answers.md"), "answers");
			Path rubric = Files.createDirectory(held.resolve("rubric"));
			Path report = Files.writeString(held.resolve("report.md"), "report");
			Path alias = Files.createSymbolicLink(held.resolve("alias.md"), answers);
			Path configuration = nestedSession.directory().resolve("home/config.toml");
			CodexConnectionConfiguration.copy(nestedSession.directory().resolve("missing.toml"), configuration,
				nestedSession.directory().resolve("project"), HarnessDependencyCaches.NONE,
				nestedSession.directory().resolve("tmp"), 0, platform);

			SessionSandbox sandbox = CodexRunner.sessionSandbox(configuration, manager, nestedSession,
				List.of(alias, rubric, report), List.of(answers, rubric), platform,
				Map.of("PATH", bubblewrapFolder(cleanup, temporary).toString()), null,
				CodexRunner.appServerCommand("codex", false), null, denials);

			requireThat(effectiveAccess(configuration, sandbox, answers), "answers").isEqualTo("deny");
			requireThat(effectiveAccess(configuration, sandbox, rubric), "rubric").isEqualTo("deny");
			requireThat(effectiveAccess(configuration, sandbox, report), "report").isEqualTo("read");
			requireThat(effectiveAccess(configuration, sandbox, alias), "alias").isEqualTo("");
			requireThat(sandbox.command(), "command").doesNotContain(answers.toString()).
				doesNotContain(rubric.toString()).doesNotContain(alias.toString());
		}
	}

	/**
	 * Verifies that on Linux evidence that is a file that the launch hides, or that the policy denies the session
	 * reading, stays denied.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void deniesEvidenceThatIsHiddenOrDenied() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path temporary = jvm.temporaryDirectory();
			Path root = cleanup.add(Files.createTempDirectory(temporary, "cat-results-"));
			NestedSessionManager manager = new NestedSessionManager(jvm.fileLocks(), root,
				Clock.systemUTC(), Yielding.fileReplacer());
			NestedSession nestedSession = manager.create("codex");
			manager.snapshotProject(nestedSession);
			Path held = cleanup.add(Files.createTempDirectory(temporary, "cat-held-out-")).toRealPath();
			Path secretCopy = Files.writeString(held.resolve("key-copy"), "key");
			Path parentDenied = Files.writeString(held.resolve("parent-denied.md"), "denied");
			Path configuration = nestedSession.directory().resolve("home/config.toml");
			ChildPolicy policy = new ChildPolicy(List.of(nestedSession.directory().toAbsolutePath()), List.of(),
				List.of(parentDenied), List.of(), Set.of(), false);
			CodexConnectionConfiguration.copy(nestedSession.directory().resolve("missing.toml"), configuration,
				nestedSession.directory().resolve("project"), HarnessDependencyCaches.NONE,
				nestedSession.directory().resolve("tmp"), 0, null, Platform.LINUX_X64, CodexParentMultiAgentState.NONE,
				policy);

			SessionSandbox sandbox = CodexRunner.sessionSandbox(configuration, manager, nestedSession,
				List.of(secretCopy, parentDenied), List.of(), CatDenials.NONE, List.of(secretCopy), Platform.LINUX_X64,
				Map.of("PATH", bubblewrapFolder(cleanup, temporary).toString()), null,
				CodexRunner.appServerCommand("codex", false), policy, ReadDenials.WHOLE_FOLDERS, null);

			requireThat(effectiveAccess(configuration, sandbox, secretCopy), "secretCopy").isEqualTo("deny");
			requireThat(effectiveAccess(configuration, sandbox, parentDenied), "parentDenied").isEqualTo("deny");
			requireThat(sandbox.command(), "command").doesNotContain(secretCopy.toString()).
				doesNotContain(parentDenied.toString());
		}
	}

	/**
	 * Verifies that a file that is both evidence and denied to the session is denied by the profile that
	 * {@link CodexRunner#addSessionProfile(Path, NestedSessionManager, NestedSession, List, List, Platform, Map,
	 * SessionRequestAccess)} adds.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void addsNoGrantForDeniedEvidence() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path temporary = jvm.temporaryDirectory();
			Path root = cleanup.add(Files.createTempDirectory(temporary, "cat-results-"));
			NestedSessionManager manager = new NestedSessionManager(jvm.fileLocks(), root,
				Clock.systemUTC(), Yielding.fileReplacer());
			NestedSession nestedSession = manager.create("codex");
			manager.snapshotProject(nestedSession);
			Path held = cleanup.add(Files.createTempDirectory(temporary, "cat-held-out-")).toRealPath();
			Path secret = Files.writeString(held.resolve("secret.md"), "secret");
			Path configuration = nestedSession.directory().resolve("home/config.toml");
			CodexConnectionConfiguration.copy(nestedSession.directory().resolve("missing.toml"), configuration,
				nestedSession.directory().resolve("project"));

			String profile = CodexRunner.addSessionProfile(configuration, manager, nestedSession, List.of(secret),
				List.of(secret), Platform.LINUX_X64, Map.of(), null);

			SessionSandbox sandbox = new SessionSandbox(profile, CodexRunner.appServerCommand("codex", false));
			requireThat(effectiveAccess(configuration, sandbox, secret), "secret").isEqualTo("deny");
		}
	}

	/**
	 * Supplies one platform for each way in which a session is kept from a folder.
	 *
	 * @return one row per platform
	 */
	@DataProvider
	public Object[][] platformsThatHideOrDenyFolders()
	{
		return new Object[][]{{Platform.LINUX_X64}, {Platform.MACOS_ARM64}};
	}

	/**
	 * Verifies that a file that the parent's policy denies reading stays denied inside evidence, where a folder around
	 * the evidence that only CAT denies is denied as well.
	 *
	 * @param platform the session's platform: on Linux, bubblewrap hides the folder around the evidence; on macOS, only
	 *   the permission profile denies it
	 * @throws IOException if the fixture cannot be created
	 */
	@Test(dataProvider = "platformsThatHideOrDenyFolders")
	public void deniesReadInsideEvidenceThatPolicyDenies(Platform platform) throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path temporary = jvm.temporaryDirectory();
			Path root = cleanup.add(Files.createTempDirectory(temporary, "cat-results-"));
			NestedSessionManager manager = new NestedSessionManager(jvm.fileLocks(), root,
				Clock.systemUTC(), Yielding.fileReplacer());
			NestedSession nestedSession = manager.create("codex");
			manager.snapshotProject(nestedSession);
			Path held = cleanup.add(Files.createTempDirectory(temporary, "cat-held-out-")).toRealPath();
			Path evidence = Files.createDirectory(held.resolve("ev"));
			Path secret = Files.writeString(evidence.resolve("secret.md"), "secret");
			Path configuration = nestedSession.directory().resolve("home/config.toml");
			ChildPolicy policy = new ChildPolicy(List.of(nestedSession.directory().toAbsolutePath()), List.of(),
				List.of(held, secret), List.of(), Set.of(), false);
			CodexConnectionConfiguration.copy(nestedSession.directory().resolve("missing.toml"), configuration,
				nestedSession.directory().resolve("project"), HarnessDependencyCaches.NONE,
				nestedSession.directory().resolve("tmp"), 0, null, platform, CodexParentMultiAgentState.NONE,
				policy);

			SessionSandbox sandbox = CodexRunner.sessionSandbox(configuration, manager, nestedSession,
				List.of(evidence), List.of(held), new CatDenials(List.of(held), List.of(held)), List.of(), platform,
				Map.of("PATH", bubblewrapFolder(cleanup, temporary).toString()), null,
				CodexRunner.appServerCommand("codex", false), policy, ReadDenials.WHOLE_FOLDERS, null);

			requireThat(effectiveAccess(configuration, sandbox, evidence), "evidence").isEqualTo("read");
			requireThat(effectiveAccess(configuration, sandbox, secret), "secret").isEqualTo("deny");
		}
	}

	/**
	 * Verifies that evidence inside a folder that the launch hides from the session, here Claude Code's folder of
	 * configuration copies, gets no permission, while evidence outside it stays readable, also evidence in the results
	 * folder.
	 *
	 * @param platform the session's platform: on Linux, the command of the app-server is wrapped in bubblewrap; on macOS,
	 *   only the permission profile denies a read
	 * @throws IOException if the fixture cannot be created
	 */
	@Test(dataProvider = "platformsThatHideOrDenyFolders")
	public void grantsNoEvidenceInHiddenFolder(Platform platform) throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path temporary = jvm.temporaryDirectory();
			Path root = cleanup.add(Files.createTempDirectory(temporary, "cat-results-")).toRealPath();
			NestedSessionManager manager = new NestedSessionManager(jvm.fileLocks(), root,
				Clock.systemUTC(), Yielding.fileReplacer());
			NestedSession nestedSession = manager.create("codex");
			manager.snapshotProject(nestedSession);
			Path claudeFolder = cleanup.add(Files.createTempDirectory(temporary, "cat-claude-")).toRealPath();
			Path backups = Files.createDirectory(claudeFolder.resolve("backups"));
			Path backup = Files.writeString(backups.resolve("claude.json"), "{}");
			Path olderBackups = Files.createDirectory(backups.resolve("older"));
			Path held = cleanup.add(Files.createTempDirectory(temporary, "cat-held-out-")).toRealPath();
			Path report = Files.writeString(held.resolve("report.md"), "report");
			Path earlierResult = Files.createDirectories(root.resolve("codex/earlier/artifacts"));
			Path configuration = nestedSession.directory().resolve("home/config.toml");
			CodexConnectionConfiguration.copy(nestedSession.directory().resolve("missing.toml"), configuration,
				nestedSession.directory().resolve("project"), HarnessDependencyCaches.NONE,
				nestedSession.directory().resolve("tmp"), 0, platform);

			SessionSandbox sandbox = CodexRunner.sessionSandbox(configuration, manager, nestedSession,
				List.of(backup, olderBackups, report, earlierResult), List.of(), platform,
				Map.of("PATH", bubblewrapFolder(cleanup, temporary).toString(),
					"CLAUDE_CONFIG_DIR", claudeFolder.toString()), null,
				CodexRunner.appServerCommand("codex", false));

			requireThat(effectiveAccess(configuration, sandbox, backups), "backups").isEqualTo("deny");
			requireThat(effectiveAccess(configuration, sandbox, backup), "backup").isEqualTo("");
			requireThat(effectiveAccess(configuration, sandbox, olderBackups), "olderBackups").isEqualTo("");
			requireThat(effectiveAccess(configuration, sandbox, report), "report").isEqualTo("read");
			requireThat(effectiveAccess(configuration, sandbox, earlierResult), "earlierResult").isEqualTo("read");
			requireThat(sandbox.command(), "command").doesNotContain(backup.toString()).
				doesNotContain(olderBackups.toString());
		}
	}

	/**
	 * Verifies that evidence whose path reaches a hidden folder, or a folder that the caller denies the session reading,
	 * through {@code ..} after a symbolic link gets no permission, although removing {@code ..} with the name before it
	 * would give a path outside both.
	 *
	 * @param platform the session's platform
	 * @throws IOException if the fixture cannot be created
	 */
	@Test(dataProvider = "platformsThatHideOrDenyFolders")
	public void grantsNoEvidencePastLinkIntoDenial(Platform platform) throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path temporary = jvm.temporaryDirectory();
			Path root = cleanup.add(Files.createTempDirectory(temporary, "cat-results-")).toRealPath();
			NestedSessionManager manager = new NestedSessionManager(jvm.fileLocks(), root,
				Clock.systemUTC(), Yielding.fileReplacer());
			NestedSession nestedSession = manager.create("codex");
			manager.snapshotProject(nestedSession);
			Path claudeFolder = cleanup.add(Files.createTempDirectory(temporary, "cat-claude-")).toRealPath();
			Path backup = Files.writeString(Files.createDirectory(claudeFolder.resolve("backups")).resolve("claude.json"),
				"{}");
			Path held = cleanup.add(Files.createTempDirectory(temporary, "cat-held-out-")).toRealPath();
			Path report = Files.writeString(held.resolve("report.md"), "report");
			Path base = cleanup.add(Files.createTempDirectory(temporary, "cat-caller-")).toRealPath();
			Path denied = Files.createDirectory(base.resolve("private"));
			Path secret = Files.writeString(denied.resolve("secret.md"), "secret");
			Path toClaude = Files.createSymbolicLink(held.resolve("to-claude"),
				Files.createDirectory(claudeFolder.resolve("below")));
			Path toBase = Files.createSymbolicLink(held.resolve("to-base"), Files.createDirectory(base.resolve("below")));
			Path pastToClaude = toClaude.resolve("../backups/claude.json");
			Path pastToBase = toBase.resolve("../private/secret.md");
			// The files that removing ".." with the link's name names, which Windows reads through these paths
			Path heldBackup = Files.writeString(Files.createDirectory(held.resolve("backups")).resolve("claude.json"),
				"{}");
			Path heldSecret = Files.writeString(Files.createDirectory(held.resolve("private")).resolve("secret.md"),
				"held");
			Path configuration = nestedSession.directory().resolve("home/config.toml");
			CodexConnectionConfiguration.copy(nestedSession.directory().resolve("missing.toml"), configuration,
				nestedSession.directory().resolve("project"), HarnessDependencyCaches.NONE,
				nestedSession.directory().resolve("tmp"), 0, platform);

			SessionSandbox sandbox = CodexRunner.sessionSandbox(configuration, manager, nestedSession,
				List.of(pastToClaude, pastToBase, report), List.of(denied), platform,
				Map.of("PATH", bubblewrapFolder(cleanup, temporary).toString(),
					"CLAUDE_CONFIG_DIR", claudeFolder.toString()), null, CodexRunner.appServerCommand("codex", false));

			for (Map.Entry<Path, Path> evidence : Map.of(heldBackup, pastToClaude, heldSecret, pastToBase).entrySet())
			{
				// Granted only where reading the evidence reaches it
				String access = "";
				if (evidence.getValue().toRealPath().equals(evidence.getKey()))
					access = "read";
				requireThat(effectiveAccess(configuration, sandbox, evidence.getKey()), "held").
					withContext(evidence.getKey(), "file").isEqualTo(access);
			}
			requireThat(effectiveAccess(configuration, sandbox, backup), "backup").isEqualTo("");
			requireThat(effectiveAccess(configuration, sandbox, secret), "secret").isEqualTo("");
			requireThat(effectiveAccess(configuration, sandbox, denied), "denied").isEqualTo("deny");
			requireThat(effectiveAccess(configuration, sandbox, report), "report").isEqualTo("read");
			requireThat(sandbox.command(), "command").doesNotContain(backup.toString()).
				doesNotContain(secret.toString());
		}
	}

	/**
	 * Verifies that evidence whose path reaches a file that the session may read through {@code ..} after a symbolic
	 * link gets permission to read that file, although removing {@code ..} with the name before it would name a file that
	 * the caller denies the session or that the launch hides, which gets none.
	 *
	 * @param platform the session's platform
	 * @throws IOException if the fixture cannot be created
	 */
	@Test(dataProvider = "platformsThatHideOrDenyFolders")
	public void grantsEvidenceReachedPastLink(Platform platform) throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path temporary = jvm.temporaryDirectory();
			Path root = cleanup.add(Files.createTempDirectory(temporary, "cat-results-")).toRealPath();
			NestedSessionManager manager = new NestedSessionManager(jvm.fileLocks(), root,
				Clock.systemUTC(), Yielding.fileReplacer());
			NestedSession nestedSession = manager.create("codex");
			manager.snapshotProject(nestedSession);
			Path claudeFolder = cleanup.add(Files.createTempDirectory(temporary, "cat-claude-")).toRealPath();
			Path backup = Files.writeString(Files.createDirectory(claudeFolder.resolve("backups")).resolve("claude.json"),
				"{}");
			Path held = cleanup.add(Files.createTempDirectory(temporary, "cat-held-out-")).toRealPath();
			Path heldReport = Files.writeString(Files.createDirectory(held.resolve("artifacts")).resolve("report.json"),
				"{}");
			// The results folder is denied to the session, so only a grant of the evidence lets it read these files
			Path earlier = root.resolve("codex/earlier");
			Path below = Files.createDirectories(earlier.resolve("below"));
			Path report = Files.writeString(Files.createDirectory(earlier.resolve("artifacts")).resolve("report.json"),
				"{}");
			Path copy = Files.writeString(Files.createDirectory(earlier.resolve("backups")).resolve("claude.json"), "{}");
			Path pastToReport = Files.createSymbolicLink(held.resolve("to-earlier"), below).
				resolve("../artifacts/report.json");
			Path pastToCopy = Files.createSymbolicLink(claudeFolder.resolve("to-earlier"), below).
				resolve("../backups/claude.json");
			Path configuration = nestedSession.directory().resolve("home/config.toml");
			CodexConnectionConfiguration.copy(nestedSession.directory().resolve("missing.toml"), configuration,
				nestedSession.directory().resolve("project"), HarnessDependencyCaches.NONE,
				nestedSession.directory().resolve("tmp"), 0, platform);

			SessionSandbox sandbox = CodexRunner.sessionSandbox(configuration, manager, nestedSession,
				List.of(pastToReport, pastToCopy), List.of(heldReport.getParent()), platform,
				Map.of("PATH", bubblewrapFolder(cleanup, temporary).toString(),
					"CLAUDE_CONFIG_DIR", claudeFolder.toString()), null, CodexRunner.appServerCommand("codex", false));

			requireThat(effectiveAccess(configuration, sandbox, heldReport), "heldReport").isEqualTo("");
			requireThat(effectiveAccess(configuration, sandbox, heldReport.getParent()), "heldArtifacts").
				isEqualTo("deny");
			requireThat(effectiveAccess(configuration, sandbox, backup), "backup").isEqualTo("");
			requireThat(sandbox.command(), "command").doesNotContain(heldReport.toString()).
				doesNotContain(backup.toString());
			// Windows removes ".." before it follows the link, so there the evidence names the files denied above
			if (pastToReport.toRealPath().equals(report))
				requireThat(effectiveAccess(configuration, sandbox, report), "report").isEqualTo("read");
			if (pastToCopy.toRealPath().equals(copy))
				requireThat(effectiveAccess(configuration, sandbox, copy), "copy").isEqualTo("read");
		}
	}

	/**
	 * Verifies that a denial that the caller names through {@code ..} after a symbolic link denies the folder that the
	 * path reaches.
	 *
	 * @param platform the session's platform
	 * @throws IOException if the fixture cannot be created
	 */
	@Test(dataProvider = "platformsThatHideOrDenyFolders")
	public void deniesFolderNamedPastLink(Platform platform) throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path temporary = jvm.temporaryDirectory();
			Path root = cleanup.add(Files.createTempDirectory(temporary, "cat-results-")).toRealPath();
			NestedSessionManager manager = new NestedSessionManager(jvm.fileLocks(), root,
				Clock.systemUTC(), Yielding.fileReplacer());
			NestedSession nestedSession = manager.create("codex");
			manager.snapshotProject(nestedSession);
			Path held = cleanup.add(Files.createTempDirectory(temporary, "cat-held-out-")).toRealPath();
			Path base = cleanup.add(Files.createTempDirectory(temporary, "cat-caller-")).toRealPath();
			Files.createDirectory(base.resolve("private"));
			Path toBase = Files.createSymbolicLink(held.resolve("to-base"), Files.createDirectory(base.resolve("below")));
			// The folder that removing ".." with the link's name names, which Windows reaches through that path
			Files.createDirectory(held.resolve("private"));
			Path pastLink = toBase.resolve("../private");
			Path configuration = nestedSession.directory().resolve("home/config.toml");
			CodexConnectionConfiguration.copy(nestedSession.directory().resolve("missing.toml"), configuration,
				nestedSession.directory().resolve("project"), HarnessDependencyCaches.NONE,
				nestedSession.directory().resolve("tmp"), 0, platform);

			SessionSandbox sandbox = CodexRunner.sessionSandbox(configuration, manager, nestedSession, List.of(),
				List.of(pastLink), platform, Map.of("PATH", bubblewrapFolder(cleanup, temporary).toString()), null,
				CodexRunner.appServerCommand("codex", false));

			requireThat(effectiveAccess(configuration, sandbox, pastLink.toRealPath()), "reached").isEqualTo("deny");
		}
	}

	/**
	 * Returns a platform of each kind of sandbox with the way in which its sandbox denies reads.
	 *
	 * @return one row per platform
	 */
	@DataProvider
	public Object[][] platformsAndTheirReadDenials()
	{
		return new Object[][]
		{
			{Platform.LINUX_X64, ReadDenials.WHOLE_FOLDERS},
			{Platform.MACOS_ARM64, ReadDenials.WHOLE_FOLDERS},
			{Platform.WINDOWS_X64, ReadDenials.BESIDE_THE_CHAIN}
		};
	}

	/**
	 * Verifies that a session that its caller denies reading its own project is denied the project's Git folder and Git
	 * settings as well, while a session that its caller denies another folder writes its Git folder and reads its Git
	 * settings.
	 *
	 * @param platform the session's platform
	 * @throws IOException if the fixture cannot be created
	 */
	@Test(dataProvider = "platformsThatHideOrDenyFolders")
	public void deniesGitOfDeniedProject(Platform platform) throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path temporary = jvm.temporaryDirectory();
			Path root = cleanup.add(Files.createTempDirectory(temporary, "cat-results-")).toRealPath();
			NestedSessionManager manager = new NestedSessionManager(jvm.fileLocks(), root,
				Clock.systemUTC(), Yielding.fileReplacer());
			NestedSession nestedSession = manager.create("codex");
			manager.snapshotProject(nestedSession);
			Path project = nestedSession.directory().resolve("project");
			Path git = Files.createDirectories(project.resolve(".git"));
			Path gitConfiguration = Files.writeString(git.resolve("config"), "[core]");
			Path gitHooks = Files.createDirectory(git.resolve("hooks"));
			Path other = cleanup.add(Files.createTempDirectory(temporary, "cat-other-")).toRealPath();
			Map<String, String> environment = Map.of("PATH", bubblewrapFolder(cleanup, temporary).toString());
			Path deniedProject = nestedSession.directory().resolve("home/denied-project.toml");
			Path deniedOther = nestedSession.directory().resolve("home/denied-other.toml");
			for (Path configuration : List.of(deniedProject, deniedOther))
			{
				CodexConnectionConfiguration.copy(nestedSession.directory().resolve("missing.toml"), configuration,
					project, HarnessDependencyCaches.NONE, nestedSession.directory().resolve("tmp"), 0, platform);
			}

			SessionSandbox withoutProject = CodexRunner.sessionSandbox(deniedProject, manager, nestedSession, List.of(),
				List.of(project), platform, environment, null, CodexRunner.appServerCommand("codex", false));
			SessionSandbox withoutOther = CodexRunner.sessionSandbox(deniedOther, manager, nestedSession, List.of(),
				List.of(other), platform, environment, null, CodexRunner.appServerCommand("codex", false));

			for (Path path : List.of(project, git, gitConfiguration, gitHooks))
			{
				requireThat(effectiveAccess(deniedProject, withoutProject, path), "access").withContext(path, "path").
					isEqualTo("deny");
			}
			requireThat(effectiveAccess(deniedOther, withoutOther, git), "git").isEqualTo("write");
			requireThat(effectiveAccess(deniedOther, withoutOther, gitConfiguration), "gitConfiguration").
				isEqualTo("read");
			requireThat(effectiveAccess(deniedOther, withoutOther, gitHooks), "gitHooks").isEqualTo("read");
		}
	}

	/**
	 * Verifies that a link of the session's project that leads to a folder that the caller denies the session reading,
	 * or into such a folder, grants the session nothing, while a link to a folder outside them grants that folder.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void grantsNoLinkIntoDeniedFolder() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path temporary = jvm.temporaryDirectory();
			Path root = cleanup.add(Files.createTempDirectory(temporary, "cat-results-"));
			Path base = cleanup.add(Files.createTempDirectory(temporary, "cat-link-source-")).toRealPath();
			Path denied = Files.createDirectory(base.resolve("private"));
			Files.createDirectories(base.resolve("held/inner"));
			Path shared = Files.createDirectory(base.resolve("shared"));
			Path source = Files.createDirectory(base.resolve("project"));
			Files.createSymbolicLink(source.resolve("private"), Path.of("../private"));
			Files.createSymbolicLink(source.resolve("inner"), Path.of("../held/inner"));
			Files.createSymbolicLink(source.resolve("shared"), Path.of("../shared"));
			NestedSessionManager manager = new NestedSessionManager(jvm.fileLocks(), root,
				Clock.systemUTC(), Yielding.fileReplacer());
			NestedSession nestedSession = manager.create("codex");
			manager.copyProject(source, nestedSession);

			List<Path> granted = CodexRunner.grantedLinkTargets(manager, nestedSession,
				List.of(denied, base.resolve("held")), CatDenials.NONE, List.of(), Platform.LINUX_X64, Map.of(), null,
				ParentPolicy.UNSANDBOXED, null);

			requireThat(granted, "granted").containsExactly(List.of(shared));
		}
	}

	/**
	 * Creates a folder that holds an empty executable named {@code bwrap}, so that a session finds bubblewrap on its
	 * {@code PATH}.
	 *
	 * @param cleanup   the scope that removes the folder
	 * @param temporary the folder to create it in
	 * @return the folder
	 * @throws IOException if the folder or the file cannot be created
	 */
	private static Path bubblewrapFolder(TemporaryDirectories cleanup, Path temporary) throws IOException
	{
		Path folder = cleanup.add(Files.createTempDirectory(temporary, "cat-bin-"));
		Path bubblewrap = Files.writeString(folder.resolve("bwrap"), "");
		requireThat(bubblewrap.toFile().setExecutable(true), "setExecutable").isTrue();
		return folder;
	}

	/**
	 * Returns the access that a session's thread has to a path that a profile names: that of the first profile that
	 * names it, from the thread's profile through the profiles that it extends.
	 *
	 * @param configuration the session's Codex configuration
	 * @param sandbox       the session's sandbox
	 * @param path          a real path
	 * @return {@code read}, {@code write} or {@code deny}, or an empty string if no profile names the path
	 * @throws IOException if the configuration cannot be read
	 */
	private static String effectiveAccess(Path configuration, SessionSandbox sandbox, Path path) throws IOException
	{
		JsonNode permissions = TomlMapper.builder().build().readTree(Files.readString(configuration)).
			path("permissions");
		for (String name = sandbox.profile(); !name.startsWith(":") && !name.isEmpty();
			name = permissions.path(name).path("extends").stringValue(""))
		{
			String access = permissions.path(name).path("filesystem").path(path.toString()).stringValue("");
			if (!access.isEmpty())
				return access;
		}
		return "";
	}

	/**
	 * Verifies that on Linux a session whose project links to a file outside it, and whose policy lets its commands
	 * write nowhere there, reads that real file without writing it, although a directory that CAT hides for its own
	 * purposes holds it: the permission profile grants it as read-only and never as writable, and the bubblewrap around
	 * the app-server mounts it back read-only, never writable, inside the directory that it hides.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void readsLinkTargetsWhenPolicyWritesNone() throws IOException
	{
		LinkTargetSandbox result = linkTargetSandbox(false, false);
		requireThat(result.command.subList(result.mount - 1, result.mount + 2), "readOnlyMount").
			isEqualTo(List.of("--ro-bind", result.target.toString(), result.target.toString()));
		requireThat(result.command.subList(result.mount + 2, result.command.size()).contains(result.target.toString()),
			"otherMount").isFalse();
		requireThat(result.reads, "reads").contains(result.target);
		for (Path write : result.writes)
			requireThat(result.target.startsWith(write) || write.startsWith(result.target), "writes").isFalse();
	}

	/**
	 * Verifies that on Linux a session whose project links to a file outside it writes that real file as its caller
	 * may: the bubblewrap around the app-server mounts it writable inside the directory that CAT hides.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void writesLinkTargetsWhenPolicyWritesThem() throws IOException
	{
		LinkTargetSandbox result = linkTargetSandbox(true, false);
		requireThat(result.command.subList(result.mount - 1, result.mount + 2), "writableMount").
			isEqualTo(List.of("--bind", result.target.toString(), result.target.toString()));
		requireThat(result.command.subList(result.mount + 2, result.command.size()).contains(result.target.toString()),
			"otherMount").isFalse();
	}

	/**
	 * Verifies that on Linux a session whose project links to a file outside it that the caller's policy lets it
	 * write, but that the policy denies writing, reads that real file without writing it, as a campaign's copy of a file
	 * that it cannot edit stays read-only.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void readsLinkTargetsThatPolicyDeniesWriting() throws IOException
	{
		LinkTargetSandbox result = linkTargetSandbox(true, true);
		requireThat(result.command.subList(result.mount - 1, result.mount + 2), "readOnlyMount").
			isEqualTo(List.of("--ro-bind", result.target.toString(), result.target.toString()));
		requireThat(result.reads, "reads").contains(result.target);
		for (Path write : result.writes)
			requireThat(result.target.startsWith(write) || write.startsWith(result.target), "writes").isFalse();
	}

	/**
	 * Prepares the sandbox of a session whose project links to a file outside it that a directory holds which CAT hides
	 * from the session for its own purposes.
	 *
	 * @param withPolicy  {@code true} to pass a policy whose write roots hold the file
	 * @param denyWriting {@code true} if that policy denies writing the file
	 * @return what the sandbox mounts and grants
	 * @throws IOException if the fixture cannot be created
	 */
	private static LinkTargetSandbox linkTargetSandbox(boolean withPolicy, boolean denyWriting) throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path temporary = jvm.temporaryDirectory();
			Path root = cleanup.add(Files.createTempDirectory(temporary, "cat-results-"));
			Path base = cleanup.add(Files.createTempDirectory(temporary, "cat-link-source-")).toRealPath();
			Files.writeString(base.resolve("notes.md"), "notes");
			Path source = Files.createDirectories(base.resolve("project"));
			Files.createSymbolicLink(source.resolve("notes.md"), Path.of("../notes.md"));
			NestedSessionManager manager = new NestedSessionManager(jvm.fileLocks(), root,
				Clock.systemUTC(), Yielding.fileReplacer());
			NestedSession nestedSession = manager.create("codex");
			manager.copyProject(source, nestedSession);
			manager.snapshotProject(nestedSession);
			manager.create("codex");
			Path bin = cleanup.add(Files.createTempDirectory(temporary, "cat-bin-"));
			Path bwrap = Files.writeString(bin.resolve("bwrap"), "");
			requireThat(bwrap.toFile().setExecutable(true), "setExecutable").isTrue();
			Path configuration = nestedSession.directory().resolve("home/config.toml");
			CodexConnectionConfiguration.copy(nestedSession.directory().resolve("missing.toml"), configuration,
				nestedSession.directory().resolve("project"));
			Path target = base.resolve("notes.md").toRealPath();
			requireThat(NestedSessionManager.outsideLinkTargets(nestedSession.directory().resolve("project")),
				"outsideTargets").isEqualTo(List.of(target));

			ChildPolicy policy = null;
			if (withPolicy)
			{
				List<Path> writeDenials = List.of();
				if (denyWriting)
					writeDenials = List.of(target);
				policy = new ChildPolicy(List.of(nestedSession.directory().toRealPath(), base), writeDenials, List.of(),
					List.of(), Set.of(), false);
			}
			SessionSandbox sandbox = CodexRunner.sessionSandbox(configuration, manager, nestedSession, List.of(),
				List.of(base), new CatDenials(List.of(base), List.of()), List.of(),
				Platform.LINUX_X64, Map.of("PATH", bin.toString()), null,
				CodexRunner.appServerCommand("codex", false), policy, ReadDenials.WHOLE_FOLDERS, null);

			List<String> command = sandbox.command();
			requireThat(command.get(0), "bubblewrap").isEqualTo(bwrap.toAbsolutePath().normalize().toString());
			int mount = command.indexOf(target.toString());
			requireThat(mount, "mount").isGreaterThan(0);
			JsonNode permissions = TomlMapper.builder().build().readTree(Files.readString(configuration)).
				path("permissions");
			Set<Path> reads = new HashSet<>();
			Set<Path> writes = new HashSet<>();
			// A profile has the entries of the profiles that it extends
			for (String profile = sandbox.profile(); permissions.has(profile);
				profile = permissions.path(profile).path("extends").stringValue(""))
			{
				JsonNode filesystem = permissions.path(profile).path("filesystem");
				for (String path : filesystem.propertyNames())
				{
					if (path.startsWith(":") || Files.notExists(Path.of(path)))
						continue;
					Path real = Path.of(path).toRealPath();
					switch (filesystem.get(path).stringValue())
					{
						case "read" -> reads.add(real);
						case "write" -> writes.add(real);
						default ->
						{
						}
					}
				}
			}
			return new LinkTargetSandbox(target, command, mount, reads, writes);
		}
	}

	/**
	 * The sandbox that {@link #linkTargetSandbox(boolean, boolean)} prepares.
	 *
	 * @param target  the real file that the session's project links to
	 * @param command the app-server's command
	 * @param mount   the index of the file in the command
	 * @param reads   the paths that the thread's profile grants for reading
	 * @param writes  the paths that the thread's profile grants for writing
	 */
	private record LinkTargetSandbox(Path target, List<String> command, int mount, Set<Path> reads, Set<Path> writes)
	{
	}

	/**
	 * Verifies that on Linux a session that the caller denies nothing, started without bubblewrap on the caller's
	 * {@code PATH}, still runs under a permission profile that denies a path: the results folder. On stock
	 * ubuntu-24.04, Codex 0.160.0 fails to start the thread of such a session with {@code bwrap: loopback: Failed
	 * RTM_NEWADDR}, which the runner refuses, whereas a session without a denied path would start and fail every
	 * command with {@code bwrap: setting up uid map: Permission denied}.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void deniesResultsFolderWithoutCallerDenials() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path temporary = jvm.temporaryDirectory();
			Path root = cleanup.add(Files.createTempDirectory(temporary, "cat-results-"));
			NestedSessionManager manager = new NestedSessionManager(jvm.fileLocks(), root,
				Clock.systemUTC(), Yielding.fileReplacer());
			NestedSession nestedSession = manager.create("codex");
			manager.snapshotProject(nestedSession);
			Path bin = cleanup.add(Files.createTempDirectory(temporary, "cat-bin-"));
			Path configuration = nestedSession.directory().resolve("home/config.toml");
			CodexConnectionConfiguration.copy(nestedSession.directory().resolve("missing.toml"), configuration,
				nestedSession.directory().resolve("project"));

			SessionSandbox sandbox = CodexRunner.sessionSandbox(configuration, manager, nestedSession, List.of(), List.of(),
				Platform.LINUX_X64, Map.of("PATH", bin.toString()), null, CodexRunner.appServerCommand("codex", false));

			JsonNode denied = TomlMapper.builder().build().readTree(Files.readString(configuration)).
				path("permissions").path(sandbox.profile()).path("filesystem");
			requireThat(denied.path(root.toRealPath().toString()).stringValue(""), "access").isEqualTo("deny");
		}
	}

	/**
	 * Verifies that on macOS and Windows a session that reads evidence under the results folder starts without
	 * bubblewrap on the caller's {@code PATH}, as before: its app-server command is not wrapped, and its permission
	 * profile lets it read the evidence while it denies the whole results folder.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void startsEvaluatorWithoutBubblewrapOffLinux() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path temporary = jvm.temporaryDirectory();
			Path root = cleanup.add(Files.createTempDirectory(temporary, "cat-results-"));
			NestedSessionManager manager = new NestedSessionManager(jvm.fileLocks(), root,
				Clock.systemUTC(), Yielding.fileReplacer());
			NestedSession nestedSession = manager.create("codex");
			manager.snapshotProject(nestedSession);
			NestedSession trial = manager.create("codex");
			Path evidence = Files.createDirectories(trial.directory().resolve("artifacts"));
			Path bin = cleanup.add(Files.createTempDirectory(temporary, "cat-bin-"));
			List<String> appServer = CodexRunner.appServerCommand("codex", false);

			for (Platform platform : List.of(Platform.MACOS_ARM64, Platform.WINDOWS_X64))
			{
				Path configuration = nestedSession.directory().resolve("home/config-" + platform.id() + ".toml");
				CodexConnectionConfiguration.copy(nestedSession.directory().resolve("missing.toml"), configuration,
					nestedSession.directory().resolve("project"));

				SessionSandbox sandbox = CodexRunner.sessionSandbox(configuration, manager, nestedSession, List.of(evidence),
					List.of(), platform, Map.of("PATH", bin.toString()), null, appServer);

				requireThat(sandbox.command(), platform + ".command").isEqualTo(appServer);
				JsonNode filesystem = TomlMapper.builder().build().readTree(Files.readString(configuration)).
					path("permissions").path(sandbox.profile()).path("filesystem");
				requireThat(filesystem.path(root.toRealPath().toString()).stringValue(""), platform + ".root").
					isEqualTo("deny");
			}
		}
	}

	/**
	 * Verifies that on Linux a session that reads no evidence under the results folder is denied the whole results
	 * folder as one path, besides the Codex session logs in its Codex folder and the paths that the caller denies, but
	 * not its own configuration there. The sandbox keeps the session's project and home writable inside the denied
	 * root, so the session reads them while every other nested session, including one that starts later, and the
	 * workspaces stay hidden. The session log directory exists so that the sandbox can deny it.
	 *
	 * @throws IOException if the nested session cannot be created
	 */
	@Test
	public void deniesResultsFolderOnLinux() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path temporary = jvm.temporaryDirectory().toRealPath();
			Path root = cleanup.add(Files.createTempDirectory(temporary, "cat-results-"));
			NestedSessionManager manager = new NestedSessionManager(jvm.fileLocks(), root,
				Clock.systemUTC(), Yielding.fileReplacer());
			NestedSession nestedSession = manager.create("codex");
			Path directory = nestedSession.directory();
			manager.snapshotProject(nestedSession);
			Files.createDirectories(directory.resolve("home/.codex"));
			Files.writeString(directory.resolve("home/.codex/config.toml"), "");
			manager.create("codex");
			Files.createDirectories(root.resolve("workspaces"));
			Path heldOut = cleanup.add(Files.createTempDirectory(temporary, "cat-held-out-"));

			List<Path> deniedReads = CodexRunner.sessionDeniedReads(manager, nestedSession, List.of(), List.of(heldOut),
				Platform.LINUX_X64, Map.of());

			requireThat(Set.copyOf(deniedReads), "deniedReads").isEqualTo(Set.of(heldOut, root,
				directory.resolve("home/.codex/sessions")));
			requireThat(Files.isDirectory(directory.resolve("home/.codex/sessions")), "sessionLogsExist").isTrue();
		}
	}

	/**
	 * Verifies that the commands of a session that may request sessions are not denied the directory where Codex logs
	 * the session's events, so that the prompt optimizer's {@code run} command, which its host session runs and which
	 * reads the session's rollout there to learn that the user interrupted the session's turn, finds the rollout
	 * instead of failing with an access denial. The session is denied only the results folder and the caller's paths.
	 *
	 * @throws IOException if the nested session cannot be created
	 */
	@Test
	public void readableRolloutWhenRequestsAllowed() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path temporary = jvm.temporaryDirectory().toRealPath();
			Path root = cleanup.add(Files.createTempDirectory(temporary, "cat-results-"));
			NestedSessionManager manager = new NestedSessionManager(jvm.fileLocks(), root,
				Clock.systemUTC(), Yielding.fileReplacer());
			NestedSession nestedSession = manager.create("codex");
			Path heldOut = cleanup.add(Files.createTempDirectory(temporary, "cat-held-out-"));
			SessionRequestAccess requestAccess = SessionRequestAccess.allowing(nestedSession, root.resolve("artifact"), 1,
				Platform.LINUX_X64, SessionRequestAccess.Shell.POSIX).orElseThrow();

			List<Path> deniedReads = CodexRunner.sessionDeniedReads(manager, nestedSession, List.of(), List.of(heldOut),
				Platform.LINUX_X64, Map.of(), requestAccess);

			requireThat(Set.copyOf(deniedReads), "deniedReads").isEqualTo(Set.of(heldOut, root));
		}
	}

	/**
	 * Verifies that a session that may request no session stays denied the directory where Codex logs its events,
	 * because the session under test must not read the record of its own nested session, and no command of it starts a
	 * session that would need to read the log.
	 *
	 * @throws IOException if the nested session cannot be created
	 */
	@Test
	public void deniedRolloutWhenNoRequestsAllowed() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path temporary = jvm.temporaryDirectory().toRealPath();
			Path root = cleanup.add(Files.createTempDirectory(temporary, "cat-results-"));
			NestedSessionManager manager = new NestedSessionManager(jvm.fileLocks(), root,
				Clock.systemUTC(), Yielding.fileReplacer());
			NestedSession nestedSession = manager.create("codex");
			Path heldOut = cleanup.add(Files.createTempDirectory(temporary, "cat-held-out-"));
			SessionRequestAccess requestAccess = SessionRequestAccess.allowing(nestedSession, root.resolve("artifact"), 0,
				Platform.LINUX_X64, SessionRequestAccess.Shell.POSIX).orElseThrow();

			List<Path> deniedReads = CodexRunner.sessionDeniedReads(manager, nestedSession, List.of(), List.of(heldOut),
				Platform.LINUX_X64, Map.of(), requestAccess);

			requireThat(Set.copyOf(deniedReads), "deniedReads").isEqualTo(Set.of(heldOut, root,
				nestedSession.directory().resolve("home/.codex/sessions")));
		}
	}

	/**
	 * Verifies that a session that a Codex session requests may read, but not write, the CAT version that Codex
	 * installed in the requesting session's home, such as a launcher that the request's prompt names, while its
	 * permission profile still denies it the rest of the requesting nested session, such as that session's login.
	 *
	 * @throws IOException if the nested sessions cannot be created
	 */
	@Test
	public void readsPluginOfRequestingSession() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "cat-requester-plugin-")).
				toRealPath();
			Path artifact = root.resolve("artifact");
			Path results = root.resolve("results");
			NestedSessionManager firstManager = new NestedSessionManager(jvm.fileLocks(), results, Clock.systemUTC(),
				Yielding.fileReplacer());
			NestedSession first = firstManager.create("codex");
			SessionRequestAccess firstAccess = SessionRequestAccess.allowing(first, artifact, 1, Platform.current(),
				SessionRequestAccess.Shell.POSIX).orElseThrow();
			Path firstHome = Files.createDirectories(first.directory().resolve("home"));
			Files.writeString(firstHome.resolve("config.toml"), """
				[plugins."cat@cat"]
				enabled = true
				""");
			Path version = firstHome.resolve("plugins/cache/cat/cat/1.0+b0123456789ab");
			Files.writeString(Files.createDirectories(version.resolve(".codex-plugin")).resolve("plugin.json"),
				"{\"name\": \"cat\"}\n");
			Path launcher = Files.writeString(Files.createDirectories(version.resolve("bin")).
				resolve("prompt-optimizer"), "launcher");
			Path login = Files.writeString(firstHome.resolve("auth.json"), "{}");
			NestedSessionManager nestedManager = new NestedSessionManager(jvm.fileLocks(),
				firstAccess.requestedResultsFolder(1), Clock.systemUTC(), Yielding.fileReplacer());
			NestedSession nested = nestedManager.create("codex");
			SessionRequestAccess nestedAccess = SessionRequestAccess.allowing(nested, artifact, 0, Platform.current(),
				SessionRequestAccess.Shell.POSIX).orElseThrow();
			Path configuration = nested.directory().resolve("home/config.toml");
			CodexConnectionConfiguration.copy(nested.directory().resolve("missing.toml"), configuration,
				nested.directory().resolve("project"));

			String profile = CodexRunner.addSessionProfile(configuration, nestedManager, nested, List.of(),
				SessionRequestBroker.resultsDenials(results, CodexRunner.installedCat(firstHome)), Platform.current(),
				Map.of(), nestedAccess);

			JsonNode permissions = TomlMapper.builder().build().readTree(Files.readString(configuration)).
				path("permissions");
			List<Path> denials = new ArrayList<>();
			List<Path> writes = new ArrayList<>();
			// A profile has the entries of the profiles that it extends
			for (String name = profile; permissions.has(name);
				name = permissions.path(name).path("extends").stringValue(""))
			{
				JsonNode filesystem = permissions.path(name).path("filesystem");
				for (String path : filesystem.propertyNames())
				{
					if (path.startsWith(":"))
						continue;
					switch (filesystem.get(path).stringValue())
					{
						case "deny" -> denials.add(Path.of(path));
						case "write" -> writes.add(Path.of(path));
						default ->
						{
						}
					}
				}
			}
			for (Path path : denials)
				requireThat(launcher.startsWith(path), "launcher.startsWith(" + path + ")").isFalse();
			for (Path path : writes)
				requireThat(launcher.startsWith(path), "launcher.startsWith(" + path + ")").isFalse();
			requireThat(denials.stream().anyMatch(login::startsWith), "loginDenied").isTrue();
		}
	}

	/**
	 * Verifies that a Codex session on Linux that a Codex session requests, where the {@code PATH} has bubblewrap, is
	 * denied the requesting session's results folder as one path, which its app-server's bubblewrap hides, and sees the
	 * CAT version that Codex installed in the requesting session's home through a read-only mount, so that Codex's
	 * sandbox helper does not bind-mount over each file of the folder, which the requesting session's runner replaces
	 * while the session starts.
	 *
	 * @throws IOException if the nested sessions cannot be created
	 */
	@Test
	public void deniedResultsFolderAsOnePath() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "cat-requester-plugin-")).
				toRealPath();
			Path artifact = root.resolve("artifact");
			Path results = root.resolve("results");
			NestedSessionManager firstManager = new NestedSessionManager(jvm.fileLocks(), results, Clock.systemUTC(),
				Yielding.fileReplacer());
			NestedSession first = firstManager.create("codex");
			SessionRequestAccess firstAccess = SessionRequestAccess.allowing(first, artifact, 1, Platform.LINUX_X64,
				SessionRequestAccess.Shell.POSIX).orElseThrow();
			Path firstHome = Files.createDirectories(first.directory().resolve("home"));
			Files.writeString(firstHome.resolve("config.toml"), """
				[plugins."cat@cat"]
				enabled = true
				""");
			Path version = firstHome.resolve("plugins/cache/cat/cat/1.0+b0123456789ab");
			Files.writeString(Files.createDirectories(version.resolve(".codex-plugin")).resolve("plugin.json"),
				"{\"name\": \"cat\"}\n");
			Files.writeString(Files.createDirectories(version.resolve("bin")).resolve("prompt-optimizer"), "launcher");
			Path login = Files.writeString(firstHome.resolve("auth.json"), "{}");
			Path plugin = CodexRunner.installedCat(firstHome);
			Path bin = Files.createDirectories(root.resolve("bin"));
			Path bwrap = Files.writeString(bin.resolve("bwrap"), "");
			requireThat(bwrap.toFile().setExecutable(true), "setExecutable").isTrue();
			Map<String, String> environment = Map.of("PATH", bin.toString());
			NestedSessionManager nestedManager = new NestedSessionManager(jvm.fileLocks(),
				firstAccess.requestedResultsFolder(1), Clock.systemUTC(), Yielding.fileReplacer());
			NestedSession nested = nestedManager.create("codex");
			SessionRequestAccess nestedAccess = SessionRequestAccess.allowing(nested, artifact, 0, Platform.LINUX_X64,
				SessionRequestAccess.Shell.POSIX).orElseThrow();
			Path configuration = nested.directory().resolve("home/config.toml");
			CodexConnectionConfiguration.copy(nested.directory().resolve("missing.toml"), configuration,
				nested.directory().resolve("project"));
			SessionRequestBroker.ResultsAccess access = SessionRequestBroker.resultsAccess(results, plugin, "codex",
				Platform.LINUX_X64, environment);

			SessionSandbox sandbox = CodexRunner.sessionSandbox(configuration, nestedManager, nested,
				access.readOnlyEvidence(), access.deniedReads(),
				new CatDenials(access.deniedReads(), access.deniedReads()), List.of(), Platform.LINUX_X64, environment,
				nestedAccess, CodexRunner.appServerCommand("codex", false), null, ReadDenials.WHOLE_FOLDERS, null);

			List<String> command = sandbox.command();
			int separator = command.indexOf("--");
			requireThat(separator, "separator").isPositive();
			List<String> mounts = command.subList(0, separator);
			requireThat(mounts, "mounts").containsAll(List.of("--tmpfs", results.toString()));
			requireThat(mounts.indexOf(results.toString()) - mounts.indexOf("--tmpfs"), "tmpfsDestination").isEqualTo(1);
			boolean pluginReadOnly = false;
			for (int index = 0; index + 2 < separator; ++index)
			{
				if (mounts.get(index).equals("--ro-bind") && mounts.get(index + 1).equals(plugin.toString()) &&
					mounts.get(index + 2).equals(plugin.toString()))
				{
					pluginReadOnly = true;
				}
			}
			requireThat(pluginReadOnly, "pluginReadOnly").isTrue();
			requireThat(mounts, "mounts").doesNotContain(login.toString());
			JsonNode permissions = TomlMapper.builder().build().readTree(Files.readString(configuration)).
				path("permissions");
			for (String name = sandbox.profile(); permissions.has(name);
				name = permissions.path(name).path("extends").stringValue(""))
			{
				JsonNode filesystem = permissions.path(name).path("filesystem");
				for (String path : filesystem.propertyNames())
				{
					// The bubblewrap around the app-server hides the results folder, so the profile denies none of its
					// files but the session's own, such as its log of events
					if (filesystem.get(path).stringValue().equals("deny") && !Path.of(path).startsWith(nested.directory()))
						requireThat(path.startsWith(results.toString()), "deniedInsideResults").withContext(path, "path").
							isFalse();
				}
			}
		}
	}

	/**
	 * Verifies that a session's developer instructions first tell the model that the denied reads under the results
	 * folder do not cover its project or home, then give the agent's contract, if any. Codex lists the results folder
	 * among the denied reads, and without that note models answered that their own project was denied without trying to
	 * read it.
	 */
	@Test
	public void developerNoteExemptsProject()
	{
		Path root = Path.of("/results");
		Path project = Path.of("/results/codex/session-1/project");
		Path home = Path.of("/results/codex/session-1/home");
		String note = "The denied reads protect other sessions' projects in " + root + ". They do not apply to your " +
			"project " + project + ", your working directory, or to anything under it, nor to " + home + ": you have " +
			"full read and write access to both. Your project's files are not in your context; read one with a shell " +
			"command whenever a task needs it.";

		requireThat(CodexRunner.developerInstructions(root, project, home, ""), "withoutAgent").isEqualTo(note);
		requireThat(CodexRunner.developerInstructions(root, project, home, "Review the plan."), "withAgent").
			isEqualTo(note + "\n\nReview the plan.");
	}

	/**
	 * Verifies that the developer instructions of a session, which are the same whether or not it may request
	 * sessions, hold the note on denied reads and the agent's contract and no instructions on requesting a session,
	 * which the session reads in CAT's rules instead.
	 */
	@Test
	public void developerNoteAddsNoRequestInstructions()
	{
		// Requirement: R-I9
		Path root = Path.of("/results");
		Path project = Path.of("/results/codex/session-1/project");
		Path home = Path.of("/results/codex/session-1/home");

		requireThat(CodexRunner.developerInstructions(root, project, home, "Review the plan."), "instructions").
			doesNotContain("request-session").doesNotContain("CAT_REQUEST_SESSION").
			doesNotContain("--session-requests").
			endsWith("\n\nReview the plan.");
	}

	/**
	 * Verifies that on macOS and Windows a session is denied the whole results folder as one path, besides the Codex
	 * session logs and the login copy in its Codex folder and the paths that the caller denies. Their sandboxes keep
	 * the session's project and home readable and writable inside the denied root.
	 *
	 * @throws IOException if the nested session cannot be created
	 */
	@Test
	public void deniesResultsFolderOutsideLinux() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path temporary = jvm.temporaryDirectory().toRealPath();
			Path root = cleanup.add(Files.createTempDirectory(temporary, "cat-results-"));
			NestedSessionManager manager = new NestedSessionManager(jvm.fileLocks(), root,
				Clock.systemUTC(), Yielding.fileReplacer());
			NestedSession nestedSession = manager.create("codex");
			Path directory = nestedSession.directory();
			manager.snapshotProject(nestedSession);
			Files.writeString(Files.createDirectories(directory.resolve("home/.codex")).resolve("auth.json"), "{}");
			manager.create("codex");
			Files.createDirectories(root.resolve("workspaces"));
			Path heldOut = cleanup.add(Files.createTempDirectory(temporary, "cat-held-out-"));

			for (Platform platform : List.of(Platform.MACOS_ARM64, Platform.WINDOWS_X64))
			{
				List<Path> deniedReads = CodexRunner.sessionDeniedReads(manager, nestedSession, List.of(), List.of(heldOut),
					platform, Map.of());

				requireThat(Set.copyOf(deniedReads), platform + ".deniedReads").isEqualTo(Set.of(heldOut, root,
					directory.resolve("home/.codex/sessions"), directory.resolve("home/.codex/auth.json")));
			}
		}
	}

	/**
	 * Verifies that on macOS and Windows a session that validates evidence under the results folder is still denied the
	 * whole results folder as one path, because their sandboxes keep a read-only allowance readable inside a denied
	 * root.
	 *
	 * @throws IOException if the nested session cannot be created
	 */
	@Test
	public void deniesResultsBesideEvidenceOutsideLinux() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path temporary = jvm.temporaryDirectory().toRealPath();
			Path root = cleanup.add(Files.createTempDirectory(temporary, "cat-results-"));
			NestedSessionManager manager = new NestedSessionManager(jvm.fileLocks(), root,
				Clock.systemUTC(), Yielding.fileReplacer());
			NestedSession nestedSession = manager.create("codex");
			Path directory = nestedSession.directory();
			manager.snapshotProject(nestedSession);
			NestedSession evidence = manager.create("codex");
			Path evidenceArtifacts = Files.createDirectories(evidence.directory().resolve("artifacts"));
			Path heldOut = cleanup.add(Files.createTempDirectory(temporary, "cat-held-out-"));

			for (Platform platform : List.of(Platform.MACOS_X64, Platform.WINDOWS_ARM64))
			{
				List<Path> deniedReads = CodexRunner.sessionDeniedReads(manager, nestedSession, List.of(evidenceArtifacts),
					List.of(heldOut), platform, Map.of());

				requireThat(Set.copyOf(deniedReads), platform + ".deniedReads").isEqualTo(Set.of(heldOut, root,
					directory.resolve("home/.codex/sessions")));
			}
		}
	}

	/**
	 * Verifies that on Linux a session that validates evidence under the results folder is denied each other nested
	 * session by its own path rather than the whole root, because the sandbox would hide read-only evidence inside a
	 * denied root. The session can still read its project, the rest of its home, except the login copy in its Codex
	 * folder, and the evidence that it validates.
	 *
	 * @throws IOException if the nested session cannot be created
	 */
	@Test
	public void deniesEachSessionBesideEvidenceInRoot() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path temporary = jvm.temporaryDirectory().toRealPath();
			Path root = cleanup.add(Files.createTempDirectory(temporary, "cat-results-"));
			NestedSessionManager manager = new NestedSessionManager(jvm.fileLocks(), root,
				Clock.systemUTC(), Yielding.fileReplacer());
			NestedSession nestedSession = manager.create("codex");
			Path directory = nestedSession.directory();
			manager.snapshotProject(nestedSession);
			Files.writeString(Files.createDirectories(directory.resolve("home/.codex")).resolve("auth.json"), "{}");
			NestedSession other = manager.create("codex");
			NestedSession evidence = manager.create("codex");
			Path evidenceArtifacts = Files.createDirectories(evidence.directory().resolve("artifacts"));
			Path workspaces = Files.createDirectories(root.resolve("workspaces"));
			Path heldOut = cleanup.add(Files.createTempDirectory(temporary, "cat-held-out-"));

			List<Path> deniedReads = CodexRunner.sessionDeniedReads(manager, nestedSession, List.of(evidenceArtifacts),
				List.of(heldOut), Platform.LINUX_X64, Map.of());

			requireThat(Set.copyOf(deniedReads), "deniedReads").isEqualTo(Set.of(heldOut,
				directory.resolve("artifacts"), directory.resolve("control"), directory.resolve(".lock"),
				directory.resolve("initial-project"), directory.resolve("home/.codex/sessions"),
				directory.resolve("home/.codex/auth.json"), other.directory(), evidence.directory().resolve("project"),
				evidence.directory().resolve("home"), evidence.directory().resolve("control"),
				evidence.directory().resolve(".lock"), workspaces));
		}
	}

	/**
	 * Verifies that on Linux a session that validates evidence inside a project that the caller denies is denied each
	 * other file and directory of that project by its own path, each path once, because the sandbox would hide
	 * read-only evidence inside a denied directory. On macOS and Windows the session is denied the whole project, which
	 * holds the results folder, because their sandboxes keep the session's project, home and evidence readable inside
	 * it.
	 *
	 * @throws IOException if the nested session cannot be created
	 */
	@Test
	public void deniesProjectBesideEvidence() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path temporary = jvm.temporaryDirectory().toRealPath();
			Path project = cleanup.add(Files.createTempDirectory(temporary, "cat-user-project-"));
			Path instructions = Files.writeString(project.resolve("AGENTS.md"), "Follow the handbook.");
			Path documents = Files.createDirectories(project.resolve("docs"));
			Path session = Files.createDirectories(project.resolve(".cat/sessions/session-1"));
			Path otherSession = Files.createDirectories(project.resolve(".cat/sessions/session-2"));
			Path campaigns = Files.createDirectories(session.resolve("campaigns"));
			Path root = Files.createDirectories(session.resolve("optimizer-nested-sessions/codex"));
			Path heldOutRoot = Files.createDirectories(session.resolve("optimizer-nested-sessions/codex-held_out"));
			NestedSessionManager manager = new NestedSessionManager(jvm.fileLocks(), root,
				Clock.systemUTC(), Yielding.fileReplacer());
			NestedSession nestedSession = manager.create("codex");
			Path directory = nestedSession.directory();
			manager.snapshotProject(nestedSession);
			NestedSession evidence = manager.create("codex");
			Path evidenceArtifacts = Files.createDirectories(evidence.directory().resolve("artifacts"));

			List<Path> deniedReads = CodexRunner.sessionDeniedReads(manager, nestedSession, List.of(evidenceArtifacts),
				List.of(project), Platform.LINUX_X64, Map.of());

			requireThat(deniedReads.size(), "deniedReads.size()").isEqualTo(Set.copyOf(deniedReads).size());
			requireThat(Set.copyOf(deniedReads), "deniedReads").isEqualTo(Set.of(instructions, documents,
				otherSession, campaigns, heldOutRoot, directory.resolve("artifacts"), directory.resolve("control"),
				directory.resolve(".lock"), directory.resolve("initial-project"), directory.resolve("home/.codex/sessions"),
				evidence.directory().resolve("project"), evidence.directory().resolve("home"),
				evidence.directory().resolve("control"), evidence.directory().resolve(".lock")));
			for (Platform platform : List.of(Platform.MACOS_ARM64, Platform.WINDOWS_X64))
			{
				deniedReads = CodexRunner.sessionDeniedReads(manager, nestedSession, List.of(evidenceArtifacts),
					List.of(project), platform, Map.of());

				requireThat(Set.copyOf(deniedReads), platform + ".deniedReads").isEqualTo(Set.of(project,
					directory.resolve("home/.codex/sessions")));
			}
		}
	}

	/**
	 * Verifies that a session is not denied a path inside another denied directory, such as the held-out results folder
	 * inside the project, because the Linux sandbox fails to start when it must hide a directory inside one that it
	 * already hides, while a denied path inside the session's home stays denied.
	 *
	 * @throws IOException if the nested session cannot be created
	 */
	@Test
	public void skipsDeniedReadsInsideDeniedDirectory() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path temporary = jvm.temporaryDirectory().toRealPath();
			Path project = cleanup.add(Files.createTempDirectory(temporary, "cat-user-project-"));
			Path session = Files.createDirectories(project.resolve(".cat/sessions/session-1"));
			Path root = Files.createDirectories(session.resolve("optimizer-nested-sessions/codex"));
			Path heldOutRoot = Files.createDirectories(session.resolve("optimizer-nested-sessions/codex-held_out"));
			NestedSessionManager manager = new NestedSessionManager(jvm.fileLocks(), root,
				Clock.systemUTC(), Yielding.fileReplacer());
			NestedSession nestedSession = manager.create("codex");

			for (Platform platform : List.of(Platform.LINUX_X64, Platform.MACOS_ARM64, Platform.WINDOWS_X64))
			{
				List<Path> deniedReads = CodexRunner.sessionDeniedReads(manager, nestedSession, List.of(),
					List.of(heldOutRoot, project), platform, Map.of());

				requireThat(deniedReads, platform + ".deniedReads").containsExactly(List.of(project,
					nestedSession.directory().resolve("home/.codex/sessions")));
			}
		}
	}

	/**
	 * Returns the {@code network_proxy} rows that Codex 0.160.0 prints in {@code codex features list}, and whether the
	 * runner starts a session with network hosts under each.
	 *
	 * @return the row, or an empty string when Codex prints none, and whether the session starts
	 */
	@DataProvider
	public Object[][] networkProxyRows()
	{
		return new Object[][]
		{
			{"network_proxy                            experimental       true\n", true},
			{"network_proxy                            experimental       false\n", false},
			{"network_proxy                            removed            false\n", false},
			{"", false}
		};
	}

	/**
	 * Verifies that the runner starts a session whose commands may reach some hosts only when {@code codex features
	 * list}, with the session's Codex home, shows Codex's network proxy on, since Codex silently ignores a feature
	 * that it no longer knows and would then let the commands reach every host. The rows around it are recorded from
	 * Codex 0.160.0.
	 *
	 * @param row    the {@code network_proxy} row
	 * @param starts {@code true} if the session starts
	 * @throws IOException if the check fails for a reason other than the refusal
	 */
	@Test(dataProvider = "networkProxyRows")
	public void startsOnlyWithNetworkProxy(String row, boolean starts) throws IOException
	{
		String features = """
			multi_agent                              stable             true
			multi_agent_v2                           stable             false
			%snon_interactive_approvals               experimental       false
			""".formatted(row);
		List<List<String>> commands = new ArrayList<>();
		CodexRunner.CodexOutput codex = arguments ->
		{
			commands.add(arguments);
			if (arguments.equals(List.of("--version")))
				return "codex-cli 0.161.0\n(See --build-info for more information)\n";
			return features;
		};

		if (starts)
		{
			CodexRunner.requireNetworkProxy(codex, List.of("--enable", "hooks"), Set.of("chatgpt.com"));
			requireThat(commands, "commands").isEqualTo(List.of(List.of("features", "list", "--enable", "hooks")));
			return;
		}
		SessionRefusedException refusal = expectThrows(SessionRefusedException.class,
			() -> CodexRunner.requireNetworkProxy(codex, List.of("--enable", "hooks"),
				Set.of("chatgpt.com", "api.openai.com")));
		requireThat(refusal.getMessage(), "message").isEqualTo("Codex 0.161.0 no longer limits the session's " +
			"network to api.openai.com, chatgpt.com (`features.network_proxy` is not available), so CAT does not " +
			"start the trial.");
	}

	/**
	 * Verifies that a session whose commands may reach no host starts without asking Codex for its features, since its
	 * network is off without the proxy.
	 *
	 * @throws IOException if the check fails
	 */
	@Test
	public void skipsNetworkProxyWithoutHosts() throws IOException
	{
		CodexRunner.requireNetworkProxy(arguments ->
		{
			throw new IOException("Codex was asked " + arguments);
		}, List.of(), Set.of());
	}

	/**
	 * Verifies that Codex's start failure when the system lets bubblewrap create no network namespace, as stock
	 * Ubuntu 24.04 does, refuses the session with Codex's reason, while other start failures stay failures. The
	 * failure text is recorded from Codex 0.160.0 on a hosted ubuntu-24.04 runner.
	 */
	@Test
	public void refusesSandboxThatCannotStart()
	{
		IOException loopback = new IOException("Codex app-server did not start the thread: thread/start failed: " +
			"error creating thread: failed to load AGENTS.md instructions for environment `local`: fs sandbox helper " +
			"failed with status exit status: 1: bwrap: loopback: Failed RTM_NEWADDR: Operation not permitted");
		IOException other = new IOException("Codex app-server did not start the thread: model not found");

		IOException refusal = CodexRunner.refusalOf(loopback);
		requireThat(refusal, "refusal").isInstanceOf(SessionRefusedException.class);
		requireThat(refusal.getMessage(), "message").contains("bwrap: loopback: Failed RTM_NEWADDR: Operation not " +
			"permitted");
		requireThat(refusal.getCause(), "cause").isReferenceEqualTo(loopback, "loopback");
		requireThat(CodexRunner.refusalOf(other), "failure").isReferenceEqualTo(other, "other");
	}

	/**
	 * Verifies that an app-server that cannot start because the system lets bubblewrap create no user namespace, as
	 * stock Ubuntu 24.04 does, refuses the session with that reason. The failure text is recorded from bubblewrap on a
	 * hosted ubuntu-24.04 runner.
	 */
	@Test
	public void refusesSandboxWithoutUserNamespaces()
	{
		IOException uidMap = new IOException("Codex app-server ended before responding to request 1: bwrap: " +
			"setting up uid map: Permission denied");

		IOException refusal = CodexRunner.refusalOf(uidMap);
		requireThat(refusal, "refusal").isInstanceOf(SessionRefusedException.class);
		requireThat(refusal.getMessage(), "message").contains("bwrap: setting up uid map: Permission denied");
		requireThat(refusal.getCause(), "cause").isReferenceEqualTo(uidMap, "uidMap");
	}

	/**
	 * Returns the reasons that Codex gives when it refuses a session under a Windows sandbox implementation, with the
	 * implementation.
	 *
	 * @return each implementation and Codex's reason
	 */
	@DataProvider
	public static Object[][] windowsRefusals()
	{
		return new Object[][]
			{
				{"elevated", "error creating thread: CreateProcessWithLogonW failed: 267"},
				{"unelevated", "error creating thread: the unelevated Windows sandbox cannot enforce denied reads"},
				{"mxc", "error creating thread: the mxc sandbox refused the permission profile"}
			};
	}

	/**
	 * Verifies that when Codex refuses to start a session that runs under a Windows sandbox implementation, CAT shows
	 * Codex's reason as the launch's failure and changes no policy to suit it: the launch's failure is Codex's reason,
	 * as the runner reports it, and the app-server received one request to start a thread, with no other thread
	 * request that would carry a changed policy.
	 *
	 * @param implementation the Windows sandbox implementation that the session runs under
	 * @param reason         the reason that Codex gives
	 * @throws IOException if the stand-in's process cannot be closed
	 */
	@Test(dataProvider = "windowsRefusals", timeOut = 10_000)
	// The process that the test creates closes the stand-in when the test ends
	@SuppressWarnings("PMD.CloseResource")
	public void showsCodexRefusalReason(String implementation, String reason) throws IOException
	{
		// Requirement: R-I45
		AtomicReference<FakeHarnessCli> appServer = new AtomicReference<>();
		FakeHarnessCli codex = new FakeHarnessCli(line ->
		{
			JsonNode request = JSON.readTree(line);
			long id = request.path("id").asLong(0);
			switch (request.path("method").asString(""))
			{
				case "initialize" -> appServer.get().emit("{\"id\":" + id + ",\"result\":{\"userAgent\":" +
					"\"codex/0.172.0\",\"codexHome\":\"C:\\\\codex-home\",\"platformFamily\":\"windows\"," +
					"\"platformOs\":\"windows\"}}");
				case "thread/start" -> appServer.get().emit("{\"error\":{\"code\":-32603,\"message\":" +
					JSON.writeValueAsString(reason) + "},\"id\":" + id + "}");
				default ->
				{
				}
			}
		});
		appServer.set(codex);
		try (CodexProcess process = new CodexProcess(codex, new TestHarnessRunnerScope(), false, null))
		{
			IOException failure = expectThrows(IOException.class, () -> process.initialize(Path.of("/project").
				toAbsolutePath(), "", "", ""));

			IOException shown = CodexRunner.refusalOf(failure);

			requireThat(shown, "shown").withContext(implementation, "implementation").isReferenceEqualTo(failure,
				"failure");
			requireThat(shown.getMessage(), "message").withContext(implementation, "implementation").
				isEqualTo("Codex app-server did not start the thread: " + reason);
			List<String> methods = new ArrayList<>();
			for (String request : codex.requests())
				methods.add(JSON.readTree(request).path("method").asString(""));
			requireThat(methods.stream().filter(method -> method.startsWith("thread/")).toList(), "threadRequests").
				withContext(implementation, "implementation").isEqualTo(List.of("thread/start"));
		}
	}

	/**
	 * Returns the launch options that name a source home.
	 *
	 * @param source the source home
	 * @return the options
	 */
	private static AuthenticationOptions named(Path source)
	{
		return new AuthenticationOptions(Optional.of(source), false);
	}

	/**
	 * Creates a source home whose {@code .codex/auth.json} holds an API key, unless it holds one already, and reads its
	 * authentication.
	 *
	 * @param root the folder that receives the source home
	 * @param name the source home's name
	 * @return the authentication
	 * @throws IOException if the fixture cannot be written or the source is refused
	 */
	private static CodexAuthentication apiKeySource(Path root, String name) throws IOException
	{
		Path source = CodexSourceHomes.create(root, name);
		if (!Files.exists(source.resolve(".codex/auth.json")))
			CodexSourceHomes.apiKeyLogin(source.resolve(".codex"));
		return CodexAuthentication.read(named(source), Map.of(), Platform.current());
	}

	/**
	 * Creates a source home whose {@code .codex/auth.json} holds an API key, unless it holds one already, and opens its
	 * login, which needs no login service and whose closing has no effect.
	 *
	 * @param root the folder that receives the source home
	 * @param name the source home's name
	 * @return the login
	 * @throws IOException if the fixture cannot be written or the source is refused
	 */
	private static CodexSessionLogin apiKeyLogin(Path root, String name) throws IOException
	{
		return apiKeySource(root, name).open(Map.of());
	}
}
