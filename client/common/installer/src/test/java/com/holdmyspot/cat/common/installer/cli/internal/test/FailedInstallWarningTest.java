package com.holdmyspot.cat.common.installer.cli.internal.test;

import static com.holdmyspot.cat.common.installer.trust.test.ReleaseFixtures.keyPair;
import static com.holdmyspot.cat.common.installer.trust.test.ReleaseFixtures.testDirectory;
import static com.holdmyspot.cat.common.installer.trust.test.ReleaseFixtures.trusted;
import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static java.nio.charset.StandardCharsets.UTF_8;

import com.holdmyspot.cat.common.FileReplacer;
import com.holdmyspot.cat.common.Platform;
import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.installer.activation.CommandResult;
import com.holdmyspot.cat.common.installer.cli.internal.Invocation;
import com.holdmyspot.cat.common.installer.engine.UpdateResult.Result;
import com.holdmyspot.cat.common.installer.engine.test.RecordingIntegration;
import com.holdmyspot.cat.common.installer.engine.test.RegisteredProvider;
import com.holdmyspot.cat.common.installer.fakes.test.ExitedProgram;
import com.holdmyspot.cat.common.installer.secrets.InstallerProcessSecrets;
import com.holdmyspot.cat.common.installer.trust.TrustException;
import com.holdmyspot.cat.common.runner.StartupCache;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.testng.annotations.DataProvider;
import org.testng.annotations.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Tests that a first install which trains a startup cache with a warning, and fails at a later step, reports that
 * warning next to the failure, naming the log of the training, which the failure leaves in the version folder.
 */
public final class FailedInstallWarningTest
{
	/**
	 * The words with which the warning about a startup cache starts.
	 */
	private static final String CACHE_WARNING = "CAT's startup cache may not work";

	/**
	 * Creates the test.
	 */
	public FailedInstallWarningTest()
	{
	}

	/**
	 * Returns the ways in which writing the settings entries stops a first install.
	 *
	 * @return whether the write ends with an unchecked exception instead of an I/O failure
	 */
	@DataProvider
	public Object[][] entryWriteFailures()
	{
		return new Object[][]{{false}, {true}};
	}

	/**
	 * A first install whose settings entries cannot be written reports that failure and, once, the warning of the
	 * training with the log, whether the write fails with an I/O failure or an unchecked exception.
	 *
	 * @param unchecked indicates whether the write ends with an unchecked exception
	 * @throws IOException    if the fixture cannot be created or the output cannot be read
	 * @throws TrustException if the release's policy is invalid
	 */
	@Test(dataProvider = "entryWriteFailures")
	public void failedEntryWriteKeepsCacheWarning(boolean unchecked) throws IOException, TrustException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = new Fixture(cleanup.add(testDirectory("failed-install-entries-")));
			RecordingIntegration integration = new RecordingIntegration();
			if (unchecked)
				integration.crash("installPermissions");
			else
				integration.fail("installPermissions");

			Run run = fixture.install(integration, true, "--json");

