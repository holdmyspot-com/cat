package com.holdmyspot.cat.codex.runner.test;


import com.holdmyspot.cat.common.fakes.test.TestJvmScope;

import com.holdmyspot.cat.common.fakes.test.Yielding;
import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static java.nio.charset.StandardCharsets.UTF_8;

import com.holdmyspot.cat.codex.optimizer.CodexSessions;
import com.holdmyspot.cat.codex.runner.CodexConnectionConfiguration;
import com.holdmyspot.cat.codex.runner.CodexParentMultiAgentState;
import com.holdmyspot.cat.codex.runner.CodexRunner;
import com.holdmyspot.cat.common.Platform;
import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.optimizer.adapter.RunnerSessions;
import com.holdmyspot.cat.common.optimizer.port.contract.test.VersionRegistry;
import com.holdmyspot.cat.common.runner.HarnessCapacity;
import com.holdmyspot.cat.common.runner.HarnessDependencyCaches;
import com.holdmyspot.cat.common.runner.NestedSession;
import com.holdmyspot.cat.common.runner.NestedSessionManager;
import com.holdmyspot.cat.common.runner.SessionRequestAccess;
import com.holdmyspot.cat.common.runner.policy.ChildNeeds;
import com.holdmyspot.cat.common.runner.policy.ChildPolicy;
import com.holdmyspot.cat.common.runner.policy.ExtraPermissions;
import com.holdmyspot.cat.common.runner.policy.HostAccess;
import com.holdmyspot.cat.common.runner.policy.ParentPolicy;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.testng.annotations.Test;

/**
 * Guards the session environment version that {@link CodexSessions} declares.
 */
public final class CodexSessionEnvironmentVersionTest
{
	/**
	 * The registry of session environment versions, each with the hash of what the runner gives a session at that
	 * version: its configuration, permission profile and developer instructions, and the configuration of a session
	 * whose requester's commands a sandbox limits.
	 */
	private static final Path REGISTRY = Path.of("src/test/resources/optimizer/session-environment-versions.txt");

	/**
	 * Creates the test.
	 */
	public CodexSessionEnvironmentVersionTest()
	{
	}

