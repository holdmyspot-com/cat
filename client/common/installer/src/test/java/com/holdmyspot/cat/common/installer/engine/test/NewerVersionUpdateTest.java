package com.holdmyspot.cat.common.installer.engine.test;

import static com.holdmyspot.cat.common.installer.trust.test.ReleaseFixtures.testDirectory;
import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static java.nio.file.LinkOption.NOFOLLOW_LINKS;

import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.installer.engine.InstallerCopy;
import com.holdmyspot.cat.common.installer.engine.PermissionRecord;
import com.holdmyspot.cat.common.installer.engine.Preparation;
import com.holdmyspot.cat.common.installer.engine.UpdateEngine;
import com.holdmyspot.cat.common.installer.engine.UpdateResult;
import com.holdmyspot.cat.common.installer.engine.UpdateResult.Result;
import com.holdmyspot.cat.common.installer.trust.TrustException;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Stream;
import org.testng.annotations.Test;

/**
 * Tests that the newer of the two versions runs an update. The installer of a version folder only verifies the
 * release and places a copy of the newer installer outside every folder that the harness manages; the copy runs every
 * step of the update, so a harness that deletes the replaced version's folder while it registers the new one, as
 * Codex does, leaves the runtime that runs the remaining steps intact. The copy's run is CAT's real engine with the
 * copy as the running installer's plugin folder, as the copy's installer runs it.
 */
