package com.holdmyspot.cat.codex.runner.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static org.testng.Assert.expectThrows;

import com.holdmyspot.cat.claude.layout.ClaudeInstallation;
import com.holdmyspot.cat.codex.policy.test.CodexParentSession;
import com.holdmyspot.cat.codex.installer.CodexIntegration;
import com.holdmyspot.cat.codex.layout.CodexSystemFolder;
import com.holdmyspot.cat.codex.policy.CodexPolicyReader;
import com.holdmyspot.cat.codex.policy.CodexSession;
import com.holdmyspot.cat.codex.policy.CodexSystemFiles;
import com.holdmyspot.cat.codex.runner.CodexServedSession;
import com.holdmyspot.cat.codex.runner.TomlStrings;
import com.holdmyspot.cat.common.FileReplacer;
import com.holdmyspot.cat.common.Platform;
import com.holdmyspot.cat.common.ShellQuoting;
import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.installer.engine.PluginInstall;
import com.holdmyspot.cat.common.runner.launcher.ChildBound;
import com.holdmyspot.cat.common.runner.launcher.ProcessIdentity;
import com.holdmyspot.cat.common.runner.policy.HarnessProcesses;
import com.holdmyspot.cat.common.runner.policy.ParentPolicy;
import com.holdmyspot.cat.common.runner.policy.ProcessDescription;
import com.holdmyspot.cat.common.runner.policy.SessionRefusedException;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.testng.annotations.Test;

/**
 * Tests the advice that a Codex session gets when CAT refuses a Claude Code session because the Codex session's sandbox
 * lets its commands write Claude Code's CAT folders.
 */
public final class MissingClaudeDenialsTest
{
	/**
	 * The process identifier of the session's Codex process.
	 */
	private static final long CODEX_PID = 5151;
	/**
	 * The start of the session's Codex process.
	 */
	private static final String CODEX_START = "0f1e2d3c4b5a69788796a5b4c3d2e1f0t6000000";
	/**
	 * The session's identifier.
	 */
	private static final String SESSION_ID = "01a1a8eb-3d83-7d73-b243-c636c2041ee1";
	/**
	 * The name of a version folder of Claude Code's CAT installation.
	 */
	private static final String VERSION = "1.0+b1345051c3811";

	/**
	 * Creates the test.
	 */
	public MissingClaudeDenialsTest()
	{
	}

