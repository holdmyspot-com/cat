package com.holdmyspot.cat.claude.runner.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.claude.runner.ClaudeConnectionSettings;
import com.holdmyspot.cat.claude.runner.ClaudeRunner;
import com.holdmyspot.cat.common.Platform;
import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.fakes.test.TestJvmScope;
import com.holdmyspot.cat.common.fakes.test.Yielding;
import com.holdmyspot.cat.common.runner.CatDenials;
import com.holdmyspot.cat.common.runner.HarnessRunnerScope;
import com.holdmyspot.cat.common.runner.NestedSession;
import com.holdmyspot.cat.common.runner.NestedSessionManager;
import com.holdmyspot.cat.common.runner.SessionRequestAccess;
import com.holdmyspot.cat.common.runner.SessionRequestBroker;
import com.holdmyspot.cat.common.runner.fakes.test.TestHarnessRunnerScope;
import com.holdmyspot.cat.common.runner.policy.ChildPolicy;
import com.holdmyspot.cat.common.runner.policy.ExtraPermissions;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;
import org.testng.annotations.DataProvider;
import org.testng.annotations.Test;
import tools.jackson.databind.JsonNode;

/**
 * Tests that a Claude Code session that a Claude Code session requests is denied what appears in the requesting
 * session's results folder after the requested session's settings are written, even beside the requester's CAT plugin,
 * which the requested session may still read.
 */
public final class ClaudeRequestedLaterEntriesTest
{
	/**
	 * Returns the platforms that a requested Claude Code session may run on.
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
	 * The settings of a requested session, written as the broker's denials and evidence say.
	 *
	 * @param rules    the permission rules that deny the session
	 * @param plugin   the requester's CAT plugin
	 * @param first    the requester's folder
	 * @param nested   the requested session's folder
	 * @param results  the requester's results folder
	 */
	private record Written(List<String> rules, Path plugin, Path first, Path nested, Path results)
	{
	}

	/**
	 * Writes the settings of a requested Claude Code session whose requester's plugin lies in the results folder, from
	 * what the broker passes the session's runner.
	 *
	 * @param jvm      the JVM scope
	 * @param scope    the scope
	 * @param root     the folder of the fixture
	 * @param platform the platform that the broker is told
	 * @return the written settings
	 * @throws IOException if the fixture cannot be created
	 */
	private static Written write(TestJvmScope jvm, HarnessRunnerScope scope, Path root, Platform platform)
		throws IOException
	{
		Path artifact = root.resolve("artifact");
		Path cache = Files.createDirectories(root.resolve("cache"));
		Path results = root.resolve("results");
		NestedSessionManager firstManager = new NestedSessionManager(jvm.fileLocks(), results, Clock.systemUTC(),
			Yielding.fileReplacer());
		NestedSession first = firstManager.create("claude");
		SessionRequestAccess firstAccess = SessionRequestAccess.allowing(first, artifact, 1, Platform.current(),
			SessionRequestAccess.Shell.POSIX).orElseThrow();
		Path firstProject = Files.createDirectories(first.directory().resolve("project/.git")).getParent();
		Path firstHome = first.directory().resolve("home");
		Path plugin = firstHome.resolve(".claude/plugins/cat-marketplace/plugins/cat");
		Files.writeString(Files.createDirectories(plugin.resolve("bin")).resolve("prompt-optimizer"), "launcher");
		Files.writeString(firstHome.resolve(".claude/.credentials.json"), "login");
		ChildPolicy firstPolicy = ClaudeConnectionSettings.writeIsolatedSettings(scope, root.resolve("missing.json"),
			firstHome.resolve(".claude/settings.json"), first.directory().resolve("claude"), firstHome, List.of(cache),
			first.directory(), List.of(), "", firstAccess, firstProject, first.directory(), null, ExtraPermissions.NONE,
			"api.example");
		NestedSessionManager nestedManager = new NestedSessionManager(jvm.fileLocks(),
			firstAccess.requestedResultsFolder(1), Clock.systemUTC(), Yielding.fileReplacer());
		NestedSession nested = nestedManager.create("claude");
		SessionRequestAccess nestedAccess = SessionRequestAccess.allowing(nested, artifact, 0, Platform.current(),
			SessionRequestAccess.Shell.POSIX).orElseThrow();
		Path nestedProject = Files.createDirectories(nested.directory().resolve("project/.git")).getParent();
		Path nestedSettings = nested.directory().resolve("home/.claude/settings.json");

		SessionRequestBroker.ResultsAccess access = SessionRequestBroker.resultsAccess(results, plugin, "claude",
			platform, Map.of("PATH", ""));
		// The runner passes what the launch itself hides, and the caller's denied reads separately
		List<Path> launchDeniedReads = ClaudeRunner.sessionDeniedReads(nestedManager, nested, List.of(), Map.of());
		// The request server passes the results folders as denied reads that CAT adds to the caller's
		ClaudeConnectionSettings.writeIsolatedSettings(scope, root.resolve("missing.json"), nestedSettings,
			nested.directory().resolve("claude"), nested.directory().resolve("home"), List.of(cache), nested.directory(),
			access.deniedReads(), new CatDenials(access.deniedReads(), access.deniedReads()), launchDeniedReads,
			NestedSessionManager.findSessionRoots(nestedManager.root()), List.of(), access.readOnlyEvidence(), "",
			nestedAccess, nestedProject, nested.directory(), firstPolicy, ExtraPermissions.NONE, "api.example", "", true,
			List.of(), null, false, false);
		JsonNode written = scope.json().readTree(Files.readString(nestedSettings));
		List<String> rules = new ArrayList<>();
		for (JsonNode rule : written.path("permissions").path("deny"))
			rules.add(rule.asString());
		return new Written(rules, plugin, first.directory(), nested.directory(), results);
	}

