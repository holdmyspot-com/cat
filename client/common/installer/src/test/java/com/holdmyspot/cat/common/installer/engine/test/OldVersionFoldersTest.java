package com.holdmyspot.cat.common.installer.engine.test;

import static com.holdmyspot.cat.common.installer.trust.test.ReleaseFixtures.testDirectory;
import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static java.nio.file.LinkOption.NOFOLLOW_LINKS;

import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.installation.PluginVersion;
import com.holdmyspot.cat.common.installer.engine.UpdateResult;
import com.holdmyspot.cat.common.installer.engine.UpdateResult.Result;
import com.holdmyspot.cat.common.installer.trust.TrustException;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.nio.file.attribute.PosixFilePermissions;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import org.testng.annotations.Test;

/**
 * Tests that install deletes the version folders that the harness no longer needs: it keeps the folder of the active
 * version, of the version that the active one replaced and of the running installer, and deletes the others on every
 * install, including one that finds the harness up to date.
 */
public final class OldVersionFoldersTest
{
	/**
	 * The migration registry of a release that registers no data migration.
	 */
	private static final String NO_MIGRATION = "# No migration\n";
	/**
	 * The version of a folder that an earlier install left behind.
	 */
	private static final String LEFT_BEHIND = Releases.pluginVersion("0.9");

	/**
	 * Creates the test.
	 */
	public OldVersionFoldersTest()
	{
	}

	/**
	 * After an update of a harness that has the folders of two earlier versions, the folder of the older version is
	 * deleted, and the folders of the active version and of the version that it replaced stay.
	 *
	 * @throws IOException    if the fixture cannot be created or inspected
	 * @throws TrustException if the test policy is invalid
	 */
	@Test
	public void deletesVersionsBeforePrevious() throws IOException, TrustException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			EngineFixture fixture = new EngineFixture(cleanup.add(testDirectory("old-folders-updates-")), catalog());
			// Stands for the installs of 1.0 and then 1.1, which left the folder of each and a harness that runs 1.1
			Path first = fixture.registerExisting(Releases.pluginVersion("1.0"));
			fixture.registerExisting(Releases.pluginVersion("1.1"));

			UpdateResult result = fixture.install("v1.2");

