package com.holdmyspot.cat.codex.runner.test;

import com.holdmyspot.cat.codex.layout.CodexSystemFolder;
import com.holdmyspot.cat.codex.optimizer.CodexHookProcess;
import com.holdmyspot.cat.codex.runner.CodexHookConfinement;
import com.holdmyspot.cat.codex.runner.CodexPluginHooks;
import com.holdmyspot.cat.codex.runner.CodexRunner;
import com.holdmyspot.cat.codex.runner.CodexStartupHookComparison;
import com.holdmyspot.cat.common.ExecutableFiles;
import com.holdmyspot.cat.common.Platform;
import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.fakes.test.ManualClock;
import com.holdmyspot.cat.common.fakes.test.TestJvmScope;
import com.holdmyspot.cat.common.optimizer.port.HookInspection;
import com.holdmyspot.cat.common.optimizer.port.HookPair;
import com.holdmyspot.cat.common.runner.AbstractHarnessRunnerScope;
import com.holdmyspot.cat.common.runner.HeartbeatTicker;
import com.holdmyspot.cat.common.runner.TrialPluginInput;
import com.holdmyspot.cat.common.runner.fakes.test.FakeHarnessCli;
import com.holdmyspot.cat.common.runner.policy.HostAccess;
import com.holdmyspot.cat.common.runner.policy.ParentPolicy;
import com.holdmyspot.cat.common.secrets.ExecutableFilesSecrets;
import com.holdmyspot.cat.common.test.ExitedProcess;
import java.io.IOException;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Stream;
import org.testng.SkipException;
import org.testng.annotations.DataProvider;
import org.testng.annotations.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;
import tools.jackson.dataformat.toml.TomlMapper;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

/**
 * Verifies which of the user's Codex hook approvals reach the trial copy of a plugin that the project builds. CAT's
 * own plugin, built from the project, inherits the user's approvals of its installed {@code cat@cat} hooks by
 * declaration hash, although its plugin files differ from the installed copy's; any other project-built plugin
 * inherits none.
 * <p>
 * The native {@code hooks/list} records follow codex-cli 0.171.0's response, retained in the goal session's
 * {@code temp/native-frozen-trust-lQss2j/same-original-bare-hash.jsonl}: a hook's {@code currentHash} is its
 * declaration hash and its plugin's artifact hash, and Codex trusts a hook whose configured {@code trusted_hash}
 * equals the declaration hash.
 */
public final class CodexProjectBuiltCatHooksTest
{
	private static final String CAT_REPOSITORY = "https://github.com/holdmyspot-com/cat";
	private static final String CAT_ID = "cat@cat";
	private static final String INSTALLED_ARTIFACT = "sha256:" + "d".repeat(64);
	private static final String BUILT_ARTIFACT = "sha256:" + "e".repeat(64);
	private static final String CODEX_HOME = "CODEX_HOME";
	private static final String SET_CODEX_HOME = "shell_environment_policy.set.CODEX_HOME=";
	private static final String INSTALLED = "plugins/cache/cat/cat/1.0+installed";
	private static final List<NativeHook> HOOKS = List.of(
		new NativeHook("sessionStart", "session_start", "session-start.sh", "sha256:" + "a".repeat(64)),
		new NativeHook("postToolUse", "post_tool_use", "post-tool-use.sh", "sha256:" + "b".repeat(64)),
		new NativeHook("subagentStart", "subagent_start", "subagent-start.sh", "sha256:" + "c".repeat(64)));

	/**
	 * Returns the sandboxes that confine Codex while it installs the plugins and lists their hooks.
	 *
	 * @return bubblewrap on Linux, Codex's own sandbox on macOS and on native Windows, and the sandbox that the Codex
	 *   runner chooses for a comparison that the Claude Code request server brokers to it on macOS
	 */
	@DataProvider
	public static Object[][] confinements()
	{
		return new Object[][]
		{
			{Confinement.BUBBLEWRAP},
			{Confinement.MACOS},
			{Confinement.WINDOWS},
			{Confinement.BROKERED_MACOS}
		};
	}

