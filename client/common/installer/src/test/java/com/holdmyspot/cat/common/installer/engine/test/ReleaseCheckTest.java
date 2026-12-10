package com.holdmyspot.cat.common.installer.engine.test;

import static com.holdmyspot.cat.common.installer.trust.test.ReleaseFixtures.testDirectory;
import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static java.nio.file.LinkOption.NOFOLLOW_LINKS;

import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.installation.PluginVersion;
import com.holdmyspot.cat.common.installer.engine.ReleaseProbe.RunningProgram;
import com.holdmyspot.cat.common.installer.engine.UpdateEngine;
import com.holdmyspot.cat.common.installer.engine.UpdateResult;
import com.holdmyspot.cat.common.installer.engine.UpdateResult.Result;
import com.holdmyspot.cat.common.installer.trust.TrustException;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.testng.annotations.Test;

/**
 * Tests that an install sets the new release up, checks it, and only then deletes the older releases, and that a
 * release that fails its check leaves the earlier release installed and in use with every older release still in place.
 */
public final class ReleaseCheckTest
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
	 * What the probe says when the new release's installer does not start.
	 */
	private static final String UNSTARTABLE = "its installer exited with status 126 and reported: no runtime";

	/**
	 * Creates the test.
	 */
	public ReleaseCheckTest()
	{
	}

	/**
	 * An update checks the release that it installed, by its version folder and plugin version, once, while every
	 * older release's folder is still in place, and then deletes the older releases, including the one that the
	 * update replaced.
	 *
	 * @throws IOException    if the fixture cannot be created or inspected
	 * @throws TrustException if the test policy is invalid
	 */
	@Test
	public void checksNewReleaseBeforeDeletingOlderOnes() throws IOException, TrustException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			EngineFixture fixture = new EngineFixture(cleanup.add(testDirectory("release-check-passes-")), catalog());
			Path replaced = fixture.registerExisting(Releases.pluginVersion("1.0"));
			Path leftBehind = leftBehind(fixture);

			UpdateResult result = fixture.install("v1.1");

			requireThat(result.result(), "result").withContext(result.message(), "message").isEqualTo(Result.UPDATED);
			requireThat(fixture.probe.checks, "checks").size().isEqualTo(1);
			RecordingProbe.Checked checked = fixture.probe.checks.getFirst();
			requireThat(checked.versionFolder(), "versionFolder").isEqualTo(fixture.versionFolder("1.1"));
			requireThat(checked.version(), "version").isEqualTo(PluginVersion.parse(Releases.pluginVersion("1.1")));
			requireThat(checked.beside(), "foldersAtCheck").
				containsAll(Set.of(replaced.getFileName().toString(), leftBehind.getFileName().toString()));
			requireThat(Files.exists(replaced, NOFOLLOW_LINKS), "replaced").isFalse();
			requireThat(Files.exists(leftBehind, NOFOLLOW_LINKS), "leftBehind").isFalse();
			requireThat(fixture.versionFolder("1.1"), "installed").isDirectory();
		}
	}

	/**
	 * An update whose new release fails its check rolls back: the earlier release is installed again and in use, the
	 * new release's folder is gone, and no older release's folder was deleted, whatever its age.
	 *
	 * @throws IOException    if the fixture cannot be created or inspected
	 * @throws TrustException if the test policy is invalid
	 */
	@Test
	public void failedCheckRollsBackAndDeletesNothing() throws IOException, TrustException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			EngineFixture fixture = new EngineFixture(cleanup.add(testDirectory("release-check-fails-")), catalog());
			fixture.integration.maintain(Map.of("settings.json", List.of("active-entry")));
			Path earlier = fixture.installActive("1.0");
			Path leftBehind = leftBehind(fixture);
			fixture.integration.maintain(Map.of("settings.json", List.of("incoming-entry")));
			String record = Files.readString(fixture.permissionRecord());
			fixture.probe.checks.clear();
			fixture.probe.failWith(UNSTARTABLE);

			UpdateResult result = fixture.install("v1.1");

			requireThat(result.result(), "result").withContext(result.message(), "message").isEqualTo(Result.FAILED);
			requireThat(result.message(), "message").contains("CAT " + Releases.pluginVersion("1.1") +
				" failed its check: " + UNSTARTABLE).contains("CAT " + Releases.pluginVersion("1.0") +
				" was restored as it was before the update");
			requireThat(result.version().orElseThrow(), "version").isEqualTo(Releases.pluginVersion("1.0"));
			requireThat(result.consistent(), "consistent").isTrue();
			requireThat(fixture.provider.installed(fixture.home).version().orElseThrow(), "installed").
				isEqualTo(Releases.pluginVersion("1.0"));
			requireThat(Files.exists(fixture.versionFolder("1.1"), NOFOLLOW_LINKS), "newFolder").isFalse();
			requireThat(earlier, "earlier").isDirectory();
			requireThat(leftBehind, "leftBehind").isDirectory();
			requireThat(Files.readString(fixture.permissionRecord()), "record").isEqualTo(record).
				doesNotContain("incoming-entry");
		}
	}

	/**
	 * A caller that keeps what restores the earlier release gets the check and the deletion of the older releases when
	 * it keeps the update, not before: until then the older releases' folders stay.
	 *
	 * @throws IOException    if the fixture cannot be created or inspected
	 * @throws TrustException if the test policy is invalid
	 */
	@Test
	public void keepingTheUpdateChecksAndThenDeletes() throws IOException, TrustException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			EngineFixture fixture = new EngineFixture(cleanup.add(testDirectory("release-check-keep-")), catalog());
			Path replaced = fixture.registerExisting(Releases.pluginVersion("1.0"));
			Path leftBehind = leftBehind(fixture);
			Path image = Files.createDirectories(fixture.root.resolve("download/plugin"));
			UpdateEngine engine = fixture.engine();

			UpdateEngine.Restorable installed = engine.installRestorably("v1.1", fixture.request(image));

			requireThat(installed.outcome().result(), "installed").withContext(installed.outcome().message(),
				"message").isEqualTo(Result.UPDATED);
			requireThat(installed.restorable(), "restorable").isTrue();
			requireThat(fixture.probe.checks, "checksBeforeKeep").isEmpty();
			requireThat(replaced, "replacedBeforeKeep").isDirectory();
			requireThat(leftBehind, "leftBehindBeforeKeep").isDirectory();

			UpdateResult kept = installed.keep(installed.outcome());

			requireThat(kept.result(), "kept").withContext(kept.message(), "message").isEqualTo(Result.UPDATED);
			requireThat(fixture.probe.checks, "checks").size().isEqualTo(1);
			requireThat(fixture.probe.checks.getFirst().beside(), "foldersAtCheck").
				containsAll(Set.of(replaced.getFileName().toString(), leftBehind.getFileName().toString()));
			requireThat(Files.exists(replaced, NOFOLLOW_LINKS), "replaced").isFalse();
			requireThat(Files.exists(leftBehind, NOFOLLOW_LINKS), "leftBehind").isFalse();
			requireThat(fixture.versionFolder("1.1"), "installed").isDirectory();
		}
	}

	/**
	 * A caller that keeps an update whose release fails the check gets the rollback instead: the earlier release is
	 * installed again, the new release's folder is gone, and no older release's folder was deleted.
	 *
	 * @throws IOException    if the fixture cannot be created or inspected
	 * @throws TrustException if the test policy is invalid
	 */
	@Test
	public void keptUpdateFailingCheckRollsBack() throws IOException, TrustException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			EngineFixture fixture = new EngineFixture(cleanup.add(testDirectory("release-check-keep-fails-")),
				catalog());
			Path earlier = fixture.registerExisting(Releases.pluginVersion("1.0"));
			Path leftBehind = leftBehind(fixture);
			Path image = Files.createDirectories(fixture.root.resolve("download/plugin"));
			UpdateEngine.Restorable installed = fixture.engine().installRestorably("v1.1", fixture.request(image));
			fixture.probe.failWith(UNSTARTABLE);

			UpdateResult kept = installed.keep(installed.outcome());

			requireThat(kept.result(), "kept").withContext(kept.message(), "message").isEqualTo(Result.FAILED);
			requireThat(kept.message(), "message").contains("failed its check: " + UNSTARTABLE);
			requireThat(fixture.provider.installed(fixture.home).version().orElseThrow(), "installed").
				isEqualTo(Releases.pluginVersion("1.0"));
			requireThat(Files.exists(fixture.versionFolder("1.1"), NOFOLLOW_LINKS), "newFolder").isFalse();
			requireThat(earlier, "earlier").isDirectory();
			requireThat(leftBehind, "leftBehind").isDirectory();
		}
	}

	/**
	 * An update that deletes the folder of a release whose program still runs reports the program, with the folder and
	 * the process, and still deletes the folder; a program of another folder is not reported.
	 *
	 * @throws IOException    if the fixture cannot be created or inspected
	 * @throws TrustException if the test policy is invalid
	 */
	@Test
	public void reportsProgramsThatRunFromDeletedFolders() throws IOException, TrustException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			EngineFixture fixture = new EngineFixture(cleanup.add(testDirectory("release-check-running-")),
				catalog());
			Path replaced = fixture.registerExisting(Releases.pluginVersion("1.0"));
			fixture.probe.run(new RunningProgram(4242, replaced.resolve("bin/runtime/bin/java")));
			fixture.probe.run(new RunningProgram(77, fixture.root.resolve("elsewhere/bin/java")));

			UpdateResult result = fixture.install("v1.1");

			requireThat(result.result(), "result").withContext(result.message(), "message").isEqualTo(Result.UPDATED);
			requireThat(Files.exists(replaced, NOFOLLOW_LINKS), "replaced").isFalse();
			String warnings = String.join("\n", result.warnings());
			requireThat(warnings, "warnings").contains(replaced.toString()).contains("4242").
				contains(replaced.resolve("bin/runtime/bin/java").toString()).contains("start no new process").
				doesNotContain("elsewhere");
		}
	}

	/**
	 * An update that deletes folders that no running program uses reports no program.
	 *
	 * @throws IOException    if the fixture cannot be created or inspected
	 * @throws TrustException if the test policy is invalid
	 */
	@Test
	public void reportsNothingWhenNoProgramRuns() throws IOException, TrustException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			EngineFixture fixture = new EngineFixture(cleanup.add(testDirectory("release-check-idle-")), catalog());
			fixture.registerExisting(Releases.pluginVersion("1.0"));

			UpdateResult result = fixture.install("v1.1");

			requireThat(result.warnings(), "warnings").isEmpty();
		}
	}

	/**
	 * Returns the catalog of releases 1.0 and 1.1.
	 *
	 * @return the catalog
	 * @throws IOException if a release cannot be created
	 */
	private static ReleaseCatalog catalog() throws IOException
	{
		return new ReleaseCatalog("1.0", NO_MIGRATION).add("1.1", NO_MIGRATION);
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
		Path folder = fixture.versionFolder("1.1").resolveSibling(LEFT_BEHIND);
		Files.writeString(Files.createDirectories(folder.resolve("bin")).resolve("VERSION"), LEFT_BEHIND);
		return folder;
	}
}
