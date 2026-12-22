package com.holdmyspot.cat.common.installer.engine.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.Waiting;
import com.holdmyspot.cat.common.installation.HarnessInstallation;
import com.holdmyspot.cat.common.installation.PluginVersion;
import com.holdmyspot.cat.common.installer.engine.InstallEnvironment;
import com.holdmyspot.cat.common.installer.engine.InstallRequest;
import com.holdmyspot.cat.common.installer.engine.StartupCacheWarnings;
import com.holdmyspot.cat.common.installer.engine.Preparation;
import com.holdmyspot.cat.common.installer.engine.ReleaseSource;
import com.holdmyspot.cat.common.installer.engine.UpdateEngine;
import com.holdmyspot.cat.common.installer.engine.UpdateResult;
import com.holdmyspot.cat.common.installer.engine.UpdateResult.Result;
import com.holdmyspot.cat.common.installer.trust.TrustException;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.function.BooleanSupplier;

/**
 * A harness home whose harness installs each CAT version into its own version folder, with an engine over a catalog
 * of signed releases. The engine does not wait for the harness lock, runs as a user without administrative rights and
 * runs data migrations through a fake that records them.
 */
final class EngineFixture
{
	/**
	 * The lowest release version that the fixture's policy approves.
	 */
	private static final String MINIMUM = "0.1";
	final Path root;
	final Path home;
	final ReleaseCatalog catalog;
	final RecordingIntegration integration = new RecordingIntegration();
	final RegisteredProvider provider;
	final RecordingMigrations migrations = new RecordingMigrations();
	final RecordingProbe probe = new RecordingProbe();

	/**
	 * Creates the harness home.
	 *
	 * @param directory the test directory
	 * @param catalog   the releases
	 * @throws IOException if the home cannot be created
	 */
	EngineFixture(Path directory, ReleaseCatalog catalog) throws IOException
	{
		this(directory, catalog, new RegisteredProvider());
	}

	/**
	 * Creates the harness home with a provider that describes the harness.
	 *
	 * @param directory the test directory
	 * @param catalog   the releases
	 * @param provider  the harness's provider
	 * @throws IOException if the home cannot be created
	 */
	EngineFixture(Path directory, ReleaseCatalog catalog, RegisteredProvider provider) throws IOException
	{
		this.root = directory.toRealPath();
		this.home = Files.createDirectories(root.resolve("home"));
		this.catalog = catalog;
		this.provider = provider;
	}

	/**
	 * Returns the installer data directory of the harness.
	 *
	 * @return the directory
	 */
	Path data()
	{
		return provider.dataDirectory(home);
	}

	/**
	 * Installs a release into the harness, which has no CAT version yet.
	 *
	 * @param release the release version
	 * @return the version folder of the release
	 * @throws IOException    if the release is not installed
	 * @throws TrustException if the test policy is invalid
	 */
	Path installActive(String release) throws IOException, TrustException
	{
		UpdateResult result = install("v" + release);
		requireThat(result.result(), "installActive").withContext(result.message(), "message").
			isEqualTo(Result.INSTALLED);
		return versionFolder(release);
	}

	/**
	 * Installs a signed release with an installer that runs from outside the harness home, as the entry command's
	 * download does.
	 *
	 * @param tag the release tag, or null for the latest release
	 * @return the outcome
	 * @throws UncheckedIOException if the download's plugin folder cannot be created
	 * @throws TrustException       if the test policy is invalid
	 */
	UpdateResult install(String tag) throws TrustException
	{
		// The running installer's folder exists, which the harness may delete while it registers the release
		try
		{
			return install(tag, Files.createDirectories(root.resolve("download/plugin")));
		}
		catch (IOException e)
		{
			throw new UncheckedIOException(e);
		}
	}

