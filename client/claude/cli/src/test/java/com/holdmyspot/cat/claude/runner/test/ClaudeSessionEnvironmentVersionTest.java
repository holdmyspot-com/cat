package com.holdmyspot.cat.claude.runner.test;


import com.holdmyspot.cat.common.fakes.test.Yielding;
import static java.nio.charset.StandardCharsets.UTF_8;

import com.holdmyspot.cat.claude.optimizer.ClaudeSessions;
import com.holdmyspot.cat.claude.runner.ClaudeConnectionSettings;
import com.holdmyspot.cat.claude.runner.ClaudeRunner;
import com.holdmyspot.cat.claude.runner.ClaudeSessionRole;
import com.holdmyspot.cat.common.Platform;
import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.optimizer.adapter.RunnerSessions;
import com.holdmyspot.cat.common.optimizer.port.contract.test.VersionRegistry;
import com.holdmyspot.cat.common.runner.HarnessCapacity;
import com.holdmyspot.cat.common.runner.HarnessRunnerScope;
import com.holdmyspot.cat.common.runner.NestedSession;
import com.holdmyspot.cat.common.runner.NestedSessionManager;
import com.holdmyspot.cat.common.runner.SessionRequestAccess;
import com.holdmyspot.cat.common.runner.fakes.test.TestHarnessRunnerScope;
import com.holdmyspot.cat.common.runner.policy.ExtraPermissions;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.testng.annotations.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * Guards the session environment version that {@link ClaudeSessions} declares.
 */
public final class ClaudeSessionEnvironmentVersionTest
{
	/**
	 * The registry of session environment versions and the hash of the isolated settings of each.
	 */
	private static final Path REGISTRY = Path.of("src/test/resources/optimizer/session-environment-versions.txt");

	/**
	 * Creates the test.
	 */
	public ClaudeSessionEnvironmentVersionTest()
	{
	}

	/**
	 * Verifies that the declared session environment version is registered with the hash of the isolated settings that
	 * the runner writes for a fixed host configuration, for a trial, a control trial and an evaluator, so that changing
	 * those settings requires a decision about the version.
	 *
	 * @throws IOException if the settings or the registry cannot be read or written
	 */
	@Test
	public void versionMatchesSettings() throws IOException
	{
		// Requirement: R-M1
		try (HarnessRunnerScope scope = new TestHarnessRunnerScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-claude-session-environment-")).toRealPath();
			Path source = root.resolve("settings.json");
			Path destination = root.resolve("isolated/settings.json");
			Path claudeTemporaryDirectory = root.resolve("cat-temp/claude");
			Path deniedFile = Files.writeString(root.resolve("campaign.json"), "{}");
			Path deniedDirectory = Files.createDirectory(root.resolve("trials"));
			Path hostProject = Files.createDirectories(root.resolve("project"));
			Files.writeString(hostProject.resolve("CLAUDE.md"), "Follow the handbook.", UTF_8);
			// The settings deny the entries beside the folders on the way to the session, by their names, so the slot has
			// the same name in every run
			NestedSessionManager manager = new NestedSessionManager(scope.fileLocks(), hostProject.resolve("results"),
				Clock.systemUTC(), Yielding.fileReplacer()).withFixedSlotId("slot-1");
			NestedSession nestedSession = manager.create("claude");
			manager.snapshotProject(nestedSession);
			Files.createDirectories(nestedSession.directory().resolve("home/.claude"));
			Files.createDirectories(hostProject.resolve("results/workspaces"));
			Files.writeString(source, """
				{
				  "env": {"ANTHROPIC_BASE_URL": "https://host.example"},
				  "sandbox": {
				    "network": {"allowedDomains": ["registry.npmjs.org"]},
				    "filesystem": {"allowWrite": ["/workspace"], "allowRead": ["/shared"], "denyRead": ["/secrets"]}
				  },
				  "permissions": {"allow": ["Bash(git status)"], "deny": ["Read(//secrets/**)"]},
				  "hooks": {"Stop": []}
				}
				""", UTF_8);

			// Every session that the runner starts may hand a runner launch to its runner, even one that may request
			// no session
			SessionRequestAccess requestAccess = SessionRequestAccess.allowing(nestedSession, root.resolve("artifact"), 0,
				Platform.LINUX_X64, SessionRequestAccess.Shell.POSIX).orElseThrow();
			List<Path> deniedReads = ClaudeRunner.sessionDeniedReads(manager, nestedSession,
				List.of(deniedFile, deniedDirectory, hostProject), Map.of());
			List<Path> dependencyCaches = List.of(root.resolve("host-home/.npm"), root.resolve("host-home/.m2"));
			Path project = nestedSession.directory().resolve("project");
			// A trial and a control trial run with the prompt cache lifetime of their role
			String promptCacheTtl = ClaudeSessionRole.TRIAL.promptCacheTtl();
			ClaudeConnectionSettings.writeIsolatedSettings(scope, source, destination, claudeTemporaryDirectory,
				claudeTemporaryDirectory.resolve("home"), dependencyCaches, nestedSession.directory(), deniedReads, "",
				requestAccess,
				project, nestedSession.directory(), null, ExtraPermissions.NONE, "api.anthropic.com", promptCacheTtl);
			Path controlDestination = root.resolve("isolated/control-settings.json");
			ClaudeConnectionSettings.writeIsolatedSettings(scope, source, controlDestination, claudeTemporaryDirectory,
				claudeTemporaryDirectory.resolve("home"), dependencyCaches, nestedSession.directory(), deniedReads, "claude-md",
				requestAccess, project, nestedSession.directory(), null, ExtraPermissions.NONE, "api.anthropic.com",
				promptCacheTtl);

			// An evaluator runs with the prompt cache lifetime and the tools of its role, and without a sandbox
			Path evaluatorDestination = root.resolve("isolated/evaluator-settings.json");
			ClaudeConnectionSettings.writeIsolatedSettings(scope, source, evaluatorDestination, claudeTemporaryDirectory,
				claudeTemporaryDirectory.resolve("home"), dependencyCaches, nestedSession.directory(), deniedReads, "",
				requestAccess, project, nestedSession.directory(), null, ExtraPermissions.NONE, "api.anthropic.com",
				ClaudeSessionRole.EVALUATOR.promptCacheTtl(), ClaudeSessionRole.EVALUATOR.sandboxed(),
					ClaudeSessionRole.EVALUATOR.tools());

			String settings = normalize(scope.json(), destination, root, nestedSession) + "\n" +
				normalize(scope.json(), controlDestination, root, nestedSession) + "\n" +
				normalize(scope.json(), evaluatorDestination, root, nestedSession);
			RunnerSessions.Settings sessionSettings = new RunnerSessions.Settings(scope, root, root, List::of, false,
				Map.of(), root, HarnessCapacity.unlimited(), Clock.systemUTC(), Yielding.fileReplacer());
			int version = new ClaudeSessions(sessionSettings).sessionEnvironmentVersion();
			VersionRegistry.requireRegistered(REGISTRY, "session environment", version,
				VersionRegistry.hash(settings));
		}
	}