	/**
	 * A CAT trial copy built from the project receives the user's approvals of the installed CAT's hooks, so trials
	 * run its SessionStart hook and the startup comparison checks it, and no hook is reported as unapproved.
	 *
	 * @param confinement the sandbox that confines Codex
	 * @throws IOException          if the fixture cannot be written or the comparison fails
	 * @throws InterruptedException if the comparison is interrupted
	 */
	@Test(dataProvider = "confinements")
	public void carriesUserCatApprovalsToProjectBuiltCat(Confinement confinement) throws IOException,
		InterruptedException
	{
		// Requirement: R-I53
		try (Fixture fixture = new Fixture(CAT_REPOSITORY, confinement))
		{
			HookInspection inspection = fixture.resolve();

			requireThat(inspection.unapproved(), "unapproved").isEqualTo(Optional.of(List.of()));
			requireThat(inspection.pairs().size(), "comparedStartupHooks").isEqualTo(1);
			HookPair pair = inspection.pairs().getFirst();
			requireThat(pair.trial().environment().get("PLUGIN_ROOT"), "trialPluginRoot").
				isEqualTo(fixture.trialRoot.toString());
			requireThat(pair.production().environment().get("PLUGIN_ROOT"), "productionPluginRoot").
				isEqualTo(fixture.hostRoot.toString());
			JsonNode state = fixture.trialHookState();
			for (NativeHook hook : HOOKS)
			{
				requireThat(state.path(hook.key(CAT_ID)).path("trusted_hash").asString(""), hook.event()).
					isEqualTo(hook.declaration());
			}
		}
	}

	/**
	 * Under Codex's own sandbox, Codex lists the owner's hooks from a copy of the owner's home that holds no file the
	 * owner is denied, such as the owner's login, every native launch has no network, the listing of the owner's hooks
	 * may write neither the owner's home nor anything outside the comparison, and the owner's home is left as it was.
	 *
	 * @param confinement the sandbox that confines Codex
	 * @throws IOException          if the fixture cannot be written or the comparison fails
	 * @throws InterruptedException if the comparison is interrupted
	 */
	@Test(dataProvider = "confinements")
	public void listsOwnerHooksFromCopyOfOwnerHome(Confinement confinement) throws IOException, InterruptedException
	{
		// Requirement: R-I53
		if (confinement == Confinement.BUBBLEWRAP)
			throw new SkipException("Bubblewrap puts scratch copies over the owner's home instead");
		try (Fixture fixture = new Fixture(CAT_REPOSITORY, confinement))
		{
			Map<Path, String> before = fixture.snapshot(fixture.host);
			fixture.resolve();

			requireThat(fixture.snapshot(fixture.host), "ownerHome").isEqualTo(before);
			List<Path> listed = fixture.listedHomes.stream().filter(home -> !home.equals(fixture.trialHome)).toList();
			requireThat(listed.size(), "ownerListings").isEqualTo(1);
			Path copy = listed.getFirst();
			requireThat(copy.startsWith(fixture.comparison), "copyInsideComparison").isTrue();
			requireThat(fixture.secretListed, "deniedFileCopied").isFalse();
			requireThat(fixture.commands.isEmpty(), "launches").isFalse();
			for (List<String> command : fixture.commands)
			{
				requireThat(command.get(1), "sandboxCommand").isEqualTo("sandbox");
				JsonNode profile = fixture.json.readTree(command.get(command.indexOf("--sandbox-state-json") + 1)).
					path("permissionProfile");
				requireThat(profile.path("network").asString(""), "network").isEqualTo("restricted");
				if (!copy.equals(Fixture.codexHome(command)))
					continue;
				for (JsonNode entry : profile.path("file_system").path("entries"))
				{
					if (!"write".equals(entry.path("access").asString("")))
						continue;
					Path writable = Path.of(entry.path("path").path("path").asString());
					requireThat(writable.startsWith(fixture.comparison), "listingWritesInsideComparison").isTrue();
					requireThat(writable.startsWith(fixture.host), "listingWritesOwnerHome").isFalse();
				}
			}
		}
	}

	/**
	 * A plugin that the project builds and that is not CAT inherits no approval, even under CAT's name and with the
	 * same hook declarations, so every one of its hooks is reported as unapproved.
	 *
	 * @param confinement the sandbox that confines Codex
	 * @throws IOException          if the fixture cannot be written or the comparison fails
	 * @throws InterruptedException if the comparison is interrupted
	 */
	@Test(dataProvider = "confinements")
	public void leavesOtherBuiltPluginUnapproved(Confinement confinement) throws IOException, InterruptedException
	{
		// Requirement: R-I53
		try (Fixture fixture = new Fixture("https://example.com/other/cat", confinement))
		{
			HookInspection inspection = fixture.resolve();

			requireThat(inspection.unapproved(), "unapproved").isEqualTo(Optional.of(List.of(
				"cat SessionStart `\"$PLUGIN_ROOT/hooks/session-start.sh\"`",
				"cat PostToolUse `\"$PLUGIN_ROOT/hooks/post-tool-use.sh\"`",
				"cat SubagentStart `\"$PLUGIN_ROOT/hooks/subagent-start.sh\"`")));
			requireThat(inspection.pairs(), "comparedStartupHooks").isEmpty();
			requireThat(fixture.trialHookState().isEmpty(), "trialApprovals").isTrue();
		}
	}

