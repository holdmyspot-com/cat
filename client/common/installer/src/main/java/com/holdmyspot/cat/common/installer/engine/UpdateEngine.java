package com.holdmyspot.cat.common.installer.engine;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static java.nio.file.LinkOption.NOFOLLOW_LINKS;

import com.holdmyspot.cat.common.ExclusiveFileLock;
import com.holdmyspot.cat.common.Platform;
import com.holdmyspot.cat.common.Waiting;
import com.holdmyspot.cat.common.installation.HarnessInstallation;
import com.holdmyspot.cat.common.installation.PluginVersion;
import com.holdmyspot.cat.common.installer.activation.ConsentRequest;
import com.holdmyspot.cat.common.installer.activation.HarnessIntegration;
import com.holdmyspot.cat.common.installer.activation.InstalledState;
import com.holdmyspot.cat.common.installer.activation.PluginActivation;
import com.holdmyspot.cat.common.installer.engine.ReleaseCache.SignedRelease;
import com.holdmyspot.cat.common.installer.engine.UpdateResult.Result;
import com.holdmyspot.cat.common.installer.engine.internal.FailureText;
import com.holdmyspot.cat.common.installer.trust.ReleaseApproval;
import com.holdmyspot.cat.common.installer.trust.ReleaseAsset;
import com.holdmyspot.cat.common.installer.trust.ReleaseVersion;
import com.holdmyspot.cat.common.installer.trust.TrustException;
import com.holdmyspot.cat.common.installer.trust.TrustPolicy;
import com.holdmyspot.cat.common.installer.trust.TrustedKey;
import com.holdmyspot.cat.common.installer.trust.VerifiedManifest;
import com.holdmyspot.cat.common.release.TarGzExtractor;
import com.holdmyspot.cat.common.runner.PluginDirectory;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.AccessDeniedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.function.Function;

/**
 * Installs CAT's plugin into a harness whose policy the installer already wrote, from an authenticated release or
 * from the extracted plugin archive that the running installer belongs to. It runs no code of the release other than
 * the data migration scripts that the release registers and, to train the startup cache, the plugin's Java runtime.
 * Where the harness has a CAT version, the install updates it under the release and downgrade rules. The installer
 * prepares incoming permissions before writing the plugin into CAT's marketplace in the harness home and asking the
 * harness to install it into the version's own version folder; it then trains the plugin's startup cache there and
 * verifies final permissions before retiring obsolete entries. The final permission entries name the
 * installer in that folder. Those entries are the ones that the running installer's code writes; where the install
 * activated another version, the installer then runs that version's installer, which rewrites them with its own code.
 * An installer in a version folder, which a harness may delete while it registers another version, only prepares an
 * install that registers a version and hands it to a copy of the newer installer outside every folder that the
 * harness manages, which runs every step.
 * Every install that succeeds, including one that finds the harness up to date, then deletes the version folders
 * other than the active version's; the one that it replaced is not kept. The running installer's version folder stays,
 * unless the harness would run it instead of the active version's, and then it is deleted once the installer no longer
 * needs its own files. The harness may delete that folder itself while it registers another version, as Codex does.
 * The policy is never written.
 */
public final class UpdateEngine
{
	/**
	 * The release selector with which install names the latest approved release.
	 */
	public static final String LATEST = "latest";
	/**
	 * The message of the staging that placed a copy of the installer, whose result only carries the warning of a
	 * failed cleanup of the scratch directories.
	 */
	private static final String PLACED = "A copy of the installer was placed.";
	private final InstallerState state;
	private final Path data;
	private final boolean windows;
	private final ReleaseCache cache;
	private final TrustPolicy policy;
	private final ReleaseSource source;
	private final PluginActivation activation;
	private final String platform;
	private final Clock clock;
	private final Waiting waiting;
	private final Duration lockWait;
	private final StartupCacheTrainer trainer;
	private final MigrationRunner migrations;
	private final ReleaseProbe probe;

	/**
	 * Creates an engine with a ten-minute lock wait and a check of administrative rights, which decides whether startup
	 * cache training launches.
	 *
	 * @param dataDirectory        the harness's protected CAT data directory
	 * @param policy               protected policy
	 * @param source               release transport
	 * @param activation           the selected harness's activation provider
	 * @param platform             the release platform identifier
	 * @param clock                operation time source
	 * @param waiting              creates pauses between lock attempts
	 * @param elevation            tells whether this process runs with administrative rights
	 * @param startupCacheWarnings keeps each startup cache training's warning, for the caller that reports a failure
	 * @param probe                checks an installed release and lists the running programs
	 * @throws NullPointerException     if any argument is null
	 * @throws IllegalArgumentException if {@code platform} is blank
	 */
	public UpdateEngine(Path dataDirectory, TrustPolicy policy, ReleaseSource source, PluginActivation activation,
		String platform, Clock clock, Waiting waiting, BooleanSupplier elevation, StartupCacheWarnings startupCacheWarnings,
		ReleaseProbe probe)
	{
		this(dataDirectory, policy, source, activation, platform, clock, waiting, OperationLock.WAIT, elevation,
			startupCacheWarnings, new ProcessMigrationRunner(), probe);
	}

	/**
	 * Creates an engine with an explicit lock wait, check of administrative rights, which decides whether startup
	 * cache training launches, and runner of data migration scripts.
	 *
	 * @param dataDirectory        the harness's protected CAT data directory
	 * @param policy               protected policy
	 * @param source               release transport
	 * @param activation           the selected harness's activation provider
	 * @param platform             the release platform identifier
	 * @param clock                operation time source
	 * @param waiting              creates pauses between lock attempts
	 * @param lockWait             nonnegative maximum wait for the harness lock
	 * @param elevation            tells whether this process runs with administrative rights
	 * @param startupCacheWarnings keeps each startup cache training's warning, for the caller that reports a failure
	 * @param migrations           runs the data migration scripts of the release that install installs
	 * @param probe                checks an installed release and lists the running programs
	 * @throws NullPointerException if any argument is null
	 * @throws IllegalArgumentException if {@code platform} is blank or {@code lockWait} is negative
	 */
	public UpdateEngine(Path dataDirectory, TrustPolicy policy, ReleaseSource source, PluginActivation activation,
		String platform, Clock clock, Waiting waiting, Duration lockWait, BooleanSupplier elevation,
		StartupCacheWarnings startupCacheWarnings, MigrationRunner migrations, ReleaseProbe probe)
	{
		requireThat(dataDirectory, "dataDirectory").isNotNull();
		requireThat(policy, "policy").isNotNull();
		requireThat(source, "source").isNotNull();
		requireThat(activation, "activation").isNotNull();
		requireThat(platform, "platform").isNotBlank();
		requireThat(clock, "clock").isNotNull();
		requireThat(waiting, "waiting").isNotNull();
		requireThat(lockWait, "lockWait").isGreaterThanOrEqualTo(Duration.ZERO);
		requireThat(elevation, "elevation").isNotNull();
		requireThat(startupCacheWarnings, "startupCacheWarnings").isNotNull();
		requireThat(migrations, "migrations").isNotNull();
		requireThat(probe, "probe").isNotNull();
		this.probe = probe;
		this.state = InstallerState.of(dataDirectory, activation.harness());
		this.data = dataDirectory.toAbsolutePath().normalize();
		this.windows = Arrays.stream(Platform.values()).
			anyMatch(candidate -> candidate.id().equals(platform) && candidate.isWindows());
		this.cache = new ReleaseCache(data, waiting);
		this.policy = policy;
		this.source = source;
		this.activation = activation;
		this.platform = platform;
		this.clock = clock;
		this.waiting = waiting;
		this.lockWait = lockWait;
		this.migrations = migrations;
		Path trainingScratch = state.trainingScratch();
		this.trainer = new StartupCacheTrainer(trainingScratch, Duration.ofMinutes(1), elevation, waiting,
			startupCacheWarnings);
	}

	/**
	 * Installs an approved release: where the harness has no CAT version it adds it, and otherwise it updates the
	 * harness's version to it. The release's signed manifest names its build: when the harness already has that build
	 * consistently installed, the harness installs nothing and only CAT's companion files, data migrations and
	 * permission and sandbox entries are brought up to date, and any other build of the active release is installed,
	 * whichever of the two was published first. The latest release is refused when it is older than the active one,
	 * and a named older release is refused when the active release changed CAT's data structures after it.
	 *
	 * @param requestedTag the canonical v-prefixed tag, or null or {@link #LATEST} for the latest release
	 * @param request      the harness and the running installer's plugin folder
	 * @return the outcome
	 * @throws NullPointerException if {@code request} is null
	 */
	public UpdateResult install(String requestedTag, InstallRequest request)
	{
		requireThat(request, "request").isNotNull();
		return operate(home -> installRelease(requestedTag, request, home, Optional.empty()));
	}

	/**
	 * Installs an approved release as {@link #install(String, InstallRequest)} does, but keeps what restores the
	 * earlier version after an update succeeds, so that the caller can still restore that version when a step that it
	 * runs after the install, such as the installed version's own installer, fails. The caller must then end the
	 * install with {@link Restorable#keep(UpdateResult)} or {@link Restorable#restore(String)}.
	 *
	 * @param requestedTag the canonical v-prefixed tag, or null or {@link #LATEST} for the latest release
	 * @param request      the harness and the running installer's plugin folder
	 * @return the outcome, with what restores the earlier version
	 * @throws NullPointerException if {@code request} is null
	 */
	public Restorable installRestorably(String requestedTag, InstallRequest request)
	{
		requireThat(request, "request").isNotNull();
		Restoration restoration = new Restoration();
		UpdateResult outcome = operate(home -> installRelease(requestedTag, request, home, Optional.of(restoration)));
		return new Restorable(outcome, Optional.ofNullable(restoration.retained));
	}

