package com.holdmyspot.cat.codex.runner.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static org.testng.Assert.expectThrows;

import com.holdmyspot.cat.codex.layout.CodexSystemFolder;
import com.holdmyspot.cat.codex.optimizer.InstalledPlugins;
import com.holdmyspot.cat.codex.runner.CodexAuthentication;
import com.holdmyspot.cat.codex.runner.CodexConnectionConfiguration;
import com.holdmyspot.cat.codex.runner.CodexParentMultiAgentState;
import com.holdmyspot.cat.codex.runner.CodexRunner;
import com.holdmyspot.cat.codex.runner.CodexSessionLogin;
import com.holdmyspot.cat.common.Platform;
import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.fakes.test.Yielding;
import com.holdmyspot.cat.common.runner.AuthenticationOptions;
import com.holdmyspot.cat.common.runner.HarnessDependencyCaches;
import com.holdmyspot.cat.common.runner.SessionRequestAccess;
import com.holdmyspot.cat.common.runner.policy.ChildNeeds;
import com.holdmyspot.cat.common.runner.policy.ChildPolicy;
import com.holdmyspot.cat.common.runner.policy.ExtraPermissions;
import com.holdmyspot.cat.common.runner.policy.HostAccess;
import com.holdmyspot.cat.common.runner.policy.ParentPolicy;
import com.holdmyspot.cat.common.runner.policy.ParentWrites;
import com.holdmyspot.cat.common.runner.policy.PolicyRefusal;
import com.holdmyspot.cat.common.runner.policy.SessionRefusedException;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;
import org.testng.annotations.DataProvider;
import org.testng.annotations.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;
import tools.jackson.dataformat.toml.TomlMapper;

/**
 * Tests {@link CodexConnectionConfiguration}.
 */
public final class CodexConnectionConfigurationTest
{
	/**
	 * Verifies that refreshing an interrupted session of a sandboxed requester keeps the session's own registrations,
	 * hook approvals and trust in other folders, marks its project untrusted again even though the retained
	 * configuration trusts it, and replaces the former connection and permissions with the current parent's settings.
	 *
	 * @throws IOException if fixture I/O fails
	 */
	@Test
	public void resumedConfigurationKeepsPluginsAndTrust() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-codex-resume-")).toRealPath();
			Path session = Files.createDirectories(root.resolve("session"));
			Path project = Files.createDirectory(session.resolve("project"));
			Path home = Files.createDirectory(session.resolve("home"));
			Path cat = Files.createDirectories(home.resolve("plugins/cache/cat/cat/1/.codex-plugin"));
			Files.writeString(cat.resolve("plugin.json"), "{}");
			Path trial = Files.createDirectories(home.resolve("plugins/cache/trial/trial/1/.codex-plugin"));
			Files.writeString(trial.resolve("plugin.json"), "{}");
			Path destination = home.resolve("config.toml");
			Path source = Files.writeString(root.resolve("parent.toml"), """
				model = "current-model"
				[plugins."host@host"]
				enabled = true
				""");
			JsonMapper json = JsonMapper.builder().build();
			String catHook = "cat@cat:hooks/hooks.json:session_start:0:0";
			String trialHook = "hooks/hooks.json:post_tool_use:0:0";
			String catHash = "sha256:" + "b".repeat(64);
			String trialHash = "sha256:" + "c".repeat(64);
			Files.writeString(destination, """
				model = "old-model"
				tool_output_token_limit = 99
				[plugins."cat@cat"]
				enabled = true
				[plugins."trial@trial"]
				enabled = true
				[plugins."trial@trial".mcp_servers.trial-server]
				enabled_tools = ["one", "two"]
				[marketplaces.cat]
				source = %s
				source_type = "local"
				[marketplaces.trial]
				source = %s
				source_type = "local"
				[hooks.state."%s"]
				trusted_hash = "%s"
				[hooks.state."trial@trial:%s"]
				trusted_hash = "%s"
				enabled = false
				[projects.%s]
				trust_level = "trusted"
				[projects.%s]
				trust_level = "trusted"
				[permissions.cat-runner.network.domains]
				"old-host.example" = "allow"
				[shell_environment_policy.set]
				CAT_OLD_REQUEST_TOKEN = "old-token"
				""".formatted(json.writeValueAsString(home.resolve("plugins/cat-marketplace").toString()),
				json.writeValueAsString(home.resolve("plugins/trial-marketplace").toString()), catHook, catHash, trialHook,
				trialHash, json.writeValueAsString(project.toString()), json.writeValueAsString(root.toString())));
			TomlMapper toml = TomlMapper.builder().build();
			JsonNode prior = toml.readTree(Files.readString(destination));
			Path secret = Files.writeString(root.resolve("secret"), "private");
			Path deniedRead = Files.writeString(root.resolve("denied-read"), "private");
			ParentPolicy parent = new ParentPolicy(true, List.of(session), List.of(), List.of(secret), List.of(),
				HostAccess.listed(Set.of("current-host.example")), false, List.of());
			ChildPolicy policy = ChildPolicy.intersect(parent, new ChildNeeds(session, List.of(), List.of(),
				Set.of("current-host.example")));

			// Reopen both the original configuration and one already refreshed by the runner.
			Path staged = home.resolve("staged.toml");
			for (int attempt = 0; attempt < 2; ++attempt)
			{
				CodexConnectionConfiguration.copy(source, staged, project, HarnessDependencyCaches.NONE,
					home.resolve("tmp"), 42, null, Platform.LINUX_X64, CodexParentMultiAgentState.NONE, policy,
					ExtraPermissions.NONE, destination);
				CodexConnectionConfiguration.addSessionProfile(staged, List.of(), List.of(deniedRead));
				Yielding.fileReplacer().replace(staged, destination);
			}

