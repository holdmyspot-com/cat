package com.holdmyspot.cat.common.installer.engine.test;

import static com.holdmyspot.cat.common.installer.trust.test.ReleaseFixtures.testDirectory;
import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.Pause;
import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.installation.PluginVersion;
import com.holdmyspot.cat.common.installer.activation.InstalledState;
import com.holdmyspot.cat.common.installer.engine.HarnessSession;
import com.holdmyspot.cat.common.installer.engine.PluginInstall;
import com.holdmyspot.cat.common.installer.engine.ReleaseSource;
import com.holdmyspot.cat.common.installer.engine.UpdateEngine;
import com.holdmyspot.cat.common.installer.engine.UpdateResult;
import com.holdmyspot.cat.common.installer.engine.UpdateResult.Result;
import com.holdmyspot.cat.common.installer.trust.TrustException;
import com.holdmyspot.cat.common.runner.PluginDirectory;
import com.holdmyspot.cat.common.runner.RuntimeBinding;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.testng.annotations.DataProvider;
import org.testng.annotations.Test;

/**
 * Tests the installer's routine decisions about signed releases: which release it accepts, what a first install
 * records, and how concurrent operations on one harness are serialized.
 */
public final class EngineTest
{
	/**
	 * The migration registry of a release that registers no data migration.
	 */
	private static final String NO_MIGRATION = "# No migration\n";
	/**
	 * How long a test waits for another thread. It is far beyond any real run, so that only a hang reaches it.
	 */
	private static final long WORKER_LIMIT_MINUTES = 5;

	/**
	 * Creates the test.
	 */
	public EngineTest()
	{
	}

	/**
	 * A signed manifest whose version differs from the requested tag is refused before anything is downloaded or
	 * installed.
	 *
	 * @throws IOException    if creating the fixture fails
	 * @throws TrustException if the test policy is invalid
	 */
	@Test
	public void refusesAnotherRequestedVersion() throws IOException, TrustException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			EngineFixture fixture = new EngineFixture(cleanup.add(testDirectory("engine-other-version-")),
				new ReleaseCatalog("1.1", NO_MIGRATION));
			ReleaseSource source = new ReleaseSource()
			{
				@Override
				public String latestTag()
				{
					return "v1.1";
				}

				@Override
				public byte[] manifest(String tag) throws IOException, TrustException
				{
					return fixture.catalog.source().manifest("v1.1");
				}

				@Override
				public byte[] signature(String tag) throws IOException, TrustException
				{
					return fixture.catalog.source().signature("v1.1");
				}

				@Override
				public void download(String tag, String assetName, long expectedSize, Path destination)
				{
					throw new AssertionError("A mismatched manifest must be refused before downloading an archive");
				}
			};

			UpdateResult result = fixture.engine(source, Clock.systemUTC(), interval -> () ->
			{
			}, Duration.ZERO, false).install("v1.2", fixture.request(fixture.root.resolve("download/plugin")));