	/**
	 * Prepares an install of an approved release for an installer that runs from a version folder, which a harness may
	 * delete while it registers another version, so that the newer of the two versions runs the install from a copy
	 * outside every folder that the harness manages. Under the harness lock it verifies the release's signed manifest
	 * and approval and refuses what the manifest alone refuses, as {@link #install(String, InstallRequest)} does, and
	 * completes an install that finds the release's build active in place. Otherwise it changes nothing that the
	 * harness uses and places a copy of the newer plugin: on an upgrade, and for another build of the active release,
	 * the release's plugin, which it downloads, checks against the manifest, extracts, validates and keeps for reuse;
	 * on a downgrade, the active version's folder, together with the older release's tag. The copy's installer runs
	 * every step of the install.
	 *
	 * @param requestedTag the canonical v-prefixed tag, or null or {@link #LATEST} for the latest release
	 * @param request      the harness and the running installer's plugin folder
	 * @return the completed outcome, or the copy that the caller runs and then closes
	 * @throws NullPointerException if {@code request} is null
	 */
	public Preparation prepare(String requestedTag, InstallRequest request)
	{
		requireThat(request, "request").isNotNull();
		return operate(Preparation.Completed::new, home -> prepareRelease(requestedTag, request, home));
	}

	/**
	 * Installs a plugin tree, the extracted plugin archive that the running installer belongs to, into a harness under
	 * the rules of {@link #install(String, InstallRequest)}; the tree's own {@code bin/VERSION} names its version. The
	 * tree is validated like a signed release and is never changed. The supplied tree goes through the install lifecycle
	 * even when its version matches the active installation; a successful same-version install reports
	 * {@link Result#UPDATED}.
	 *
	 * @param tree    the plugin tree
	 * @param request the harness and the running installer's plugin folder
	 * @return the outcome
	 * @throws NullPointerException if any of the arguments are null
	 */
	public UpdateResult installFrom(Path tree, InstallRequest request)
	{
		requireThat(tree, "tree").isNotNull();
		requireThat(request, "request").isNotNull();
		return operate(home -> installTree(tree, request, home));
	}

	/**
	 * Installs another harness's plugin of a release while this installation's harness lock is held: the release's
	 * signed manifest must be one that this installation's policy approves, and the plugin archive that it names for
	 * the other harness and this platform is downloaded and verified as every release that this installation installs
	 * is. The verified, extracted plugin is then handed to {@code install}.
	 *
	 * @param other   the other harness's activation provider
	 * @param release the release
	 * @param install installs the extracted plugin into the other harness
	 * @return the outcome, about the other harness
	 * @throws NullPointerException if any of the arguments are null
	 */
	public UpdateResult installOther(PluginActivation other, ReleaseVersion release, StagedInstall install)
	{
		requireThat(other, "other").isNotNull();
		requireThat(release, "release").isNotNull();
		requireThat(install, "install").isNotNull();
		UpdateResult outcome = operate(_ -> installOtherRelease(other, release, install));
		return new UpdateResult(outcome.result(), other.harness(), outcome.version(), outcome.previousVersion(),
			outcome.message(), outcome.paths(), outcome.consistent(), outcome.keyIds(), outcome.aotCache(),
			outcome.exitDeletions(), outcome.notices(), outcome.warnings(), outcome.command());
	}

	/**
	 * Reports the active version without writes. The installation is consistent only if the harness's configuration
	 * holds the entries that install maintains for the installer, the other harnesses' CAT folders, the capacity locks
	 * and the read-only files of the home folder.
	 *
	 * @param integration   inspects actual permission configuration for this harness
	 * @param environment   the environment that runs the status, which the harness home must be installed for
	 * @param others        the CAT installations of the other harnesses
	 * @param catLocks      the directory of the capacity locks
	 * @param readOnlyFiles the files of the home folder that the harness's sessions may not change
	 * @return the status outcome; its version is empty when the harness has no plugin
	 * @throws NullPointerException if any of the arguments are null
	 * @throws IOException          if provider state is unreadable
	 */
	public UpdateResult status(HarnessIntegration integration, InstallEnvironment environment,
		List<HarnessInstallation> others, Path catLocks, List<Path> readOnlyFiles) throws IOException
	{
		requireThat(environment, "environment").isNotNull();
		requireThat(others, "others").isNotNull();
		requireThat(catLocks, "catLocks").isNotNull();
		requireThat(readOnlyFiles, "readOnlyFiles").isNotNull();
		return status(integration, Optional.of(new HeldEntries(environment, others, catLocks, readOnlyFiles)));
	}

	/**
	 * Reports the active version without writes, for a caller that does not know the user's home folder, which names
	 * the capacity locks, the shell startup files and the other harnesses' CAT folders. The installation is consistent
	 * only if the harness's configuration holds the entries that install maintains for the installer; the entries that
	 * name those folders are not checked.
	 *
	 * @param integration inspects actual permission configuration for this harness
	 * @return the status outcome; its version is empty when the harness has no plugin
	 * @throws NullPointerException if {@code integration} is null
	 * @throws IOException          if provider state is unreadable
	 */
	public UpdateResult status(HarnessIntegration integration) throws IOException
	{
		return status(integration, Optional.empty());
	}

	/**
	 * Reports the active version without writes.
	 *
	 * @param integration inspects actual permission configuration for this harness
	 * @param held        the entries that the configuration must hold besides the installer's; empty to check none
	 * @return the status outcome; its version is empty when the harness has no plugin
	 * @throws IOException if provider state is unreadable
	 */
	private UpdateResult status(HarnessIntegration integration, Optional<HeldEntries> held) throws IOException
	{
		requireThat(integration, "integration").isNotNull();
		Path home = policy.harnesses().get(activation.harness());
		if (home == null)
			return result(Result.STATUS, null, null, "Run the explicit CAT install command for this harness.", List.of());
		InstalledState installed = activation.installed(home);
		boolean consistent = installed.consistent() && Files.notExists(state.pendingPermissions(),
			NOFOLLOW_LINKS);
		if (consistent && installed.version().isPresent())
		{
			try
			{
				PluginVersion plugin = PluginVersion.parse(installed.version().get());
				Path installer = PluginInstall.installer(integration.installation(home).versionFolder(plugin), windows);
				Map<String, String> environment = policy.command(integration.harness()).orElseThrow().environment();
				Map<String, List<String>> expected = integration.permissions(environment, installer);
				Map<String, List<String>> recorded = PermissionRecord.read(state.permissions());
				boolean ownedFilesRecorded = expected.entrySet().stream().filter(entry -> entry.getKey().endsWith("#")).
					allMatch(entry -> recorded.getOrDefault(entry.getKey(), List.of()).containsAll(entry.getValue()));
				consistent = integration.permissionsInstalled(environment, home, installer) && ownedFilesRecorded &&
					PermissionRecord.obsolete(state.permissions(), expected).entrySet().stream().
						filter(entry -> entry.getKey().endsWith("#")).findAny().isEmpty() &&
					(held.isEmpty() || integration.missingEntries(home, held.get().others(), held.get().catLocks(),
						held.get().readOnlyFiles()).isEmpty());
			}
			catch (IllegalArgumentException _)
			{
				consistent = false;
			}
		}
		List<String> warnings = List.of();
		Optional<String> environment = differentEnvironment(held);
		if (environment.isPresent())
		{
			consistent = false;
			warnings = List.of(environment.get());
		}
		else if (!consistent)
		{
			warnings = List.of("CAT's installation is incomplete or its permissions do not match the selected " +
				"version; run install to repair it, then restart the harness to load changed permissions.");
		}
		return new UpdateResult(Result.STATUS, activation.harness(), installed.version(), Optional.empty(),
			"The installation state was read.", List.of(), consistent, keyIds()).withWarnings(warnings);
	}

	/**
	 * Returns the message that tells the user that the harness home is installed for another environment than the one
	 * that runs the status.
	 *
	 * @param held the entries that the configuration must hold, with the environment that runs the status; empty when
	 *             the caller does not know the environment
	 * @return the message, or empty when the environments agree or the harness home records none
	 * @throws IOException if the record cannot be read
	 */
	private Optional<String> differentEnvironment(Optional<HeldEntries> held) throws IOException
	{
		if (held.isEmpty())
			return Optional.empty();
		InstallEnvironment current = held.get().environment();
		return EnvironmentRecord.read(state.environment()).filter(recorded -> !recorded.equals(current.folders())).
			map(recorded -> current.mismatch(recorded, windows));
	}

	/**
	 * The entries that a harness's configuration must hold besides the installer's, which name the user's home folder
	 * or the other harnesses' installations.
	 *
	 * @param environment   the environment that the harness home must be installed for
	 * @param others        the CAT installations of the other harnesses
	 * @param catLocks      the directory of the capacity locks
	 * @param readOnlyFiles the files of the home folder that the harness's sessions may not change
	 */
	private record HeldEntries(InstallEnvironment environment, List<HarnessInstallation> others, Path catLocks,
		List<Path> readOnlyFiles)
	{
	}

