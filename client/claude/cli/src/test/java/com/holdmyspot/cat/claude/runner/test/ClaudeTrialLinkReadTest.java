package com.holdmyspot.cat.claude.runner.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static java.nio.charset.StandardCharsets.UTF_8;

import com.holdmyspot.cat.claude.runner.ClaudeConnectionSettings;
import com.holdmyspot.cat.claude.runner.ClaudeRunner;
import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.fakes.test.TestJvmScope;
import com.holdmyspot.cat.common.fakes.test.Yielding;
import com.holdmyspot.cat.common.optimizer.inventory.Overlay;
import com.holdmyspot.cat.common.optimizer.port.SourceSelection;
import com.holdmyspot.cat.common.optimizer.workspace.ForkTree;
import com.holdmyspot.cat.common.optimizer.workspace.StagedSources;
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
import java.util.stream.Stream;

import org.testng.annotations.Test;
import tools.jackson.databind.JsonNode;

/**
 * Verifies that the settings of a trial let Claude Code's file tools read each file that a symbolic link of the trial's
 * project leads to, whether the link leads inside the project or to a read-only copy that lies outside it.
 * <p>
 * Claude Code 2.1.333 refuses a {@code Read} of a link whose real target lies outside the session's working
 * directories with a {@code permission_denied} event whose reason type is {@code workingDir} and whose reason says that
 * the path "resolves through a symlink to" a path "outside the allowed working directories", unless a {@code Read}
 * rule that allows the target and a {@code Read} rule that allows the link's own path both apply. The test applies that
 * rule to the settings that the runner writes.
 */
public final class ClaudeTrialLinkReadTest
{
	/**
	 * Creates the test.
	 */
	public ClaudeTrialLinkReadTest()
	{
	}