public final class NewerVersionUpdateTest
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
	public NewerVersionUpdateTest()
	{
	}

	/**
	 * An upgrade by the installer of the replaced version changes nothing itself and hands the update to a copy of the
	 * incoming plugin. The copy runs every step, the data migrations, the startup cache training and the approval of
	 * CAT's hooks included, while the harness deletes the replaced version's folder, and is deleted afterwards.
	 *
	 * @throws IOException    if the fixture cannot be created or inspected
	 * @throws TrustException if the test policy is invalid
	 */
	@Test
	public void upgradeRunsCopyOfIncomingVersion() throws IOException, TrustException
	{
		// Requirement: R-I69
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			EngineFixture fixture = new EngineFixture(cleanup.add(testDirectory("newer-upgrade-")),
				new ReleaseCatalog("1.0", NO_MIGRATION).add("1.3", REGISTRY));
			Path running = fixture.installActive("1.0");
			int refreshesBefore = fixture.integration.hookTrustRefreshes();
			fixture.integration.deletingReplaced();

			try (InstallerCopy copy = handOff(fixture.prepare("v1.3", running)))
			{
				requireThat(copy.tag(), "tag").isEqualTo(Optional.empty());
				requireThat(copy.plugin().startsWith(fixture.installerCopies()), "copyInInstallerState").isTrue();
				requireThat(Files.readString(copy.plugin().resolve("bin/VERSION")).strip(), "copyVersion").
					isEqualTo(Releases.pluginVersion("1.3"));
				requireThat(registered(fixture), "registeredBeforeCopy").isEqualTo(Releases.pluginVersion("1.0"));
				requireThat(fixture.migrations.runs(), "runsBeforeCopy").isEmpty();
				requireThat(fixture.integration.hookTrustRefreshes(), "refreshesBeforeCopy").isEqualTo(refreshesBefore);

				UpdateResult update = fixture.engine().installFrom(copy.plugin(), fixture.request(copy.plugin()));

				requireThat(update.result(), "update").withContext(update.message(), "message").isEqualTo(Result.UPDATED);
				requireThat(Files.exists(running, NOFOLLOW_LINKS), "replacedExists").isFalse();
				requireThat(copy.plugin(), "copyAfterRegistration").isDirectory();
				requireThat(fixture.migrations.runs().stream().map(RecordingMigrations.Run::summary).toList(), "runs").
					isEqualTo(List.of("split.sh 1.0 1.1", "merge.sh 1.1 1.2"));
				requireThat(update.aotCache().isPresent(), "trained").isTrue();
				requireThat(fixture.integration.hookTrustRefreshes(), "refreshes").isEqualTo(refreshesBefore + 1);
			}

			requireThat(entries(fixture.installerCopies()), "copiesLeft").isEmpty();
		}
	}

	/**
	 * A downgrade hands the update to a copy of the active version's folder, which knows the data format that the
	 * downgrade leaves, with the older release's tag; the copy installs the older release and runs every step while
	 * the harness deletes the replaced version's folder.
	 *
	 * @throws IOException    if the fixture cannot be created or inspected
	 * @throws TrustException if the test policy is invalid
	 */
	@Test
	public void downgradeRunsCopyOfActiveVersion() throws IOException, TrustException
	{
		// Requirement: R-I69
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			EngineFixture fixture = new EngineFixture(cleanup.add(testDirectory("newer-downgrade-")),
				new ReleaseCatalog("1.0", NO_MIGRATION).add("1.2", NO_MIGRATION));
			Path active = fixture.installActive("1.2");
			int refreshesBefore = fixture.integration.hookTrustRefreshes();
			fixture.integration.deletingReplaced();

			try (InstallerCopy copy = handOff(fixture.prepare("v1.0", active)))
			{
				requireThat(copy.tag(), "tag").isEqualTo(Optional.of("v1.0"));
				requireThat(copy.plugin().startsWith(fixture.installerCopies()), "copyInInstallerState").isTrue();
				requireThat(Files.readString(copy.plugin().resolve("bin/VERSION")).strip(), "copyVersion").
					isEqualTo(Releases.pluginVersion("1.2"));
				requireThat(registered(fixture), "registeredBeforeCopy").isEqualTo(Releases.pluginVersion("1.2"));

				UpdateResult update = fixture.engine().install(copy.tag().orElseThrow(), fixture.request(copy.plugin()));

				requireThat(update.result(), "update").withContext(update.message(), "message").isEqualTo(Result.UPDATED);
				requireThat(registered(fixture), "registered").isEqualTo(Releases.pluginVersion("1.0"));
				requireThat(Files.exists(active, NOFOLLOW_LINKS), "replacedExists").isFalse();
				requireThat(copy.plugin(), "copyAfterRegistration").isDirectory();
				requireThat(update.aotCache().isPresent(), "trained").isTrue();
				requireThat(fixture.integration.hookTrustRefreshes(), "refreshes").isEqualTo(refreshesBefore + 1);
			}

			requireThat(entries(fixture.installerCopies()), "copiesLeft").isEmpty();
		}
	}

	/**
	 * An update whose copy stops before the harness registers the new version changes nothing that the earlier version
	 * uses: the harness still runs the earlier version from its folder, no data migration ran, the data version did not
	 * change and the harness was not asked to approve CAT's hooks.
	 *
	 * @throws IOException    if the fixture cannot be created or inspected
	 * @throws TrustException if the test policy is invalid
	 */
	@Test
	public void failedRegistrationKeepsEarlierVersion() throws IOException, TrustException
	{
		// Requirement: R-I69
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			EngineFixture fixture = new EngineFixture(cleanup.add(testDirectory("newer-failed-")),
				new ReleaseCatalog("1.0", NO_MIGRATION).add("1.3", REGISTRY));
			Path running = fixture.installActive("1.0");
			Optional<String> dataVersion = fixture.dataVersion();
			int refreshesBefore = fixture.integration.hookTrustRefreshes();
			fixture.integration.deletingReplaced().fail("register");

			UpdateResult update;
			try (InstallerCopy copy = handOff(fixture.prepare("v1.3", running)))
			{
				update = fixture.engine().installFrom(copy.plugin(), fixture.request(copy.plugin()));
			}

			requireThat(update.result(), "update").withContext(update.message(), "message").isEqualTo(Result.FAILED);
			requireThat(running, "running").isDirectory();
			requireThat(registered(fixture), "registered").isEqualTo(Releases.pluginVersion("1.0"));
			requireThat(fixture.migrations.runs(), "runs").isEmpty();
			requireThat(fixture.dataVersion(), "dataVersion").isEqualTo(dataVersion);
			requireThat(fixture.integration.hookTrustRefreshes(), "refreshes").isEqualTo(refreshesBefore);
			requireThat(entries(fixture.installerCopies()), "copiesLeft").isEmpty();
		}
	}

	/**
	 * An install that finds its build active registers nothing, so it runs in place and places no copy.
	 *
	 * @throws IOException    if the fixture cannot be created or inspected
	 * @throws TrustException if the test policy is invalid
	 */
	@Test
	public void upToDateInstallRunsInPlace() throws IOException, TrustException
	{
		// Requirement: R-I69
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			EngineFixture fixture = new EngineFixture(cleanup.add(testDirectory("newer-current-")),
				new ReleaseCatalog("1.2", NO_MIGRATION));
			Path active = fixture.installActive("1.2");

			Preparation preparation = fixture.prepare("v1.2", active);

			requireThat(preparation, "preparation").isInstanceOf(Preparation.Completed.class);
			UpdateResult result = ((Preparation.Completed) preparation).result();
			requireThat(result.result(), "result").withContext(result.message(), "message").
				isEqualTo(Result.UP_TO_DATE);
			requireThat(entries(fixture.installerCopies()), "copies").isEmpty();
		}
	}

	/**
	 * A release whose plugin archive does not match its signed manifest is refused before any copy is placed, so none
	 * of its code runs.
	 *
	 * @throws IOException    if the fixture cannot be created or inspected
	 * @throws TrustException if the test policy is invalid
	 */
	@Test
	public void unverifiedReleaseGetsNoCopy() throws IOException, TrustException
	{
		// Requirement: R-I69
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			EngineFixture fixture = new EngineFixture(cleanup.add(testDirectory("newer-unverified-")),
				new ReleaseCatalog("1.0", NO_MIGRATION));
			fixture.catalog.addDefective("1.1", "digest");
			Path running = fixture.installActive("1.0");

			Preparation preparation = fixture.prepare("v1.1", running);

			requireThat(preparation, "preparation").isInstanceOf(Preparation.Completed.class);
			UpdateResult result = ((Preparation.Completed) preparation).result();
			requireThat(result.result().exitStatus(), "exitStatus").withContext(result.message(), "message").
				isNotEqualTo(0);
			requireThat(entries(fixture.installerCopies()), "copies").isEmpty();
			requireThat(registered(fixture), "registered").isEqualTo(Releases.pluginVersion("1.0"));
		}
	}

	/**
	 * A copy that an installer which stopped left behind is deleted by the next update, and a copy that a running
	 * installer still holds is kept.
	 *
	 * @throws IOException    if the fixture cannot be created or inspected
	 * @throws TrustException if the test policy is invalid
	 */
	@Test
	public void onlyUnheldCopiesAreSwept() throws IOException, TrustException
	{
		// Requirement: R-I69
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			EngineFixture fixture = new EngineFixture(cleanup.add(testDirectory("newer-sweep-")),
				new ReleaseCatalog("1.0", NO_MIGRATION).add("1.2", NO_MIGRATION));
			Path running = fixture.installActive("1.0");
			Path abandoned = Files.createDirectories(fixture.installerCopies().resolve("abandoned/plugin/bin"));
			Files.writeString(abandoned.resolve("VERSION"), Releases.pluginVersion("1.0"));

			try (InstallerCopy held = handOff(fixture.prepare("v1.2", running));
				InstallerCopy next = handOff(fixture.prepare("v1.2", running)))
			{
				requireThat(Files.exists(fixture.installerCopies().resolve("abandoned"), NOFOLLOW_LINKS),
					"abandonedExists").isFalse();
				requireThat(held.plugin(), "held").isDirectory();
				requireThat(next.plugin(), "next").isDirectory();
			}
			requireThat(entries(fixture.installerCopies()), "copiesLeft").isEmpty();
		}
	}

	/**
	 * The installed version's installer completes a handoff from an earlier release. It runs the pending data
	 * migrations, trains the startup cache once while the earlier permission entries are still in effect, and then
	 * replaces those entries.
	 *
	 * @throws IOException    if the fixture cannot be created or inspected
	 * @throws TrustException if the test policy is invalid
	 */
	@Test
	public void installedVersionCompletesOlderUpdate() throws IOException, TrustException
	{
		// Requirement: R-I69, R-I67
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			EngineFixture fixture = new EngineFixture(cleanup.add(testDirectory("newer-older-hand-off-")),
				new ReleaseCatalog("1.3", REGISTRY));
			fixture.integration.denyingWrites();
			Path formerStartup = fixture.root.resolve("former-startup");
			Path currentStartup = fixture.root.resolve("current-startup");
			Path image = fixture.root.resolve("download/plugin");
			UpdateResult initial = fixture.engine().install("v1.3",
				fixture.request(image, List.of(), List.of(formerStartup)));
			requireThat(initial.result(), "initial").withContext(initial.message(), "message").
				isEqualTo(Result.INSTALLED);
			Path installed = fixture.versionFolder("1.3");
			// What an earlier release leaves when the harness deleted its folder while it registered release 1.3
			Files.writeString(fixture.migrationVersion(), "1.0\n");
			Path marker = fixture.data().resolve("state/harness-a/pending-training");
			Files.write(marker, new byte[0]);
			int runsBefore = fixture.migrations.runs().size();
			List<Map<String, List<String>>> entriesAtTraining = new ArrayList<>();
			UpdateEngine engine = fixture.engine(() ->
			{
				entriesAtTraining.add(fixture.integration.installedEntries(fixture.home));
				return false;
			});

			UpdateResult completed = engine.install("v1.3",
				fixture.request(installed, List.of(), List.of(currentStartup)));

			// Replacing the earlier entries added one that the configuration lacked
			requireThat(completed.result(), "completed").withContext(completed.message(), "message").
				isEqualTo(Result.UPDATED);
			requireThat(fixture.migrations.runs().stream().skip(runsBefore).map(RecordingMigrations.Run::summary).
				toList(), "runs").isEqualTo(List.of("split.sh 1.0 1.1", "merge.sh 1.1 1.2"));
			requireThat(completed.aotCache().isPresent(), "trained").isTrue();
			requireThat(Files.exists(marker, NOFOLLOW_LINKS), "markerExists").isFalse();
			String readOnlyEntries = "read-only.json#denied";
			Map<String, List<String>> currentEntries = Map.of(readOnlyEntries, List.of(currentStartup.toString()));
			requireThat(fixture.integration.installedEntries(fixture.home), "installedEntries").
				isEqualTo(currentEntries);
			requireThat(PermissionRecord.read(fixture.permissionRecord()), "recordedEntries").isEqualTo(currentEntries);

			UpdateResult again = engine.install("v1.3",
				fixture.request(installed, List.of(), List.of(currentStartup)));

			requireThat(again.aotCache(), "trainedAgain").isEqualTo(Optional.empty());
			Map<String, List<String>> formerEntries = Map.of(readOnlyEntries, List.of(formerStartup.toString()));
			requireThat(entriesAtTraining, "entriesAtTraining").isEqualTo(List.of(formerEntries));
		}
	}

	/**
	 * Returns the copy that a preparation hands the update to.
	 *
	 * @param preparation the preparation
	 * @return the copy
	 * @throws AssertionError if the preparation completed the install itself
	 */
	private static InstallerCopy handOff(Preparation preparation)
	{
		return switch (preparation)
		{
			case Preparation.HandOff handOff -> handOff.copy();
			case Preparation.Completed completed -> throw new AssertionError("The install did not hand off: " +
				completed.result().result() + " " + completed.result().message());
		};
	}

	/**
	 * Returns the plugin version that the harness registered.
	 *
	 * @param fixture the fixture
	 * @return the version
	 * @throws IOException if the registration cannot be read
	 */
	private static String registered(EngineFixture fixture) throws IOException
	{
		return Files.readString(RecordingIntegration.registeredVersion(fixture.home)).strip();
	}

	/**
	 * Returns the entries of a folder.
	 *
	 * @param folder the folder
	 * @return the entries, or none when the folder does not exist
	 * @throws IOException if the folder cannot be listed
	 */
	private static List<Path> entries(Path folder) throws IOException
	{
		if (!Files.isDirectory(folder, NOFOLLOW_LINKS))
			return List.of();
		try (Stream<Path> children = Files.list(folder))
		{
			return children.toList();
		}
	}
}