	/**
	 * Under Codex's own sandbox, the installation of the plugins and each hook listing write only inside the
	 * comparison's folder, never the owner's home: the installation writes only the new home, the listing of the owner's
	 * hooks only its scratch folder, which holds the copy of the owner's home that it lists, and the listing of the new
	 * home only its scratch folder and that home.
	 *
	 * @param confinement the sandbox that confines Codex
	 * @throws IOException          if the fixture cannot be written or the comparison fails
	 * @throws InterruptedException if the comparison is interrupted
	 */
	@Test(dataProvider = "confinements")
	public void everyLaunchWritesOnlyWhatItNeeds(Confinement confinement) throws IOException, InterruptedException
	{
		// Requirement: R-I53
		if (confinement == Confinement.BUBBLEWRAP)
			throw new SkipException("Bubblewrap confines the launches as mounts, not as a Codex sandbox state");
		try (Fixture fixture = new Fixture(CAT_REPOSITORY, confinement))
		{
			fixture.resolve();

			int installations = 0;
			int ownerListings = 0;
			int trialListings = 0;
			for (List<String> command : fixture.commands)
			{
				List<Path> writable = Fixture.writable(fixture.json, command);
				for (Path path : writable)
				{
					requireThat(path.startsWith(fixture.comparison), "writesInsideComparison").isTrue();
					requireThat(path.startsWith(fixture.host), "writesOwnerHome").isFalse();
				}
				if (!command.contains("app-server"))
				{
					requireThat(writable, "installationWrites").isEqualTo(List.of(fixture.trialHome));
					++installations;
				}
				else if (Fixture.codexHome(command).equals(fixture.trialHome))
				{
					requireThat(writable.size(), "trialListingWrites").isEqualTo(2);
					requireThat(writable, "trialListingHome").contains(fixture.trialHome);
					++trialListings;
				}
				else
				{
					Path copy = Fixture.codexHome(command);
					requireThat(writable, "ownerListingWrites").isEqualTo(List.of(copy.getParent()));
					requireThat(writable.getFirst().startsWith(fixture.trialHome), "ownerListingWritesTrialHome").isFalse();
					++ownerListings;
				}
			}
			requireThat(installations, "installations").isGreaterThan(0);
			requireThat(trialListings, "trialListings").isGreaterThan(0);
			requireThat(ownerListings, "ownerListings").isEqualTo(1);
		}
	}

	/**
	 * A hook that the copy of the owner's home does not list as trusted with the hash that the new home lists is not
	 * run: when the owner approved another hash of the same hooks, the comparison reports them as unapproved and
	 * compares none, although the new home lists them.
	 *
	 * @param confinement the sandbox that confines Codex
	 * @throws IOException          if the fixture cannot be written or the comparison fails
	 * @throws InterruptedException if the comparison is interrupted
	 */
	@Test(dataProvider = "confinements")
	public void staleApprovalLeavesHooksUnapproved(Confinement confinement) throws IOException,
		InterruptedException
	{
		// Requirement: R-I53
		try (Fixture fixture = new Fixture(CAT_REPOSITORY, confinement, "sha256:" + "0".repeat(64)))
		{
			HookInspection inspection = fixture.resolve();

			requireThat(inspection.unapproved().orElseThrow().size(), "unapproved").isEqualTo(HOOKS.size());
			requireThat(inspection.pairs(), "comparedStartupHooks").isEmpty();
		}
	}

	/**
	 * Returns the ways in which the user's Codex trusts none of CAT's hooks.
	 *
	 * @return the status that Codex lists for each hook of the user's installed CAT, and whether the user's
	 *   configuration holds approvals of them
	 */
	@DataProvider
	public static Object[][] distrustedApprovals()
	{
		return new Object[][]
		{
			{"modified", true},
			{"untrusted", true},
			{"untrusted", false}
		};
	}

	/**
	 * A launch that binds no approval for a CAT plugin that has hooks tells the person who started it, in one line, that
	 * the hooks do not run, why, and what to do, without quoting the configuration's hashes.
	 *
	 * @param status   the status that the user's Codex lists for each of CAT's hooks
	 * @param approved whether the user's configuration holds approvals of the hooks
	 * @throws IOException if the fixture cannot be written or the hooks cannot be bound
	 */
	@Test(dataProvider = "distrustedApprovals")
	public void warnsWhenNoCatHookIsBound(String status, boolean approved) throws IOException
	{
		try (Fixture fixture = new Fixture(CAT_REPOSITORY, Confinement.BUBBLEWRAP))
		{
			fixture.declareHooks();
			fixture.listOwnerHooksAs(status, HOOKS);
			if (!approved)
				fixture.removeOwnerApprovals();

			List<String> notices = fixture.bindAtLaunch(fixture.bin);

			requireThat(notices.size(), "notices.size()").withContext(notices, "notices").isEqualTo(1);
			requireThat(notices.getFirst(), "notice").
				contains("copied no approval of CAT's hooks into the session's Codex home").
				contains("CAT's hooks do not run in this session").
				contains("modified or untrusted, as after a CAT update").
				contains("run `codex` in your own Codex home, open `/hooks` and approve CAT's hooks").
				doesNotContain("sha256");
			requireThat(fixture.trialHookState().isEmpty(), "trialApprovals").isTrue();
		}
	}