			requireUpdated(result);
			requireThat(result.message(), "message").isEqualTo("CAT was updated.");
			requireThat(Files.exists(first, NOFOLLOW_LINKS), "first").isFalse();
			requireThat(fixture.versionFolder("1.1"), "previous").isDirectory();
			requireThat(fixture.versionFolder("1.2"), "active").isDirectory();
		}
	}

	/**
	 * An install that finds the harness up to date still deletes a version folder that an earlier install left
	 * behind, keeps the folder of the version that the active one replaced, and leaves alone a folder whose name
	 * names no plugin version.
	 *
	 * @throws IOException    if the fixture cannot be created or inspected
	 * @throws TrustException if the test policy is invalid
	 */
	@Test
	public void upToDateInstallKeepsPrevious() throws IOException, TrustException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			EngineFixture fixture = new EngineFixture(cleanup.add(testDirectory("old-folders-up-to-date-")),
				catalog());
			// Stands for the install of 1.0 that the harness ran before the update
			Path previous = fixture.registerExisting(Releases.pluginVersion("1.0"));
			requireUpdated(fixture.install("v1.1"));
			Path leftBehind = leftBehind(fixture);
			Path local = Files.createDirectories(leftBehind.resolveSibling("local"));
			Files.writeString(local.resolve("file"), "developer copy");

			UpdateResult result = fixture.install("v1.1");

			requireThat(result.result(), "result").withContext(result.message(), "message").
				isEqualTo(Result.UP_TO_DATE);
			requireThat(result.message(), "message").isEqualTo("CAT is up to date.");
			requireThat(Files.exists(leftBehind, NOFOLLOW_LINKS), "leftBehind").isFalse();
			requireThat(previous, "previous").isDirectory();
			requireThat(Files.readString(local.resolve("file")), "local").isEqualTo("developer copy");
		}
	}

	/**
	 * The version that the active one replaced is the one that the harness ran before the last update, whatever the
	 * order of the versions or the age of their folders: after a move back from 1.1 to 1.0 and an update to 1.2, the
	 * folder of 1.0 stays, even though it is the oldest, and the folder of 1.1 is deleted.
	 *
	 * @throws IOException    if the fixture cannot be created or inspected
	 * @throws TrustException if the test policy is invalid
	 */
	@Test
	public void previousIsReplacedVersion() throws IOException, TrustException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			EngineFixture fixture = new EngineFixture(cleanup.add(testDirectory("old-folders-replaced-")), catalog());
			Path later = fixture.registerExisting(Releases.pluginVersion("1.1"));
			requireUpdated(fixture.install("v1.0"));
			Path earlier = fixture.versionFolder("1.0");
			Files.setLastModifiedTime(earlier, FileTime.from(Instant.parse("2000-01-01T00:00:00Z")));

			requireUpdated(fixture.install("v1.2"));

			requireThat(earlier, "replaced").isDirectory();
			requireThat(Files.exists(later, NOFOLLOW_LINKS), "later").isFalse();
		}
	}

	/**
	 * The version folder that the running installer belongs to is never deleted, even when it is neither the active
	 * version's nor the replaced version's; a later install that runs from elsewhere deletes it.
	 *
	 * @throws IOException    if the fixture cannot be created or inspected
	 * @throws TrustException if the test policy is invalid
	 */
	@Test
	public void keepsRunningInstallerFolder() throws IOException, TrustException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			EngineFixture fixture = new EngineFixture(cleanup.add(testDirectory("old-folders-running-")), catalog());
			fixture.registerExisting(Releases.pluginVersion("1.1"));
			// Stands for the folder that an earlier install of 1.0 left, which the running installer belongs to
			Path running = writeVersionFolder(fixture.versionFolder("1.0"), Releases.pluginVersion("1.0"));

			requireUpdated(fixture.install("v1.2", running));
			requireThat(running, "running").isDirectory();

			UpdateResult later = fixture.install("v1.2");
			requireThat(later.result(), "later").withContext(later.message(), "message").isEqualTo(Result.UP_TO_DATE);
			requireThat(Files.exists(running, NOFOLLOW_LINKS), "laterRunning").isFalse();
		}
	}

	/**
	 * When the harness runs the version folder with the greatest name, a move back to an earlier version deletes the
	 * folder of the version that it replaced, whose greater name would make the harness run it instead.
	 *
	 * @throws IOException    if the fixture cannot be created or inspected
	 * @throws TrustException if the test policy is invalid
	 */
	@Test
	public void downgradeDeletesGreaterFolder() throws IOException, TrustException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			EngineFixture fixture = new EngineFixture(cleanup.add(testDirectory("old-folders-downgrade-")), catalog());
			fixture.integration.runningGreatestName();
			// Stands for the install of 1.2 that the harness ran before the move back
			Path later = fixture.registerExisting(Releases.pluginVersion("1.2"));

			UpdateResult result = fixture.install("v1.0");

			requireUpdated(result);
			requireThat(Files.exists(later, NOFOLLOW_LINKS), "later").isFalse();
			requireThat(fixture.versionFolder("1.0"), "active").isDirectory();
			requireThat(result.exitDeletions(), "exitDeletions").isEmpty();
		}
	}

	/**
	 * When the harness runs the version folder with the greatest name, a move back to an earlier version by the
	 * installer of a later version leaves that installer's folder in place while it runs and names it for deletion
	 * once the installer no longer needs its own files.
	 *
	 * @throws IOException    if the fixture cannot be created or inspected
	 * @throws TrustException if the test policy is invalid
	 */
	@Test
	public void downgradeLeavesRunningFolderForExit() throws IOException, TrustException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			EngineFixture fixture = new EngineFixture(cleanup.add(testDirectory("old-folders-downgrade-running-")),
				catalog());
			fixture.integration.runningGreatestName();
			// Stands for the install of 1.2 that the harness ran before the move back, which the running installer
			// belongs to
			Path running = fixture.registerExisting(Releases.pluginVersion("1.2"));

			UpdateResult result = fixture.install("v1.0", running);

			requireUpdated(result);
			requireThat(running, "running").isDirectory();
			requireThat(result.exitDeletions(), "exitDeletions").isEqualTo(List.of(running.toRealPath()));
		}
	}

	/**
	 * A version folder that cannot be deleted, as on Windows while a process has one of its files open, is left in
	 * place, the install still succeeds and says which folder it left, and the next install deletes the folder.
	 *
	 * @throws IOException    if the fixture cannot be created or inspected
	 * @throws TrustException if the test policy is invalid
	 */
	@Test
	public void undeletableFolderIsLeftForLaterInstall() throws IOException, TrustException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			EngineFixture fixture = new EngineFixture(cleanup.add(testDirectory("old-folders-undeletable-")),
				catalog());
			// Stands for the install of 1.1 that the harness ran before the installs below
			fixture.registerExisting(Releases.pluginVersion("1.1"));
			Path leftBehind = leftBehind(fixture);
			Path file = leftBehind.resolve("bin/VERSION");
			UpdateResult result;
			// Stands for a file that a running harness session holds open: the file system refuses to delete it
			protect(file, true);
			try
			{
				result = fixture.install("v1.1");
			}
			finally
			{
				protect(file, false);
			}

			requireThat(result.result(), "result").withContext(result.message(), "message").
				isEqualTo(Result.UP_TO_DATE);
			requireThat(result.message(), "message").isEqualTo("CAT is up to date.");
			requireThat(result.warnings().getFirst(), "warning").startsWith("The old version folder " +
				leftBehind + " could not be deleted").endsWith("; the next install tries again.");
			requireThat(file, "leftBehind").isRegularFile();

			UpdateResult next = fixture.install("v1.1");
			requireThat(next.message(), "nextMessage").isEqualTo("CAT is up to date.");
			requireThat(Files.exists(leftBehind, NOFOLLOW_LINKS), "nextLeftBehind").isFalse();
		}
	}

	/**
	 * Deleting a version folder deletes a symbolic link inside it without deleting what the link points to, and a
	 * symbolic link named like a version folder is neither followed nor deleted.
	 *
	 * @throws IOException    if the fixture cannot be created or inspected
	 * @throws TrustException if the test policy is invalid
	 */
	@Test
	public void linksAreNotFollowed() throws IOException, TrustException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			EngineFixture fixture = new EngineFixture(cleanup.add(testDirectory("old-folders-links-")), catalog());
			fixture.installActive("1.1");
			Path outside = Files.createDirectories(fixture.root.resolve("outside"));
			Files.writeString(outside.resolve("keep"), "user file");
			Path leftBehind = leftBehind(fixture);
			Files.createSymbolicLink(leftBehind.resolve("link"), outside);
			Path linkedVersion = Files.createSymbolicLink(leftBehind.resolveSibling(Releases.pluginVersion("0.8")),
				outside);

			UpdateResult result = fixture.install("v1.1");

			requireThat(result.result(), "result").withContext(result.message(), "message").
				isEqualTo(Result.UP_TO_DATE);
			requireThat(Files.exists(leftBehind, NOFOLLOW_LINKS), "leftBehind").isFalse();
			requireThat(Files.isSymbolicLink(linkedVersion), "linkedVersion").isTrue();
			requireThat(Files.readString(outside.resolve("keep")), "outside").isEqualTo("user file");
		}
	}

	/**
	 * The copies that the harness keeps of the plugin versions in another folder, under other names, are deleted
	 * along with the version folders, except for the active version's and the replaced version's.
	 * <p>
	 * Keeps three physical harness copies through an install so pruning must distinguish obsolete, previous and
	 * active versions in the actual directory layout; a version-list check would not observe deletion.
	 *
	 * @throws IOException    if the fixture cannot be created or inspected
	 * @throws TrustException if the test policy is invalid
	 */
	@Test
	public void deletesHarnessCopies() throws IOException, TrustException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			EngineFixture fixture = new EngineFixture(cleanup.add(testDirectory("old-folders-copies-")), catalog());
			// Stands for the install of 1.1 that the harness ran before the update
			fixture.registerExisting(Releases.pluginVersion("1.1"));
			RecordingIntegration.Layout layout = new RecordingIntegration.Layout(fixture.home);
			List<Path> copies = new ArrayList<>();
			for (String release : List.of("1.0", "1.1", "1.2"))
			{
				// Stands for the copy that the harness made when it installed the version
				Path copy = layout.copy(PluginVersion.parse(Releases.pluginVersion(release)));
				Files.writeString(Files.createDirectories(copy).resolve("VERSION"), release);
				copies.add(copy);
			}

			requireUpdated(fixture.install("v1.2"));

			requireThat(Files.exists(copies.get(0), NOFOLLOW_LINKS), "firstCopy").isFalse();
			requireThat(copies.get(1), "previousCopy").isDirectory();
			requireThat(copies.get(2), "activeCopy").isDirectory();
		}
	}

	/**
	 * Returns the catalog of releases 1.0, 1.1 and 1.2.
	 *
	 * @return the catalog
	 * @throws IOException if a release cannot be created
	 */
	private static ReleaseCatalog catalog() throws IOException
	{
		return new ReleaseCatalog("1.0", NO_MIGRATION).add("1.1", NO_MIGRATION).add("1.2", NO_MIGRATION);
	}

	/**
	 * Requires that an install updated the harness.
	 *
	 * @param result the install's outcome
	 */
	private static void requireUpdated(UpdateResult result)
	{
		requireThat(result.result(), "result").withContext(result.message(), "message").isEqualTo(Result.UPDATED);
	}

	/**
	 * Writes the version folder of a version that an earlier install left behind beside the harness's version folders.
	 *
	 * @param fixture the harness home
	 * @return the folder
	 * @throws IOException if the folder cannot be written
	 */
	private static Path leftBehind(EngineFixture fixture) throws IOException
	{
		return writeVersionFolder(fixture.versionFolder("1.1").resolveSibling(LEFT_BEHIND), LEFT_BEHIND);
	}

	/**
	 * Writes a version folder that states its version, as an install of that version leaves it.
	 *
	 * @param folder  the folder
	 * @param version the full plugin version
	 * @return the folder
	 * @throws IOException if the folder cannot be written
	 */
	private static Path writeVersionFolder(Path folder, String version) throws IOException
	{
		Files.writeString(Files.createDirectories(folder.resolve("bin")).resolve("VERSION"), version);
		return folder;
	}

	/**
	 * Makes a file impossible to delete, or possible again: where the file system has POSIX permissions, its
	 * directory loses or regains the owner's write permission; otherwise, as on Windows, the file gets or loses the
	 * read-only attribute.
	 *
	 * @param file        the file
	 * @param undeletable true to make the file impossible to delete
	 * @throws IOException if the permissions or attributes cannot be changed
	 */
	private static void protect(Path file, boolean undeletable) throws IOException
	{
		Path directory = file.getParent();
		if (directory.getFileSystem().supportedFileAttributeViews().contains("posix"))
		{
			String mode;
			if (undeletable)
				mode = "r-x------";
			else
				mode = "rwx------";
			Files.setPosixFilePermissions(directory, PosixFilePermissions.fromString(mode));
		}
		else
			Files.setAttribute(file, "dos:readonly", undeletable);
	}
}
