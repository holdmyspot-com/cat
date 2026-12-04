package com.holdmyspot.cat.common.installer.engine.test;

import static com.holdmyspot.cat.common.installer.trust.test.ReleaseFixtures.testDirectory;
import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.ShellQuoting;
import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.installation.HarnessInstallation;
import com.holdmyspot.cat.common.installer.engine.EnvironmentRecord;
import com.holdmyspot.cat.common.installer.engine.InstallEnvironment;
import com.holdmyspot.cat.common.installer.engine.Preparation;
import com.holdmyspot.cat.common.installer.engine.UpdateResult;
import com.holdmyspot.cat.common.installer.engine.UpdateResult.Result;
import com.holdmyspot.cat.common.installer.trust.TrustException;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.testng.annotations.DataProvider;
import org.testng.annotations.Test;

/**
 * A harness home is installed for one environment at a time: an install, update or repair from another environment
 * than the recorded one changes nothing and says how to fix it, unless the user asks to switch the environment.
 */
public final class EnvironmentTest
{
	/**
	 * The migration registry of a release that registers no data migration.
	 */
	private static final String NO_MIGRATION = "# No migration\n";

	/**
	 * Creates the tests.
	 */
	public EnvironmentTest()
	{
	}

	/**
	 * Returns the releases of the tests.
	 *
	 * @return the releases
	 * @throws IOException if a release cannot be created
	 */
	private static ReleaseCatalog catalog() throws IOException
	{
		return new ReleaseCatalog("1.0", NO_MIGRATION).add("1.1", NO_MIGRATION);
	}

