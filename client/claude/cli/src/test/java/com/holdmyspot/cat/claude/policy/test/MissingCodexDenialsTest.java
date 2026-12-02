package com.holdmyspot.cat.claude.policy.test;

import static com.holdmyspot.cat.claude.policy.test.ClaudeSessionFixture.json;
import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static org.testng.Assert.expectThrows;

import com.holdmyspot.cat.claude.runner.ClaudeRequestServerCli;
import com.holdmyspot.cat.codex.layout.CodexInstallation;
import com.holdmyspot.cat.common.Platform;
import com.holdmyspot.cat.common.ShellQuoting;
import com.holdmyspot.cat.common.runner.launcher.ChildBound;
import com.holdmyspot.cat.common.runner.policy.ParentPolicy;
import com.holdmyspot.cat.common.runner.policy.SessionRefusedException;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.Optional;
import org.testng.annotations.Test;

/**
 * When a Claude Code session's sandbox lets its commands write Codex's CAT folders, which CAT's install denies, the
 * refusal to start a Codex session explains that CAT requires those denials, why, and how to add them again without
 * giving up the user's own write grants. A refusal of any other path keeps the advice to remove it from the paths that
 * the sandbox lets commands write.
 */
public final class MissingCodexDenialsTest
{
	/**
	 * Creates the test.
	 */
	public MissingCodexDenialsTest()
	{
	}

	/**
	 * Verifies that the refusal of a Codex version folder that the whole home's write grant makes writable names Codex's
	 * CAT folders, says why CAT requires the denials, and tells the user to install CAT again on top of the installed
	 * version, from the session or from a terminal, instead of removing the grant.
	 *
	 * @throws IOException if the fixture cannot be written
	 */
	@Test
	public void explainsMissingDenialsOfCodexFolders() throws IOException
	{
		// Requirement: R-I80
		try (ClaudeSessionFixture fixture = new ClaudeSessionFixture())
		{
			CodexInstallation codex = CodexInstallation.fromEnvironment(Map.of(), fixture.home);
			Path version = Files.createDirectories(codex.versionFolders().resolve("1.0+b1345051c3811"));
			fixture.userSettings("""
				{"sandbox": {"enabled": true, "filesystem": {"allowWrite": ["%s"]}}}""".formatted(json(fixture.home)));
			Path plugin = fixture.root.resolve("claude-plugin");

			String message = refusal(fixture, Map.of(), plugin, version, Platform.LINUX_X64);

			requireThat(message, "message").
				contains("the session's sandbox lets its commands write " + version.toRealPath()).
				contains("CAT requires this session's sandbox to deny writes to Codex's CAT folders: " +
					codex.marketplaceRoot() + ", " + codex.versionFolders() + " and " + codex.dataDirectory() + ".").
				contains("including one that the model writes").
				contains("CAT trusts that plugin and runs it outside this sandbox").
				contains("keeps the paths that you let the sandbox write").
				contains("ask Claude to update CAT").
				contains("`" + ShellQuoting.posix(plugin.resolve("bin/installer").toString()) +
					" install --harness claude`").
				endsWith("Then start a new session.").
				doesNotContain("Remove " + fixture.home);
		}
	}

	/**
	 * Verifies that the command for a terminal sets the variables that select Claude Code's and Codex's folders when
	 * the session sets them, so that it repairs the settings and denies the folders that this session uses.
	 *
	 * @throws IOException if the fixture cannot be written
	 */
	@Test
	public void commandKeepsSessionFolders() throws IOException
	{
		// Requirement: R-I80
		try (ClaudeSessionFixture fixture = new ClaudeSessionFixture())
		{
			Path codexHome = fixture.root.resolve("codex home");
			Map<String, String> environment = Map.of("CODEX_HOME", codexHome.toString(), "CLAUDE_CONFIG_DIR",
				fixture.configuration.toString());
			CodexInstallation codex = CodexInstallation.fromEnvironment(environment, fixture.home);
			Path version = Files.createDirectories(codex.versionFolders().resolve("1.0+b1345051c3811"));
			fixture.userSettings("""
				{"sandbox": {"enabled": true, "filesystem": {"allowWrite": ["%s"]}}}""".formatted(json(fixture.root)));
			Path plugin = fixture.root.resolve("claude-plugin");

			String message = refusal(fixture, environment, plugin, version, Platform.LINUX_X64);

			requireThat(message, "message").contains("`CLAUDE_CONFIG_DIR=" +
				ShellQuoting.posix(fixture.configuration.toString()) + " CODEX_HOME=" +
				ShellQuoting.posix(codexHome.toString()) + " " +
				ShellQuoting.posix(plugin.resolve("bin/installer").toString()) + " install --harness claude`");
		}
	}