	/**
	 * A session whose permission profile, which the user's {@code config.toml} selects, lets its commands write a
	 * version folder of Claude Code's CAT installation hears that CAT requires the denials, why, and that installing
	 * CAT on top of the installed version adds them, from the agent or a terminal. After the install, the session's
	 * sandbox denies the folder.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void explainsReinstallForUserProfile() throws IOException
	{
		// Requirement: R-I80
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = new Fixture(cleanup.add(Files.createTempDirectory("missing-claude-denials")), Map.of());
			fixture.configuration("""
				default_permissions = "dev"
				[permissions.dev]
				extends = ":workspace"
				[permissions.dev.filesystem]
				%s = "write"
				[permissions.dev.network]
				enabled = true
				""".formatted(toml(fixture.home)));
			Path version = fixture.claudeVersion();

			String message = fixture.refusal(List.of(), version);

			ClaudeInstallation claude = fixture.claude();
			requireThat(message, "message").
				contains("the session's sandbox lets its commands write " + version).
				contains("CAT requires this session's sandbox to deny writes to Claude Code's CAT folders: " +
					claude.marketplaceRoot() + ", " + claude.versionFolders() + " and " + claude.dataDirectory() + ".").
				contains("including one that the model writes").
				contains("CAT trusts that plugin and runs it outside this sandbox").
				contains("the permission profile that " + fixture.codexHome.resolve("config.toml") + " selects").
				contains("keeps the paths that you let the sandbox write").
				contains("ask Codex to update CAT").
				contains("`" + fixture.installCommand(List.of()) + "`").
				endsWith("Then start a new session.").
				doesNotContain("Remove " + fixture.home);

			Path locks = fixture.home.resolve(".cat/locks");
			new CodexIntegration().installSandboxEntries(fixture.codexHome, claude, locks,
				new FileReplacer(Platform.current(), () ->
				{
				}, Clock.systemUTC()));
			fixture.bound(List.of()).parentPolicy(Optional.empty(), policies ->
			{
				for (ParentPolicy policy : policies)
					policy.requireTrustedTree(version);
			});
		}
	}

	/**
	 * The install command keeps the homes that the session's environment names, so that it repairs the installations
	 * that the session uses.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void commandKeepsSessionHomes() throws IOException
	{
		// Requirement: R-I80
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("missing-claude-denials")).toRealPath();
			Path codexHome = Files.createDirectories(root.resolve("codex home"));
			Path claudeHome = root.resolve("claude");
			Fixture fixture = new Fixture(root, Map.of("CODEX_HOME", codexHome.toString(), "CLAUDE_CONFIG_DIR",
				claudeHome.toString()));
			fixture.configuration("""
				default_permissions = "dev"
				[permissions.dev.filesystem]
				%s = "write"
				[permissions.dev.network]
				enabled = true
				""".formatted(toml(claudeHome)));

			String message = fixture.refusal(List.of(), fixture.claudeVersion());

			requireThat(message, "message").contains("`" + fixture.installCommand(List.of(
				"CODEX_HOME", codexHome.toString(), "CLAUDE_CONFIG_DIR", claudeHome.toString())) + "`");
		}
	}

	/**
	 * A session that follows {@code sandbox_mode}, whose writable roots cannot deny a path inside them, hears that CAT
	 * adds the denials to a permission profile of CAT's once the user allows install, run in a terminal, to create
	 * it. The agent's install, which cannot ask, would not add them, so the advice does not name it.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void explainsProfileForSandboxMode() throws IOException
	{
		// Requirement: R-I80
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = new Fixture(cleanup.add(Files.createTempDirectory("missing-claude-denials")), Map.of());
			fixture.configuration("""
				sandbox_mode = "workspace-write"
				[sandbox_workspace_write]
				network_access = true
				writable_roots = [%s]
				""".formatted(toml(fixture.home)));

			String message = fixture.refusal(List.of(), fixture.claudeVersion());

			requireThat(message, "message").
				contains("CAT requires this session's sandbox to deny writes to Claude Code's CAT folders").
				contains("cannot deny a path inside them").
				contains("`" + fixture.installCommand(List.of()) + "` in a terminal").
				contains("answer yes").
				endsWith("Then start a new session.").
				doesNotContain("ask Codex to update CAT");
		}
	}

	/**
	 * A session whose sandbox install cannot change, because the selected profile has the user's own entry for one of
	 * the folders or because the session's command line selects the sandbox, hears the profile change that adds the
	 * denials, never an install that would not add them.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void explainsProfileChangeWhereInstallCannot() throws IOException
	{
		// Requirement: R-I80
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = new Fixture(cleanup.add(Files.createTempDirectory("missing-claude-denials")), Map.of());
			ClaudeInstallation claude = fixture.claude();
			Path version = fixture.claudeVersion();
			fixture.configuration("""
				default_permissions = "dev"
				[permissions.dev.filesystem]
				%s = "write"
				%s = "write"
				[permissions.dev.network]
				enabled = true
				""".formatted(toml(fixture.home), toml(claude.versionFolders())));
			String ownEntry = fixture.refusal(List.of(), version);

			fixture.configuration("""
				default_permissions = "dev"
				[permissions.dev.filesystem]
				%s = "write"
				[permissions.dev.network]
				enabled = true
				""".formatted(toml(fixture.home)));
			String commandLine = fixture.refusal(List.of("-c", "sandbox_mode=\"workspace-write\"", "-c",
				"sandbox_workspace_write.writable_roots=[" + toml(fixture.home) + "]", "-c",
				"sandbox_workspace_write.network_access=true"), version);

			for (String message : List.of(ownEntry, commandLine))
			{
				requireThat(message, "message").
					contains("CAT requires this session's sandbox to deny writes to Claude Code's CAT folders").
					contains(toml(claude.marketplaceRoot()) + " = \"read\"").
					contains(toml(claude.versionFolders()) + " = \"read\"").
					contains(toml(claude.dataDirectory()) + " = \"read\"").
					endsWith("Then start a new session.").
					doesNotContain("update CAT").
					doesNotContain("install --harness codex");
			}
		}
	}

	/**
	 * A refusal of a path outside Claude Code's CAT folders keeps the advice to stop granting it.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void keepsAdviceForOtherPaths() throws IOException
	{
		// Requirement: R-I80
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = new Fixture(cleanup.add(Files.createTempDirectory("missing-claude-denials")), Map.of());
			fixture.configuration("""
				default_permissions = "dev"
				[permissions.dev.filesystem]
				%s = "write"
				[permissions.dev.network]
				enabled = true
				""".formatted(toml(fixture.home)));
			Path tools = Files.createDirectories(fixture.home.resolve("tools"));

			String message = fixture.refusal(List.of(), tools);

			requireThat(message, "message").
				endsWith("Remove " + tools + " from the paths that the session's sandbox lets its commands write, " +
					"then start a new session.").
				doesNotContain("CAT requires");
		}
	}

	/**
	 * Writes a path as a TOML basic string.
	 *
	 * @param path the path
	 * @return the string
	 */
	private static String toml(Path path)
	{
		return "\"" + TomlStrings.escape(path.toString()) + "\"";
	}

