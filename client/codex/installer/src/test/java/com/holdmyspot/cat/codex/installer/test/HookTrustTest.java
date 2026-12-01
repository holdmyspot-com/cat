package com.holdmyspot.cat.codex.installer.test;

import static com.holdmyspot.cat.common.installer.contract.test.HarnessIntegrationContract.permissionEnvironment;
import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.codex.installer.CodexIntegration;
import com.holdmyspot.cat.common.FileReplacer;
import com.holdmyspot.cat.common.Platform;
import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.Waiting;
import com.holdmyspot.cat.common.installation.HarnessInstallation;
import com.holdmyspot.cat.common.installer.activation.CommandResult;
import com.holdmyspot.cat.common.installer.activation.EntryEffect;
import com.holdmyspot.cat.common.installer.activation.EntryGroup;
import com.holdmyspot.cat.common.installer.activation.HarnessCli;
import com.holdmyspot.cat.common.installer.activation.HarnessIntegration;
import com.holdmyspot.cat.common.installer.engine.PluginInstall;
import com.holdmyspot.cat.common.installer.fakes.test.HarnessProgram;
import com.holdmyspot.cat.common.test.NpmInstalls;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.util.List;
import java.util.Map;
import java.util.ServiceLoader;
import java.util.function.Supplier;
import java.util.stream.Stream;
import org.testng.annotations.DataProvider;
import org.testng.annotations.Test;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * Tests the trust that the Codex integration carries in Codex's {@code config.toml} from one version of CAT's plugin to
 * the next, so that Codex keeps running the hooks that the user trusted and asks the user about every other hook.
 */
public final class HookTrustTest
{
	/**
	 * Waits for nothing, so that a deletion that fails is not retried at length.
	 */
	private static final Waiting NO_WAIT = interval -> () ->
	{
	};
	/**
	 * Reads and writes the hooks files of the fixtures.
	 */
	private static final JsonMapper JSON = JsonMapper.builder().build();
	/**
	 * The hash that Codex recorded in its own {@code config.toml}, when the user trusted the SessionStart hook of
	 * {@link #CAT_HOOKS}, as it was installed in a Codex home.
	 */
	private static final String SESSION_START_HASH =
		"sha256:04a2f09204425f475b0ac90a822549742613319031e4d7e928c353934dd6cd00";
	/**
	 * The hash that Codex recorded for the PostToolUse hook of {@link #CAT_HOOKS}.
	 */
	private static final String POST_TOOL_USE_HASH =
		"sha256:db8770d52ba063c0da6c2ee84aed37b32e85fff6b23ab745e177f0d79677c39c";
	/**
	 * The hash that Codex recorded for the SubagentStart hook of {@link #CAT_HOOKS}.
	 */
	private static final String SUBAGENT_START_HASH =
		"sha256:45fb66653002cb5756d10364ee9af68a6baaa74c1b8394bee029b1c1340cc0ba";
	/**
	 * The hash of the installed files of a build of CAT that Codex listed for each of its hooks, the part of the hook's
	 * {@code currentHash} that Codex records as {@code trusted_content_hash}.
	 */
	private static final String CONTENT_HASH =
		"sha256:14078236a49ad16a69be2d3e4fe17f0039b96ba483b22ab56d011fe2e3a110eb";
	/**
	 * The {@code trusted_content_hash} that the user's review of the hooks of an earlier build recorded.
	 */
	private static final String EARLIER_CONTENT_HASH =
		"sha256:bba906b15dd71a347e8603e5f96a6649affb73545a73454bdf0d6b30851b7453";
	/**
	 * The hash that the table of a hook held for an earlier declaration of the hook, which the user had trusted.
	 */
	private static final String EARLIER_HASH = "sha256:" + "1".repeat(64);
	/**
	 * The key of the SessionStart hook in Codex's configuration.
	 */
	private static final String SESSION_START = "cat@cat:hooks/hooks.json:session_start:0:0";
	/**
	 * The key of the PostToolUse hook in Codex's configuration.
	 */
	private static final String POST_TOOL_USE = "cat@cat:hooks/hooks.json:post_tool_use:0:0";
	/**
	 * The key of the SubagentStart hook in Codex's configuration.
	 */
	private static final String SUBAGENT_START = "cat@cat:hooks/hooks.json:subagent_start:0:0";
	/**
	 * The hooks of CAT's Codex plugin as Codex trusted them when it recorded the hashes above, without the Windows
	 * commands, which Codex ignores outside Windows.
	 */
	private static final String CAT_HOOKS = """
		{
			"hooks": {
				"SessionStart": [
					{
						"matcher": "^(startup|resume|clear|compact)$",
						"hooks": [
							{
								"type": "command",
								"command": "\\"$PLUGIN_ROOT/hooks/session-start.sh\\"",
								"additionalContextLimit": 0
							}
						]
					}
				],
				"PostToolUse": [
					{
						"matcher": "^Bash$",
						"hooks": [
							{
								"type": "command",
								"command": "\\"$PLUGIN_ROOT/hooks/post-tool-use.sh\\""
							}
						]
					}
				],
				"SubagentStart": [
					{
						"hooks": [
							{
								"type": "command",
								"command": "\\"$PLUGIN_ROOT/hooks/subagent-start.sh\\"",
								"additionalContextLimit": 0
							}
						]
					}
				]
			}
		}
		""";
	/**
	 * The hooks of a later build of CAT's plugin, whose three hooks run other scripts and so have other hashes.
	 */
	private static final String LATER_HOOKS = CAT_HOOKS.replace("hooks/session-start.sh", "hooks/start.sh").
		replace("hooks/post-tool-use.sh", "hooks/after-tool.sh").replace("hooks/subagent-start.sh", "hooks/subagent.sh");
	/**
	 * The plugin version of the installed plugin.
	 */
	private static final String VERSION = "1.0+b0123456789ab";
	/**
	 * The plugin version of a later build.
	 */
	private static final String LATER_VERSION = "1.0+bfedcba987654";