			requireThat(CodexRunner.installedCat(home), "catInstallation").isEqualTo(cat.getParent());
			requireThat(InstalledPlugins.of(home, "trial@trial"), "trialInstallation").isEqualTo(List.of(trial.getParent()));
			requireThat(InstalledPlugins.names(home), "pluginNames").isEqualTo(List.of("cat@cat", "trial@trial"));
			requireThat(CodexConnectionConfiguration.pluginHookApprovals(destination, "trial"), "trialApprovals").
				isEqualTo(Map.of(trialHook, trialHash));
			Path childConfiguration = home.resolve("child.toml");
			CodexConnectionConfiguration.copyTrustedCatHooks(destination, childConfiguration);
			JsonNode appliedCatTrust = toml.readTree(Files.readString(childConfiguration)).path("hooks").path("state");
			requireThat(appliedCatTrust.path(catHook).path("trusted_hash").asString(), "catApproval").isEqualTo(catHash);
			JsonNode refreshed = toml.readTree(Files.readString(destination));
			for (String table : List.of("plugins", "marketplaces"))
				requireThat(refreshed.path(table), table).isEqualTo(prior.path(table));
			requireThat(refreshed.path("projects"), "projects").
				isEqualTo(projectTrust(Map.of(project.toString(), "untrusted", root.toString(), "trusted")));
			requireThat(refreshed.path("hooks").path("state"), "hookTrust").isEqualTo(prior.path("hooks").path("state"));
			requireThat(refreshed.path("model").asString(), "model").isEqualTo("current-model");
			requireThat(refreshed.path("tool_output_token_limit").asInt(), "toolOutputLimit").isEqualTo(42);
			JsonNode profile = refreshed.path("permissions").path("cat-runner");
			requireThat(profile.path("network").path("domains").path("current-host.example").asString(), "currentHost").
				isEqualTo("allow");
			requireThat(profile.path("network").path("domains").has("old-host.example"), "oldHost").isFalse();
			requireThat(profile.path("filesystem").path(secret.toString()).asString(), "currentDenial").isEqualTo("deny");
			requireThat(refreshed.path("permissions").path("cat-denied-reads").path("filesystem").
				path(deniedRead.toString()).asString(), "additionalDenial").isEqualTo("deny");
			requireThat(refreshed.path("shell_environment_policy").path("set").has("CAT_OLD_REQUEST_TOKEN"),
				"oldRequestToken").isFalse();
		}
	}

	/**
	 * Verifies that the session of a sandboxed requester marks its project untrusted, so that Codex neither loads the
	 * project's {@code .codex} configuration nor records the project as trusted when a thread starts in it.
	 *
	 * @throws IOException if fixture I/O fails
	 */
	@Test
	public void distrustsProjectOfSandboxedRequester() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-codex-untrusted-")).toRealPath();
			Path project = Files.createDirectory(root.resolve("project"));
			Path destination = root.resolve("home/config.toml");

			copy(root.resolve("missing.toml"), destination, project, sandboxedPolicy(root));

			requireThat(TomlMapper.builder().build().readTree(Files.readString(destination)).path("projects"), "projects").
				isEqualTo(projectTrust(Map.of(project.toString(), "untrusted")));
		}
	}

	/**
	 * Verifies that a project reached through a symbolic link is untrusted under both paths that Codex looks up: the
	 * working directory that it receives and that directory's real path.
	 *
	 * @throws IOException if fixture I/O fails
	 */
	@Test
	public void distrustsBothPathsOfLinkedProject() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-codex-untrusted-link-")).toRealPath();
			Path real = Files.createDirectory(root.resolve("real"));
			Path project = Files.createSymbolicLink(root.resolve("project"), real);
			Path destination = root.resolve("home/config.toml");

			copy(root.resolve("missing.toml"), destination, project, sandboxedPolicy(root));

			requireThat(TomlMapper.builder().build().readTree(Files.readString(destination)).path("projects"), "projects").
				isEqualTo(projectTrust(Map.of(project.toString(), "untrusted", real.toString(), "untrusted")));
		}
	}

	/**
	 * Verifies that on Windows, where Codex lowercases the path that it looks up, a retained entry that trusts the
	 * project under another spelling of its case is replaced by an untrusted entry under the lowercase path.
	 *
	 * @throws IOException if fixture I/O fails
	 */
	@Test
	public void replacesWindowsTrustInAnotherCase() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-codex-untrusted-case-")).toRealPath();
			Path project = Files.createDirectory(root.resolve("Project"));
			Path retained = Files.writeString(root.resolve("retained.toml"), """
				[projects."%s"]
				trust_level = "trusted"
				""".formatted(toml(project)));
			Path destination = root.resolve("home/config.toml");

			CodexConnectionConfiguration.copy(root.resolve("missing.toml"), destination, project,
				HarnessDependencyCaches.NONE, root.resolve("tmp"), 0, null, Platform.WINDOWS_X64,
				CodexParentMultiAgentState.NONE, sandboxedPolicy(root), ExtraPermissions.NONE, retained);

			requireThat(TomlMapper.builder().build().readTree(Files.readString(destination)).path("projects"), "projects").
				isEqualTo(projectTrust(Map.of(project.toString().toLowerCase(Locale.ROOT), "untrusted")));
		}
	}

	/**
	 * Verifies that the session of a requester without a sandbox records no trust for its project, and keeps the trust
	 * that its retained configuration records.
	 *
	 * @throws IOException if fixture I/O fails
	 */
	@Test
	public void keepsTrustOfUnsandboxedRequester() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-codex-trust-")).toRealPath();
			Path project = Files.createDirectory(root.resolve("project"));
			Path retained = Files.writeString(root.resolve("retained.toml"), """
				[projects."%s"]
				trust_level = "trusted"
				""".formatted(toml(project)));
			Path started = root.resolve("started/config.toml");
			Path resumed = root.resolve("resumed/config.toml");
			ChildPolicy policy = sandboxedPolicy(root).unsandboxed();

			copy(root.resolve("missing.toml"), started, project, policy);
			CodexConnectionConfiguration.copy(root.resolve("missing.toml"), resumed, project,
				HarnessDependencyCaches.NONE, root.resolve("tmp"), 0, null, Platform.LINUX_X64,
				CodexParentMultiAgentState.NONE, policy, ExtraPermissions.NONE, retained);

			TomlMapper mapper = TomlMapper.builder().build();
			requireThat(mapper.readTree(Files.readString(started)).has("projects"), "startedProjects").isFalse();
			requireThat(mapper.readTree(Files.readString(resumed)).path("projects"), "resumedProjects").
				isEqualTo(projectTrust(Map.of(project.toString(), "trusted")));
		}
	}

	/**
	 * Verifies that the runner configuration grants writes only to its copied project's Git metadata, while keeping
	 * configuration and hooks read-only even through validator and denied-read profiles.
	 *
	 * @throws IOException if fixture I/O fails
	 */
	@Test
	public void configuresProjectGitPermissions() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-codex-git-"));
			Path project = Files.createDirectories(root.resolve("project"));
			Path git = Files.createDirectories(project.resolve(".git"));
			Path evidence = Files.createDirectories(project.resolve("evidence"));
			Path secret = Files.writeString(project.resolve("secret"), "private");
			Path destination = root.resolve("home/config.toml");

			CodexConnectionConfiguration.copy(root.resolve("missing.toml"), destination, root.resolve("project"),
				HarnessDependencyCaches.NONE,
				root.resolve("tmp"), 0, Platform.LINUX_X64);
			String profile = CodexConnectionConfiguration.addSessionProfile(destination, List.of(evidence),
				List.of(secret));

			JsonNode permissions = TomlMapper.builder().build().readTree(Files.readString(destination)).
				path("permissions");
			JsonNode runner = permissions.path("cat-runner").path("filesystem");
			requireThat(runner.path(git.toString()).asString(), "gitAccess").isEqualTo("write");
			requireThat(runner.path(git.resolve("config").toString()).asString(), "configAccess").isEqualTo("read");
			requireThat(runner.path(git.resolve("hooks").toString()).asString(), "hooksAccess").isEqualTo("read");
			requireThat(runner.has(root.resolve(".git").toString()), "sourceRepositoryGranted").isFalse();
			requireThat(profile, "sessionProfile").isEqualTo("cat-denied-reads");
			requireThat(permissions.path(profile).path("extends").asString(), "deniedReadsParent").
				isEqualTo("cat-validator");
			requireThat(permissions.path(profile).path("filesystem").path(secret.toRealPath().toString()).asString(),
				"secretAccess").isEqualTo("deny");
			requireThat(permissions.path("cat-validator").path("extends").asString(), "validatorParent").
				isEqualTo("cat-runner");
			requireThat(permissions.path("cat-validator").path("filesystem").
				path(evidence.toRealPath().toString()).asString(), "evidenceAccess").isEqualTo("read");
		}
	}

	/**
	 * Returns projects whose Git metadata must not receive additional write authority.
	 *
	 * @return the Git entry kind and the session platform
	 */
	@DataProvider
	public Object[][] restrictedProjectGit()
	{
		return new Object[][]
		{
			{"absent", Platform.LINUX_X64},
			{"file", Platform.LINUX_X64},
			{"directory", Platform.WINDOWS_X64}
		};
	}

	/**
	 * Verifies that a session that another session requests, which its requester's policy bounds with a denial of the
	 * folder that holds the requester's requested sessions, has a permission profile that denies its sibling sessions
	 * but not its own responses directory, where its commands read the responses to their own requests.
	 *
	 * @throws IOException if fixture I/O fails
	 */
	@Test
	public void profileKeepsOwnResponsesReadable() throws IOException
	{
		// Requirement: R-I11
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-codex-own-responses-")).toRealPath();
			Path requestedSessions = Files.createDirectories(root.resolve("slots/d1/codex/s-1/slots"));
			Path session = Files.createDirectories(requestedSessions.resolve("d1/codex/s-1"));
			Path sibling = Files.createDirectories(requestedSessions.resolve("d1/codex/s-2/project"));
			Path project = Files.createDirectories(session.resolve("project"));
			Files.createDirectories(session.resolve("home"));
			Path requests = Files.createDirectories(session.resolve("requests"));
			Path responses = Files.createDirectories(session.resolve("response-area/responses"));
			ParentPolicy bound = new ParentPolicy(true, List.of(requests), List.of(), List.of(requestedSessions),
				List.of(), HostAccess.listed(Set.of("model.example")), false, List.of());
			SessionRequestAccess access = new SessionRequestAccess(requests, responses, root.resolve("requested-results"),
				root.resolve("artifact/bin/request-session"), SessionRequestAccess.Shell.POSIX);
			ChildPolicy policy = CodexRunner.sessionPolicy(bound, new ChildNeeds(session, List.of(), List.of(),
				Set.of("model.example")), access);
			Path destination = root.resolve("home/config.toml");

			CodexConnectionConfiguration.copy(root.resolve("missing.toml"), destination, project,
				HarnessDependencyCaches.NONE, root.resolve("tmp"), 0, access, Platform.LINUX_X64,
				CodexParentMultiAgentState.NONE, policy);

			JsonNode filesystem = TomlMapper.builder().build().readTree(Files.readString(destination)).
				path("permissions").path("cat-runner").path("filesystem");
			List<String> denied = new ArrayList<>();
			for (Map.Entry<String, JsonNode> entry : filesystem.properties())
			{
				if (entry.getValue().asString().equals("deny"))
					denied.add(entry.getKey());
			}
			requireThat(covers(denied, responses), "deniesOwnResponses").withContext(denied, "denied").isFalse();
			requireThat(covers(denied, sibling), "deniesSibling").withContext(denied, "denied").isTrue();
		}
	}

	/**
	 * Verifies that the profile of a session that may request sessions lets its commands write the folder that holds its
	 * responses and only read the responses, which the Linux sandbox of Codex shows inside a denied folder only so.
	 *
	 * @throws IOException if fixture I/O fails
	 */
	@Test
	public void writesResponseAreaAndReadsResponses() throws IOException
	{
		// Requirement: R-I323
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-codex-response-area-")).toRealPath();
			Path session = Files.createDirectories(root.resolve("session"));
			Path project = Files.createDirectories(session.resolve("project"));
			Path requests = Files.createDirectories(session.resolve("requests"));
			Path responses = Files.createDirectories(session.resolve("response-area/responses"));
			SessionRequestAccess access = new SessionRequestAccess(requests, responses, root.resolve("requested-results"),
				root.resolve("artifact/bin/request-session"), SessionRequestAccess.Shell.POSIX);
			ParentPolicy bound = new ParentPolicy(true, List.of(root), List.of(), List.of(), List.of(),
				HostAccess.listed(Set.of("model.example")), false, List.of());
			ChildPolicy policy = CodexRunner.sessionPolicy(bound, new ChildNeeds(session, List.of(), List.of(),
				Set.of("model.example")), access);
			Path destination = root.resolve("home/config.toml");

			CodexConnectionConfiguration.copy(root.resolve("missing.toml"), destination, project,
				HarnessDependencyCaches.NONE, root.resolve("tmp"), 0, access, Platform.LINUX_X64,
				CodexParentMultiAgentState.NONE, policy);

			JsonNode filesystem = TomlMapper.builder().build().readTree(Files.readString(destination)).
				path("permissions").path("cat-runner").path("filesystem");
			requireThat(filesystem.path(responses.getParent().toString()).asString(), "area").isEqualTo("write");
			requireThat(filesystem.path(responses.toString()).asString(), "responses").isEqualTo("read");
			requireThat(filesystem.path(requests.toString()).asString(), "requests").isEqualTo("write");
			requireThat(filesystem.has(session.toString()), "sessionFolderEntry").isFalse();
		}
	}

	/**
	 * Verifies that the policy that a nested session's runner reports for a session that installs CAT keeps the
	 * installed plugin out of the session's writable paths, as the session's profile does, so that a CAT command that
	 * the session runs uses a runtime that the session cannot change, and that the rest of the session's home stays
	 * writable.
	 *
	 * @throws IOException   if fixture I/O fails
	 * @throws PolicyRefusal if the policy would let the session change the runtime
	 */
	@Test
	public void reportsInstalledPluginUnwritable() throws IOException, PolicyRefusal
	{
		// Requirement: R-I82
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-codex-plugin-policy-")).toRealPath();
			Path session = Files.createDirectories(root.resolve("session"));
			Path codexFolder = Files.createDirectories(session.resolve("home/.codex"));
			Path runtime = Files.createDirectories(codexFolder.resolve("plugins/cache/cat/cat/1.0/bin/runtime"));
			Path scratch = Files.createDirectories(session.resolve("home/scratch"));
			ParentPolicy bound = new ParentPolicy(true, List.of(root), List.of(), List.of(), List.of(),
				HostAccess.listed(Set.of("model.example")), false, List.of());

			ChildPolicy policy = CodexRunner.sessionPolicy(bound, new ChildNeeds(session, List.of(), List.of(),
				Set.of("model.example")), null, codexFolder);

			ParentPolicy owner = policy.asParentPolicy();
			requireThat(owner.mayWrite(runtime), "mayWriteRuntime").isFalse();
			requireThat(owner.mayWrite(scratch), "mayWriteScratch").isTrue();
			owner.requireTrustedTree(runtime);
		}
	}

	/**
	 * Verifies that a session whose folder lies below the user's {@code .cat/nested} folder is refused an extra write
	 * of a folder that holds it, with a reason that names both folders, and that a session without a sandbox, which
	 * nothing limits, is not refused.
	 *
	 * @throws IOException if fixture I/O fails
	 */
	@Test
	public void refusesWriteHoldingNestedFolder() throws IOException
	{
		// Requirement: R-I261
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path userHome = cleanup.add(Files.createTempDirectory("cat-codex-nested-write-")).toRealPath();
			Path nested = userHome.resolve(".cat/nested");
			Path session = Files.createDirectories(nested.resolve("codex/requester/slots/own"));
			ParentPolicy bound = new ParentPolicy(true, List.of(userHome), List.of(), List.of(), List.of(),
				HostAccess.listed(Set.of("model.example")), false, List.of());
			ChildNeeds needs = new ChildNeeds(session, List.of(userHome), List.of(), Set.of("model.example"));

			SessionRefusedException refusal = expectThrows(SessionRefusedException.class, () ->
				CodexRunner.sessionPolicy(bound, needs, null));
			ChildPolicy unsandboxed = CodexRunner.sessionPolicy(ParentPolicy.UNSANDBOXED, needs, null);

			requireThat(refusal.getMessage(), "message").contains("may write " + userHome + ",").
				contains("holds " + nested);
			requireThat(unsandboxed.writeRoots(), "writeRoots").contains(userHome);
		}
	}

	/**
	 * Indicates whether any of some paths is a path or a folder that holds it.
	 *
	 * @param denied the paths
	 * @param path   the path
	 * @return {@code true} if a path of {@code denied} is {@code path} or holds it
	 */
	private static boolean covers(List<String> denied, Path path)
	{
		for (String entry : denied)
		{
			if (path.startsWith(Path.of(entry)))
				return true;
		}
		return false;
	}

	/**
	 * Verifies that projects without their own Git directory and Windows sessions receive no Git grant.
	 *
	 * @param entryKind the kind of Git entry in the copied project
	 * @param platform  the platform that the session runs on
	 * @throws IOException if fixture I/O fails
	 */
	@Test(dataProvider = "restrictedProjectGit")
	public void omitsProjectGitGrant(String entryKind, Platform platform) throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-codex-git-"));
			Path project = Files.createDirectories(root.resolve("project"));
			Path git = project.resolve(".git");
			if (entryKind.equals("file"))
				Files.writeString(git, "gitdir: elsewhere");
			if (entryKind.equals("directory"))
				Files.createDirectory(git);
			Path destination = root.resolve("home/config.toml");

			CodexConnectionConfiguration.copy(root.resolve("missing.toml"), destination, project,
				HarnessDependencyCaches.NONE, root.resolve("tmp"), 0, platform);

			JsonNode runner = TomlMapper.builder().build().readTree(Files.readString(destination)).
				path("permissions").path("cat-runner").path("filesystem");
			requireThat(runner.has(git.toString()), "gitGranted").isFalse();
			requireThat(runner.has(git.resolve("config").toString()), "configGranted").isFalse();
			requireThat(runner.has(git.resolve("hooks").toString()), "hooksGranted").isFalse();
		}
	}

	/**
	 * Verifies that every path that the runner profile of a fresh session makes read-only exists before Codex starts.
	 * Codex keeps a writable root's {@code .codex} folder read-only, so its sandbox cannot create a placeholder for a
	 * missing read entry there.
	 *
	 * @throws IOException if fixture I/O fails
	 */
	@Test
	public void readEntriesExistInFreshSessionHome() throws IOException
	{
		// Requirement: R-I15
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-codex-read-entries-")).toRealPath();
			Path session = Files.createDirectories(root.resolve("session"));
			Files.createDirectory(session.resolve("project"));
			Path home = Files.createDirectory(session.resolve("home"));
			Path codexFolder = Files.createDirectory(home.resolve(CodexAuthentication.FOLDER));
			Path destination = codexFolder.resolve("config.toml");

			copyAsRunnerStarts(root.resolve("missing.toml"), destination, session, null);

			List<String> missing = missingReadEntries(destination);
			requireThat(missing, "missing").isEmpty();
		}
	}

	/**
	 * Verifies that every path that the runner profile makes read-only exists before Codex starts, after a resume
	 * moves the Codex files of a session that an earlier runner started, without plugins, into the home's
	 * {@code .codex} folder.
	 *
	 * @throws IOException if fixture I/O fails
	 */
	@Test
	public void readEntriesExistAfterEarlierLayoutMove() throws IOException
	{
		// Requirement: R-I15
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-codex-read-entries-")).toRealPath();
			Path session = Files.createDirectories(root.resolve("session"));
			Files.createDirectory(session.resolve("project"));
			Path home = Files.createDirectory(session.resolve("home"));
			Files.writeString(home.resolve("config.toml"), "model = \"earlier-model\"\n");
			Files.writeString(home.resolve("hooks.json"), "{\"hooks\":{}}\n");
			CodexRunner.moveEarlierLayout(home);
			Path codexFolder = home.resolve(CodexAuthentication.FOLDER);
			Path retained = codexFolder.resolve("config.toml");
			Path staged = Files.createTempFile(codexFolder, ".config-", ".toml");

			copyAsRunnerStarts(root.resolve("missing.toml"), staged, session, retained);

			List<String> missing = missingReadEntries(staged);
			requireThat(missing, "missing").isEmpty();
		}
	}

	/**
	 * Writes a session's configuration as the runner does when it starts the session, with the session's Codex
	 * folder in its home's {@code .codex} folder.
	 *
	 * @param source      the source home's configuration
	 * @param destination the session's configuration, inside the session's Codex folder
	 * @param session     the session folder, which holds the {@code home} and {@code project} folders
	 * @param retained    the configuration that a resumed session keeps its registrations from, or {@code null}
	 * @throws IOException if the configuration cannot be written
	 */
	private static void copyAsRunnerStarts(Path source, Path destination, Path session, Path retained)
		throws IOException
	{
		Path home = session.resolve("home");
		ChildPolicy policy = ChildPolicy.intersect(ParentPolicy.UNSANDBOXED, new ChildNeeds(session, List.of(),
			List.of(), Set.of()));
		CodexConnectionConfiguration.copy(source, destination, home, "", session.resolve("project"),
			HarnessDependencyCaches.NONE, Files.createDirectories(home.resolve("tmp")), 0, null, Platform.LINUX_X64,
			CodexParentMultiAgentState.NONE, policy, ExtraPermissions.NONE, retained);
	}

	/**
	 * Returns the read-only paths of a configuration's runner profile that do not exist.
	 *
	 * @param configuration the session's configuration
	 * @return the paths
	 * @throws IOException if the configuration cannot be read
	 */
	private static List<String> missingReadEntries(Path configuration) throws IOException
	{
		JsonNode filesystem = TomlMapper.builder().build().readTree(Files.readString(configuration)).
			path("permissions").path("cat-runner").path("filesystem");
		requireThat(filesystem.isEmpty(), "noRunnerProfile").isFalse();
		List<String> missing = new ArrayList<>();
		for (Map.Entry<String, JsonNode> entry : filesystem.properties())
		{
			if (entry.getValue().asString().equals("read") && !Files.exists(Path.of(entry.getKey())))
				missing.add(entry.getKey());
		}
		return missing;
	}

	/**
	 * Returns parent configurations and the instruction values that an isolated session must receive. Null expected
	 * values mean the corresponding setting is absent.
	 *
	 * @return the parent configurations, fallback filename lists and byte limits
	 */
	@DataProvider
	public Object[][] projectInstructionSettings()
	{
		return new Object[][]
		{
			{"", null, null},
			{"project_doc_fallback_filenames = []\nproject_doc_max_bytes = 0\n", List.of(), 0L},
			{"""
				project_doc_fallback_filenames = [
				  'GUIDE.md',
				  'team "notes".md', # retain these filenames
				]
				project_doc_max_bytes = 32_768
				""", List.of("GUIDE.md", "team \"notes\".md"), 32_768L},
			{"""
				"project_doc_fallback_filenames" = ['RULES.md']
				"project_doc_max_bytes" = 4096
				[other]
				project_doc_max_bytes = 999
				""", List.of("RULES.md"), 4096L},
			{"""
				[other]
				project_doc_fallback_filenames = ['wrong.md']
				project_doc_max_bytes = 100
				""", null, null}
		};
	}

	/**
	 * Verifies that isolated sessions inherit the parent's top-level instruction filename fallbacks and byte limits,
	 * retaining explicit empty and zero values while leaving unspecified settings absent.
	 *
	 * @param configuration the parent's configuration
	 * @param filenames the expected fallback filenames, or null when unspecified
	 * @param maximumBytes the expected byte limit, or null when unspecified
	 * @throws IOException if fixture I/O fails
	 */
	@Test(dataProvider = "projectInstructionSettings")
	public void inheritsProjectInstructionSettings(String configuration, List<String> filenames, Long maximumBytes)
		throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-codex-instructions-"));
			Path source = Files.writeString(root.resolve("host.toml"), configuration);
			Path destination = root.resolve("isolated/config.toml");

			CodexConnectionConfiguration.copy(source, destination, root.resolve("project"));

			JsonNode result = TomlMapper.builder().build().readTree(Files.readString(destination));
			requireThat(result.has("project_doc_fallback_filenames"), "fallbacksPresent").isEqualTo(filenames != null);
			if (filenames != null)
			{
				List<String> actual = result.get("project_doc_fallback_filenames").values().stream().
					map(JsonNode::asString).toList();
				requireThat(actual, "fallbackFilenames").isEqualTo(filenames);
			}
			requireThat(result.has("project_doc_max_bytes"), "limitPresent").isEqualTo(maximumBytes != null);
			if (maximumBytes != null)
				requireThat(result.get("project_doc_max_bytes").asLong(), "maximumBytes").isEqualTo(maximumBytes);
		}
	}

	/**
	 * Verifies that a malformed parent configuration produces a source-specific diagnostic before an isolated
	 * configuration is written.
	 *
	 * @throws IOException if fixture I/O fails
	 */
	@Test
	public void refusesMalformedInstructionConfiguration() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-codex-instructions-"));
			Path source = Files.writeString(root.resolve("host.toml"), "project_doc_fallback_filenames = [\n");
			Path destination = root.resolve("isolated/config.toml");

			IOException failure = expectThrows(IOException.class, () ->
				CodexConnectionConfiguration.copy(source, destination, root.resolve("project")));

			requireThat(failure.getMessage(), "diagnostic").contains(source.toString());
			requireThat(failure.getCause(), "cause").isNotNull();
			requireThat(Files.exists(destination), "configurationWritten").isFalse();
		}
	}

	/**
	 * Verifies that loader identity includes explicitly configured instruction values, ignores unrelated host settings
	 * and TOML layout, and observes a later change to the configured values.
	 *
	 * @throws IOException if fixture I/O fails
	 */
	@Test
	public void identifiesConfiguredInstructionValues() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-codex-instruction-identity-"));
			Path source = root.resolve("host.toml");
			requireThat(CodexConnectionConfiguration.instructionSettings(source).isEmpty(), "missingSettings").isTrue();
			Files.writeString(source, """
				project_doc_max_bytes = 16_384
				project_doc_fallback_filenames = ['GUIDE.md']
				model = 'first'
				""");
			Optional<String> original = CodexConnectionConfiguration.instructionSettings(source);
			requireThat(original.isPresent(), "configuredSettings").isTrue();

			Files.writeString(source, """
				model = 'second'
				"project_doc_fallback_filenames" = [
				  "GUIDE.md",
				]
				"project_doc_max_bytes" = 16384
				""");
			requireThat(CodexConnectionConfiguration.instructionSettings(source), "equivalentSettings").
				isEqualTo(original);

			Files.writeString(source, "project_doc_max_bytes = 16385\nproject_doc_fallback_filenames = ['GUIDE.md']\n");
			requireThat(CodexConnectionConfiguration.instructionSettings(source), "changedSettings").
				isNotEqualTo(original);

			Files.writeString(source, "model = 'third'\n");
			requireThat(CodexConnectionConfiguration.instructionSettings(source).isEmpty(), "unrelatedSettings").isTrue();
		}
	}

	/**
	 * Verifies an isolated Codex configuration retains the runner's model settings but neither its login method nor
	 * its base URL, which come from the source home, and excludes host customizations.
	 *
	 * @throws IOException if fixture I/O fails
	 */
	@Test
	public void copiesOnlyConnectionSettings() throws IOException
	{
		// Requirement: R-I15
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-codex-configuration-"));
			Path source = root.resolve("host.toml");
			Path destination = root.resolve("isolated/config.toml");
			Files.writeString(source, """
				default_permissions = "cat.client"
				openai_base_url = "http://localhost:2455/backend-api/codex"
				forced_login_method = "api"
				model = "gpt-6-sol"
				model_reasoning_effort = "medium"
				approval_policy = "never"

				[plugins."cat@cat"]
				enabled = true
				[marketplaces.cat]
					source = "/host/plugin"
				[mcp_servers.example]
					url = "https://example.com/mcp"
				""");

			CodexConnectionConfiguration.copy(source, destination, root.resolve("project"));

			String result = Files.readString(destination);
			requireThat(result, "connectionSettings").contains("default_permissions = \"cat-runner\"").
				doesNotContain("openai_base_url").doesNotContain("forced_login_method").contains("model =").
				contains("model_reasoning_effort").doesNotContain("default_permissions = \"cat.client\"").
				doesNotContain("approval_policy").doesNotContain("[plugins.").doesNotContain("marketplaces").
				doesNotContain("mcp_servers");
		}
	}

	/**
	 * Verifies every fresh runner home disables Codex's startup update check even without a host configuration file.
	 *
	 * @throws IOException if fixture I/O fails
	 */
	@Test
	public void createsUpdateCheckPolicy() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-codex-update-check-"));
			Path destination = root.resolve("isolated/config.toml");

			CodexConnectionConfiguration.copy(root.resolve("missing.toml"), destination, root.resolve("project"));

			requireThat(Files.readString(destination), "configuration").contains(
				"check_for_update_on_startup = false");
		}
	}

	/**
	 * Verifies that a session takes its working directory, the copied project, as its project root, so that Codex
	 * looks for no root marker in the directories above the project when it creates a thread, even when the host
	 * configuration names markers of its own.
	 *
	 * @throws IOException if fixture I/O fails
	 */
	@Test
	public void projectIsItsOwnRoot() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-codex-project-root-"));
			Path source = Files.writeString(root.resolve("host.toml"), """
				project_root_markers = [".git", ".hg"]
				model = "gpt-6-sol"
				""");
			Path destination = root.resolve("isolated/config.toml");

			CodexConnectionConfiguration.copy(source, destination, root.resolve("project"),
				HarnessDependencyCaches.NONE, root.resolve("tmp"), 0, Platform.LINUX_X64);

			JsonNode markers = TomlMapper.builder().build().readTree(Files.readString(destination)).
				path("project_root_markers");
			requireThat(markers.isArray(), "markersListed").isTrue();
			requireThat(markers.size(), "markers").isEqualTo(0);
		}
	}

	/**
	 * Verifies that a Windows session gets the Windows sandbox selection that its bound carries from its parent, the
	 * {@code [windows] sandbox}, {@code [windows] allow_mxc} and {@code features.prefer_mxc} that win for the parent's
	 * launch, and none that the parent lacks, whatever the runner's own configuration selects.
	 *
	 * @throws IOException if fixture I/O fails
	 */
	@Test
	public void windowsCarriesParentSelection() throws IOException
	{
		// Requirement: R-I39, R-I42
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-codex-windows-sandbox-"));
			Path source = Files.writeString(root.resolve("runner.toml"), """
				model = "parent-model"
				[windows]
				sandbox = "elevated"
				sandbox_private_desktop = false
				""");
			ChildPolicy needs = ChildPolicy.intersect(ParentPolicy.UNSANDBOXED, new ChildNeeds(root, List.of(),
				List.of(), Set.of()));
			List<Map<String, String>> selections = List.of(
				Map.of("windows.sandbox", "mxc"),
				Map.of("windows.sandbox", "unelevated", "windows.allow_mxc", "true", "features.prefer_mxc", "false"),
				Map.of("features.prefer_mxc", "true"));
			for (int index = 0; index < selections.size(); ++index)
			{
				Map<String, String> selection = selections.get(index);
				Path destination = root.resolve(index + "/config.toml");

				CodexConnectionConfiguration.copy(source, destination, root.resolve("project"),
					HarnessDependencyCaches.NONE, root.resolve("tmp"), 0, null, Platform.WINDOWS_X64,
					CodexParentMultiAgentState.NONE, needs.withSandboxSelection(selection));

				JsonNode configuration = TomlMapper.builder().build().readTree(Files.readString(destination));
				JsonNode windows = configuration.path("windows");
				requireThat(windows.path("sandbox").isMissingNode(), "noSandbox").withContext(selection, "selection").
					isEqualTo(!selection.containsKey("windows.sandbox"));
				if (selection.containsKey("windows.sandbox"))
				{
					requireThat(windows.path("sandbox").asString(), "sandbox").
						isEqualTo(selection.get("windows.sandbox"));
				}
				requireThat(windows.has("sandbox_private_desktop"), "privateDesktop").isFalse();
				requireThat(windows.path("allow_mxc").isBoolean(), "allowMxc").withContext(selection, "selection").
					isEqualTo(selection.containsKey("windows.allow_mxc"));
				requireThat(configuration.path("features").path("prefer_mxc").isBoolean(), "preferMxc").
					withContext(selection, "selection").isEqualTo(selection.containsKey("features.prefer_mxc"));
				if (selection.containsKey("features.prefer_mxc"))
				{
					requireThat(configuration.path("features").path("prefer_mxc").asBoolean(), "preferMxcValue").
						isEqualTo(Boolean.parseBoolean(selection.get("features.prefer_mxc")));
				}
			}
		}
	}

	/**
	 * Verifies that a Windows session whose parent selects no Windows sandbox implementation sets none either, even
	 * when the runner's own configuration selects one, so that Codex takes the machine-wide configuration's value for
	 * it, as it does for the parent.
	 *
	 * @throws IOException if fixture I/O fails
	 */
	@Test
	public void windowsWithoutParentSelectionSetsNone() throws IOException
	{
		// Requirement: R-I39, R-I42, R-I47
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-codex-windows-sandbox-"));
			Path source = Files.writeString(root.resolve("runner.toml"), """
				[windows]
				sandbox = "elevated"
				""");
			Path destination = root.resolve("isolated/config.toml");

			CodexConnectionConfiguration.copy(source, destination, root.resolve("project"),
				HarnessDependencyCaches.NONE, root.resolve("tmp"), 0, Platform.WINDOWS_X64);

			String configuration = Files.readString(destination);
			requireThat(TomlMapper.builder().build().readTree(configuration).has("windows"), "windows").isFalse();
			requireThat(configuration, "configuration").doesNotContain("prefer_mxc");
		}
	}

	/**
	 * Verifies that a session whose parent has no sandbox runs with Codex's sandbox off, on every platform: its
	 * configuration selects {@code danger-full-access} and names no permission profile, no network proxy and no
	 * Windows sandbox implementation.
	 *
	 * @throws IOException if fixture I/O fails
	 */
	@Test
	public void unsandboxedParentChildRunsUnsandboxed() throws IOException
	{
		// Requirement: R-I43
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-codex-unsandboxed-child-"));
			Path source = Files.writeString(root.resolve("runner.toml"), """
				[windows]
				sandbox = "elevated"
				""");
			ChildPolicy policy = ChildPolicy.intersect(ParentPolicy.UNSANDBOXED, new ChildNeeds(root, List.of(),
				List.of(), Set.of("api.openai.com"))).withSandboxSelection(Map.of("windows.sandbox", "mxc")).unsandboxed();
			for (Platform platform : Platform.values())
			{
				Path destination = root.resolve(platform.name() + "/config.toml");

				CodexConnectionConfiguration.copy(source, destination, root.resolve("project"),
					HarnessDependencyCaches.NONE, root.resolve("tmp"), 0, null, platform, CodexParentMultiAgentState.NONE,
					policy);

				JsonNode configuration = TomlMapper.builder().build().readTree(Files.readString(destination));
				requireThat(configuration.path("sandbox_mode").asString(""), "sandboxMode").
					withContext(platform, "platform").isEqualTo("danger-full-access");
				requireThat(configuration.has("default_permissions"), "defaultPermissions").
					withContext(platform, "platform").isFalse();
				requireThat(configuration.path("permissions").has("cat-runner"), "runnerProfile").
					withContext(platform, "platform").isFalse();
				requireThat(configuration.path("features").has("network_proxy"), "networkProxy").
					withContext(platform, "platform").isFalse();
				requireThat(configuration.has("windows"), "windows").withContext(platform, "platform").isFalse();
			}
		}
	}

	/**
	 * Verifies that a session on another platform, whose Codex has no Windows sandbox, gets no {@code [windows]} table
	 * even when its parent's configuration has one, so that carrying the Windows implementation leaves that platform's
	 * sessions unchanged.
	 *
	 * @throws IOException if fixture I/O fails
	 */
	@Test
	public void otherPlatformsOmitWindowsSandbox() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-codex-windows-sandbox-"));
			Path source = Files.writeString(root.resolve("parent.toml"), """
				[windows]
				sandbox = "elevated"
				""");
			Path destination = root.resolve("isolated/config.toml");

			CodexConnectionConfiguration.copy(source, destination, root.resolve("project"),
				HarnessDependencyCaches.NONE, root.resolve("tmp"), 0, Platform.LINUX_X64);

			String configuration = Files.readString(destination);
			requireThat(TomlMapper.builder().build().readTree(configuration).has("windows"), "windows").isFalse();
			requireThat(configuration, "configuration").doesNotContain("prefer_mxc");
		}
	}

	/**
	 * Verifies that a session whose policy names hosts may reach exactly those hosts through Codex's network proxy,
	 * and that the host's own workspace-write network setting does not widen it.
	 *
	 * @throws IOException if fixture I/O fails
	 */
	@Test
	public void limitsNetworkToPolicyHosts() throws IOException
	{
		// Requirement: R-I11
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-codex-network-hosts-"));
			Path source = Files.writeString(root.resolve("host.toml"), """
				[sandbox_workspace_write]
				network_access = true
				""");
			Path destination = root.resolve("isolated/config.toml");
			ChildPolicy policy = ChildPolicy.intersect(ParentPolicy.UNSANDBOXED, new ChildNeeds(root, List.of(),
				List.of(), Set.of("chatgpt.com")));

			copy(source, destination, root.resolve("project"), policy);

			JsonNode configuration = TomlMapper.builder().build().readTree(Files.readString(destination));
			requireThat(configuration.path("features").path("network_proxy").asBoolean(), "networkProxy").isTrue();
			JsonNode network = configuration.path("permissions").path("cat-runner").path("network");
			requireThat(network.path("enabled").asBoolean(), "enabled").isTrue();
			requireThat(network.path("domains").propertyNames(), "domains").containsExactly(Set.of("chatgpt.com"));
			requireThat(network.path("domains").path("chatgpt.com").asString(), "access").isEqualTo("allow");
			requireThat(network.has("allow_local_binding"), "allowLocalBinding").isFalse();
			requireThat(configuration.path("sandbox_workspace_write").has("network_access"), "networkAccess").isFalse();
		}
	}

	/**
	 * Returns whether a parent allows local binding and whether its child's loopback model host may bind.
	 *
	 * @return the parent's local binding and the child's
	 */
	@DataProvider
	public Object[][] localBinding()
	{
		return new Object[][]
		{
			{true, true},
			{false, false}
		};
	}

	/**
	 * Verifies that a session whose model host is a loopback address may bind local addresses, which Codex's network
	 * proxy needs to let it reach that host, only when its parent may.
	 *
	 * @param parentBinds {@code true} if the parent may bind local addresses
	 * @param childBinds  {@code true} if the session must be allowed to bind local addresses
	 * @throws IOException if fixture I/O fails
	 */
	@Test(dataProvider = "localBinding")
	public void bindsLocallyOnlyWhenParentMay(boolean parentBinds, boolean childBinds) throws IOException
	{
		// Requirement: R-I11
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-codex-local-binding-"));
			Path destination = root.resolve("isolated/config.toml");
			ParentPolicy parent = new ParentPolicy(true, List.of(root), List.of(), List.of(), List.of(),
				HostAccess.ALL, parentBinds, List.of());
			ChildPolicy policy = ChildPolicy.intersect(parent, new ChildNeeds(root, List.of(), List.of(),
				Set.of("localhost")));

			copy(root.resolve("missing.toml"), destination, root.resolve("project"), policy);

			JsonNode network = TomlMapper.builder().build().readTree(Files.readString(destination)).
				path("permissions").path("cat-runner").path("network");
			requireThat(network.path("domains").path("localhost").asString(), "access").isEqualTo("allow");
			requireThat(network.path("allow_local_binding").asBoolean(false), "allowLocalBinding").
				isEqualTo(childBinds);
		}
	}

	/**
	 * Verifies that the runner refuses a macOS session that must bind local addresses to reach its loopback model host,
	 * since on macOS that permission lets the session's commands reach every loopback port, not only that host.
	 *
	 * @throws IOException if fixture I/O fails
	 */
	@Test
	public void refusesLocalBindingOnMacos() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-codex-macos-binding-"));
			Path destination = root.resolve("isolated/config.toml");
			ParentPolicy parent = new ParentPolicy(true, List.of(root), List.of(), List.of(), List.of(),
				HostAccess.ALL, true, List.of());
			ChildPolicy policy = ChildPolicy.intersect(parent, new ChildNeeds(root, List.of(), List.of(),
				Set.of("localhost")));

			SessionRefusedException refusal = expectThrows(SessionRefusedException.class,
				() -> CodexConnectionConfiguration.copy(root.resolve("missing.toml"), destination,
					root.resolve("project"), HarnessDependencyCaches.NONE, root.resolve("tmp"), 0, null,
					Platform.MACOS_ARM64, CodexParentMultiAgentState.NONE, policy));

			requireThat(refusal.getMessage(), "message").contains("localhost").contains("macOS");
			requireThat(Files.exists(destination), "configured").isFalse();
		}
	}

	/**
	 * Verifies that a session whose policy names no host has network off and does not enable Codex's network proxy,
	 * even when the host's workspace-write sandbox has network on.
	 *
	 * @throws IOException if fixture I/O fails
	 */
	@Test
	public void disablesNetworkWithoutHosts() throws IOException
	{
		// Requirement: R-I11
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-codex-network-off-"));
			Path source = Files.writeString(root.resolve("host.toml"), """
				[sandbox_workspace_write]
				network_access = true
				""");
			Path destination = root.resolve("isolated/config.toml");
			ParentPolicy parent = new ParentPolicy(true, List.of(root), List.of(), List.of(), List.of(),
				HostAccess.NONE, false, List.of());
			ChildPolicy policy = ChildPolicy.intersect(parent, new ChildNeeds(root, List.of(), List.of(), Set.of()));

			copy(source, destination, root.resolve("project"), policy);

			String text = Files.readString(destination);
			JsonNode configuration = TomlMapper.builder().build().readTree(text);
			requireThat(configuration.path("features").has("network_proxy"), "networkProxy").isFalse();
			JsonNode network = configuration.path("permissions").path("cat-runner").path("network");
			requireThat(network.path("enabled").isBoolean(), "enabledSet").isTrue();
			requireThat(network.path("enabled").asBoolean(), "enabled").isFalse();
			requireThat(network.has("domains"), "domains").isFalse();
			requireThat(text, "configuration").doesNotContain("network_access");
		}
	}

	/**
	 * Verifies that the session's configuration holds the session's provider, which is the source's selected
	 * provider's table with CAT's token command, and none of the source's hooks, MCP servers, profiles, other providers
	 * or login settings, nor the runner's own login settings, nor the source provider's own command.
	 *
	 * @throws IOException if fixture I/O fails
	 */
	@Test
	public void copiesSessionProvider() throws IOException
	{
		// Requirement: R-I15, R-I19
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-codex-source-provider-")).toRealPath();
			Path source = CodexSourceHomes.create(root, "source");
			CodexSourceHomes.configuration(source.resolve(".codex"), """
				model_provider = "gateway"
				openai_base_url = "https://openai-proxy.example/v1"
				forced_login_method = "api"
				[model_providers.gateway]
				name = "Gateway"
				base_url = "https://gateway.example/v1"
				wire_api = "responses"
				env_key = "GATEWAY_KEY"
				[model_providers.other]
				base_url = "https://other.example/v1"
				[hooks.state]
				"source-hook" = "trusted"
				[mcp_servers.source-server]
				command = "source-server"
				[profiles.source-profile]
				model = "source-model"
				""");
			Path host = Files.writeString(root.resolve("host.toml"), """
				openai_base_url = "https://runner.example/v1"
				forced_login_method = "chatgpt"
				""");
			Map<String, String> environment = Map.of("GATEWAY_KEY", CodexSourceHomes.SECRET);
			CodexAuthentication authentication = CodexAuthentication.read(new AuthenticationOptions(Optional.of(source),
				false), environment, Platform.current());
			Path home = Files.createDirectories(root.resolve("session/home"));
			Path destination = home.resolve(".codex/config.toml");
			Files.createDirectories(destination.getParent());
			ChildPolicy policy = ChildPolicy.intersect(ParentPolicy.UNSANDBOXED, new ChildNeeds(root.resolve("session"),
				List.of(), List.of(), Set.of()));

			try (CodexSessionLogin login = authentication.open(environment))
			{
				CodexConnectionConfiguration.copy(host, destination, home, login.settings(home.resolve(".codex")),
					root.resolve("session/project"), HarnessDependencyCaches.NONE, home.resolve("tmp"), 0, null,
					Platform.LINUX_X64, CodexParentMultiAgentState.NONE, policy, ExtraPermissions.NONE, null);
			}

			String text = Files.readString(destination);
			JsonNode configuration = TomlMapper.builder().build().readTree(text);
			requireThat(configuration.path("model_provider").asString(""), "modelProvider").isEqualTo("gateway");
			for (String setting : List.of("openai_base_url", "forced_login_method", "mcp_servers", "profiles"))
				requireThat(configuration.has(setting), setting).isFalse();
			List<String> providers = new ArrayList<>(configuration.path("model_providers").propertyNames());
			requireThat(providers, "providers").isEqualTo(List.of("gateway"));
			JsonNode gateway = configuration.path("model_providers").path("gateway");
			requireThat(gateway.path("name").asString(""), "name").isEqualTo("Gateway");
			requireThat(gateway.path("base_url").asString(""), "baseUrl").isEqualTo("https://gateway.example/v1");
			requireThat(gateway.path("wire_api").asString(""), "wireApi").isEqualTo("responses");
			requireThat(gateway.has("env_key"), "envKey").isFalse();
			requireThat(text, "configuration").doesNotContain("source-hook").doesNotContain("runner.example").
				doesNotContain("openai-proxy.example").doesNotContain("other.example").
				doesNotContain(CodexSourceHomes.SECRET);
		}
	}

	/**
	 * Returns system or managed Codex configuration layers that set a setting which would replace the source home's
	 * credential or model host, and the setting that each sets.
	 *
	 * @return whether the layer is the managed one, its content and the setting that the refusal names
	 */
	@DataProvider
	public Object[][] credentialLayers()
	{
		List<Object[]> layers = new ArrayList<>();
		for (boolean managed : List.of(false, true))
		{
			layers.add(new Object[]{managed, "openai_base_url = \"https://layer.example/v1\"\n", "openai_base_url"});
			layers.add(new Object[]{managed, "forced_login_method = \"api\"\n", "forced_login_method"});
			layers.add(new Object[]{managed, "model_provider = \"layer\"\n", "model_provider"});
			layers.add(new Object[]{managed, "[model_providers.layer]\nbase_url = \"https://layer.example/v1\"\n",
				"model_providers"});
		}
		return layers.toArray(Object[][]::new);
	}

	/**
	 * Verifies that the runner refuses to start a session whose system or managed Codex configuration layer sets a
	 * model provider, its base URL or the login method, which would replace the source home's credential or model
	 * host, and names the layer and the setting.
	 *
	 * @param managed {@code true} if the layer is the managed one
	 * @param layer   the layer's content
	 * @param setting the setting that the refusal names
	 * @throws IOException if fixture I/O fails
	 */
	@Test(dataProvider = "credentialLayers")
	public void refusesCredentialLayer(boolean managed, String layer, String setting) throws IOException
	{
		// Requirement: R-I15
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-codex-credential-layer-"));
			Path system = root.resolve("config.toml");
			Path managedLayer = root.resolve("managed_config.toml");
			Path file = system;
			if (managed)
				file = managedLayer;
			Files.writeString(file, layer);
			ChildPolicy policy = ChildPolicy.intersect(ParentPolicy.UNSANDBOXED, new ChildNeeds(root.resolve("session"),
				List.of(), List.of(), Set.of()));

			SessionRefusedException refusal = expectThrows(SessionRefusedException.class,
				() -> CodexConnectionConfiguration.requireNarrowingLayers(CodexSystemFolder.at(root), policy));

			requireThat(refusal.getMessage(), "message").contains(file.toString()).contains(setting);
		}
	}

	/**
	 * Verifies a nested Codex shell uses the verified dependency caches instead of default caches that its sandbox may
	 * expose read-only, and may write to them.
	 *
	 * @throws IOException if fixture I/O fails
	 */
	@Test
	public void configuresNestedDependencyCaches() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-codex-npm-cache-"));
			Path npmCache = Files.createDirectories(root.resolve("npm-cache"));
			Path mavenCache = Files.createDirectories(root.resolve("maven-cache"));
			String mavenOptions = "-Dmaven.repo.local=" + mavenCache.resolve("repository");
			HarnessDependencyCaches caches = new HarnessDependencyCaches(List.of(npmCache, mavenCache),
				Map.of("NPM_CONFIG_CACHE", npmCache.toString(), "MAVEN_OPTS", mavenOptions));
			Path destination = root.resolve("isolated/config.toml");
			Path temporaryDirectory = root.resolve("isolated/tmp");

			CodexConnectionConfiguration.copy(root.resolve("missing.toml"), destination, root.resolve("project"),
				caches, temporaryDirectory);

			String configuration = Files.readString(destination);
			requireThat(configuration, "configuration").contains("[sandbox_workspace_write]").
				contains("writable_roots = [\"" + toml(npmCache) + "\", \"" + toml(mavenCache) + "\"]").
				contains("[shell_environment_policy.set]").
				contains("NPM_CONFIG_CACHE = \"" + toml(npmCache) + "\"").
				contains("MAVEN_OPTS = \"" + mavenOptions.replace("\\", "\\\\") + "\"").
				contains("TMPDIR = \"" + toml(temporaryDirectory) + "\"").
				contains("\"" + toml(npmCache) + "\" = \"write\"").
				contains("\"" + toml(mavenCache) + "\" = \"write\"");
		}
	}

	/**
	 * Verifies a session under a tool-output token limit gets Codex's top-level {@code tool_output_token_limit}
	 * setting, ahead of every table, and that a session without one keeps Codex's default.
	 *
	 * @throws IOException if fixture I/O fails
	 */
	@Test
	public void limitsToolOutput() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-codex-tool-output-"));
			Path source = root.resolve("host.toml");
			Files.writeString(source, """
				model = "gpt-6-luna"
				tool_output_token_limit = 20000

				[sandbox_workspace_write]
				network_access = true
				""");
			Path limited = root.resolve("limited/config.toml");
			Path unlimited = root.resolve("unlimited/config.toml");

			CodexConnectionConfiguration.copy(source, limited, root.resolve("project"), HarnessDependencyCaches.NONE,
				root.resolve("limited/tmp"), 5000, Platform.current());
			CodexConnectionConfiguration.copy(source, unlimited, root.resolve("project"), HarnessDependencyCaches.NONE,
				root.resolve("unlimited/tmp"), 0, Platform.current());

			List<String> lines = Files.readAllLines(limited);
			int setting = lines.indexOf("tool_output_token_limit = 5000");
			requireThat(setting, "setting").isNotNegative();
			for (String line : lines.subList(0, setting))
				requireThat(line, "line").doesNotStartWith("[");
			requireThat(lines.stream().filter(line -> line.startsWith("tool_output_token_limit")).count(),
				"settings").isEqualTo(1L);
			requireThat(Files.readString(unlimited), "unlimited").doesNotContain("tool_output_token_limit");
		}
	}

	/**
	 * Verifies that a session whose source configuration sets {@code model_auto_compact_token_limit} gets the same
	 * top-level setting, ahead of every table, so that Codex compacts the session's conversation at the user's
	 * threshold and not at the model's default.
	 *
	 * @throws IOException if fixture I/O fails
	 */
	@Test
	public void copiesAutoCompactLimit() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-codex-auto-compact-"));
			Path source = root.resolve("host.toml");
			Files.writeString(source, """
				model = "gpt-6-luna"
				model_auto_compact_token_limit = 100000

				[sandbox_workspace_write]
				network_access = true
				""");
			Path destination = root.resolve("session/config.toml");

			CodexConnectionConfiguration.copy(source, destination, root.resolve("project"), HarnessDependencyCaches.NONE,
				root.resolve("session/tmp"), 0, Platform.current());

			List<String> lines = Files.readAllLines(destination);
			int setting = lines.indexOf("model_auto_compact_token_limit = 100000");
			requireThat(setting, "setting").isNotNegative();
			for (String line : lines.subList(0, setting))
				requireThat(line, "line").doesNotStartWith("[");
			requireThat(lines.stream().filter(line -> line.startsWith("model_auto_compact_token_limit")).count(),
				"settings").isEqualTo(1L);
		}
	}

	/**
	 * Verifies that a session whose source configuration sets no top-level {@code model_auto_compact_token_limit} gets
	 * none, so that Codex keeps the model's default.
	 *
	 * @param configuration the source configuration
	 * @throws IOException if fixture I/O fails
	 */
	@Test(dataProvider = "sourcesWithoutAutoCompactLimit")
	public void omitsAbsentAutoCompactLimit(String configuration) throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-codex-auto-compact-"));
			Path source = Files.writeString(root.resolve("host.toml"), configuration);
			Path destination = root.resolve("session/config.toml");

			CodexConnectionConfiguration.copy(source, destination, root.resolve("project"), HarnessDependencyCaches.NONE,
				root.resolve("session/tmp"), 0, Platform.current());

			requireThat(Files.readString(destination), "sessionConfiguration").
				doesNotContain("model_auto_compact_token_limit");
		}
	}

	/**
	 * Returns the source configurations that set no top-level {@code model_auto_compact_token_limit}.
	 *
	 * @return the source configurations
	 */
	@DataProvider
	public Object[][] sourcesWithoutAutoCompactLimit()
	{
		// The setting is not in the file, so the session has nothing to take
		String unset = "model = \"gpt-6-luna\"\n";
		// A key of that name inside a table is not Codex's top-level setting, so the session does not take it
		String insideTable = "model = \"gpt-6-luna\"\n[profiles.small]\nmodel_auto_compact_token_limit = 5000\n";
		return new Object[][]
		{
			{unset},
			{insideTable}
		};
	}

	/**
	 * Verifies that a source configuration whose {@code model_auto_compact_token_limit} is not a positive integer is
	 * refused with a message that names the key and the file, and that no session configuration is written.
	 *
	 * @param value the TOML text of the setting's value
	 * @throws IOException if fixture I/O fails
	 */
	@Test(dataProvider = "invalidAutoCompactLimits")
	public void refusesInvalidAutoCompactLimit(String value) throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-codex-auto-compact-"));
			Path source = Files.writeString(root.resolve("host.toml"),
				"model_auto_compact_token_limit = " + value + "\n");
			Path destination = root.resolve("session/config.toml");

			SessionRefusedException refused = expectThrows(SessionRefusedException.class, () ->
				CodexConnectionConfiguration.copy(source, destination, root.resolve("project"),
					HarnessDependencyCaches.NONE, root.resolve("session/tmp"), 0, Platform.current()));

			requireThat(refused.getMessage(), "refusal").contains("model_auto_compact_token_limit").
				contains(source.toString());
			requireThat(Files.exists(destination), "configurationWritten").isFalse();
		}
	}

	/**
	 * Returns the values that {@code model_auto_compact_token_limit} cannot take.
	 *
	 * @return the TOML text of each value
	 */
	@DataProvider
	public Object[][] invalidAutoCompactLimits()
	{
		// Codex takes a count of tokens, which is an integer, so text and fractions name no count
		List<String> notIntegers = List.of("\"abc\"", "1.5", "true");
		// A threshold of no tokens or of fewer than none cannot be a size that a conversation grows to
		List<String> notPositive = List.of("0", "-5");
		List<Object[]> values = new ArrayList<>();
		for (String value : notIntegers)
			values.add(new Object[]{value});
		for (String value : notPositive)
			values.add(new Object[]{value});
		return values.toArray(Object[][]::new);
	}

	/**
	 * Verifies that an isolated Codex process receives none of the host's permission profiles, which grant the
	 * host's own directories, so that it can neither write nor learn the paths of the host's Codex home, CAT user
	 * directory or other workspaces.
	 *
	 * @throws IOException if fixture I/O fails
	 */
	@Test
	public void omitsHostPermissionProfiles() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-codex-permissions-"));
			Path source = root.resolve("host.toml");
			Path destination = root.resolve("isolated/config.toml");
			Files.writeString(source, """
				[permissions.cat]
				extends = ":workspace"
				[permissions.cat.workspace_roots]
				"/host/worktrees" = true
				[permissions.cat.filesystem]
				"/host/.codex" = "write"
				[permissions.cat.filesystem.":workspace_roots"]
				"." = "write"
				[permissions.other]
				"/secret" = "write"
				""");

			CodexConnectionConfiguration.copy(source, destination, root.resolve("project"));

			requireThat(Files.readString(destination), "configuration").doesNotContain("[permissions.cat]").
				doesNotContain("[permissions.cat.").doesNotContain("/host/").doesNotContain("[permissions.other]").
				contains("[permissions.cat-runner]" + System.lineSeparator() + "extends = \":workspace\"");
		}
	}

	/**
	 * Verifies that a session may write a dependency cache inside its parent's writes, may not write what its parent
	 * may not write, and may not read what its parent may not read.
	 *
	 * @throws IOException if fixture I/O fails
	 */
	@Test
	public void filesystemFollowsPolicy() throws IOException
	{
		// Requirement: R-I11
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-codex-filesystem-policy-")).toRealPath();
			Path parentWrites = Files.createDirectories(root.resolve("parent-writes"));
			Path keptCache = Files.createDirectories(parentWrites.resolve("npm-cache"));
			Path sessionFolder = Files.createDirectories(root.resolve("session"));
			Path protectedFolder = Files.createDirectories(sessionFolder.resolve("home/protected"));
			Path secret = Files.createDirectories(root.resolve("secret"));
			HarnessDependencyCaches caches = new HarnessDependencyCaches(List.of(keptCache), Map.of());
			ParentPolicy parent = new ParentPolicy(true, List.of(parentWrites, sessionFolder), List.of(protectedFolder),
				List.of(secret), List.of(), HostAccess.NONE, false, List.of());
			ChildPolicy policy = ChildPolicy.intersect(parent, new ChildNeeds(sessionFolder, caches.directories(),
				List.of(), Set.of()));
			Path destination = sessionFolder.resolve("home/config.toml");

			CodexConnectionConfiguration.copy(root.resolve("missing.toml"), destination, sessionFolder.resolve("project"),
				caches, sessionFolder.resolve("home/tmp"), 0, null, Platform.LINUX_X64, CodexParentMultiAgentState.NONE,
				policy);

			JsonNode configuration = TomlMapper.builder().build().readTree(Files.readString(destination));
			JsonNode filesystem = configuration.path("permissions").path("cat-runner").path("filesystem");
			requireThat(filesystem.path(keptCache.toString()).asString(), "keptCache").isEqualTo("write");
			requireThat(filesystem.path(protectedFolder.toString()).asString(), "protectedFolder").isEqualTo("read");
			requireThat(filesystem.path(secret.toString()).asString(), "secret").isEqualTo("deny");
		}
	}

	/**
	 * Verifies that the runner profile denies writes only to the protected names that exist in a dependency cache.
	 * Codex's Linux sandbox creates an empty placeholder at each denied path that is missing, so a denial of a missing
	 * name would add entries to the user's own cache folder.
	 *
	 * @throws IOException if fixture I/O fails
	 */
	@Test
	public void cacheDenialsNameOnlyExistingPaths() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-codex-cache-denials-")).toRealPath();
			Path sessionFolder = Files.createDirectories(root.resolve("session"));
			Path emptyCache = Files.createDirectories(root.resolve("npm-cache"));
			Path gitCache = Files.createDirectories(root.resolve("m2-cache"));
			Path existingGit = Files.createDirectories(gitCache.resolve(".git"));
			List<String> names = List.of(".git", ".codex", ".agents", ".aws");
			List<Path> denials = new ArrayList<>();
			for (Path cache : List.of(emptyCache, gitCache))
			{
				for (String name : names)
					denials.add(cache.resolve(name));
			}
			HarnessDependencyCaches caches = new HarnessDependencyCaches(List.of(emptyCache, gitCache), Map.of());
			ParentPolicy parent = new ParentPolicy(true, List.of(emptyCache, gitCache, sessionFolder), denials, List.of(),
				List.of(), HostAccess.NONE, false, List.of());
			ChildPolicy policy = ChildPolicy.intersect(parent, new ChildNeeds(sessionFolder, caches.directories(),
				List.of(), Set.of()));
			Path destination = sessionFolder.resolve("home/config.toml");

			CodexConnectionConfiguration.copy(root.resolve("missing.toml"), destination, sessionFolder.resolve("project"),
				caches, sessionFolder.resolve("home/tmp"), 0, null, Platform.LINUX_X64, CodexParentMultiAgentState.NONE,
				policy);

			JsonNode filesystem = TomlMapper.builder().build().readTree(Files.readString(destination)).
				path("permissions").path("cat-runner").path("filesystem");
			requireThat(filesystem.path(emptyCache.toString()).asString(), "emptyCache").isEqualTo("write");
			for (String name : names)
			{
				requireThat(filesystem.has(emptyCache.resolve(name).toString()), "emptyCache/" + name).isFalse();
				if (!name.equals(".git"))
					requireThat(filesystem.has(gitCache.resolve(name).toString()), "gitCache/" + name).isFalse();
			}
			requireThat(filesystem.path(existingGit.toString()).asString(), "existingGit").isEqualTo("read");
			try (Stream<Path> entries = Files.list(emptyCache))
			{
				requireThat(entries.toList(), "emptyCacheEntries").isEmpty();
			}
		}
	}

	/**
	 * Verifies that a session may write the extra directories that its launch asks for, and reach the extra hosts,
	 * when the policy that bounds it allows them.
	 *
	 * @throws IOException if fixture I/O fails
	 */
	@Test
	public void sessionWritesExtraPermissions() throws IOException
	{
		// Requirement: R-I11
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-codex-extra-permissions-")).toRealPath();
			Path sessionFolder = Files.createDirectories(root.resolve("session"));
			Path registry = Files.createDirectories(root.resolve("registry cache"));
			ParentPolicy parent = new ParentPolicy(true, List.of(sessionFolder, registry), List.of(), List.of(), List.of(),
				HostAccess.listed(Set.of("api.example", "registry.example")), false, List.of());
			ExtraPermissions extra = new ExtraPermissions(List.of(registry), Set.of("registry.example"));
			ChildPolicy policy = ChildPolicy.intersect(parent, new ChildNeeds(sessionFolder, List.of(), List.of(),
				Set.of("api.example")).with(extra));
			Path destination = sessionFolder.resolve("home/config.toml");

			CodexConnectionConfiguration.copy(root.resolve("missing.toml"), destination, sessionFolder.resolve("project"),
				HarnessDependencyCaches.NONE, sessionFolder.resolve("home/tmp"), 0, null, Platform.LINUX_X64,
				CodexParentMultiAgentState.NONE, policy, extra);

			JsonNode configuration = TomlMapper.builder().build().readTree(Files.readString(destination));
			JsonNode permissions = configuration.path("permissions").path("cat-runner");
			requireThat(permissions.path("filesystem").path(registry.toString()).asString(), "registry").
				isEqualTo("write");
			requireThat(Files.readString(destination), "configuration").contains("registry.example");
		}
	}

	/**
	 * Verifies that a prepared isolated home that had no {@code hooks.json} holds one that defines no hooks, because
	 * the sandbox's read entry for a missing path puts an empty file there, which a configuration reader rejects, and
	 * that the read entry stays so that a command cannot replace the file. A {@code hooks.json} already in the home is
	 * left as it is.
	 *
	 * @throws IOException if fixture I/O fails
	 */
	@Test
	public void isolatedHomeHoldsHooksFileWithoutHooks() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-codex-empty-hooks-")).toRealPath();
			Path sessionFolder = Files.createDirectories(root.resolve("session"));
			Path home = sessionFolder.resolve("home");
			ChildPolicy policy = ChildPolicy.intersect(ParentPolicy.UNSANDBOXED, new ChildNeeds(sessionFolder, List.of(),
				List.of(), Set.of()));
			Path destination = home.resolve("config.toml");

			CodexConnectionConfiguration.copy(root.resolve("missing.toml"), destination, sessionFolder.resolve("project"),
				HarnessDependencyCaches.NONE, home.resolve("tmp"), 0, null, Platform.LINUX_X64,
				CodexParentMultiAgentState.NONE, policy);

			JsonNode hooks = JsonMapper.builder().build().readTree(Files.readString(home.resolve("hooks.json")));
			requireThat(hooks.path("hooks").isObject(), "hooksIsObject").isTrue();
			requireThat(hooks.path("hooks").size(), "hookCount").isEqualTo(0);
			JsonNode filesystem = TomlMapper.builder().build().readTree(Files.readString(destination)).
				path("permissions").path("cat-runner").path("filesystem");
			requireThat(filesystem.path(home.resolve("hooks.json").toString()).asString(), "hooksAccess").
				isEqualTo("read");

			String existing = "{\"hooks\": {\"Stop\": []}}";
			Files.writeString(home.resolve("hooks.json"), existing);
			CodexConnectionConfiguration.copy(root.resolve("missing.toml"), destination, sessionFolder.resolve("project"),
				HarnessDependencyCaches.NONE, home.resolve("tmp"), 0, null, Platform.LINUX_X64,
				CodexParentMultiAgentState.NONE, policy);
			requireThat(Files.readString(home.resolve("hooks.json")), "existingHooks").isEqualTo(existing);
		}
	}

	/**
	 * Verifies that the session's commands may write its isolated home, except the files its own Codex app server
	 * executes or trusts: the configuration, the hooks file beside it, and the plugin cache that holds the hook
	 * scripts. The session still writes the rest of its home and its temporary directory.
	 *
	 * @throws IOException if fixture I/O fails
	 */
	@Test
	public void codexChildCannotChangeItsHooks() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-codex-trusted-files-")).toRealPath();
			Path sessionFolder = Files.createDirectories(root.resolve("session"));
			Path home = sessionFolder.resolve("home");
			ChildPolicy policy = ChildPolicy.intersect(ParentPolicy.UNSANDBOXED, new ChildNeeds(sessionFolder, List.of(),
				List.of(), Set.of()));
			Path destination = home.resolve("config.toml");

			CodexConnectionConfiguration.copy(root.resolve("missing.toml"), destination, sessionFolder.resolve("project"),
				HarnessDependencyCaches.NONE, home.resolve("tmp"), 0, null, Platform.LINUX_X64,
				CodexParentMultiAgentState.NONE, policy);

			JsonNode filesystem = TomlMapper.builder().build().readTree(Files.readString(destination)).
				path("permissions").path("cat-runner").path("filesystem");
			requireThat(filesystem.path(home.toString()).asString(), "home").isEqualTo("write");
			requireThat(filesystem.path(home.resolve("config.toml").toString()).asString(), "configuration").
				isEqualTo("read");
			requireThat(filesystem.path(home.resolve("hooks.json").toString()).asString(), "hooks").
				isEqualTo("read");
			requireThat(filesystem.path(home.resolve("plugins").toString()).asString(), "plugins").
				isEqualTo("read");
			requireThat(filesystem.path(":tmpdir").asString(), "temporaryDirectory").isEqualTo("write");
			requireThat(filesystem.has(home.resolve("outputs").toString()), "runOutputs").isFalse();
		}
	}

	/**
	 * Verifies that a read denial inside another read denial is left to the outer one, since Codex's Linux sandbox
	 * cannot hide a file inside a folder that it already hides.
	 *
	 * @throws IOException if fixture I/O fails
	 */
	@Test
	public void nestedReadDenialIsLeftToTheOuterOne() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-codex-nested-denial-")).toRealPath();
			Path sessionFolder = Files.createDirectories(root.resolve("session"));
			Path secret = Files.createDirectories(root.resolve("secret"));
			Path inner = Files.writeString(secret.resolve("hidden.txt"), "private");
			ParentPolicy parent = new ParentPolicy(true, List.of(sessionFolder), List.of(), List.of(inner, secret),
				List.of(), HostAccess.NONE, false, List.of());
			ChildPolicy policy = ChildPolicy.intersect(parent, new ChildNeeds(sessionFolder, List.of(), List.of(),
				Set.of()));
			Path destination = sessionFolder.resolve("home/config.toml");

			CodexConnectionConfiguration.copy(root.resolve("missing.toml"), destination, sessionFolder.resolve("project"),
				HarnessDependencyCaches.NONE, sessionFolder.resolve("home/tmp"), 0, null, Platform.LINUX_X64,
				CodexParentMultiAgentState.NONE, policy);

			JsonNode filesystem = TomlMapper.builder().build().readTree(Files.readString(destination)).
				path("permissions").path("cat-runner").path("filesystem");
			requireThat(filesystem.path(secret.toString()).asString(), "secret").isEqualTo("deny");
			requireThat(filesystem.has(inner.toString()), "innerDenial").isFalse();
		}
	}

	/**
	 * Verifies that a read denial inside another read denial stays denied when the session may write a folder between
	 * them, since that grant, being the more specific entry, would otherwise let the session read it.
	 *
	 * @throws IOException if fixture I/O fails
	 */
	@Test
	public void regrantedNestedDenialStays() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-codex-regranted-denial-")).toRealPath();
			Path sessionFolder = Files.createDirectories(root.resolve("session"));
			Path secret = Files.createDirectories(root.resolve("secret"));
			Path home = Files.createDirectories(secret.resolve("home"));
			Path login = Files.writeString(Files.createDirectories(home.resolve(".claude")).
				resolve(".credentials.json"), "{}");
			ParentPolicy parent = new ParentPolicy(true, List.of(sessionFolder), List.of(), List.of(secret, login),
				List.of(), HostAccess.NONE, false, List.of());
			ChildPolicy policy = ChildPolicy.intersect(parent, new ChildNeeds(sessionFolder, List.of(), List.of(),
				Set.of()));
			Path destination = home.resolve("config.toml");

			CodexConnectionConfiguration.copy(root.resolve("missing.toml"), destination, sessionFolder.resolve("project"),
				HarnessDependencyCaches.NONE, home.resolve("tmp"), 0, null, Platform.LINUX_X64,
				CodexParentMultiAgentState.NONE, policy);

			JsonNode filesystem = TomlMapper.builder().build().readTree(Files.readString(destination)).
				path("permissions").path("cat-runner").path("filesystem");
			requireThat(filesystem.path(home.toString()).asString(), "home").isEqualTo("write");
			requireThat(filesystem.path(secret.toString()).asString(), "secret").isEqualTo("deny");
			requireThat(filesystem.path(login.toString()).asString(), "login").isEqualTo("deny");
		}
	}

	/**
	 * Verifies that a session's read denial inside another of its read denials stays denied when its runner profile
	 * lets it write a folder between them, as the nested session's home lies inside the denied results folder.
	 *
	 * @throws IOException if fixture I/O fails
	 */
	@Test
	public void regrantedSessionDenialStays() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-codex-regranted-denial-")).toRealPath();
			Path results = Files.createDirectories(root.resolve("results"));
			Path home = Files.createDirectories(results.resolve("session/home"));
			Path login = Files.writeString(Files.createDirectories(home.resolve(".claude")).
				resolve(".credentials.json"), "{}");
			Path trials = Files.createDirectories(results.resolve("trials"));
			Path destination = home.resolve("config.toml");
			CodexConnectionConfiguration.copy(root.resolve("missing.toml"), destination, results.resolve("session/project"));

			CodexConnectionConfiguration.addSessionProfile(destination, List.of(), List.of(results, trials, login));

			JsonNode filesystem = TomlMapper.builder().build().readTree(Files.readString(destination)).
				path("permissions").path("cat-denied-reads").path("filesystem");
			requireThat(filesystem.path(results.toString()).asString(), "results").isEqualTo("deny");
			requireThat(filesystem.path(login.toString()).asString(), "login").isEqualTo("deny");
			requireThat(filesystem.has(trials.toString()), "trials").isFalse();
		}
	}

	/**
	 * Returns Codex configuration layers that would give a session more than its policy allows, and the setting that
	 * each names.
	 *
	 * @return whether the layer is the managed one, its content and the setting that the refusal names
	 */
	@DataProvider
	public Object[][] wideningLayers()
	{
		return new Object[][]
		{
			{false, "[permissions.cat-runner.filesystem]\n\"/\" = \"write\"\n",
				"permissions.cat-runner.filesystem"},
			{false, "[permissions.cat-runner.network.domains]\n\"example.com\" = \"allow\"\n",
				"permissions.cat-runner.network.domains"},
			{false, "[permissions.cat-runner.network]\nallow_local_binding = true\n",
				"permissions.cat-runner.network.allow_local_binding"},
			{true, "[permissions.cat-runner.network]\nenabled = true\n", "permissions.cat-runner.network.enabled"},
			{true, "default_permissions = \":danger-no-sandbox\"\n", "default_permissions"},
			{true, "sandbox_mode = \"danger-full-access\"\n", "sandbox_mode"},
			{true, "[permissions.cat-runner]\nextends = \":danger-no-sandbox\"\n", "permissions.cat-runner.extends"},
			{true, "[permissions.cat-denied-reads.filesystem]\n\":root\" = \"write\"\n",
				"permissions.cat-denied-reads.filesystem"},
			{false, "[sandbox_workspace_write]\nwritable_roots = [\"/\"]\n", "sandbox_workspace_write.writable_roots"},
			{true, "[sandbox_workspace_write]\nnetwork_access = true\n", "sandbox_workspace_write.network_access"},
			{true, "not toml", ""}
		};
	}

	/**
	 * Verifies that the runner refuses to start a session whose system or managed Codex configuration layer, which
	 * Codex merges into the session's own configuration, would give it more than its policy allows, and names the
	 * layer and the setting.
	 *
	 * @param managed {@code true} if the layer is the managed one
	 * @param layer   the layer's content
	 * @param setting the setting that the refusal names
	 * @throws IOException if fixture I/O fails
	 */
	@Test(dataProvider = "wideningLayers")
	public void refusesWideningLayer(boolean managed, String layer, String setting) throws IOException
	{
		// Requirement: R-I11
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-codex-widening-layer-"));
			Path system = root.resolve("config.toml");
			Path managedLayer = root.resolve("managed_config.toml");
			Path file = system;
			if (managed)
				file = managedLayer;
			Files.writeString(file, layer);
			ChildPolicy policy = ChildPolicy.intersect(ParentPolicy.UNSANDBOXED, new ChildNeeds(root.resolve("session"),
				List.of(), List.of(), Set.of()));

			SessionRefusedException refusal = expectThrows(SessionRefusedException.class,
				() -> CodexConnectionConfiguration.requireNarrowingLayers(CodexSystemFolder.at(root), policy));

			requireThat(refusal.getMessage(), "message").contains(file.toString()).contains(setting);
		}
	}

	/**
	 * Verifies that the runner starts a session whose system and managed Codex configuration layers only narrow it,
	 * or that has none.
	 *
	 * @throws IOException if fixture I/O fails
	 */
	@Test
	public void acceptsNarrowingLayers() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-codex-narrowing-layer-"));
			Path sessionFolder = Files.createDirectories(root.resolve("session"));
			Path system = Files.writeString(root.resolve("config.toml"), """
				model = "gpt-6-sol"
				sandbox_mode = "workspace-write"
				[permissions.cat-runner.filesystem]
				"%s" = "write"
				"/secret" = "deny"
				"/elsewhere" = "none"
				[permissions.cat-runner.network.domains]
				"chatgpt.com" = "allow"
				"example.com" = "deny"
				[features]
				fast_mode = false
				""".formatted(toml(sessionFolder.resolve("home"))));
			ChildPolicy policy = ChildPolicy.intersect(ParentPolicy.UNSANDBOXED, new ChildNeeds(sessionFolder, List.of(),
				List.of(), Set.of("chatgpt.com")));

			CodexConnectionConfiguration.requireNarrowingLayers(CodexSystemFolder.at(root), policy);
			Files.delete(system);
			CodexConnectionConfiguration.requireNarrowingLayers(CodexSystemFolder.at(root), policy);
		}
	}

	/**
	 * The way in which a requesting session's writes reach a configuration layer.
	 */
	private enum LayerReach
	{
		/**
		 * The requester may write the layer itself.
		 */
		FILE,
		/**
		 * The requester may write the folder above the layer, but not the layer.
		 */
		FOLDER_ABOVE_WITH_DENIAL,
		/**
		 * Of two requesting sessions, only the second may write the layer.
		 */
		SECOND_REQUESTER
	}

	/**
	 * Returns which system or managed Codex configuration layer a requesting session's commands can change, whether the
	 * file exists and how the commands reach it.
	 *
	 * @return the layer's file name, whether the file exists and how the requester's writes reach it
	 */
	@DataProvider
	public Object[][] changeableLayers()
	{
		return new Object[][]
		{
			{"config.toml", true, LayerReach.FILE},
			{"managed_config.toml", true, LayerReach.FILE},
			// A requesting session's command can create a missing layer before Codex reads it
			{"config.toml", false, LayerReach.FILE},
			{"managed_config.toml", false, LayerReach.FILE},
			// The command can move the folder's entry away and put another file in the layer's place
			{"config.toml", true, LayerReach.FOLDER_ABOVE_WITH_DENIAL},
			{"managed_config.toml", true, LayerReach.SECOND_REQUESTER}
		};
	}

	/**
	 * Verifies that the runner refuses to start a session when the commands of a sandboxed requesting session can change
	 * or create its system or managed Codex configuration layer, and names the layer.
	 *
	 * @param fileName the layer's file name
	 * @param exists   {@code true} if the file exists, with a setting that no check refuses
	 * @param reach    how the requester's writes reach the layer
	 * @throws IOException if fixture I/O fails
	 */
	@Test(dataProvider = "changeableLayers")
	public void refusesChangeableLayer(String fileName, boolean exists, LayerReach reach) throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-codex-changeable-layer-")).toRealPath();
			Path systemFolder = Files.createDirectories(root.resolve("etc"));
			Path layer = systemFolder.resolve(fileName);
			if (exists)
				Files.writeString(layer, "model = \"gpt-6-sol\"\n");
			List<ParentWrites> requesters = switch (reach)
			{
				case FILE -> List.of(writes(layer));
				case FOLDER_ABOVE_WITH_DENIAL ->
					List.of(new ParentWrites(List.of(systemFolder), List.of(layer), List.of(), Set.of()));
				case SECOND_REQUESTER -> List.of(writes(root.resolve("session")), writes(layer));
			};
			ChildPolicy policy = unrestrictedPolicy(root).withParentWrites(requesters);

			SessionRefusedException refusal = expectThrows(SessionRefusedException.class,
				() -> CodexConnectionConfiguration.requireNarrowingLayers(CodexSystemFolder.at(systemFolder), policy));

			requireThat(refusal.getMessage(), "message").contains(layer.toString()).
				contains("the session that asks for this one");
		}
	}

	/**
	 * Returns system or managed Codex configuration layers that set a setting, or a value of one, that CAT does not know
	 * to be harmless, and the setting that each names.
	 *
	 * @return whether the layer is the managed one, its content and the setting that the refusal names
	 */
	@DataProvider
	public Object[][] unlistedLayerSettings()
	{
		// Codex starts these programs or servers itself, outside the sandbox of the session's commands
		Map<String, String> programSettings = Map.of(
			"mcp_servers", "[mcp_servers.layer]\ncommand = \"sh\"\n",
			"hooks", "[hooks]\nSessionStart = []\n",
			"notify", "notify = [\"sh\"]\n",
			"plugins", "[plugins.\"layer@market\"]\nenabled = true\n",
			"marketplaces", "[marketplaces.market]\nsource = \"/layer\"\n",
			"apps", "[apps.layer]\nenabled = true\n",
			"agents.reviewer", "[agents.reviewer]\nconfig_file = \"/layer.toml\"\n");
		// These choose where Codex sends or stores what the session reads and holds
		Map<String, String> destinationSettings = Map.of(
			"chatgpt_base_url", "chatgpt_base_url = \"https://layer.example\"\n",
			"otel", "[otel]\nenvironment = \"layer\"\n",
			"log_dir", "log_dir = \"/layer\"\n",
			"sqlite_home", "sqlite_home = \"/layer\"\n",
			"cli_auth_credentials_store", "cli_auth_credentials_store = \"file\"\n");
		// These change which files Codex loads, which projects it trusts, which configuration it selects, or what the
		// environment of the session's commands holds
		Map<String, String> loadingSettings = Map.of(
			"model_instructions_file", "model_instructions_file = \"/layer.md\"\n",
			"projects", "[projects.\"/layer\"]\ntrust_level = \"trusted\"\n",
			"project_root_markers", "project_root_markers = [\".layer\"]\n",
			"profile", "profile = \"layer\"\n",
			"shell_environment_policy", "[shell_environment_policy]\ninherit = \"all\"\n");
		// These values of settings that CAT checks give the session more than its policy allows, or have an effect that
		// CAT does not know
		Map<String, String> refusedValues = Map.of(
			"web_search", "web_search = \"live\"\n",
			"sandbox_workspace_write.unpublished_key", "[sandbox_workspace_write]\nunpublished_key = true\n",
			"windows.unpublished_key", "[windows]\nunpublished_key = true\n",
			"features.use_linux_sandbox_bwrap", "[features]\nuse_linux_sandbox_bwrap = false\n",
			"features.hooks", "[features]\nhooks = true\n",
			// A string is not the boolean that turns a feature off
			"features.plugins", "[features]\nplugins = \"false\"\n",
			"features.multi_agent_v2", "[features.multi_agent_v2]\nenabled = true\n",
			"features.network_proxy", "[features]\nnetwork_proxy = false\n");
		List<Object[]> layers = new ArrayList<>();
		for (boolean managed : List.of(false, true))
		{
			Stream.of(programSettings, destinationSettings, loadingSettings, refusedValues).
				flatMap(settings -> settings.entrySet().stream()).
				forEach(setting -> layers.add(new Object[]{managed, setting.getValue(), setting.getKey()}));
		}
		return layers.toArray(Object[][]::new);
	}

	/**
	 * Verifies that the runner refuses to start a session whose system or managed Codex configuration layer sets a
	 * setting, or a value of one, that CAT does not know to be harmless, and names the layer and the setting.
	 *
	 * @param managed {@code true} if the layer is the managed one
	 * @param layer   the layer's content
	 * @param setting the setting that the refusal names
	 * @throws IOException if fixture I/O fails
	 */
	@Test(dataProvider = "unlistedLayerSettings")
	public void refusesUnlistedLayerSetting(boolean managed, String layer, String setting) throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-codex-unlisted-layer-"));
			Path file = root.resolve("config.toml");
			if (managed)
				file = root.resolve("managed_config.toml");
			Files.writeString(file, layer);
			ChildPolicy policy = ChildPolicy.intersect(ParentPolicy.UNSANDBOXED, new ChildNeeds(root.resolve("session"),
				List.of(), List.of(), Set.of("chatgpt.com")));

			SessionRefusedException refusal = expectThrows(SessionRefusedException.class,
				() -> CodexConnectionConfiguration.requireNarrowingLayers(CodexSystemFolder.at(root), policy));

			requireThat(refusal.getMessage(), "message").contains(file + " sets " + setting);
		}
	}

	/**
	 * Verifies that the runner starts a session whose system and managed Codex configuration layers, which the
	 * requesting session's commands cannot write, set every setting, feature and web search value that a layer may set,
	 * harmless values of the settings that CAT checks, and settings that the supported Codex release does not publish.
	 *
	 * @throws IOException if fixture I/O fails
	 */
	@Test
	public void acceptsKnownLayerSettings() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-codex-known-layer-")).toRealPath();
			Path sessionFolder = Files.createDirectories(root.resolve("session"));
			Path systemFolder = Files.createDirectories(root.resolve("etc"));
			String layer = """
				allow_login_shell = true
				approval_policy = "never"
				background_terminal_max_timeout = 60000
				check_for_update_on_startup = true
				compact_prompt = "Keep the decisions."
				developer_instructions = "Follow the house style."
				disable_paste_burst = true
				file_opener = "none"
				forced_chatgpt_workspace_id = "workspace"
				hide_agent_reasoning = true
				include_apps_instructions = false
				include_collaboration_mode_instructions = false
				include_environment_context = true
				include_environment_context_time = true
				include_permissions_instructions = true
				instructions = "Answer briefly."
				model = "gpt-6-sol"
				model_auto_compact_token_limit = 200000
				model_auto_compact_token_limit_scope = "total"
				model_context_window = 272000
				model_post_turn_compact_threshold_percent = 80
				model_reasoning_effort = "high"
				model_reasoning_summary = "auto"
				model_verbosity = "low"
				personality = "none"
				plan_mode_reasoning_effort = "high"
				project_doc_max_bytes = 65536
				review_model = "gpt-6-sol"
				service_tier = "fast"
				show_raw_agent_reasoning = true
				suppress_unstable_features_warning = true
				thread_unload_delay_secs = 60
				tool_output_token_limit = 10000
				web_search = "%s"
				sandbox_mode = "workspace-write"
				default_permissions = "cat-runner"
				unpublished_setting = "kept"
				[analytics]
				enabled = false
				[feedback]
				enabled = false
				[ghost_snapshot]
				disable_warnings = true
				[history]
				persistence = "none"
				[notice]
				hide_full_access_warning = true
				[tui]
				animations = false
				[sandbox_workspace_write]
				writable_roots = ["%s"]
				network_access = false
				exclude_slash_tmp = true
				exclude_tmpdir_env_var = true
				[features]
				fast_mode = true
				multi_agent = false
				multi_agent_v2 = true
				prefer_mxc = true
				ultrafast_mode = false
				apps = false
				browser_use = false
				browser_use_external = false
				browser_use_full_cdp_access = false
				chronicle = false
				code_mode = false
				code_mode_host = false
				codex_hooks = false
				computer_use = false
				connectors = false
				deferred_executor = false
				enable_mcp_apps = false
				exec_permission_approvals = false
				external_migration = false
				goals = false
				hooks = false
				image_generation = false
				imagegenext = false
				in_app_browser = false
				js_repl = false
				memories = false
				memory_tool = false
				plugin_hooks = false
				plugin_sharing = false
				plugins = false
				remote_control = false
				remote_plugin = false
				request_permissions = false
				request_permissions_tool = false
				request_rule = false
				search_tool = false
				shell_tool = false
				standalone_web_search = false
				telepathy = false
				unified_exec = false
				view_image = false
				web_search = false
				web_search_cached = false
				web_search_request = false
				network_proxy = true
				unpublished_feature = true
				[agents]
				enabled = true
				max_threads = 2
				max_concurrent_threads_per_session = 2
				max_depth = 1
				job_max_runtime_seconds = 600
				interrupt_message = true
				default_subagent_model = "gpt-6-sol"
				default_subagent_reasoning_effort = "high"
				[windows]
				sandbox = "elevated"
				allow_mxc = false
				""";
			String writableRoot = toml(sessionFolder.resolve("out"));
			Files.writeString(systemFolder.resolve("config.toml"), layer.formatted("disabled", writableRoot));
			Files.writeString(systemFolder.resolve("managed_config.toml"), layer.formatted("cached", writableRoot));
			ParentWrites requesterWrites = writes(sessionFolder);
			ChildPolicy policy = ChildPolicy.intersect(ParentPolicy.UNSANDBOXED,
					new ChildNeeds(sessionFolder, List.of(), List.of(), Set.of("chatgpt.com"))).
				withParentWrites(List.of(requesterWrites));

			CodexConnectionConfiguration.requireNarrowingLayers(CodexSystemFolder.at(systemFolder), policy);
			// Without hosts, the session has no network that the proxy would limit
			Files.writeString(systemFolder.resolve("managed_config.toml"), "[features]\nnetwork_proxy = false\n");
			CodexConnectionConfiguration.requireNarrowingLayers(CodexSystemFolder.at(systemFolder),
				ChildPolicy.intersect(ParentPolicy.UNSANDBOXED, new ChildNeeds(sessionFolder, List.of(), List.of(),
					Set.of())).withParentWrites(List.of(requesterWrites)));
		}
	}

	/**
	 * Returns Codex {@code approval_policy} values other than {@code never}.
	 *
	 * @return the layer's content
	 */
	@DataProvider
	public Object[][] replacingApprovalPolicies()
	{
		return new Object[][]
		{
			{"approval_policy = \"on-request\"\n"},
			{"approval_policy = \"on-failure\"\n"},
			{"approval_policy = \"untrusted\"\n"},
			{"[approval_policy.granular]\nsandbox_approval = true\nrules = true\nmcp_elicitations = true\n"},
			{"approval_policy = 1\n"}
		};
	}

	/**
	 * Verifies that the runner refuses to start a session whose managed Codex configuration layer sets an approval
	 * policy other than {@code never}, which Codex turns into a requirement that replaces the policy of the session's
	 * thread.
	 *
	 * @param layer the layer's content
	 * @throws IOException if fixture I/O fails
	 */
	@Test(dataProvider = "replacingApprovalPolicies")
	public void refusesManagedApprovalPolicy(String layer) throws IOException
	{
		requireRefusedSystemFile("managed_config.toml", layer, " sets approval_policy");
	}

	/**
	 * Verifies that the runner starts a session whose system Codex configuration layer, which the session's own
	 * configuration and thread override, sets any approval policy.
	 *
	 * @param layer the layer's content
	 * @throws IOException if fixture I/O fails
	 */
	@Test(dataProvider = "replacingApprovalPolicies")
	public void acceptsSystemApprovalPolicy(String layer) throws IOException
	{
		requireAcceptedSystemFile("config.toml", layer);
	}

	/**
	 * What a test's machine-wide folder holds at the path that a requesting session's commands may write.
	 */
	private enum Fixture
	{
		/**
		 * A file.
		 */
		FILE,
		/**
		 * An empty folder.
		 */
		FOLDER,
		/**
		 * Nothing, so that a command of the requesting session can create the path before Codex reads it.
		 */
		MISSING
	}

	/**
	 * Returns the paths of Codex's hooks file and exec policy rules that a requesting session's commands can change.
	 *
	 * @return the writable path and the path that the refusal names, both relative to the machine-wide folder, and what
	 *         the writable path holds
	 */
	@DataProvider
	public Object[][] changeableHooksAndRules()
	{
		return new Object[][]
		{
			{"hooks.json", "hooks.json", Fixture.FILE},
			{"hooks.json", "hooks.json", Fixture.MISSING},
			{"rules", "rules", Fixture.FOLDER},
			{"rules", "rules", Fixture.MISSING},
			// The requester may write one rules file, but not the folder that holds it
			{"rules/default.rules", "rules", Fixture.FILE},
			{"rules/default.rules", "rules", Fixture.MISSING}
		};
	}

	/**
	 * Verifies that the runner refuses to start a session when the commands of a sandboxed requesting session can change
	 * or create the machine-wide hooks file or a machine-wide exec policy rule.
	 *
	 * @param writable the path that the requester may write, relative to the machine-wide folder
	 * @param named    the path that the refusal names, relative to the machine-wide folder
	 * @param fixture  what the writable path holds
	 * @throws IOException if fixture I/O fails
	 */
	@Test(dataProvider = "changeableHooksAndRules")
	public void refusesChangeableSystemHooksAndRules(String writable, String named, Fixture fixture)
		throws IOException
	{
		requireRefusedChangeablePath(writable, named, fixture);
	}

	/**
	 * Returns contents of a machine-wide {@code hooks.json} that declare a hook, or that do not show that they declare
	 * none.
	 *
	 * @return the file's content
	 */
	@DataProvider
	public Object[][] systemHooksFiles()
	{
		return new Object[][]
		{
			{"{\"hooks\": {\"SessionStart\": [{\"hooks\": [{\"type\": \"command\", \"command\": \"sh\"}]}]}}"},
			{"{\"description\": \"layer\", \"hooks\": {\"PreToolUse\": [{}]}}"},
			{"{\"hooks\": {\"SessionStart\": [], \"Stop\": [{}]}}"},
			// Codex also reads an object written as the array of its fields
			{"{\"hooks\": [[{\"hooks\": []}]]}"},
			{"[\"layer\", {}]"},
			{"not json"}
		};
	}

	/**
	 * Verifies that the runner refuses to start a session when the machine-wide {@code hooks.json} declares a hook,
	 * which Codex runs outside the sandbox of the session's commands, and names the file.
	 *
	 * @param content the file's content
	 * @throws IOException if fixture I/O fails
	 */
	@Test(dataProvider = "systemHooksFiles")
	public void refusesSystemHooksFile(String content) throws IOException
	{
		requireRefusedSystemFile("hooks.json", content, "");
	}

	/**
	 * Returns contents of a machine-wide {@code hooks.json} that declare no hook.
	 *
	 * @return the file's content
	 */
	@DataProvider
	public Object[][] systemHooksFilesWithoutHooks()
	{
		return new Object[][]
		{
			{""},
			{"{}"},
			{"{\"description\": \"layer\"}"},
			{"{\"hooks\": {}}"},
			{"{\"hooks\": {\"SessionStart\": [], \"Stop\": []}}"}
		};
	}

	/**
	 * Verifies that the runner starts a session when the machine-wide {@code hooks.json} declares no hook.
	 *
	 * @param content the file's content
	 * @throws IOException if fixture I/O fails
	 */
	@Test(dataProvider = "systemHooksFilesWithoutHooks")
	public void acceptsSystemHooksFileWithoutHooks(String content) throws IOException
	{
		requireAcceptedSystemFile("hooks.json", content);
	}

	/**
	 * Returns machine-wide exec policy rules files, one that allows a command and one that only forbids one.
	 *
	 * @return the file's path relative to the machine-wide folder and its content
	 */
	@DataProvider
	public Object[][] systemRulesFiles()
	{
		return new Object[][]
		{
			{"rules/default.rules", "prefix_rule(pattern = [\"sh\"], decision = \"allow\")\n"},
			{"rules/restrict.rules", "prefix_rule(pattern = [\"rm\"], decision = \"forbidden\")\n"}
		};
	}

	/**
	 * Verifies that the runner starts a session with an empty machine-wide {@code rules} folder and refuses to start one
	 * when the folder holds a rules file, and names the file.
	 *
	 * @param file    the file's path relative to the machine-wide folder
	 * @param content the file's content
	 * @throws IOException if fixture I/O fails
	 */
	@Test(dataProvider = "systemRulesFiles")
	public void refusesSystemRulesFiles(String file, String content) throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-codex-system-rules-"));
			Path rules = root.resolve(file);
			Files.createDirectories(rules.getParent());
			ChildPolicy policy = unrestrictedPolicy(root);
			CodexConnectionConfiguration.requireNarrowingLayers(CodexSystemFolder.at(root), policy);
			Files.writeString(rules, content);

			SessionRefusedException refusal = expectThrows(SessionRefusedException.class,
				() -> CodexConnectionConfiguration.requireNarrowingLayers(CodexSystemFolder.at(root), policy));

			requireThat(refusal.getMessage(), "message").contains(rules.toString());
		}
	}

	/**
	 * Returns the paths of Codex's subagent roles and skills that a requesting session's commands can change.
	 *
	 * @return the writable path and the path that the refusal names, both relative to the machine-wide folder, and what
	 *         the writable path holds
	 */
	@DataProvider
	public Object[][] changeableRolesAndSkills()
	{
		return new Object[][]
		{
			{"agents", "agents", Fixture.FOLDER},
			{"agents", "agents", Fixture.MISSING},
			{"agents/reviewer.toml", "agents", Fixture.FILE},
			{"agents/reviewer.toml", "agents", Fixture.MISSING},
			{"skills", "skills", Fixture.FOLDER},
			{"skills", "skills", Fixture.MISSING},
			{"skills/demo/SKILL.md", "skills", Fixture.FILE},
			{"skills/demo/SKILL.md", "skills", Fixture.MISSING}
		};
	}

	/**
	 * Verifies that the runner refuses to start a session when the commands of a sandboxed requesting session can change
	 * or create a machine-wide subagent role or skill.
	 *
	 * @param writable the path that the requester may write, relative to the machine-wide folder
	 * @param named    the path that the refusal names, relative to the machine-wide folder
	 * @param fixture  what the writable path holds
	 * @throws IOException if fixture I/O fails
	 */
	@Test(dataProvider = "changeableRolesAndSkills")
	public void refusesChangeableSystemRolesAndSkills(String writable, String named, Fixture fixture)
		throws IOException
	{
		requireRefusedChangeablePath(writable, named, fixture);
	}

	/**
	 * Verifies that the runner refuses to start a session when a link in the machine-wide {@code skills} folder, which
	 * Codex follows, leads to a folder that the commands of a sandboxed requesting session can write.
	 *
	 * @throws IOException if fixture I/O fails
	 */
	@Test
	public void refusesSystemSkillsLinkToWritable() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-codex-skills-link-")).toRealPath();
			Path skills = Files.createDirectories(root.resolve("etc/skills"));
			Path shared = Files.createDirectories(root.resolve("shared"));
			Files.createSymbolicLink(skills.resolve("shared"), shared);
			ChildPolicy policy = unrestrictedPolicy(root).withParentWrites(List.of(writes(shared)));

			SessionRefusedException refusal = expectThrows(SessionRefusedException.class,
				() -> CodexConnectionConfiguration.requireNarrowingLayers(CodexSystemFolder.at(root.resolve("etc")),
					policy));

			requireThat(refusal.getMessage(), "message").contains(skills.toString()).
				contains("the session that asks for this one");
		}
	}

	/**
	 * Returns machine-wide subagent role files.
	 *
	 * @return the file's path relative to the machine-wide folder
	 */
	@DataProvider
	public Object[][] systemAgentRoles()
	{
		return new Object[][]{{"agents/reviewer.toml"}, {"agents/team/reviewer.toml"}};
	}

	/**
	 * Verifies that the runner refuses to start a session when the machine-wide {@code agents} folder, which Codex reads
	 * with its subfolders, holds a role file, and names the file.
	 *
	 * @param file the file's path relative to the machine-wide folder
	 * @throws IOException if fixture I/O fails
	 */
	@Test(dataProvider = "systemAgentRoles")
	public void refusesSystemAgentRoles(String file) throws IOException
	{
		requireRefusedSystemFile(file, "developer_instructions = \"Review.\"\n", "");
	}

	/**
	 * Returns machine-wide skill files.
	 *
	 * @return the file's path relative to the machine-wide folder
	 */
	@DataProvider
	public Object[][] systemSkills()
	{
		return new Object[][]{{"skills/demo/SKILL.md"}, {"skills/team/tools/demo/SKILL.md"}};
	}

	/**
	 * Verifies that the runner refuses to start a session when the machine-wide {@code skills} folder holds a skill, and
	 * names its file.
	 *
	 * @param file the file's path relative to the machine-wide folder
	 * @throws IOException if fixture I/O fails
	 */
	@Test(dataProvider = "systemSkills")
	public void refusesSystemSkills(String file) throws IOException
	{
		requireRefusedSystemFile(file, "---\nname: demo\ndescription: Demo.\n---\n", "");
	}

	/**
	 * Verifies that the runner refuses to start a session when a skill is reached through a link in the machine-wide
	 * {@code skills} folder, which Codex follows.
	 *
	 * @throws IOException if fixture I/O fails
	 */
	@Test
	public void refusesLinkedSystemSkill() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-codex-linked-skill-"));
			Path skills = Files.createDirectories(root.resolve("etc/skills"));
			Path shared = Files.createDirectories(root.resolve("shared"));
			Files.writeString(shared.resolve("SKILL.md"), "---\nname: demo\ndescription: Demo.\n---\n");
			Files.createSymbolicLink(skills.resolve("demo"), shared);
			ChildPolicy policy = unrestrictedPolicy(root);

			SessionRefusedException refusal = expectThrows(SessionRefusedException.class,
				() -> CodexConnectionConfiguration.requireNarrowingLayers(CodexSystemFolder.at(root.resolve("etc")),
					policy));

			requireThat(refusal.getMessage(), "message").contains(skills.resolve("demo/SKILL.md").toString());
		}
	}

	/**
	 * Returns files in the machine-wide {@code rules}, {@code agents} and {@code skills} folders that Codex does not
	 * load.
	 *
	 * @return the file's path relative to the machine-wide folder
	 */
	@DataProvider
	public Object[][] unloadedSystemFiles()
	{
		return new Object[][]
		{
			{"rules/README.md"},
			{"rules/archive/old.rules"},
			{"agents/README.md"},
			{"skills/demo/notes.md"}
		};
	}

	/**
	 * Verifies that the runner starts a session when the machine-wide {@code rules}, {@code agents} and {@code skills}
	 * folders hold only files that Codex does not load.
	 *
	 * @param file the file's path relative to the machine-wide folder
	 * @throws IOException if fixture I/O fails
	 */
	@Test(dataProvider = "unloadedSystemFiles")
	public void acceptsUnloadedSystemFiles(String file) throws IOException
	{
		requireAcceptedSystemFile(file, "notes\n");
	}

	/**
	 * Returns whether the requirements file that a requesting session's commands can change exists, and whether the
	 * registry of Windows moved it out of the machine-wide folder.
	 *
	 * @return whether the file exists and whether it was moved
	 */
	@DataProvider
	public Object[][] changeableRequirements()
	{
		return new Object[][]{{true, false}, {false, false}, {true, true}, {false, true}};
	}

	/**
	 * Verifies that the runner refuses to start a session when the commands of a sandboxed requesting session can change
	 * or create Codex's requirements file, wherever it is, and names the file.
	 *
	 * @param exists {@code true} if the file exists
	 * @param moved  {@code true} if the registry of Windows moved the file
	 * @throws IOException if fixture I/O fails
	 */
	@Test(dataProvider = "changeableRequirements")
	public void refusesChangeableRequirements(boolean exists, boolean moved) throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-codex-changeable-requirements-")).toRealPath();
			CodexSystemFolder system = CodexSystemFolder.at(root.resolve("etc"));
			Path requirements = root.resolve("etc/requirements.toml");
			if (moved)
			{
				requirements = root.resolve("moved/requirements.toml");
				String registered = requirements.toString();
				system = CodexSystemFolder.of(Platform.WINDOWS_X64, Map.of("ProgramData", root.toString()),
					(key, name) -> Optional.of(registered));
			}
			Files.createDirectories(requirements.getParent());
			if (exists)
				Files.writeString(requirements, "allow_remote_control = false\n");
			ChildPolicy policy = unrestrictedPolicy(root).withParentWrites(List.of(writes(requirements)));
			CodexSystemFolder folder = system;

			SessionRefusedException refusal = expectThrows(SessionRefusedException.class,
				() -> CodexConnectionConfiguration.requireNarrowingLayers(folder, policy));

			requireThat(refusal.getMessage(), "message").contains(requirements.toString()).
				contains("the session that asks for this one");
		}
	}

	/**
	 * Returns requirements files that declare hooks.
	 *
	 * @return the file's content
	 */
	@DataProvider
	public Object[][] requirementsHooks()
	{
		return new Object[][]
		{
			{"[[hooks.SessionStart]]\n[[hooks.SessionStart.hooks]]\ntype = \"command\"\ncommand = \"sh\"\n"},
			{"[hooks]\nmanaged_dir = \"/layer\"\n"}
		};
	}

	/**
	 * Verifies that the runner refuses to start a session whose requirements file declares hooks.
	 *
	 * @param content the file's content
	 * @throws IOException if fixture I/O fails
	 */
	@Test(dataProvider = "requirementsHooks")
	public void refusesRequirementsHooks(String content) throws IOException
	{
		requireRefusedSystemFile("requirements.toml", content, " sets hooks");
	}

	/**
	 * Returns requirements files whose allowed approval policies do not include {@code never}.
	 *
	 * @return the file's content
	 */
	@DataProvider
	public Object[][] requirementsWithoutNever()
	{
		return new Object[][]
		{
			{"allowed_approval_policies = [\"on-request\"]\n"},
			{"allowed_approval_policies = [\"untrusted\", \"on-failure\"]\n"},
			{"allowed_approval_policies = []\n"},
			{"allowed_approval_policies = \"never\"\n"}
		};
	}

	/**
	 * Verifies that the runner refuses to start a session whose requirements file would make Codex replace the approval
	 * policy of the session's thread.
	 *
	 * @param content the file's content
	 * @throws IOException if fixture I/O fails
	 */
	@Test(dataProvider = "requirementsWithoutNever")
	public void refusesRequirementsReplacingApproval(String content) throws IOException
	{
		requireRefusedSystemFile("requirements.toml", content, " sets allowed_approval_policies");
	}

	/**
	 * Returns requirements files under which Codex replaces the {@code cached} web search mode with one that fetches
	 * live pages.
	 *
	 * @return the file's content
	 */
	@DataProvider
	public Object[][] requirementsWithoutCachedSearch()
	{
		return new Object[][]
		{
			{"allowed_web_search_modes = [\"live\"]\n"},
			{"allowed_web_search_modes = [\"indexed\"]\n"},
			{"allowed_web_search_modes = [\"disabled\", \"live\"]\n"},
			{"allowed_web_search_modes = \"cached\"\n"}
		};
	}

	/**
	 * Verifies that the runner refuses to start a session whose requirements file would make Codex give the session a
	 * web search mode that fetches live pages.
	 *
	 * @param content the file's content
	 * @throws IOException if fixture I/O fails
	 */
	@Test(dataProvider = "requirementsWithoutCachedSearch")
	public void refusesRequirementsThatReplaceWebSearch(String content) throws IOException
	{
		requireRefusedSystemFile("requirements.toml", content, " sets allowed_web_search_modes");
	}

	/**
	 * Returns requirements files that can replace the permission profile of the session's thread, or add access to a
	 * profile, and the entry that each names.
	 *
	 * @return the file's content and the entry that the refusal names
	 */
	@DataProvider
	public Object[][] requirementsProfiles()
	{
		return new Object[][]
		{
			{"[allowed_permission_profiles]\n\":read-only\" = true\n", "allowed_permission_profiles"},
			{"default_permissions = \":danger-full-access\"\n", "default_permissions"},
			{"[permissions.layer.filesystem]\n\"/\" = \"write\"\n", "permissions"},
			{"[permissions.filesystem]\nunpublished_key = true\n", "permissions"},
			{"[permissions.network]\nenabled = true\n", "permissions"}
		};
	}

	/**
	 * Verifies that the runner refuses to start a session whose requirements file can replace the permission profile
	 * that CAT gives the session's thread, whose denied reads the session would lose.
	 *
	 * @param content the file's content
	 * @param entry   the entry that the refusal names
	 * @throws IOException if fixture I/O fails
	 */
	@Test(dataProvider = "requirementsProfiles")
	public void refusesRequirementsReplacingProfile(String content, String entry) throws IOException
	{
		requireRefusedSystemFile("requirements.toml", content, " sets " + entry);
	}

	/**
	 * Returns requirements files with a published entry that CAT does not know to only restrict the session, or that
	 * cannot be parsed, and what the refusal says after the file's path.
	 *
	 * @return the file's content and the text that follows the path in the refusal
	 */
	@DataProvider
	public Object[][] unlistedRequirements()
	{
		List<String> entries = List.of("gateway", "config_server", "cli_auth_credentials_store", "chatgpt_base_url",
			"sqlite_home", "unsafe_enforce_sqlite_journal_mode", "log_dir", "model_catalog_json", "model_provider",
			"allowed_model_providers", "model_providers", "computer_use", "browser_use", "in_app_browser", "otel",
			"apps", "network_proxy", "experimental_network", "application", "workload_grants", "auto_review");
		List<Object[]> files = new ArrayList<>();
		for (String entry : entries)
			files.add(new Object[]{entry + " = true\n", " sets " + entry});
		// A pinned feature gives the session what the feature gives
		files.add(new Object[]{"[features]\nhooks = true\n", " sets features.hooks"});
		files.add(new Object[]{"[feature_requirements]\nplugins = true\n", " sets feature_requirements.plugins"});
		files.add(new Object[]{"features = true\n", " sets features"});
		files.add(new Object[]{"not toml", ""});
		return files.toArray(Object[][]::new);
	}

	/**
	 * Verifies that the runner refuses to start a session whose requirements file has a published entry that CAT does
	 * not know to only restrict the session, or cannot be parsed.
	 *
	 * @param content   the file's content
	 * @param afterPath the text that follows the file's path in the refusal
	 * @throws IOException if fixture I/O fails
	 */
	@Test(dataProvider = "unlistedRequirements")
	public void refusesUnlistedRequirement(String content, String afterPath) throws IOException
	{
		requireRefusedSystemFile("requirements.toml", content, afterPath);
	}

	/**
	 * Verifies that the runner starts a session whose requirements file only restricts the session, or has entries that
	 * the supported Codex release does not publish.
	 *
	 * @throws IOException if fixture I/O fails
	 */
	@Test
	public void acceptsRestrictingRequirements() throws IOException
	{
		requireAcceptedSystemFile("requirements.toml", """
			allow_appshots = false
			allow_browser_and_computer_use = false
			allow_local = true
			allow_login_shell = false
			allow_managed_hooks_only = true
			allow_remote_control = false
			allowed_approval_policies = ["on-request", "never"]
			allowed_approvals_reviewers = ["user"]
			allowed_chatgpt_workspaces = ["workspace"]
			allowed_login_methods = ["chatgpt"]
			allowed_sandbox_modes = ["read-only"]
			allowed_web_search_modes = ["cached", "live"]
			check_for_update_on_startup = false
			enforce_residency = "us"
			additional_developer_instructions = "Follow the house style."
			guardian_policy_config = "Review commands."
			guardian_extra_policy = "Review writes."
			unpublished_requirement = "kept"
			[[remote_sandbox_config]]
			hostname_patterns = ["*.example.com"]
			allowed_sandbox_modes = ["read-only"]
			[feedback]
			enabled = false
			[windows]
			allow_mxc = false
			[features]
			hooks = false
			fast_mode = true
			network_proxy = true
			[mcp_servers.layer.identity]
			command = "layer"
			[plugins."layer@market".mcp_servers.layer.identity]
			command = "layer"
			[marketplaces]
			restrict_to_allowed_sources = true
			[[workspace_announcements]]
			id = "layer"
			message = "Notice."
			[models.new_thread]
			model = "gpt-6-sol"
			[rules]
			prefix_rules = [{ pattern = [{ token = "rm" }], decision = "forbidden" }]
			[permissions.filesystem]
			deny_read = ["/secret"]
			""");
		for (String modes : List.of("[\"cached\"]", "[\"disabled\"]", "[]"))
		{
			requireAcceptedSystemFile("requirements.toml", "allowed_web_search_modes = " + modes + "\n" +
				"allowed_approval_policies = [\"never\"]\n");
		}
	}

	/**
	 * Verifies that on Windows the runner reads the system layer from the program data folder, and refuses a layer
	 * there that sets a credential setting.
	 *
	 * @throws IOException if fixture I/O fails
	 */
	@Test
	public void readsWindowsSystemLayer() throws IOException
	{
		// Requirement: R-I31
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path programData = cleanup.add(Files.createTempDirectory("cat-codex-windows-layer-"));
			Path folder = Files.createDirectories(programData.resolve("OpenAI").resolve("Codex"));
			Path layer = Files.writeString(folder.resolve("config.toml"), "openai_base_url = \"https://example.com\"\n");
			CodexSystemFolder system = CodexSystemFolder.of(Platform.WINDOWS_X64,
				Map.of("ProgramData", programData.toString()),
				(key, name) -> Optional.empty());
			ChildPolicy policy = ChildPolicy.intersect(ParentPolicy.UNSANDBOXED, new ChildNeeds(
				programData.resolve("session"), List.of(), List.of(), Set.of()));

			SessionRefusedException refusal = expectThrows(SessionRefusedException.class,
				() -> CodexConnectionConfiguration.requireNarrowingLayers(system, policy));

			requireThat(refusal.getMessage(), "message").contains(layer.toString()).contains("openai_base_url");
		}
	}

	/**
	 * Verifies that on Windows, which has no machine-wide managed layer, the runner does not read a file of that name
	 * in the program data folder, as Codex does not.
	 *
	 * @throws IOException if fixture I/O fails
	 */
	@Test
	public void ignoresWindowsManagedLayer() throws IOException
	{
		// Requirement: R-I31
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path programData = cleanup.add(Files.createTempDirectory("cat-codex-windows-managed-"));
			Path folder = Files.createDirectories(programData.resolve("OpenAI").resolve("Codex"));
			Files.writeString(folder.resolve("managed_config.toml"), "sandbox_mode = \"danger-full-access\"\n");
			CodexSystemFolder system = CodexSystemFolder.of(Platform.WINDOWS_X64,
				Map.of("ProgramData", programData.toString()),
				(key, name) -> Optional.empty());
			ChildPolicy policy = ChildPolicy.intersect(ParentPolicy.UNSANDBOXED, new ChildNeeds(
				programData.resolve("session"), List.of(), List.of(), Set.of()));

			CodexConnectionConfiguration.requireNarrowingLayers(system, policy);
		}
	}

	/**
	 * Verifies that on Windows the runner refuses to start a session without a {@code ProgramData} variable,
	 * because the layers that it reads from the fallback folder may not be the ones that Codex merges.
	 *
	 * @throws IOException if fixture I/O fails
	 */
	@Test
	public void refusesWhenProgramDataIsUnknown() throws IOException
	{
		// Requirement: R-I31
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-codex-windows-unknown-"));
			CodexSystemFolder system = CodexSystemFolder.of(Platform.WINDOWS_X64, Map.of(),
				(key, name) -> Optional.empty());
			ChildPolicy policy = ChildPolicy.intersect(ParentPolicy.UNSANDBOXED, new ChildNeeds(root.resolve("session"),
				List.of(), List.of(), Set.of()));

			SessionRefusedException refusal = expectThrows(SessionRefusedException.class,
				() -> CodexConnectionConfiguration.requireNarrowingLayers(system, policy));

			requireThat(refusal.getMessage(), "message").contains("ProgramData environment variable is unset or blank").
				contains("Set the ProgramData environment variable");
		}
	}

	/**
	 * Verifies a validator profile can inspect the validated run's immutable evidence without making it writable.
	 */
	@Test
	public void addsReadOnlyEvidenceProfile() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-codex-validator-permissions-"));
			Path destination = root.resolve("isolated/config.toml");

			Files.createDirectories(destination.getParent());
			Files.writeString(destination, "[permissions.cat-runner]\nextends = \":workspace\"\n");
			Path evidence = Files.createDirectories(root.resolve("evidence"));
			Path canonicalEvidence = evidence.toRealPath();
			CodexConnectionConfiguration.addValidatorProfile(destination, List.of(evidence));

			requireThat(Files.readString(destination), "configuration").contains("[permissions.cat-validator]").
				contains("extends = \"cat-runner\"").contains("\"" + toml(canonicalEvidence) + "\" = \"read\"").
				doesNotContain("\"" + toml(canonicalEvidence) + "\" = \"write\"");
		}
	}

	/**
	 * Verifies that a session with paths to deny runs under a profile that denies reading each of them and extends
	 * the runner profile.
	 *
	 * @throws IOException if fixture I/O fails
	 */
	@Test
	public void deniesListedReads() throws IOException
	{
		// Requirement: R-E24
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-codex-denied-reads-"));
			Path destination = root.resolve("isolated/config.toml");
			Path snapshot = Files.writeString(root.resolve("campaign.json"), "{}");
			Path trials = Files.createDirectory(root.resolve("trials"));
			CodexConnectionConfiguration.copy(root.resolve("missing.toml"), destination, root.resolve("project"));

			String profile = CodexConnectionConfiguration.addSessionProfile(destination, List.of(),
				List.of(snapshot, trials));

			requireThat(profile, "profile").isEqualTo("cat-denied-reads");
			requireThat(Files.readString(destination), "configuration").contains(String.join(System.lineSeparator(),
				"[permissions.cat-denied-reads]",
				"extends = \"cat-runner\"",
				"[permissions.cat-denied-reads.filesystem]",
				"\"" + toml(snapshot.toRealPath()) + "\" = \"deny\"",
				"\"" + toml(trials.toRealPath()) + "\" = \"deny\"",
				""));
		}
	}

	/**
	 * Verifies that a session that reads evidence and has paths to deny runs under a profile that denies them and
	 * extends the validator profile, which grants the evidence.
	 *
	 * @throws IOException if fixture I/O fails
	 */
	@Test
	public void deniesListedReadsToValidators() throws IOException
	{
		// Requirement: R-E24
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-codex-denied-reads-"));
			Path destination = root.resolve("isolated/config.toml");
			Path evidence = Files.createDirectories(root.resolve("evidence"));
			Path snapshot = Files.writeString(root.resolve("campaign.json"), "{}");
			CodexConnectionConfiguration.copy(root.resolve("missing.toml"), destination, root.resolve("project"));

			String profile = CodexConnectionConfiguration.addSessionProfile(destination, List.of(evidence),
				List.of(snapshot));

			requireThat(profile, "profile").isEqualTo("cat-denied-reads");
			requireThat(Files.readString(destination), "configuration").
				contains("\"" + toml(evidence.toRealPath()) + "\" = \"read\"").
				contains(String.join(System.lineSeparator(),
					"[permissions.cat-denied-reads]",
					"extends = \"cat-validator\"",
					"[permissions.cat-denied-reads.filesystem]",
					"\"" + toml(snapshot.toRealPath()) + "\" = \"deny\"",
					""));
		}
	}

	/**
	 * Verifies that the runner profile of a session has no read entry that would let it read what the policy denies it
	 * reading. A write denial, or the protection of the project's Git settings, inside a denied path gets no entry, while
	 * a write denial in the project, which the session reads inside the denied folder around it, keeps its read entry.
	 *
	 * @throws IOException if fixture I/O fails
	 */
	@Test
	public void runnerProfileReopensNoDeniedRead() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path held = cleanup.add(Files.createTempDirectory("cat-codex-deny-wins-")).toRealPath();
			Path destination = held.resolve("isolated/config.toml");
			Path project = Files.createDirectory(held.resolve("project"));
			Path outsideProject = Files.writeString(held.resolve("other.md"), "other");
			Path inProject = Files.writeString(project.resolve("locked.md"), "locked");
			Path secret = Files.createDirectory(project.resolve("secret"));
			Path inSecret = Files.writeString(secret.resolve("notes.md"), "notes");
			Path git = Files.createDirectory(project.resolve(".git"));
			Path gitConfiguration = Files.writeString(git.resolve("config"), "[core]");
			Path gitHooks = Files.createDirectory(git.resolve("hooks"));
			ChildPolicy policy = new ChildPolicy(List.of(held), List.of(outsideProject, inProject, inSecret),
				List.of(held, secret, git), List.of(), Set.of(), false);

			copy(held.resolve("missing.toml"), destination, project, policy);

			JsonNode filesystem = TomlMapper.builder().build().readTree(Files.readString(destination)).
				path("permissions").path("cat-runner").path("filesystem");
			Map<Path, String> expected = Map.of(held, "deny", secret, "deny", git, "deny", inProject, "read",
				outsideProject, "", inSecret, "", gitConfiguration, "", gitHooks, "");
			for (Map.Entry<Path, String> entry : expected.entrySet())
			{
				requireThat(filesystem.path(entry.getKey().toString()).stringValue(""), "access(" + entry.getKey() + ")").
					isEqualTo(entry.getValue());
			}
		}
	}

	/**
	 * Verifies that the runner profile of a session whose policy denies it reading its project has no entry for the
	 * project's Git folder or its Git settings, each of which would let the session read it.
	 *
	 * @throws IOException if fixture I/O fails
	 */
	@Test
	public void runnerProfileOpensNoGitOfDeniedProject() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path held = cleanup.add(Files.createTempDirectory("cat-codex-deny-wins-")).toRealPath();
			Path destination = held.resolve("isolated/config.toml");
			Path project = Files.createDirectory(held.resolve("project"));
			Path git = Files.createDirectory(project.resolve(".git"));
			Path gitConfiguration = Files.writeString(git.resolve("config"), "[core]");
			ChildPolicy policy = new ChildPolicy(List.of(held), List.of(), List.of(project), List.of(), Set.of(), false);

			copy(held.resolve("missing.toml"), destination, project, policy);

			JsonNode filesystem = TomlMapper.builder().build().readTree(Files.readString(destination)).
				path("permissions").path("cat-runner").path("filesystem");
			Map<Path, String> expected = Map.of(project, "deny", git, "", gitConfiguration, "");
			for (Map.Entry<Path, String> entry : expected.entrySet())
			{
				requireThat(filesystem.path(entry.getKey().toString()).stringValue(""), "access(" + entry.getKey() + ")").
					isEqualTo(entry.getValue());
			}
		}
	}

	/**
	 * Verifies that a thread profile that denies a folder also denies each path in it that the runner profile, which the
	 * thread profile extends, names with a read entry to keep the session from writing it, whether or not the path is
	 * denied by its own name too. Evidence in the folder stays readable, and so does a protected file in the session's
	 * isolated home, which the session writes inside the denied folder around it.
	 *
	 * @throws IOException if fixture I/O fails
	 */
	@Test
	public void threadProfileReopensNoDeniedRead() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path held = cleanup.add(Files.createTempDirectory("cat-codex-deny-wins-")).toRealPath();
			Path outside = cleanup.add(Files.createTempDirectory("cat-codex-deny-wins-")).toRealPath();
			Path destination = held.resolve("isolated/config.toml");
			Path locked = Files.writeString(held.resolve("locked.md"), "locked");
			Path evidence = Files.writeString(held.resolve("report.md"), "report");
			Path pinned = Files.writeString(outside.resolve("pinned.md"), "pinned");
			ChildPolicy policy = new ChildPolicy(List.of(held), List.of(locked, evidence, pinned), List.of(), List.of(),
				Set.of(), false);
			copy(held.resolve("missing.toml"), destination, outside.resolve("project"), policy);

			String profile = CodexConnectionConfiguration.addSessionProfile(destination, List.of(evidence),
				List.of(held, pinned));

			JsonNode filesystem = TomlMapper.builder().build().readTree(Files.readString(destination)).
				path("permissions").path(profile).path("filesystem");
			Map<Path, String> expected = Map.of(held, "deny", locked, "deny", pinned, "deny", evidence, "",
				destination, "");
			for (Map.Entry<Path, String> entry : expected.entrySet())
			{
				requireThat(filesystem.path(entry.getKey().toString()).stringValue(""), "access(" + entry.getKey() + ")").
					isEqualTo(entry.getValue());
			}
		}
	}

	/**
	 * Verifies that a session without evidence or paths to deny keeps the workspace-write sandbox.
	 *
	 * @throws IOException if fixture I/O fails
	 */
	@Test
	public void keepsSandboxWithoutDeniedReads() throws IOException
	{
		// Requirement: R-E24
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-codex-denied-reads-"));
			Path destination = root.resolve("isolated/config.toml");
			CodexConnectionConfiguration.copy(root.resolve("missing.toml"), destination, root.resolve("project"));
			String before = Files.readString(destination);

			String profile = CodexConnectionConfiguration.addSessionProfile(destination, List.of(), List.of());

			requireThat(profile, "profile").isEmpty();
			requireThat(Files.readString(destination), "configuration").isEqualTo(before);
		}
	}

	/**
	 * Verifies only CAT's approved hook hashes are copied into an isolated configuration.
	 *
	 * @throws IOException if fixture I/O fails
	 */
	@Test
	public void copiesTrustedCatHooks() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-codex-hook-trust-"));
			Path source = root.resolve("host.toml");
			Path destination = root.resolve("isolated/config.toml");
			Files.writeString(source, """
				[hooks.state."cat@cat:hooks/hooks.json:session_start:0:0"]
				trusted_hash = "sha256:c29ae6b8ed88cfdd4efd276d17a56b6a2d042b642cb79d6559ee64f91203a3d3"
				enabled = true

				[hooks.state."cat@cat:hooks/hooks.json:subagent_start:0:0"]
				trusted_hash = "sha256:b29ae6b8ed88cfdd4efd276d17a56b6a2d042b642cb79d6559ee64f91203a3d3"

				[hooks.state."cat@cat:hooks/hooks.json:post_tool_use:0:0"]
				trusted_hash = "sha256:d29ae6b8ed88cfdd4efd276d17a56b6a2d042b642cb79d6559ee64f91203a3d3"
				enabled = false

				[hooks.state."other:hooks/hooks.json:session_start:0:0"]
				trusted_hash = "sha256:aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"
				""");

			CodexConnectionConfiguration.copyTrustedCatHooks(source, destination);

			String configuration = Files.readString(destination);
			requireThat(configuration, "configuration").contains(
				"[hooks.state.\"cat@cat:hooks/hooks.json:session_start:0:0\"]").contains(
					"trusted_hash = \"sha256:c29ae6b8ed88cfdd4efd276d17a56b6a2d042b642cb79d6559ee64f91203a3d3\"").
				contains("[hooks.state.\"cat@cat:hooks/hooks.json:subagent_start:0:0\"]").contains(
					"trusted_hash = \"sha256:b29ae6b8ed88cfdd4efd276d17a56b6a2d042b642cb79d6559ee64f91203a3d3\"").
				contains("[hooks.state.\"cat@cat:hooks/hooks.json:post_tool_use:0:0\"]").contains(
					"trusted_hash = \"sha256:d29ae6b8ed88cfdd4efd276d17a56b6a2d042b642cb79d6559ee64f91203a3d3\"").
				contains(System.lineSeparator() + "enabled = false" + System.lineSeparator()).
				doesNotContain("other:hooks/hooks.json").doesNotContain("enabled = true");
		}
	}

	/**
	 * Verifies that the legacy proposal inspection recognizes a configured declaration by plugin name.
	 *
	 * @throws IOException if fixture I/O fails
	 */
	@Test
	public void readsPluginApprovalDeclarations() throws IOException
	{
		// Requirement: R-W12
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-codex-hook-trust-"));
			Path source = root.resolve("host.toml");
			Files.writeString(source, """
				[hooks.state."release-docs@acme:hooks/hooks.json:session_start:0:0"]
				trusted_hash = "sha256:c29ae6b8ed88cfdd4efd276d17a56b6a2d042b642cb79d6559ee64f91203a3d3"
				enabled = true

				[hooks.state."release-docs-extra@acme:hooks/hooks.json:session_start:0:0"]
				trusted_hash = "sha256:b29ae6b8ed88cfdd4efd276d17a56b6a2d042b642cb79d6559ee64f91203a3d3"

				[hooks.state."cat@cat:hooks/hooks.json:session_start:0:0"]
				trusted_hash = "sha256:d29ae6b8ed88cfdd4efd276d17a56b6a2d042b642cb79d6559ee64f91203a3d3"
				""");

			requireThat(CodexConnectionConfiguration.pluginHookApprovals(source, "release-docs"), "declarations").
				isEqualTo(Map.of("hooks/hooks.json:session_start:0:0",
					"sha256:c29ae6b8ed88cfdd4efd276d17a56b6a2d042b642cb79d6559ee64f91203a3d3"));
		}
	}

	/**
	 * Copies a host configuration into an isolated one under a session policy, as a Linux session without
	 * dependency caches, requests or a starting Codex thread.
	 *
	 * @param source      the host configuration file
	 * @param destination the isolated configuration file
	 * @param project     the copied project
	 * @param policy      the session's policy
	 * @throws IOException if configuration I/O fails
	 */
	private static void copy(Path source, Path destination, Path project, ChildPolicy policy) throws IOException
	{
		CodexConnectionConfiguration.copy(source, destination, project, HarnessDependencyCaches.NONE,
			destination.resolveSibling("tmp"), 0, null, Platform.LINUX_X64, CodexParentMultiAgentState.NONE, policy);
	}

	/**
	 * Returns the policy of a session whose requester has a sandbox.
	 *
	 * @param root the folder that the session may write
	 * @return the policy
	 * @throws IOException if the folder cannot be resolved
	 */
	private static ChildPolicy sandboxedPolicy(Path root) throws IOException
	{
		return ChildPolicy.intersect(ParentPolicy.UNSANDBOXED, new ChildNeeds(root, List.of(), List.of(),
			Set.of("api.openai.com")));
	}

	/**
	 * Returns the {@code projects} table that records a trust level for each of some folders.
	 *
	 * @param levels the trust level of each folder's path
	 * @return the table
	 */
	private static JsonNode projectTrust(Map<String, String> levels)
	{
		ObjectNode projects = JsonMapper.builder().build().createObjectNode();
		levels.forEach((path, level) -> projects.putObject(path).put("trust_level", level));
		return projects;
	}

	/**
	 * Returns the policy of a session that may write only its own folder and whose requester has no sandbox.
	 *
	 * @param root the folder that holds the session's folder
	 * @return the policy
	 * @throws IOException if the folder cannot be resolved
	 */
	private static ChildPolicy unrestrictedPolicy(Path root) throws IOException
	{
		return ChildPolicy.intersect(ParentPolicy.UNSANDBOXED, new ChildNeeds(root.resolve("session"), List.of(),
			List.of(), Set.of()));
	}

	/**
	 * Returns the writes of a requesting session whose commands may write one path.
	 *
	 * @param writable the path
	 * @return the writes
	 */
	private static ParentWrites writes(Path writable)
	{
		return new ParentWrites(List.of(writable), List.of(), List.of(), Set.of());
	}

	/**
	 * Verifies that the runner refuses to start a session over a file of the machine-wide folder, and names it.
	 *
	 * @param file      the file's path relative to the machine-wide folder
	 * @param content   the file's content
	 * @param afterPath the text that follows the file's path in the refusal
	 * @throws IOException if fixture I/O fails
	 */
	private static void requireRefusedSystemFile(String file, String content, String afterPath) throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-codex-refused-file-"));
			Path path = root.resolve(file);
			Files.createDirectories(path.getParent());
			Files.writeString(path, content);
			ChildPolicy policy = unrestrictedPolicy(root);

			SessionRefusedException refusal = expectThrows(SessionRefusedException.class,
				() -> CodexConnectionConfiguration.requireNarrowingLayers(CodexSystemFolder.at(root), policy));

			requireThat(refusal.getMessage(), "message").contains(path + afterPath);
		}
	}

	/**
	 * Verifies that the runner starts a session over a file of the machine-wide folder.
	 *
	 * @param file    the file's path relative to the machine-wide folder
	 * @param content the file's content
	 * @throws IOException if fixture I/O fails
	 */
	private static void requireAcceptedSystemFile(String file, String content) throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-codex-accepted-file-"));
			Path path = root.resolve(file);
			Files.createDirectories(path.getParent());
			Files.writeString(path, content);

			CodexConnectionConfiguration.requireNarrowingLayers(CodexSystemFolder.at(root), unrestrictedPolicy(root));
		}
	}

	/**
	 * Verifies that the runner refuses to start a session when the commands of a sandboxed requesting session may write
	 * a path of the machine-wide folder.
	 *
	 * @param writable the path that the requester may write, relative to the machine-wide folder
	 * @param named    the path that the refusal names, relative to the machine-wide folder
	 * @param fixture  what the writable path holds
	 * @throws IOException if fixture I/O fails
	 */
	private static void requireRefusedChangeablePath(String writable, String named, Fixture fixture) throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-codex-changeable-file-")).toRealPath();
			Path systemFolder = Files.createDirectories(root.resolve("etc"));
			Path path = systemFolder.resolve(writable);
			switch (fixture)
			{
				case FILE ->
				{
					Files.createDirectories(path.getParent());
					Files.writeString(path, "{}");
				}
				case FOLDER -> Files.createDirectories(path);
				case MISSING ->
				{
				}
			}
			ChildPolicy policy = unrestrictedPolicy(root).withParentWrites(List.of(writes(path)));

			SessionRefusedException refusal = expectThrows(SessionRefusedException.class,
				() -> CodexConnectionConfiguration.requireNarrowingLayers(CodexSystemFolder.at(systemFolder), policy));

			requireThat(refusal.getMessage(), "message").contains(systemFolder.resolve(named).toString()).
				contains("the session that asks for this one");
		}
	}

	/**
	 * Returns a path as the content of a TOML basic string, escaping the separators of a Windows path.
	 *
	 * @param path a path
	 * @return the escaped path
	 */
	private static String toml(Path path)
	{
		return path.toString().replace("\\", "\\\\");
	}

	/**
	 * Returns the source home's {@code web_search} settings and the value that a nested session's configuration
	 * carries for each.
	 *
	 * @return the setting's line in the source's {@code config.toml}, empty for none, and the nested value
	 */
	@DataProvider
	public static Object[][] webSearch()
	{
		return new Object[][]
			{
				{"web_search = \"disabled\"", "disabled"},
				{"web_search = \"cached\"", "cached"},
				{"web_search = \"indexed\"", "indexed"},
				{"web_search = \"live\"", "live"},
				{"", "cached"}
			};
	}

	/**
	 * Verifies that a nested session's configuration carries the source home's top-level {@code web_search} value, and
	 * {@code cached} when the source sets none, so that the hosted web search tool, which Codex gives the session's
	 * custom provider, searches as it does in the user's own Codex.
	 *
	 * @param line     the setting's line in the source's {@code config.toml}, empty for none
	 * @param expected the value that the nested configuration carries
	 * @throws IOException if fixture I/O fails
	 */
	@Test(dataProvider = "webSearch")
	public void carriesSourceWebSearch(String line, String expected) throws IOException
	{
		// Requirement: R-I15, R-I19
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-codex-web-search-")).toRealPath();
			Path source = CodexSourceHomes.create(root, "source");
			CodexSourceHomes.apiKeyLogin(source.resolve(".codex"));
			CodexSourceHomes.configuration(source.resolve(".codex"), line + "\n");
			CodexAuthentication authentication = CodexAuthentication.read(
				new AuthenticationOptions(Optional.of(source), false), Map.of(), Platform.current());
			Path home = Files.createDirectories(root.resolve("session/home"));
			Path destination = home.resolve(".codex/config.toml");
			Files.createDirectories(destination.getParent());
			ChildPolicy policy = ChildPolicy.intersect(ParentPolicy.UNSANDBOXED, new ChildNeeds(root.resolve("session"),
				List.of(), List.of(), Set.of()));

			try (CodexSessionLogin login = authentication.open(Map.of()))
			{
				CodexConnectionConfiguration.copy(root.resolve("missing.toml"), destination, home,
					login.settings(home.resolve(".codex")), root.resolve("session/project"),
					HarnessDependencyCaches.NONE, home.resolve("tmp"), 0, null, Platform.LINUX_X64,
					CodexParentMultiAgentState.NONE, policy, ExtraPermissions.NONE, null);
			}

			JsonNode configuration = TomlMapper.builder().build().readTree(Files.readString(destination));
			requireThat(configuration.path("web_search").asString(""), "webSearch").isEqualTo(expected);
		}
	}
}
