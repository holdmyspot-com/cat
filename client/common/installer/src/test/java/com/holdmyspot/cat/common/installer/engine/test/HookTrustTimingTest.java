package com.holdmyspot.cat.common.installer.engine.test;

import static com.holdmyspot.cat.common.installer.trust.test.ReleaseFixtures.testDirectory;
import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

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
 * Java runtime starts every process through a program in its own folder, so the installer that runs an install lies
 * outside every folder that the harness deletes while it registers the version, and asks itself.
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
