package com.holdmyspot.cat.claude.installer.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static java.nio.file.LinkOption.NOFOLLOW_LINKS;

import com.holdmyspot.cat.claude.installer.Integration;
import com.holdmyspot.cat.claude.layout.ClaudeInstallation;
import com.holdmyspot.cat.common.Platform;
import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.Waiting;
import com.holdmyspot.cat.common.installation.PluginVersion;
import com.holdmyspot.cat.common.installer.engine.FolderRetention;
import com.holdmyspot.cat.common.installer.engine.InstallCompletion;
import com.holdmyspot.cat.common.installer.engine.ReleaseProbe;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.util.List;
import java.util.Optional;
import org.testng.annotations.Test;

/**
 * Tests that an install into Claude Code deletes what an earlier layout of CAT's plugin left in the folder of the
 * version folders, which only the installer writes, and keeps the version folder that the harness runs.
 */
public final class OldLayoutTest
{
	/**
	 * Waits for nothing.
	 */
	private static final Waiting NO_WAIT = interval -> () ->
	{
	};
	/**
	 * Stands for the operating system, which this test does not ask: no program runs.
	 */
	private static final ReleaseProbe NO_PROBE = new ReleaseProbe()
	{
		@Override
		public Optional<String> check(Path versionFolder, PluginVersion version)
		{
			return Optional.empty();
		}

		@Override
		public List<RunningProgram> runningPrograms()
		{
			return List.of();
		}
	};
	/**
	 * The version that the harness runs after the install.
	 */
	private static final PluginVersion ACTIVE = PluginVersion.parse("1.0+bfedcba987654");
	/**
	 * The version that the active one replaced.
	 */
	private static final PluginVersion REPLACED = PluginVersion.parse("1.0+b0123456789ab");

	/**
	 * Creates a test instance.
	 */
	public OldLayoutTest()
	{
	}

	/**
	 * The files and folders that the flat layout put directly in the plugin's folder, before the plugin moved into
	 * version folders, are deleted, together with the replaced version's folder, while the active version's folder stays.
	 *
	 * @throws IOException if the fixture cannot be created or inspected
	 */
	@Test
	public void deletesFlatLayout() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path home = cleanup.add(testDirectory());
			ClaudeInstallation installation = new ClaudeInstallation(home);
			Path active = writeVersionFolder(installation.versionFolder(ACTIVE));
			Path replaced = writeVersionFolder(installation.versionFolder(REPLACED));
			// Stands for the plugin that an install of the flat layout wrote into the plugin's folder itself
			Path plugin = installation.versionFolders();
			Path launchers = Files.createDirectories(plugin.resolve("bin"));
			Files.writeString(launchers.resolve("installer"), "#!/bin/sh\n");
			Path runtime = Files.createDirectories(plugin.resolve("client/bin"));
			Files.writeString(runtime.resolve("java"), "runtime");
			Path manifest = Files.createDirectories(plugin.resolve(".claude-plugin")).resolve("plugin.json");
			Files.writeString(manifest, "{}");
			Path license = Files.writeString(plugin.resolve("LICENSE.txt"), "license");

			FolderRetention retention = complete(installation, active);

			requireThat(retention.warnings(), "warnings").isEmpty();
			for (Path leftover : List.of(launchers, plugin.resolve("client"), manifest.getParent(), license))
				requireThat(Files.exists(leftover, NOFOLLOW_LINKS), leftover.toString()).isFalse();
			requireThat(active.resolve("bin/VERSION"), "active").isRegularFile();
			requireThat(Files.exists(replaced, NOFOLLOW_LINKS), "replaced").isFalse();
		}
	}

	/**
	 * A symbolic link in the plugin's folder is left alone, and what it points to stays.
	 *
	 * @throws IOException if the fixture cannot be created or inspected
	 */
	@Test
	public void leavesLinks() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path home = cleanup.add(testDirectory());
			ClaudeInstallation installation = new ClaudeInstallation(home);
			Path active = writeVersionFolder(installation.versionFolder(ACTIVE));
			writeVersionFolder(installation.versionFolder(REPLACED));
			Path outside = Files.createDirectories(home.resolve("outside"));
			Files.writeString(outside.resolve("keep"), "user file");
			Path link = Files.createSymbolicLink(installation.versionFolders().resolve("linked"), outside);

			FolderRetention retention = complete(installation, active);

			requireThat(retention.warnings(), "warnings").isEmpty();
			requireThat(Files.isSymbolicLink(link), "link").isTrue();
			requireThat(Files.readString(outside.resolve("keep")), "outside").isEqualTo("user file");
		}
	}

	/**
	 * Completes an install of {@link #ACTIVE} by an installer that runs from the
	 * active version's folder.
	 *
	 * @param installation the harness installation
	 * @param running      the folder of the running installer
	 * @return the folders that were left
	 * @throws IOException if the harness lock or the installer's state cannot be used
	 */
	private static FolderRetention complete(ClaudeInstallation installation, Path running) throws IOException
	{
		InstallCompletion completion = new InstallCompletion(new Integration(Platform.current()), installation,
			NO_WAIT, NO_PROBE);
		return completion.completeLocked(ACTIVE, running, Clock.systemUTC(), NO_WAIT);
	}

	/**
	 * Writes a version folder that states its version, as an install of that version leaves it.
	 *
	 * @param folder the folder
	 * @return the folder
	 * @throws IOException if the folder cannot be written
	 */
	private static Path writeVersionFolder(Path folder) throws IOException
	{
		Files.writeString(Files.createDirectories(folder.resolve("bin")).resolve("VERSION"),
			folder.getFileName().toString());
		return folder;
	}

	/**
	 * Creates a directory for one test's harness home.
	 *
	 * @return the directory
	 * @throws IOException if the directory cannot be created
	 */
	private static Path testDirectory() throws IOException
	{
		Path base = Path.of(System.getProperty("cat.installer.test.directory"));
		Files.createDirectories(base);
		return Files.createTempDirectory(base, "old-layout-").toRealPath();
	}
}