			requireThat(result.result(), "result").isEqualTo(Result.REFUSED);
			requireThat(result.message(), "message").contains("1.2").contains("1.1");
			requireThat(fixture.integration.registered(), "registered").isEmpty();
		}
	}

	/**
	 * Delivers a package that selects its bundled Java without adding an installation-specific binding.
	 *
	 * @throws IOException if the fixture cannot extract or install the plugin
	 */
	@Test
	public void deliversPackageWithBundledRuntime() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			String release = "1.1";
			EngineFixture fixture = new EngineFixture(cleanup.add(testDirectory("engine-bundled-runtime-")),
				new ReleaseCatalog(release, NO_MIGRATION));
			Path artifact = fixture.extract(release);
			Files.createFile(artifact.resolve(RuntimeBinding.BUNDLED_PATH));
			HarnessSession harness = fixture.integration.session();
			PluginInstall installer = new PluginInstall(harness.integration(), harness.cli(), harness.replacer(),
				interval -> () ->
				{
				});

			Path installed = installer.deliver(fixture.home, artifact, PluginVersion.parse(Releases.pluginVersion(release)));

			requireThat(installed.resolve(RuntimeBinding.BUNDLED_PATH), "bundledSelector").isRegularFile();
			requireThat(Files.exists(installed.resolve(RuntimeBinding.PATH)), "legacyBindingExists").isFalse();
			requireThat(RuntimeBinding.read(installed), "runtime").isEqualTo(installed.resolve(PluginDirectory.RUNTIME));
		}
	}

	/**
	 * A first install of a verified release asks the harness to install it into its version folder, bound to the Java
	 * runtime in that folder; its release registers no data migration, so no data version is recorded.
	 *
	 * @throws IOException    if fixture creation or inspection fails
	 * @throws TrustException if the test policy is invalid
	 */
	@Test
	public void installsVerifiedRelease() throws IOException, TrustException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			EngineFixture fixture = new EngineFixture(cleanup.add(testDirectory("engine-install-")),
				new ReleaseCatalog("1.1", NO_MIGRATION));

			UpdateResult result = fixture.install("v1.1");

			requireThat(result.result(), "result").withContext(result.message(), "message").
				isEqualTo(Result.INSTALLED);
			requireThat(result.result().exitStatus(), "exitStatus").isEqualTo(0);
			requireThat(result.version(), "version").isEqualTo(Optional.of(Releases.pluginVersion("1.1")));
			requireThat(fixture.integration.registered(), "registered").
				isEqualTo(List.of(PluginVersion.parse(Releases.pluginVersion("1.1"))));
			Path folder = fixture.versionFolder("1.1");
			requireThat(Files.readString(folder.resolve("bin/VERSION")), "pluginVersion").
				isEqualTo(Releases.pluginVersion("1.1"));
			requireThat(Files.readString(folder.resolve("bin/runtime-binding")), "binding").
				isEqualTo(folder.resolve("bin/runtime") + "\n");
			requireThat(fixture.dataVersion(), "migrationVersion").isEmpty();
		}
	}

	/**
	 * Verifies the update dispatches each selected version folder to the provider for companion installation.
	 *
	 * @throws IOException    if fixture creation or inspection fails
	 * @throws TrustException if the test policy is invalid
	 */
	@Test
	public void installsCompanionsFromVersionFolder() throws IOException, TrustException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			EngineFixture fixture = new EngineFixture(cleanup.add(testDirectory("engine-companions-")),
				new ReleaseCatalog("1.0", NO_MIGRATION).add("1.1", NO_MIGRATION));
			fixture.installActive("1.0");

			UpdateResult result = fixture.install("v1.1");

			requireThat(result.result(), "result").withContext(result.message(), "message").
				isEqualTo(Result.UPDATED);
			requireThat(fixture.provider.companions(), "companions").
				isEqualTo(List.of(fixture.versionFolder("1.0"), fixture.versionFolder("1.1")));
		}
	}

	/**
	 * Supplies defects in authenticated metadata, archive structure and staged plugin metadata, each with the outcome
	 * of an install of a release that has it. An archive whose length differs from its signed size fails to download,
	 * because the release source refuses it; every other defect is refused once the release is downloaded.
	 *
	 * @return archive defect names and install outcomes
	 */
	@DataProvider
	public Object[][] defects()
	{
		return new Object[][]{{"digest", Result.REFUSED}, {"size", Result.DOWNLOAD_FAILED},
			{"unknownKey", Result.REFUSED}, {"manifest", Result.REFUSED}, {"truncated", Result.DOWNLOAD_FAILED},
			{"top", Result.REFUSED}, {"pluginVersion", Result.REFUSED}, {"binVersion", Result.REFUSED},
			{"missingBinary", Result.REFUSED}, {"missingRegistry", Result.REFUSED}, {"traversal", Result.REFUSED},
			{"symlink", Result.REFUSED}, {"hardLink", Result.REFUSED}};
	}

	/**
	 * An unsafe release is never installed: the harness keeps its active version and its data migration version.
	 *
	 * @param defect  the release defect
	 * @param outcome the install's outcome
	 * @throws IOException    if fixture I/O fails
	 * @throws TrustException if policy construction fails
	 */
	@Test(dataProvider = "defects")
	public void refusesUnsafeRelease(String defect, Result outcome) throws IOException, TrustException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			EngineFixture fixture = new EngineFixture(cleanup.add(testDirectory("engine-refusal-")),
				new ReleaseCatalog("1.0", NO_MIGRATION));
			fixture.registerExisting(Releases.pluginVersion("1.0"));
			Optional<String> migrationVersion = fixture.dataVersion();
			fixture.catalog.addDefective("1.1", defect);

			UpdateResult result = fixture.install("v1.1");

			requireThat(result.result(), "resultFor" + defect).withContext(result.message(), "message").
				isEqualTo(outcome);
			InstalledState installed = fixture.provider.installed(fixture.home);
			requireThat(installed.version(), "installed").isEqualTo(Optional.of(Releases.pluginVersion("1.0")));
			requireThat(fixture.integration.registered(), "registered").isEmpty();
			requireThat(fixture.dataVersion(), "migrationVersion").isEqualTo(migrationVersion);
		}
	}

	/**
	 * When the release host's name cannot be resolved, the JDK client's failure has no message, yet the install
	 * reports that the download failed, says what failed, and keeps the active version.
	 *
	 * @throws IOException    if fixture I/O fails
	 * @throws TrustException if policy construction fails
	 */
	@Test
	public void reportsDownloadFailureWithoutMessage() throws IOException, TrustException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			EngineFixture fixture = new EngineFixture(cleanup.add(testDirectory("engine-unresolved-")),
				new ReleaseCatalog("1.0", NO_MIGRATION).add("1.1", NO_MIGRATION));
			fixture.installActive("1.0");
			fixture.catalog.loseHostName();

			UpdateResult result = fixture.install("v1.1");

			requireThat(result.result(), "result").withContext(result.message(), "message").
				isEqualTo(Result.DOWNLOAD_FAILED);
			requireThat(result.message(), "message").contains("UnresolvedAddressException");
			requireThat(fixture.provider.installed(fixture.home).version(), "installed").
				isEqualTo(Optional.of(Releases.pluginVersion("1.0")));
		}
	}

	/**
	 * A data migration version file that a symbolic-link ancestor redirects is refused before the harness installs
	 * anything, and nothing is written where the link points.
	 *
	 * @throws IOException    if fixture I/O fails
	 * @throws TrustException if policy construction fails
	 */
	@Test
	public void refusesLinkedMigrationAncestor() throws IOException, TrustException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(testDirectory("engine-marker-link-")).toRealPath();
			EngineFixture fixture = new EngineFixture(root, new ReleaseCatalog("1.1", NO_MIGRATION));
			Path outside = Files.createDirectory(root.resolve("outside"));
			Files.createDirectories(fixture.data().getParent());
			Files.createSymbolicLink(fixture.data(), outside);

			UpdateResult result = fixture.install("v1.1");

			requireThat(result.result(), "result").isEqualTo(Result.REFUSED);
			requireThat(fixture.integration.registered(), "registered").isEmpty();
			requireThat(Files.exists(outside.resolve("migration-version")), "outsideMarker").isFalse();
		}
	}

	/**
	 * Reading status reports the harness's version and creates no installer state.
	 *
	 * @throws IOException    if fixture I/O fails
	 * @throws TrustException if policy construction fails
	 */
	@Test
	public void statusIsReadOnly() throws IOException, TrustException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			EngineFixture fixture = new EngineFixture(cleanup.add(testDirectory("engine-status-")),
				new ReleaseCatalog("1.1", NO_MIGRATION));
			Files.writeString(RecordingIntegration.registeredVersion(fixture.home), Releases.pluginVersion("1.1"));

			UpdateResult status = fixture.status();

			requireThat(status.result(), "result").isEqualTo(Result.STATUS);
			requireThat(status.version(), "version").isEqualTo(Optional.of(Releases.pluginVersion("1.1")));
			requireThat(Files.exists(fixture.data()), "stateCreated").isFalse();
		}
	}

	/**
	 * A concurrent engine cannot enter transport or installation while the first engine holds the harness lock, waits
	 * for it no longer than its deadline, and stops waiting when interrupted.
	 *
	 * @throws IOException           if fixture I/O fails
	 * @throws TrustException        if the test policy is invalid or an engine refuses the release
	 * @throws InterruptedException  if the test is interrupted while it waits for a worker
	 * @throws ExecutionException    if the first engine's operation fails
	 * @throws TimeoutException      if a worker does not finish within its limit, which only a hang can cause
	 */
	@Test
	public void serializesConcurrentOperations() throws IOException, TrustException, InterruptedException,
		ExecutionException, TimeoutException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories();
			ExecutorService workers = Executors.newSingleThreadExecutor())
		{
			EngineFixture fixture = new EngineFixture(cleanup.add(testDirectory("engine-lock-")),
				new ReleaseCatalog("1.1", NO_MIGRATION));
			ReleaseSource release = fixture.catalog.source();
			CountDownLatch entered = new CountDownLatch(1);
			CountDownLatch releaseFirst = new CountDownLatch(1);
			ReleaseSource blocking = new ReleaseSource()
			{
				@Override
				public String latestTag()
				{
					return "v1.1";
				}

				@Override
				public byte[] manifest(String tag) throws IOException, TrustException
				{
					entered.countDown();
					try
					{
						if (!releaseFirst.await(WORKER_LIMIT_MINUTES, TimeUnit.MINUTES))
							throw new IOException("The test did not release the held operation");
					}
					catch (InterruptedException e)
					{
						Thread.currentThread().interrupt();
						throw new IOException("Interrupted test transport", e);
					}
					return release.manifest(tag);
				}

				@Override
				public byte[] signature(String tag) throws IOException, TrustException
				{
					return release.signature(tag);
				}

				@Override
				public void download(String tag, String name, long size, Path destination) throws IOException,
					TrustException
				{
					release.download(tag, name, size, destination);
				}
			};
			Path image = fixture.root.resolve("download/plugin");
			UpdateEngine first = fixture.engine(blocking, Clock.systemUTC(), interval -> () ->
			{
			}, Duration.ZERO, false);
			UpdateEngine second = fixture.engine(release, Clock.systemUTC(), interval -> () ->
			{
				throw new AssertionError("A zero wait must not pause");
			}, Duration.ZERO, false);
			Future<UpdateResult> running = workers.submit(() -> first.install("v1.1", fixture.request(image)));
			try
			{
				requireThat(entered.await(WORKER_LIMIT_MINUTES, TimeUnit.MINUTES), "enteredTransport").isTrue();
				requireThat(second.install("v1.1", fixture.request(image)).result(), "contendingResult").
					isEqualTo(Result.LOCKED);
				Duration deadline = Duration.ofMinutes(5);
				UpdateEngine interrupted = fixture.engine(release, Clock.systemUTC(), interval -> Pause.interruptible(() ->
				{
					throw new InterruptedException("Interrupted lock wait");
				}), deadline, false);
				try
				{
					requireThat(interrupted.install("v1.1", fixture.request(image)).result(), "interruptedResult").
						isEqualTo(Result.LOCKED);
					requireThat(Thread.currentThread().isInterrupted(), "interruptPreserved").isTrue();
				}
				finally
				{
					Thread.interrupted();
				}
				requireThat(fixture.integration.registered(), "registeredBeforeRelease").isEmpty();
			}
			finally
			{
				releaseFirst.countDown();
			}
			requireThat(running.get(WORKER_LIMIT_MINUTES, TimeUnit.MINUTES).result(), "firstResult").
				isEqualTo(Result.INSTALLED);
		}
	}
}