	/**
	 * Hook trust is recorded before configuration replacement, so rejecting ownership leaves trust unchanged.
	 *
	 * @throws IOException if fixtures cannot be written or ownership is rejected
	 */
	@Test(expectedExceptions = IOException.class, expectedExceptionsMessageRegExp = "record rejected")
	public void rejectedHookRecordPreventsTrustWrite() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path home = cleanup.add(Files.createTempDirectory(testRoot(), "hook-record-"));
			Path installer = plugin(home, VERSION, CAT_HOOKS);
			Path configuration = home.resolve("config.toml");
			String original = "# user configuration\n\n" + trusted(SESSION_START, EARLIER_HASH);
			Files.writeString(configuration, original);
			try
			{
				provider().installPermissions(permissionEnvironment(home), home, installer, replacer(), entries ->
				{
					if (entries.keySet().stream().anyMatch(key -> key.startsWith("config.toml#hooks.state.")))
						throw new IOException("record rejected");
				});
			}
			finally
			{
				requireThat(Files.readString(configuration), "configuration").isEqualTo(original);
			}
		}
	}

	/**
	 * Installing replaces the hash that the table of each hook of CAT's plugin holds with the hash that Codex computes
	 * for the hook, so Codex keeps trusting the hooks that the user trusted. The record follows the hooks' order in the
	 * file and holds only the hooks' trust.
	 *
	 * @throws IOException if a fixture cannot be written or read
	 */
	@Test
	public void trustsEachHookWithCodexsHash() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path home = cleanup.add(Files.createTempDirectory(testRoot(), "home-"));
			Path installer = plugin(home, VERSION, CAT_HOOKS);
			Files.writeString(home.resolve("config.toml"), earlierTrust());

			provider().installPermissions(permissionEnvironment(home), home, installer, replacer(),
				entries ->
				{
				});

			requireThat(Files.readString(home.resolve("config.toml")), "configuration").isEqualTo(
				trusted(SESSION_START, SESSION_START_HASH) + "\n" + trusted(POST_TOOL_USE, POST_TOOL_USE_HASH) + "\n" +
					trusted(SUBAGENT_START, SUBAGENT_START_HASH));
		}
	}

	/**
	 * The installer's report lists the hooks whose trust install wrote as hooks that run without review, by their keys,
	 * and lists exactly the setting that records each hook's hash.
	 *
	 * @throws IOException if a fixture cannot be written or read
	 */
	@Test
	public void reportsTrustedHooks() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path home = cleanup.add(Files.createTempDirectory(testRoot(), "home-"));
			Path installer = plugin(home, VERSION, CAT_HOOKS);
			Files.writeString(home.resolve("config.toml"), earlierTrust());

			Map<String, List<String>> recorded = provider().installPermissions(permissionEnvironment(home),
				home, installer, replacer(),
					entries ->
					{
					});
			List<EntryGroup> hooks = provider().describeEntries(recorded, installer).stream().
				filter(group -> group.effect() == EntryEffect.HOOKS_RUN_WITHOUT_REVIEW).toList();

			requireThat(hooks.size(), "groups").isEqualTo(1);
			EntryGroup group = hooks.getFirst();
			requireThat(group.file(), "file").isEqualTo(Path.of("config.toml"));
			requireThat(group.setting(), "setting").isEqualTo("hooks.state");
			requireThat(group.items(), "items").containsExactly(List.of(SESSION_START, POST_TOOL_USE, SUBAGENT_START));
			requireThat(group.entries(), "entries").containsExactly(List.of(
				"hooks.state.\"" + SESSION_START + "\".trusted_hash = \"" + SESSION_START_HASH + "\"",
				"hooks.state.\"" + POST_TOOL_USE + "\".trusted_hash = \"" + POST_TOOL_USE_HASH + "\"",
				"hooks.state.\"" + SUBAGENT_START + "\".trusted_hash = \"" + SUBAGENT_START_HASH + "\""));
		}
	}

	/**
	 * The hash is Codex's identity of the hook that runs, so a plugin whose hooks declare the same command and settings
	 * in another form, and a Windows command that Codex ignores on this platform, get the same trust.
	 *
	 * @throws IOException if a fixture cannot be written or read
	 */
	@Test
	public void sameHookRunsGetSameTrust() throws IOException
	{
		String posix = "\"$PLUGIN_ROOT/hooks/session-start.sh\"";
		String windows = "& \"$env:PLUGIN_ROOT\\hooks\\session-start.cmd\"";
		String command = posix;
		if (Platform.current().isWindows())
			command = windows;
		ObjectNode declared = JSON.createObjectNode();
		declared.put("type", "command").put("additionalContextLimit", 0).put("command", posix).
			put("commandWindows", windows).put("timeout", 600).put("async", false);
		ObjectNode plain = JSON.createObjectNode();
		plain.put("type", "command").put("command", command).put("additionalContextLimit", 0);
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path first = cleanup.add(Files.createTempDirectory(testRoot(), "home-"));
			Path second = cleanup.add(Files.createTempDirectory(testRoot(), "home-"));
			Files.writeString(first.resolve("config.toml"), trusted(SESSION_START, EARLIER_HASH));
			Files.writeString(second.resolve("config.toml"), trusted(SESSION_START, EARLIER_HASH));

			provider().installPermissions(permissionEnvironment(first),
				first, plugin(first, VERSION, sessionStart(declared)), replacer(),
					entries ->
					{
					});
			provider().installPermissions(permissionEnvironment(second),
				second, plugin(second, VERSION, sessionStart(plain)), replacer(),
					entries ->
					{
					});

			requireThat(Files.readString(first.resolve("config.toml")), "declared").
				isEqualTo(Files.readString(second.resolve("config.toml")));
		}
	}

	/**
	 * A changed command, matcher or setting gives the hook another hash, so Codex asks the user again for a hook that
	 * CAT did not install.
	 *
	 * @param changed hooks that differ from {@link #CAT_HOOKS} in one setting of the SessionStart hook
	 * @throws IOException if a fixture cannot be written or read
	 */
	@Test(dataProvider = "changedHooks")
	public void changedHookGetsAnotherHash(String changed) throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path home = cleanup.add(Files.createTempDirectory(testRoot(), "home-"));
			Files.writeString(home.resolve("config.toml"), earlierTrust());

			Map<String, List<String>> added = provider().installPermissions(permissionEnvironment(home), home,
				plugin(home, VERSION, changed), replacer(),
					entries ->
					{
					});

			List<String> hashes = added.get("config.toml#hooks.state.\"" + SESSION_START + "\".trusted_hash");
			requireThat(hashes.size(), "changedHookHashCount").isEqualTo(1);
			String hash = hashes.getFirst();
			requireThat(hash.matches("sha256:[0-9a-f]{64}"), "changedHookHash").isTrue();
			requireThat(hash, "changedHookHash").isNotEqualTo(SESSION_START_HASH);
			requireThat(Files.readString(home.resolve("config.toml")), "configuration").
				contains(trusted(SESSION_START, hash));

			requireThat(Files.readString(home.resolve("config.toml")), "configuration").
				doesNotContain(SESSION_START_HASH).contains(POST_TOOL_USE_HASH).contains(SUBAGENT_START_HASH);
		}
	}

	/**
	 * Supplies hooks that change the SessionStart hook of CAT's plugin.
	 *
	 * @return the hooks
	 */
	@DataProvider
	public Object[][] changedHooks()
	{
		return new Object[][]
			{
				{CAT_HOOKS.replace("session-start.sh", "start.sh")},
				{CAT_HOOKS.replace("^(startup|resume|clear|compact)$", "^startup$")},
				{CAT_HOOKS.replaceFirst("\"type\": \"command\",", "\"type\": \"command\", \"timeout\": 30,")}
			};
	}

	/**
	 * Installing again adds nothing, and an install that finds the user's own settings, a disabled CAT hook that the user
	 * trusted and the trust of another plugin's hook keeps them, changes only the hash of the CAT hook, and writes
	 * nothing for the CAT hooks that have no table.
	 *
	 * @throws IOException if a fixture cannot be written or read
	 */
	@Test
	public void keepsTheUsersSettings() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path home = cleanup.add(Files.createTempDirectory(testRoot(), "home-"));
			Path installer = plugin(home, VERSION, CAT_HOOKS);
			Path configuration = home.resolve("config.toml");
			String original = """
				model = "gpt" # mine

				[hooks.state."other@market:hooks/hooks.json:session_start:0:0"]
				trusted_hash = "sha256:%s"

				[hooks.state."%s"]
				trusted_hash = "%s"
				enabled = false

				[plugins."cat@cat"]
				enabled = true
				""".formatted("b".repeat(64), SESSION_START, EARLIER_HASH);
			Files.writeString(configuration, original);

			Map<String, List<String>> added = provider().installPermissions(permissionEnvironment(home),
				home, installer, replacer(),
					entries ->
					{
					});

			String edited = original.replace(EARLIER_HASH, SESSION_START_HASH);
			requireThat(Files.readString(configuration), "edited").isEqualTo(edited);
			requireThat(added.values().stream().flatMap(List::stream).filter(value -> value.startsWith("sha256:")).
				toList(), "recorded").containsExactly(List.of(SESSION_START_HASH));
			requireThat(provider().installPermissions(permissionEnvironment(home),
				home, installer, replacer(),
					entries ->
					{
					}), "repeated").isEmpty();
			requireThat(Files.readString(configuration), "repeatedContent").isEqualTo(edited);
		}
	}

	/**
	 * Uninstalling removes the trust that the install wrote and leaves the file as it was, whether the install appended
	 * a table or added the hash to a table that the user's settings held. A trial home, which no user reviews, is the
	 * install that writes the trust of every hook.
	 *
	 * @param original the existing {@code config.toml}
	 * @throws IOException if a fixture cannot be written or read
	 */
	@Test(dataProvider = "originals")
	public void uninstallRestoresConfiguration(String original) throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path home = cleanup.add(Files.createTempDirectory(testRoot(), "home-"));
			Path configuration = home.resolve("config.toml");
			Files.writeString(configuration, original);
			Map<String, List<String>> added = new CodexIntegration().installTrialPermissions(
				permissionEnvironment(home), home, plugin(home, VERSION, CAT_HOOKS), replacer());
			requireThat(Files.readString(configuration), "installed").isNotEqualTo(original);

			provider().removePermissions(home, added, replacer());

			requireThat(Files.readString(configuration), "removed").isEqualTo(original);
		}
	}

	/**
	 * Supplies configurations that an install changes in different ways.
	 *
	 * @return the configurations
	 */
	@DataProvider
	public Object[][] originals()
	{
		return new Object[][]
			{
				{"model = \"gpt\"\n"},
				{"model = \"gpt\"\n\n[hooks.state.\"other@market:hooks/hooks.json:stop:0:0\"]\nenabled = false\n"},
				{"[hooks.state.\"" + SESSION_START + "\"]\nenabled = true\n\n[plugins.\"cat@cat\"]\nenabled = true\n"},
				{"[hooks]\n\n[hooks.state]\n"},
				{"model = \"gpt\"\n\n[hooks.state.\"" + POST_TOOL_USE + "\"]\nenabled = false\n\n[tui]\ntheme = \"x\"\n"}
			};
	}

	/**
	 * A hash that the user already recorded for a CAT hook stays after uninstall, because the install did not write it.
	 *
	 * @throws IOException if a fixture cannot be written or read
	 */
	@Test
	public void uninstallKeepsHashTheUserRecorded() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path home = cleanup.add(Files.createTempDirectory(testRoot(), "home-"));
			Path configuration = home.resolve("config.toml");
			String theirs = trusted(SESSION_START, SESSION_START_HASH);
			Files.writeString(configuration, theirs + "\n" + trusted(POST_TOOL_USE, EARLIER_HASH));

			Map<String, List<String>> added = provider().installPermissions(permissionEnvironment(home),
				home, plugin(home, VERSION, CAT_HOOKS),
				replacer(),
					entries ->
					{
					});
			requireThat(Files.readString(configuration), "installed").contains(POST_TOOL_USE_HASH).
				doesNotContain(SUBAGENT_START);
			provider().removePermissions(home, added, replacer());

			requireThat(Files.readString(configuration), "removed").isEqualTo(theirs);
		}
	}

	/**
	 * Uninstalling leaves a hash that the user changed after the install, and says which entry it left.
	 *
	 * @throws IOException if a fixture cannot be written or read
	 */
	@Test
	public void uninstallReportsHashTheUserChanged() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path home = cleanup.add(Files.createTempDirectory(testRoot(), "home-"));
			Path configuration = home.resolve("config.toml");
			Files.writeString(configuration, earlierTrust());
			Map<String, List<String>> added = provider().installPermissions(permissionEnvironment(home),
				home, plugin(home, VERSION, CAT_HOOKS),
				replacer(),
					entries ->
					{
					});
			String changedHash = "sha256:" + "c".repeat(64);
			Files.writeString(configuration, Files.readString(configuration).replace(POST_TOOL_USE_HASH, changedHash));

			provider().removePermissions(home, added, replacer());

			requireThat(Files.readString(configuration), "removed").isEqualTo(trusted(POST_TOOL_USE, changedHash));
			requireThat(provider().describeRetained(home, added).toString(), "retained").contains(POST_TOOL_USE).
				doesNotContain(SESSION_START).doesNotContain(SUBAGENT_START);
		}
	}

	/**
	 * Updating to a build whose hooks differ replaces the hashes that went stale, whether the earlier install wrote
	 * them or the user trusted the earlier hook by hand, drops the trust of a hook that the plugin no longer has, and
	 * leaves the trust of other plugins and the user's other settings in place.
	 *
	 * @throws IOException if a fixture cannot be written or read
	 */
	@Test
	public void updateReplacesStaleHashes() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path home = cleanup.add(Files.createTempDirectory(testRoot(), "home-"));
			Path locks = home.resolveSibling("user/.cat/locks");
			Path configuration = home.resolve("config.toml");
			String other = trusted("other@market:hooks/hooks.json:session_start:0:0", "sha256:" + "b".repeat(64));
			String staleByHand = "sha256:" + "d".repeat(64);
			Files.writeString(configuration, "model = \"gpt\"\n\n" + other + "\n" +
				trusted(SESSION_START, EARLIER_HASH) + "\n" + trusted(POST_TOOL_USE, EARLIER_HASH) + "\n" +
				trusted(SUBAGENT_START, staleByHand));
			HarnessIntegration provider = provider();
			PluginInstall install = new PluginInstall(provider, CodexProgram.cli(home), replacer(), NO_WAIT);
			HarnessInstallation installation = provider.installation(home);
			Path earlier = plugin(home, VERSION, CAT_HOOKS);
			install.installEntries(permissionEnvironment(home),
				home, earlier, installation, List.of(), locks, locks.resolveSibling("sessions"),
				List.of(), false);
			requireThat(Files.readString(configuration), "installed").contains(SESSION_START_HASH).
				contains(POST_TOOL_USE_HASH).contains(SUBAGENT_START_HASH).doesNotContain(staleByHand);
			ObjectNode withoutPostToolUse = (ObjectNode) JSON.readTree(CAT_HOOKS);
			((ObjectNode) withoutPostToolUse.get("hooks")).remove("PostToolUse");
			String later = JSON.writeValueAsString(withoutPostToolUse).replace("session-start.sh", "start.sh");
			Path newer = plugin(home, LATER_VERSION, later);

			PluginInstall.InstalledEntries entries = install.installEntries(permissionEnvironment(home),
				home, newer, installation, List.of(),
				locks, locks.resolveSibling("sessions"), List.of(), false);

			String content = Files.readString(configuration);
			requireThat(content, "updated").contains("model = \"gpt\"").contains(other).
				doesNotContain(SESSION_START_HASH).doesNotContain(POST_TOOL_USE_HASH).
				contains(SUBAGENT_START_HASH).doesNotContain(POST_TOOL_USE);
			requireThat(content.split("\\[hooks\\.state\\.\"cat@cat:", -1).length - 1, "catEntries").isEqualTo(2);
			requireThat(entries.recorded().values().stream().flatMap(List::stream).filter(
				value -> value.startsWith("sha256:")).count(), "recorded").isEqualTo(2L);
		}
	}

	/**
	 * The hooks file that the plugin's manifest names decides the key of each hook.
	 *
	 * @throws IOException if a fixture cannot be written or read
	 */
	@Test
	public void followsManifestsHooksFile() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path home = cleanup.add(Files.createTempDirectory(testRoot(), "home-"));
			Path installer = plugin(home, VERSION, CAT_HOOKS);
			Path folder = installer.getParent().getParent();
			Files.createDirectories(folder.resolve("config"));
			Files.move(folder.resolve("hooks/hooks.json"), folder.resolve("config/hooks.json"));
			Files.writeString(folder.resolve(".codex-plugin/plugin.json"),
				"{\"name\": \"cat\", \"hooks\": \"./config/hooks.json\"}");
			Files.writeString(home.resolve("config.toml"),
				trusted("cat@cat:config/hooks.json:session_start:0:0", EARLIER_HASH) + "\n" +
				trusted("cat@cat:config/hooks.json:subagent_start:0:0", EARLIER_HASH));

			provider().installPermissions(permissionEnvironment(home), home, installer, replacer(),
				entries ->
				{
				});

			requireThat(Files.readString(home.resolve("config.toml")), "configuration").
				contains("[hooks.state.\"cat@cat:config/hooks.json:session_start:0:0\"]").
				contains("[hooks.state.\"cat@cat:config/hooks.json:subagent_start:0:0\"]").
				doesNotContain(EARLIER_HASH).contains(SESSION_START_HASH).contains(SUBAGENT_START_HASH);
		}
	}

	/**
	 * A hook that Codex normalizes differently from the hooks that the installer hashes, and a handler that is not a
	 * command, keep the hash that they have, so Codex still asks the user to review them.
	 *
	 * @throws IOException if a fixture cannot be written or read
	 */
	@Test
	public void leavesOtherHooksForTheUserToReview() throws IOException
	{
		String hooks = """
			{"hooks": {
				"Stop": [{"hooks": [{"type": "command", "command": "./stop.sh"}]}],
				"SessionEnd": [{"hooks": [{"type": "command", "command": "./end.sh"}]}],
				"SessionStart": [{"hooks": [
					{"type": "agent", "command": "./agent.sh"},
					{"type": "command", "command": "./start.sh"}]}]
			}}
			""";
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path home = cleanup.add(Files.createTempDirectory(testRoot(), "home-"));
			String stop = "cat@cat:hooks/hooks.json:stop:0:0";
			String handler = "cat@cat:hooks/hooks.json:session_start:0:1";
			Files.writeString(home.resolve("config.toml"), trusted(stop, EARLIER_HASH) + "\n" +
				trusted(handler, EARLIER_HASH));

			provider().installPermissions(permissionEnvironment(home), home, plugin(home, VERSION, hooks), replacer(),
				entries ->
				{
				});

			String configuration = Files.readString(home.resolve("config.toml"));
			requireThat(configuration, "configuration").contains(trusted(stop, EARLIER_HASH)).
				doesNotContain(trusted(handler, EARLIER_HASH)).contains("[hooks.state.\"" + handler + "\"]").
				doesNotContain(":session_end:").doesNotContain("session_start:0:0");
		}
	}

	/**
	 * Install refuses, changing nothing, a configuration whose hook state it cannot edit safely.
	 *
	 * @throws IOException if a fixture cannot be written or read
	 */
	@Test
	public void refusesUneditableHookState() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path home = cleanup.add(Files.createTempDirectory(testRoot(), "home-"));
			Path configuration = home.resolve("config.toml");
			String original = "[hooks]\nstate = { \"" + SESSION_START + "\" = { trusted_hash = \"" + EARLIER_HASH +
				"\" } }\n";
			Files.writeString(configuration, original);
			Path installer = plugin(home, VERSION, CAT_HOOKS);

			try
			{
				provider().installPermissions(permissionEnvironment(home), home, installer, replacer(),
					entries ->
					{
					});
				throw new AssertionError("The install did not refuse the configuration");
			}
			catch (IOException e)
			{
				requireThat(e.getMessage(), "message").contains(configuration.toString()).contains("hooks.state");
			}
			requireThat(Files.readString(configuration), "content").isEqualTo(original);
		}
	}

	/**
	 * A plugin whose manifest names no hooks file and that ships none needs no trust, and an install of it leaves the
	 * configuration alone.
	 *
	 * @throws IOException if a fixture cannot be written or read
	 */
	@Test
	public void pluginWithoutHooksNeedsNoTrust() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path home = cleanup.add(Files.createTempDirectory(testRoot(), "home-"));
			Path folder = home.resolve("plugins/cache/cat/cat").resolve(VERSION);
			Files.createDirectories(folder.resolve(".codex-plugin"));
			Files.writeString(folder.resolve(".codex-plugin/plugin.json"), "{\"name\": \"cat\"}");
			Path installer = folder.resolve("bin/installer");
			if (Platform.current().isWindows())
				installer = installer.resolveSibling("installer.ps1");

			provider().installPermissions(permissionEnvironment(home), home, installer, replacer(),
				entries ->
				{
				});

			requireThat(Files.exists(home.resolve("config.toml")), "configurationExists").isFalse();
		}
	}

	/**
	 * After an update whose hook declarations did not change, the tables of CAT's hooks still hold the content hash of
	 * the earlier build, so Codex lists them as modified. Install records the content hash that Codex lists for each
	 * of CAT's hooks of the installed version and changes no other byte of the file. It says nothing about the
	 * recording, because the user has nothing to do about it.
	 *
	 * @throws IOException if a fixture cannot be written or read
	 */
	@Test
	public void recordsCodexsContentHashOfCatsHooks() throws IOException
	{
		// Requirement: R-I21, R-I68
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path home = cleanup.add(Files.createTempDirectory(testRoot(), "home-"));
			Path installer = plugin(home, VERSION, CAT_HOOKS);
			Path hooksFile = installer.getParent().getParent().resolve("hooks/hooks.json");
			Path configuration = home.resolve("config.toml");
			String original = "# The user's settings\nmodel = \"gpt\"\n\n" +
				"[hooks.state.\"" + SESSION_START + "\"]\ntrusted_hash = \"" + SESSION_START_HASH + "\"\nenabled = true\n" +
				"trusted_content_hash = \"" + EARLIER_CONTENT_HASH + "\"\n\n" +
				"[hooks.state.\"other@market:hooks/hooks.json:session_start:0:0\"]\n" +
				"trusted_hash = \"sha256:" + "b".repeat(64) + "\"\ntrusted_content_hash = \"sha256:" + "c".repeat(64) +
				"\"\n\n" +
				"[hooks.state.\"" + SUBAGENT_START + "\"]\ntrusted_hash = \"" + SUBAGENT_START_HASH + "\"\n" +
				"trusted_content_hash = \"" + EARLIER_CONTENT_HASH + "\"\n\n" +
				"[hooks.state.\"" + POST_TOOL_USE + "\"]\ntrusted_hash = \"" + POST_TOOL_USE_HASH + "\"\n" +
				"trusted_content_hash = \"" + EARLIER_CONTENT_HASH + "\"\n";
			Files.writeString(configuration, original);
			List<ObjectNode> listed = List.of(
				AppServerProgram.hook(POST_TOOL_USE, "plugin", "cat@cat", hooksFile,
					POST_TOOL_USE_HASH + "/" + CONTENT_HASH, "modified"),
				AppServerProgram.hook(SESSION_START, "plugin", "cat@cat", hooksFile,
					SESSION_START_HASH + "/" + CONTENT_HASH, "modified"),
				AppServerProgram.hook(SUBAGENT_START, "plugin", "cat@cat", hooksFile,
					SUBAGENT_START_HASH + "/" + CONTENT_HASH, "modified"));

			PluginInstall.InstalledEntries entries = installEntries(home, installer,
				() -> AppServerProgram.listing(listed));

			requireThat(Files.readString(configuration), "configuration").
				isEqualTo(original.replace(EARLIER_CONTENT_HASH, CONTENT_HASH));
			requireThat(Stream.concat(entries.notices().stream(), entries.warnings().stream()).
				anyMatch(sentence -> sentence.contains("hash that Codex lists") ||
					sentence.contains("without asking you to review them again")), "reportedRecording").isFalse();
		}
	}

	/**
	 * Install records Codex's content hash only for a hook of CAT's plugin, in the version folder being installed,
	 * whose declaration hash is the one that CAT trusted. It leaves another plugin's hook, a project hook, a hook of
	 * another version folder and a hook whose declaration changed as they are, and says that Codex may ask the user
	 * to review CAT's hooks.
	 *
	 * @throws IOException if a fixture cannot be written or read
	 */
	@Test
	public void recordsOnlyCatsInstalledHooks() throws IOException
	{
		// Requirement: R-I21, R-I68
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path home = cleanup.add(Files.createTempDirectory(testRoot(), "home-"));
			Path installer = plugin(home, VERSION, CAT_HOOKS);
			Path hooksFile = installer.getParent().getParent().resolve("hooks/hooks.json");
			Path otherVersion = plugin(home, LATER_VERSION, CAT_HOOKS).getParent().getParent().
				resolve("hooks/hooks.json");
			Path configuration = home.resolve("config.toml");
			String other = "other@market:hooks/hooks.json:session_start:0:0";
			String otherHash = "sha256:" + "b".repeat(64);
			String original = "model = \"gpt\"\n\n" + trusted(other, otherHash) + "\n" +
				trusted(SESSION_START, SESSION_START_HASH) + "\n" + trusted(POST_TOOL_USE, POST_TOOL_USE_HASH) + "\n" +
				trusted(SUBAGENT_START, SUBAGENT_START_HASH);
			Files.writeString(configuration, original);
			List<ObjectNode> listed = List.of(
				AppServerProgram.hook(other, "plugin", "other@market",
					home.resolve("plugins/cache/market/other/1.0/hooks/hooks.json"), otherHash + "/" + CONTENT_HASH,
					"modified"),
				AppServerProgram.hook(SESSION_START, "project", null, home.resolveSibling("project/.codex/hooks.json"),
					SESSION_START_HASH + "/" + CONTENT_HASH, "untrusted"),
				AppServerProgram.hook(SUBAGENT_START, "plugin", "cat@cat", otherVersion,
					SUBAGENT_START_HASH + "/" + CONTENT_HASH, "modified"),
				AppServerProgram.hook(POST_TOOL_USE, "plugin", "cat@cat", hooksFile,
					"sha256:" + "e".repeat(64) + "/" + CONTENT_HASH, "modified"));

			PluginInstall.InstalledEntries entries = installEntries(home, installer,
				() -> AppServerProgram.listing(listed));

			requireThat(Files.readString(configuration), "configuration").isEqualTo(original);
			requireThat(entries.warnings().toString(), "warnings").contains("Codex may ask you to review");
		}
	}

	/**
	 * An install succeeds when Codex cannot list its hooks, and says that Codex may ask the user to review CAT's hooks.
	 *
	 * @param name      the case's name
	 * @param appServer starts the process of Codex's app-server
	 * @throws IOException if a fixture cannot be written or read
	 */
	@Test(dataProvider = "unanswered")
	public void installSucceedsWhenCodexDoesNotList(String name, Supplier<Process> appServer) throws IOException
	{
		// Requirement: R-I21, R-I68
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path home = cleanup.add(Files.createTempDirectory(testRoot(), "home-"));
			Path installer = plugin(home, VERSION, CAT_HOOKS);
			Path configuration = home.resolve("config.toml");
			Files.writeString(configuration, "model = \"gpt\"\n\n" + earlierTrust());

			PluginInstall.InstalledEntries entries = installEntries(home, installer, appServer);

			requireThat(Files.readString(configuration), name).contains(SESSION_START_HASH).
				doesNotContain("trusted_content_hash");
			requireThat(entries.warnings().toString(), "warnings").contains("Codex may ask you to review");
		}
	}

	/**
	 * A Codex that keeps no content hash lists each of CAT's hooks with its declaration hash alone. Install writes
	 * nothing and succeeds, and its message names the program that it ran, by its path and the version that its
	 * {@code --version} prints, says that this Codex runs CAT's hooks by their declaration hash alone, and warns that a
	 * newer Codex may ask the user to review them.
	 *
	 * @throws IOException if a fixture cannot be written or read
	 */
	@Test
	public void namesCodexThatListsNoContentHash() throws IOException
	{
		// Requirement: R-I23, R-I68
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path home = cleanup.add(Files.createTempDirectory(testRoot(), "home-"));
			Path installer = plugin(home, VERSION, CAT_HOOKS);
			Path hooksFile = installer.getParent().getParent().resolve("hooks/hooks.json");
			Path configuration = home.resolve("config.toml");
			String original = "model = \"gpt\"\n\n" +
				"[hooks.state.\"" + SESSION_START + "\"]\ntrusted_hash = \"" + SESSION_START_HASH + "\"\n" +
				"trusted_content_hash = \"" + EARLIER_CONTENT_HASH + "\"\n\n" +
				trusted(POST_TOOL_USE, POST_TOOL_USE_HASH) + "\n" + trusted(SUBAGENT_START, SUBAGENT_START_HASH);
			Files.writeString(configuration, original);
			List<ObjectNode> listed = List.of(
				AppServerProgram.hook(POST_TOOL_USE, "plugin", "cat@cat", hooksFile, POST_TOOL_USE_HASH, "trusted"),
				AppServerProgram.hook(SESSION_START, "plugin", "cat@cat", hooksFile, SESSION_START_HASH, "trusted"),
				AppServerProgram.hook(SUBAGENT_START, "plugin", "cat@cat", hooksFile, SUBAGENT_START_HASH, "trusted"));
			HarnessCli cli = CodexProgram.cli(home, () -> AppServerProgram.listing(listed));

			PluginInstall.InstalledEntries entries = installEntries(home, installer, cli);

			requireThat(Files.readString(configuration), "configuration").isEqualTo(original);
			requireThat(entries.warnings().toString(), "warnings").
				contains(cli.program().toString()).
				contains(CodexProgram.versionAnswer().output().strip()).
				contains("declaration hash alone").
				contains("may ask you to review").
				doesNotContain("did not list");
		}
	}

	/**
	 * When the Codex program that install recorded is npm's launcher and Codex's app-server exits before it answers,
	 * install still succeeds, and its message gives the app-server's failure as it does for a native Codex, without
	 * calling the launcher a cause.
	 *
	 * @throws IOException if a fixture cannot be written or read
	 */
	@Test
	public void reportsAppServerFailureOfNpmCodexAsIs() throws IOException
	{
		// Requirement: R-I62, R-I68
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path home = cleanup.add(Files.createTempDirectory(testRoot(), "home-"));
			Path installer = plugin(home, VERSION, CAT_HOOKS);
			Path configuration = home.resolve("config.toml");
			Files.writeString(configuration, "model = \"gpt\"\n\n" + earlierTrust());
			Path root = cleanup.add(Files.createTempDirectory(testRoot(), "npm-")).toRealPath();
			Path launcher = NpmInstalls.codex(root.resolve("bin"), root.resolve("lib/node_modules"),
				Platform.current()).command();
			HarnessProgram.Answers codex = CodexProgram.answers(home);
			HarnessCli cli = HarnessProgram.cli(launcher, new HarnessProgram.Answers()
			{
				@Override
				public CommandResult answer(List<String> arguments) throws IOException
				{
					return codex.answer(arguments);
				}

				@Override
				public Process process(List<String> arguments) throws IOException
				{
					if (arguments.equals(List.of("app-server")))
						return AppServerProgram.exited();
					return codex.process(arguments);
				}
			});

			PluginInstall.InstalledEntries entries = installEntries(home, installer, cli);

			requireThat(Files.readString(configuration), "configuration").contains(SESSION_START_HASH).
				doesNotContain("trusted_content_hash");
			requireThat(entries.warnings().toString(), "warnings").contains("CAT could not ask Codex").
				contains("Codex's app-server exited before it answered").contains("Codex may ask you to review").
				doesNotContain("Node.js");
		}
	}

	/**
	 * When the Codex program that install recorded is npm's launcher, install records the content hashes that Codex
	 * lists and says nothing of the launcher.
	 *
	 * @throws IOException if a fixture cannot be written or read
	 */
	@Test
	public void recordsHashesFromNpmCodex() throws IOException
	{
		// Requirement: R-I62
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path home = cleanup.add(Files.createTempDirectory(testRoot(), "home-"));
			Path installer = plugin(home, VERSION, CAT_HOOKS);
			Path hooksFile = installer.getParent().getParent().resolve("hooks/hooks.json");
			Path configuration = home.resolve("config.toml");
			Files.writeString(configuration, "model = \"gpt\"\n\n" + earlierTrust());
			Path root = cleanup.add(Files.createTempDirectory(testRoot(), "npm-")).toRealPath();
			Path launcher = NpmInstalls.codex(root.resolve("bin"), root.resolve("lib/node_modules"),
				Platform.current()).command();
			List<ObjectNode> listed = List.of(
				AppServerProgram.hook(SESSION_START, "plugin", "cat@cat", hooksFile,
					SESSION_START_HASH + "/" + CONTENT_HASH, "trusted"),
				AppServerProgram.hook(POST_TOOL_USE, "plugin", "cat@cat", hooksFile,
					POST_TOOL_USE_HASH + "/" + CONTENT_HASH, "trusted"),
				AppServerProgram.hook(SUBAGENT_START, "plugin", "cat@cat", hooksFile,
					SUBAGENT_START_HASH + "/" + CONTENT_HASH, "trusted"));
			HarnessProgram.Answers codex = CodexProgram.answers(home);
			HarnessCli cli = HarnessProgram.cli(launcher, new HarnessProgram.Answers()
			{
				@Override
				public CommandResult answer(List<String> arguments) throws IOException
				{
					return codex.answer(arguments);
				}

				@Override
				public Process process(List<String> arguments) throws IOException
				{
					if (arguments.equals(List.of("app-server")))
						return AppServerProgram.listing(listed);
					return codex.process(arguments);
				}
			});

			PluginInstall.InstalledEntries entries = installEntries(home, installer, cli);

			requireThat(Files.readString(configuration), "configuration").contains("trusted_content_hash");
			requireThat(entries.notices().toString() + entries.warnings(), "sentences").doesNotContain("Node.js");
		}
	}

	/**
	 * Supplies app-servers that do not list the hooks.
	 *
	 * @return each case's name and its app-server
	 */
	@DataProvider
	public Object[][] unanswered()
	{
		Supplier<Process> exited = AppServerProgram::exited;
		Supplier<Process> refusing = () -> AppServerProgram.refusing("hooks/list is unavailable");
		return new Object[][]
			{
				{"exited", exited},
				{"refusing", refusing}
			};
	}

	/**
	 * Uninstalling removes the content hash that install wrote together with the declaration hash that it wrote in the
	 * same table, and leaves the rest of the file as it was.
	 *
	 * @throws IOException if a fixture cannot be written or read
	 */
	@Test
	public void uninstallRemovesContentHashWithTrust() throws IOException
	{
		// Requirement: R-I21
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path home = cleanup.add(Files.createTempDirectory(testRoot(), "home-"));
			Path installer = plugin(home, VERSION, CAT_HOOKS);
			Path hooksFile = installer.getParent().getParent().resolve("hooks/hooks.json");
			Path configuration = home.resolve("config.toml");
			String original = "model = \"gpt\"\n";
			Files.writeString(configuration, original + "\n" + earlierTrust());
			List<ObjectNode> listed = List.of(
				AppServerProgram.hook(SESSION_START, "plugin", "cat@cat", hooksFile,
					SESSION_START_HASH + "/" + CONTENT_HASH, "trusted"),
				AppServerProgram.hook(POST_TOOL_USE, "plugin", "cat@cat", hooksFile,
					POST_TOOL_USE_HASH + "/" + CONTENT_HASH, "trusted"),
				AppServerProgram.hook(SUBAGENT_START, "plugin", "cat@cat", hooksFile,
					SUBAGENT_START_HASH + "/" + CONTENT_HASH, "trusted"));
			PluginInstall.InstalledEntries entries = installEntries(home, installer,
				() -> AppServerProgram.listing(listed));
			String installed = Files.readString(configuration);
			requireThat(installed.split("trusted_content_hash = \"" + CONTENT_HASH, -1).length - 1, "contentHashes").
				isEqualTo(3);

			provider().removePermissions(home, entries.recorded(), replacer());

			requireThat(Files.readString(configuration), "removed").isEqualTo(original);
		}
	}

	/**
	 * A first install, which finds no table of CAT's hooks, writes no trust and does not ask Codex for hashes, because no
	 * hook has a trust to complete. Its message says that Codex will ask the user to review CAT's hooks, and names them.
	 *
	 * @throws IOException if a fixture cannot be written or read
	 */
	@Test
	public void firstInstallWritesNoTrust() throws IOException
	{
		// Requirement: R-I71
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path home = cleanup.add(Files.createTempDirectory(testRoot(), "home-"));
			Path installer = plugin(home, VERSION, CAT_HOOKS);
			Path configuration = home.resolve("config.toml");
			String original = "model = \"gpt\"\n";
			Files.writeString(configuration, original);

			PluginInstall.InstalledEntries entries = installEntries(home, installer, () ->
			{
				throw new AssertionError("The install asked Codex although no hook has trust to complete");
			});

			requireThat(Files.readString(configuration), "configuration").isEqualTo(original);
			requireThat(entries.recorded().keySet().stream().anyMatch(key -> key.startsWith("config.toml#hooks.state.")),
				"recordedTrust").isFalse();
			requireThat(entries.notices().toString(), "notices").contains("Codex will ask you to review").
				contains("session_start").contains("post_tool_use").contains("subagent_start").
				doesNotContain("recorded");
			requireThat(entries.warnings(), "warnings").isEmpty();
		}
	}

	/**
	 * An update to a build whose three hooks all have other hashes carries the trust that each hook's table holds to the
	 * new hashes, writes the content hash that Codex lists, keeps the user's other lines of those tables, and says
	 * nothing about the hooks or their trust.
	 *
	 * @throws IOException if a fixture cannot be written or read
	 */
	@Test
	public void updateCarriesTheTrustTheUserGave() throws IOException
	{
		// Requirement: R-I71
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path home = cleanup.add(Files.createTempDirectory(testRoot(), "home-"));
			Path installer = plugin(home, LATER_VERSION, LATER_HOOKS);
			Path hooksFile = installer.getParent().getParent().resolve("hooks/hooks.json");
			Path configuration = home.resolve("config.toml");
			Files.writeString(configuration, "model = \"gpt\"\n\n" +
				"[hooks.state.\"" + SESSION_START + "\"]\ntrusted_hash = \"" + EARLIER_HASH + "\"\nenabled = false\n" +
				"trusted_content_hash = \"" + EARLIER_CONTENT_HASH + "\"\n\n" +
				trusted(POST_TOOL_USE, EARLIER_HASH) + "\n" +
				"[hooks.state.\"" + SUBAGENT_START + "\"]\ntrusted_hash = \"" + EARLIER_HASH + "\"\n" +
				"trusted_content_hash = \"" + EARLIER_CONTENT_HASH + "\"\n");
			String sessionStart = declarationHash(home, installer, SESSION_START);
			String postToolUse = declarationHash(home, installer, POST_TOOL_USE);
			String subagentStart = declarationHash(home, installer, SUBAGENT_START);
			requireThat(List.of(sessionStart, postToolUse, subagentStart), "changed").
				doesNotContain(SESSION_START_HASH).doesNotContain(POST_TOOL_USE_HASH).
				doesNotContain(SUBAGENT_START_HASH);
			List<ObjectNode> listed = List.of(
				AppServerProgram.hook(SESSION_START, "plugin", "cat@cat", hooksFile,
					sessionStart + "/" + CONTENT_HASH, "modified"),
				AppServerProgram.hook(POST_TOOL_USE, "plugin", "cat@cat", hooksFile,
					postToolUse + "/" + CONTENT_HASH, "modified"),
				AppServerProgram.hook(SUBAGENT_START, "plugin", "cat@cat", hooksFile,
					subagentStart + "/" + CONTENT_HASH, "modified"));

			PluginInstall.InstalledEntries entries = installEntries(home, installer,
				() -> AppServerProgram.listing(listed));

			requireThat(Files.readString(configuration), "configuration").isEqualTo("model = \"gpt\"\n\n" +
				"[hooks.state.\"" + SESSION_START + "\"]\ntrusted_hash = \"" + sessionStart + "\"\nenabled = false\n" +
				"trusted_content_hash = \"" + CONTENT_HASH + "\"\n\n" +
				"[hooks.state.\"" + POST_TOOL_USE + "\"]\ntrusted_hash = \"" + postToolUse + "\"\n" +
				"trusted_content_hash = \"" + CONTENT_HASH + "\"\n\n" +
				"[hooks.state.\"" + SUBAGENT_START + "\"]\ntrusted_hash = \"" + subagentStart + "\"\n" +
				"trusted_content_hash = \"" + CONTENT_HASH + "\"\n");
			requireThat(entries.notices().toString(), "notices").doesNotContain("review").doesNotContain("Codex will ask");
			requireThat(entries.warnings(), "warnings").isEmpty();
		}
	}

	/**
	 * An update leaves a hook that has no table, because the user never trusted it or because the build adds it, without
	 * trust, carries the trust of the hook that has one, and says that Codex will ask the user to review the other two
	 * hooks, by name.
	 *
	 * @throws IOException if a fixture cannot be written or read
	 */
	@Test
	public void updateLeavesUntrustedHooksForCodex() throws IOException
	{
		// Requirement: R-I71
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path home = cleanup.add(Files.createTempDirectory(testRoot(), "home-"));
			Path installer = plugin(home, LATER_VERSION, LATER_HOOKS);
			Path hooksFile = installer.getParent().getParent().resolve("hooks/hooks.json");
			Path configuration = home.resolve("config.toml");
			Files.writeString(configuration, "model = \"gpt\"\n\n" + trusted(SUBAGENT_START, EARLIER_HASH));
			String subagentStart = declarationHash(home, installer, SUBAGENT_START);
			List<ObjectNode> listed = List.of(
				AppServerProgram.hook(SESSION_START, "plugin", "cat@cat", hooksFile,
					declarationHash(home, installer, SESSION_START) + "/" + CONTENT_HASH, "untrusted"),
				AppServerProgram.hook(POST_TOOL_USE, "plugin", "cat@cat", hooksFile,
					declarationHash(home, installer, POST_TOOL_USE) + "/" + CONTENT_HASH, "untrusted"),
				AppServerProgram.hook(SUBAGENT_START, "plugin", "cat@cat", hooksFile,
					subagentStart + "/" + CONTENT_HASH, "modified"));

			PluginInstall.InstalledEntries entries = installEntries(home, installer,
				() -> AppServerProgram.listing(listed));

			requireThat(Files.readString(configuration), "configuration").isEqualTo("model = \"gpt\"\n\n" +
				"[hooks.state.\"" + SUBAGENT_START + "\"]\ntrusted_hash = \"" + subagentStart + "\"\n" +
				"trusted_content_hash = \"" + CONTENT_HASH + "\"\n");
			requireThat(entries.notices().toString(), "notices").contains("Codex will ask you to review").
				contains("session_start").contains("post_tool_use").doesNotContain("subagent_start");
			requireThat(entries.warnings(), "warnings").isEmpty();
		}
	}

	/**
	 * A trial home, which no user reviews, trusts the declaration hash of every hook of CAT's plugin, as install did
	 * before it carried only the trust that the user gave.
	 *
	 * @throws IOException if a fixture cannot be written or read
	 */
	@Test
	public void trialHomeTrustsEveryHook() throws IOException
	{
		// Requirement: R-I71
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path home = cleanup.add(Files.createTempDirectory(testRoot(), "home-"));
			Path installer = plugin(home, VERSION, CAT_HOOKS);

			Map<String, List<String>> added = new CodexIntegration().installTrialPermissions(
				permissionEnvironment(home), home, installer, replacer());

			requireThat(Files.readString(home.resolve("config.toml")), "configuration").isEqualTo(
				trusted(SESSION_START, SESSION_START_HASH) + "\n" + trusted(POST_TOOL_USE, POST_TOOL_USE_HASH) + "\n" +
					trusted(SUBAGENT_START, SUBAGENT_START_HASH));
			requireThat(added.keySet().stream().filter(key -> key.startsWith("config.toml#hooks.state.")).count(),
				"recordedHooks").isEqualTo(3L);
		}
	}

	/**
	 * Installs the entries of a plugin version as install, update and repair do after registration.
	 *
	 * @param home      the Codex home
	 * @param installer the plugin version's installer launcher
	 * @param appServer starts the process of Codex's app-server
	 * @return the installed entries
	 * @throws IOException if an entry cannot be installed
	 */
	private static PluginInstall.InstalledEntries installEntries(Path home, Path installer,
		Supplier<Process> appServer) throws IOException
	{
		return installEntries(home, installer, CodexProgram.cli(home, appServer));
	}

	/**
	 * Installs the entries of a plugin version as install, update and repair do after registration, running Codex's
	 * program through a runner.
	 *
	 * @param home      the Codex home
	 * @param installer the plugin version's installer launcher
	 * @param cli       runs Codex's program
	 * @return the installed entries
	 * @throws IOException if an entry cannot be installed
	 */
	private static PluginInstall.InstalledEntries installEntries(Path home, Path installer, HarnessCli cli)
		throws IOException
	{
		HarnessIntegration provider = provider();
		Path locks = home.resolveSibling("user/.cat/locks");
		return new PluginInstall(provider, cli, replacer(), NO_WAIT).
			installEntries(permissionEnvironment(home), home, installer, provider.installation(home), List.of(),
				locks, locks.resolveSibling("sessions"), List.of(), false);
	}

	/**
	 * Returns the hash that Codex computes for a hook of a plugin version.
	 *
	 * @param home      the Codex home
	 * @param installer the plugin version's installer launcher
	 * @param key       the hook's key
	 * @return the hash
	 * @throws IOException if the plugin's hooks cannot be read
	 */
	private static String declarationHash(Path home, Path installer, String key) throws IOException
	{
		return provider().permissions(permissionEnvironment(home), installer).
			get("config.toml#hooks.state.\"" + key + "\".trusted_hash").getFirst();
	}

	/**
	 * Returns the tables in which the user trusted each of CAT's three hooks as an earlier build declared it.
	 *
	 * @return the tables, ending with a line terminator
	 */
	private static String earlierTrust()
	{
		return trusted(SESSION_START, EARLIER_HASH) + "\n" + trusted(POST_TOOL_USE, EARLIER_HASH) + "\n" +
			trusted(SUBAGENT_START, EARLIER_HASH);
	}

	/**
	 * Returns the table that records the trust of a hook.
	 *
	 * @param key  the hook's key in Codex's configuration
	 * @param hash the hash that Codex trusts
	 * @return the table, ending with a line terminator
	 */
	private static String trusted(String key, String hash)
	{
		return "[hooks.state.\"" + key + "\"]\ntrusted_hash = \"" + hash + "\"\n";
	}

	/**
	 * Returns the hooks file of a plugin whose only hook is a SessionStart handler.
	 *
	 * @param handler the handler
	 * @return the hooks file
	 */
	private static String sessionStart(ObjectNode handler)
	{
		ObjectNode group = JSON.createObjectNode().put("matcher", "^(startup|resume|clear|compact)$");
		group.putArray("hooks").add(handler);
		ObjectNode file = JSON.createObjectNode();
		file.putObject("hooks").putArray("SessionStart").add(group);
		return JSON.writeValueAsString(file);
	}

	/**
	 * Writes the hooks of CAT's plugin into the folder that Codex gives a plugin version.
	 *
	 * @param home    the Codex home
	 * @param version the plugin version
	 * @param hooks   the content of the plugin's {@code hooks/hooks.json}
	 * @return the plugin version's installer launcher
	 * @throws IOException if a file cannot be written
	 */
	private static Path plugin(Path home, String version, String hooks) throws IOException
	{
		Path folder = home.resolve("plugins/cache/cat/cat").resolve(version);
		Files.createDirectories(folder.resolve(".codex-plugin"));
		Files.writeString(folder.resolve(".codex-plugin/plugin.json"), "{\"name\": \"cat\", \"hooks\": " +
			"\"./hooks/hooks.json\"}");
		Files.createDirectories(folder.resolve("hooks"));
		Files.writeString(folder.resolve("hooks/hooks.json"), hooks);
		Path installer = folder.resolve("bin/installer");
		if (Platform.current().isWindows())
			installer = installer.resolveSibling("installer.ps1");
		return installer;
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
