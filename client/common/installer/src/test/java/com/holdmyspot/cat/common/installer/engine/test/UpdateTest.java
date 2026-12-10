package com.holdmyspot.cat.common.installer.engine.test;

import static com.holdmyspot.cat.common.installer.trust.test.ReleaseFixtures.testDirectory;
import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.installation.HarnessInstallation;
import com.holdmyspot.cat.common.installation.PluginVersion;
import com.holdmyspot.cat.common.installer.activation.InstalledState;
import com.holdmyspot.cat.common.installer.engine.UpdateResult;
import com.holdmyspot.cat.common.installer.engine.UpdateResult.Result;
import com.holdmyspot.cat.common.installer.trust.TrustException;
import java.io.IOException;
import java.nio.file.AccessDeniedException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.stream.Stream;
import org.testng.annotations.DataProvider;
import org.testng.annotations.Test;

/**
 * Tests that install, once the harness has a CAT version, updates it by asking the harness to install the new
 * version into a new version folder, and that it never changes the version folder that the running installer belongs
 * to.
 */
public final class UpdateTest
{
	/**
	 * The migration registry of a release that registers no data migration.
	 */
	private static final String NO_MIGRATION = "# No migration\n";

	/**
	 * Creates the test.
	 */
	public UpdateTest()
	{
	}

	/**
	 * An update to a new build asks the harness to install that build once, into its own version folder, bound to the
	 * Java runtime in that folder, and leaves the version folder of the active version as it was.
	 *
	 * @throws IOException    if the fixture cannot be created or inspected
	 * @throws TrustException if the test policy is invalid
	 */
	@Test
	public void updateInstallsNewVersionFolder() throws IOException, TrustException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			EngineFixture fixture = new EngineFixture(cleanup.add(testDirectory("update-version-folder-")), catalog());
			Path active = fixture.installActive("1.0");
			Map<String, String> before = Releases.snapshot(active);
			int registrations = fixture.integration.registered().size();

			UpdateResult result = fixture.install("v1.1", active);

