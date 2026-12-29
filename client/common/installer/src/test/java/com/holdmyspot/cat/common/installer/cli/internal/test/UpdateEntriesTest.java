package com.holdmyspot.cat.common.installer.cli.internal.test;

import static com.holdmyspot.cat.common.installer.trust.test.ReleaseFixtures.keyPair;
import static com.holdmyspot.cat.common.installer.trust.test.ReleaseFixtures.testDirectory;
import static com.holdmyspot.cat.common.installer.trust.test.ReleaseFixtures.trusted;
import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static java.nio.file.LinkOption.NOFOLLOW_LINKS;
import static java.nio.charset.StandardCharsets.UTF_8;

import com.holdmyspot.cat.common.FileReplacer;
import com.holdmyspot.cat.common.Platform;
import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.installation.PluginVersion;
import com.holdmyspot.cat.common.installer.activation.CommandResult;
import com.holdmyspot.cat.common.installer.activation.HarnessCommand;
import com.holdmyspot.cat.common.installer.cli.internal.ConsentCommand;
import com.holdmyspot.cat.common.installer.cli.internal.InstallerProcess;
import com.holdmyspot.cat.common.installer.cli.internal.Invocation;
import com.holdmyspot.cat.common.installer.cli.internal.Terminal;
import com.holdmyspot.cat.common.installer.engine.EnvironmentRecord;
import com.holdmyspot.cat.common.installer.engine.PluginInstall;
import com.holdmyspot.cat.common.installer.engine.UpdateResult.Result;
import com.holdmyspot.cat.common.installer.engine.test.RecordingIntegration;
import com.holdmyspot.cat.common.installer.engine.test.Releases;
import com.holdmyspot.cat.common.installer.engine.test.RegisteredProvider;
import com.holdmyspot.cat.common.installer.fakes.test.ExitedProgram;
import com.holdmyspot.cat.common.installer.secrets.InstallerProcessSecrets;
import com.holdmyspot.cat.common.installer.trust.ReleaseVersion;
import com.holdmyspot.cat.common.installer.trust.TrustException;
import com.holdmyspot.cat.common.installer.trust.TrustPolicy;
import com.holdmyspot.cat.common.installer.trust.TrustedKey;
import com.holdmyspot.cat.common.runner.StartupCache;
import com.holdmyspot.cat.common.runner.policy.ProcessDescription;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.PrintStream;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyPair;
import java.time.Clock;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.stream.Stream;
import org.testng.annotations.DataProvider;
import org.testng.annotations.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Tests that the newer of the two versions runs an update and that an update ends with the settings entries of the
 * version that it installs. The installer of a version folder hands an update to a copy of the newer installer, which
 * it places outside every folder that the harness manages and runs with its own standard streams; the copy runs every
 * step. A copy of the active version that installs a named release of another build runs that version folder's
 * installer once with the same arguments, which finds its version active and writes every entry with its own code.
 * <p>
 * The installer of each version is CAT's real installer in this test process: the code of the active version, whose
 * harness integration writes no entry, and the code of release 1.2's build {@link PluginArchive#VERSION}, whose
 * integration writes the entry {@link Fixture#NEW_ENTRY}. Each process that an installer starts is that real
 * installer, given the command line, environment and standard output of the process.
 */
public final class UpdateEntriesTest
{
	/**
	 * The command line of an update that names release 1.2.
	 */
	private static final List<String> UPDATE = List.of("install", "--harness", "harness-a", PluginRelease.TAG);
	/**
	 * The optional change that the harness integrations of both versions ask the user to allow.
	 */
	private static final String QUESTION = "CAT can add a profile to the shared configuration.";
	/**
	 * A command line argument that makes the fixture leave out {@code --json}, so that the installer prints its report
	 * to a person. Every other command line gets {@code --json} as its last argument, so that the test reads the result
	 * as JSON, unless it already holds {@code --json}. The installer never sees this argument.
	 */
	private static final String REPORT_TO_PERSON = "<report to a person>";
	/**
	 * An active build of release 1.0, which an update to release 1.2 replaces.
	 */
	private static final String OLDER = "1.0+b0123456789ab";
	/**
	 * An active build of release 1.2 other than {@link PluginArchive#VERSION}.
	 */
	private static final String OTHER_BUILD = "1.2+bfedcba987654";

	/**
	 * Creates the test.
	 */
	public UpdateEntriesTest()
	{
	}

	/**
	 * An update by the installer of the replaced version runs none of the update's steps itself: it starts a copy of
	 * the incoming version's installer, placed in the installer state, with the extracted archive's install command,
	 * the installation's home and the folder of the installer that waits for it. The copy's code delivers the version
	 * and writes the entries; its result is the update's, and the copy is deleted afterwards.
	 *
	 * @throws IOException    if the fixture cannot be created or inspected
	 * @throws TrustException if a test policy is invalid
	 */
	@Test
	public void updateRunsCopyOfIncomingVersion() throws IOException, TrustException
	{
		// Requirement: R-I69
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = new Fixture(cleanup.add(testDirectory("update-copy-run-")), OLDER);

			Run update = fixture.update(UPDATE);

			requireThat(fixture.started, "started").size().isEqualTo(1);
			Started copy = fixture.started.getFirst();
			requireThat(update.status, "status").withContext(update.diagnostics, "diagnostics").
				isEqualTo(copy.run().status());
			requireThat(update.output, "output").isEmpty();
			requireThat(copy.image().startsWith(fixture.installerCopies()), "copyInInstallerState").isTrue();
			requireThat(copy.arguments(), "arguments").isEqualTo(List.of("--json", "--home", fixture.home.toString(),
				"install", "--harness", "harness-a"));
			requireThat(copy.environment().get("CAT_INSTALLER_STARTED_FROM"), "startedFrom").
				isEqualTo(fixture.versionFolder(OLDER).toString());
			requireThat(copy.environment().containsKey("CAT_INSTALLER_NO_QUESTIONS"), "noQuestions").isFalse();
			JsonNode result = copy.run().result();
			requireThat(result.path("result").stringValue(), "result").withContext(copy.run().output(), "copyOutput").
				withContext(copy.run().diagnostics(), "copyDiagnostics").isEqualTo("updated");
			requireThat(result.path("version").stringValue(), "version").isEqualTo(PluginArchive.VERSION);
			requireThat(result.path("previous_version").stringValue(), "previousVersion").isEqualTo(OLDER);
			requireThat(ReportedSentences.of(result, "notices"), "notices").isEqualTo(List.of(Fixture.NEW_NOTICE));
			requireThat(fixture.old.calls(), "oldCalls").doesNotContain("register").doesNotContain("installPermissions");
			requireThat(fixture.installed.callsWithSubjects(), "installedCalls").
				contains("installPermissions " + fixture.installedLauncher());
			requireThat(fixture.startedByInstalled, "startedByCopy").isEmpty();
			requireThat(Fixture.entries(fixture.installerCopies()), "copiesLeft").isEmpty();
		}
	}

	/**
	 * Install and update make the files that programs outside the sandbox read for their permissions read-only to the
	 * harness's sessions: the shell startup files and the file that adds programs to those that a key helper may name.
	 *
	 * @throws IOException    if the fixture cannot be created or inspected
	 * @throws TrustException if a test policy is invalid
	 */
	@Test
	public void updateDeniesWritingKeyHelperPrograms() throws IOException, TrustException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = new Fixture(cleanup.add(testDirectory("update-entries-helper-programs-")), OLDER);
			Path user = fixture.root.resolve("user");

			Run update = fixture.update(UPDATE);

			requireThat(update.status, "status").withContext(update.output, "output").
				withContext(update.diagnostics, "diagnostics").isEqualTo(0);
			List<String> denials = fixture.installed.callsWithSubjects().stream().
				filter(call -> call.startsWith("installReadOnlyEntries ")).
				toList();
			requireThat(denials, "denials").isNotEmpty();
			for (String denial : denials)
			{
				requireThat(denial, "denial").contains(user.resolve(".bashrc").toString()).
					contains(user.resolve(".cat").resolve("key_helper_programs.json").toString());
			}
		}
	}

	/**
	 * An update that does not ask for {@code --json} starts the copy without it, so that the copy describes the result
	 * to the person who ran the update.
	 *
	 * @throws IOException    if the fixture cannot be created or inspected
	 * @throws TrustException if a test policy is invalid
	 */
	@Test
	public void personUpdateRunsCopyForPerson() throws IOException, TrustException
	{
		// Requirement: R-I69, R-I70
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = new Fixture(cleanup.add(testDirectory("update-copy-person-")), OLDER);

			Run update = fixture.updateForPerson(UPDATE);

			requireThat(update.status, "status").withContext(update.diagnostics, "diagnostics").isEqualTo(0);
			Started copy = fixture.started.getFirst();
			requireThat(copy.arguments(), "arguments").isEqualTo(List.of("--home", fixture.home.toString(), "install",
				"--harness", "harness-a"));
			// The copy prints the one result of the whole update
			requireThat(copy.run().output(), "copyOutput").isEqualTo(String.join(System.lineSeparator(),
				"\u2705 Updated: CAT for Product harness-a, " + OLDER + " \u2192 " + PluginArchive.VERSION,
				"",
				Fixture.NEW_NOTICE,
				"",
				"Next: restart Product harness-a.") + System.lineSeparator());
		}
	}

	/**
	 * A warning of the installer that the user ran, such as that it replaced the harness program that install recorded
	 * because that program is gone, is a warning of the copy's result, before the copy's own, rather than a line of its
	 * own before that result.
	 *
	 * @throws IOException    if the fixture cannot be created or inspected
	 * @throws TrustException if a test policy is invalid
	 */
	@Test
	public void handOffWarningsJoinCopyResult() throws IOException, TrustException
	{
		// Requirement: R-I69, R-I70
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = new Fixture(cleanup.add(testDirectory("update-copy-warnings-")), OLDER);
			fixture.forgetProgram();

			Run update = fixture.update(UPDATE);

			requireThat(update.status, "status").withContext(update.diagnostics, "diagnostics").isEqualTo(0);
			requireThat(update.diagnostics, "diagnostics").doesNotContain("that install recorded");
			JsonNode result = fixture.started.getFirst().run().result();
			List<String> warnings = ReportedSentences.of(result, "warnings");
			requireThat(warnings, "warnings").withContext(result, "result").size().isEqualTo(1);
			requireThat(warnings.getFirst(), "warning").contains("that install recorded no longer exists");
		}
	}

	/**
	 * An update that hands itself to the incoming version's installer, with another program first on the search path
	 * than the recorded one, succeeds, and the update's one result warns of it once.
	 *
	 * @throws IOException    if the fixture cannot be created or inspected
	 * @throws TrustException if a test policy is invalid
	 */
	@Test
	public void handedUpdateWarnsOnceOfOtherProgram() throws IOException, TrustException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = new Fixture(cleanup.add(testDirectory("update-other-program-handed-")), OLDER);
			Path other = fixture.putOtherProgramFirst();

			Run update = fixture.update(UPDATE);

			requireThat(update.status, "status").withContext(update.diagnostics, "diagnostics").isEqualTo(0);
			JsonNode result = fixture.started.getFirst().run().result();
			List<String> warnings = ReportedSentences.of(result, "warnings");
			requireThat(warnings, "warnings").withContext(result, "result").size().isEqualTo(1);
			requireThat(warnings.getFirst(), "warning").contains(other.toString()).
				contains(fixture.program.toString());
		}
	}

	/**
	 * An update that a session of the harness runs with another program than the recorded one, and that hands itself to
	 * the incoming version's installer, warns once of the session's program.
	 *
	 * @throws IOException    if the fixture cannot be created or inspected
	 * @throws TrustException if a test policy is invalid
	 */
	@Test
	public void handedUpdateWarnsOnceOfSessionProgram() throws IOException, TrustException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = new Fixture(cleanup.add(testDirectory("update-session-program-handed-")), OLDER);
			Path session = RecordingIntegration.program(fixture.root.resolve("session-tools"));
			fixture.ancestors = List.of(new ProcessDescription(1, Optional.empty(), Optional.of(session.toString()),
				Optional.empty(), Optional.empty()));
			fixture.old.warningOfOtherProgram();
			fixture.installed.warningOfOtherProgram();

			Run update = fixture.update(UPDATE);

			requireThat(update.status, "status").withContext(update.diagnostics, "diagnostics").isEqualTo(0);
			JsonNode result = fixture.started.getFirst().run().result();
			List<String> warnings = ReportedSentences.of(result, "warnings");
			requireThat(warnings, "warnings").withContext(result, "result").size().isEqualTo(1);
			requireThat(warnings.getFirst(), "warning").contains("This session runs " + session + ",").
				contains(fixture.program.toString());
		}
	}

	/**
	 * An install by the installer of the active version's folder, which runs the install itself, warns of another
	 * program that the search path names first.
	 *
	 * @throws IOException    if the fixture cannot be created or inspected
	 * @throws TrustException if a test policy is invalid
	 */
	@Test
	public void folderInstallWarnsOfOtherProgram() throws IOException, TrustException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = new Fixture(cleanup.add(testDirectory("update-other-program-folder-")),
				PluginArchive.VERSION);
			Path other = fixture.putOtherProgramFirst();

			Run update = fixture.runInstalledFolder(UPDATE);

			requireThat(update.status, "status").withContext(update.output, "output").
				withContext(update.diagnostics, "diagnostics").isEqualTo(0);
			List<String> warnings = ReportedSentences.of(update.result(), "warnings");
			requireThat(warnings, "warnings").withContext(update.output, "output").size().isEqualTo(1);
			requireThat(warnings.getFirst(), "warning").contains(other.toString()).
				contains(fixture.program.toString());
		}
	}

	/**
	 * A copy that installs a named release and then runs the installed version's installer, which gives the same
	 * warning of another program on the search path, lists that warning once.
	 *
	 * @throws IOException    if the fixture cannot be created or inspected
	 * @throws TrustException if a test policy is invalid
	 */
	@Test
	public void namedReleaseWarnsOnceOfOtherProgram() throws IOException, TrustException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = new Fixture(cleanup.add(testDirectory("update-other-program-named-")), OTHER_BUILD);
			Path other = fixture.putOtherProgramFirst();

			Run update = fixture.runCopy(OTHER_BUILD, UPDATE);

			requireThat(update.status, "status").withContext(update.output, "output").
				withContext(update.diagnostics, "diagnostics").isEqualTo(0);
			List<String> warnings = ReportedSentences.of(update.result(), "warnings");
			requireThat(warnings, "warnings").withContext(update.output, "output").size().isEqualTo(1);
			requireThat(warnings.getFirst(), "warning").contains(other.toString()).
				contains(fixture.program.toString());
		}
	}

	/**
	 * A copy lists the warnings that the installer that started it passed, once, and does not pass them, or the folder
	 * of that installer, to the installer of the version that it installed.
	 *
	 * @throws IOException    if the fixture cannot be created or inspected
	 * @throws TrustException if a test policy is invalid
	 */
	@Test
	public void copyListsHandedWarningsOnce() throws IOException, TrustException
	{
		// Requirement: R-I69
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = new Fixture(cleanup.add(testDirectory("update-copy-handed-")), OTHER_BUILD);

			Run update = fixture.runCopy(OTHER_BUILD, UPDATE, Map.of("CAT_INSTALLER_WARNINGS", "[\"Handed.\"]",
				"CAT_INSTALLER_STARTED_FROM", fixture.versionFolder(OTHER_BUILD).toString()));

			requireThat(update.status, "status").withContext(update.output, "output").
				withContext(update.diagnostics, "diagnostics").isEqualTo(0);
			requireThat(ReportedSentences.of(update.result(), "warnings"), "warnings").isEqualTo(List.of("Handed."));
			Map<String, String> installed = fixture.started.getFirst().environment();
			requireThat(installed.containsKey("CAT_INSTALLER_WARNINGS"), "warningsPassed").isFalse();
			requireThat(installed.containsKey("CAT_INSTALLER_STARTED_FROM"), "startedFromPassed").isFalse();
		}
	}

	/**
	 * When the harness deletes the folder of the version that the update replaces, which holds the Java runtime of the
	 * installer that started the copy, while the copy registers the new version, the copy's runtime is intact, the copy
	 * asks the harness for the approval of CAT's hooks itself, and nothing of the replaced folder is put back.
	 *
	 * @throws IOException    if the fixture cannot be created or inspected
	 * @throws TrustException if a test policy is invalid
	 */
	@Test
	public void copySurvivesDeletedFolder() throws IOException, TrustException
	{
		// Requirement: R-I69
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = new Fixture(cleanup.add(testDirectory("update-copy-deleted-")), OLDER);
			fixture.installed.deletingReplaced();

			Run update = fixture.update(UPDATE);

			requireThat(update.status, "status").withContext(update.diagnostics, "diagnostics").isEqualTo(0);
			Started copy = fixture.started.getFirst();
			requireThat(copy.runtimeAfterRun(), "copyRuntimeAfterRun").isTrue();
			requireThat(Files.exists(fixture.versionFolder(OLDER)), "replacedExists").isFalse();
			requireThat(fixture.installed.hookTrustRefreshes(), "refreshesByCopy").isEqualTo(1);
			requireThat(fixture.old.hookTrustRefreshes(), "refreshesByReplaced").isEqualTo(0);
			requireThat(Fixture.entries(fixture.installerCopies()), "copiesLeft").isEmpty();
		}
	}

	/**
	 * When the copy stops before the harness registers the new version, the update fails with the copy's status, the
	 * earlier version stays registered, and the copy is deleted.
	 *
	 * @throws IOException    if the fixture cannot be created or inspected
	 * @throws TrustException if a test policy is invalid
	 */
	@Test
	public void failedCopyKeepsEarlierVersion() throws IOException, TrustException
	{
		// Requirement: R-I69
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = new Fixture(cleanup.add(testDirectory("update-copy-failed-")), OLDER);
			fixture.installed.fail("register");

			Run update = fixture.update(UPDATE);

			Started copy = fixture.started.getFirst();
			requireThat(copy.run().status(), "copyStatus").isNotEqualTo(0);
			requireThat(update.status, "status").isEqualTo(copy.run().status());
			requireThat(fixture.registeredVersion(), "registered").isEqualTo(OLDER);
			requireThat(fixture.versionFolder(OLDER), "earlierFolder").isDirectory();
			requireThat(Fixture.entries(fixture.installerCopies()), "copiesLeft").isEmpty();
			JsonNode result = copy.run().result();
			requireThat(result.path("installed").booleanValue(false), "installed").withContext(result, "result").
				isTrue();
			requireThat(result.path("version").stringValue(), "version").isEqualTo(OLDER);
		}
	}

	/**
	 * When an update stops before the harness registers the new version, the status line of the failure that a person
	 * reads names the earlier version as the version that is still installed.
	 *
	 * @throws IOException    if the fixture cannot be created or inspected
	 * @throws TrustException if a test policy is invalid
	 */
	@Test
	public void failedUpdateNamesEarlierVersion() throws IOException, TrustException
	{
		// Requirement: R-I73
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = new Fixture(cleanup.add(testDirectory("update-failed-still-")), OLDER);
			fixture.installed.fail("register");

			Run update = fixture.updateForPerson(UPDATE);

			Run copy = fixture.started.getFirst().run();
			requireThat(update.status, "status").withContext(copy.output(), "copyOutput").
				isEqualTo(Result.FAILED.exitStatus());
			requireThat(copy.output().lines().findFirst().orElse(""), "statusLine").
				isEqualTo("❌ Failed: CAT for Product harness-a. CAT " + OLDER + " is still installed.");
		}
	}

	/**
	 * When an update stops after the harness registered the new version, the update restores the earlier version:
	 * the harness has it registered again, and the status line of the failure that a person reads says that the
	 * earlier version is still installed.
	 *
	 * @throws IOException    if the fixture cannot be created or inspected
	 * @throws TrustException if a test policy is invalid
	 */
	@Test
	public void failureAfterRegistrationRestores() throws IOException, TrustException
	{
		// Requirement: R-I73
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = new Fixture(cleanup.add(testDirectory("update-failed-restored-")), OLDER);
			fixture.installed.fail("installPermissions");

			Run update = fixture.updateForPerson(UPDATE);

			Run copy = fixture.started.getFirst().run();
			requireThat(update.status, "status").withContext(copy.output(), "copyOutput").
				isEqualTo(Result.FAILED.exitStatus());
			requireThat(fixture.registeredVersion(), "registered").isEqualTo(OLDER);
			requireThat(copy.output(), "copyOutput").doesNotContain("also failed");
			requireThat(copy.output().lines().findFirst().orElse(""), "statusLine").
				isEqualTo("❌ Failed: CAT for Product harness-a. CAT " + OLDER + " is still installed.");
		}
	}

	/**
	 * When the release that an update installed fails its check, the copy that runs the update restores the earlier
	 * version: the harness has it registered again, its folder is still there, the new release's folder is gone, and
	 * the failure says what the check found.
	 *
	 * @throws IOException    if the fixture cannot be created or inspected
	 * @throws TrustException if a test policy is invalid
	 */
	@Test
	public void failedCheckOfUpdatedReleaseRestores() throws IOException, TrustException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = new Fixture(cleanup.add(testDirectory("update-check-failed-")), OLDER);
			fixture.checkFailure = "no runtime";

			Run update = fixture.update(UPDATE);

			requireThat(update.status, "status").withContext(update.output, "output").
				isEqualTo(Result.FAILED.exitStatus());
			Run copy = fixture.started.getFirst().run();
			requireThat(copy.result().path("message").stringValue(), "message").withContext(copy.output(), "copyOutput").
				contains("CAT " + PluginArchive.VERSION + " failed its check: its installer").contains("no runtime").
				contains("CAT " + OLDER + " was restored");
			requireThat(fixture.registeredVersion(), "registered").isEqualTo(OLDER);
			requireThat(fixture.versionFolder(OLDER), "olderFolder").isDirectory();
			requireThat(Files.exists(fixture.versionFolder(PluginArchive.VERSION), NOFOLLOW_LINKS), "newFolder").
				isFalse();
		}
	}

	/**
	 * When the installed version's installer, which an update of another build runs to write its entries, finds that
	 * the release fails its check, the update restores the earlier version: the harness has it registered again, its
	 * folder is still there, and the new release's folder is gone.
	 *
	 * @throws IOException    if the fixture cannot be created or inspected
	 * @throws TrustException if a test policy is invalid
	 */
	@Test
	public void failedCheckOfInstalledReleaseRestores() throws IOException, TrustException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = new Fixture(cleanup.add(testDirectory("update-check-failed-installed-")), OTHER_BUILD);
			fixture.checkFailure = "no runtime";

			Run update = fixture.runCopy(OTHER_BUILD, UPDATE);

			requireThat(update.status, "status").withContext(update.output, "output").
				isEqualTo(Result.FAILED.exitStatus());
			requireThat(update.result().path("message").stringValue(), "message").
				contains("failed its check").contains("no runtime");
			requireThat(fixture.registeredVersion(), "registered").isEqualTo(OTHER_BUILD);
			requireThat(fixture.versionFolder(OTHER_BUILD), "olderFolder").isDirectory();
			requireThat(Files.exists(fixture.versionFolder(PluginArchive.VERSION), NOFOLLOW_LINKS), "newFolder").
				isFalse();
		}
	}

	/**
	 * When the copy cannot be started, the update reports the failure itself, changes nothing and deletes the copy.
	 *
	 * @throws IOException    if the fixture cannot be created or inspected
	 * @throws TrustException if a test policy is invalid
	 */
	@Test
	public void unstartedCopyChangesNothing() throws IOException, TrustException
	{
		// Requirement: R-I69
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = new Fixture(cleanup.add(testDirectory("update-copy-unstarted-")), OLDER);
			fixture.startFailure = "The launcher cannot be executed";

			Run update = fixture.update(UPDATE);

			requireThat(update.status, "status").withContext(update.output, "output").isNotEqualTo(0);
			requireThat(update.result().path("message").stringValue(), "message").
				contains("The launcher cannot be executed");
			requireThat(fixture.registeredVersion(), "registered").isEqualTo(OLDER);
			requireThat(Fixture.entries(fixture.installerCopies()), "copiesLeft").isEmpty();
		}
	}

	/**
	 * The copy asks the user what the update needs to ask, on the terminal that it shares with the installer that
	 * started it, and the installer of the replaced version asks nothing.
	 *
	 * @throws IOException    if the fixture cannot be created or inspected
	 * @throws TrustException if a test policy is invalid
	 */
	@Test
	public void copyAsksTheUser() throws IOException, TrustException
	{
		// Requirement: R-I69
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = new Fixture(cleanup.add(testDirectory("update-copy-asks-")), OLDER);
			Map<String, List<String>> profile = Map.of("config#profile", List.of("cat"));
			fixture.old.askingOptionally(QUESTION, profile, "CAT added a profile.");
			fixture.installed.askingOptionally(QUESTION, profile, "CAT added a profile.");

			Run update = fixture.update(UPDATE);

			requireThat(update.status, "status").withContext(update.diagnostics, "diagnostics").isEqualTo(0);
			requireThat(fixture.askedByOld, "askedByOld").isEmpty();
			requireThat(fixture.askedByInstalled, "askedByCopy").size().isEqualTo(1);
			requireThat(fixture.installed.calls(), "copyCalls").contains("installConsentedEntries");
		}
	}

	/**
	 * When the user withholds a change that the copy needs, the copy names the command that repeats the update with
	 * the permission: the launcher of the installer that started it, with {@code --create-profile} and the release's
	 * tag.
	 *
	 * @throws IOException    if the fixture cannot be created or inspected
	 * @throws TrustException if a test policy is invalid
	 */
	@Test
	public void withheldChangeNamesStartingInstaller() throws IOException, TrustException
	{
		// Requirement: R-I69
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = new Fixture(cleanup.add(testDirectory("update-copy-withheld-")), OLDER);
			fixture.installed.asking(QUESTION, Map.of("config#profile", List.of("cat")), "CAT added a profile.");
			fixture.installedAnswer = null;

			fixture.update(List.of("install", "--harness", "harness-a"));

			Run copy = fixture.started.getFirst().run();
			requireThat(copy.result().path("result").stringValue(), "result").withContext(copy.output(), "output").
				isEqualTo("refused");
			requireThat(copy.result().path("consent_command").stringValue(), "consentCommand").
				startsWith(ConsentCommand.launcher(fixture.versionFolder(OLDER), Platform.current()) + " ").
				endsWith("--create-profile install --harness harness-a " + PluginRelease.TAG + " --json");
			requireThat(fixture.registeredVersion(), "registered").isEqualTo(OLDER);
		}
	}

	/**
	 * An update that asks to install the harness home for the current environment passes that request to the copy of
	 * the incoming version's installer, which writes the entries.
	 *
	 * @throws IOException    if the fixture cannot be created or inspected
	 * @throws TrustException if a test policy is invalid
	 */
	@Test
	public void updateHandsSwitchEnvironmentToCopy() throws IOException, TrustException
	{
		// Requirement: R-I106
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = new Fixture(cleanup.add(testDirectory("update-copy-switch-")), OLDER);
			fixture.recordEnvironment(fixture.root.resolve("other-user"));

			Run update = fixture.update(List.of("--switch-environment", "install", "--harness", "harness-a",
				PluginRelease.TAG));

			requireThat(fixture.started, "started").size().isEqualTo(1);
			Started copy = fixture.started.getFirst();
			requireThat(copy.arguments(), "arguments").isEqualTo(List.of("--json", "--home", fixture.home.toString(),
				"--switch-environment", "install", "--harness", "harness-a"));
			requireThat(copy.run().result().path("result").stringValue(), "result").
				withContext(copy.run().output(), "copyOutput").withContext(update.diagnostics, "diagnostics").
				isEqualTo("updated");
			requireThat(fixture.recordedEnvironment(), "recorded").isEqualTo(fixture.environment.get("HOME"));
		}
	}

	/**
	 * An update from an environment other than the recorded one changes nothing and starts no installer. The result
	 * names the recorded and the current home folder and two commands that fix it, which run the installer of the
	 * version folder that the harness uses.
	 *
	 * @throws IOException    if the fixture cannot be created or inspected
	 * @throws TrustException if a test policy is invalid
	 */
	@Test
	public void updateFromOtherEnvironmentIsRefused() throws IOException, TrustException
	{
		// Requirement: R-I106
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = new Fixture(cleanup.add(testDirectory("update-other-environment-")), OLDER);
			Path recorded = fixture.root.resolve("other-user");
			fixture.recordEnvironment(recorded);
			Map<String, String> before = fixture.contents();

			Run update = fixture.update(UPDATE);

			JsonNode result = update.result();
			requireThat(result.path("result").stringValue(), "result").withContext(update.output, "output").
				isEqualTo("refused");
			String message = result.path("message").stringValue();
			Platform platform = Platform.current();
			String variable = platform.homeVariable();
			String current = fixture.environment.get(variable);
			String install = "install --harness harness-a " + PluginRelease.TAG;
			String launcher = ConsentCommand.launcher(fixture.versionFolder(OLDER), platform);
			// The user's home folder is HOME outside Windows, where a command assigns it in front of the launcher, and
			// USERPROFILE on Windows, where PowerShell assigns it in a statement of its own
			String assignment;
			if (platform.isWindows())
				assignment = "$env:" + variable + " = '" + recorded + "'; ";
			else
				assignment = variable + "=" + recorded + " ";
			requireThat(message, "message").contains("The user's home folder (" + variable + "): recorded " +
				recorded + ", current " + current + ".").
				contains("`" + assignment + launcher + " " + install + "`").
				contains("`" + launcher + " --switch-environment " + install + "`");
			requireThat(fixture.started, "started").isEmpty();
			requireThat(fixture.contents(), "contents").isEqualTo(before);
			requireThat(fixture.registeredVersion(), "registered").isEqualTo(OLDER);
		}
	}

	/**
	 * An install that is withheld until the user consents repeats with the request to install the harness home for the
	 * current environment.
	 *
	 * @throws IOException    if the fixture cannot be created or inspected
	 * @throws TrustException if a test policy is invalid
	 */
	@Test
	public void withheldChangeKeepsSwitchEnvironment() throws IOException, TrustException
	{
		// Requirement: R-I106
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = new Fixture(cleanup.add(testDirectory("update-copy-withheld-switch-")), OLDER);
			fixture.installed.asking(QUESTION, Map.of("config#profile", List.of("cat")), "CAT added a profile.");
			fixture.installedAnswer = null;

			fixture.update(List.of("--switch-environment", "install", "--harness", "harness-a"));

			Run copy = fixture.started.getFirst().run();
			requireThat(copy.result().path("result").stringValue(), "result").withContext(copy.output(), "output").
				isEqualTo("refused");
			requireThat(copy.result().path("consent_command").stringValue(), "consentCommand").
				endsWith("--create-profile --switch-environment install --harness harness-a " + PluginRelease.TAG +
					" --json");
		}
	}

	/**
	 * An install that finds the requested release active writes the entries itself and starts no installer.
	 *
	 * @throws IOException    if the fixture cannot be created or inspected
	 * @throws TrustException if a test policy is invalid
	 */
	@Test
	public void upToDateInstallRunsNoInstaller() throws IOException, TrustException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = new Fixture(cleanup.add(testDirectory("update-entries-current-")), OLDER);
			Run update = fixture.update(UPDATE);
			requireThat(update.status, "updateStatus").withContext(update.diagnostics, "diagnostics").isEqualTo(0);
			fixture.started.clear();

			Run current = fixture.runOld(PluginArchive.VERSION, UPDATE);

			requireThat(current.status, "status").withContext(current.output, "output").
				withContext(current.diagnostics, "diagnostics").isEqualTo(0);
			requireThat(current.result().path("result").stringValue(), "result").isEqualTo("up_to_date");
			requireThat(fixture.started, "started").isEmpty();
		}
	}

	/**
	 * The installer of the active version's folder, run without a release as CAT's update rule runs it, installs the
	 * latest release, which is the active one, on top of itself: it adds the entry that the configuration lost and
	 * reports a repair of that version. Run again, it finds nothing to add and reports that CAT is up to date.
	 *
	 * @throws IOException    if the fixture cannot be created or inspected
	 * @throws TrustException if a test policy is invalid
	 */
	@Test
	public void sameVersionInstallRepairsLostEntry() throws IOException, TrustException
	{
		// Requirement: R-I80
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = new Fixture(cleanup.add(testDirectory("update-entries-same-")), OLDER);
			Run update = fixture.update(UPDATE);
			requireThat(update.status, "updateStatus").withContext(update.output, "output").
				withContext(update.diagnostics, "diagnostics").isEqualTo(0);
			Map<String, List<String>> lost = Map.of(Fixture.NEW_ENTRY, List.of("installer install --harness harness-a"));
			fixture.installed.loseEntries(fixture.home, lost);
			List<String> reinstall = List.of("install", "--harness", "harness-a");

			Run repaired = fixture.runInstalledFolder(reinstall);

			requireThat(repaired.status, "status").withContext(repaired.output, "output").
				withContext(repaired.diagnostics, "diagnostics").isEqualTo(0);
			JsonNode result = repaired.result();
			requireThat(result.path("result").stringValue(), "result").withContext(repaired.output, "output").
				isEqualTo("updated");
			requireThat(result.path("version").stringValue(), "version").isEqualTo(PluginArchive.VERSION);
			requireThat(result.path("previous_version").stringValue(), "previousVersion").
				isEqualTo(PluginArchive.VERSION);
			requireThat(fixture.installed.installedEntries(fixture.home).keySet(), "entries").
				contains(Fixture.NEW_ENTRY);

			Run again = fixture.runInstalledFolder(reinstall);

			requireThat(again.result().path("result").stringValue(), "again").withContext(again.output, "output").
				isEqualTo("up_to_date");
		}
	}

	/**
	 * An installer outside every version folder installs a named release only when its own build is the active one,
	 * and otherwise refuses as an extracted plugin archive does.
	 *
	 * @throws IOException    if the fixture cannot be created or inspected
	 * @throws TrustException if a test policy is invalid
	 */
	@Test
	public void namedReleaseNeedsCopyOfActiveBuild() throws IOException, TrustException
	{
		// Requirement: R-I69
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = new Fixture(cleanup.add(testDirectory("update-copy-named-")), OLDER);

			Run refused = fixture.runCopy(OTHER_BUILD, UPDATE);

			requireThat(refused.status, "status").withContext(refused.output, "output").isNotEqualTo(0);
			requireThat(refused.result().path("message").stringValue(), "message").
				contains("installs only its own version");
			requireThat(fixture.registeredVersion(), "registered").isEqualTo(OLDER);
		}
	}

	/**
	 * A copy of the active version that installs a named release of another build runs that version's installer
	 * once, by the absolute path of its launcher, with the same arguments, and reports the install together with the
	 * result of that run, whose entries the installed version's code wrote.
	 *
	 * @throws IOException    if the fixture cannot be created or inspected
	 * @throws TrustException if a test policy is invalid
	 */
	@Test
	public void copyRunsInstalledInstaller() throws IOException, TrustException
	{
		// Requirement: R-I70
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = new Fixture(cleanup.add(testDirectory("update-entries-run-")), OTHER_BUILD);

			Run update = fixture.runCopy(OTHER_BUILD, UPDATE);

			requireThat(update.status, "status").withContext(update.output, "output").
				withContext(update.diagnostics, "diagnostics").isEqualTo(0);
			JsonNode result = update.result();
			requireThat(result.path("result").stringValue(), "result").isEqualTo("updated");
			requireThat(result.path("version").stringValue(), "version").isEqualTo(PluginArchive.VERSION);
			requireThat(result.path("previous_version").stringValue(), "previousVersion").isEqualTo(OTHER_BUILD);
			// The installed version's installer runs twice: once to write its entries, and once to check the release
			// before the update deletes the older releases
			requireThat(fixture.started, "started").size().isEqualTo(2);
			Started installed = fixture.started.getFirst();
			requireThat(installed.image(), "image").isEqualTo(fixture.versionFolder(PluginArchive.VERSION));
			requireThat(installed.arguments(), "arguments").isEqualTo(fixture.installedArguments());
			Started checked = fixture.started.getLast();
			requireThat(checked.image(), "checkedImage").isEqualTo(fixture.versionFolder(PluginArchive.VERSION));
			requireThat(checked.arguments(), "checkedArguments").isEqualTo(List.of("--json", "status"));
			requireThat(checked.run().status(), "checkedStatus").isEqualTo(0);
			requireThat(installed.environment().get("CAT_INSTALLER_NO_QUESTIONS"), "noQuestions").isEqualTo("1");
			requireThat(fixture.installed.callsWithSubjects(), "installedCalls").
				contains("installPermissions " + fixture.installedLauncher());
			requireThat(ReportedSentences.of(result, "notices"), "notices").isEqualTo(List.of(Fixture.NEW_NOTICE));
			requireThat(fixture.startedByInstalled, "startedByInstalled").isEmpty();
		}
	}

	/**
	 * When the installed version's installer is from a release whose result wrote its notes into its message after
	 * the message's first sentence, and listed no notices or warnings apart from it, the update's one result keeps
	 * those notes as a notice; the message of a result that lists its notes apart, whose first sentence is all of it,
	 * adds nothing.
	 *
	 * @param installedResult what the installed version's installer prints as its result
	 * @param notices         the notices that the update's result lists
	 * @throws IOException    if the fixture cannot be created or inspected
	 * @throws TrustException if a test policy is invalid
	 */
	@Test(dataProvider = "installedResults")
	public void installedRunNotesJoinResult(String installedResult, List<String> notices)
		throws IOException, TrustException
	{
		// Requirement: R-I73
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = new Fixture(cleanup.add(testDirectory("update-entries-older-notes-")), OTHER_BUILD);
			fixture.installedResult = installedResult;

			Run update = fixture.runCopy(OTHER_BUILD, UPDATE);

			requireThat(update.status, "status").withContext(update.output, "output").
				withContext(update.diagnostics, "diagnostics").isEqualTo(0);
			requireThat(fixture.started, "started").size().isEqualTo(2);
			JsonNode result = update.result();
			requireThat(result.path("result").stringValue(), "result").isEqualTo("updated");
			requireThat(ReportedSentences.of(result, "notices"), "notices").withContext(result, "result").
				isEqualTo(notices);
		}
	}

	/**
	 * Supplies the results that the installed version's installer prints after it finds its version active.
	 *
	 * @return each result and the notices that the update's result lists
	 */
	@DataProvider
	public Object[][] installedResults()
	{
		// A release whose installer lists no notices or warnings joins them to the message, after its first sentence
		String older = ("{\"result\":\"up_to_date\",\"harness\":\"harness-a\",\"version\":\"%s\"," +
			"\"message\":\"CAT is up to date. %s The release could not be kept for reuse: disk full.\"," +
			"\"paths\":[],\"consistent\":true,\"key_ids\":[\"cat-release\"]}").
			formatted(PluginArchive.VERSION, Fixture.NEW_NOTICE);
		// A release whose installer lists its notes apart from the message, here none
		String current = ("{\"result\":\"up_to_date\",\"harness\":\"harness-a\",\"version\":\"%s\"," +
			"\"message\":\"CAT is up to date.\",\"paths\":[],\"consistent\":true," +
			"\"key_ids\":[\"cat-release\"]}").formatted(PluginArchive.VERSION);
		return new Object[][]
			{
				{older, List.of(Fixture.NEW_NOTICE + " The release could not be kept for reuse: disk full.")},
				{current, List.of()}
			};
	}

	/**
	 * When the run of the installed version's installer fails, the install restores the earlier version: the harness
	 * has it registered again, the installed version's folder is gone, CAT's data and the harness's files hold what
	 * they held before, and the result reports the failure, names the earlier version as installed and names no
	 * command, because the update left nothing to complete.
	 *
	 * @throws IOException    if the fixture cannot be created or inspected
	 * @throws TrustException if a test policy is invalid
	 */
	@Test
	public void failedRunRestoresEarlierVersion() throws IOException, TrustException
	{
		// Requirement: R-I70, R-I74
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = new Fixture(cleanup.add(testDirectory("update-entries-failed-")), OTHER_BUILD);
			fixture.installed.fail("installPermissions");
			Map<String, String> before = fixture.contents();

			Run update = fixture.runCopy(OTHER_BUILD, UPDATE);

			requireThat(update.status, "status").withContext(update.output, "output").
				withContext(update.diagnostics, "diagnostics").isEqualTo(10);
			JsonNode result = update.result();
			requireThat(result.path("result").stringValue(), "result").isEqualTo("failed");
			requireThat(result.path("version").stringValue(), "version").isEqualTo(OTHER_BUILD);
			requireThat(result.path("previous_version").stringValue(), "previousVersion").isEqualTo(OTHER_BUILD);
			requireThat(result.path("consistent").booleanValue(), "consistent").isTrue();
			requireThat(fixture.started, "started").size().isEqualTo(1);
			requireThat(result.path("message").stringValue(), "message").contains("harness-a refused installPermissions").
				doesNotContain("also failed");
			requireThat(result.has("next_command"), "hasCommand").withContext(result, "result").isFalse();
			requireThat(fixture.registeredVersion(), "registered").isEqualTo(OTHER_BUILD);
			requireThat(Files.exists(fixture.versionFolder(PluginArchive.VERSION)), "installedFolderExists").isFalse();
			requireThat(fixture.contents(), "contents").isEqualTo(before);
		}
	}

	/**
	 * When the run of the installed version's installer fails, a person reads one failure that says that the earlier
	 * version is still installed, and the install exits with the failure's status.
	 *
	 * @throws IOException    if the fixture cannot be created or inspected
	 * @throws TrustException if a test policy is invalid
	 */
	@Test
	public void failedRunReportsOneFailure() throws IOException, TrustException
	{
		// Requirement: R-I70, R-I74
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = new Fixture(cleanup.add(testDirectory("update-entries-person-failed-")), OTHER_BUILD);
			fixture.installed.fail("installPermissions");
			List<String> forPerson = new ArrayList<>(UPDATE);
			forPerson.add(REPORT_TO_PERSON);

			Run update = fixture.runCopy(OTHER_BUILD, forPerson);

			requireThat(update.status, "status").withContext(update.output, "output").
				withContext(update.diagnostics, "diagnostics").isEqualTo(10);
			List<String> report = update.output.lines().toList();
			requireThat(report.getFirst(), "statusLine").isEqualTo("\u274c Failed: CAT for Product harness-a. CAT " +
				OTHER_BUILD + " is still installed.");
			requireThat(report.get(1), "separator").isEmpty();
			requireThat(report.get(2), "error").startsWith("  \u2022 Installing CAT " + PluginArchive.VERSION).
				contains("harness-a refused installPermissions");
			requireThat(report.getLast(), "nextStep").
				isEqualTo("Next: run the same command again, which repairs what the failure left.");
			requireThat(update.output.lines().filter(line -> line.contains("Updated:") || line.contains("Failed:")).
				count(), "statusLines").isEqualTo(1L);
		}
	}

	/**
	 * When the installed version's installer cannot be started, the install reports the failure and restores the
	 * earlier version.
	 *
	 * @throws IOException    if the fixture cannot be created or inspected
	 * @throws TrustException if a test policy is invalid
	 */
	@Test
	public void unstartedRunRestoresEarlierVersion() throws IOException, TrustException
	{
		// Requirement: R-I74
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = new Fixture(cleanup.add(testDirectory("update-entries-unstarted-")), OTHER_BUILD);
			fixture.startFailure = "The launcher cannot be executed";

			Run update = fixture.runCopy(OTHER_BUILD, UPDATE);

			requireThat(update.status, "status").withContext(update.output, "output").
				withContext(update.diagnostics, "diagnostics").isEqualTo(10);
			JsonNode result = update.result();
			requireThat(result.path("result").stringValue(), "result").isEqualTo("failed");
			requireThat(result.path("version").stringValue(), "version").isEqualTo(OTHER_BUILD);
			requireThat(result.path("message").stringValue(), "message").contains("The launcher cannot be executed");
			requireThat(result.has("next_command"), "hasCommand").withContext(result, "result").isFalse();
			requireThat(fixture.registeredVersion(), "registered").isEqualTo(OTHER_BUILD);
		}
	}

	/**
	 * An update to the latest release resolves the release in the installer that the user ran, so the copy of the
	 * incoming version installs its own version and gets no release to look up again.
	 *
	 * @throws IOException    if the fixture cannot be created or inspected
	 * @throws TrustException if a test policy is invalid
	 */
	@Test
	public void latestUpdateRunsCopyOfLatestRelease() throws IOException, TrustException
	{
		// Requirement: R-I69
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = new Fixture(cleanup.add(testDirectory("update-copy-latest-")), OLDER);

			Run update = fixture.update(List.of("install", "--harness", "harness-a", "latest"));

			requireThat(update.status, "status").withContext(update.output, "output").
				withContext(update.diagnostics, "diagnostics").isEqualTo(0);
			requireThat(fixture.started, "started").size().isEqualTo(1);
			Started copy = fixture.started.getFirst();
			requireThat(copy.arguments(), "arguments").isEqualTo(List.of("--json", "--home", fixture.home.toString(),
				"install", "--harness", "harness-a"));
			requireThat(copy.run().result().path("version").stringValue(), "version").isEqualTo(PluginArchive.VERSION);
		}
	}

	/**
	 * When the user declines an optional change that the install asks about, the run of the installed version's
	 * installer that ends the install does not ask about it again, although the terminal would answer, and leaves the
	 * change unmade, as the user decided.
	 *
	 * @throws IOException    if the fixture cannot be created or inspected
	 * @throws TrustException if a test policy is invalid
	 */
	@Test
	public void declinedQuestionIsNotAskedAgain() throws IOException, TrustException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = new Fixture(cleanup.add(testDirectory("update-entries-declined-")), OTHER_BUILD);
			Map<String, List<String>> profile = Map.of("config#profile", List.of("cat"));
			fixture.old.askingOptionally(QUESTION, profile, "CAT added a profile.");
			fixture.installed.askingOptionally(QUESTION, profile, "CAT added a profile.");
			fixture.oldAnswer = "n";

			Run update = fixture.runCopy(OTHER_BUILD, UPDATE);

			requireThat(update.status, "status").withContext(update.output, "output").
				withContext(update.diagnostics, "diagnostics").isEqualTo(0);
			requireThat(fixture.askedByOld, "askedByOld").size().isEqualTo(1);
			requireThat(fixture.askedByOld.getFirst(), "question").startsWith(QUESTION);
			requireThat(fixture.started, "started").size().isEqualTo(2);
			Run installed = fixture.started.getFirst().run();
			requireThat(installed.status, "installedStatus").withContext(installed.output, "output").
				withContext(installed.diagnostics, "diagnostics").isEqualTo(0);
			requireThat(fixture.askedByInstalled, "askedByInstalled").isEmpty();
			requireThat(fixture.installed.calls(), "installedCalls").doesNotContain("installConsentedEntries");
		}
	}

	/**
	 * An update whose later step fails after the startup cache training warned, and whose rollback removes the version
	 * folder with the training's log, reports the warning once, next to the failure, without naming a log.
	 *
	 * @throws IOException    if the fixture cannot be created or inspected
	 * @throws TrustException if a test policy is invalid
	 */
	@Test
	public void rolledBackUpdateKeepsCacheWarning() throws IOException, TrustException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = new Fixture(cleanup.add(testDirectory("update-cache-rolled-back-")), OLDER);
			fixture.publishUntrainablePlugin();
			fixture.installed.fail("installPermissions");

			fixture.update(UPDATE);

			Run copy = fixture.started.getFirst().run();
			requireThat(copy.status, "status").withContext(copy.output, "output").isEqualTo(Result.FAILED.exitStatus());
			requireThat(copy.result().path("message").stringValue(), "message").contains("installPermissions");
			requireThat(onlyCacheWarning(copy.result()), "warning").contains("CAT could not write the cache: ").
				doesNotContain("The log of the training");
			requireThat(Files.exists(fixture.trainingLog()), "logExists").isFalse();
		}
	}

	/**
	 * A rollback that puts back the log of an earlier training, which the version folder held before the update,
	 * names no log, because that file does not say what the warning reports.
	 *
	 * @throws IOException    if the fixture cannot be created or inspected
	 * @throws TrustException if a test policy is invalid
	 */
	@Test
	public void restoredEarlierLogIsNotNamed() throws IOException, TrustException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = new Fixture(cleanup.add(testDirectory("update-cache-earlier-log-")), OLDER);
			fixture.publishUntrainablePlugin();
			Files.createDirectories(fixture.trainingLog().getParent());
			Files.writeString(fixture.trainingLog(), "The log of an earlier training\n");
			fixture.installed.fail("installPermissions");

			fixture.update(UPDATE);

			Run copy = fixture.started.getFirst().run();
			requireThat(copy.status, "status").withContext(copy.output, "output").isEqualTo(Result.FAILED.exitStatus());
			requireThat(Files.readString(fixture.trainingLog()), "log").isEqualTo("The log of an earlier training\n");
			requireThat(onlyCacheWarning(copy.result()), "warning").doesNotContain("The log of the training");
		}
	}

	/**
	 * An update that restores the earlier version because the installed version's installer fails reports the warning
	 * of the training once, next to that failure.
	 *
	 * @throws IOException    if the fixture cannot be created or inspected
	 * @throws TrustException if a test policy is invalid
	 */
	@Test
	public void restoreAfterFailedRunKeepsCacheWarning() throws IOException, TrustException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = new Fixture(cleanup.add(testDirectory("update-cache-failed-run-")), OTHER_BUILD);
			fixture.publishUntrainablePlugin();
			fixture.installed.fail("installPermissions");

			Run update = fixture.runCopy(OTHER_BUILD, UPDATE);

			requireThat(update.status, "status").withContext(update.output, "output").
				isEqualTo(Result.FAILED.exitStatus());
			requireThat(update.result().path("message").stringValue(), "message").
				contains("could not write its settings entries");
			requireThat(onlyCacheWarning(update.result()), "warning").contains("CAT could not write the cache: ").
				doesNotContain("The log of the training");
		}
	}

	/**
	 * An update whose new release fails the check that ends it, after the installed version's installer ran, restores
	 * the earlier version and reports the warning of the training once.
	 *
	 * @throws IOException    if the fixture cannot be created or inspected
	 * @throws TrustException if a test policy is invalid
	 */
	@Test
	public void failedFinalCheckKeepsCacheWarning() throws IOException, TrustException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = new Fixture(cleanup.add(testDirectory("update-cache-failed-check-")), OTHER_BUILD);
			fixture.publishUntrainablePlugin();
			fixture.checkFailure = "The release cannot start.";

			Run update = fixture.runCopy(OTHER_BUILD, UPDATE);

			requireThat(update.status, "status").withContext(update.output, "output").
				isEqualTo(Result.FAILED.exitStatus());
			requireThat(update.result().path("message").stringValue(), "message").contains("failed its check");
			requireThat(onlyCacheWarning(update.result()), "warning").doesNotContain("The log of the training");
		}
	}

	/**
	 * An install of the build that the harness already has, which trains the startup cache that an earlier installer
	 * left to it and then fails to write the settings entries, reports the warning once, naming the log.
	 *
	 * @throws IOException    if the fixture cannot be created or inspected
	 * @throws TrustException if a test policy is invalid
	 */
	@Test
	public void failedRepairKeepsCacheWarning() throws IOException, TrustException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = new Fixture(cleanup.add(testDirectory("update-cache-repair-")), PluginArchive.VERSION);
			fixture.leaveTrainingPending();
			fixture.installed.fail("installPermissions");

			Run update = fixture.runInstalledFolder(UPDATE);

			requireThat(update.status, "status").withContext(update.output, "output").
				isEqualTo(Result.FAILED.exitStatus());
			requireThat(update.result().path("message").stringValue(), "message").contains("installPermissions");
			requireThat(onlyCacheWarning(update.result()), "warning").
				contains("The log of the training is " + fixture.trainingLog() + ".");
			requireThat(fixture.trainingLog(), "log").isRegularFile();
		}
	}

	/**
	 * Returns the one warning about the startup cache that a result lists.
	 *
	 * @param result the printed result
	 * @return the warning
	 * @throws IllegalArgumentException if the result lists no or several such warnings
	 */
	private static String onlyCacheWarning(JsonNode result)
	{
		List<String> warnings = ReportedSentences.of(result, "warnings").stream().
			filter(warning -> warning.startsWith("CAT's startup cache may not work")).toList();
		requireThat(warnings, "cacheWarnings").withContext(result, "result").size().isEqualTo(1);
		return warnings.getFirst();
	}

	/**
	 * Returns a replacer whose isolated files never need a retry wait.
	 *
	 * @return the replacer
	 */
	private static FileReplacer replacer()
	{
		return new FileReplacer(Platform.current(), () ->
		{
		}, Clock.systemUTC());
	}

	/**
	 * The outcome of one invocation.
	 *
	 * @param status      the exit status
	 * @param output      the standard output
	 * @param diagnostics the standard error
	 */
	private record Run(int status, String output, String diagnostics)
	{
		/**
		 * Returns the printed result.
		 *
		 * @return the JSON object
		 */
		JsonNode result()
		{
			return JsonMapper.builder().build().readTree(output);
		}
	}

	/**
	 * A process that an installer started, which ran the installer of release 1.2's build.
	 *
	 * @param image           the plugin folder of the started launcher
	 * @param arguments       the arguments after the launcher
	 * @param environment     the process's environment
	 * @param run             the outcome of the started installer
	 * @param runtimeAfterRun true if the started installer's plugin folder still held its Java runtime when it exited
	 */
	private record Started(Path image, List<String> arguments, Map<String, String> environment, Run run,
		boolean runtimeAfterRun)
	{
	}

	/**
	 * An installation of {@code harness-a} with an active CAT version, a policy that trusts the key that signs release
	 * 1.2, and the release source of release 1.2.
	 */
	private static final class Fixture
	{
		/**
		 * The location of the policy's release source.
		 */
		private static final URI RELEASE_BASE_URL = URI.create("https://mirror.example/cat/releases/download");
		/**
		 * The entry that only the harness integration of release 1.2's build writes.
		 */
		private static final String NEW_ENTRY = "settings.json#allow";
		/**
		 * The sentence that tells the user about {@link #NEW_ENTRY}.
		 */
		private static final String NEW_NOTICE = "CAT 1.2 allows its installer to run.";
		private final Path root;
		private final Path home;
		/**
		 * The plugin version that the harness runs before the update.
		 */
		private final String active;
		/**
		 * The harness program that the policy records.
		 */
		private final Path program;
		/**
		 * The processes that run the fixture's installers, from their parent up.
		 */
		private List<ProcessDescription> ancestors = List.of();
		private final Map<String, String> environment;
		/**
		 * The extracted plugin archive that release 1.2 publishes.
		 */
		private final Path published;
		/**
		 * The key that signs release 1.2.
		 */
		private final KeyPair key;
		private PluginRelease source;
		/**
		 * The harness integration of the active version.
		 */
		private final RecordingIntegration old = new RecordingIntegration();
		/**
		 * The harness integration of release 1.2's build.
		 */
		private final RecordingIntegration installed = new RecordingIntegration().
			maintain(Map.of(NEW_ENTRY, List.of("installer install --harness harness-a"))).
			describing(NEW_ENTRY, NEW_NOTICE);
		/**
		 * Each process that the installer of the active version started.
		 */
		private final List<Started> started = new ArrayList<>();
		/**
		 * The command line of each process that the installer of release 1.2's build started.
		 */
		private final List<List<String>> startedByInstalled = new ArrayList<>();
		/**
		 * The reason why no process starts, or null when processes start.
		 */
		private String startFailure;
		/**
		 * The standard output of an installer of release 1.2 from a build whose code this test cannot run, which a
		 * started installer prints in place of running release 1.2's code with status 0, or null to run that code.
		 */
		private String installedResult;
		/**
		 * What the check of the installed release reports, in place of a healthy result, or null for a healthy one.
		 */
		private String checkFailure;
		/**
		 * The answer that the user types on the terminal of the active version's installer, or null when that
		 * installer has no terminal.
		 */
		private String oldAnswer;
		/**
		 * The answer that the user types on the terminal of release 1.2's installer, or null when it has no terminal.
		 */
		private String installedAnswer = "y";
		/**
		 * The questions that the active version's installer asked on its terminal.
		 */
		private final List<String> askedByOld = new ArrayList<>();
		/**
		 * The questions that release 1.2's installer asked on the terminal, which stands for the controlling terminal
		 * that it shares with the installer that started it.
		 */
		private final List<String> askedByInstalled = new ArrayList<>();

		/**
		 * Creates the fixture.
		 *
		 * @param directory the test directory
		 * @param active    the plugin version that the harness runs
		 * @throws IOException    if the fixture cannot be created
		 * @throws TrustException if a test key or policy is invalid
		 */
		private Fixture(Path directory, String active) throws IOException, TrustException
		{
			this.root = directory.toRealPath();
			this.active = active;
			this.home = Files.createDirectory(root.resolve("home"));
			Path user = Files.createDirectory(root.resolve("user"));
			this.program = RecordingIntegration.program(root.resolve("tools"));
			this.environment = new HashMap<>(RecordingIntegration.windowsVariables());
			environment.put("HOME", user.toString());
			environment.put(Platform.current().homeVariable(), user.toString());
			environment.put("PATH", program.getParent().toString());
			HarnessCommand command = new HarnessCommand(List.of(program.toString()), Map.of("HOME", user.toString()));

			Path bin = Files.createDirectories(versionFolder(active).resolve("bin"));
			Files.writeString(bin.resolve("VERSION"), active + "\n");
			Files.createDirectories(bin.resolve("runtime/bin"));
			Path marketplaceBin = Files.createDirectories(RecordingIntegration.layout("harness-a", home).
				marketplacePlugin().resolve("bin"));
			Files.writeString(marketplaceBin.resolve("VERSION"), active + "\n");
			Files.writeString(RecordingIntegration.registeredVersion(home), active + "\n");

			this.key = keyPair();
			TrustedKey releaseKey = trusted("cat-release", key);
			Path policyFile = home.resolve("plugins/data/cat-cat/policy.json");
			Files.createDirectories(policyFile.getParent());
			TrustPolicy.of(List.of(releaseKey), RELEASE_BASE_URL, ReleaseVersion.parse("1.0"), 1,
				Map.of("harness-a", home), Map.of("harness-a", command)).write(policyFile, replacer());
			this.published = PluginArchive.create(root.resolve("published"), List.of(releaseKey));
			this.source = new PluginRelease(published, "harness-a", key, RELEASE_BASE_URL);
		}

		/**
		 * Publishes release 1.2 anew with a plugin that describes how to train its startup cache and has no java
		 * wrapper to train it with, so that each training of it warns.
		 *
		 * @throws IOException if the release cannot be published
		 */
		private void publishUntrainablePlugin() throws IOException
		{
			describeTraining(published);
			source = new PluginRelease(published, "harness-a", key, RELEASE_BASE_URL);
		}

		/**
		 * Leaves the training of the active version's startup cache, which has no java wrapper to train it with, to the
		 * next install, as an installer that could not train it does.
		 *
		 * @throws IOException if the marker cannot be written
		 */
		private void leaveTrainingPending() throws IOException
		{
			describeTraining(versionFolder(active));
			Path state = Files.createDirectories(home.resolve("plugins/data/cat-cat/state/harness-a"));
			Files.writeString(state.resolve("pending-training"), "");
		}

		/**
		 * Gives a plugin folder a training description.
		 *
		 * @param plugin the plugin folder
		 * @throws IOException if the description cannot be written
		 */
		private static void describeTraining(Path plugin) throws IOException
		{
			Files.writeString(plugin.resolve(StartupCache.TRAINING), "{\"format\":1,\"arguments\":[\"--flag\"]," +
				"\"plugin_root_variable\":\"PLUGIN_ROOT\",\"input\":\"\"}");
		}

		/**
		 * Returns the log of the training of release 1.2's version folder.
		 *
		 * @return the log
		 */
		private Path trainingLog()
		{
			return versionFolder(PluginArchive.VERSION).resolve(StartupCache.LOG);
		}

		/**
		 * Records that an earlier install ran with a user home folder.
		 *
		 * @param userHome the recorded home folder
		 * @throws IOException if the record cannot be written
		 */
		private void recordEnvironment(Path userHome) throws IOException
		{
			EnvironmentRecord.write(home.resolve("plugins/data/cat-cat/state/environments/harness-a.json"),
				Map.of(Platform.current().homeVariable(), userHome));
		}

		/**
		 * Returns the user home folder that the installer recorded.
		 *
		 * @return the folder
		 * @throws IOException if the record cannot be read
		 */
		private String recordedEnvironment() throws IOException
		{
			return EnvironmentRecord.read(home.resolve("plugins/data/cat-cat/state/environments/harness-a.json")).
				orElseThrow().get(Platform.current().homeVariable()).toString();
		}

		/**
		 * Returns the plugin version that the harness registered.
		 *
		 * @return the version
		 * @throws IOException if the registration cannot be read
		 */
		private String registeredVersion() throws IOException
		{
			return Files.readString(RecordingIntegration.registeredVersion(home)).strip();
		}

		/**
		 * Returns a version folder of the installation.
		 *
		 * @param version the plugin version
		 * @return the folder
		 */
		private Path versionFolder(String version)
		{
			return RecordingIntegration.layout("harness-a", home).versionFolder(PluginVersion.parse(version));
		}

		/**
		 * Returns the folder that holds the copies of the installer that run updates.
		 *
		 * @return the folder
		 */
		private Path installerCopies()
		{
			return home.resolve("plugins/data/cat-cat/state/harness-a/installers");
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
			if (!Files.isDirectory(folder))
				return List.of();
			try (Stream<Path> children = Files.list(folder))
			{
				return children.toList();
			}
		}

		/**
		 * Returns the installer launcher of release 1.2's version folder.
		 *
		 * @return the launcher
		 */
		private Path installedLauncher()
		{
			return PluginInstall.installer(versionFolder(PluginArchive.VERSION), Platform.current().isWindows());
		}

		/**
		 * Returns the arguments with which a copy of the active version runs release 1.2's installer after it
		 * installed release 1.2.
		 *
		 * @return the arguments after the launcher
		 */
		private List<String> installedArguments()
		{
			List<String> line = new ArrayList<>();
			// The installer that ends an install parses the result, so it asks for JSON whatever the install asked for
			line.add("--json");
			line.addAll(List.of("--home", home.toString()));
			line.addAll(UPDATE);
			return line;
		}

		/**
		 * Returns the content of every file in the harness home other than the installer's lock, log, copies and
		 * release cache, which belong to no version.
		 *
		 * @return each file's content in hexadecimal, by its path relative to the home
		 * @throws IOException if the home cannot be read
		 */
		private Map<String, String> contents() throws IOException
		{
			Map<String, String> contents = new TreeMap<>(Releases.snapshot(home));
			Path data = Path.of("plugins/data/cat-cat");
			contents.keySet().removeIf(file -> Path.of(file).startsWith(data.resolve("releases")) ||
				Path.of(file).startsWith(data.resolve("state/harness-a/installers")));
			return contents;
		}

		/**
		 * Runs the installer of the active version's folder to update the installation, without {@code --json}.
		 *
		 * @param arguments the command line
		 * @return the outcome
		 */
		private Run updateForPerson(List<String> arguments)
		{
			List<String> command = new ArrayList<>(arguments);
			command.add(REPORT_TO_PERSON);
			return update(command);
		}

		/**
		 * Runs the installer of the active version's folder to update the installation.
		 *
		 * @param arguments the command line
		 * @return the outcome
		 */
		private Run update(List<String> arguments)
		{
			return runOld(active, arguments);
		}

		/**
		 * Runs the installer of a version folder with the code of the active version, whose integration writes no
		 * entry.
		 *
		 * @param version   the plugin version of the folder
		 * @param arguments the command line
		 * @return the outcome
		 */
		private Run runOld(String version, List<String> arguments)
		{
			return run(versionFolder(version), environment, old, oldTerminal(), installers(), arguments);
		}

		/**
		 * Runs the installer of release 1.2's version folder with release 1.2's code, as the user or CAT's update
		 * skill runs it once that release is active.
		 *
		 * @param arguments the command line
		 * @return the outcome
		 */
		private Run runInstalledFolder(List<String> arguments)
		{
			Terminal terminal = question ->
			{
				askedByInstalled.add(question);
				return Optional.ofNullable(installedAnswer);
			};
			return run(versionFolder(PluginArchive.VERSION), environment, installed, terminal, installers(),
				arguments);
		}

		/**
		 * Runs a copy of an installer of a build, outside every version folder, with the code of the active version
		 * and the installation's home.
		 *
		 * @param version   the plugin version of the copy
		 * @param arguments the command line after {@code --home}
		 * @return the outcome
		 * @throws IOException if the copy cannot be created
		 */
		private Run runCopy(String version, List<String> arguments) throws IOException
		{
			return runCopy(version, arguments, Map.of());
		}

		/**
		 * Runs a copy of an installer of a build, outside every version folder, with the code of the active version,
		 * the installation's home and more environment variables.
		 *
		 * @param version   the plugin version of the copy
		 * @param arguments the command line after {@code --home}
		 * @param variables the variables that the copy's environment adds
		 * @return the outcome
		 * @throws IOException if the copy cannot be created
		 */
		private Run runCopy(String version, List<String> arguments, Map<String, String> variables) throws IOException
		{
			Path copy = Files.createDirectories(root.resolve("copy/plugin/bin")).getParent();
			Files.writeString(copy.resolve("bin/VERSION"), version + "\n");
			List<String> line = new ArrayList<>(List.of("--home", home.toString()));
			line.addAll(arguments);
			Map<String, String> copyEnvironment = new HashMap<>(environment);
			copyEnvironment.putAll(variables);
			return run(copy, copyEnvironment, old, oldTerminal(), installers(copyEnvironment), line);
		}

		/**
		 * Puts another harness program first on the installers' search path, and makes the integrations of both
		 * versions warn of it.
		 *
		 * @return the other program
		 * @throws IOException if the program cannot be written
		 */
		private Path putOtherProgramFirst() throws IOException
		{
			Path other = RecordingIntegration.program(root.resolve("other-tools"));
			environment.put("PATH", other.getParent() + File.pathSeparator + environment.get("PATH"));
			old.warningOfOtherProgram();
			installed.warningOfOtherProgram();
			return other;
		}

		/**
		 * Makes the harness program that install recorded gone, while the search path still finds a program of the
		 * same name.
		 *
		 * @throws IOException    if the policy cannot be read or written
		 * @throws TrustException if the policy is invalid
		 */
		private void forgetProgram() throws IOException, TrustException
		{
			Path policyFile = home.resolve("plugins/data/cat-cat/policy.json");
			TrustPolicy policy = TrustPolicy.read(policyFile);
			HarnessCommand recorded = policy.command("harness-a").orElseThrow();
			Path gone = root.resolve("gone").resolve(Path.of(recorded.command().getLast()).getFileName());
			policy.withCommand("harness-a", new HarnessCommand(List.of(gone.toString()), recorded.environment())).
				write(policyFile, replacer());
		}

		/**
		 * Returns the terminal of the active version's installer.
		 *
		 * @return the terminal
		 */
		private Terminal oldTerminal()
		{
			return question ->
			{
				askedByOld.add(question);
				return Optional.ofNullable(oldAnswer);
			};
		}

		/**
		 * Returns the runner with which the active version's installer starts another installer, which runs release
		 * 1.2's code.
		 *
		 * @return the runner
		 */
		private InstallerProcess installers()
		{
			return installers(environment);
		}

		/**
		 * Returns the runner with which an installer of the active version's code and an environment starts another
		 * installer, which runs release 1.2's code.
		 *
		 * @param environment the starting installer's environment
		 * @return the runner
		 */
		private InstallerProcess installers(Map<String, String> environment)
		{
			return InstallerProcessSecrets.getInstallerProcessAccess().create(Platform.current(), environment,
				builder ->
				{
					if (startFailure != null)
						throw new IOException(startFailure);
					return runInstalled(builder);
				});
		}

		/**
		 * Runs release 1.2's installer as the process that a process builder describes does.
		 *
		 * @param builder the process's command line, environment and output redirection
		 * @return the exited process, whose output is the installer's standard output
		 */
		private Process runInstalled(ProcessBuilder builder)
		{
			List<String> command = builder.command();
			int launcher = 0;
			while (!isLauncher(command.get(launcher)))
				++launcher;
			Path image = Path.of(command.get(launcher)).getParent().getParent();
			List<String> arguments = List.copyOf(command.subList(launcher + 1, command.size()));
			if (checkFailure != null && arguments.getLast().equals("status"))
				return check(command).orElseThrow();
			if (installedResult != null)
			{
				// The canned installer wrote no entries, so the check of the release is answered as a healthy installer
				// would
				String output = installedResult;
				if (arguments.getLast().equals("status"))
				{
					output = "{\"result\":\"status\",\"version\":\"" + image.getFileName() +
						"\",\"consistent\":true}";
				}
				Run run = new Run(0, output, "");
				started.add(new Started(image, arguments, Map.copyOf(builder.environment()), run, true));
				return new ExitedProgram(new CommandResult(run.status, run.output));
			}
			InstallerProcess installers = InstallerProcessSecrets.getInstallerProcessAccess().create(Platform.current(),
				builder.environment(), nested ->
				{
					Optional<Process> checked = check(nested.command());
					if (checked.isPresent())
						return checked.get();
					startedByInstalled.add(List.copyOf(nested.command()));
					throw new IOException("Started " + nested.command());
				});
			Terminal terminal = question ->
			{
				askedByInstalled.add(question);
				return Optional.ofNullable(installedAnswer);
			};
			List<String> line = new ArrayList<>(arguments);
			if (!line.contains("--json"))
				line.add(REPORT_TO_PERSON);
			Run run = run(image, builder.environment(), installed, terminal, installers, line);
			started.add(new Started(image, arguments, Map.copyOf(builder.environment()), run,
				Files.isDirectory(image.resolve("bin/runtime"))));
			return new ExitedProgram(new CommandResult(run.status, run.output));
		}

		/**
		 * Answers the check of an installed release, which a healthy installer passes unless a test sets a failure.
		 *
		 * @param command the command line of the process
		 * @return the exited process, or empty when the command is no check
		 */
		private Optional<Process> check(List<String> command)
		{
			if (checkFailure != null && command.getLast().equals("status"))
			{
				return Optional.of(new ExitedProgram(new CommandResult(126,
					"{\"result\":\"failed\",\"message\":\"" + checkFailure + "\"}\n")));
			}
			return ReleaseStatusAnswer.answer(command);
		}

		/**
		 * Returns whether a command line argument is an installer launcher.
		 *
		 * @param argument the argument
		 * @return true if it names {@code bin/installer} or {@code bin/installer.ps1}
		 */
		private static boolean isLauncher(String argument)
		{
			Path path = Path.of(argument);
			return path.isAbsolute() && path.getParent() != null && path.getParent().getFileName() != null &&
				path.getParent().getFileName().toString().equals("bin") &&
				(path.getFileName().toString().equals("installer") ||
					path.getFileName().toString().equals("installer.ps1"));
		}

		/**
		 * Runs one installer invocation whose harness program never starts.
		 *
		 * @param image       the plugin folder that the installer runs from
		 * @param environment the installer's environment
		 * @param integration the installer's harness integration
		 * @param terminal    the installer's terminal
		 * @param installers  runs the installer of another version folder
		 * @param arguments   the command line
		 * @return the outcome
		 */
		private Run run(Path image, Map<String, String> environment, RecordingIntegration integration,
			Terminal terminal, InstallerProcess installers, List<String> arguments)
		{
			List<String> line = new ArrayList<>(arguments);
			if (!line.remove(REPORT_TO_PERSON) && !line.contains("--json"))
				line.add("--json");
			ByteArrayOutputStream output = new ByteArrayOutputStream();
			ByteArrayOutputStream diagnostics = new ByteArrayOutputStream();
			int status;
			try (PrintStream stdout = new PrintStream(output, false, UTF_8);
				PrintStream stderr = new PrintStream(diagnostics, false, UTF_8))
			{
				Invocation invocation = new Invocation(image, Platform.current(), environment, ancestors, null, null,
					List.of(new RegisteredProvider()), List.of(integration), (recorded, recordedHome) ->
					RecordingIntegration.cli(), Clock.systemUTC(), interval -> () -> {}, replacer(),
					terminal, command ->
				{
					throw new AssertionError("Started " + command);
				}, source::open, installers, () -> false, stdout, stderr);
				status = invocation.run(line.toArray(String[]::new));
			}
			return new Run(status, output.toString(UTF_8), diagnostics.toString(UTF_8));
		}
	}
}
