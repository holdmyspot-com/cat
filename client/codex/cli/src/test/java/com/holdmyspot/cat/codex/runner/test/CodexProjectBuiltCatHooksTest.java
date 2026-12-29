package com.holdmyspot.cat.codex.runner.test;

import com.holdmyspot.cat.codex.layout.CodexSystemFolder;
import com.holdmyspot.cat.codex.optimizer.CodexHookProcess;
import com.holdmyspot.cat.codex.runner.CodexHookConfinement;
import com.holdmyspot.cat.codex.runner.CodexPluginHooks;
import com.holdmyspot.cat.codex.runner.CodexRunner;
import com.holdmyspot.cat.codex.runner.CodexStartupHookComparison;
import com.holdmyspot.cat.common.ExecutableFiles;
import com.holdmyspot.cat.common.HarnessExecutable;
import com.holdmyspot.cat.common.Platform;
import com.holdmyspot.cat.common.ShellQuoting;
import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.fakes.test.ManualClock;
import com.holdmyspot.cat.common.fakes.test.TestJvmScope;
import com.holdmyspot.cat.common.optimizer.port.HookInspection;
import com.holdmyspot.cat.common.optimizer.port.HookPair;
import com.holdmyspot.cat.common.runner.AbstractHarnessRunnerScope;
import com.holdmyspot.cat.common.runner.HarnessEnvironment;
import com.holdmyspot.cat.common.runner.HeartbeatTicker;
import com.holdmyspot.cat.common.runner.TrialPluginInput;
import com.holdmyspot.cat.common.runner.fakes.test.FakeHarnessCli;
import com.holdmyspot.cat.common.runner.policy.ChildPolicy;
import com.holdmyspot.cat.common.runner.policy.HostAccess;
import com.holdmyspot.cat.common.runner.policy.ParentPolicy;
import com.holdmyspot.cat.common.runner.policy.ParentWrites;
import com.holdmyspot.cat.common.runner.policy.SessionRefusedException;
import com.holdmyspot.cat.common.runner.policy.WriteUncertainty;
import com.holdmyspot.cat.common.secrets.ExecutableFilesSecrets;
import com.holdmyspot.cat.common.test.ExitedProcess;
import java.io.File;
import java.io.IOException;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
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
import static org.testng.Assert.expectThrows;