	/**
	 * A launch that binds at least one of CAT's hooks says nothing.
	 *
	 * @throws IOException if the fixture cannot be written or the hooks cannot be bound
	 */
	@Test
	public void silentWhenOneCatHookIsBound() throws IOException
	{
		try (Fixture fixture = new Fixture(CAT_REPOSITORY, Confinement.BUBBLEWRAP))
		{
			fixture.declareHooks();
			fixture.listOwnerHooksAs("modified", HOOKS.subList(1, HOOKS.size()));

			List<String> notices = fixture.bindAtLaunch(fixture.bin);

			requireThat(notices, "notices").isEmpty();
			requireThat(fixture.trialHookState().size(), "trialApprovals").isEqualTo(1);
		}
	}

	/**
	 * A launch of a CAT plugin that declares no hooks says nothing.
	 *
	 * @throws IOException if the fixture cannot be written or the hooks cannot be bound
	 */
	@Test
	public void silentWhenCatDeclaresNoHooks() throws IOException
	{
		try (Fixture fixture = new Fixture(CAT_REPOSITORY, Confinement.BUBBLEWRAP))
		{
			fixture.listOwnerHooksAs("modified", HOOKS);

			requireThat(fixture.bindAtLaunch(fixture.bin), "notices").isEmpty();
		}
	}

	/**
	 * A launch of another plugin, whose hooks are bound to no approval, says nothing about CAT's hooks.
	 *
	 * @throws IOException if the fixture cannot be written or the hooks cannot be bound
	 */
	@Test
	public void silentForOtherPlugin() throws IOException
	{
		try (Fixture fixture = new Fixture("https://example.com/other/cat", Confinement.BUBBLEWRAP))
		{
			fixture.declareHooks();

			requireThat(fixture.bindAtLaunch(fixture.bin), "notices").isEmpty();
		}
	}

	/**
	 * A launch that cannot ask the user's Codex about its hooks, because no {@code bwrap} is on the {@code PATH}, says
	 * so instead of asking the user to approve hooks that an approval would not bring to the session.
	 *
	 * @throws IOException if the fixture cannot be written or the hooks cannot be bound
	 */
	@Test
	public void warnsThatApprovalsNeedBubblewrap() throws IOException
	{
		try (Fixture fixture = new Fixture(CAT_REPOSITORY, Confinement.BUBBLEWRAP))
		{
			fixture.declareHooks();

			List<String> notices = fixture.bindAtLaunch(fixture.project);

			requireThat(notices.size(), "notices.size()").withContext(notices, "notices").isEqualTo(1);
			requireThat(notices.getFirst(), "notice").
				contains("CAT's hooks do not run in this session").
				contains("only on Linux with `bwrap` on the PATH").
				doesNotContain("/hooks");
		}
	}

	/**
	 * A resumed launch of a session whose start copied no approval of CAT's hooks tells the person who resumes it that
	 * the hooks do not run, and that only a new session picks up approvals.
	 *
	 * @throws IOException if the fixture cannot be written or the hooks cannot be resumed
	 */
	@Test
	public void warnsOnResumeWhenNoCatHookIsBound() throws IOException
	{
		try (Fixture fixture = new Fixture(CAT_REPOSITORY, Confinement.BUBBLEWRAP))
		{
			fixture.declareHooks();
			fixture.listOwnerHooksAs("modified", HOOKS);
			fixture.bindAtLaunch(fixture.bin);

			List<String> notices = fixture.bindAtResume();

			requireThat(notices.size(), "notices.size()").withContext(notices, "notices").isEqualTo(1);
			requireThat(notices.getFirst(), "notice").
				contains("CAT's hooks do not run in this session").
				contains("start a new session").
				doesNotContain("sha256");
		}
	}

	/**
	 * A resumed launch of a session whose start copied at least one approval of CAT's hooks says nothing.
	 *
	 * @throws IOException if the fixture cannot be written or the hooks cannot be resumed
	 */
	@Test
	public void silentOnResumeWhenOneCatHookIsBound() throws IOException
	{
		try (Fixture fixture = new Fixture(CAT_REPOSITORY, Confinement.BUBBLEWRAP))
		{
			fixture.declareHooks();
			fixture.listOwnerHooksAs("modified", HOOKS.subList(1, HOOKS.size()));
			fixture.bindAtLaunch(fixture.bin);

			requireThat(fixture.bindAtResume(), "notices").isEmpty();
		}
	}