	/**
	 * Verifies that the declared session environment version is registered with the hash of the configuration,
	 * permission profile and developer instructions that the runner gives a session for a fixed host configuration, and
	 * of the configuration that it gives such a session when a sandbox limits the requester's commands, so that changing
	 * any of them requires a decision about the version.
	 *
	 * @throws IOException if the configuration or the registry cannot be read or written
	 */
	@Test
	public void versionMatchesConfiguration() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope())
		{
			// Requirement: R-M1
			// Requirement: R-I258
			try (TemporaryDirectories cleanup = new TemporaryDirectories())
			{
				Path root = cleanup.add(Files.createTempDirectory("cat-codex-session-environment-"));
				Path source = root.resolve("host.toml");
				Path destination = root.resolve("home/.codex/config.toml");
				Path temporaryDirectory = Files.createDirectories(root.resolve("home/tmp"));
				Path npmCache = Files.createDirectories(root.resolve("npm-cache"));
				Path mavenCache = Files.createDirectories(root.resolve("maven-cache"));
				HarnessDependencyCaches caches = new HarnessDependencyCaches(List.of(npmCache, mavenCache),
					Map.of("NPM_CONFIG_CACHE", npmCache.toString(), "MAVEN_OPTS",
						"-Dmaven.repo.local=" + mavenCache.resolve("repository")));
				Path evidence = Files.createDirectories(root.resolve("evidence"));
				Path deniedFile = Files.writeString(root.resolve("campaign.json"), "{}");
				Path hostProject = Files.createDirectories(root.resolve("project"));
				Files.writeString(hostProject.resolve("AGENTS.md"), "Follow the handbook.", UTF_8);
				NestedSessionManager manager = new NestedSessionManager(jvm.fileLocks(),
					hostProject.resolve("results"),
					Clock.systemUTC(),
					Yielding.fileReplacer());
				NestedSession nestedSession = manager.create("codex");
				// The session's project links to a file outside it, so the nested session holds a read-only copy of that file,
				// which the session's profile lets it read
				Files.writeString(root.resolve("outside.md"), "Outside.", UTF_8);
				Path linkedProject = Files.createDirectories(root.resolve("linked-project"));
				Files.createSymbolicLink(linkedProject.resolve("outside.md"), Path.of("../outside.md"));
				manager.copyProject(linkedProject, nestedSession);
				manager.snapshotProject(nestedSession);
				Path sessionCodexFolder = Files.createDirectories(nestedSession.directory().resolve("home/.codex"));
				Files.writeString(sessionCodexFolder.resolve("auth.json"), "{}");
				Files.createDirectories(hostProject.resolve("results/workspaces"));
				Files.writeString(source, """
					model = "gpt-6-sol"
					model_reasoning_effort = "medium"
					project_doc_fallback_filenames = ["GUIDE.md", "TEAM.md"]
					project_doc_max_bytes = 16384
					approval_policy = "never"

					[sandbox_workspace_write]
					network_access = true

					[features]
					multi_agent_v2 = true

					[agents]
					max_threads = 3

					[permissions.cat]
					extends = ":workspace"
					[permissions.cat.filesystem]
					"/shared" = "read"

					[hooks.state."cat@cat:hooks/hooks.json:session_start:0:0"]
					trusted_hash = "sha256:0000000000000000000000000000000000000000000000000000000000000001"
					""", UTF_8);

				// Windows adds only the choice of sandbox backend that enforces the same profile, so the hash covers the
				// configuration that other platforms receive
				// Every session that the runner starts may hand a runner launch to its runner, even one that may request
				// no session
				SessionRequestAccess requestAccess = SessionRequestAccess.allowing(nestedSession, root.resolve("artifact"), 0,
					Platform.LINUX_X64, SessionRequestAccess.Shell.POSIX).orElseThrow();
				// The session's credential settings come from its launch's source home, never from the host configuration
				String credentialSettings = """
					openai_base_url = "http://localhost:2455/backend-api/codex"
					forced_login_method = "api"
					""";
				Files.createDirectories(destination.getParent());
				ChildNeeds needs = new ChildNeeds(root.resolve("home").toAbsolutePath(), caches.directories(), List.of(),
					Set.of());
				CodexConnectionConfiguration.copy(source, destination, root.resolve("home"), credentialSettings,
					nestedSession.directory().resolve("project"), caches, temporaryDirectory, 0, requestAccess,
					Platform.LINUX_X64, CodexParentMultiAgentState.NONE, ChildPolicy.intersect(ParentPolicy.UNSANDBOXED, needs),
					ExtraPermissions.NONE, null);
				// A sandboxed requester's session gets further settings, such as the mark that keeps Codex from trusting its
				// project, so the hash covers that configuration too
				Path sandboxedDestination = root.resolve("sandboxed/.codex/config.toml");
				Files.createDirectories(sandboxedDestination.getParent());
				ParentPolicy sandboxedRequester = new ParentPolicy(true, List.of(root.toRealPath()), List.of(), List.of(),
					List.of(), HostAccess.NONE, false, List.of());
				CodexConnectionConfiguration.copy(source, sandboxedDestination, root.resolve("home"), credentialSettings,
					nestedSession.directory().resolve("project"), caches, temporaryDirectory, 0, requestAccess,
					Platform.LINUX_X64, CodexParentMultiAgentState.NONE, ChildPolicy.intersect(sandboxedRequester, needs),
					ExtraPermissions.NONE, null);
				// Bubblewrap hides the denied directory that holds the read-only paths, so the profile does not list what is
				// under it
				Path bin = Files.createDirectories(root.resolve("bin"));
				Path bubblewrap = Files.writeString(bin.resolve("bwrap"), "");
				requireThat(bubblewrap.toFile().setExecutable(true), "setExecutable").isTrue();
				String profile = CodexRunner.addSessionProfile(destination, manager, nestedSession, List.of(evidence),
					List.of(deniedFile, hostProject), Platform.LINUX_X64, Map.of("PATH", bin.toString()), requestAccess);
				CodexConnectionConfiguration.copyTrustedCatHooks(source, destination);

				// The instructions name paths in plain text, which each platform separates in its own way
				String instructions = CodexRunner.developerInstructions(manager.root().toRealPath(),
					nestedSession.directory().resolve("project"), nestedSession.directory().resolve("home"), "").
					replace(root.toRealPath().toString(), "<root>").replace(root.toString(), "<root>").replace('\\', '/');

				// Session folders differ per nested session, so the hash covers the configuration and instructions with their
				// root and the nested session's identifier replaced
				String configuration = (replaceRoot(Files.readString(destination, UTF_8).replace("\r\n", "\n"), root) +
					"\ninstructions = " + instructions + "\n").replace(nestedSession.id(), "<session>");
				String sandboxedConfiguration = replaceRoot(Files.readString(sandboxedDestination, UTF_8).
					replace("\r\n", "\n"), root).replace(nestedSession.id(), "<session>");
				RunnerSessions.Settings sessionSettings = new RunnerSessions.Settings(jvm, root, root, List::of, false,
					Map.of(), root, HarnessCapacity.unlimited(), Clock.systemUTC(), Yielding.fileReplacer());
				int version = new CodexSessions(sessionSettings).sessionEnvironmentVersion();
				VersionRegistry.requireRegistered(REGISTRY, "session environment", version,
					VersionRegistry.hash(configuration + "\nprofile = " + profile + "\nsandboxed = " + sandboxedConfiguration));
			}
		}
	}

	/**
	 * Replaces each path below a root in a configuration with {@code <root>} followed by the path's names, separated
	 * by {@code /}, so that every platform hashes the same content.
	 *
	 * @param configuration the configuration
	 * @param root          the root, which the configuration names in its own form or its real form, inside TOML
	 *                      strings that escape each backslash or in literal strings that do not
	 * @return the configuration with the root replaced
	 * @throws IOException if the root's real path cannot be read
	 */
	private static String replaceRoot(String configuration, Path root) throws IOException
	{
		String result = configuration;
		for (Path form : List.of(root.toRealPath(), root))
		{
			String escaped = form.toString().replace("\\", "\\\\");
			result = Pattern.compile(Pattern.quote(escaped) + "([^\"]*)").matcher(result).
				replaceAll(match -> Matcher.quoteReplacement("<root>" + match.group(1).replace("\\\\", "/")));
			result = Pattern.compile(Pattern.quote(form.toString()) + "([^\"']*)").matcher(result).
				replaceAll(match -> Matcher.quoteReplacement("<root>" + match.group(1).replace('\\', '/')));
		}
		return result;
	}
}
