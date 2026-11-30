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
import java.util.List;
import java.util.Optional;
import org.testng.annotations.Test;

/**
 * Tests which installer completes an update. The harness may delete the version folder that the running installer
 * belongs to while it registers the update, as Codex does, and a Java runtime that lost its folder can start no
 * process, which the data migration scripts and the startup cache training need. The installer of the version that the
 * update installed, which the update then runs and which finds its version active, completes what the running
 * installer could not, and a failure before registration leaves the earlier version installed and unchanged.
 */
public final class InstalledVersionCompletionTest
{
	/**
	 * The migration registry of a release that registers no data migration.
	 */
	private static final String NO_MIGRATION = "# No migration\n";
	/**
	 * The migration registry of release 1.3: one migration that release 1.0 already expects, and two that change its
	 * data after 1.0.
	 */
	private static final String REGISTRY = "1.0\tbase.sh\n1.1\tsplit.sh\n1.2\tmerge.sh\n";

	/**
	 * Creates the test.
	 */
	public InstalledVersionCompletionTest()
	{
	}

	/**
	 * An update by an installer whose version folder the harness deleted runs no migration script, and the installer
	 * of the installed version runs the migrations that the earlier release left pending, although the data version
	 * file was absent when the update began.
	 *
	 * @throws IOException    if the fixture cannot be created or inspected
	 * @throws TrustException if the test policy is invalid
	 */
	@Test
	public void deletedInstallerLeavesMigrations() throws IOException, TrustException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			EngineFixture fixture = new EngineFixture(cleanup.add(testDirectory("completion-migrations-")),
				new ReleaseCatalog("1.0", NO_MIGRATION).add("1.3", REGISTRY));
			fixture.integration.deletingReplaced();
			// Stands for the install of 1.0 that the harness ran and that the running installer belongs to
			Path running = fixture.registerExisting(Releases.pluginVersion("1.0"));

			UpdateResult update = fixture.install("v1.3", running);

			requireThat(update.result(), "update").withContext(update.message(), "message").isEqualTo(Result.UPDATED);
			requireThat(Files.exists(running, NOFOLLOW_LINKS), "runningExists").isFalse();
			requireThat(fixture.migrations.runs(), "runsByDeletedInstaller").isEmpty();

			// The run that the installed version's installer makes, from the folder that the harness runs
			UpdateResult installed = fixture.install("v1.3", fixture.versionFolder("1.3"));