	/**
	 * A Codex session's home, project and machine-wide folder.
	 */
	private static final class Fixture
	{
		private final Path root;
		private final Path home;
		private final Path codexHome;
		private final Path project;
		private final Path system;
		private final Path slashTmp;
		private final Path plugin;
		private final Map<String, String> environment;

		/**
		 * Creates the folders.
		 *
		 * @param folder    an empty folder
		 * @param variables the session's environment variables besides {@code HOME}
		 * @throws IOException if the folders cannot be created
		 */
		Fixture(Path folder, Map<String, String> variables) throws IOException
		{
			root = folder.toRealPath();
			home = Files.createDirectories(root.resolve("home"));
			Map<String, String> environment = new HashMap<>(variables);
			environment.put(Platform.current().homeVariable(), home.toString());
			this.environment = Map.copyOf(environment);
			codexHome = Files.createDirectories(Path.of(variables.getOrDefault("CODEX_HOME",
				home.resolve(".codex").toString())));
			project = Files.createDirectories(root.resolve("project"));
			Files.createDirectories(project.resolve(".git"));
			system = Files.createDirectories(root.resolve("etc-codex"));
			slashTmp = Files.createDirectories(root.resolve("slash-tmp"));
			plugin = root.resolve("codex-plugin");
		}

		/**
		 * Writes the user's {@code config.toml}.
		 *
		 * @param content the file's content
		 * @throws IOException if the file cannot be written
		 */
		void configuration(String content) throws IOException
		{
			Files.writeString(codexHome.resolve("config.toml"), content);
		}

		/**
		 * Returns Claude Code's CAT installation, as the session's environment locates it.
		 *
		 * @return the installation
		 */
		ClaudeInstallation claude()
		{
			return ClaudeInstallation.fromEnvironment(environment, home);
		}

		/**
		 * Creates a version folder of Claude Code's CAT installation.
		 *
		 * @return the folder
		 * @throws IOException if the folder cannot be created
		 */
		Path claudeVersion() throws IOException
		{
			return Files.createDirectories(claude().versionFolders().resolve(VERSION));
		}

		/**
		 * Returns the terminal command that installs CAT on top of the installed version, as the advice writes it.
		 *
		 * @param variables the names and values of the variables that the command sets, in pairs
		 * @return the command
		 */
		String installCommand(List<String> variables)
		{
			boolean windows = Platform.current().isWindows();
			Path installer = PluginInstall.installer(plugin, windows);
			List<String> words = new ArrayList<>();
			for (int i = 0; i < variables.size(); i += 2)
			{
				if (windows)
				{
					words.add("$env:" + variables.get(i) + " = " + ShellQuoting.powerShellString(variables.get(i + 1)) +
						";");
				}
				else
					words.add(variables.get(i) + "=" + ShellQuoting.posix(variables.get(i + 1)));
			}
			if (windows)
				words.add("& " + ShellQuoting.powerShellString(installer.toString()));
			else
				words.add(ShellQuoting.posix(installer.toString()));
			words.add("install --harness codex");
			return String.join(" ", words);
		}

		/**
		 * Returns the bound of a Claude Code session that this Codex session asks for.
		 *
		 * @param arguments the arguments of the session's Codex process
		 * @return the bound
		 */
		ChildBound bound(List<String> arguments)
		{
			HarnessProcesses processes = pid ->
			{
				if (pid != CODEX_PID)
					return Optional.empty();
				return Optional.of(new ProcessDescription(pid, Optional.of(CODEX_START),
					Optional.of("/usr/lib/codex/bin/codex"), Optional.empty(), Optional.of(arguments)));
			};
			CodexSession session = new CodexSession(List.of(), environment, home, project, Optional.empty(),
				SESSION_ID);
			CodexPolicyReader reader = new CodexPolicyReader(new CodexSystemFiles(CodexSystemFolder.at(system),
				List.of(system.resolve("managed.plist")), slashTmp), CodexParentSession.codexReporting("0.160.0"));
			return new ChildBound(CodexServedSession.policySource(reader, processes,
				new ProcessIdentity(CODEX_PID, CODEX_START), session, plugin, Platform.current()));
		}

		/**
		 * Returns the message with which CAT refuses a Claude Code session whose sources include a path.
		 *
		 * @param arguments the arguments of the session's Codex process
		 * @param source    the path
		 * @return the message
		 */
		String refusal(List<String> arguments, Path source)
		{
			ChildBound bound = bound(arguments);
			SessionRefusedException refused = expectThrows(SessionRefusedException.class, () ->
				bound.parentPolicy(Optional.empty(), policies ->
				{
					for (ParentPolicy policy : policies)
						policy.requireTrustedTree(source);
				}));
			return refused.getMessage();
		}
	}
}