	/**
	 * Runs one operation under the harness lock and converts every failure into an outcome.
	 *
	 * @param work the operation, given the protected harness home
	 * @return the outcome
	 */
	private UpdateResult operate(HomeWork work)
	{
		return operate(outcome -> outcome, home -> log(work.run(home)));
	}

	/**
	 * Runs one operation under the harness lock and converts every failure into an outcome.
	 *
	 * @param <T>     the type of the operation's result
	 * @param failed  converts an outcome that ends the operation into its result
	 * @param work    the operation, given the protected harness home
	 * @return the result
	 */
	private <T> T operate(Function<UpdateResult, T> failed, LockedWork<T> work)
	{
		Path recorded = policy.harnesses().get(activation.harness());
		if (recorded == null)
		{
			return failed.apply(result(Result.REFUSED, null, null,
				"Run the explicit CAT install command for this harness.", List.of()));
		}
		try
		{
			Path home = LinkSafeDeletion.resolveRoot(recorded);
			Optional<ExclusiveFileLock> acquired = OperationLock.acquire(state, clock, lockWait, waiting);
			if (acquired.isEmpty())
			{
				return failed.apply(result(Result.LOCKED, null, null, "Another CAT operation holds the harness lock.",
					List.of()));
			}
			try (ExclusiveFileLock lock = acquired.get())
			{
				if (!lock.isValid())
				{
					return failed.apply(result(Result.LOCKED, null, null, "The harness lock is no longer valid.",
						List.of()));
				}
				cleanStaleDownloads();
				return work.run(home);
			}
		}
		catch (AccessDeniedException e)
		{
			return failed.apply(result(Result.NOT_WRITABLE, null, null, "The installation is not writable: " +
				FailureText.describe(e), List.of()));
		}
		catch (TrustException | IOException | IllegalArgumentException e)
		{
			return failed.apply(result(Result.REFUSED, null, null, FailureText.describe(e), List.of()));
		}
		catch (InterruptedException _)
		{
			Thread.currentThread().interrupt();
			return failed.apply(result(Result.LOCKED, null, null, "Interrupted while waiting for the harness lock.",
				List.of()));
		}
	}

	/**
	 * Installs an approved release while the harness lock is held. When the release source cannot be reached, the
	 * release's manifest is the copy that the installation keeps. If the active build matches that copy, nothing
	 * changes and the outcome is {@link Result#DOWNLOAD_FAILED}, because the tag may now serve another build; if the
	 * active build differs, the kept copy is installed and the outcome's message says that the source could not be
	 * reached.
	 *
	 * @param requestedTag the requested tag, or null or {@link #LATEST} for the latest release
	 * @param request      the harness and the running installer's plugin folder
	 * @param home         the protected harness home
	 * @param restoration  receives what restores the earlier version after an update succeeds, or empty to delete it
	 * @return the outcome
	 * @throws IOException    if the installation cannot be read or the release cannot be staged
	 * @throws TrustException if the release is not approved or a version is malformed
	 */
	private UpdateResult installRelease(String requestedTag, InstallRequest request, Path home,
		Optional<Restoration> restoration) throws IOException, TrustException
	{
		Active active = active(home);
		Optional<UpdateResult> differentEnvironment = refuseEnvironment(request, active);
		if (differentEnvironment.isPresent())
			return differentEnvironment.get();
		return switch (select(requestedTag, request, home, active))
		{
			case Decided decided -> decided.outcome();
			case Selected selected -> inScratch((download, extractRoot) ->
			{
				ReleaseVersion release = selected.release();
				if (selected.downgrade())
				{
					Optional<UpdateResult> refusal = refuseDataChange(release, active, download, extractRoot);
					if (refusal.isPresent())
						return refusal.get();
				}
				Path archive = download.resolve(selected.asset().name());
				try
				{
					obtain(selected.tag(), release.toString(), selected.asset(), archive);
				}
				catch (IOException e)
				{
					return result(Result.DOWNLOAD_FAILED, active.version(), null, FailureText.describe(e), List.of());
				}
				Path tree = extract(download, extractRoot, selected.asset());
				StagedRelease.validate(tree, selected.plugin(), activation.pluginManifest(), platform);
				UpdateResult outcome = deliver(tree, selected.plugin(), request, home, active, restoration);
				if (outcome.result().exitStatus() != 0)
					return outcome;
				List<String> warnings = new ArrayList<>();
				keep(selected.obtained().release(), archive, active).ifPresent(warnings::add);
				keptCopyNote(selected.obtained().unreachable()).ifPresent(warnings::add);
				return outcome.withWarnings(warnings);
			});
		};
	}

	/**
	 * Prepares an install of an approved release while the harness lock is held, as described by
	 * {@link #prepare(String, InstallRequest)}.
	 *
	 * @param requestedTag the requested tag, or null or {@link #LATEST} for the latest release
	 * @param request      the harness and the running installer's plugin folder
	 * @param home         the protected harness home
	 * @return the preparation
	 * @throws IOException    if the installation cannot be read or the copy cannot be placed
	 * @throws TrustException if the release is not approved or a version is malformed
	 */
	private Preparation prepareRelease(String requestedTag, InstallRequest request, Path home)
		throws IOException, TrustException
	{
		Active active = active(home);
		Optional<UpdateResult> differentEnvironment = refuseEnvironment(request, active);
		if (differentEnvironment.isPresent())
			return new Preparation.Completed(log(differentEnvironment.get()));
		Selection selection = select(requestedTag, request, home, active);
		if (selection instanceof Decided decided)
			return new Preparation.Completed(log(decided.outcome()));
		Selected selected = (Selected) selection;
		if (selected.downgrade())
		{
			// The active version knows the data format that the downgrade leaves, so a copy of it installs the older
			// release, which it downloads and verifies itself
			Path activeFolder = request.session().integration().installation(home).versionFolder(active.plugin());
			return new Preparation.HandOff(InstallerCopies.place(state, Optional.of(selected.tag()),
				plugin -> TreeCopy.copy(activeFolder, plugin, request.session().replacer()), waiting), List.of());
		}
		InstallerCopy[] placed = new InstallerCopy[1];
		List<String> warnings = new ArrayList<>();
		UpdateResult outcome = inScratch((download, extractRoot) ->
		{
			ReleaseVersion release = selected.release();
			Path archive = download.resolve(selected.asset().name());
			try
			{
				obtain(selected.tag(), release.toString(), selected.asset(), archive);
			}
			catch (IOException e)
			{
				return result(Result.DOWNLOAD_FAILED, active.version(), null, FailureText.describe(e), List.of());
			}
			Path tree = extract(download, extractRoot, selected.asset());
			StagedRelease.validate(tree, selected.plugin(), activation.pluginManifest(), platform);
			keep(selected.obtained().release(), archive, active).ifPresent(warnings::add);
			keptCopyNote(selected.obtained().unreachable()).ifPresent(warnings::add);
			placed[0] = InstallerCopies.place(state, Optional.empty(), plugin -> Files.move(tree, plugin), waiting);
			return result(Result.UPDATED, active.version(), null, PLACED, List.of());
		});
		if (placed[0] == null)
			return new Preparation.Completed(log(outcome));
		// A failure to delete the scratch directories leaves the placed copy intact, so the copy still runs the install
		warnings.addAll(outcome.warnings());
		return new Preparation.HandOff(placed[0], warnings);
	}

	/**
	 * Selects the release that an install installs while the harness lock is held: resolves the tag, verifies the
	 * release's signed manifest and approval, completes an install that finds the release's build active, and refuses
	 * what the manifest alone refuses. When the release source cannot be reached, the release's manifest is the copy
	 * that the installation keeps. If the active build matches that copy, nothing changes and the outcome is
	 * {@link Result#DOWNLOAD_FAILED}, because the tag may now serve another build.
	 *
	 * @param requestedTag the requested tag, or null or {@link #LATEST} for the latest release
	 * @param request      the harness and the running installer's plugin folder
	 * @param home         the protected harness home
	 * @param active       the harness's CAT version
	 * @return the outcome that ends the install, or the selected release
	 * @throws IOException    if the installation cannot be read
	 * @throws TrustException if the release is not approved or a version is malformed
	 */
	private Selection select(String requestedTag, InstallRequest request, Path home, Active active)
		throws IOException, TrustException
	{
		String tag = requestedTag;
		ObtainedRelease obtained;
		try
		{
			if (tag == null || tag.equals(LATEST))
				tag = source.latestTag();
			if (tag == null || !tag.startsWith("v"))
			{
				return new Decided(result(Result.REFUSED, active.version(), null,
					"A canonical v-prefixed release tag is required.", List.of()));
			}
			ReleaseVersion requested = ReleaseVersion.parse(tag.substring(1));
			obtained = signed(tag);
			ReleaseApproval.approveUpdate(obtained.release().verified(), policy, requested);
		}
		catch (IOException e)
		{
			return new Decided(result(Result.DOWNLOAD_FAILED, active.version(), null, FailureText.describe(e), List.of()));
		}
		VerifiedManifest verified = obtained.release().verified();
		ReleaseVersion release = verified.manifest().version();
		PluginVersion plugin = verified.manifest().pluginVersion();
		if (active.isUpToDate(plugin))
		{
			if (obtained.unreachable().isPresent())
			{
				return new Decided(result(Result.DOWNLOAD_FAILED, active.version(), null, "The release source could " +
					"not be reached (" + obtained.unreachable().get() + "). The installed build matches the copy of " +
					"release " + release + " that was kept from an earlier install, and whether " + tag +
					" now serves another build could not be checked.", List.of()));
			}
			return new Decided(upToDate(request, home, active));
		}
		boolean downgrade = active.release().isPresent() && release.compareTo(active.release().get()) < 0;
		if (downgrade && (requestedTag == null || requestedTag.equals(LATEST)))
		{
			return new Decided(result(Result.REFUSED, active.version(), null, "The latest release " + release +
				" is older than the active release " + active.release().get() + "; name a release to install an " +
				"older one.", List.of()));
		}
		ReleaseAsset asset = verified.manifest().findPlugin(activation.harness(), platform).orElse(null);
		if (asset == null)
		{
			return new Decided(result(Result.REFUSED, active.version(), null,
				"The approved release has no plugin for this harness and platform.", List.of()));
		}
		return new Selected(tag, obtained, asset, downgrade);
	}