/**
 * Verifies which of the user's Codex hook approvals reach the trial copy of a plugin that the project builds or that is
 * a copy of one that the user installed. CAT's own plugin, built from the project, and a copy of the installed
 * {@code cat@cat} inherit the user's approvals of the installed {@code cat@cat} hooks by declaration hash, although
 * their plugin files differ from the installed ones; a copy of another installed plugin with other content, and any
 * other project-built plugin, inherit none.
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
	private static final String RESUMED_SENTENCE =
		"A resumed session keeps the approvals that its start copied, so start a new session afterwards.";
	private static final String INSTALLED_ARTIFACT = "sha256:" + "d".repeat(64);
	private static final String TRIAL_ARTIFACT = "sha256:" + "e".repeat(64);
	private static final String CODEX_HOME = "CODEX_HOME";
	private static final String SET_CODEX_HOME = "shell_environment_policy.set.CODEX_HOME=";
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
	 * Returns each program that a comparison starts outside a sandbox, with the confinement that starts it.
	 *
	 * @return the confinements and program names
	 */
	@DataProvider
	public static Object[][] linkedPrograms()
	{
		return new Object[][]
		{
			{Confinement.BUBBLEWRAP, "bwrap"},
			{Confinement.BUBBLEWRAP, "codex"},
			{Confinement.MACOS, "codex"},
			{Confinement.WINDOWS, "codex"},
			{Confinement.BROKERED_MACOS, "codex"}
		};
	}

	/**
	 * A comparison is refused when the launcher's {@code PATH} names one of its programs through a link that the
	 * session's commands can replace, although the link leads to a program that they cannot write, and the refusal
	 * names the link and what to change.
	 *
	 * @param confinement the sandbox that confines Codex
	 * @param program     the name of the program that the link stands for
	 * @throws IOException if the fixture cannot be written
	 */
	@Test(dataProvider = "linkedPrograms")
	public void refusesProgramThroughWritableLink(Confinement confinement, String program) throws IOException
	{
		try (Fixture fixture = new Fixture(CAT_REPOSITORY, confinement))
		{
			IOException refusal = expectThrows(IOException.class, () -> fixture.resolveThroughWritableLink(program));

			requireThat(refusal.getMessage(), "message").contains(fixture.root.resolve("tools").resolve(program).toString()).
				contains(refusal.getCause().getMessage());
		}
	}

	/**
	 * A comparison is refused its {@code bwrap} when the session's commands may write more than CAT read and nothing
	 * keeps {@code bwrap} from them.
	 *
	 * @throws IOException if the fixture cannot be written
	 */
	@Test
	public void refusesBubblewrapUnderUnreadWrites() throws IOException
	{
		try (Fixture fixture = new Fixture(CAT_REPOSITORY, Confinement.BUBBLEWRAP))
		{
			IOException refusal = expectThrows(IOException.class, fixture::resolveUnderUnreadWrites);

			requireThat(refusal.getMessage(), "message").contains(fixture.bin.resolve("bwrap").toString()).
				contains(refusal.getCause().getMessage());
		}
	}

	/**
	 * A comparison is refused its {@code bwrap} when the session's commands may write more than CAT read and the
	 * {@code PATH} names it through a link that nothing keeps from them. The refusal names that {@code bwrap}, although
	 * what nothing keeps from the commands is the folder that holds the link.
	 *
	 * @throws IOException if the fixture cannot be written
	 */
	@Test
	public void namesBubblewrapBehindUnkeptLink() throws IOException
	{
		try (Fixture fixture = new Fixture(CAT_REPOSITORY, Confinement.BUBBLEWRAP))
		{
			IOException refusal = expectThrows(IOException.class, fixture::resolveThroughUnkeptLink);

			requireThat(refusal.getMessage(), "message").contains(fixture.root.resolve("tools/bwrap").toString()).
				contains(refusal.getCause().getMessage());
		}
	}

	/**
	 * A start lists the hooks with the Codex that the runner found, not with one that has since appeared earlier on the
	 * launcher's {@code PATH}.
	 *
	 * @throws IOException if the fixture cannot be written or the hooks cannot be bound
	 */
	@Test
	public void listsHooksWithRunnersCodexAtStart() throws IOException
	{
		try (Fixture fixture = new Fixture(CAT_REPOSITORY, Confinement.BUBBLEWRAP))
		{
			fixture.declareHooks();
			HarnessExecutable runners = Fixture.codexIn(fixture.bin);
			Path tools = Files.createDirectory(fixture.root.resolve("tools"));
			Fixture.addCodex(tools);

			fixture.bindAtLaunch(runners, tools + File.pathSeparator + fixture.bin,
				fixture.bound(List.of(fixture.comparison), List.of()));

			requireThat(fixture.listedPrograms(), "listedPrograms").
				isEqualTo(List.of(fixture.bin.resolve("codex").toString()));
		}
	}

	/**
	 * A resume lists the hooks with the Codex that the runner found, not with one that has since appeared earlier on the
	 * launcher's {@code PATH}.
	 *
	 * @throws IOException if the fixture cannot be written or the hooks cannot be resumed
	 */
	@Test
	public void listsHooksWithRunnersCodexAtResume() throws IOException
	{
		try (Fixture fixture = new Fixture(CAT_REPOSITORY, Confinement.BUBBLEWRAP))
		{
			fixture.declareHooks();
			fixture.listOwnerHooksAs("modified", HOOKS);
			fixture.bindAtLaunch(fixture.bin);
			fixture.commands.clear();
			HarnessExecutable runners = Fixture.codexIn(fixture.bin);
			Path tools = Files.createDirectory(fixture.root.resolve("tools"));
			Fixture.addCodex(tools);

			fixture.bindAtResume(runners, tools + File.pathSeparator + fixture.bin);

			requireThat(fixture.listedPrograms(), "listedPrograms").
				isEqualTo(List.of(fixture.bin.resolve("codex").toString()));
		}
	}

	/**
	 * A start whose runner found Codex by a relative path, as through a relative {@code PATH} entry, lists the hooks
	 * with that program's absolute path, because a listing starts in another working directory.
	 *
	 * @throws IOException if the fixture cannot be written or the hooks cannot be bound
	 */
	@Test
	public void listsHooksWithCodexOnRelativePath() throws IOException
	{
		try (Fixture fixture = new Fixture(CAT_REPOSITORY, Confinement.BUBBLEWRAP))
		{
			fixture.declareHooks();
			// No file is needed: a relative program is taken as found, and the fixture's launcher only records it
			Path relative = Path.of("tools/codex");
			String path = fixture.bin.toString();
			HarnessExecutable codex = HarnessExecutable.resolve(relative, Platform.current(), Map.of("PATH", path));

			fixture.bindAtLaunch(codex, path, fixture.bound(List.of(fixture.comparison), List.of()));

			List<Path> listed = fixture.listedPrograms().stream().map(Path::of).toList();
			requireThat(listed, "listedPrograms").size().isEqualTo(1);
			Path program = listed.getFirst();
			requireThat(program, "program").isAbsolute();
			requireThat(program.subpath(program.getNameCount() - 2, program.getNameCount()), "lastNames").
				isEqualTo(relative);
		}
	}

	/**
	 * A comparison lists the hooks with the Codex that installed the plugins, not with one that appears earlier on the
	 * launcher's {@code PATH} during the installation.
	 *
	 * @throws IOException          if the fixture cannot be written or the comparison fails
	 * @throws InterruptedException if the comparison is interrupted
	 */
	@Test
	public void listsHooksWithInstallingCodex() throws IOException, InterruptedException
	{
		try (Fixture fixture = new Fixture(CAT_REPOSITORY, Confinement.BUBBLEWRAP))
		{
			fixture.declareHooks();

			fixture.resolveWhileCodexAppears();

			requireThat(fixture.listedPrograms(), "listedPrograms").
				isEqualTo(List.of(fixture.bin.resolve("codex").toString()));
		}
	}

	/**
	 * Neither a start nor a resume asks Codex about hook approvals under a {@code bwrap} that the commands of a
	 * sandboxed session above the launch may change.
	 *
	 * @throws IOException if the fixture cannot be written
	 */
	@Test
	public void refusesBubblewrapThatParentMayWrite() throws IOException
	{
		try (Fixture fixture = new Fixture(CAT_REPOSITORY, Confinement.BUBBLEWRAP))
		{
			ChildPolicy bound = fixture.bound(List.of(fixture.comparison), List.of()).
				withParentWrites(List.of(new ParentWrites(List.of(fixture.bin), List.of(), List.of(), Set.of())));

			SessionRefusedException start = expectThrows(SessionRefusedException.class,
				() -> fixture.bindNoPlugins(bound, false));
			SessionRefusedException resume = expectThrows(SessionRefusedException.class,
				() -> fixture.bindNoPlugins(bound, true));

			requireThat(start.getMessage(), "start").contains("CAT will not run " + fixture.bin.resolve("bwrap"));
			requireThat(resume.getMessage(), "resume").contains("CAT will not run " + fixture.bin.resolve("bwrap"));
		}
	}

	/**
	 * A launch is refused when the folder of the installed CAT is a link that the session's commands can replace,
	 * although the link leads to a copy that they cannot write.
	 *
	 * @throws IOException if the fixture cannot be written or the launch is refused
	 */
	@Test(expectedExceptions = IOException.class,
		expectedExceptionsMessageRegExp = "Codex could not verify a protected source for trial hook approval")
	public void refusesInstalledCopyThroughWritableLink() throws IOException
	{
		try (Fixture fixture = new Fixture(CAT_REPOSITORY, Confinement.BUBBLEWRAP))
		{
			Path versions = fixture.linkInstalledCopy();

			fixture.bindAtLaunch(fixture.bin, fixture.bound(List.of(fixture.comparison, versions), List.of()));
		}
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
	 * A trial copy of the installed CAT whose plugin files differ from the installed ones receives the user's approvals
	 * of the hooks whose declarations are identical, so the startup comparison checks its SessionStart hook and reports
	 * no hook as unapproved.
	 *
	 * @param confinement the sandbox that confines Codex
	 * @throws IOException          if the fixture cannot be written or the comparison fails
	 * @throws InterruptedException if the comparison is interrupted
	 */
	@Test(dataProvider = "confinements")
	public void carriesUserCatApprovalsToInstalledCopy(Confinement confinement) throws IOException,
		InterruptedException
	{
		// Requirement: R-I281
		try (Fixture fixture = new Fixture(TrialPlugin.copyOfInstalledCat(), confinement))
		{
			HookInspection inspection = fixture.resolve();

			requireThat(inspection.unapproved(), "unapproved").isEqualTo(Optional.of(List.of()));
			requireThat(inspection.pairs().size(), "comparedStartupHooks").isEqualTo(1);
			JsonNode state = fixture.trialHookState();
			for (NativeHook hook : HOOKS)
			{
				requireThat(state.path(hook.key(CAT_ID)).path("trusted_hash").asString(""), hook.event()).
					isEqualTo(hook.declaration());
			}
		}
	}

	/**
	 * A launch with a copy of the installed CAT records each approved hook with the hash that Codex lists for the copy,
	 * and reports no missing approval.
	 *
	 * @throws IOException if the fixture cannot be written or the hooks cannot be bound
	 */
	@Test
	public void launchBindsInstalledCopy() throws IOException
	{
		// Requirement: R-I281
		try (Fixture fixture = new Fixture(TrialPlugin.copyOfInstalledCat(), Confinement.BUBBLEWRAP))
		{
			fixture.declareHooks();

			List<String> notices = fixture.bindAtLaunch(fixture.bin);

			requireThat(notices, "notices").isEmpty();
			requireThat(fixture.savedBindings(), "savedBindings").isEqualTo(catCopyBindings());
		}
	}

	/**
	 * A resume of a session that started with a copy of the installed CAT keeps the hooks and hashes that the start
	 * recorded, and reports no missing approval.
	 *
	 * @throws IOException if the fixture cannot be written or the hooks cannot be bound or resumed
	 */
	@Test
	public void resumesInstalledCopy() throws IOException
	{
		// Requirement: R-I283
		try (Fixture fixture = new Fixture(TrialPlugin.copyOfInstalledCat(), Confinement.BUBBLEWRAP))
		{
			fixture.declareHooks();
			fixture.bindAtLaunch(fixture.bin);
			StringWriter notices = new StringWriter();

			Map<String, String> resumed = fixture.resume(Fixture.codexIn(fixture.bin), fixture.bin.toString(), notices);

			requireThat(notices.toString(), "notices").isEmpty();
			requireThat(resumed, "resumed").isEqualTo(catCopyBindings());
		}
	}

	/**
	 * A copy of the installed CAT in which one hook's declaration differs gets no approval of that hook, and the
	 * approval of each other hook.
	 *
	 * @throws IOException          if the fixture cannot be written or the comparison fails
	 * @throws InterruptedException if the comparison is interrupted
	 */
	@Test
	public void changedDeclarationLeavesHookUnapproved() throws IOException, InterruptedException
	{
		// Requirement: R-I282
		try (Fixture fixture = new Fixture(TrialPlugin.copyOfInstalledCat(), Confinement.BUBBLEWRAP))
		{
			fixture.declareInTrial(HOOKS.get(1), "sha256:" + "0".repeat(64));

			HookInspection inspection = fixture.resolve();

			requireOnlyPostToolUseUnapproved(inspection, fixture.trialHookState());
		}
	}

	/**
	 * Returns the ways in which the user's Codex does not hold a hook as approved.
	 *
	 * @return each way
	 */
	@DataProvider
	public static Object[][] approvalGaps()
	{
		return new Object[][]
		{
			{ApprovalGap.ABSENT},
			{ApprovalGap.MODIFIED},
			{ApprovalGap.UNTRUSTED},
			{ApprovalGap.OF_OTHER_DECLARATION}
		};
	}

	/**
	 * A copy of the installed CAT gets no approval of a hook that the user's Codex does not hold as approved, and the
	 * approval of each other hook.
	 *
	 * @param gap why the user's Codex does not hold one hook as approved
	 * @throws IOException          if the fixture cannot be written or the comparison fails
	 * @throws InterruptedException if the comparison is interrupted
	 */
	@Test(dataProvider = "approvalGaps")
	public void unapprovedHookStaysUnapproved(ApprovalGap gap) throws IOException, InterruptedException
	{
		// Requirement: R-I282
		try (Fixture fixture = new Fixture(TrialPlugin.copyOfInstalledCat(), Confinement.BUBBLEWRAP))
		{
			NativeHook hook = HOOKS.get(1);
			switch (gap)
			{
				case ABSENT -> fixture.removeOwnerApproval(hook);
				case MODIFIED -> fixture.listOwnerHooksAs("modified", List.of(hook));
				case UNTRUSTED -> fixture.listOwnerHooksAs("untrusted", List.of(hook));
				case OF_OTHER_DECLARATION -> fixture.approveForOwner(hook, "sha256:" + "0".repeat(64));
			}

			HookInspection inspection = fixture.resolve();

			requireOnlyPostToolUseUnapproved(inspection, fixture.trialHookState());
		}
	}

	/**
	 * Returns installed plugins that have some, but not all, of the installed CAT's ID, name and repository.
	 *
	 * @return the ID of each plugin's installation, the name in its manifest and its {@code repository}
	 */
	@DataProvider
	public static Object[][] pluginsOtherThanInstalledCat()
	{
		return new Object[][]
		{
			{CAT_ID, "cat", "https://example.com/other/cat"},
			{"cat@other-market", "cat", CAT_REPOSITORY},
			{CAT_ID, "cat-fork", CAT_REPOSITORY}
		};
	}

	/**
	 * A copy of an installed plugin that is not the installed CAT, with other content than the installation, gets no
	 * approval although its hook declarations are identical.
	 *
	 * @param installedId the ID of the user's installation
	 * @param name        the name in the plugin's manifest
	 * @param repository  the {@code repository} in the plugin's manifest
	 * @throws IOException          if the fixture cannot be written or the comparison fails
	 * @throws InterruptedException if the comparison is interrupted
	 */
	@Test(dataProvider = "pluginsOtherThanInstalledCat")
	public void otherPluginsCopyNeedsSameArtifact(String installedId, String name, String repository)
		throws IOException, InterruptedException
	{
		// Requirement: R-I282
		TrialPlugin plugin = new TrialPlugin(Optional.of(installedId), name, repository);
		try (Fixture fixture = new Fixture(plugin, Confinement.BUBBLEWRAP))
		{
			HookInspection inspection = fixture.resolve();

			requireThat(inspection.unapproved().orElseThrow().size(), "unapproved").isEqualTo(HOOKS.size());
			requireThat(inspection.pairs(), "comparedStartupHooks").isEmpty();
			requireThat(fixture.trialHookState().isEmpty(), "trialApprovals").isTrue();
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
	 * @return the status that Codex lists for each hook of the user's installed CAT, and how the notice names those
	 *   statuses
	 */
	@DataProvider
	public static Object[][] distrustedStatuses()
	{
		return new Object[][]
		{
			{List.of("modified", "modified", "modified"), "modified"},
			{List.of("untrusted", "untrusted", "untrusted"), "untrusted"},
			{List.of("untrusted", "modified", "untrusted"), "modified and untrusted"}
		};
	}

	/**
	 * A launch that binds no approval for a CAT plugin that has hooks tells the person who started it, in one line, that
	 * the hooks do not run, which statuses their Codex reported, and which command, run with which Codex home, approves
	 * them, without quoting the configuration's hashes.
	 *
	 * @param statuses the status that the user's Codex lists for each of CAT's hooks
	 * @param named    how the notice names the statuses
	 * @throws IOException if the fixture cannot be written or the hooks cannot be bound
	 */
	@Test(dataProvider = "distrustedStatuses")
	public void warnsWhenNoCatHookIsBound(List<String> statuses, String named) throws IOException
	{
		try (Fixture fixture = new Fixture(CAT_REPOSITORY, Confinement.BUBBLEWRAP))
		{
			fixture.declareHooks();
			for (int i = 0; i < HOOKS.size(); ++i)
				fixture.listOwnerHooksAs(statuses.get(i), List.of(HOOKS.get(i)));

			List<String> notices = fixture.bindAtLaunch(fixture.bin);

			requireThat(notices.size(), "notices.size()").withContext(notices, "notices").isEqualTo(1);
			requireThat(notices.getFirst(), "notice").
				contains("copied no approval of CAT's hooks into the session's Codex home").
				contains("CAT's hooks do not run in this session").
				contains("Codex reports them as " + named + ".").
				contains("run `" + fixture.approvalCommand() + "`, open `/hooks` and approve CAT's hooks").
				doesNotContain("sha256");
			requireThat(fixture.trialHookState().isEmpty(), "trialApprovals").isTrue();
		}
	}

	/**
	 * The command that the notice gives reaches the same Codex home and program when their paths hold spaces and
	 * quotes.
	 *
	 * @throws IOException if the fixture cannot be written or the hooks cannot be bound
	 */
	@Test
	public void quotesPathsInApprovalCommand() throws IOException
	{
		try (Fixture fixture = new Fixture(TrialPlugin.builtByProject(CAT_REPOSITORY),
			Confinement.BUBBLEWRAP, null, "owner's tools"))
		{
			fixture.declareHooks();
			fixture.listOwnerHooksAs("modified", HOOKS);

			List<String> notices = fixture.bindAtLaunch(fixture.bin);

			String folder = fixture.root + "/owner'\"'\"'s tools";
			requireThat(notices.size(), "notices.size()").withContext(notices, "notices").isEqualTo(1);
			requireThat(notices.getFirst(), "notice").
				contains("run `CODEX_HOME='" + folder + "/host' '" + folder + "/bin/codex'`");
		}
	}

	/**
	 * A launch whose user's Codex lists none of CAT's hooks says so, without naming a status that Codex did not report.
	 *
	 * @throws IOException if the fixture cannot be written or the hooks cannot be bound
	 */
	@Test
	public void warnsWhenNoCatHookIsListed() throws IOException
	{
		try (Fixture fixture = new Fixture(CAT_REPOSITORY, Confinement.BUBBLEWRAP))
		{
			fixture.declareHooks();
			fixture.unlistOwnerHooks();

			List<String> notices = fixture.bindAtLaunch(fixture.bin);

			requireThat(notices.size(), "notices.size()").withContext(notices, "notices").isEqualTo(1);
			requireThat(notices.getFirst(), "notice").
				contains("Codex lists no hook of cat@cat").
				contains("run `" + fixture.approvalCommand() + "`, open `/hooks`").
				doesNotContain("modified").
				doesNotContain("untrusted");
		}
	}

	/**
	 * A launch whose user's Codex lists hashes that leave out the plugin's files says that the runner cannot copy an
	 * approval of them, instead of asking the user to approve them.
	 *
	 * @throws IOException if the fixture cannot be written or the hooks cannot be bound
	 */
	@Test
	public void warnsThatHashesLackPluginFiles() throws IOException
	{
		try (Fixture fixture = new Fixture(CAT_REPOSITORY, Confinement.BUBBLEWRAP))
		{
			fixture.declareHooks();
			fixture.listHashesWithoutPluginFiles();

			List<String> notices = fixture.bindAtLaunch(fixture.bin);

			requireThat(notices.size(), "notices.size()").withContext(notices, "notices").isEqualTo(1);
			requireThat(notices.getFirst(), "notice").
				contains("Codex reports them as trusted, with hashes that do not include the plugin's files").
				contains("`" + fixture.approvalCommand() + "`").
				doesNotContain("approve CAT's hooks").
				doesNotContain("sha256");
		}
	}

	/**
	 * A launch that binds nothing although the user's Codex reports CAT's hooks as trusted says both, instead of asking
	 * the user to approve hooks that are approved.
	 *
	 * @throws IOException if the fixture cannot be written or the hooks cannot be bound
	 */
	@Test
	public void warnsThatTrustedHooksAreNotCopied() throws IOException
	{
		try (Fixture fixture = new Fixture(CAT_REPOSITORY, Confinement.BUBBLEWRAP, "sha256:" + "0".repeat(64)))
		{
			fixture.declareHooks();
			fixture.listOwnerHooksAs("trusted", HOOKS);

			List<String> notices = fixture.bindAtLaunch(fixture.bin);

			requireThat(notices.size(), "notices.size()").withContext(notices, "notices").isEqualTo(1);
			requireThat(notices.getFirst(), "notice").
				contains("Codex reports them as trusted, yet this session has no approval of them").
				contains("`" + fixture.approvalCommand() + "`").
				doesNotContain("/hooks").
				doesNotContain("sha256");
		}
	}

	/**
	 * A launch whose user's Codex lists CAT's hooks with a blank trust status says that there is none, instead of
	 * naming a status.
	 *
	 * @throws IOException if the fixture cannot be written or the hooks cannot be bound
	 */
	@Test
	public void warnsThatHooksHaveNoTrustStatus() throws IOException
	{
		try (Fixture fixture = new Fixture(CAT_REPOSITORY, Confinement.BUBBLEWRAP))
		{
			fixture.declareHooks();
			fixture.listOwnerHooksAs("", HOOKS);

			List<String> notices = fixture.bindAtLaunch(fixture.bin);

			requireThat(notices.size(), "notices.size()").withContext(notices, "notices").isEqualTo(1);
			String command = fixture.approvalCommand();
			requireThat(notices.getFirst(), "notice").
				contains("Codex lists them without a trust status.").
				contains("run `" + command + "`");
			// The command holds paths, whose names are not statuses that the notice reports
			requireThat(notices.getFirst().replace(command, ""), "noticeWithoutCommand").
				doesNotContain("modified").
				doesNotContain("untrusted").
				doesNotContain("trusted");
		}
	}

	/**
	 * A launch whose user's Codex lists hashes that leave out the plugin's files, with a blank trust status, reports the
	 * hashes without naming a status.
	 *
	 * @throws IOException if the fixture cannot be written or the hooks cannot be bound
	 */
	@Test
	public void warnsThatHashesLackFilesAndStatus() throws IOException
	{
		try (Fixture fixture = new Fixture(CAT_REPOSITORY, Confinement.BUBBLEWRAP))
		{
			fixture.declareHooks();
			fixture.listOwnerHooksAs("", HOOKS);
			fixture.listHashesWithoutPluginFiles();

			List<String> notices = fixture.bindAtLaunch(fixture.bin);

			requireThat(notices.size(), "notices.size()").withContext(notices, "notices").isEqualTo(1);
			String command = fixture.approvalCommand();
			requireThat(notices.getFirst(), "notice").
				contains("Codex lists them with hashes that do not include the plugin's files").
				contains("run `" + command + "`");
			// The command holds paths, whose names are not statuses that the notice reports
			requireThat(notices.getFirst().replace(command, ""), "noticeWithoutCommand").
				doesNotContain("modified").
				doesNotContain("untrusted").
				doesNotContain("trusted");
		}
	}

	/**
	 * A launch whose user's configuration holds no approval of CAT's hooks, so that the runner does not ask Codex about
	 * them, says what it found instead of a status.
	 *
	 * @throws IOException if the fixture cannot be written or the hooks cannot be bound
	 */
	@Test
	public void warnsThatNoApprovalIsRecorded() throws IOException
	{
		try (Fixture fixture = new Fixture(CAT_REPOSITORY, Confinement.BUBBLEWRAP))
		{
			fixture.declareHooks();
			fixture.removeOwnerApprovals();

			List<String> notices = fixture.bindAtLaunch(fixture.bin);

			requireThat(notices.size(), "notices.size()").withContext(notices, "notices").isEqualTo(1);
			requireThat(notices.getFirst(), "notice").
				contains("did not ask Codex").
				contains("no approval of a hook of cat@cat that it can copy in " + fixture.host.resolve("config.toml")).
				contains("run `" + fixture.approvalCommand() + "`, open `/hooks` and approve CAT's hooks").
				doesNotContain("modified").
				doesNotContain("untrusted");
		}
	}

	/**
	 * A launch whose session may not read the user's configuration says so, and asks for no approval, which would
	 * change nothing.
	 *
	 * @throws IOException if the fixture cannot be written or the hooks cannot be bound
	 */
	@Test
	public void warnsThatConfigurationIsUnreadable() throws IOException
	{
		try (Fixture fixture = new Fixture(CAT_REPOSITORY, Confinement.BUBBLEWRAP))
		{
			fixture.declareHooks();
			Path configuration = fixture.host.resolve("config.toml");

			List<String> notices = fixture.bindAtLaunch(fixture.bin, fixture.bound(List.of(fixture.comparison),
				List.of(configuration)));

			requireThat(notices.size(), "notices.size()").withContext(notices, "notices").isEqualTo(1);
			requireThat(notices.getFirst(), "notice").
				contains("this session may not read " + configuration).
				doesNotContain("/hooks");
		}
	}

	/**
	 * A launch from a session whose commands may write the user's configuration says so, and asks for no approval,
	 * which would change nothing.
	 *
	 * @throws IOException if the fixture cannot be written or the hooks cannot be bound
	 */
	@Test
	public void warnsThatConfigurationIsWritable() throws IOException
	{
		try (Fixture fixture = new Fixture(CAT_REPOSITORY, Confinement.BUBBLEWRAP))
		{
			fixture.declareHooks();

			List<String> notices = fixture.bindAtLaunch(fixture.bin, fixture.bound(List.of(fixture.comparison,
				fixture.host), List.of()));

			requireThat(notices.size(), "notices.size()").withContext(notices, "notices").isEqualTo(1);
			requireThat(notices.getFirst(), "notice").
				contains("this session's commands may write " + fixture.host.resolve("config.toml")).
				doesNotContain("/hooks");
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
				contains("Codex reports them as modified.").
				contains("run `" + fixture.approvalCommand() + "`, open `/hooks` and approve CAT's hooks").
				contains(RESUMED_SENTENCE).
				doesNotContain("sha256");
		}
	}

	/**
	 * A resumed launch reports the status that the user's Codex lists at the resume, which may differ from the one at
	 * the start.
	 *
	 * @throws IOException if the fixture cannot be written or the hooks cannot be resumed
	 */
	@Test
	public void reportsStatusAtResume() throws IOException
	{
		try (Fixture fixture = new Fixture(CAT_REPOSITORY, Confinement.BUBBLEWRAP))
		{
			fixture.declareHooks();
			fixture.listOwnerHooksAs("modified", HOOKS);
			fixture.bindAtLaunch(fixture.bin);
			fixture.listOwnerHooksAs("trusted", HOOKS);

			List<String> notices = fixture.bindAtResume();

			requireThat(notices.size(), "notices.size()").withContext(notices, "notices").isEqualTo(1);
			requireThat(notices.getFirst(), "notice").
				contains("Codex reports them as trusted, yet this session has no approval of them").
				contains(RESUMED_SENTENCE).
				doesNotContain("modified");
		}
	}

	/**
	 * A resumed launch that fails to list the user's hooks still resumes, and says that the hooks do not run without
	 * repeating what Codex wrote about the failure, which may quote the user's configuration.
	 *
	 * @throws IOException if the fixture cannot be written or the hooks cannot be resumed
	 */
	@Test
	public void resumesWhenHookListingFails() throws IOException
	{
		try (Fixture fixture = new Fixture(CAT_REPOSITORY, Confinement.BUBBLEWRAP))
		{
			fixture.declareHooks();
			fixture.listOwnerHooksAs("modified", HOOKS);
			fixture.bindAtLaunch(fixture.bin);
			fixture.failHookListing("invalid line in config.toml: private_setting = 1");

			List<String> notices = fixture.bindAtResume();

			requireThat(notices.size(), "notices.size()").withContext(notices, "notices").isEqualTo(1);
			requireThat(notices.getFirst(), "notice").
				contains("CAT's hooks do not run in this session").
				contains("could not ask Codex about your approvals").
				contains(RESUMED_SENTENCE).
				doesNotContain("private_setting").
				doesNotContain("modified");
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
			Files.delete(fixture.pluginSource.resolve(".codex-plugin/plugin.json"));

			List<String> notices = fixture.bindAtResume();

			requireThat(notices.size(), "notices.size()").withContext(notices, "notices").isEqualTo(1);
			requireThat(notices.getFirst(), "notice").contains("could not check").
				contains(fixture.pluginSource.toString());
		}
	}

	/**
	 * Returns the record that a launch writes when it approves every hook of a copy of the installed CAT.
	 *
	 * @return the full hash that Codex lists for each of the copy's hooks, by hook key
	 */
	private static Map<String, String> catCopyBindings()
	{
		Map<String, String> bindings = new TreeMap<>();
		for (NativeHook hook : HOOKS)
			bindings.put(hook.key(CAT_ID), hook.declaration() + "/" + TRIAL_ARTIFACT);
		return bindings;
	}

	/**
	 * Requires that a copy of the installed CAT got the approval of every hook except its PostToolUse hook.
	 *
	 * @param inspection the comparison's hook inspection
	 * @param state      the comparison home's hook approvals
	 */
	private static void requireOnlyPostToolUseUnapproved(HookInspection inspection, JsonNode state)
	{
		requireThat(inspection.unapproved(), "unapproved").isEqualTo(Optional.of(List.of(
			"cat@cat PostToolUse `\"$PLUGIN_ROOT/hooks/post-tool-use.sh\"`")));
		requireThat(state.path(HOOKS.get(0).key(CAT_ID)).isMissingNode(), "sessionStartUnapproved").isFalse();
		requireThat(state.path(HOOKS.get(1).key(CAT_ID)).isMissingNode(), "postToolUseUnapproved").isTrue();
		requireThat(state.path(HOOKS.get(2).key(CAT_ID)).isMissingNode(), "subagentStartUnapproved").isFalse();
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
	 * Why the user's Codex does not hold a hook as approved.
	 */
	public enum ApprovalGap
	{
		/**
		 * The user's configuration holds no approval of the hook.
		 */
		ABSENT,
		/**
		 * Codex lists the installed hook as {@code modified}.
		 */
		MODIFIED,
		/**
		 * Codex lists the installed hook as {@code untrusted}.
		 */
		UNTRUSTED,
		/**
		 * The user's configuration approves another declaration than the installed hook's.
		 */
		OF_OTHER_DECLARATION
	}

	/**
	 * The plugin that a trial installs, with CAT's hooks.
	 *
	 * @param installedId the ID of the user's installation that the plugin is a copy of, or empty if the project builds
	 *                    the plugin
	 * @param name        the name in its manifest, under which the trial installs it
	 * @param repository  the {@code repository} in its manifest
	 */
	private record TrialPlugin(Optional<String> installedId, String name, String repository)
	{
		/**
		 * Returns a plugin that the project builds under CAT's name.
		 *
		 * @param repository the {@code repository} in its manifest
		 * @return the plugin
		 */
		static TrialPlugin builtByProject(String repository)
		{
			return new TrialPlugin(Optional.empty(), "cat", repository);
		}

		/**
		 * Returns a copy of the installed {@code cat@cat}.
		 *
		 * @return the plugin
		 */
		static TrialPlugin copyOfInstalledCat()
		{
			return new TrialPlugin(Optional.of(CAT_ID), "cat", CAT_REPOSITORY);
		}

		/**
		 * Returns the ID of the user's installation whose hooks the user's Codex lists and approves.
		 *
		 * @return the installation that the plugin is a copy of, or the installed CAT for a plugin that the project builds
		 */
		String ownerId()
		{
			return installedId.orElse(CAT_ID);
		}

		/**
		 * Returns the ID under which the trial installs the plugin.
		 *
		 * @return the ID
		 */
		String trialId()
		{
			return name + "@" + name;
		}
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
	 * A user's Codex home with a plugin that has CAT's hooks installed and approved, the plugin that a trial installs and
	 * its comparison home, with every native launch answered in memory.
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
		private final Path pluginSource;
		private final TrialPlugin plugin;
		/**
		 * The folder of the user's installed plugin, relative to a Codex home that holds it.
		 */
		private final Path installedFolder;
		private final Path bin;
		private final AbstractHarnessRunnerScope scope;

		/**
		 * The folder in which a {@code codex} appears while the plugins are installed, or {@code null} for none.
		 */
		private volatile Path appearingCodexFolder;
		private volatile boolean secretListed;
		private volatile boolean ownerHooksUnlisted;
		private volatile boolean hashesLackPluginFiles;
		/**
		 * The message of the error with which Codex answers a hook listing, or {@code null} to list the hooks.
		 */
		private volatile String listingError;
		/**
		 * The status that the user's Codex lists for a hook, by the event's name in the hook key, in place of the one
		 * that follows from the home's approvals.
		 */
		private final Map<String, String> ownerStatuses = new ConcurrentHashMap<>();
		/**
		 * The declaration hash of a hook of the trial's plugin, by the event's name in the hook key, in place of the
		 * installed hook's.
		 */
		private final Map<String, String> trialDeclarations = new ConcurrentHashMap<>();
		/**
		 * The hash that the user's configuration approves for a hook, by the event's name in the hook key.
		 */
		private final Map<String, String> ownerApprovals = new HashMap<>();

		/**
		 * Creates the fixture.
		 *
		 * @param repository  the {@code repository} in the project-built plugin's manifest
		 * @param confinement the sandbox that confines Codex
		 * @throws IOException if the fixture cannot be written
		 */
		private Fixture(String repository, Confinement confinement) throws IOException
		{
			this(TrialPlugin.builtByProject(repository), confinement);
		}

		/**
		 * Creates the fixture.
		 *
		 * @param plugin      the plugin that the trial installs
		 * @param confinement the sandbox that confines Codex
		 * @throws IOException if the fixture cannot be written
		 */
		private Fixture(TrialPlugin plugin, Confinement confinement) throws IOException
		{
			this(plugin, confinement, null, "");
		}

		/**
		 * Creates the fixture.
		 *
		 * @param repository    the {@code repository} in the project-built plugin's manifest
		 * @param confinement   the sandbox that confines Codex
		 * @param ownerApproves the hash that the owner approved for each of CAT's hooks, or {@code null} for the
		 *                      hooks' declaration hashes
		 * @throws IOException if the fixture cannot be written
		 */
		private Fixture(String repository, Confinement confinement, String ownerApproves) throws IOException
		{
			this(TrialPlugin.builtByProject(repository), confinement, ownerApproves, "");
		}

		/**
		 * Creates the fixture.
		 *
		 * @param plugin        the plugin that the trial installs
		 * @param confinement   the sandbox that confines Codex
		 * @param ownerApproves the hash that the owner approved for each of CAT's hooks, or {@code null} for the
		 *                      hooks' declaration hashes
		 * @param ownerFolder   the folder below the fixture's root that holds the owner's Codex home and the programs,
		 *                      or an empty string for the root itself
		 * @throws IOException if the fixture cannot be written
		 */
		private Fixture(TrialPlugin plugin, Confinement confinement, String ownerApproves, String ownerFolder)
			throws IOException
		{
			if (confinement == Confinement.BUBBLEWRAP && !Platform.current().isLinux())
				throw new SkipException("Bubblewrap runs only on Linux");
			if (confinement != Confinement.BUBBLEWRAP && Platform.current().isWindows())
				throw new SkipException("The fixture spells its paths as POSIX paths");
			this.plugin = plugin;
			this.confinement = confinement;
			try (TestJvmScope build = new TestJvmScope())
			{
				root = cleanup.add(Files.createTempDirectory(build.temporaryDirectory(), "built-cat-hooks-")).
					toRealPath();
			}
			Path owner = Files.createDirectories(root.resolve(ownerFolder));
			host = Files.createDirectories(owner.resolve("host"));
			Files.writeString(host.resolve("installation_id"), "00000000-0000-0000-0000-000000000000");
			Files.createDirectory(host.resolve(".tmp"));
			for (NativeHook hook : HOOKS)
				ownerApprovals.put(hook.keyEvent(), approved(hook, ownerApproves));
			writeOwnerConfiguration();
			String ownerId = plugin.ownerId();
			int separator = ownerId.indexOf('@');
			installedFolder = Path.of("plugins/cache", ownerId.substring(separator + 1), ownerId.substring(0, separator),
				"1.0+installed");
			// A plugin that the project builds differs from the installed CAT, which has CAT's name and repository
			TrialPlugin installed = TrialPlugin.copyOfInstalledCat();
			if (plugin.installedId().isPresent())
				installed = plugin;
			hostRoot = writePlugin(host.resolve(installedFolder), installed);
			// The owner's login, which the owner is denied and which no hook listing needs
			secret = Files.writeString(host.resolve("auth.json"), "{}\n");
			project = Files.createDirectory(root.resolve("project"));
			production = Files.createDirectory(root.resolve("production"));
			comparison = Files.createDirectory(root.resolve("comparison"));
			trialHome = Files.createDirectories(comparison.resolve("home"));
			trial = Files.createDirectory(root.resolve("comparison/project"));
			// Codex registers and caches a plugin when it installs it; the fixture's installation commands do nothing
			Files.writeString(trialHome.resolve("config.toml"), enabledPlugin(plugin.trialId()));
			trialRoot = writePlugin(trialHome.resolve(Path.of("plugins/cache", plugin.name(), plugin.name(), "1.0+trial")),
				plugin);
			pluginSource = writePlugin(root.resolve("source"), plugin);
			bin = Files.createDirectory(owner.resolve("bin"));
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
					Path appearing = appearingCodexFolder;
					if (appearing != null && command.contains("plugin") && Files.notExists(appearing.resolve("codex")))
						addCodex(appearing);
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
		 * Moves the installed CAT out of the owner's plugin cache and leaves a link to it there.
		 *
		 * @return the folder that holds the link
		 * @throws IOException if the copy cannot be moved or linked
		 */
		private Path linkInstalledCopy() throws IOException
		{
			Path installed = host.resolve(installedFolder);
			Path moved = Files.move(installed, root.resolve("installed"));
			Files.createSymbolicLink(installed, moved);
			return installed.getParent();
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
		 * Returns the configuration table that enables a plugin.
		 *
		 * @param pluginId the plugin and marketplace identity
		 * @return the table
		 */
		private static String enabledPlugin(String pluginId)
		{
			return "[plugins.\"" + pluginId + "\"]\nenabled = true\n";
		}

		/**
		 * Writes the user's configuration, which enables the user's installed plugin and holds the user's hook approvals.
		 *
		 * @throws IOException if the configuration cannot be written
		 */
		private void writeOwnerConfiguration() throws IOException
		{
			StringBuilder configuration = new StringBuilder(512).append(enabledPlugin(plugin.ownerId()));
			for (NativeHook hook : HOOKS)
			{
				String approved = ownerApprovals.get(hook.keyEvent());
				if (approved != null)
				{
					configuration.append("\n[hooks.state.\"").append(hook.key(plugin.ownerId())).
						append("\"]\ntrusted_hash = \"").append(approved).append("\"\n");
				}
			}
			Files.writeString(host.resolve("config.toml"), configuration);
		}

		/**
		 * Writes a plugin whose hooks are CAT's.
		 *
		 * @param directory the plugin directory
		 * @param plugin    the plugin's name and {@code repository}
		 * @return the plugin directory's real path
		 * @throws IOException if the plugin cannot be written
		 */
		private static Path writePlugin(Path directory, TrialPlugin plugin) throws IOException
		{
			Files.createDirectories(directory.resolve(".codex-plugin"));
			Files.writeString(directory.resolve(".codex-plugin/plugin.json"),
				"{\"name\":\"" + plugin.name() + "\",\"version\":\"1.0\",\"repository\":\"" + plugin.repository() +
					"\"}");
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
					case "hooks/list" ->
					{
						String error = listingError;
						if (error == null)
						{
							server.get().emit("{\"id\":" + id + ",\"result\":" +
								hooks(home, request.path("params").path("cwds").path(0).asString()) + "}");
						}
						else
						{
							server.get().emit("{\"id\":" + id + ",\"error\":{\"code\":-32603,\"message\":" +
								json.writeValueAsString(error) + "}}");
						}
					}
					default ->
					{
					}
				}
			}));
			return server.get();
		}

		/**
		 * Lists CAT's hooks as Codex lists them in one home: the installed plugin and the trial's plugin have the same
		 * declarations, unless a test changes one, and different artifacts, and a hook is trusted when the home's
		 * configuration approves its declaration.
		 *
		 * @param home the Codex home
		 * @param cwd  the inspected directory
		 * @return the {@code hooks/list} result
		 */
		private String hooks(Path home, String cwd)
		{
			Path pluginRoot;
			String pluginId;
			String artifact;
			// Codex lists the owner's installation from the home that it is given, which may be a copy of it
			boolean ownerHome = Files.isDirectory(home.resolve(installedFolder));
			if (ownerHome)
			{
				pluginRoot = home.resolve(installedFolder);
				pluginId = plugin.ownerId();
				artifact = INSTALLED_ARTIFACT;
			}
			else
			{
				pluginRoot = trialRoot;
				pluginId = plugin.trialId();
				artifact = TRIAL_ARTIFACT;
			}
			JsonNode state = hookState(home);
			ObjectNode directory = json.createObjectNode().put("cwd", cwd);
			ArrayNode hooks = directory.putArray("hooks");
			for (int order = 0; order < HOOKS.size(); ++order)
			{
				NativeHook hook = HOOKS.get(order);
				String declaration = hook.declaration();
				if (!ownerHome)
					declaration = trialDeclarations.getOrDefault(hook.keyEvent(), declaration);
				String trust = "untrusted";
				if (declaration.equals(state.path(hook.key(pluginId)).path("trusted_hash").asString("")))
					trust = "trusted";
				if (ownerHome)
				{
					if (ownerHooksUnlisted)
						continue;
					trust = ownerStatuses.getOrDefault(hook.keyEvent(), trust);
				}
				String currentHash = declaration + "/" + artifact;
				if (hashesLackPluginFiles)
					currentHash = declaration;
				hooks.addObject().put("key", hook.key(pluginId)).put("eventName", hook.event()).
					put("handlerType", "command").put("command", "\"$PLUGIN_ROOT/hooks/" + hook.script() + "\"").
					put("async", false).putNull("matcher").put("timeoutSec", 600).
					put("sourcePath", pluginRoot.resolve("hooks/hooks.json").toString()).put("source", "plugin").
					put("pluginId", pluginId).put("displayOrder", order).put("enabled", true).put("isManaged", false).
					put("currentHash", currentHash).put("trustStatus", trust);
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
		 * Gives the trial's plugin a hooks file that declares a hook.
		 *
		 * @throws IOException if the file cannot be written
		 */
		private void declareHooks() throws IOException
		{
			Files.writeString(pluginSource.resolve("hooks/hooks.json"),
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
		 * Changes one hook's declaration in the trial's plugin.
		 *
		 * @param hook        the hook
		 * @param declaration the declaration hash that Codex lists for the trial's hook
		 */
		private void declareInTrial(NativeHook hook, String declaration)
		{
			trialDeclarations.put(hook.keyEvent(), declaration);
		}

		/**
		 * Has the user's configuration approve a hash for one installed hook.
		 *
		 * @param hook the hook
		 * @param hash the approved hash
		 * @throws IOException if the configuration cannot be written
		 */
		private void approveForOwner(NativeHook hook, String hash) throws IOException
		{
			ownerApprovals.put(hook.keyEvent(), hash);
			writeOwnerConfiguration();
		}

		/**
		 * Removes the approval of one installed hook from the user's configuration.
		 *
		 * @param hook the hook
		 * @throws IOException if the configuration cannot be written
		 */
		private void removeOwnerApproval(NativeHook hook) throws IOException
		{
			ownerApprovals.remove(hook.keyEvent());
			writeOwnerConfiguration();
		}

		/**
		 * Has the user's Codex list none of CAT's installed hooks.
		 */
		private void unlistOwnerHooks()
		{
			ownerHooksUnlisted = true;
		}

		/**
		 * Has Codex list each hook's hash without its plugin's artifact hash.
		 */
		private void listHashesWithoutPluginFiles()
		{
			hashesLackPluginFiles = true;
		}

		/**
		 * Has Codex answer every later hook listing with an error.
		 *
		 * @param message the error's message
		 */
		private void failHookListing(String message)
		{
			listingError = message;
		}

		/**
		 * Returns the command that starts the fixture's Codex in the user's Codex home, as a POSIX shell reads it.
		 *
		 * @return the command
		 * @throws IOException if the program's real path cannot be read
		 */
		private String approvalCommand() throws IOException
		{
			return "CODEX_HOME=" + ShellQuoting.posix(host.toString()) + " " +
				ShellQuoting.posix(bin.resolve("codex").toRealPath().toString());
		}

		/**
		 * Removes every hook approval from the user's configuration.
		 *
		 * @throws IOException if the configuration cannot be written
		 */
		private void removeOwnerApprovals() throws IOException
		{
			ownerApprovals.clear();
			writeOwnerConfiguration();
		}

		/**
		 * Binds the trial plugin's hooks as a launch does.
		 *
		 * @param tools the folder that is the launcher's {@code PATH}
		 * @return the lines that the launch tells the person who started it
		 * @throws IOException if the hooks cannot be bound
		 */
		private List<String> bindAtLaunch(Path tools) throws IOException
		{
			return bindAtLaunch(tools, bound(List.of(comparison), List.of()));
		}

		/**
		 * Binds the trial plugin's hooks as a launch bounded by a given policy does.
		 *
		 * @param tools  the folder that is the launcher's {@code PATH}
		 * @param bound  the policy that bounds the launch
		 * @return the lines that the launch tells the person who started it
		 * @throws IOException if the hooks cannot be bound
		 */
		private List<String> bindAtLaunch(Path tools, ChildPolicy bound) throws IOException
		{
			return bindAtLaunch(codexIn(tools), tools.toString(), bound);
		}

		/**
		 * Binds the trial plugin's hooks as a launch of a given Codex does.
		 *
		 * @param codex the Codex program that the runner starts
		 * @param path  the launcher's {@code PATH}
		 * @param bound the policy that bounds the launch
		 * @return the lines that the launch tells the person who started it
		 * @throws IOException if the hooks cannot be bound
		 */
		private List<String> bindAtLaunch(HarnessExecutable codex, String path, ChildPolicy bound) throws IOException
		{
			StringWriter notices = new StringWriter();
			Map<String, String> approvals = CodexRunner.copyBoundTrialHooks(List.of(trialInput()), host, trialHome, project,
				trial, trialHome, codex, bound, Map.of("PATH", path), scope, new PrintWriter(notices, true));
			if (!approvals.isEmpty())
				CodexPluginHooks.saveBindings(json, hookBindings(), approvals);
			return notices.toString().lines().toList();
		}

		/**
		 * Returns the trial's plugin as a launch receives it.
		 *
		 * @return the plugin
		 */
		private TrialPluginInput trialInput()
		{
			return new TrialPluginInput(pluginSource, plugin.installedId());
		}

		/**
		 * Reads the record of the hook approvals that the launch copied.
		 *
		 * @return the full hash of each approved hook, by hook key
		 * @throws IOException if the record cannot be read
		 */
		private Map<String, String> savedBindings() throws IOException
		{
			Map<String, String> bindings = new TreeMap<>();
			for (Map.Entry<String, JsonNode> entry : json.readTree(Files.readString(hookBindings())).properties())
				bindings.put(entry.getKey(), entry.getValue().asString());
			return bindings;
		}

		/**
		 * Reads the trial plugin's hook approvals as a launch that resumes the session does.
		 *
		 * @return the lines that the launch tells the person who started it
		 * @throws IOException if the approvals cannot be read
		 */
		private List<String> bindAtResume() throws IOException
		{
			return bindAtResume(codexIn(bin), bin.toString());
		}

		/**
		 * Reads the trial plugin's hook approvals as a resume of a given Codex does.
		 *
		 * @param codex the Codex program that the runner starts
		 * @param path  the launcher's {@code PATH}
		 * @return the lines that the launch tells the person who started it
		 * @throws IOException if the approvals cannot be read
		 */
		private List<String> bindAtResume(HarnessExecutable codex, String path) throws IOException
		{
			StringWriter notices = new StringWriter();
			resume(codex, path, notices);
			return notices.toString().lines().toList();
		}

		/**
		 * Resumes the session with the trial's plugin, as a launch of a given Codex does.
		 *
		 * @param codex   the Codex program that the runner starts
		 * @param path    the launcher's {@code PATH}
		 * @param notices receives the lines that the launch tells the person who started it
		 * @return the full hash of each hook that the resumed session runs with, by hook key
		 * @throws IOException if the approvals cannot be read
		 */
		private Map<String, String> resume(HarnessExecutable codex, String path, Writer notices) throws IOException
		{
			return CodexRunner.resumeBoundTrialHooks(List.of(trialInput()), hookBindings(), host, trialHome, project,
				trialHome, codex, false, bound(List.of(comparison), List.of()), Map.of("PATH", path), scope,
				new PrintWriter(notices, true));
		}

		/**
		 * Binds the hooks of no trial plugin, as a start or a resume does.
		 *
		 * @param bound   the policy that bounds the launch
		 * @param resumes {@code true} to bind as a resume does
		 * @throws IOException if the hooks cannot be bound
		 */
		private void bindNoPlugins(ChildPolicy bound, boolean resumes) throws IOException
		{
			Map<String, String> environment = Map.of("PATH", bin.toString());
			PrintWriter notices = new PrintWriter(new StringWriter(), true);
			if (resumes)
			{
				CodexRunner.resumeBoundTrialHooks(List.of(), hookBindings(), host, trialHome, project, trialHome,
					codexIn(bin), false, bound, environment, scope, notices);
			}
			else
			{
				CodexRunner.copyBoundTrialHooks(List.of(), host, trialHome, project, trial, trialHome, codexIn(bin), bound,
					environment, scope, notices);
			}
		}

		/**
		 * Returns the Codex program that a runner finds in a folder.
		 *
		 * @param tools the folder that is the runner's {@code PATH}
		 * @return the program
		 * @throws IOException if the program cannot be resolved
		 */
		private static HarnessExecutable codexIn(Path tools) throws IOException
		{
			return HarnessExecutable.find("codex", Platform.current(), Map.of("PATH", tools.toString()));
		}

		/**
		 * Puts an executable {@code codex} in a folder.
		 *
		 * @param folder the folder
		 * @throws IOException if the program cannot be written
		 */
		private static void addCodex(Path folder) throws IOException
		{
			Path file = Files.createFile(folder.resolve("codex"));
			requireThat(file.toFile().setExecutable(true), "setExecutable").isTrue();
		}

		/**
		 * Returns the Codex programs that the launches of Codex's app-server name.
		 *
		 * @return the distinct paths, in the order of their first launch
		 */
		private List<String> listedPrograms()
		{
			return commands.stream().filter(command -> command.contains("app-server")).
				flatMap(command -> command.stream().filter(argument -> argument.endsWith(File.separator + "codex"))).
				distinct().toList();
		}

		/**
		 * Runs the comparison while a {@code codex} appears, during the plugins' installation, in a folder that comes
		 * first on the launcher's {@code PATH}.
		 *
		 * @return the comparison's hook inspection
		 * @throws IOException          if the comparison fails
		 * @throws InterruptedException if the comparison is interrupted
		 */
		private HookInspection resolveWhileCodexAppears() throws IOException, InterruptedException
		{
			Path tools = Files.createDirectory(root.resolve("tools"));
			appearingCodexFolder = tools;
			return resolve(tools + File.pathSeparator + bin, policy());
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
			return policy(List.of(comparison), List.of());
		}

		/**
		 * Returns a policy of a sandboxed session that may not read the user's login.
		 *
		 * @param writable   the folders that the session may write
		 * @param unreadable the files that the session may not read besides the login
		 * @return the policy
		 */
		private ParentPolicy policy(List<Path> writable, List<Path> unreadable)
		{
			List<Path> denied = new ArrayList<>(unreadable);
			denied.add(secret);
			return new ParentPolicy(true, writable, List.of(), denied, List.of(), HostAccess.NONE, false, List.of());
		}

		/**
		 * Returns the bound of a launch from such a session, whose {@link ChildPolicy#asParentPolicy()} gives the
		 * accesses that {@link #policy(List, List)} gives.
		 *
		 * @param writable   the folders that the session may write
		 * @param unreadable the files that the session may not read besides the login
		 * @return the bound
		 */
		private ChildPolicy bound(List<Path> writable, List<Path> unreadable)
		{
			return new ChildPolicy(writable, List.of(), policy(writable, unreadable).readDenials(), List.of(), Set.of(),
				false);
		}

		/**
		 * Runs the startup-hook comparison of the trial's plugin.
		 *
		 * @return the comparison's hook inspection
		 * @throws IOException          if the comparison fails
		 * @throws InterruptedException if the comparison is interrupted
		 */
		private HookInspection resolve() throws IOException, InterruptedException
		{
			return resolve(bin.toString(), policy());
		}

		/**
		 * Runs the comparison as a session does whose commands may write a folder that comes first on the launcher's
		 * {@code PATH} and holds a link to one of the fixture's programs, which they cannot write.
		 *
		 * @param program the program's name
		 * @return the comparison's hook inspection
		 * @throws IOException          if the comparison fails
		 * @throws InterruptedException if the comparison is interrupted
		 */
		private HookInspection resolveThroughWritableLink(String program) throws IOException, InterruptedException
		{
			Path tools = Files.createDirectory(root.resolve("tools"));
			Files.createSymbolicLink(tools.resolve(program), bin.resolve(program));
			return resolve(tools + File.pathSeparator + bin, policy(List.of(comparison, tools), List.of()));
		}

		/**
		 * Runs the startup-hook comparison of the trial's plugin from a session with a given policy.
		 *
		 * @param path   the launcher's {@code PATH}, whose first {@code codex} is the Codex executable
		 * @param policy the policy of the session that runs the comparison
		 * @return the comparison's hook inspection
		 * @throws IOException          if the comparison fails
		 * @throws InterruptedException if the comparison is interrupted
		 */
		private HookInspection resolve(String path, ParentPolicy policy) throws IOException, InterruptedException
		{
			Path codex = HarnessEnvironment.findExecutable("codex", path).orElseThrow();
			Optional<CodexHookConfinement> sandbox = switch (confinement)
			{
				case BUBBLEWRAP -> Optional.empty();
				case MACOS -> Optional.of(codexSandbox(Platform.MACOS_ARM64, codex));
				case WINDOWS -> Optional.of(codexSandbox(Platform.WINDOWS_X64, codex));
				case BROKERED_MACOS -> Optional.of(CodexHookConfinement.ofBrokeredLaunch(new CodexHookProcess.Sandbox(
					Platform.MACOS_ARM64, codex, Map.of(), system()), codex));
			};
			CodexStartupHookComparison.Context context = new CodexStartupHookComparison.Context(project, host,
				"codex", Map.of("PATH", path), policy, scope, new PrintWriter(Writer.nullWriter()), sandbox);
			return CodexStartupHookComparison.resolve(context, List.of(trialInput()), production, trial, trialHome,
				"compare");
		}

		/**
		 * Runs the comparison as a session does whose commands may write more than CAT read, and which keeps only
		 * {@code codex} from them.
		 *
		 * @return the comparison's hook inspection
		 * @throws IOException          if the comparison fails
		 * @throws InterruptedException if the comparison is interrupted
		 */
		private HookInspection resolveUnderUnreadWrites() throws IOException, InterruptedException
		{
			ParentPolicy policy = new ParentPolicy(true, List.of(comparison), List.of(), List.of(secret), List.of(),
				HostAccess.NONE, false, false, List.of(bin.resolve("codex")), Set.of(WriteUncertainty.MAY_WRITE_MORE));
			return resolve(bin.toString(), policy);
		}

		/**
		 * Runs the comparison as a session does whose commands may write more than CAT read, which keeps the fixture's
		 * programs from them, but not the folder that comes first on the launcher's {@code PATH} and holds a link to
		 * {@code bwrap}.
		 *
		 * @return the comparison's hook inspection
		 * @throws IOException          if the comparison fails
		 * @throws InterruptedException if the comparison is interrupted
		 */
		private HookInspection resolveThroughUnkeptLink() throws IOException, InterruptedException
		{
			Path tools = Files.createDirectory(root.resolve("tools"));
			Files.createSymbolicLink(tools.resolve("bwrap"), bin.resolve("bwrap"));
			ParentPolicy policy = new ParentPolicy(true, List.of(comparison), List.of(), List.of(secret), List.of(),
				HostAccess.NONE, false, false, List.of(bin.resolve("bwrap"), bin.resolve("codex")),
				Set.of(WriteUncertainty.MAY_WRITE_MORE));
			return resolve(tools + File.pathSeparator + bin, policy);
		}

		/**
		 * Returns Codex's own sandbox on a platform, started from a Codex.
		 *
		 * @param platform the platform that the hooks run on
		 * @param codex    the Codex executable
		 * @return the confinement
		 * @throws IOException if the machine-wide folder cannot be created
		 */
		private CodexHookConfinement codexSandbox(Platform platform, Path codex) throws IOException
		{
			return new CodexHookConfinement.CodexSandbox(new CodexHookProcess.Sandbox(platform, codex,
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
