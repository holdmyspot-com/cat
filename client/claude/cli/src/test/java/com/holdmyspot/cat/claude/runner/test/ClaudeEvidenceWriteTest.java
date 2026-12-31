package com.holdmyspot.cat.claude.runner.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.claude.runner.ClaudeConnectionSettings;
import com.holdmyspot.cat.claude.runner.ClaudeRunner;
import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.fakes.test.TestJvmScope;
import com.holdmyspot.cat.common.fakes.test.Yielding;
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
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import org.testng.annotations.Test;
import tools.jackson.databind.JsonNode;

/**
 * Tests that a Claude Code session may read its read-only evidence but not write it, although Claude Code reads the
 * evidence through an added directory, which it would otherwise let the session's commands and file tools write.
 */
public final class ClaudeEvidenceWriteTest
{
	/**
	 * Verifies that a sandboxed session's commands are denied writing the directories of its read-only evidence, a
	 * file's directory included, and that its file tools are denied editing them.
	 *
	 * @throws IOException if the nested session or its settings cannot be created
	 */
	@Test
	public void deniesWritingEvidence() throws IOException
	{
		// Requirement: R-I50
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "cat-evidence-write-")).
				toRealPath();
			Path evidence = Files.createDirectories(root.resolve("evidence/plugin"));
			Path file = Files.writeString(Files.createDirectories(root.resolve("completed/artifacts")).
				resolve("report.json"), "{}");

			requireUnwritable(jvm, root, List.of(evidence, file), List.of(evidence, file.getParent()));
		}
	}

	/**
	 * Verifies that where an evidence file is a symbolic link, the session may write neither the directory of the file
	 * that the link leads to nor the directory of the link, which its launch adds.
	 *
	 * @throws IOException if the nested session or its settings cannot be created
	 */
	@Test
	public void deniesWritingFolderOfLink() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "cat-evidence-link-")).
				toRealPath();
			Path target = Files.writeString(Files.createDirectories(root.resolve("data")).resolve("report.json"), "{}");
			Path link = Files.createSymbolicLink(Files.createDirectories(root.resolve("work")).resolve("report.json"),
				target);

			requireUnwritable(jvm, root, List.of(link), List.of(target.getParent(), link.getParent()));
		}
	}

	/**
	 * Verifies that where an evidence path has {@code ..} after a symbolic link, the session may write neither the
	 * directory that following the link first reaches nor the one that removing {@code ..} with the link's name gives,
	 * because its launch adds the directory as the path names it.
	 *
	 * @throws IOException if the nested session or its settings cannot be created
	 */
	@Test
	public void deniesWritingFoldersPastLink() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "cat-evidence-dots-")).
				toRealPath();
			Path reached = Files.createDirectories(root.resolve("data/backups"));
			Files.writeString(reached.resolve("report.json"), "{}");
			Path named = Files.createDirectories(root.resolve("work/backups"));
			Files.writeString(named.resolve("report.json"), "{}");
			Path link = Files.createSymbolicLink(root.resolve("work/link"),
				Files.createDirectories(root.resolve("data/below")));
			Path evidence = link.resolve("../backups/report.json");

			requireUnwritable(jvm, root, List.of(evidence), List.of(evidence.toRealPath().getParent(), named));
		}
	}

	/**
	 * Writes the settings of a sandboxed session that reads some evidence, and requires that its commands are denied
	 * writing, and its file tools editing, each of the given directories and each directory that its launch adds for the
	 * evidence, while its commands may write its project.
	 *
	 * @param jvm        the process state of the test
	 * @param root       a directory of the test's own, which holds the session
	 * @param evidence   the session's read-only evidence
	 * @param unwritable the real directories that the session must not write
	 * @throws IOException if the nested session or its settings cannot be created
	 */
	private static void requireUnwritable(TestJvmScope jvm, Path root, List<Path> evidence, List<Path> unwritable)
		throws IOException
	{
		try (HarnessRunnerScope scope = new TestHarnessRunnerScope())
		{
			NestedSessionManager manager = new NestedSessionManager(jvm.fileLocks(), root.resolve("results"),
				Clock.systemUTC(), Yielding.fileReplacer());
			NestedSession nestedSession = manager.create("claude");
			Path directory = nestedSession.directory();
			Path project = Files.createDirectories(directory.resolve("project/.git")).getParent();
			Path home = Files.createDirectories(directory.resolve("home"));
			Path settingsFile = home.resolve(".claude/settings.json");

			ClaudeConnectionSettings.writeIsolatedSettings(scope, root.resolve("missing.json"), settingsFile,
				directory.resolve("claude"), home, List.of(), directory, List.of(), evidence, "", null, project, directory,
				null, ExtraPermissions.NONE, "api.example", "", true, List.of(), null);

			JsonNode settings = scope.json().readTree(Files.readString(settingsFile));
			List<String> denyWrite = new ArrayList<>();
			for (JsonNode path : settings.path("sandbox").path("filesystem").path("denyWrite"))
				denyWrite.add(path.asString());
			List<String> rules = new ArrayList<>();
			for (JsonNode rule : settings.path("permissions").path("deny"))
				rules.add(rule.asString());
			Set<Path> denied = new LinkedHashSet<>(unwritable);
			List<String> command = ClaudeRunner.command("claude", "model", "low", "", List.of(), home, evidence);
			for (int i = 0; i < command.size(); ++i)
			{
				if (command.get(i).equals("--add-dir"))
				{
					// Claude Code may remove ".." from an added directory before or after following links
					Path added = Path.of(command.get(i + 1));
					denied.add(added.toRealPath());
					denied.add(added.normalize().toRealPath());
				}
			}
			for (Path folder : denied)
			{
				requireThat(denyWrite, "denyWrite").contains(folder.toString());
				requireThat(rules, "rules").contains("Edit(/" + ClaudeConnectionSettings.rulePath(folder) + "/**)");
			}
			requireThat(denyWrite, "denyWrite").doesNotContain(project.toString());
		}
	}
}
