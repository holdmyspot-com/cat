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
import com.holdmyspot.cat.common.runner.policy.ChildPolicy;
import com.holdmyspot.cat.common.runner.policy.ExtraPermissions;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.testng.annotations.Test;
import tools.jackson.databind.JsonNode;

/**
 * Verifies that a session that the optimizer starts with a denied host project can read the read-only copy that a link
 * of its project leads to, when the optimizer staged that copy inside the host project.
 */
public final class ClaudeLinkedCopyAccessTest
{
	/**
	 * Creates the test.
	 */
	public ClaudeLinkedCopyAccessTest()
	{
	}

	/**
	 * Verifies that a prompt author's file tools and commands can read the staged copy of an external file through its
	 * project's link, while the rest of the host project that holds the copy stays denied.
	 *
	 * @throws IOException if a fixture cannot be created or read
	 */
	@Test
	public void authorReadsLinkedCopyInDeniedHostProject() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			HarnessRunnerScope scope = new TestHarnessRunnerScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "cat-linked-copy-")).toRealPath();
			Path slot = Files.createDirectories(root.resolve("slots/d14/claude/s-14"));
			Path hostProject = Files.createDirectories(slot.resolve("project"));
			Path campaign = Files.createDirectories(hostProject.resolve(".cat/sessions/owner/optimizer/campaign"));
			Path copies = Files.createDirectories(campaign.resolve("staged/copy-1-copies/external/home/user/rules"));
			Path copy = Files.writeString(copies.resolve("reply-rules.md"), "Reply in one sentence.");
			Path held = Files.writeString(Files.createDirectories(campaign.resolve("held_out")).resolve("expected.json"),
				"{}");
			Path readme = Files.writeString(hostProject.resolve("README.md"), "Read me");
			Path sibling = Files.writeString(copies.resolveSibling("other.md"), "other");

			// The request's project, which the request server extracted, keeps the link to the staged copy
			Path requested = Files.createDirectories(slot.resolve("responses/r1/inputs/project/docs"));
			Files.createSymbolicLink(requested.resolve("reply-rules.md"), copy);

			NestedSessionManager manager = new NestedSessionManager(scope.fileLocks(), slot.resolve("slots/d1"),
				Clock.systemUTC(), Yielding.fileReplacer());
			NestedSession nestedSession = manager.create("claude");
			manager.copyProject(requested.getParent(), nestedSession);
			Path directory = nestedSession.directory();
			Files.createDirectories(directory.resolve("home/.claude"));
			Files.createDirectories(directory.resolve("claude"));
			Path project = directory.resolve("project");

			// What the caller denies, and what the launch itself hides, which no link of the project opens
			List<Path> deniedReads = List.of(held.getParent(), hostProject, root.resolve("slots/d14"));
			List<Path> hidden = ClaudeRunner.sessionDeniedReads(manager, nestedSession, List.of(), Map.of());
			ChildPolicy bound = new ChildPolicy(List.of(slot.resolve("slots")), List.of(), List.of(), List.of(),
				Set.of("api.anthropic.com"), false);
			Path destination = root.resolve("settings.json");
			ClaudeConnectionSettings.writeIsolatedSettings(scope, root.resolve("missing.json"), destination,
				directory.resolve("claude"), directory.resolve("home"), List.of(), directory, deniedReads,
				new CatDenials(deniedReads, List.of()), hidden, NestedSessionManager.findSessionRoots(manager.root()),
				List.of(), List.of(), "", null, project, directory, bound, ExtraPermissions.NONE, "api.anthropic.com", "",
				true, List.of(), null, true, false);
			JsonNode settings = scope.json().readTree(Files.readString(destination));
			List<String> rules = strings(settings.path("permissions").path("deny"));
			List<String> sandboxDenials = strings(settings.path("sandbox").path("filesystem").path("denyRead"));

			for (Path readable : List.of(project.resolve("docs/reply-rules.md").toRealPath(), copy))
			{
				requireThat(ReadRules.denies(rules, readable), "denied").withContext(readable, "path").isFalse();
				for (String denial : sandboxDenials)
				{
					requireThat(readable.startsWith(Path.of(denial)), "sandboxDenied").withContext(readable, "path").
						withContext(denial, "denial").isFalse();
				}
			}
			for (Path denied : List.of(held, readme, sibling))
				requireThat(ReadRules.denies(rules, denied), "denied").withContext(denied, "path").isTrue();
		}
	}

	/**
	 * Returns the strings of a JSON array.
	 *
	 * @param array the array
	 * @return the strings, in order
	 */
	private static List<String> strings(JsonNode array)
	{
		List<String> result = new ArrayList<>();
		for (JsonNode entry : array)
			result.add(entry.asString());
		return result;
	}
}
