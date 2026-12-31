package com.holdmyspot.cat.claude.runner.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.claude.runner.ClaudeConnectionSettings;
import com.holdmyspot.cat.claude.runner.ClaudeRunner;
import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.fakes.test.TestJvmScope;
import com.holdmyspot.cat.common.fakes.test.Yielding;
import com.holdmyspot.cat.common.runner.CatDenials;
import com.holdmyspot.cat.common.runner.HarnessRunnerScope;
import com.holdmyspot.cat.common.runner.NestedSession;
import com.holdmyspot.cat.common.runner.NestedSessionManager;
import com.holdmyspot.cat.common.runner.fakes.test.TestHarnessRunnerScope;
import com.holdmyspot.cat.common.runner.policy.ExtraPermissions;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.testng.annotations.DataProvider;
import org.testng.annotations.Test;
import tools.jackson.databind.JsonNode;

/**
 * Tests that a Claude Code session is denied what appears beside the folders that it uses after its settings are
 * written.
 */
public final class ClaudeLaterEntriesTest
{
	/**
	 * Returns the layouts of a nested session's folder.
	 *
	 * @return {@code true} if the nested session has a fixed slot, which is the layout of a session that a request
	 *   starts, and {@code false} if its slot is named when it is created
	 */
	@DataProvider
	public static Object[][] layouts()
	{
		return new Object[][]
		{
			{false},
			{true}
		};
	}

	/**
	 * Verifies that a session whose settings are written is denied reading every file and folder that appears in the
	 * results folder, in the folder of its harness, and in its own slot's folder afterwards, as another session that
	 * starts at the same time creates them, whatever their names, and that it is still not denied the folders that it
	 * uses or the files in them.
	 *
	 * @param fixedSlot {@code true} if the nested session has a fixed slot
	 * @throws IOException if the nested session or its settings cannot be created
	 */
	@Test(dataProvider = "layouts")
	public void deniesEntriesCreatedAfterSettings(boolean fixedSlot) throws IOException
	{
		// Requirement: R-I50
		try (TestJvmScope jvm = new TestJvmScope();
			HarnessRunnerScope scope = new TestHarnessRunnerScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "cat-later-entries-")).
				toRealPath();
			Path results = Files.createDirectories(root.resolve("results"));
			NestedSessionManager manager = new NestedSessionManager(jvm.fileLocks(), results, Clock.systemUTC(),
				Yielding.fileReplacer());
			if (fixedSlot)
				manager = manager.withFixedSlotId("slot-1");
			NestedSession nestedSession = manager.create("claude");
			Path directory = nestedSession.directory();
			Path project = Files.createDirectories(directory.resolve("project/.git")).getParent();
			Path temporary = Files.createDirectories(directory.resolve("claude"));
			Path home = Files.createDirectories(directory.resolve("home"));
			Path evidence = Files.createDirectories(results.resolve("completed-session/artifacts"));
			Files.writeString(Files.createDirectories(directory.resolve("control")).resolve("session.json"), "{}");
			Files.createDirectories(directory.resolve("artifacts"));
			Files.createDirectories(results.resolve("older-session/control"));
			Path settingsFile = home.resolve(".claude/settings.json");
			List<Path> launchDeniedReads = ClaudeRunner.sessionDeniedReads(manager, nestedSession, List.of(), Map.of());
			ClaudeConnectionSettings.writeIsolatedSettings(scope, root.resolve("missing.json"), settingsFile, temporary,
				home, List.of(), directory, List.of(), CatDenials.NONE, launchDeniedReads,
				NestedSessionManager.findSessionRoots(manager.root()), List.of(), List.of(evidence), "",
				null, project, directory, null, ExtraPermissions.NONE, "api.example", "", true, List.of(), null, false, false);
			JsonNode settings = scope.json().readTree(Files.readString(settingsFile));
			List<String> rules = new ArrayList<>();
			for (JsonNode rule : settings.path("permissions").path("deny"))
				rules.add(rule.asString());
			List<Path> denyRead = new ArrayList<>();
			for (JsonNode path : settings.path("sandbox").path("filesystem").path("denyRead"))
				denyRead.add(Path.of(path.asString()));

			// What appears after the settings are written: the entries of each folder on the way from the results
			// folder to the session's own folder, beside the one that leads on
			List<Path> later = new ArrayList<>();
			List<String> names = List.of("later-session", ".hidden", "_x", "Z", "-d", "sp ace", "[b]", "a+b",
				"a", "b", "0");
			Path chain = results;
			for (Path folder : directory.subpath(results.getNameCount(), directory.getNameCount()))
			{
				String next = folder.toString();
				List<String> siblings = new ArrayList<>(names);
				siblings.add(next + "x");
				siblings.add(next.substring(0, next.length() - 1));
				siblings.add(next.substring(1));
				siblings.add("-" + next);
				for (String sibling : siblings)
					later.add(chain.resolve(sibling));
				chain = chain.resolve(next);
			}
			for (String name : names)
				later.add(directory.resolve(name));
			later.add(results.resolve("completed-session2"));
			later.add(results.resolve("completed-sessio"));
			later.add(results.resolve("completed-session/control"));
			later.add(results.resolve("completed-session/artifacts2"));
			later.add(directory.resolve("projects"));
			later.add(directory.resolve("homes"));
			later.add(directory.resolve("control-copy"));
			for (Path path : later)
			{
				Files.createDirectories(path);
				Files.writeString(path.resolve("secret.txt"), "secret");
			}

			for (Path path : later)
			{
				requireThat(ReadRules.denies(rules, path), "denied").withContext(path, "path").isTrue();
				requireThat(ReadRules.denies(rules, path.resolve("secret.txt")), "denied").
					withContext(path.resolve("secret.txt"), "path").isTrue();
			}
			List<Path> used = List.of(project, project.resolve(".git"), project.resolve("src/Main.java"), home,
				home.resolve(".claude/projects/session.jsonl"), temporary, temporary.resolve("shell-snapshot"),
				evidence, evidence.resolve("report.txt"), directory);
			for (Path path : used)
				requireThat(ReadRules.denies(rules, path), "denied").withContext(path, "path").isFalse();
			List<Path> existing = List.of(directory.resolve("control"), directory.resolve("control/session.json"),
				directory.resolve("artifacts"), results.resolve("older-session"),
				results.resolve("older-session/control"));
			for (Path path : existing)
				requireThat(ReadRules.denies(rules, path), "denied").withContext(path, "path").isTrue();
			for (Path path : used)
			{
				for (Path denied : denyRead)
					requireThat(path.startsWith(denied), "startsWith").withContext(path, "path").withContext(denied, "denied").
						isFalse();
			}
		}
	}
}