			requireThat(installed.result(), "installed").withContext(installed.message(), "message").
				isEqualTo(Result.UP_TO_DATE);
			requireThat(fixture.migrations.runs().stream().map(RecordingMigrations.Run::summary).toList(),
				"runsByInstalledVersion").isEqualTo(List.of("split.sh 1.0 1.1", "merge.sh 1.1 1.2"));
			requireThat(fixture.dataVersion(), "dataVersion").isEqualTo(Optional.of("1.2\n"));
		}
	}

	/**
	 * An update by an installer whose version folder the harness kept runs the migrations itself, and the installer
	 * of the installed version then finds none pending.
	 *
	 * @throws IOException    if the fixture cannot be created or inspected
	 * @throws TrustException if the test policy is invalid
	 */
	@Test
	public void keptInstallerRunsMigrations() throws IOException, TrustException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			EngineFixture fixture = new EngineFixture(cleanup.add(testDirectory("completion-kept-migrations-")),
				new ReleaseCatalog("1.0", NO_MIGRATION).add("1.3", REGISTRY));
			// Stands for the install of 1.0 that the harness ran and that the running installer belongs to
			Path running = fixture.registerExisting(Releases.pluginVersion("1.0"));

			UpdateResult update = fixture.install("v1.3", running);

			requireThat(update.result(), "update").withContext(update.message(), "message").isEqualTo(Result.UPDATED);
			requireThat(running, "running").isDirectory();
			requireThat(fixture.migrations.runs().stream().map(RecordingMigrations.Run::summary).toList(),
				"runsByKeptInstaller").isEqualTo(List.of("split.sh 1.0 1.1", "merge.sh 1.1 1.2"));

			UpdateResult installed = fixture.install("v1.3", fixture.versionFolder("1.3"));

			requireThat(installed.result(), "installed").withContext(installed.message(), "message").
				isEqualTo(Result.UP_TO_DATE);
			requireThat(fixture.migrations.runs(), "runs").size().isEqualTo(2);
		}
	}

	/**
	 * An update by an installer whose version folder the harness deleted trains no startup cache, and the installer
	 * of the installed version trains it once, so that a later run of that installer does not train it again.
	 *
	 * @throws IOException    if the fixture cannot be created or inspected
	 * @throws TrustException if the test policy is invalid
	 */
	@Test
	public void deletedInstallerLeavesTraining() throws IOException, TrustException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			EngineFixture fixture = new EngineFixture(cleanup.add(testDirectory("completion-training-")),
				new ReleaseCatalog("1.0", NO_MIGRATION).add("1.2", NO_MIGRATION));
			fixture.integration.deletingReplaced();
			// Stands for the install of 1.0 that the harness ran and that the running installer belongs to
			Path running = fixture.registerExisting(Releases.pluginVersion("1.0"));

			UpdateResult update = fixture.install("v1.2", running);

			requireThat(update.result(), "update").withContext(update.message(), "message").isEqualTo(Result.UPDATED);
			requireThat(update.aotCache(), "trainedByDeletedInstaller").isEqualTo(Optional.empty());

			// The run that the installed version's installer makes, from the folder that the harness runs
			UpdateResult installed = fixture.install("v1.2", fixture.versionFolder("1.2"));

			requireThat(installed.result(), "installed").withContext(installed.message(), "message").
				isEqualTo(Result.UP_TO_DATE);
			requireThat(installed.aotCache(), "trainedByInstalledVersion").isEqualTo(Optional.of(false));

			UpdateResult again = fixture.install("v1.2", fixture.versionFolder("1.2"));

			requireThat(again.result(), "again").withContext(again.message(), "message").isEqualTo(Result.UP_TO_DATE);
			requireThat(again.aotCache(), "trainedAgain").isEqualTo(Optional.empty());
		}
	}

	/**
	 * An update by an installer whose version folder the harness kept trains the startup cache itself, and the
	 * installer of the installed version does not train it again.
	 *
	 * @throws IOException    if the fixture cannot be created or inspected
	 * @throws TrustException if the test policy is invalid
	 */
	@Test
	public void keptInstallerTrainsStartupCache() throws IOException, TrustException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			EngineFixture fixture = new EngineFixture(cleanup.add(testDirectory("completion-kept-training-")),
				new ReleaseCatalog("1.0", NO_MIGRATION).add("1.2", NO_MIGRATION));
			// Stands for the install of 1.0 that the harness ran and that the running installer belongs to
			Path running = fixture.registerExisting(Releases.pluginVersion("1.0"));

			UpdateResult update = fixture.install("v1.2", running);

			requireThat(update.result(), "update").withContext(update.message(), "message").isEqualTo(Result.UPDATED);
			requireThat(update.aotCache(), "trainedByKeptInstaller").isEqualTo(Optional.of(false));

			UpdateResult installed = fixture.install("v1.2", fixture.versionFolder("1.2"));

			requireThat(installed.aotCache(), "trainedByInstalledVersion").isEqualTo(Optional.empty());
		}
	}

	/**
	 * An update that stops before the harness registers the new version changes nothing that the earlier version
	 * uses: the harness still runs the earlier version from its folder, no data migration ran, and the data version
	 * did not change.
	 *
	 * @throws IOException    if the fixture cannot be created or inspected
	 * @throws TrustException if the test policy is invalid
	 */
	@Test
	public void failedRegistrationKeepsEarlierVersion() throws IOException, TrustException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			EngineFixture fixture = new EngineFixture(cleanup.add(testDirectory("completion-failed-")),
				new ReleaseCatalog("1.0", NO_MIGRATION).add("1.3", REGISTRY));
			fixture.integration.deletingReplaced().fail("register");
			// Stands for the install of 1.0 that the harness ran and that the running installer belongs to
			Path running = fixture.registerExisting(Releases.pluginVersion("1.0"));

			UpdateResult update = fixture.install("v1.3", running);

			requireThat(update.result(), "update").withContext(update.message(), "message").isEqualTo(Result.FAILED);
			requireThat(running, "running").isDirectory();
			requireThat(Files.readString(RecordingIntegration.registeredVersion(fixture.home)).strip(),
				"registeredVersion").isEqualTo(Releases.pluginVersion("1.0"));
			requireThat(fixture.migrations.runs(), "runs").isEmpty();
			requireThat(fixture.dataVersion(), "dataVersion").isEqualTo(Optional.empty());
			requireThat(fixture.integration.calls(), "calls").doesNotContain("installPermissions");
			requireThat(fixture.integration.hookTrustRefreshes(), "hookTrustRefreshes").isEqualTo(0);
		}
	}
}