	/**
	 * Installs a signed release.
	 *
	 * @param tag   the release tag, or null for the latest release
	 * @param image the plugin folder that the running installer runs from
	 * @return the outcome
	 * @throws TrustException if the test policy is invalid
	 */
	UpdateResult install(String tag, Path image) throws TrustException
	{
		return engine().install(tag, request(image));
	}

	/**
	 * Installs a signed release from an environment that the test names, with an installer that runs from outside the
	 * harness home.
	 *
	 * @param tag               the release tag, or null for the latest release
	 * @param environment       the environment that runs the installer
	 * @param switchEnvironment true if the user asks to install the harness home for {@code environment}
	 * @return the outcome
	 * @throws IOException    if the download's plugin folder cannot be created
	 * @throws TrustException if the test policy is invalid
	 */
	UpdateResult install(String tag, InstallEnvironment environment, boolean switchEnvironment)
		throws IOException, TrustException
	{
		return engine().install(tag, request(Files.createDirectories(root.resolve("download/plugin")), environment,
			switchEnvironment));
	}

	/**
	 * Prepares an install by an installer that runs from a plugin folder, which hands an update to a copy of the
	 * newer installer.
	 *
	 * @param tag   the release tag, or null for the latest release
	 * @param image the plugin folder that the running installer runs from
	 * @return the preparation
	 * @throws TrustException if the test policy is invalid
	 */
	Preparation prepare(String tag, Path image) throws TrustException
	{
		return engine().prepare(tag, request(image));
	}

	/**
	 * Returns the folder that holds the copies of the installer that run updates.
	 *
	 * @return the folder
	 */
	Path installerCopies()
	{
		return data().resolve("state/harness-a/installers");
	}

	/**
	 * Returns the request of an installer that runs from a plugin folder.
	 *
	 * @param image the plugin folder
	 * @return the request
	 */
	InstallRequest request(Path image)
	{
		return request(image, List.of(), List.of());
	}

	/**
	 * Returns the request of an installer that runs from a plugin folder, for a harness beside other harnesses.
	 *
	 * @param image        the plugin folder
	 * @param others       the CAT installations of the other harnesses
	 * @param startupFiles the shell startup files that the harness's sessions may not change
	 * @return the request
	 */
	InstallRequest request(Path image, List<HarnessInstallation> others, List<Path> startupFiles)
	{
		return request(image, others, startupFiles, environment(root), false);
	}

	/**
	 * Returns the request of an installer that runs from a plugin folder, in an environment that the test names.
	 *
	 * @param image             the plugin folder
	 * @param environment       the environment that runs the installer
	 * @param switchEnvironment true if the user asks to install the harness home for {@code environment}
	 * @return the request
	 */
	InstallRequest request(Path image, InstallEnvironment environment, boolean switchEnvironment)
	{
		return request(image, List.of(), List.of(), environment, switchEnvironment);
	}

	/**
	 * Returns the request of an installer that runs from a plugin folder.
	 *
	 * @param image             the plugin folder
	 * @param others            the CAT installations of the other harnesses
	 * @param startupFiles      the shell startup files that the harness's sessions may not change
	 * @param environment       the environment that runs the installer
	 * @param switchEnvironment true if the user asks to install the harness home for {@code environment}
	 * @return the request
	 */
	InstallRequest request(Path image, List<HarnessInstallation> others, List<Path> startupFiles,
		InstallEnvironment environment, boolean switchEnvironment)
	{
		return new InstallRequest(integration.session(), image, others, root.resolve("user/.cat/locks"),
			root.resolve("user/.cat/sessions"), startupFiles, _ -> false, environment, switchEnvironment);
	}

	/**
	 * Returns the environment of a user whose home folder is {@code user} and whose other harness keeps its home in
	 * {@code other-home}, both below a test directory.
	 *
	 * @param root the test directory
	 * @return the environment, whose launcher commands start with {@code launcher}
	 */
	static InstallEnvironment environment(Path root)
	{
		return environment(root.resolve("user"), root.resolve("other-home"));
	}