	/**
	 * Downloads, verifies and installs another harness's plugin of a release while the harness lock is held.
	 *
	 * @param other   the other harness's activation provider
	 * @param release the release
	 * @param install installs the extracted plugin into the other harness
	 * @return the outcome
	 * @throws IOException    if the release cannot be staged or the install fails
	 * @throws TrustException if the release is not approved or the install is refused
	 */
	private UpdateResult installOtherRelease(PluginActivation other, ReleaseVersion release, StagedInstall install)
		throws IOException, TrustException
	{
		String tag = release.tag();
		SignedRelease signed;
		try
		{
			signed = signed(tag).release();
		}
		catch (IOException e)
		{
			return result(Result.DOWNLOAD_FAILED, null, null, FailureText.describe(e), List.of());
		}
		VerifiedManifest verified = signed.verified();
		ReleaseApproval.approveUpdate(verified, policy, release);
		PluginVersion plugin = verified.manifest().pluginVersion();
		ReleaseAsset asset = verified.manifest().findPlugin(other.harness(), platform).orElse(null);
		if (asset == null)
		{
			return result(Result.REFUSED, null, null, "Release " + release + " has no plugin for " + other.harness() +
				" and this platform.", List.of());
		}
		return inScratch((download, extractRoot) ->
		{
			try
			{
				obtain(tag, release.toString(), asset, download.resolve(asset.name()));
			}
			catch (IOException e)
			{
				return result(Result.DOWNLOAD_FAILED, null, null, FailureText.describe(e), List.of());
			}
			Path tree = extract(download, extractRoot, asset);
			StagedRelease.validate(tree, plugin, other.pluginManifest(), platform);
			return install.install(tree);
		});
	}

	/**
	 * Installs a plugin tree while the harness lock is held.
	 *
	 * @param tree    the plugin tree
	 * @param request the harness and the running installer's plugin folder
	 * @param home    the protected harness home
	 * @return the outcome
	 * @throws IOException    if the installation or the tree cannot be read
	 * @throws TrustException if the tree is invalid or a version is malformed
	 */
	private UpdateResult installTree(Path tree, InstallRequest request, Path home) throws IOException, TrustException
	{
		Active active = active(home);
		Optional<UpdateResult> differentEnvironment = refuseEnvironment(request, active);
		if (differentEnvironment.isPresent())
			return differentEnvironment.get();
		Path versionFile = tree.resolve(PluginDirectory.VERSION);
		StateFiles.requireNoLinks(versionFile);
		PluginVersion plugin = PluginVersion.parse(Files.readString(versionFile, StandardCharsets.UTF_8).strip());
		StagedRelease.validate(tree, plugin, activation.pluginManifest(), platform);
		ReleaseVersion release = ReleaseVersion.parse(plugin.release());
		boolean downgrade = active.release().isPresent() && release.compareTo(active.release().get()) < 0;
		return inScratch((download, extractRoot) ->
		{
			if (downgrade)
			{
				Optional<UpdateResult> refusal = refuseDataChange(release, active, download, extractRoot);
				if (refusal.isPresent())
					return refusal.get();
			}
			return deliver(tree, plugin, request, home, active, Optional.empty());
		});
	}

	/**
	 * Refuses an install from another environment than the one that the harness home is installed for, unless the
	 * user asked to switch the environment or the harness home records none. The refusal precedes every change.
	 *
	 * @param request the install, which names the environment that runs it
	 * @param active  the harness's CAT version
	 * @return the refusal, or empty when the install may go on
	 * @throws IOException if the record cannot be read
	 */
	private Optional<UpdateResult> refuseEnvironment(InstallRequest request, Active active) throws IOException
	{
		Optional<String> message = request.environment().
			refusal(state.environment(), request.switchEnvironment(), windows);
		if (message.isEmpty())
			return Optional.empty();
		return Optional.of(result(Result.REFUSED, active.version(), null, message.get(),
			List.of(state.environment())));
	}

	/**
	 * Records the environment that the install used, which the harness home is installed for from now on.
	 *
	 * @param request the install, which names the environment that runs it
	 * @return the environment that the install replaced, or empty when the harness home recorded none or the same
	 * @throws IOException if the record cannot be read or written
	 */
	private Optional<Map<String, Path>> recordEnvironment(InstallRequest request) throws IOException
	{
		Map<String, Path> folders = request.environment().folders();
		Optional<Map<String, Path>> recorded = EnvironmentRecord.read(state.environment());
		EnvironmentRecord.write(state.environment(), folders);
		return recorded.filter(earlier -> !earlier.equals(folders));
	}

	/**
	 * Adds the warning that an install replaced another environment's entries.
	 *
	 * @param request  the install, which names the environment that runs it
	 * @param outcome  the outcome of the install
	 * @param replaced the environment that the install replaced, if any
	 * @return the outcome, with the warning when the install replaced an environment
	 */
	private UpdateResult warnOfSwitch(InstallRequest request, UpdateResult outcome,
		Optional<Map<String, Path>> replaced)
	{
		if (replaced.isEmpty())
			return outcome;
		return outcome.withWarning(request.environment().switched(replaced.get()));
	}

	/**
	 * Returns the harness's CAT version.
	 *
	 * @param home the protected harness home
	 * @return the version
	 * @throws IOException if the installation cannot be read
	 */
	private Active active(Path home) throws IOException
	{
		InstalledState installed = activation.installed(home);
		if (installed.version().isEmpty())
			return new Active(null, null, installed.consistent());
		String version = installed.version().get();
		PluginVersion plugin;
		try
		{
			plugin = PluginVersion.parse(version);
		}
		catch (IllegalArgumentException _)
		{
			// A version without a build predates version folders, so the install repairs it like a first install
			return new Active(version, null, false);
		}
		return new Active(version, plugin, installed.consistent());
	}

	/**
	 * Completes an install of the build that the harness already has, without asking the harness to install anything:
	 * installs the provider's companion files from the build's version folder, runs the data migrations that an
	 * earlier install left pending, trains the startup cache that an installer that could not train it left to this
	 * install, and brings the permission and sandbox entries in line with the harness configuration, which may have
	 * changed since the last install. A change that needs the user's permission is refused when the user withholds it.
	 *
	 * @param request the harness and the running installer's plugin folder
	 * @param home    the protected harness home
	 * @param active  the harness's CAT version, which is consistently installed
	 * @return an update from the active version to itself when the install added an entry that the configuration
	 * 	lacked or completed an earlier install's permissions, otherwise an outcome that says CAT is up to date
	 * @throws IOException    if a check cannot read its input, or the data version file is reached through a
	 *                        symbolic link
	 * @throws TrustException if the recorded data version is malformed, or the build's migration registry is absent
	 *                        or malformed while the data is older than the build
	 */
	private UpdateResult upToDate(InstallRequest request, Path home, Active active) throws IOException, TrustException
	{
		HarnessSession session = request.session();
		HarnessIntegration integration = session.integration();
		PluginVersion plugin = active.plugin();
		HarnessInstallation installation = integration.installation(home);
		Path versionFolder = installation.versionFolder(plugin);
		Path migrationFile = activation.migrationVersionFile(home);
		DataMigration migration = DataMigration.plan(versionFolder, migrationFile, active.release().orElseThrow(),
			active.release());
		integration.validateConfiguration(home);
		Optional<ConsentRequest> consentRequest = integration.consentRequest(home, request.catLocks());
		boolean consented = false;
		if (consentRequest.isPresent())
		{
			consented = request.consent().grants(consentRequest.get().question());
			if (!consented && consentRequest.get().required())
				return result(Result.REFUSED, active.version(), null, consentRequest.get().question(), List.of());
		}
		PluginInstall steps = new PluginInstall(integration, session.cli(), session.replacer(), waiting);
		Optional<StartupCacheTrainer.TrainingResult> startupCache = Optional.empty();
		PluginInstall.InstalledEntries entries;
		boolean incomplete;
		try
		{
			Map<String, String> environment = policy.command(integration.harness()).orElseThrow().environment();
			Path installer = PluginInstall.installer(versionFolder, windows);
			// Preparing the permissions adds those that the configuration lacks before the entries are installed, so
			// what was missing is read first
			incomplete = Files.exists(state.pendingPermissions(), NOFOLLOW_LINKS) ||
				!integration.permissionsInstalled(environment, home, installer);
			steps.preparePermissions(environment, home, installer);
			activation.installCompanions(home, versionFolder);
			migration.apply(versionFolder, migrationFile.getParent(), migrations, windows);
			// The installer that activated this build could not train its cache and left it to this run
			if (Files.exists(state.pendingTraining(), NOFOLLOW_LINKS))
			{
				startupCache = Optional.of(trainer.train(versionFolder));
				Files.deleteIfExists(state.pendingTraining());
			}
			entries = steps.installEntries(environment, home, installer, installation, request.others(),
				request.catLocks(), request.formerLauncherState(), request.readOnlyFiles(), consented);
		}
		catch (IOException e)
		{
			return stopped(plugin, active, e, versionFolder);
		}
		FolderRetention retention = completion(integration, installation).complete(plugin, request.image());
		Optional<Map<String, Path>> replaced = recordEnvironment(request);
		UpdateResult outcome;
		// An entry that the configuration lacked changes what the harness's next session allows, so the user must hear
		// about the repair and restart the harness
		if (incomplete || entries.added())
		{
			outcome = result(Result.UPDATED, active.version(), active.version(), "CAT was repaired: install added the " +
				"entries that the harness's configuration lacked.", List.of());
		}
		else
			outcome = result(Result.UP_TO_DATE, active.version(), null, "CAT is up to date.", List.of());
		return warnOfSwitch(request, withStartupCache(retention.addedTo(entries.addedTo(outcome)), startupCache).
			withExitDeletions(retention.exitDeletions()), replaced);
	}