	/**
	 * Verifies that a trial whose project holds a declared link to a file inside the project and a declared link to a
	 * file outside it reads both files through the links, although the outside file's read-only copy lies in a folder
	 * that the trial may not read besides, and that no rule denies a link's path or its target.
	 *
	 * @throws IOException if a fixture cannot be created or read
	 */
	@Test
	public void trialFileToolsReadDeclaredLinks() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			HarnessRunnerScope scope = new TestHarnessRunnerScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "cat-trial-links-")).toRealPath();
			Path slot = Files.createDirectories(root.resolve("slots/d4/claude/s-4"));
			Path hostProject = Files.createDirectories(slot.resolve("project"));
			Path campaign = Files.createDirectories(hostProject.resolve(".cat/sessions/owner/optimizer/campaign"));
			Path held = Files.writeString(Files.createDirectories(campaign.resolve("held_out")).resolve("expected.json"),
				"{}");

			// The user's project links to a file inside it and to a file outside it, and declares both
			Path source = Files.createDirectories(root.resolve("source"));
			Files.writeString(source.resolve("AGENTS.md"), "Follow docs/handbook.md and docs/reply-rules.md.", UTF_8);
			Files.writeString(Files.createDirectories(source.resolve("shared")).resolve("handbook.md"), "handbook",
				UTF_8);
			Path external = Files.writeString(Files.createDirectories(root.resolve("external")).
				resolve("reply-rules.md"), "Reply in one sentence.", UTF_8);
			Files.createDirectories(source.resolve("docs"));
			Files.createSymbolicLink(source.resolve("docs/handbook.md"), Path.of("../shared/handbook.md"));
			Files.createSymbolicLink(source.resolve("docs/reply-rules.md"), external);
			Path declaredHandbook = Path.of("docs/handbook.md");
			Path declaredRules = Path.of("docs/reply-rules.md");
			ForkTree tree = ForkTree.record(source, campaign.resolve("fork-record"),
				Set.of(Path.of("AGENTS.md"), Path.of("shared"), Path.of("docs"), external));
			SourceSelection selection = new SourceSelection(Set.of(Path.of("AGENTS.md")), Set.of(), List.of(),
				Set.of(declaredHandbook, declaredRules));
			Path staged = new StagedSources(tree, campaign.resolve("staged")).
				stage(Overlay.of(tree.inventory()), Set.of(), selection);

			NestedSessionManager manager = new NestedSessionManager(scope.fileLocks(), slot.resolve("slots/d1"),
				Clock.systemUTC(), Yielding.fileReplacer());
			NestedSession nestedSession = manager.create("claude");
			manager.copyProject(staged, nestedSession);
			Path directory = nestedSession.directory();
			Files.createDirectories(directory.resolve("home/.claude"));
			Files.createDirectories(directory.resolve("claude"));
			Path project = directory.resolve("project");

			// CAT hides the host project and the slots for its own purposes, and the caller denies the held-out folder
			List<Path> catDeniedReads = List.of(hostProject, root.resolve("slots/d4"));
			List<Path> callerDeniedReads = List.of(held.getParent(), hostProject, root.resolve("slots/d4"));
			List<Path> launchDeniedReads = ClaudeRunner.sessionDeniedReads(manager, nestedSession, List.of(), Map.of());
			ChildPolicy bound = new ChildPolicy(List.of(slot.resolve("slots")), List.of(), List.of(), List.of(),
				Set.of("api.anthropic.com"), false);
			Path destination = root.resolve("settings.json");
			ClaudeConnectionSettings.writeIsolatedSettings(scope, root.resolve("missing.json"), destination,
				directory.resolve("claude"), directory.resolve("home"), List.of(), directory, callerDeniedReads,
				new CatDenials(catDeniedReads, List.of()), launchDeniedReads,
				NestedSessionManager.findSessionRoots(manager.root()), List.of(), List.of(), "", null, project,
				directory, bound,
				ExtraPermissions.NONE, "api.anthropic.com", "", true, List.of(), null, true, false);
			JsonNode settings = scope.json().readTree(Files.readString(destination));
			List<String> allow = strings(settings.path("permissions").path("allow"));
			List<String> deny = strings(settings.path("permissions").path("deny"));
			List<String> sandboxDenials = strings(settings.path("sandbox").path("filesystem").path("denyRead"));

			Path realProject = project.toRealPath();
			requireThat(Files.readString(project.resolve("docs/handbook.md"), UTF_8), "handbook").
				isEqualTo("handbook");
			requireThat(Files.readString(project.resolve("docs/reply-rules.md"), UTF_8), "replyRules").
				isEqualTo("Reply in one sentence.");
			List<Path> links = new ArrayList<>();
			try (Stream<Path> paths = Files.walk(project))
			{
				paths.filter(Files::isSymbolicLink).forEach(links::add);
			}
			requireThat(links, "links").contains(project.resolve("docs/handbook.md")).
				contains(project.resolve("docs/reply-rules.md"));
			boolean sawOutside = false;
			for (Path link : links)
			{
				Path target = link.toRealPath();
				for (Path path : List.of(link, target))
				{
					requireThat(ReadRules.denies(deny, path), "denied").withContext(path, "path").isFalse();
					for (String denial : sandboxDenials)
					{
						requireThat(path.startsWith(Path.of(denial)), "sandboxDenied").withContext(path, "path").
							withContext(denial, "denial").isFalse();
					}
				}
				if (target.startsWith(realProject))
					continue;
				sawOutside = true;
				requireThat(allowsRead(allow, realProject, target), "targetAllowed").withContext(target, "target").
					isTrue();
				requireThat(allowsRead(allow, realProject, link), "linkAllowed").withContext(link, "link").isTrue();
			}
			requireThat(sawOutside, "sawOutside").isTrue();
		}
	}

	/**
	 * Indicates whether the {@code Read} allow rules of a session allow reading a path, as Claude Code applies them to
	 * the path of a link or its real target.
	 *
	 * @param allow   the session's allow rules
	 * @param project the session's real project directory, to which the rule {@code Read(./**)} refers
	 * @param path    the path
	 * @return {@code true} if a rule allows the path
	 */
	private static boolean allowsRead(List<String> allow, Path project, Path path)
	{
		List<String> rules = new ArrayList<>();
		for (String rule : allow)
		{
			if (!rule.equals("Read(./**)"))
				rules.add(rule);
			else if (path.startsWith(project))
				return true;
		}
		return ReadRules.denies(rules, path);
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
