package com.holdmyspot.cat.claude.runner.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.claude.runner.ClaudeConnectionSettings;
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
import java.util.List;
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
			HarnessRunnerScope scope = new TestHarnessRunnerScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "cat-evidence-write-")).
				toRealPath();
			NestedSessionManager manager = new NestedSessionManager(jvm.fileLocks(), root.resolve("results"),
				Clock.systemUTC(), Yielding.fileReplacer());
			NestedSession nestedSession = manager.create("claude");
			Path directory = nestedSession.directory();
			Path project = Files.createDirectories(directory.resolve("project/.git")).getParent();
			Path home = Files.createDirectories(directory.resolve("home"));
			Path evidence = Files.createDirectories(root.resolve("evidence/plugin"));
			Path file = Files.writeString(Files.createDirectories(root.resolve("completed/artifacts")).
				resolve("report.json"), "{}");
			Path settingsFile = home.resolve(".claude/settings.json");

			ClaudeConnectionSettings.writeIsolatedSettings(scope, root.resolve("missing.json"), settingsFile,
				directory.resolve("claude"), home, List.of(), directory, List.of(), List.of(evidence, file), "", null,
				project, directory, null, ExtraPermissions.NONE, "api.example", "", true, List.of(), null);

			JsonNode settings = scope.json().readTree(Files.readString(settingsFile));
			List<String> denyWrite = new ArrayList<>();
			for (JsonNode path : settings.path("sandbox").path("filesystem").path("denyWrite"))
				denyWrite.add(path.asString());
			List<String> rules = new ArrayList<>();
			for (JsonNode rule : settings.path("permissions").path("deny"))
				rules.add(rule.asString());
			for (Path denied : List.of(evidence, file.getParent()))
			{
				requireThat(denyWrite, "denyWrite").contains(denied.toString());
				requireThat(rules, "rules").contains("Edit(/" + ClaudeConnectionSettings.rulePath(denied) + "/**)");
			}
			requireThat(denyWrite, "denyWrite").doesNotContain(project.toString());
		}
	}
}