	/**
	 * Verifies that a requested session whose requester's plugin lies in the results folder is denied reading an entry
	 * that appears after its settings are written beside the folders that lead to the plugin, and is still not denied
	 * the plugin, its own folders or the folder that holds them.
	 * <p>
	 * The fixture writes the parent and requested session's settings before creating the later files. Checking all
	 * levels of the plugin's path proves that the written rules cover future siblings while keeping the plugin usable.
	 *
	 * @param platform the platform that the broker is told
	 * @throws IOException if the fixture cannot be created
	 */
	@Test(dataProvider = "platforms")
	public void deniesEntriesCreatedBesidePlugin(Platform platform) throws IOException
	{
		// Requirement: R-I50
		try (TestJvmScope jvm = new TestJvmScope();
			HarnessRunnerScope scope = new TestHarnessRunnerScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "cat-requested-later-")).
				toRealPath();

			Written written = write(jvm, scope, root, platform);
			Predicate<Path> denied = ReadRules.deniedPaths(written.rules());

			List<Path> later = new ArrayList<>();
			Path chain = written.results();
			for (Path name : written.plugin().subpath(written.results().getNameCount(),
				written.plugin().getNameCount()))
			{
				later.add(chain.resolve(name + "-later"));
				later.add(chain.resolve("later"));
				chain = chain.resolve(name);
			}
			later.add(written.plugin().resolveSibling("later-plugin"));
			later.add(written.plugin().resolve("later"));
			later.add(written.first().resolve("later-folder"));
			later.add(written.results().resolve("later-session"));
			for (Path path : later)
			{
				Files.createDirectories(path);
				Files.writeString(path.resolve("secret.txt"), "secret");
			}

			for (Path path : later)
			{
				Path file = path.resolve("secret.txt");
				boolean pluginContents = path.startsWith(written.plugin());
				requireThat(denied.test(file), "denied").withContext(file, "path").
					isEqualTo(!pluginContents);
			}
			List<Path> readable = List.of(written.plugin(), written.plugin().resolve("bin/prompt-optimizer"),
				written.nested(), written.nested().resolve("project/.git"), written.nested().resolve("home/.claude"));
			for (Path path : readable)
				requireThat(denied.test(path), "denied").withContext(path, "path").isFalse();
			List<Path> existing = List.of(written.first().resolve("home/.claude/.credentials.json"),
				written.first().resolve("control"), written.first().resolve("project"));
			for (Path path : existing)
				requireThat(denied.test(path), "denied").withContext(path, "path").isTrue();
		}
	}
}