	/**
	 * Verifies that on Windows, where the user pastes the command into PowerShell, the command sets each variable as
	 * {@code $env:NAME = 'value';} and runs the plugin's {@code installer.ps1} launcher through {@code &}, because
	 * PowerShell reads neither a {@code NAME=value} prefix nor a quoted path at the start of a command as a program to
	 * run, and the plugin holds no launcher without an extension on Windows.
	 *
	 * @throws IOException if the fixture cannot be written
	 */
	@Test
	public void commandIsPowerShellOnWindows() throws IOException
	{
		// Requirement: R-I80
		try (ClaudeSessionFixture fixture = new ClaudeSessionFixture())
		{
			Path codexHome = fixture.root.resolve("codex home");
			Map<String, String> environment = Map.of("CODEX_HOME", codexHome.toString(), "CLAUDE_CONFIG_DIR",
				fixture.configuration.toString());
			CodexInstallation codex = CodexInstallation.fromEnvironment(environment, fixture.home);
			Path version = Files.createDirectories(codex.versionFolders().resolve("1.0+b1345051c3811"));
			fixture.userSettings("""
				{"sandbox": {"enabled": true, "filesystem": {"allowWrite": ["%s"]}}}""".formatted(json(fixture.root)));
			Path plugin = fixture.root.resolve("claude-plugin");

			String message = refusal(fixture, environment, plugin, version, Platform.WINDOWS_X64);

			requireThat(message, "message").contains("`$env:CLAUDE_CONFIG_DIR = '" + fixture.configuration +
				"'; $env:CODEX_HOME = '" + codexHome + "'; & '" + plugin.resolve("bin/installer.ps1") +
				"' install --harness claude`");
		}
	}

	/**
	 * Verifies that the refusal of a path outside Codex's CAT folders keeps the advice to remove it from the paths that
	 * the session's sandbox lets its commands write.
	 *
	 * @throws IOException if the fixture cannot be written
	 */
	@Test
	public void keepsAdviceForOtherPaths() throws IOException
	{
		// Requirement: R-I80
		try (ClaudeSessionFixture fixture = new ClaudeSessionFixture())
		{
			Path tools = Files.createDirectories(fixture.home.resolve("tools")).toRealPath();
			fixture.userSettings("""
				{"sandbox": {"enabled": true, "filesystem": {"allowWrite": ["%s"]}}}""".formatted(json(fixture.home)));

			String message = refusal(fixture, Map.of(), fixture.root.resolve("claude-plugin"), tools,
				Platform.LINUX_X64);

			requireThat(message, "message").
				endsWith("Remove " + tools + " from the paths that the session's sandbox lets its commands write, " +
					"then start a new session.").
				doesNotContain("CAT requires");
		}
	}

	/**
	 * Returns the message of the refusal to trust a path in a session whose environment selects Codex's folders.
	 *
	 * @param fixture     the session
	 * @param environment the session's environment
	 * @param plugin      the version folder of the session's CAT plugin
	 * @param source      the path that CAT trusts
	 * @param platform    the platform that runs the session
	 * @return the message
	 */
	private static String refusal(ClaudeSessionFixture fixture, Map<String, String> environment, Path plugin,
		Path source, Platform platform)
	{
		ChildBound bound = new ChildBound(ClaudeRequestServerCli.policySource(fixture.reader(), fixture::session,
			fixture.root.resolve("transcript.jsonl"), ClaudeRequestServerCli.codexFolderDenials(environment,
				fixture.home, plugin, platform)));
		SessionRefusedException refused = expectThrows(SessionRefusedException.class, () ->
			bound.parentPolicy(Optional.empty(), policies ->
			{
				for (ParentPolicy policy : policies)
					policy.requireTrustedTree(source);
			}));
		return refused.getMessage();
	}
}