	/**
	 * Returns the environment of a user.
	 *
	 * @param userHome  the user's home folder
	 * @param otherHome the other harness's home
	 * @return the environment, whose launcher commands start with {@code launcher}
	 */
	static InstallEnvironment environment(Path userHome, Path otherHome)
	{
		return new InstallEnvironment(List.of(new InstallEnvironment.Home("HOME", "The user's home folder", userHome),
			new InstallEnvironment.Home("HARNESS_B_HOME", "The harness-b home folder", otherHome)),
			"launcher install --harness harness-a", "launcher --switch-environment install --harness harness-a");
	}

	/**
	 * Reports the harness's status for a harness that has no other harness and no startup files to protect.
	 *
	 * @return the status
	 * @throws IOException    if provider state is unreadable
	 * @throws TrustException if the test policy is invalid
	 */
	UpdateResult status() throws IOException, TrustException
	{
		return status(List.of(), List.of());
	}

	/**
	 * Reports the harness's status.
	 *
	 * @param others       the CAT installations of the other harnesses
	 * @param startupFiles the shell startup files that the harness's sessions may not change
	 * @return the status
	 * @throws IOException    if provider state is unreadable
	 * @throws TrustException if the test policy is invalid
	 */
	UpdateResult status(List<HarnessInstallation> others, List<Path> startupFiles) throws IOException, TrustException
	{
		return status(environment(root), others, startupFiles);
	}

	/**
	 * Reports the harness's status for a user whose environment the test names.
	 *
	 * @param environment  the environment that runs the status
	 * @param others       the CAT installations of the other harnesses
	 * @param startupFiles the shell startup files that the harness's sessions may not change
	 * @return the status
	 * @throws IOException    if provider state is unreadable
	 * @throws TrustException if the test policy is invalid
	 */
	UpdateResult status(InstallEnvironment environment, List<HarnessInstallation> others, List<Path> startupFiles)
		throws IOException, TrustException
	{
		return engine().status(integration, environment, others, root.resolve("user/.cat/locks"), startupFiles);
	}

	/**
	 * Returns the engine of the harness over the catalog.
	 *
	 * @return the engine
	 * @throws TrustException if the test policy is invalid
	 */
	UpdateEngine engine() throws TrustException
	{
		return engine(() -> false);
	}

	/**
	 * Returns the engine with a supplied check of administrative rights for startup cache training.
	 *
	 * @param elevation the check
	 * @return the engine
	 * @throws TrustException if the test policy is invalid
	 */
	UpdateEngine engine(BooleanSupplier elevation) throws TrustException
	{
		return engine(catalog.source(), Clock.systemUTC(), interval -> () ->
		{
		}, Duration.ZERO, elevation);
	}

	/**
	 * Returns an engine of the harness whose policy trusts the catalog's key.
	 *
	 * @param source   the releases
	 * @param clock    the clock of the lock wait
	 * @param waiting  the pause between lock attempts
	 * @param lockWait how long to wait for the harness lock
	 * @param elevated true if the engine runs with administrative rights
	 * @return the engine
	 * @throws TrustException if the test policy is invalid
	 */
	UpdateEngine engine(ReleaseSource source, Clock clock, Waiting waiting, Duration lockWait, boolean elevated)
		throws TrustException
	{
		return engine(source, clock, waiting, lockWait, () -> elevated);
	}

	/**
	 * Returns an engine of the harness over its catalog with the supplied collaborators.
	 *
	 * @param source    the releases
	 * @param clock     the clock of the lock wait
	 * @param waiting   the pause between lock attempts
	 * @param lockWait  how long to wait for the harness lock
	 * @param elevation the check of administrative rights for startup cache training
	 * @return the engine
	 * @throws TrustException if the test policy is invalid
	 */
	private UpdateEngine engine(ReleaseSource source, Clock clock, Waiting waiting, Duration lockWait,
		BooleanSupplier elevation) throws TrustException
	{
		return engine("linux-x64", source, clock, waiting, lockWait, elevation);
	}