			requireThat(run.status, "status").withContext(run.output, "output").isEqualTo(Result.FAILED.exitStatus());
			JsonNode result = run.result();
			requireThat(result.path("message").stringValue(), "message").contains("installPermissions");
			fixture.requireWarningNamingLog(result);
		}
	}

	/**
	 * A first install whose installed release fails its check reports that failure and, once, the warning of the
	 * training with the log.
	 *
	 * @throws IOException    if the fixture cannot be created or the output cannot be read
	 * @throws TrustException if the release's policy is invalid
	 */
	@Test
	public void failedReleaseCheckKeepsCacheWarning() throws IOException, TrustException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = new Fixture(cleanup.add(testDirectory("failed-install-check-")));

			Run run = fixture.install(new RecordingIntegration(), false, "--json");

			requireThat(run.status, "status").withContext(run.output, "output").isEqualTo(Result.FAILED.exitStatus());
			JsonNode result = run.result();
			requireThat(result.path("message").stringValue(), "message").contains("failed its check");
			fixture.requireWarningNamingLog(result);
		}
	}

	/**
	 * The report that a person reads about a failed first install shows the failure and, once, the warning of the
	 * training.
	 *
	 * @throws IOException    if the fixture cannot be created or the output cannot be read
	 * @throws TrustException if the release's policy is invalid
	 */
	@Test
	public void personReadsCacheWarningOfFailure() throws IOException, TrustException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = new Fixture(cleanup.add(testDirectory("failed-install-person-")));

			Run run = fixture.install(new RecordingIntegration().fail("installPermissions"), true);

			requireThat(run.status, "status").withContext(run.output, "output").isEqualTo(Result.FAILED.exitStatus());
			requireThat(run.output, "output").contains("installPermissions").contains(fixture.log().toString());
			requireThat(run.output.indexOf(CACHE_WARNING), "firstWarning").isNotNegative();
			requireThat(run.output.lastIndexOf(CACHE_WARNING), "lastWarning").
				isEqualTo(run.output.indexOf(CACHE_WARNING));
		}
	}

	/**
	 * A harness without CAT and the extracted archive of a plugin whose startup cache cannot be trained.
	 */
	private static final class Fixture
	{
		private final Path archive;
		private final Path home;
		private final Path user;
		private final Path project;
		private final Map<String, String> environment;

		/**
		 * Creates the fixture.
		 *
		 * @param directory the test directory
		 * @throws IOException    if the fixture cannot be created
		 * @throws TrustException if a test key or policy is invalid
		 */
		private Fixture(Path directory) throws IOException, TrustException
		{
			Path root = directory.toRealPath();
			this.archive = PluginArchive.create(root.resolve("download"), List.of(trusted("release-key", keyPair())));
			// The plugin describes how to train its startup cache and has no java wrapper to train it with
			Files.writeString(archive.resolve(StartupCache.TRAINING), "{\"format\":1,\"arguments\":[\"--flag\"]," +
				"\"plugin_root_variable\":\"PLUGIN_ROOT\",\"input\":\"\"}");
			this.home = Files.createDirectory(root.resolve("home"));
			this.user = Files.createDirectory(root.resolve("user"));
			this.project = Files.createDirectory(root.resolve("project"));
			Path tools = RecordingIntegration.program(root.resolve("tools")).getParent();
			Map<String, String> variables = new HashMap<>(RecordingIntegration.windowsVariables());
			variables.put("HOME", user.toString());
			variables.put(Platform.current().homeVariable(), user.toString());
			variables.put("PATH", tools.toString());
			this.environment = Map.copyOf(variables);
		}

		/**
		 * Returns the log of the training of the installed version.
		 *
		 * @return the log
		 */
		private Path log()
		{
			return home.resolve("plugins/cache/cat/cat").resolve(PluginArchive.VERSION).resolve(StartupCache.LOG);
		}

		/**
		 * Requires that a result lists the warning of the training once, naming the log, which exists.
		 *
		 * @param result the printed result
		 * @throws IOException if the log cannot be inspected
		 */
		private void requireWarningNamingLog(JsonNode result) throws IOException
		{
			List<String> warnings = ReportedSentences.of(result, "warnings").stream().
				filter(warning -> warning.startsWith(CACHE_WARNING)).toList();
			requireThat(warnings, "cacheWarnings").withContext(result, "result").size().isEqualTo(1);
			requireThat(warnings.getFirst(), "warning").contains("CAT could not write the cache: ").
				contains("The log of the training is " + log() + ".");
			requireThat(log(), "log").isRegularFile();
		}

		/**
		 * Runs the archive's installer.
		 *
		 * @param integration the harness integration
		 * @param passesCheck indicates whether the installed release passes its check
		 * @param options     the options before the operation
		 * @return the outcome
		 */
		private Run install(RecordingIntegration integration, boolean passesCheck, String... options)
		{
			List<String> line = new ArrayList<>(List.of(options));
			line.addAll(List.of("--home", home.toString(), "install", "--harness", "harness-a"));
			ByteArrayOutputStream output = new ByteArrayOutputStream();
			int status;
			try (PrintStream stdout = new PrintStream(output, false, UTF_8);
				PrintStream stderr = new PrintStream(new ByteArrayOutputStream(), false, UTF_8))
			{
				Invocation invocation = new Invocation(archive, Platform.current(), environment, List.of(), user, project,
					List.of(new RegisteredProvider()), List.of(integration), (_, _) -> RecordingIntegration.cli(),
					Clock.systemUTC(), _ -> () ->
					{
					}, new FileReplacer(Platform.current(), () ->
					{
					}, Clock.systemUTC()), _ -> Optional.empty(), command ->
					{
						throw new AssertionError("Started " + command);
					}, _ ->
					{
						throw new AssertionError("A first install downloads nothing");
					}, InstallerProcessSecrets.getInstallerProcessAccess().create(Platform.current(), environment, builder ->
					{
						if (passesCheck)
							return ReleaseStatusAnswer.answer(builder.command()).orElseThrow();
						return new ExitedProgram(new CommandResult(126,
							"{\"result\":\"failed\",\"message\":\"The release cannot start.\"}\n"));
					}), () -> false, stdout, stderr);
				status = invocation.run(line.toArray(String[]::new));
			}
			return new Run(status, output.toString(UTF_8));
		}
	}

	/**
	 * The outcome of one invocation.
	 *
	 * @param status the exit status
	 * @param output the standard output
	 */
	private record Run(int status, String output)
	{
		/**
		 * Returns the printed result.
		 *
		 * @return the JSON object
		 */
		private JsonNode result()
		{
			return JsonMapper.builder().build().readTree(output);
		}
	}
}