	/**
	 * A resumed launch whose trial plugin's folder is gone still resumes, and says that it could not check whether
	 * CAT's hooks run.
	 *
	 * @throws IOException if the fixture cannot be written or the hooks cannot be resumed
	 */
	@Test
	public void resumesWithoutPluginFolder() throws IOException
	{
		try (Fixture fixture = new Fixture(CAT_REPOSITORY, Confinement.BUBBLEWRAP))
		{
			fixture.declareHooks();
			fixture.listOwnerHooksAs("modified", HOOKS);
			fixture.bindAtLaunch(fixture.bin);
			Files.delete(fixture.built.resolve(".codex-plugin/plugin.json"));

			List<String> notices = fixture.bindAtResume();

			requireThat(notices.size(), "notices.size()").withContext(notices, "notices").isEqualTo(1);
			requireThat(notices.getFirst(), "notice").contains("could not check").
				contains(fixture.built.toString());
		}
	}

	/**
	 * A sandbox that confines Codex while it installs the plugins and lists their hooks.
	 */
	public enum Confinement
	{
		/**
		 * Bubblewrap on Linux.
		 */
		BUBBLEWRAP,
		/**
		 * Codex's own sandbox on macOS.
		 */
		MACOS,
		/**
		 * Codex's own sandbox on native Windows.
		 */
		WINDOWS,
		/**
		 * The sandbox that the Codex runner chooses on macOS for a comparison that the Claude Code request server
		 * brokers to it, whose launch names {@code codex} on the server's {@code PATH} as the Codex executable and as
		 * the program that starts the sandbox.
		 */
		BROKERED_MACOS
	}

	/**
	 * One of CAT's hooks as Codex lists it.
	 *
	 * @param event       the native event name
	 * @param keyEvent    the event's name in the hook key
	 * @param script      the script below the plugin's {@code hooks} directory
	 * @param declaration the hook's declaration hash
	 */
	private record NativeHook(String event, String keyEvent, String script, String declaration)
	{
		/**
		 * Returns the hook's native key.
		 *
		 * @param pluginId the plugin and marketplace identity
		 * @return the key
		 */
		String key(String pluginId)
		{
			return pluginId + ":hooks/hooks.json:" + keyEvent + ":0:0";
		}
	}

	/**
	 * A user's Codex home with CAT installed and its hooks approved, a project-built plugin and its comparison home,
	 * with every native launch answered in memory.
	 */
	private static final class Fixture implements AutoCloseable
	{
		private final TemporaryDirectories cleanup = new TemporaryDirectories();
		private final JsonMapper json = JsonMapper.builder().build();
		private final List<List<String>> commands = new CopyOnWriteArrayList<>();
		private final List<Path> listedHomes = new CopyOnWriteArrayList<>();
		private final Confinement confinement;
		private final Path root;
		private final Path host;
		private final Path hostRoot;
		private final Path secret;
		private final Path comparison;
		private final Path project;
		private final Path production;
		private final Path trialHome;
		private final Path trial;
		private final Path trialRoot;
		private final Path built;
		private final Path bin;
		private final AbstractHarnessRunnerScope scope;

		private volatile boolean secretListed;
		/**
		 * The status that the user's Codex lists for a hook, by the event's name in the hook key, in place of the one
		 * that follows from the home's approvals.
		 */
		private final Map<String, String> ownerStatuses = new ConcurrentHashMap<>();

		/**
		 * Creates the fixture.
		 *
		 * @param repository  the {@code repository} in the project-built plugin's manifest
		 * @param confinement the sandbox that confines Codex
		 * @throws IOException if the fixture cannot be written
		 */
		private Fixture(String repository, Confinement confinement) throws IOException
		{
			this(repository, confinement, null);
		}