	/**
	 * Reports an install that stopped after it began changing the harness.
	 *
	 * @param plugin        the plugin version being installed
	 * @param active        the harness's CAT version before the install
	 * @param failure       why the install stopped
	 * @param versionFolder the version folder of the plugin version
	 * @return the outcome
	 * @throws IOException if the selected version cannot be read after failure
	 */
	private UpdateResult stopped(PluginVersion plugin, Active active, IOException failure, Path versionFolder)
		throws IOException
	{
		InstalledState selected = activation.installed(policy.harnesses().get(activation.harness()));
		String detail;
		List<Path> paths;
		Result outcome;
		if (failure instanceof AccessDeniedException denied)
		{
			outcome = Result.NOT_WRITABLE;
			detail = "Installing CAT " + plugin + " stopped because " +
				denied.getFile() + " is not writable or is in use, perhaps by a running CAT session; run the same install " +
				"command again after closing the session or fixing its permissions.";
			paths = List.of(Path.of(denied.getFile()));
		}
		else
		{
			outcome = Result.FAILED;
			detail = "Installing CAT " + plugin + " stopped: " + FailureText.describe(failure) +
				"; run install again to complete it. Restart the harness to load prepared permissions.";
			paths = List.of(versionFolder);
		}
		return new UpdateResult(outcome, activation.harness(), selected.version(), Optional.ofNullable(active.version()),
			detail, paths, false, keyIds());
	}

	/**
	 * Installs a validated plugin tree into the harness: refuses a version folder that the running installer belongs
	 * to, and a change that needs the user's permission when the user withholds it, then writes the marketplace, asks
	 * the harness to install the version, installs the provider's companion files from the version folder, runs the
	 * data migrations that the release registers after the recorded data version and records each, trains its startup
	 * cache and rewrites the permission entries. The running installer must not run from a folder that the harness may
	 * delete while it registers the version, because its runtime then starts no process; an installer in a version
	 * folder uses {@link #prepare(String, InstallRequest)} instead. Where the harness has another version, the install
	 * first saves what restores that version, and a failure at any later step restores it, registers it again and
	 * deletes what the install added; a first install, and an install of the version that the harness has, restore
	 * nothing.
	 *
	 * @param tree        the validated plugin tree, which this method does not change
	 * @param plugin      the plugin version that the tree states
	 * @param request     the harness and the running installer's plugin folder
	 * @param home        the protected harness home
	 * @param active      the harness's CAT version
	 * @param restoration receives what restores the earlier version after an update succeeds, or empty to delete it
	 * @return the outcome
	 * @throws IOException    if a check cannot read its input
	 * @throws TrustException if the recorded data version is malformed, or the release's migration registry is absent
	 *                        or malformed while the data is older than the release
	 */
	private UpdateResult deliver(Path tree, PluginVersion plugin, InstallRequest request, Path home, Active active,
		Optional<Restoration> restoration) throws IOException, TrustException
	{
		HarnessSession session = request.session();
		HarnessIntegration integration = session.integration();
		String release = plugin.release();
		Path migrationFile = activation.migrationVersionFile(home);
		// Data migrations are registered by release, so the active plugin's build does not matter to them
		DataMigration migration = DataMigration.plan(tree, migrationFile, ReleaseVersion.parse(release),
			active.release());
		HarnessInstallation installation = integration.installation(home);
		Path versionFolder = installation.versionFolder(plugin);
		Path image = real(request.image());
		for (Path written : List.of(versionFolder, integration.marketplaceFolder(home, plugin)))
		{
			if (real(written).equals(image))
			{
				return result(Result.REFUSED, active.version(), null, "Installing CAT " + plugin + " would replace " +
					image + ", which the running installer belongs to; rerun the entry command to repair CAT.",
					List.of(image));
			}
		}
		integration.validateConfiguration(home);
		Optional<ConsentRequest> consentRequest = integration.consentRequest(home, request.catLocks());
		boolean consented = false;
		if (consentRequest.isPresent())
		{
			consented = request.consent().grants(consentRequest.get().question());
			if (!consented && consentRequest.get().required())
				return result(Result.REFUSED, active.version(), null, consentRequest.get().question(), List.of());
		}
		PluginInstall steps = new PluginInstall(integration, session.cli(), session.replacer(), waiting);
		Optional<UpdateSnapshot> snapshot = Optional.empty();
		if (active.plugin() != null && !active.plugin().equals(plugin))
		{
			try
			{
				snapshot = Optional.of(snapshot(installation, tree, plugin, home, session));
			}
			catch (IOException e)
			{
				return new UpdateResult(Result.FAILED, activation.harness(), Optional.of(active.version()),
					Optional.of(active.version()), "Installing CAT " + plugin + " stopped before it changed anything, " +
					"because what restores CAT " + active.version() + " if the update fails could not be saved: " +
					FailureText.describe(e), List.of(state.rollback()), active.consistent(), keyIds());
			}
		}
		Optional<StartupCacheTrainer.TrainingResult> startupCache;
		PluginInstall.InstalledEntries entries;
		boolean registering = false;
		try
		{
			steps.preparePermissions(policy.command(integration.harness()).orElseThrow().environment(), home,
				PluginInstall.installer(versionFolder, windows));
			registering = true;
			steps.deliver(home, tree, plugin);
			activation.installCompanions(home, versionFolder);
			// What these steps need only exists once the harness has registered the version: the version folder that
			// the cache is trained in and the hooks that the harness lists, and the data migrations change data that
			// the earlier version cannot read
			migration.apply(versionFolder, migrationFile.getParent(), migrations, windows);
			startupCache = Optional.of(trainer.train(versionFolder));
			Files.deleteIfExists(state.pendingTraining());
			entries = steps.installEntries(policy.command(integration.harness()).orElseThrow().environment(), home,
				PluginInstall.installer(versionFolder, windows), installation,
				request.others(), request.catLocks(), request.formerLauncherState(), request.readOnlyFiles(), consented);
		}
		catch (IOException e)
		{
			if (snapshot.isPresent())
				return rolledBack(snapshot.get(), e, registering, plugin, active, home, session);
			return stopped(plugin, active, e, versionFolder);
		}
		catch (RuntimeException e)
		{
			if (snapshot.isEmpty())
				throw e;
			return rolledBack(snapshot.get(), e, registering, plugin, active, home, session);
		}
		// A caller that keeps what restores the earlier version checks the release and deletes the older ones when it
		// ends the install, because the installed version's own installer rewrites the entries after this method
		boolean deferred = snapshot.isPresent() && restoration.isPresent();
		FolderRetention retention = new FolderRetention(List.of(), List.of());
		Optional<Map<String, Path>> replaced;
		try
		{
			if (!deferred)
			{
				Optional<String> failure = probe.check(versionFolder, plugin);
				if (failure.isPresent())
				{
					IOException failed = new IOException(failedCheck(plugin, failure.get()));
					if (snapshot.isPresent())
						return rolledBack(snapshot.get(), failed, true, plugin, active, home, session);
					return stopped(plugin, active, failed, versionFolder);
				}
				retention = completion(integration, installation).complete(plugin, request.image());
			}
			replaced = recordEnvironment(request);
		}
		catch (IOException | RuntimeException e)
		{
			if (snapshot.isEmpty())
				throw e;
			return rolledBack(snapshot.get(), e, true, plugin, active, home, session);
		}
		if (snapshot.isPresent())
		{
			if (restoration.isPresent())
			{
				restoration.get().retained = new Retained(snapshot.get(), plugin, active, session, versionFolder,
					request.image(), integration, installation);
			}
			else
				entries = discard(snapshot.get(), entries);
		}
		if (active.version() == null)
		{
			return warnOfSwitch(request, withStartupCache(retention.addedTo(entries.addedTo(result(Result.INSTALLED,
				plugin.toString(), null, "CAT was installed.", List.of()))), startupCache).
				withExitDeletions(retention.exitDeletions()), replaced);
		}
		return warnOfSwitch(request, withStartupCache(retention.addedTo(entries.addedTo(result(Result.UPDATED,
			plugin.toString(), active.version(), "CAT was updated.", List.of()))), startupCache).
			withExitDeletions(retention.exitDeletions()), replaced);
	}