	/**
	 * Returns the content of a settings file with its root and its nested session's identifier replaced, because session
	 * folders differ per nested session.
	 *
	 * @param json          the JSON mapper that wrote the settings
	 * @param file          the settings file
	 * @param root          the root
	 * @param nestedSession the nested session
	 * @return the normalized settings
	 * @throws IOException if the file cannot be read
	 */
	private static String normalize(JsonMapper json, Path file, Path root, NestedSession nestedSession) throws IOException
	{
		// The mapper ends its lines with the platform's line separator
		return replaceRoot(withoutExcludesAboveRoot(json, Files.readString(file, UTF_8), root), root).
			replace(nestedSession.id(), "<session>").replace("\r\n", "\n");
	}

	/**
	 * Keeps only the instruction files that the settings exclude at or below a root, each with the root replaced by
	 * {@code <root>} and its names separated by {@code /}. The settings exclude the files of every directory above the
	 * session folder, and the directories above the root differ between machines.
	 *
	 * @param json     the JSON mapper that wrote the settings
	 * @param settings the settings
	 * @param root     the root
	 * @return the settings with the other excluded files removed
	 */
	private static String withoutExcludesAboveRoot(JsonMapper json, String settings, Path root)
	{
		ObjectNode tree = (ObjectNode) json.readTree(settings);
		String name = root.getFileName().toString();
		ArrayNode kept = json.createArrayNode();
		for (JsonNode exclude : tree.path("claudeMdExcludes"))
		{
			String text = exclude.asString();
			int start = text.indexOf(name);
			if (start >= 0)
				kept.add("<root>" + text.substring(start + name.length()).replaceAll("\\\\+", "/"));
		}
		tree.set("claudeMdExcludes", kept);
		return json.writeValueAsString(tree);
	}

	/**
	 * Replaces each path below a root in the settings with {@code <root>} followed by the path's names, separated by
	 * {@code /}, so that every platform hashes the same content.
	 *
	 * @param settings the settings
	 * @param root     the root, which the settings name inside JSON strings that escape each backslash, or in the
	 *                 form that a permission rule names it
	 * @return the settings with the root replaced
	 */
	private static String replaceRoot(String settings, Path root)
	{
		String escaped = root.toString().replace("\\", "\\\\");
		String result = Pattern.compile(Pattern.quote(escaped) + "([^\"]*)").matcher(settings).
			replaceAll(match -> Matcher.quoteReplacement("<root>" + match.group(1).replace("\\\\", "/")));
		return result.replace(ClaudeConnectionSettings.rulePath(root), "<root>");
	}
}