	/**
	 * A first install records the user's home folder and the other harness's home that it used.
	 *
	 * @throws IOException    if the fixture cannot be created or inspected
	 * @throws TrustException if the test policy is invalid
	 */
	@Test
	public void firstInstallRecordsEnvironment() throws IOException, TrustException
	{
		// Requirement: R-I106
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			EngineFixture fixture = new EngineFixture(cleanup.add(testDirectory("environment-record-")), catalog());

			fixture.installActive("1.0");

			Map<String, Path> expected = new LinkedHashMap<>();
			expected.put("HOME", fixture.root.resolve("user"));
			expected.put("HARNESS_B_HOME", fixture.root.resolve("other-home"));
			requireThat(EnvironmentRecord.read(fixture.environmentRecord()), "recorded").
				isEqualTo(Optional.of(expected));
		}
	}

	/**
	 * An install from the recorded environment is not refused, and neither is an update, and the record stays.
	 *
	 * @throws IOException    if the fixture cannot be created or inspected
	 * @throws TrustException if the test policy is invalid
	 */
	@Test
	public void sameEnvironmentIsNotRefused() throws IOException, TrustException
	{
		// Requirement: R-I106
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			EngineFixture fixture = new EngineFixture(cleanup.add(testDirectory("environment-same-")), catalog());
			fixture.installActive("1.0");
			Optional<Map<String, Path>> recorded = EnvironmentRecord.read(fixture.environmentRecord());
			requireThat(recorded, "recorded").isPresent();

			UpdateResult repeated = fixture.install("v1.0");
			UpdateResult updated = fixture.install("v1.1");

			requireThat(repeated.result(), "repeated").withContext(repeated.message(), "message").
				isEqualTo(Result.UP_TO_DATE);
			requireThat(updated.result(), "updated").withContext(updated.message(), "message").
				isEqualTo(Result.UPDATED);
			requireThat(EnvironmentRecord.read(fixture.environmentRecord()), "recordedAfter").isEqualTo(recorded);
		}
	}

	/**
	 * Supplies the environments that differ from the recorded one: another user's home folder, another home of the
	 * other harness, and both.
	 *
	 * @return the user's home folder and the other harness's home of the environment that runs the command
	 */
	@DataProvider
	public Object[][] differentEnvironments()
	{
		return new Object[][]
			{
				{"terminal", "other-home"},
				{"user", "other-terminal-home"},
				{"terminal", "other-terminal-home"}
			};
	}

	/**
	 * An install from another environment changes nothing and returns {@code refused}, whose message names each
	 * recorded and current value, says what the recorded environment's sessions would lose and gives both fixes as
	 * complete commands, and whose paths name the record.
	 *
	 * @param userHome  the folder of the user's home that the environment that runs the command uses
	 * @param otherHome the folder of the other harness's home that it uses
	 * @throws IOException    if the fixture cannot be created or inspected
	 * @throws TrustException if the test policy is invalid
	 */
	@Test(dataProvider = "differentEnvironments")
	public void differentEnvironmentIsRefused(String userHome, String otherHome) throws IOException, TrustException
	{
		// Requirement: R-I106
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			EngineFixture fixture = new EngineFixture(cleanup.add(testDirectory("environment-refused-")), catalog());
			fixture.installActive("1.0");
			Map<String, String> before = Releases.snapshot(fixture.home);
			List<String> calls = fixture.integration.calls();
			InstallEnvironment current = EngineFixture.environment(fixture.root.resolve(userHome),
				fixture.root.resolve(otherHome));

			UpdateResult result = fixture.install("v1.0", current, false);

			requireThat(result.result(), "result").withContext(result.message(), "message").isEqualTo(Result.REFUSED);
			requireThat(result.paths(), "paths").isEqualTo(List.of(fixture.environmentRecord()));
			requireThat(Releases.snapshot(fixture.home), "after").isEqualTo(before);
			requireThat(fixture.integration.calls(), "calls").isEqualTo(calls);
			String recordedUser = fixture.root.resolve("user").toString();
			String recordedOther = fixture.root.resolve("other-home").toString();
			// The fixture's engine writes POSIX commands on every host, and a POSIX shell takes a Windows path only in
			// quotes, because the path holds a backslash and a colon
			String keepUser = ShellQuoting.posix(recordedUser);
			String keepOther = ShellQuoting.posix(recordedOther);
			String expected = "This harness home is installed for a different environment than the one that runs " +
				"this command. The user's home folder (HOME): recorded " + recordedUser + ", current " +
				fixture.root.resolve(userHome) + ". The harness-b home folder (HARNESS_B_HOME): recorded " +
				recordedOther + ", current " + fixture.root.resolve(otherHome) + ". Installing from the current " +
				"environment would replace the entries that sessions started with the recorded values need, so " +
				"those sessions would lose the protection of their startup files and of the other harness's CAT " +
				"folders. To keep the recorded environment, run the same command from it, with the recorded " +
				"values in front of the launcher: `HOME=" + keepUser + " HARNESS_B_HOME=" + keepOther +
				" launcher install --harness harness-a`. To make the current environment the only one that uses " +
				"this harness home, run the same command with --switch-environment: `launcher " +
				"--switch-environment install --harness harness-a`.";
			requireThat(result.message(), "message").isEqualTo(expected);
		}
	}

	/**
	 * On Windows the fix that keeps the recorded environment assigns the recorded values with PowerShell statements
	 * before the launcher.
	 *
	 * @throws IOException    if the fixture cannot be created or inspected
	 * @throws TrustException if the test policy is invalid
	 */
	@Test
	public void windowsFixUsesPowerShellAssignments() throws IOException, TrustException
	{
		// Requirement: R-I106
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			EngineFixture fixture = new EngineFixture(cleanup.add(testDirectory("environment-windows-")), catalog());
			fixture.installActive("1.0");
			InstallEnvironment current = EngineFixture.environment(fixture.root.resolve("terminal"),
				fixture.root.resolve("other-home"));

			UpdateResult result = fixture.windowsEngine().install("v1.0",
				fixture.request(fixture.root.resolve("download/plugin"), current, false));

			requireThat(result.result(), "result").withContext(result.message(), "message").isEqualTo(Result.REFUSED);
			requireThat(result.message(), "message").
				contains("`$env:HOME = '" + fixture.root.resolve("user") + "'; $env:HARNESS_B_HOME = '" +
					fixture.root.resolve("other-home") + "'; launcher install --harness harness-a`").
				doesNotContain("HOME=" + fixture.root.resolve("user"));
		}
	}

	/**
	 * A recorded value that a POSIX shell would split or interpret is quoted in the command that keeps the recorded
	 * environment.
	 *
	 * @throws IOException    if the fixture cannot be created or inspected
	 * @throws TrustException if the test policy is invalid
	 */
	@Test
	public void fixQuotesRecordedValues() throws IOException, TrustException
	{
		// Requirement: R-I106
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			EngineFixture fixture = new EngineFixture(cleanup.add(testDirectory("environment-quoting-")), catalog());
			Path spaced = fixture.root.resolve("a user's home");
			fixture.install("v1.0", EngineFixture.environment(spaced, fixture.root.resolve("other-home")), false);

			UpdateResult result = fixture.install("v1.0");

			requireThat(result.result(), "result").withContext(result.message(), "message").isEqualTo(Result.REFUSED);
			// The folder's name is "a user's home", which the POSIX command writes as 'a user'"'"'s home'. The folders
			// below the test directory are separated by the host's separator, whichever it is.
			requireThat(result.message(), "message").
				contains("`HOME='" + fixture.root.resolve("a user") + "'\"'\"'s home' ");
		}
	}

	/**
	 * An update, a repair of lost entries, an install of an extracted plugin folder and the preparation of an install
	 * from another environment are refused too, and change nothing.
	 *
	 * @throws IOException    if the fixture cannot be created or inspected
	 * @throws TrustException if the test policy is invalid
	 */
	@Test
	public void refusesInEveryInstallEntry() throws IOException, TrustException
	{
		// Requirement: R-I106
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			EngineFixture fixture = new EngineFixture(cleanup.add(testDirectory("environment-entries-")), catalog());
			Path active = fixture.installActive("1.0");
			Map<String, String> before = Releases.snapshot(fixture.home);
			InstallEnvironment current = EngineFixture.environment(fixture.root.resolve("terminal"),
				fixture.root.resolve("other-home"));
			Path image = Files.createDirectories(fixture.root.resolve("download/plugin"));

			UpdateResult update = fixture.install("v1.1", current, false);
			UpdateResult restorable = fixture.engine().installRestorably("v1.1", fixture.request(image, current,
				false)).outcome();
			UpdateResult tree = fixture.engine().installFrom(fixture.extract("1.1"), fixture.request(image, current,
				false));
			Preparation preparation = fixture.engine().prepare("v1.1", fixture.request(image, current, false));

			for (UpdateResult result : List.of(update, restorable, tree))
			{
				requireThat(result.result(), "result").withContext(result.message(), "message").
					isEqualTo(Result.REFUSED);
				requireThat(result.message(), "message").contains("--switch-environment");
			}
			requireThat(preparation instanceof Preparation.Completed, "completed").isTrue();
			UpdateResult prepared = ((Preparation.Completed) preparation).result();
			requireThat(prepared.result(), "prepared").withContext(prepared.message(), "message").
				isEqualTo(Result.REFUSED);
			requireThat(Releases.snapshot(fixture.home), "after").isEqualTo(before);
			requireThat(Files.isDirectory(active), "active").isTrue();
		}
	}

	/**
	 * Install from another environment with {@code --switch-environment} replaces the recorded environment's entries
	 * with the current environment's, records the current environment, and warns that sessions started with the earlier
	 * values are no longer protected. A run from the recorded environment adds no such warning.
	 *
	 * @throws IOException    if the fixture cannot be created or inspected
	 * @throws TrustException if the test policy is invalid
	 */
	@Test
	public void switchReplacesEntries() throws IOException, TrustException
	{
		// Requirement: R-I106
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			EngineFixture fixture = new EngineFixture(cleanup.add(testDirectory("environment-switch-")), catalog());
			Path image = Files.createDirectories(fixture.root.resolve("download/plugin"));
			fixture.integration.denyingWrites();
			InstallEnvironment recorded = EngineFixture.environment(fixture.root);
			List<Path> recordedFiles = List.of(fixture.root.resolve("user/.bashrc"));
			UpdateResult installed = fixture.engine().install("v1.0", fixture.request(image, List.of(), recordedFiles,
				recorded, false));
			requireThat(installed.result(), "installed").withContext(installed.message(), "message").
				isEqualTo(Result.INSTALLED);
			requireThat(installed.warnings(), "installedWarnings").isEmpty();
			requireThat(fixture.integration.installedEntries(fixture.home).get("read-only.json#denied"),
				"recordedEntries").isEqualTo(List.of(recordedFiles.getFirst().toString()));
			InstallEnvironment current = EngineFixture.environment(fixture.root.resolve("terminal"),
				fixture.root.resolve("other-home"));
			List<Path> currentFiles = List.of(fixture.root.resolve("terminal/.bashrc"));

			UpdateResult switched = fixture.engine().install("v1.0", fixture.request(image, List.of(), currentFiles,
				current, true));

			requireThat(switched.result(), "switched").withContext(switched.message(), "message").
				isEqualTo(Result.UPDATED);
			requireThat(fixture.integration.installedEntries(fixture.home).get("read-only.json#denied"),
				"switchedEntries").isEqualTo(List.of(currentFiles.getFirst().toString()));
			Map<String, Path> expected = new LinkedHashMap<>();
			expected.put("HOME", fixture.root.resolve("terminal"));
			expected.put("HARNESS_B_HOME", fixture.root.resolve("other-home"));
			requireThat(EnvironmentRecord.read(fixture.environmentRecord()), "recordedAfter").
				isEqualTo(Optional.of(expected));
			requireThat(switched.warnings(), "warnings").isEqualTo(List.of("CAT now installs this harness home for " +
				"the current environment. Sessions started with the earlier values (HOME=" +
				fixture.root.resolve("user") + ", HARNESS_B_HOME=" + fixture.root.resolve("other-home") +
				") are no longer protected."));
			UpdateResult again = fixture.engine().install("v1.0", fixture.request(image, List.of(), currentFiles,
				current, true));
			requireThat(again.warnings(), "againWarnings").isEmpty();
		}
	}

	/**
	 * Install from another environment with {@code --switch-environment} retires the entries that name the earlier
	 * environment's homes of other harnesses and installs the entries for the current environment's.
	 *
	 * @throws IOException    if the fixture cannot be created or inspected
	 * @throws TrustException if the test policy is invalid
	 */
	@Test
	public void switchRetiresOtherHomeEntries() throws IOException, TrustException
	{
		// Requirement: R-I106
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			EngineFixture fixture = new EngineFixture(cleanup.add(testDirectory("environment-other-")), catalog());
			Path image = Files.createDirectories(fixture.root.resolve("download/plugin"));
			fixture.integration.namingOtherHomes();
			Path earlierHome = fixture.root.resolve("other-home");
			Path laterHome = fixture.root.resolve("terminal-other-home");
			UpdateResult installed = fixture.engine().install("v1.0", fixture.request(image,
				List.of(RecordingIntegration.layout("harness-b", earlierHome)), List.of(),
				EngineFixture.environment(fixture.root), false));
			requireThat(installed.result(), "installed").withContext(installed.message(), "message").
				isEqualTo(Result.INSTALLED);
			requireThat(fixture.integration.installedEntries(fixture.home).get("sandbox.json#other-home"),
				"recordedEntries").isEqualTo(List.of(earlierHome.toString()));

			UpdateResult switched = fixture.engine().install("v1.0", fixture.request(image,
				List.of(RecordingIntegration.layout("harness-b", laterHome)), List.of(),
				EngineFixture.environment(fixture.root.resolve("terminal"), laterHome), true));

			requireThat(switched.result(), "switched").withContext(switched.message(), "message").
				isEqualTo(Result.UPDATED);
			requireThat(fixture.integration.installedEntries(fixture.home).get("sandbox.json#other-home"),
				"switchedEntries").isEqualTo(List.of(laterHome.toString()));
		}
	}

	/**
	 * A switch that fails after it replaced the entries restores the earlier environment's record with the earlier
	 * version's files.
	 *
	 * @throws IOException    if the fixture cannot be created or inspected
	 * @throws TrustException if the test policy is invalid
	 */
	@Test
	public void failedSwitchKeepsRecordedEnvironment() throws IOException, TrustException
	{
		// Requirement: R-I106
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			EngineFixture fixture = new EngineFixture(cleanup.add(testDirectory("environment-switch-failed-")),
				catalog());
			Path image = Files.createDirectories(fixture.root.resolve("download/plugin"));
			fixture.installActive("1.0");
			Optional<Map<String, Path>> recorded = EnvironmentRecord.read(fixture.environmentRecord());
			requireThat(recorded, "recorded").isPresent();
			fixture.integration.fail("installPermissions");

			UpdateResult result = fixture.engine().install("v1.1", fixture.request(image,
				EngineFixture.environment(fixture.root.resolve("terminal"), fixture.root.resolve("other-home")), true));

			requireThat(result.result(), "result").withContext(result.message(), "message").isEqualTo(Result.FAILED);
			requireThat(EnvironmentRecord.read(fixture.environmentRecord()), "recordedAfter").isEqualTo(recorded);
		}
	}

	/**
	 * A record that names no environment, as an earlier release leaves, takes the current environment without a
	 * refusal and without a warning.
	 *
	 * @throws IOException    if the fixture cannot be created or inspected
	 * @throws TrustException if the test policy is invalid
	 */
	@Test
	public void recordWithoutEnvironmentAdoptsCurrent() throws IOException, TrustException
	{
		// Requirement: R-I106
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			EngineFixture fixture = new EngineFixture(cleanup.add(testDirectory("environment-adopt-")), catalog());
			fixture.installActive("1.0");
			Files.delete(fixture.environmentRecord());
			InstallEnvironment current = EngineFixture.environment(fixture.root.resolve("terminal"),
				fixture.root.resolve("other-home"));

			UpdateResult result = fixture.install("v1.1", current, false);

			requireThat(result.result(), "result").withContext(result.message(), "message").isEqualTo(Result.UPDATED);
			requireThat(result.warnings(), "warnings").isEmpty();
			Map<String, Path> expected = new LinkedHashMap<>();
			expected.put("HOME", fixture.root.resolve("terminal"));
			expected.put("HARNESS_B_HOME", fixture.root.resolve("other-home"));
			requireThat(EnvironmentRecord.read(fixture.environmentRecord()), "recordedAfter").
				isEqualTo(Optional.of(expected));
		}
	}

	/**
	 * Status reports an installation as inconsistent when the environment that runs it differs from the recorded
	 * one, with the message and fixes that the refusal gives in place of the advice to run install, and changes
	 * nothing. From the recorded environment, and where no environment is recorded, status stays consistent.
	 *
	 * @throws IOException    if the fixture cannot be created or inspected
	 * @throws TrustException if the test policy is invalid
	 */
	@Test
	public void statusReportsDifferentEnvironment() throws IOException, TrustException
	{
		// Requirement: R-I106
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			EngineFixture fixture = new EngineFixture(cleanup.add(testDirectory("environment-status-")), catalog());
			fixture.installActive("1.0");
			Map<String, String> before = Releases.snapshot(fixture.home);
			List<HarnessInstallation> others = List.of();
			InstallEnvironment current = EngineFixture.environment(fixture.root.resolve("terminal"),
				fixture.root.resolve("other-home"));
			UpdateResult refused = fixture.install("v1.0", current, false);

			UpdateResult different = fixture.status(current, others, List.of());
			UpdateResult same = fixture.status(EngineFixture.environment(fixture.root), others, List.of());

			requireThat(different.result(), "result").isEqualTo(Result.STATUS);
			requireThat(different.consistent(), "consistent").isFalse();
			requireThat(different.warnings(), "warnings").isEqualTo(List.of(refused.message()));
			requireThat(same.consistent(), "consistentFromRecorded").isTrue();
			requireThat(Releases.snapshot(fixture.home), "after").isEqualTo(before);
			Files.delete(fixture.environmentRecord());
			requireThat(fixture.status(current, others, List.of()).consistent(), "consistentWithoutRecord").isTrue();
		}
	}
}