	/**
	 * Returns the engine of the harness for the platform that Windows runs on.
	 *
	 * @return the engine
	 * @throws TrustException if the test policy is invalid
	 */
	UpdateEngine windowsEngine() throws TrustException
	{
		return engine("windows-x64", catalog.source(), Clock.systemUTC(), interval -> () ->
		{
		}, Duration.ZERO, () -> false);
	}

	/**
	 * Returns the engine of the harness for the platform that Apple silicon Macs run on.
	 *
	 * @return the engine
	 * @throws TrustException if the test policy is invalid
	 */
	UpdateEngine macosEngine() throws TrustException
	{
		return engine("macos-arm64", catalog.source(), Clock.systemUTC(), interval -> () ->
		{
		}, Duration.ZERO, () -> false);
	}

	/**
	 * Returns an engine of the harness over its catalog for a platform.
	 *
	 * @param platform  the release platform identifier
	 * @param source    the releases
	 * @param clock     the clock of the lock wait
	 * @param waiting   the pause between lock attempts
	 * @param lockWait  how long to wait for the harness lock
	 * @param elevation the check of administrative rights for startup cache training
	 * @return the engine
	 * @throws TrustException if the test policy is invalid
	 */
	private UpdateEngine engine(String platform, ReleaseSource source, Clock clock, Waiting waiting, Duration lockWait,
		BooleanSupplier elevation) throws TrustException
	{
		return new UpdateEngine(data(), catalog.policy(home, MINIMUM), source, provider, platform, clock, waiting,
			lockWait, elevation, new StartupCacheWarnings(), migrations, probe);
	}

	/**
	 * Returns the version folder of a release.
	 *
	 * @param release the release version
	 * @return the folder
	 */
	Path versionFolder(String release)
	{
		return new RecordingIntegration.Layout(home).versionFolder(PluginVersion.parse(
			Releases.pluginVersion(release)));
	}

	/**
	 * Makes the harness report a plugin version as installed, with a version folder that states it, as if an earlier
	 * install had installed it.
	 *
	 * @param version the full plugin version
	 * @return the version folder
	 * @throws IOException if the files cannot be written
	 */
	Path registerExisting(String version) throws IOException
	{
		Path folder = new RecordingIntegration.Layout(home).versionFolder(PluginVersion.parse(version));
		Files.writeString(Files.createDirectories(folder.resolve("bin")).resolve("VERSION"), version);
		Files.writeString(RecordingIntegration.registeredVersion(home), version);
		return folder;
	}

	/**
	 * Returns the record of the installed permission entries.
	 *
	 * @return the record
	 */
	Path permissionRecord()
	{
		return data().resolve("state/permissions/harness-a.json");
	}

	/**
	 * Returns the record of the environment that the harness home is installed for.
	 *
	 * @return the record
	 */
	Path environmentRecord()
	{
		return data().resolve("state/environments/harness-a.json");
	}

	/**
	 * Returns the file that records the harness's data migration version.
	 *
	 * @return the file
	 */
	Path migrationVersion()
	{
		return provider.migrationVersionFile(home);
	}

	/**
	 * Returns the harness's recorded data migration version.
	 *
	 * @return the content of the data version file, or empty when the file is absent
	 * @throws IOException if the file exists but cannot be read
	 */
	Optional<String> dataVersion() throws IOException
	{
		Path file = migrationVersion();
		if (!Files.exists(file, LinkOption.NOFOLLOW_LINKS))
			return Optional.empty();
		return Optional.of(Files.readString(file));
	}

	/**
	 * Extracts the plugin archive of a release, as the entry command does before it runs the archive's installer.
	 *
	 * @param release the release version
	 * @return the archive's top directory
	 * @throws IOException if the archive cannot be extracted
	 */
	Path extract(String release) throws IOException
	{
		return catalog.extract(release, Files.createDirectories(root.resolve("extracted-" + release)));
	}
}