		/**
		 * Creates the fixture.
		 *
		 * @param repository   the {@code repository} in the project-built plugin's manifest
		 * @param confinement  the sandbox that confines Codex
		 * @param ownerApproves the hash that the owner approved for each of CAT's hooks, or {@code null} for the
		 *                     hooks' declaration hashes
		 * @throws IOException if the fixture cannot be written
		 */
		private Fixture(String repository, Confinement confinement, String ownerApproves) throws IOException
		{
			if (confinement == Confinement.BUBBLEWRAP && !Platform.current().isLinux())
				throw new SkipException("Bubblewrap runs only on Linux");
			if (confinement != Confinement.BUBBLEWRAP && Platform.current().isWindows())
				throw new SkipException("The fixture spells its paths as POSIX paths");
			this.confinement = confinement;
			try (TestJvmScope build = new TestJvmScope())
			{
				root = cleanup.add(Files.createTempDirectory(build.temporaryDirectory(), "built-cat-hooks-")).
					toRealPath();
			}
			host = Files.createDirectories(root.resolve("host"));
			Files.writeString(host.resolve("installation_id"), "00000000-0000-0000-0000-000000000000");
			Files.createDirectory(host.resolve(".tmp"));
			StringBuilder approvals = new StringBuilder(512).append("[plugins.\"cat@cat\"]\nenabled = true\n");
			for (NativeHook hook : HOOKS)
			{
				approvals.append("\n[hooks.state.\"").append(hook.key(CAT_ID)).append("\"]\ntrusted_hash = \"").
					append(approved(hook, ownerApproves)).append("\"\n");
			}
			Files.writeString(host.resolve("config.toml"), approvals);
			hostRoot = plugin(host.resolve(INSTALLED), CAT_REPOSITORY);
			// The owner's login, which the owner is denied and which no hook listing needs
			secret = Files.writeString(host.resolve("auth.json"), "{}\n");
			project = Files.createDirectory(root.resolve("project"));
			production = Files.createDirectory(root.resolve("production"));
			comparison = Files.createDirectory(root.resolve("comparison"));
			trialHome = Files.createDirectories(comparison.resolve("home"));
			trial = Files.createDirectory(root.resolve("comparison/project"));
			// Codex registers and caches a plugin when it installs it; the fixture's installation commands do nothing
			Files.writeString(trialHome.resolve("config.toml"), "[plugins.\"cat@cat\"]\nenabled = true\n");
			trialRoot = plugin(trialHome.resolve("plugins/cache/cat/cat/1.0+built"), repository);
			built = plugin(root.resolve("built"), repository);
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
					List<String> command = builder.command().stream().map(Fixture::unquoted).toList();
					commands.add(command);
					if (command.contains("app-server"))
						return appServer(codexHome(command));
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
		 * Returns the hash that the owner approved for a hook.
		 *
		 * @param hook          the hook
		 * @param ownerApproves the hash that the owner approved for each hook, or {@code null} for the declaration hash
		 * @return the approved hash
		 */
		private static String approved(NativeHook hook, String ownerApproves)
		{
			if (ownerApproves == null)
				return hook.declaration();
			return ownerApproves;
		}

		/**
		 * Writes a plugin whose hooks are CAT's.
		 *
		 * @param directory  the plugin directory
		 * @param repository the manifest's {@code repository}
		 * @return the plugin directory's real path
		 * @throws IOException if the plugin cannot be written
		 */
		private static Path plugin(Path directory, String repository) throws IOException
		{
			Files.createDirectories(directory.resolve(".codex-plugin"));
			Files.writeString(directory.resolve(".codex-plugin/plugin.json"),
				"{\"name\":\"cat\",\"version\":\"1.0\",\"repository\":\"" + repository + "\"}");
			Files.createDirectory(directory.resolve("hooks"));
			Files.writeString(directory.resolve("hooks/hooks.json"), "{\"hooks\":{}}");
			return directory.toRealPath();
		}

		/**
		 * Returns an argument as the program receives it, removing the quotes that CAT adds to an argument for a
		 * Windows program.
		 *
		 * @param argument the argument as Java receives it
		 * @return the argument as the program receives it
		 */
		private static String unquoted(String argument)
		{
			if (argument.length() < 2 || !argument.startsWith("\"") || !argument.endsWith("\""))
				return argument;
			return argument.substring(1, argument.length() - 1).replace("\\\"", "\"");
		}

		/**
		 * Returns the Codex home that a native launch lists.
		 *
		 * @param command the launch's command, as the programs receive it
		 * @return the {@code CODEX_HOME} of the launch
		 */
		private static Path codexHome(List<String> command)
		{
			int bubblewrap = command.indexOf(CODEX_HOME);
			if (bubblewrap >= 0)
				return Path.of(command.get(bubblewrap + 1));
			String setting = command.stream().filter(argument -> argument.startsWith(SET_CODEX_HOME)).findFirst().
				orElseThrow();
			return Path.of(setting.substring(SET_CODEX_HOME.length() + 1, setting.length() - 1));
		}

		/**
		 * Returns the paths that a launch's Codex sandbox may write.
		 *
		 * @param json    the mapper
		 * @param command the launch's command, as the programs receive it
		 * @return the writable paths, in the sandbox state's order
		 */
		private static List<Path> writable(JsonMapper json, List<String> command)
		{
			JsonNode profile = json.readTree(command.get(command.indexOf("--sandbox-state-json") + 1)).
				path("permissionProfile");
			List<Path> paths = new ArrayList<>();
			for (JsonNode entry : profile.path("file_system").path("entries"))
			{
				if ("write".equals(entry.path("access").asString("")))
					paths.add(Path.of(entry.path("path").path("path").asString()));
			}
			return paths;
		}

		/**
		 * Returns the files below a folder with their content.
		 *
		 * @param folder the folder
		 * @return each file's content by its path
		 * @throws IOException if a file cannot be read
		 */
		private Map<Path, String> snapshot(Path folder) throws IOException
		{
			Map<Path, String> files = new TreeMap<>();
			try (Stream<Path> paths = Files.walk(folder))
			{
				for (Path path : paths.toList())
				{
					if (Files.isRegularFile(path))
						files.put(path, Files.readString(path));
					else
						files.put(path, "");
				}
			}
			return files;
		}

		/**
		 * Starts an in-memory app-server for one Codex home.
		 *
		 * @param home the {@code CODEX_HOME} of the launch
		 * @return the app-server
		 */
		private FakeHarnessCli appServer(Path home)
		{
			listedHomes.add(home);
			if (Files.exists(home.resolve(host.relativize(secret).toString())))
				secretListed = true;
			AtomicReference<FakeHarnessCli> server = new AtomicReference<>();
			server.set(new FakeHarnessCli(line ->
			{
				JsonNode request = json.readTree(line);
				long id = request.path("id").asLong(0);
				switch (request.path("method").asString(""))
				{
					case "initialize" -> server.get().emit("{\"id\":" + id + ",\"result\":{\"userAgent\":" +
						"\"codex/0.171.0\",\"codexHome\":" + json.writeValueAsString(home.toString()) +
						",\"platformFamily\":\"unix\",\"platformOs\":\"linux\"}}");
					case "hooks/list" -> server.get().emit("{\"id\":" + id + ",\"result\":" +
						hooks(home, request.path("params").path("cwds").path(0).asString()) + "}");
					default ->
					{
					}
				}
			}));
			return server.get();
		}

		/**
		 * Lists CAT's hooks as Codex lists them in one home: the installed copy and the project build have the same
		 * declarations and different artifacts, and a hook is trusted when the home's configuration approves its
		 * declaration.
		 *
		 * @param home the Codex home
		 * @param cwd  the inspected directory
		 * @return the {@code hooks/list} result
		 */
		private String hooks(Path home, String cwd)
		{
			Path pluginRoot;
			String artifact;
			// Codex lists the owner's installation from the home that it is given, which may be a copy of it
			if (Files.isDirectory(home.resolve(INSTALLED)))
			{
				pluginRoot = home.resolve(INSTALLED);
				artifact = INSTALLED_ARTIFACT;
			}
			else
			{
				pluginRoot = trialRoot;
				artifact = BUILT_ARTIFACT;
			}
			JsonNode state = hookState(home);
			ObjectNode directory = json.createObjectNode().put("cwd", cwd);
			ArrayNode hooks = directory.putArray("hooks");
			for (int order = 0; order < HOOKS.size(); ++order)
			{
				NativeHook hook = HOOKS.get(order);
				String trust = "untrusted";
				if (hook.declaration().equals(state.path(hook.key(CAT_ID)).path("trusted_hash").asString("")))
					trust = "trusted";
				if (artifact.equals(INSTALLED_ARTIFACT))
					trust = ownerStatuses.getOrDefault(hook.keyEvent(), trust);
				hooks.addObject().put("key", hook.key(CAT_ID)).put("eventName", hook.event()).
					put("handlerType", "command").put("command", "\"$PLUGIN_ROOT/hooks/" + hook.script() + "\"").
					put("async", false).putNull("matcher").put("timeoutSec", 600).
					put("sourcePath", pluginRoot.resolve("hooks/hooks.json").toString()).put("source", "plugin").
					put("pluginId", CAT_ID).put("displayOrder", order).put("enabled", true).put("isManaged", false).
					put("currentHash", hook.declaration() + "/" + artifact).put("trustStatus", trust);
			}
			directory.putArray("warnings");
			directory.putArray("errors");
			ObjectNode result = json.createObjectNode();
			result.putArray("data").add(directory);
			return result.toString();
		}

		/**
		 * Reads the hook approvals of one Codex home.
		 *
		 * @param home the Codex home
		 * @return the {@code hooks.state} table, or a missing node if there is none
		 */
		private static JsonNode hookState(Path home)
		{
			Path configuration = home.resolve("config.toml");
			try
			{
				return TomlMapper.builder().build().readTree(Files.readString(configuration)).path("hooks").
					path("state");
			}
			catch (IOException e)
			{
				throw new AssertionError("Cannot read " + configuration, e);
			}
		}

		/**
		 * Returns the comparison home's hook approvals.
		 *
		 * @return the {@code hooks.state} table, or a missing node if there is none
		 */
		private JsonNode trialHookState()
		{
			return hookState(trialHome);
		}

		/**
		 * Gives the project-built plugin a hooks file that declares a hook.
		 *
		 * @throws IOException if the file cannot be written
		 */
		private void declareHooks() throws IOException
		{
			Files.writeString(built.resolve("hooks/hooks.json"),
				"{\"hooks\":{\"SessionStart\":[{\"hooks\":[{\"type\":\"command\",\"command\":\"true\"}]}]}}");
		}

		/**
		 * Has the user's Codex list some of CAT's installed hooks with a status.
		 *
		 * @param status the status
		 * @param hooks  the hooks
		 */
		private void listOwnerHooksAs(String status, List<NativeHook> hooks)
		{
			for (NativeHook hook : hooks)
				ownerStatuses.put(hook.keyEvent(), status);
		}

		/**
		 * Removes every hook approval from the user's configuration.
		 *
		 * @throws IOException if the configuration cannot be written
		 */
		private void removeOwnerApprovals() throws IOException
		{
			Files.writeString(host.resolve("config.toml"), "[plugins.\"cat@cat\"]\nenabled = true\n");
		}

		/**
		 * Binds the project-built plugin's hooks as a launch does.
		 *
		 * @param tools the folder that is the launcher's {@code PATH}
		 * @return the lines that the launch tells the person who started it
		 * @throws IOException if the hooks cannot be bound
		 */
		private List<String> bindAtLaunch(Path tools) throws IOException
		{
			StringWriter notices = new StringWriter();
			Map<String, String> bound = CodexRunner.copyBoundTrialHooks(List.of(new TrialPluginInput(built,
				Optional.empty())), host, trialHome, project, trial, trialHome, "codex", policy(),
				Map.of("PATH", tools.toString()), scope, new PrintWriter(notices, true));
			if (!bound.isEmpty())
				CodexPluginHooks.saveBindings(json, hookBindings(), bound);
			return notices.toString().lines().toList();
		}

		/**
		 * Reads the project-built plugin's hook approvals as a launch that resumes the session does.
		 *
		 * @return the lines that the launch tells the person who started it
		 * @throws IOException if the approvals cannot be read
		 */
		private List<String> bindAtResume() throws IOException
		{
			StringWriter notices = new StringWriter();
			CodexRunner.resumeBoundTrialHooks(List.of(new TrialPluginInput(built, Optional.empty())), hookBindings(),
				trialHome, false, Map.of("PATH", bin.toString()), json, new PrintWriter(notices, true));
			return notices.toString().lines().toList();
		}

		/**
		 * Returns the file in which the start records the hook approvals that it copied.
		 *
		 * @return the file
		 */
		private Path hookBindings()
		{
			return root.resolve("codex-hook-bindings.json");
		}

		/**
		 * Returns the policy of the session that starts the trial, which may write only the comparison's folder.
		 *
		 * @return the policy
		 */
		private ParentPolicy policy()
		{
			return new ParentPolicy(true, List.of(comparison), List.of(), List.of(secret), List.of(), HostAccess.NONE,
				false, List.of());
		}

		/**
		 * Runs the startup-hook comparison of the project-built plugin.
		 *
		 * @return the comparison's hook inspection
		 * @throws IOException          if the comparison fails
		 * @throws InterruptedException if the comparison is interrupted
		 */
		private HookInspection resolve() throws IOException, InterruptedException
		{
			Path codex = bin.resolve("codex");
			Optional<CodexHookConfinement> sandbox = switch (confinement)
			{
				case BUBBLEWRAP -> Optional.empty();
				case MACOS -> Optional.of(codexSandbox(Platform.MACOS_ARM64));
				case WINDOWS -> Optional.of(codexSandbox(Platform.WINDOWS_X64));
				case BROKERED_MACOS -> Optional.of(CodexHookConfinement.ofBrokeredLaunch(new CodexHookProcess.Sandbox(
					Platform.MACOS_ARM64, codex, Map.of(), system()), codex));
			};
			CodexStartupHookComparison.Context context = new CodexStartupHookComparison.Context(project, host,
				"codex", Map.of("PATH", bin.toString()), policy(), scope, sandbox);
			return CodexStartupHookComparison.resolve(context, List.of(new TrialPluginInput(built, Optional.empty())),
				production, trial, trialHome, "compare");
		}

		/**
		 * Returns Codex's own sandbox on a platform, started from the fixture's Codex.
		 *
		 * @param platform the platform that the hooks run on
		 * @return the confinement
		 * @throws IOException if the machine-wide folder cannot be created
		 */
		private CodexHookConfinement codexSandbox(Platform platform) throws IOException
		{
			return new CodexHookConfinement.CodexSandbox(new CodexHookProcess.Sandbox(platform, bin.resolve("codex"),
				Map.of(), system()));
		}

		/**
		 * Returns Codex's machine-wide folder, which holds no layer.
		 *
		 * @return the folder
		 * @throws IOException if the folder cannot be created
		 */
		private CodexSystemFolder system() throws IOException
		{
			return CodexSystemFolder.at(Files.createDirectories(root.resolve("system")));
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