	/**
	 * Returns the sentence that reports a release that failed its check.
	 *
	 * @param plugin the plugin version of the release
	 * @param reason why the check failed
	 * @return the sentence
	 */
	private static String failedCheck(PluginVersion plugin, String reason)
	{
		return "CAT " + plugin + " failed its check: " + reason;
	}

	/**
	 * Returns the completion of an install into the harness.
	 *
	 * @param integration  the harness's integration
	 * @param installation the harness installation
	 * @return the completion
	 */
	private InstallCompletion completion(HarnessIntegration integration, HarnessInstallation installation)
	{
		return new InstallCompletion(integration, installation, data, state, waiting, probe);
	}

	/**
	 * Saves what an update may change of the earlier version's installation: the marketplace and the version copy
	 * folders, whose files the snapshot shares through hard links, and CAT's data directory and the harness's files,
	 * which it copies. The data directory's release cache, the installer's lock, log, copies and its download,
	 * extraction and training scratch folders belong to no version and are left out.
	 *
	 * @param installation the harness's installation
	 * @param tree         the plugin tree that the update delivers
	 * @param plugin       the plugin version that the tree holds
	 * @param home         the protected harness home
	 * @param session      the harness session, whose replacer restores the harness's files
	 * @return the snapshot
	 * @throws IOException if the snapshot cannot be taken
	 */
	private UpdateSnapshot snapshot(HarnessInstallation installation, Path tree, PluginVersion plugin, Path home,
		HarnessSession session) throws IOException
	{
		Path marketplace = installation.marketplaceRoot();
		List<UpdateSnapshot.Tree> trees = new ArrayList<>();
		trees.add(new UpdateSnapshot.Tree(marketplace, true, Set.of()));
		for (Path folder : installation.versionCopyFolders())
		{
			if (!folder.startsWith(marketplace))
				trees.add(new UpdateSnapshot.Tree(folder, true, Set.of()));
		}
		trees.add(new UpdateSnapshot.Tree(data, false, Set.of(data.resolve(ReleaseCache.DIRECTORY), state.lock(),
			state.log(), state.installerCopies(), state.download(), state.extract(), state.trainingScratch(),
			state.rollback())));
		return UpdateSnapshot.take(state.rollback(), trees, session.integration().updatedFiles(home, tree, plugin),
			session.replacer(), waiting);
	}

	/**
	 * Restores the earlier version after an update failed: restores what the snapshot saved, which deletes what the
	 * update added, asks the harness to register the earlier version again when the update had begun registering the
	 * new one, restores the files that this registration rewrote, and requires the harness to report the earlier
	 * version as it did before the update. The snapshot is deleted once the earlier version is restored, and kept
	 * when restoring it fails.
	 *
	 * @param snapshot    the snapshot taken before the update changed anything
	 * @param failure     why the update stopped
	 * @param registering whether the update had begun registering the new version
	 * @param plugin      the plugin version that the update installed
	 * @param active      the harness's CAT version before the update
	 * @param home        the protected harness home
	 * @param session     the harness session
	 * @return the outcome
	 */
	private UpdateResult rolledBack(UpdateSnapshot snapshot, Exception failure, boolean registering,
		PluginVersion plugin, Active active, Path home, HarnessSession session)
	{
		try
		{
			snapshot.restore();
			if (registering)
			{
				session.integration().register(home, active.plugin(), session.cli(), session.replacer());
				snapshot.restore();
			}
			InstalledState restored = activation.installed(home);
			if (!restored.version().equals(Optional.of(active.version())))
			{
				throw new IOException("the harness reports " + restored.version().orElse("no CAT version") +
					" instead of CAT " + active.version());
			}
			if (restored.consistent() != active.consistent())
				throw new IOException("the harness reports CAT " + active.version() + " in another state than before");
		}
		catch (IOException | RuntimeException e)
		{
			return restoreFailed(snapshot, failure, FailureText.describe(e), plugin, active);
		}
		String restoredSentence = "CAT " + active.version() + " was restored as it was before the update";
		UpdateResult outcome;
		if (failure instanceof AccessDeniedException denied)
		{
			outcome = new UpdateResult(Result.NOT_WRITABLE, activation.harness(), Optional.of(active.version()),
				Optional.of(active.version()), "Installing CAT " + plugin + " stopped because " + denied.getFile() +
				" is not writable or is in use, perhaps by a running CAT session; " + restoredSentence + ". Run the " +
				"same install command again after closing the session or fixing its permissions.",
				List.of(Path.of(denied.getFile())), active.consistent(), keyIds());
		}
		else
		{
			outcome = new UpdateResult(Result.FAILED, activation.harness(), Optional.of(active.version()),
				Optional.of(active.version()), "Installing CAT " + plugin + " stopped: " +
				clause(FailureText.describe(failure)) + "; " + restoredSentence + ".", List.of(), active.consistent(),
				keyIds());
		}
		try
		{
			snapshot.discard();
		}
		catch (IOException e)
		{
			return outcome.withWarning("What restored CAT " + active.version() + " could not be deleted from " +
				snapshot.directory() + ": " + FailureText.describe(e));
		}
		return outcome;
	}

	/**
	 * Reports an update that failed and whose earlier version could not be restored. The snapshot is kept, so that
	 * running the install again, which deletes it before it takes its own, can complete the update.
	 *
	 * @param snapshot       the snapshot taken before the update changed anything
	 * @param failure        why the update stopped
	 * @param restoreFailure why restoring the earlier version failed
	 * @param plugin         the plugin version that the update installed
	 * @param active         the harness's CAT version before the update
	 * @return the outcome
	 */
	private UpdateResult restoreFailed(UpdateSnapshot snapshot, Exception failure, String restoreFailure,
		PluginVersion plugin, Active active)
	{
		Optional<String> selected;
		try
		{
			selected = activation.installed(policy.harnesses().get(activation.harness())).version();
		}
		catch (IOException | RuntimeException _)
		{
			selected = Optional.empty();
		}
		return new UpdateResult(Result.FAILED, activation.harness(), selected, Optional.of(active.version()),
			"Installing CAT " + plugin + " stopped: " + clause(FailureText.describe(failure)) + "; restoring CAT " +
				active.version() + " also failed: " + clause(restoreFailure) + ". What restores it is kept in " +
				snapshot.directory() + ".", List.of(snapshot.directory()), false, keyIds());
	}

	/**
	 * Returns a message without its final period, to continue it in a sentence.
	 *
	 * @param message the message, or null
	 * @return the clause
	 */
	private static String clause(String message)
	{
		String text = String.valueOf(message).strip();
		if (text.endsWith("."))
			return text.substring(0, text.length() - 1);
		return text;
	}

	/**
	 * Deletes the snapshot of an update that succeeded. A failure to delete it does not undo the update, and is
	 * reported as a warning, because the next update deletes the snapshot before it takes its own.
	 *
	 * @param snapshot the snapshot
	 * @param entries  the permission entries that the update installed
	 * @return the entries, with the warning when the snapshot could not be deleted
	 */
	private static PluginInstall.InstalledEntries discard(UpdateSnapshot snapshot,
		PluginInstall.InstalledEntries entries)
	{
		try
		{
			snapshot.discard();
			return entries;
		}
		catch (IOException e)
		{
			return entries.withWarning("What would have restored the earlier version could not be deleted from " +
				snapshot.directory() + ": " + FailureText.describe(e));
		}
	}

	/**
	 * Returns an outcome with the result of training the startup cache and its warning, when the installer trained it.
	 *
	 * @param outcome      the outcome
	 * @param startupCache what the training did, or empty when the installer did not train the cache
	 * @return the outcome
	 */
	private static UpdateResult withStartupCache(UpdateResult outcome,
		Optional<StartupCacheTrainer.TrainingResult> startupCache)
	{
		if (startupCache.isEmpty())
			return outcome;
		UpdateResult trained = outcome.withAotCache(startupCache.get().written());
		Optional<String> warning = startupCache.get().warning();
		if (warning.isEmpty())
			return trained;
		return trained.withWarning(warning.get());
	}

	/**
	 * Returns the real path of a file, or its absolute, normalized path when it does not exist.
	 *
	 * @param path the path
	 * @return the path to compare
	 */
	private static Path real(Path path)
	{
		try
		{
			return path.toRealPath();
		}
		catch (IOException _)
		{
			return path.toAbsolutePath().normalize();
		}
	}

	/**
	 * Keeps a release that an install delivers, so that a later install can reuse it without downloading it, and
	 * discards every kept release other than it and the active release. A failure to keep it discards what was kept of
	 * the release and is reported, because the release is installed regardless.
	 *
	 * @param signed  the release's signed manifest
	 * @param archive the release's validated plugin archive
	 * @param active  the harness's CAT version before the install
	 * @return the sentence that reports that the release could not be kept, or empty when it was kept
	 */
	private Optional<String> keep(SignedRelease signed, Path archive, Active active)
	{
		String version = signed.verified().manifest().version().toString();
		try
		{
			cache.keep(version, signed, List.of(archive));
			List<String> kept = new ArrayList<>(List.of(version));
			active.release().ifPresent(release -> kept.add(release.toString()));
			cache.retain(kept);
			return Optional.empty();
		}
		catch (IOException e)
		{
			try
			{
				cache.discard(version);
			}
			catch (IOException discardFailure)
			{
				e.addSuppressed(discardFailure);
			}
			return Optional.of("The release could not be kept for reuse: " + FailureText.describe(e));
		}
	}

