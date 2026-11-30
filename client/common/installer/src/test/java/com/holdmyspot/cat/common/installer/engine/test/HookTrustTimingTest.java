package com.holdmyspot.cat.common.installer.engine.test;

import static com.holdmyspot.cat.common.installer.trust.test.ReleaseFixtures.testDirectory;
import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static java.nio.file.LinkOption.NOFOLLOW_LINKS;

import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.installer.engine.UpdateResult;
import com.holdmyspot.cat.common.installer.engine.UpdateResult.Result;
import com.holdmyspot.cat.common.installer.trust.TrustException;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.testng.annotations.Test;

/**
 * Tests when an install asks the harness for the approval of CAT's hooks, which starts a process of the harness. A
 * Java runtime starts every process through a program in its own folder, so an installer whose version folder the
 * harness deleted while it registered the update cannot start one, and the installer of the version that the update
 * installed asks instead.
 */
public final class HookTrustTimingTest
{
	/**
	 * The migration registry of a release that registers no data migration.
	 */
	private static final String NO_MIGRATION = "# No migration\n";

	/**
	 * Creates the test.
	 */
	public HookTrustTimingTest()
	{
	}

	/**
	 * An update by an installer whose version folder the harness deleted while it registered the update does not ask
	 * the harness for the approval of CAT's hooks, because that installer can no longer start a process, and the
	 * installer of the installed version asks when it finds its version active.
	 *
	 * @throws IOException    if the fixture cannot be created or inspected
	 * @throws TrustException if the test policy is invalid
	 */
	@Test
	public void deletedInstallerLeavesHookTrustToNext() throws IOException, TrustException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			EngineFixture fixture = new EngineFixture(cleanup.add(testDirectory("hook-trust-deleted-")), catalog());
			fixture.integration.deletingReplaced();
			// Stands for the install of 1.0 that the harness ran and that the running installer belongs to
			Path running = fixture.registerExisting(Releases.pluginVersion("1.0"));

			UpdateResult update = fixture.install("v1.2", running);

			requireThat(update.result(), "update").withContext(update.message(), "message").isEqualTo(Result.UPDATED);
			requireThat(Files.exists(running, NOFOLLOW_LINKS), "runningExists").isFalse();
			requireThat(fixture.integration.hookTrustRefreshes(), "refreshesByDeletedInstaller").isEqualTo(0);

			// The run that the installed version's installer makes, from the folder that the harness runs
			UpdateResult installed = fixture.install("v1.2", fixture.versionFolder("1.2"));

			requireThat(installed.result(), "installed").withContext(installed.message(), "message").
				isEqualTo(Result.UP_TO_DATE);
			requireThat(fixture.integration.hookTrustRefreshes(), "refreshesByInstalledVersion").isEqualTo(1);
		}
	}

	/**
	 * An update by an installer whose version folder the harness kept asks the harness for the approval of CAT's
	 * hooks itself.
	 *
	 * @throws IOException    if the fixture cannot be created or inspected
	 * @throws TrustException if the test policy is invalid
	 */
	@Test
	public void keptInstallerAsksForHookTrust() throws IOException, TrustException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			EngineFixture fixture = new EngineFixture(cleanup.add(testDirectory("hook-trust-kept-")), catalog());
			// Stands for the install of 1.0 that the harness ran and that the running installer belongs to
			Path running = fixture.registerExisting(Releases.pluginVersion("1.0"));

			UpdateResult update = fixture.install("v1.2", running);

			requireThat(update.result(), "update").withContext(update.message(), "message").isEqualTo(Result.UPDATED);
			requireThat(running, "running").isDirectory();
			requireThat(fixture.integration.hookTrustRefreshes(), "refreshes").isEqualTo(1);
		}
	}

	/**
	 * An install by an installer that runs from outside the harness home, which no registration deletes, asks the
	 * harness for the approval of CAT's hooks even where the harness deletes the folder of the version that it
	 * replaces.
	 *
	 * @throws IOException    if the fixture cannot be created or inspected
	 * @throws TrustException if the test policy is invalid
	 */
	@Test
	public void downloadedInstallerAsksForHookTrust() throws IOException, TrustException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			EngineFixture fixture = new EngineFixture(cleanup.add(testDirectory("hook-trust-download-")), catalog());
			fixture.integration.deletingReplaced();
			// Stands for the install of 1.0 that the harness ran
			fixture.registerExisting(Releases.pluginVersion("1.0"));
			Path download = Files.createDirectories(fixture.root.resolve("download/plugin"));

			UpdateResult update = fixture.install("v1.2", download);

			requireThat(update.result(), "update").withContext(update.message(), "message").isEqualTo(Result.UPDATED);
			requireThat(fixture.integration.hookTrustRefreshes(), "refreshes").isEqualTo(1);
		}
	}

	/**
	 * Returns the catalog of releases 1.0 and 1.2.
	 *
	 * @return the catalog
	 * @throws IOException if a release cannot be created
	 */
	private static ReleaseCatalog catalog() throws IOException
	{
		return new ReleaseCatalog("1.0", NO_MIGRATION).add("1.2", NO_MIGRATION);
	}
}
