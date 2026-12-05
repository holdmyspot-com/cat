package com.holdmyspot.cat.claude.optimizer.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static java.nio.charset.StandardCharsets.UTF_8;

import com.holdmyspot.cat.claude.installer.Integration;
import com.holdmyspot.cat.claude.optimizer.ClaudeInstalledCopies;
import com.holdmyspot.cat.common.Platform;
import com.holdmyspot.cat.common.ShellQuoting;
import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.runner.RequestServer;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import org.testng.annotations.Test;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * Tests {@link ClaudeInstalledCopies} against a Claude Code configuration laid out as Claude Code lays out an installed
 * CAT: the marketplace version folder that Claude Code runs, and the cache copy that its install records name.
 */
public final class ClaudeInstalledCopiesTest
{
	/**
	 * The JSON mapper.
	 */
	private static final JsonMapper JSON = JsonMapper.builder().build();
	/**
	 * The installed CAT version.
	 */
	private static final String VERSION = "1.0+b1345051c3811";
	/**
	 * The name of the cache copy of {@link #VERSION}, as Claude Code names it.
	 */
	private static final String CACHE_NAME = "1.0-b1345051c3811";

	/**
	 * Creates the test.
	 */
	public ClaudeInstalledCopiesTest()
	{
	}

	/**
	 * Verifies that the installed plugin is the marketplace version folder that Claude Code runs, so that a client in
	 * either copy names the request server that install gives the sandbox exception, which the entry spells as the
	 * shell of the platform quotes the server's path. On Windows, where CAT starts no session inside Claude Code's
	 * sandbox because it cannot read yet what that sandbox lets commands do, install gives the request server no
	 * exception.
	 *
	 * @throws IOException if the fixture cannot be written
	 */
	@Test
	public void installedIsTheCopyClaudeCodeRuns() throws IOException
	{
		// Requirement: R-I11
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path configuration = cleanup.add(Files.createTempDirectory("cat claude config-")).toRealPath();
			Path marketplace = pluginCopy(configuration.resolve("plugins/cat-marketplace/plugins/cat").resolve(VERSION));
			Path cache = pluginCopy(configuration.resolve("plugins/cache/cat/cat").resolve(CACHE_NAME));
			writeRecords(configuration, cache);

			List<Path> installed = ClaudeInstalledCopies.in(configuration).find();
			requireThat(installed, "installed").isEqualTo(List.of(marketplace));

			Platform platform = Platform.current();
			Path server = RequestServer.program(marketplace, platform);
			List<String> excluded = new Integration(platform).
				permissions(Map.of(), marketplace.resolve("bin/installer")).get("settings.json#sandbox.excludedCommands");
			if (platform.isWindows())
				requireThat(String.join("\n", excluded), "excluded").doesNotContain(RequestServer.PROGRAM);
			else
				requireThat(excluded, "excluded").contains(ShellQuoting.posix(server.toString()));
			requireThat(RequestServer.missingServer(marketplace, installed, platform), "fromMarketplace").
				contains(server.toString());
			requireThat(RequestServer.missingServer(cache, installed, platform), "fromCache").
				contains(server.toString());
		}
	}

	/**
	 * Verifies that a recorded copy without a marketplace version folder stays the installed plugin.
	 *
	 * @throws IOException if the fixture cannot be written
	 */
	@Test
	public void recordedCopyStaysWithoutMarketplace() throws IOException
	{
		// Requirement: R-I11
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path configuration = cleanup.add(Files.createTempDirectory("cat-claude-config-")).toRealPath();
			Path cache = pluginCopy(configuration.resolve("plugins/cache/cat/cat").resolve(CACHE_NAME));
			writeRecords(configuration, cache);

			requireThat(ClaudeInstalledCopies.in(configuration).find(), "installed").isEqualTo(List.of(cache));
		}
	}

	/**
	 * Writes a plugin manifest into a folder.
	 *
	 * @param folder the plugin folder
	 * @return {@code folder}
	 * @throws IOException if the manifest cannot be written
	 */
	private static Path pluginCopy(Path folder) throws IOException
	{
		Files.createDirectories(folder.resolve(".claude-plugin"));
		Files.writeString(folder.resolve(".claude-plugin/plugin.json"), "{\"name\": \"cat\"}\n", UTF_8);
		return folder;
	}

	/**
	 * Writes install records that install CAT at one copy, as Claude Code records it.
	 *
	 * @param configuration the Claude Code configuration directory
	 * @param copy          the recorded install path
	 * @throws IOException if the records cannot be written
	 */
	private static void writeRecords(Path configuration, Path copy) throws IOException
	{
		ObjectNode root = JSON.createObjectNode();
		root.put("version", 2);
		ObjectNode entry = root.putObject("plugins").putArray("cat@cat").addObject();
		entry.put("scope", "user");
		entry.put("installPath", copy.toString());
		entry.put("version", VERSION);
		Path records = configuration.resolve("plugins/installed_plugins.json");
		Files.createDirectories(records.getParent());
		Files.writeString(records, JSON.writeValueAsString(root), UTF_8);
	}
}