	/**
	 * Returns the sentence that reports that the release source could not be reached, when an install used the copy
	 * of the release that the installation keeps.
	 *
	 * @param unreachable the release source's error message when the kept copy was used because the source could not
	 *                    be reached, otherwise empty
	 * @return the sentence, or empty when the kept copy was not used
	 */
	private static Optional<String> keptCopyNote(Optional<String> unreachable)
	{
		return unreachable.map(message -> "The release source could not be reached (" + message + "), so the copy " +
			"of the release that was kept from an earlier install was used.");
	}

	/**
	 * Returns a release's signed manifest: the release source's, and the one that the installation keeps only when the
	 * source cannot be reached and the policy's keys still verify the kept one. The source comes first because a
	 * release that is published again from another commit keeps its tag, and only the source's manifest names the
	 * build that the tag now serves. The result records that the kept manifest was used, so that a caller does not
	 * take it for what the tag serves now.
	 *
	 * @param tag the release tag
	 * @return the release, and the source's error message when the kept manifest was used
	 * @throws IOException    if the release source cannot supply it and the installation keeps no valid copy
	 * @throws TrustException if no key of the policy verifies the source's manifest, or it breaks its format
	 */
	private ObtainedRelease signed(String tag) throws IOException, TrustException
	{
		byte[] manifest;
		byte[] signature;
		try
		{
			manifest = source.manifest(tag);
			signature = source.signature(tag);
		}
		catch (IOException e)
		{
			String version = ReleaseVersion.parse(tag.substring(1)).toString();
			Optional<SignedRelease> kept = cache.release(version, policy);
			if (kept.isPresent())
				return new ObtainedRelease(kept.get(), Optional.of(FailureText.describe(e)));
			throw e;
		}
		return new ObtainedRelease(SignedRelease.verify(manifest, signature, policy), Optional.empty());
	}

	/**
	 * Writes a release's archive: the copy that the installation keeps when it matches the signed manifest, and
	 * otherwise a download from the release source.
	 *
	 * @param tag         the release tag
	 * @param version     the release version
	 * @param asset       the archive's signed entry
	 * @param destination the file to write
	 * @throws IOException    if the archive cannot be obtained
	 * @throws TrustException if the release source refuses the download
	 */
	private void obtain(String tag, String version, ReleaseAsset asset, Path destination)
		throws IOException, TrustException
	{
		if (!cache.archive(version, asset, destination))
			source.download(tag, asset.name(), asset.size(), destination);
	}

	/**
	 * Validates a downloaded archive against its signed manifest entry and extracts it.
	 *
	 * @param download    the directory of downloaded archives
	 * @param extractRoot the directory for extracted trees
	 * @param asset       the archive's manifest entry
	 * @return the archive's extracted top directory
	 * @throws IOException if the archive does not match its entry or cannot be extracted
	 */
	private static Path extract(Path download, Path extractRoot, ReleaseAsset asset) throws IOException
	{
		Path archive = download.resolve(asset.name());
		ReleaseDownload.validate(archive, asset);
		Path extract = StateFiles.createTemporaryDirectory(extractRoot, "release-");
		try (InputStream input = Files.newInputStream(archive))
		{
			TarGzExtractor.extract(input, extract, asset.topDirectory());
		}
		return extract.resolve(asset.topDirectory());
	}

	/**
	 * Refuses an install of an older release when the active release registers a data migration after it. The active
	 * release's migration registry comes from its plugin archive, which its signed manifest authenticates.
	 *
	 * @param older       the older release
	 * @param active      the harness's CAT version, whose release is present
	 * @param download    the directory of downloaded archives
	 * @param extractRoot the directory for extracted trees
	 * @return the refusal, or empty when the older release uses the active release's data structures
	 * @throws IOException    if the active release's archive or registry is invalid
	 * @throws TrustException if the active release is not approved or its registry is malformed
	 */
	private Optional<UpdateResult> refuseDataChange(ReleaseVersion older, Active active, Path download,
		Path extractRoot) throws IOException, TrustException
	{
		ReleaseVersion activeRelease = active.release().orElseThrow();
		String tag = "v" + activeRelease;
		Path activeDownload = StateFiles.createTemporaryDirectory(download, "active-");
		ReleaseAsset asset;
		try
		{
			VerifiedManifest verified = signed(tag).release().verified();
			ReleaseApproval.approveUpdate(verified, policy, activeRelease);
			asset = verified.manifest().findPlugin(activation.harness(), platform).orElse(null);
			if (asset == null)
			{
				return Optional.of(result(Result.REFUSED, active.version(), null, "The active release " +
					activeRelease + " has no plugin for this harness and platform, so its data structures cannot be " +
					"compared with release " + older + ".", List.of()));
			}
			obtain(tag, activeRelease.toString(), asset, activeDownload.resolve(asset.name()));
		}
		catch (IOException e)
		{
			return Optional.of(result(Result.DOWNLOAD_FAILED, active.version(), null, FailureText.describe(e), List.of()));
		}
		Path tree = extract(activeDownload, extractRoot, asset);
		List<String> changes = StagedRelease.migrationsAfter(tree, older, activeRelease);
		if (changes.isEmpty())
			return Optional.empty();
		return Optional.of(result(Result.REFUSED, active.version(), null, "Release " + older + " is older than the " +
			"active release " + activeRelease + ", and CAT's data structures changed between them (" +
			String.join(", ", changes) + "). They are not backward compatible, so installing " + older +
			" would lose data; run install with the active release " + activeRelease + " or a later one instead.",
			List.of()));
	}

	/**
	 * Runs work that stages a release in the harness's scratch directories, deleting them afterwards.
	 *
	 * @param work the staging work
	 * @return the work's outcome, noting a cleanup failure
	 * @throws IOException    if the work fails
	 * @throws TrustException if the work refuses the release
	 */
	private UpdateResult inScratch(ScratchWork work) throws IOException, TrustException
	{
		Path download = state.download();
		Path extractRoot = state.extract();
		StateFiles.createDirectories(download);
		UpdateResult completed = null;
		IOException cleanupFailure = null;
		Exception operationFailure = null;
		try
		{
			completed = work.run(download, extractRoot);
		}
		catch (IOException | TrustException | IllegalArgumentException failure)
		{
			operationFailure = failure;
			throw failure;
		}
		finally
		{
			try
			{
				StateFiles.delete(download);
				StateFiles.delete(extractRoot);
			}
			catch (IOException failure)
			{
				if (operationFailure != null)
					operationFailure.addSuppressed(failure);
				else
					cleanupFailure = failure;
			}
		}
		if (cleanupFailure != null)
		{
			return new UpdateResult(completed.result(), completed.harness(), completed.version(),
				completed.previousVersion(), completed.message(), List.of(download, extractRoot), completed.consistent(),
				completed.keyIds(), completed.aotCache(), completed.exitDeletions(), completed.notices(),
				completed.warnings(), completed.command()).
				withWarning("Temporary cleanup failed: " + FailureText.describe(cleanupFailure));
		}
		return completed;
	}

	/**
	 * Removes only this engine's abandoned download workspaces while the harness lock is held.
	 *
	 * @throws IOException if a stale workspace cannot be removed
	 */
	private void cleanStaleDownloads() throws IOException
	{
		for (Path scratch : List.of(state.download(), state.extract()))
			StateFiles.delete(scratch);
	}

	/**
	 * Records an operation without changing its completed activation outcome if recording fails.
	 *
	 * @param outcome the completed outcome
	 * @return the outcome, including a logging diagnostic when necessary
	 */
	private UpdateResult log(UpdateResult outcome)
	{
		if (!Files.isDirectory(state.directory()))
			return outcome;
		try
		{
			StateFiles.requireNoLinks(state.log());
			String previous = "";
			if (Files.exists(state.log()) && Files.size(state.log()) < 1024 * 1024)
				previous = Files.readString(state.log());
			String entry = clock.instant() + " " + outcome.result() + " " +
				outcome.message().replace('\n', ' ').replace('\r', ' ') + "\n";
			StateFiles.write(state.log(), (previous + entry).getBytes(StandardCharsets.UTF_8));
			return outcome;
		}
		catch (IOException e)
		{
			return outcome.withWarning("The operation log could not be written: " + FailureText.describe(e));
		}
	}

	/**
	 * Builds an outcome with this policy's key identifiers.
	 *
	 * @param outcome the result category
	 * @param version the active version, or null
	 * @param previousVersion previous version, or null
	 * @param message the user-facing explanation
	 * @param paths affected paths
	 * @return the complete outcome
	 */
	private UpdateResult result(Result outcome, String version, String previousVersion, String message, List<Path> paths)
	{
		return new UpdateResult(outcome, activation.harness(), Optional.ofNullable(version),
			Optional.ofNullable(previousVersion), message, paths, outcome != Result.FAILED, keyIds());
	}

	/**
	 * Returns the policy's trusted key names.
	 *
	 * @return the key names
	 */
	private List<String> keyIds()
	{
		return policy.keys().stream().map(TrustedKey::id).toList();
	}

	/**
	 * A release's signed manifest, and whether it came from the installation's kept copy.
	 *
	 * @param release     the signed release
	 * @param unreachable the release source's error message when the release is the kept copy that was used because
	 *                    the source could not be reached, otherwise empty
	 */
	private record ObtainedRelease(SignedRelease release, Optional<String> unreachable)
	{
	}