			requireThat(result.result(), "result").withContext(result.message(), "message").
				isEqualTo(Result.UPDATED);
			requireThat(result.version(), "version").isEqualTo(Optional.of(Releases.pluginVersion("1.1")));
			requireThat(result.previousVersion(), "previousVersion").
				isEqualTo(Optional.of(Releases.pluginVersion("1.0")));
			List<PluginVersion> registered = fixture.integration.registered();
			requireThat(registered.subList(registrations, registered.size()), "registered").
				isEqualTo(List.of(PluginVersion.parse(Releases.pluginVersion("1.1"))));
			Path updated = fixture.versionFolder("1.1");
			requireThat(Files.readString(updated.resolve("bin/VERSION")), "updatedVersion").
				isEqualTo(Releases.pluginVersion("1.1"));
			requireThat(Files.readString(updated.resolve("bin/runtime-binding")), "binding").
				isEqualTo(updated.resolve("bin/runtime") + "\n");
			requireThat(Releases.snapshot(active), "active").isEqualTo(before);
			InstalledState installed = fixture.provider.installed(fixture.home);
			requireThat(installed.version(), "installed").isEqualTo(Optional.of(Releases.pluginVersion("1.1")));
			requireThat(installed.consistent(), "consistent").isTrue();
		}
	}

	/**
	 * An update replaces the marketplace folder as a whole, so a skill folder that only the earlier release shipped, such
	 * as one that a later release renames, is in neither the marketplace folder nor the new version folder that the
	 * harness runs.
	 *
	 * @throws IOException    if the fixture cannot be created or inspected
	 * @throws TrustException if the test policy is invalid
	 */
	@Test
	public void updateLeavesNoEarlierSkill() throws IOException, TrustException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			EngineFixture fixture = new EngineFixture(cleanup.add(testDirectory("update-earlier-skill-")), catalog());
			Path active = fixture.installActive("1.0");
			Path marketplace = fixture.integration.marketplaceFolder(fixture.home,
				PluginVersion.parse(Releases.pluginVersion("1.0")));
			Path earlierSkill = Files.createDirectories(marketplace.resolve("skills/earlier-skill"));
			Files.writeString(earlierSkill.resolve("SKILL.md"), "---\nname: earlier-skill\n---\n");

			UpdateResult result = fixture.install("v1.1", active);

			requireThat(result.result(), "result").withContext(result.message(), "message").
				isEqualTo(Result.UPDATED);
			Path updated = fixture.versionFolder("1.1");
			requireThat(Files.readString(updated.resolve("bin/VERSION")), "updatedVersion").
				isEqualTo(Releases.pluginVersion("1.1"));
			requireThat(Files.exists(marketplace.resolve("skills/earlier-skill"), LinkOption.NOFOLLOW_LINKS),
				"inMarketplace").isFalse();
			requireThat(Files.exists(updated.resolve("skills/earlier-skill"), LinkOption.NOFOLLOW_LINKS),
				"inVersionFolder").isFalse();
		}
	}

	/**
	 * An update moves, replaces or rewrites no file or directory under the version folder that the running installer
	 * runs from.
	 *
	 * @throws IOException    if the fixture cannot be created or inspected
	 * @throws TrustException if the test policy is invalid
	 */
	@Test
	public void runningImageIsNotMoved() throws IOException, TrustException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			EngineFixture fixture = new EngineFixture(cleanup.add(testDirectory("update-running-image-")), catalog());
			Path active = fixture.installActive("1.0");
			Map<String, String> before = identities(active);

			UpdateResult result = fixture.install("v1.1", active);

			requireThat(result.result(), "result").withContext(result.message(), "message").
				isEqualTo(Result.UPDATED);
			requireThat(identities(active), "identities").isEqualTo(before);
		}
	}

	/**
	 * After an update, the permission entries that install adds name the installer in the new version folder, and the
	 * installation records them.
	 *
	 * @throws IOException    if the fixture cannot be created or inspected
	 * @throws TrustException if the test policy is invalid
	 */
	@Test
	public void entriesNameNewVersionFolder() throws IOException, TrustException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			EngineFixture fixture = new EngineFixture(cleanup.add(testDirectory("update-entries-")), catalog());
			Path active = fixture.installActive("1.0");
			fixture.integration.maintain(Map.of("settings.json", List.of("updated-entry")));

			UpdateResult result = fixture.install("v1.1", active);

			requireThat(result.result(), "result").withContext(result.message(), "message").
				isEqualTo(Result.UPDATED);
			Path installer = fixture.versionFolder("1.1").resolve("bin/installer");
			requireThat(fixture.integration.callsWithSubjects(), "calls").contains("installPermissions " + installer);
			requireThat(Files.readString(fixture.permissionRecord()), "record").contains("updated-entry");
		}
	}

	/**
	 * When the harness fails to install the new version, the harness still reports the active version as consistently
	 * installed, and the permission entries and their record stay as they were.
	 *
	 * @throws IOException    if the fixture cannot be created or inspected
	 * @throws TrustException if the test policy is invalid
	 */
	@Test
	public void failedHarnessInstallLeavesActiveVersion() throws IOException, TrustException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			EngineFixture fixture = new EngineFixture(cleanup.add(testDirectory("update-failed-register-")), catalog());
			fixture.integration.maintain(Map.of("settings.json", List.of("active-entry")));
			Path active = fixture.installActive("1.0");
			String record = Files.readString(fixture.permissionRecord());
			fixture.integration.fail("register");

			UpdateResult result = fixture.install("v1.1", active);

			requireThat(result.result(), "result").withContext(result.message(), "message").
				isEqualTo(Result.FAILED);
			InstalledState installed = fixture.provider.installed(fixture.home);
			requireThat(installed.version(), "installed").isEqualTo(Optional.of(Releases.pluginVersion("1.0")));
			requireThat(installed.consistent(), "consistent").isTrue();
			requireThat(Files.readString(fixture.permissionRecord()), "record").isEqualTo(record);
		}
	}

	/**
	 * A rejected permission preparation leaves the selected version and marketplace unchanged.
	 *
	 * @throws IOException    if the fixture cannot be inspected
	 * @throws TrustException if the policy is invalid
	 */
	@Test
	public void permissionFailurePreventsActivation() throws IOException, TrustException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			EngineFixture fixture = new EngineFixture(cleanup.add(testDirectory("prepare-failure-")), catalog());
			Path active = fixture.installActive("1.0");
			Path marketplace = fixture.integration.marketplaceFolder(fixture.home,
				PluginVersion.parse(Releases.pluginVersion("1.0")));
			Map<String, String> before = Releases.snapshot(marketplace);
			fixture.integration.fail("preparePermissions");

			UpdateResult result = fixture.install("v1.1", active);

			requireThat(result.result(), "result").isEqualTo(Result.FAILED);
			requireThat(fixture.provider.installed(fixture.home).version(), "selectedVersion").
				isEqualTo(Optional.of(Releases.pluginVersion("1.0")));
			requireThat(Releases.snapshot(marketplace), "marketplace").isEqualTo(before);
		}
	}

	/**
	 * A final permission-write failure after registration during an update restores the earlier version, its
	 * permission entries and its ownership record, removing the incoming entries and the new version folder.
	 *
	 * @param denied indicates whether configuration replacement reports access denial
	 * @throws IOException    if the fixture cannot be inspected
	 * @throws TrustException if the policy is invalid
	 */
	@Test(dataProvider = "permissionFailures")
	public void failedUpdateRestoresEarlierPermissions(boolean denied) throws IOException, TrustException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			EngineFixture fixture = new EngineFixture(cleanup.add(testDirectory("rollback-permissions-")), catalog());
			fixture.integration.maintain(Map.of("settings.json", List.of("active-entry")));
			Path active = fixture.installActive("1.0");
			fixture.integration.maintain(Map.of("settings.json", List.of("incoming-entry")));
			fixture.integration.fail("installPermissions");
			Result expected = Result.FAILED;
			if (denied)
			{
				fixture.integration.fail("installPermissions",
					new AccessDeniedException(fixture.permissionRecord().toString()));
				expected = Result.NOT_WRITABLE;
			}

			UpdateResult result = fixture.install("v1.1", active);

			requireThat(result.result(), "result").isEqualTo(expected);
			requireThat(Files.readString(fixture.permissionRecord()), "ownership").contains("active-entry").
				doesNotContain("incoming-entry");
			requireThat(result.version(), "selectedVersion").isEqualTo(Optional.of(Releases.pluginVersion("1.0")));
			requireThat(result.consistent(), "consistent").isTrue();
			requireThat(Files.exists(fixture.versionFolder("1.1")), "newVersionFolder").isFalse();
		}
	}

	/**
	 * A final permission-write failure after activation during a first install (with no earlier version to restore)
	 * keeps its behaviour: it preserves the incoming entries and their ownership record.
	 *
	 * @param denied indicates whether configuration replacement reports access denial
	 * @throws IOException    if the fixture cannot be inspected
	 * @throws TrustException if the policy is invalid
	 */
	@Test(dataProvider = "permissionFailures")
	public void firstInstallKeepsIncomingPermissions(boolean denied) throws IOException, TrustException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			EngineFixture fixture = new EngineFixture(cleanup.add(testDirectory("partial-first-permissions-")),
				catalog());
			fixture.integration.maintain(Map.of("settings.json", List.of("incoming-entry")));
			fixture.integration.fail("installPermissions");
			Result expected = Result.FAILED;
			if (denied)
			{
				fixture.integration.fail("installPermissions",
					new AccessDeniedException(fixture.permissionRecord().toString()));
				expected = Result.NOT_WRITABLE;
			}

			UpdateResult result = fixture.install("v1.1", fixture.root);

			requireThat(result.result(), "result").isEqualTo(expected);
			requireThat(fixture.integration.installedEntries(fixture.home).get("settings.json"), "permissions").
				contains("incoming-entry");
			requireThat(Files.readString(fixture.permissionRecord()), "ownership").contains("incoming-entry");
			requireThat(result.version(), "selectedVersion").isEqualTo(Optional.of(Releases.pluginVersion("1.1")));
			requireThat(result.consistent(), "consistent").isFalse();
		}
	}

	/**
	 * Supplies ordinary I/O failure and access denial after activation.
	 *
	 * @return whether each failure reports access denial
	 */
	@DataProvider
	public Object[][] permissionFailures()
	{
		return new Object[][]{{false}, {true}};
	}

	/**
	 * Status reports an installation as inconsistent when the configuration lacks an entry that keeps sessions from
	 * writing another harness's CAT folders or the shell startup files, without changing anything, and install
	 * restores the entry.
	 *
	 * @throws IOException    if the fixture cannot be inspected
	 * @throws TrustException if the policy is invalid
	 */
	@Test
	public void statusDetectsMissingSandboxEntries() throws IOException, TrustException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			EngineFixture fixture = new EngineFixture(cleanup.add(testDirectory("status-sandbox-")), catalog());
			String denied = fixture.root.resolve("other/plugins/cat").toString();
			fixture.integration.sandboxing(Map.of("sandbox.json#denied", List.of(denied))).denyingWrites();
			HarnessInstallation other = fixture.integration.installation(fixture.root.resolve("other"));
			List<Path> startupFiles = List.of(fixture.root.resolve("user/.bashrc"));
			Path image = fixture.root.resolve("download/plugin");
			UpdateResult installed = fixture.engine().install("v1.0", fixture.request(image, List.of(other),
				startupFiles));
			requireThat(installed.result(), "installed").withContext(installed.message(), "message").
				isEqualTo(Result.INSTALLED);
			requireThat(fixture.status(List.of(other), startupFiles).consistent(), "consistentAfterInstall").isTrue();

			Map<String, List<String>> lost = Map.of("sandbox.json#denied", List.of(denied));
			fixture.integration.loseEntries(fixture.home, lost);
			Map<String, List<String>> before = fixture.integration.installedEntries(fixture.home);

			requireThat(fixture.status(List.of(other), startupFiles).consistent(), "consistentWithoutSandbox").
				isFalse();
			requireThat(fixture.integration.installedEntries(fixture.home), "writtenByStatus").isEqualTo(before);
			UpdateResult repaired = fixture.engine().install("v1.0", fixture.request(image, List.of(other),
				startupFiles));
			requireThat(repaired.result(), "repaired").withContext(repaired.message(), "message").
				isEqualTo(Result.UPDATED);
			requireThat(fixture.status(List.of(other), startupFiles).consistent(), "consistentAfterRepair").isTrue();

			fixture.integration.loseEntries(fixture.home, Map.of("read-only.json#denied",
				List.of(startupFiles.getFirst().toString())));

			requireThat(fixture.status(List.of(other), startupFiles).consistent(), "consistentWithoutStartupFile").
				isFalse();
		}
	}

	/**
	 * Status detects missing maintained permissions even when the selected plugin copies agree.
	 *
	 * @throws IOException    if the fixture cannot be inspected
	 * @throws TrustException if the policy is invalid
	 */
	@Test
	public void statusDetectsMissingPermissions() throws IOException, TrustException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			EngineFixture fixture = new EngineFixture(cleanup.add(testDirectory("status-permissions-")), catalog());
			fixture.installActive("1.0");
			fixture.integration.maintain(Map.of("settings.json", List.of("missing-entry")));

			UpdateResult result = fixture.status();

			requireThat(result.consistent(), "consistent").isFalse();
			UpdateResult repaired = fixture.install("v1.0", fixture.versionFolder("1.0"));
			requireThat(repaired.result(), "repaired").withContext(repaired.message(), "message").
				isEqualTo(Result.UPDATED);
			requireThat(fixture.status().consistent(), "repairedConsistent").isTrue();
		}
	}

	/**
	 * Install refuses to install a version into the version folder that the running installer runs from, which would
	 * replace the running installer's files, and changes nothing.
	 *
	 * @throws IOException    if the fixture cannot be created or inspected
	 * @throws TrustException if the test policy is invalid
	 */
	@Test
	public void refusesVersionFolderOfRunningInstaller() throws IOException, TrustException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			EngineFixture fixture = new EngineFixture(cleanup.add(testDirectory("update-own-folder-")), catalog());
			Path active = fixture.installActive("1.0");
			// The harness no longer reports the active version as consistent, so install repairs it
			Files.writeString(active.resolve("bin/VERSION"), "damaged");
			Map<String, String> before = Releases.snapshot(fixture.home);
			int calls = fixture.integration.calls().size();

			UpdateResult result = fixture.install("v1.0", active);

			requireThat(result.result(), "result").withContext(result.message(), "message").
				isEqualTo(Result.REFUSED);
			requireThat(result.message(), "message").contains(active.toString());
			requireThat(Releases.snapshot(fixture.home), "home").isEqualTo(before);
			requireThat(fixture.integration.calls().size(), "calls").isEqualTo(calls);
		}
	}

	/**
	 * Install from an extracted plugin archive into a harness that has another CAT version updates it like a signed
	 * release: the harness installs the archive's version into its own version folder, and once that version has
	 * passed its check, the replaced version's folder is deleted.
	 *
	 * @throws IOException    if the fixture cannot be created or inspected
	 * @throws TrustException if the test policy is invalid
	 */
	@Test
	public void archiveUpdatesInstalledVersion() throws IOException, TrustException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			EngineFixture fixture = new EngineFixture(cleanup.add(testDirectory("update-archive-")), catalog());
			Path active = fixture.installActive("1.0");
			fixture.probe.checks.clear();
			Path archive = fixture.extract("1.1");

			UpdateResult result = fixture.engine().installFrom(archive, fixture.request(archive));

			requireThat(result.result(), "result").withContext(result.message(), "message").
				isEqualTo(Result.UPDATED);
			requireThat(fixture.provider.installed(fixture.home).version(), "installed").
				isEqualTo(Optional.of(Releases.pluginVersion("1.1")));
			requireThat(Files.readString(fixture.versionFolder("1.1").resolve("bin/VERSION")), "updated").
				isEqualTo(Releases.pluginVersion("1.1"));
			requireThat(fixture.probe.checks, "checks").size().isEqualTo(1);
			requireThat(fixture.probe.checks.getFirst().versionFolder(), "checked").
				isEqualTo(fixture.versionFolder("1.1"));
			requireThat(Files.exists(active, LinkOption.NOFOLLOW_LINKS), "replaced").isFalse();
		}
	}

	/**
	 * Installing an extracted plugin tree with the active version replaces that version's files with the supplied
	 * tree and reports the active version as both the new and previous version. The fixture registers the existing
	 * version directly so this test spends its setup on the local tree and the real installFrom operation it checks.
	 *
	 * @throws IOException    if the fixture cannot be created or inspected
	 * @throws TrustException if the test policy is invalid
	 */
	@Test
	public void localSameVersionReplacesPayload() throws IOException, TrustException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			EngineFixture fixture = new EngineFixture(cleanup.add(testDirectory("update-local-same-version-")),
				new ReleaseCatalog("1.1", NO_MIGRATION));
			Path active = fixture.registerExisting(Releases.pluginVersion("1.1"));
			Path payload = active.resolve("bin/plugin-info");
			Files.writeString(payload, "active payload");
			Path tree = fixture.extract("1.1");
			Files.writeString(tree.resolve("bin/plugin-info"), "supplied payload");

			UpdateResult result = fixture.engine().installFrom(tree, fixture.request(tree));

			requireThat(result.result(), "result").withContext(result.message(), "message").isEqualTo(Result.UPDATED);
			requireThat(result.version(), "version").isEqualTo(Optional.of(Releases.pluginVersion("1.1")));
			requireThat(result.previousVersion(), "previousVersion").
				isEqualTo(Optional.of(Releases.pluginVersion("1.1")));
			requireThat(Files.readString(payload), "installedPayload").isEqualTo("supplied payload");
		}
	}

	/**
	 * Reinstalling the active local version preserves harness data and does not rerun completed data migrations. The
	 * two-version install establishes a completed 1.0-to-1.1 migration before the local reinstall checks that state.
	 *
	 * @throws IOException    if the fixture cannot be created or inspected
	 * @throws TrustException if the test policy is invalid
	 */
	@Test
	public void localSameVersionKeepsData() throws IOException, TrustException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			String registry = "1.1\tsplit.sh\n";
			EngineFixture fixture = new EngineFixture(cleanup.add(testDirectory("update-local-keeps-data-")),
				new ReleaseCatalog("1.0", NO_MIGRATION).add("1.1", registry));
			fixture.installActive("1.0");
			fixture.install("v1.1");
			int completedMigrations = fixture.migrations.runs().size();
			Path marker = Files.writeString(Files.createDirectories(fixture.data()).resolve("local-data"), "preserve");
			Path tree = fixture.extract("1.1");

			UpdateResult result = fixture.engine().installFrom(tree, fixture.request(tree));

			requireThat(result.result(), "result").withContext(result.message(), "message").isEqualTo(Result.UPDATED);
			requireThat(Files.readString(marker), "data").isEqualTo("preserve");
			requireThat(fixture.migrations.runs().size(), "migrationRuns").isEqualTo(completedMigrations);
		}
	}

	/**
	 * Retrying a failed local reinstall of the active version installs the supplied tree after registration succeeds.
	 * Registering the existing version directly keeps setup at the active-version boundary while both real installFrom
	 * attempts exercise the registration failure and retry.
	 *
	 * @throws IOException    if the fixture cannot be created or inspected
	 * @throws TrustException if the test policy is invalid
	 */
	@Test
	public void localSameVersionRetriesFailure() throws IOException, TrustException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			EngineFixture fixture = new EngineFixture(cleanup.add(testDirectory("update-local-retry-")),
				new ReleaseCatalog("1.1", NO_MIGRATION));
			fixture.registerExisting(Releases.pluginVersion("1.1"));
			Path tree = fixture.extract("1.1");
			Files.writeString(tree.resolve("bin/plugin-info"), "supplied payload");
			fixture.integration.fail("register");

			UpdateResult failed = fixture.engine().installFrom(tree, fixture.request(tree));

			requireThat(failed.result(), "failed").withContext(failed.message(), "message").isEqualTo(Result.FAILED);
			fixture.integration.succeed("register");

			UpdateResult retried = fixture.engine().installFrom(tree, fixture.request(tree));

			requireThat(retried.result(), "retried").withContext(retried.message(), "message").isEqualTo(Result.UPDATED);
			requireThat(Files.readString(fixture.versionFolder("1.1").resolve("bin/plugin-info")), "installedPayload").
				isEqualTo("supplied payload");
		}
	}

	/**
	 * Reinstalling a local tree refuses the active version folder when the installer itself runs from that folder.
	 *
	 * @throws IOException    if the fixture cannot be created or inspected
	 * @throws TrustException if the test policy is invalid
	 */
	@Test
	public void localSameVersionRefusesOwnImage() throws IOException, TrustException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			EngineFixture fixture = new EngineFixture(cleanup.add(testDirectory("update-local-own-image-")),
				new ReleaseCatalog("1.1", NO_MIGRATION));
			Path active = fixture.installActive("1.1");
			Path tree = fixture.extract("1.1");
			Map<String, String> before = Releases.snapshot(fixture.home);

			UpdateResult result = fixture.engine().installFrom(tree, fixture.request(active));

			requireThat(result.result(), "result").withContext(result.message(), "message").isEqualTo(Result.REFUSED);
			requireThat(Releases.snapshot(fixture.home), "home").isEqualTo(before);
		}
	}

	/**
	 * Returns signed releases 1.0 and 1.1 of one key, neither of which registers a data migration.
	 *
	 * @return the releases
	 * @throws IOException if creating a release fails
	 */
	private static ReleaseCatalog catalog() throws IOException
	{
		return new ReleaseCatalog("1.0", NO_MIGRATION).add("1.1", NO_MIGRATION);
	}

	/**
	 * Returns the identity of every file and directory under a directory: its file key, modification time and, for a
	 * regular file, its content, so that a moved, replaced or rewritten entry changes the result.
	 *
	 * @param root the directory
	 * @return each entry's relative path mapped to its identity
	 * @throws IOException if the tree cannot be read
	 */
	private static Map<String, String> identities(Path root) throws IOException
	{
		Map<String, String> entries = new TreeMap<>();
		try (Stream<Path> paths = Files.walk(root))
		{
			for (Path path : paths.toList())
			{
				BasicFileAttributes attributes = Files.readAttributes(path, BasicFileAttributes.class,
					LinkOption.NOFOLLOW_LINKS);
				StringBuilder identity = new StringBuilder().append(attributes.fileKey()).append(' ').
					append(attributes.lastModifiedTime());
				if (attributes.isRegularFile())
					identity.append(' ').append(HexFormat.of().formatHex(Files.readAllBytes(path)));
				entries.put(root.relativize(path).toString(), identity.toString());
			}
		}
		return entries;
	}
}