	/**
	 * What selecting the release of an install found.
	 */
	private sealed interface Selection permits Decided, Selected
	{
	}

	/**
	 * The install ends with an outcome before it stages the release.
	 *
	 * @param outcome the outcome
	 */
	private record Decided(UpdateResult outcome) implements Selection
	{
	}

	/**
	 * The release that the install stages.
	 *
	 * @param tag       the release's tag
	 * @param obtained  the release's signed manifest, and whether it is the kept copy
	 * @param asset     the release's plugin for this harness and platform
	 * @param downgrade true if the release is older than the active release
	 */
	private record Selected(String tag, ObtainedRelease obtained, ReleaseAsset asset, boolean downgrade)
		implements Selection
	{
		/**
		 * Returns the release.
		 *
		 * @return the release
		 */
		ReleaseVersion release()
		{
			return obtained.release().verified().manifest().version();
		}

		/**
		 * Returns the release's plugin version.
		 *
		 * @return the plugin version
		 */
		PluginVersion plugin()
		{
			return obtained.release().verified().manifest().pluginVersion();
		}
	}

	/**
	 * The harness's CAT version before an install.
	 *
	 * @param version    the version that the harness reports, or null when it has none
	 * @param plugin     the reported version as a plugin version, or null when the harness has none or reports a
	 *                   version without a build
	 * @param consistent true if the harness's installation of the version is complete
	 */
	private record Active(String version, PluginVersion plugin, boolean consistent)
	{
		/**
		 * Returns the release of the active plugin.
		 *
		 * @return the release, or empty when the harness has no plugin version with a build
		 * @throws IllegalArgumentException if the release is malformed
		 */
		Optional<ReleaseVersion> release()
		{
			if (plugin == null)
				return Optional.empty();
			try
			{
				return Optional.of(ReleaseVersion.parse(plugin.release()));
			}
			catch (TrustException e)
			{
				throw new IllegalArgumentException(e.getMessage(), e);
			}
		}

		/**
		 * Indicates whether the harness already has a build consistently installed.
		 *
		 * @param candidate the build
		 * @return true if the harness's version is {@code candidate} and its installation is complete
		 */
		boolean isUpToDate(PluginVersion candidate)
		{
			return candidate.equals(plugin) && consistent;
		}
	}

	/**
	 * An install that runs while the harness lock is held.
	 */
	@FunctionalInterface
	private interface HomeWork
	{
		/**
		 * Runs the install.
		 *
		 * @param home the protected harness home
		 * @return the outcome
		 * @throws IOException    if the install fails
		 * @throws TrustException if the install is refused
		 */
		UpdateResult run(Path home) throws IOException, TrustException;
	}

	/**
	 * An operation that runs while the harness lock is held.
	 *
	 * @param <T> the type of the operation's result
	 */
	@FunctionalInterface
	private interface LockedWork<T>
	{
		/**
		 * Runs the operation.
		 *
		 * @param home the protected harness home
		 * @return the result
		 * @throws IOException    if the operation fails
		 * @throws TrustException if the operation is refused
		 */
		T run(Path home) throws IOException, TrustException;
	}

	/**
	 * Stages a release in the harness's scratch directories.
	 */
	@FunctionalInterface
	private interface ScratchWork
	{
		/**
		 * Stages and activates the release.
		 *
		 * @param download    the directory for downloaded archives
		 * @param extractRoot the directory for extracted trees, which does not exist yet
		 * @return the outcome
		 * @throws IOException    if staging or activation fails
		 * @throws TrustException if the release is refused
		 */
		UpdateResult run(Path download, Path extractRoot) throws IOException, TrustException;
	}

	/**
	 * The outcome of an install that keeps what restores the earlier version after an update succeeds, until the
	 * caller keeps the update or restores the earlier version.
	 */
	public final class Restorable
	{
		private final UpdateResult outcome;
		private final Optional<Retained> retained;

		/**
		 * Creates the outcome.
		 *
		 * @param outcome  the outcome of the install
		 * @param retained what restores the earlier version, or empty when the install kept nothing: it installed into a
		 *                 harness without another version, or it failed and did what its failure needs
		 */
		private Restorable(UpdateResult outcome, Optional<Retained> retained)
		{
			this.outcome = outcome;
			this.retained = retained;
		}

		/**
		 * Returns the outcome of the install.
		 *
		 * @return the outcome
		 */
		public UpdateResult outcome()
		{
			return outcome;
		}

		/**
		 * Returns whether the install kept what restores the earlier version.
		 *
		 * @return true if {@link #restore(String)} can restore the earlier version
		 */
		public boolean restorable()
		{
			return retained.isPresent();
		}

		/**
		 * Keeps the update: deletes what would have restored the earlier version, under the harness lock.
		 *
		 * @param result the outcome to report, which this method adds a warning to when the deletion fails
		 * @return the outcome to report
		 * @throws NullPointerException if {@code result} is null
		 */
		public UpdateResult keep(UpdateResult result)
		{
			requireThat(result, "result").isNotNull();
			if (retained.isEmpty())
				return result;
			Retained kept = retained.get();
			return operate(locked -> result.withWarning("The new release was not checked and no older release " +
					"was deleted, and what would have restored the earlier version stays in " +
					kept.snapshot().directory() + ": " + locked.message()),
				home -> keepChecked(kept, result, home));
		}

		/**
		 * Restores the earlier version, under the harness lock, after a step that the caller ran following the install
		 * failed: restores what the install saved, registers the earlier version again and requires the harness to
		 * report it as before.
		 *
		 * @param failure why the step failed, one or more sentences
		 * @return the outcome, which reports the failure and either the restored earlier version or that restoring it
		 *         failed too
		 * @throws NullPointerException  if {@code failure} is null
		 * @throws IllegalStateException if the install kept nothing that restores the earlier version
		 */
		public UpdateResult restore(String failure)
		{
			requireThat(failure, "failure").isNotNull();
			if (retained.isEmpty())
				throw new IllegalStateException("The install kept nothing that restores the earlier version");
			Retained kept = retained.get();
			IOException stopped = new IOException(failure);
			return operate(locked -> restoreFailed(kept.snapshot(), stopped, locked.message(), kept.plugin(),
					kept.active()),
				home -> log(rolledBack(kept.snapshot(), stopped, true, kept.plugin(), kept.active(), home,
					kept.session())));
		}
	}

	/**
	 * Ends an update that the caller keeps: checks the new release, which restores the earlier version when the check
	 * fails, and otherwise deletes the older releases and what would have restored the earlier version. Before this
	 * step the caller has rewritten the entries with the installed version's own installer, so the check sees the
	 * installation as the harness will use it.
	 *
	 * @param kept   what restores the earlier version
	 * @param result the outcome to report
	 * @param home   the protected harness home
	 * @return the outcome to report
	 */
	private UpdateResult keepChecked(Retained kept, UpdateResult result, Path home)
	{
		Optional<String> failure = probe.check(kept.versionFolder(), kept.plugin());
		if (failure.isPresent())
		{
			return log(rolledBack(kept.snapshot(), new IOException(failedCheck(kept.plugin(), failure.get())), true,
				kept.plugin(), kept.active(), home, kept.session()));
		}
		UpdateResult outcome = result;
		try
		{
			FolderRetention retention = completion(kept.integration(), kept.installation()).complete(kept.plugin(),
				kept.running());
			List<Path> exitDeletions = new ArrayList<>(result.exitDeletions());
			exitDeletions.addAll(retention.exitDeletions());
			outcome = retention.addedTo(result).withExitDeletions(exitDeletions);
		}
		catch (IOException e)
		{
			outcome = outcome.withWarning("The older releases could not be deleted: " + FailureText.describe(e));
		}
		return withSnapshotDiscarded(kept.snapshot(), outcome);
	}

	/**
	 * Deletes the snapshot of an update that the caller kept.
	 *
	 * @param snapshot the snapshot
	 * @param result   the outcome to report
	 * @return the outcome, with a warning when the snapshot could not be deleted
	 */
	private static UpdateResult withSnapshotDiscarded(UpdateSnapshot snapshot, UpdateResult result)
	{
		try
		{
			snapshot.discard();
			return result;
		}
		catch (IOException e)
		{
			return result.withWarning("What would have restored the earlier version could not be deleted from " +
				snapshot.directory() + ": " + FailureText.describe(e));
		}
	}

	/**
	 * Receives what restores the earlier version after an update succeeds, for a caller that keeps it.
	 */
	private static final class Restoration
	{
		/**
		 * What restores the earlier version, or null until an update succeeds.
		 */
		private Retained retained;
	}

	/**
	 * What restores the earlier version after an update succeeded, and what ends the update once the caller keeps it.
	 *
	 * @param snapshot      the snapshot taken before the update changed anything
	 * @param plugin        the plugin version that the update installed
	 * @param active        the harness's CAT version before the update
	 * @param session       the harness session
	 * @param versionFolder the version folder of the plugin version that the update installed, which the check runs
	 * @param running       the plugin folder that the running installer belongs to
	 * @param integration   the harness's integration
	 * @param installation  the harness installation
	 */
	private record Retained(UpdateSnapshot snapshot, PluginVersion plugin, Active active, HarnessSession session,
		Path versionFolder, Path running, HarnessIntegration integration, HarnessInstallation installation)
	{
	}
}
