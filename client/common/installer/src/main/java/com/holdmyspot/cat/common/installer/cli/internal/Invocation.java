package com.holdmyspot.cat.common.installer.cli.internal;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static java.nio.charset.StandardCharsets.UTF_8;
import static java.nio.file.LinkOption.NOFOLLOW_LINKS;

import com.holdmyspot.cat.common.ExecutableFiles;
import com.holdmyspot.cat.common.FileReplacer;
import com.holdmyspot.cat.common.Platform;
import com.holdmyspot.cat.common.Waiting;
import com.holdmyspot.cat.common.installation.CapacityLocks;
import com.holdmyspot.cat.common.installation.HarnessInstallation;
import com.holdmyspot.cat.common.installation.PluginVersion;
import com.holdmyspot.cat.common.installer.activation.CommandResult;
import com.holdmyspot.cat.common.installer.activation.HarnessCommand;
import com.holdmyspot.cat.common.installer.activation.HarnessIntegration;
import com.holdmyspot.cat.common.installer.activation.InstalledState;
import com.holdmyspot.cat.common.installer.activation.PluginActivation;
import com.holdmyspot.cat.common.installer.cli.internal.Arguments.Operation;
import com.holdmyspot.cat.common.installer.engine.Consent;
import com.holdmyspot.cat.common.installer.engine.EnvironmentRecord;
import com.holdmyspot.cat.common.installer.engine.FolderRetention;
import com.holdmyspot.cat.common.installer.engine.HttpsReleaseSource;
import com.holdmyspot.cat.common.installer.engine.HarnessSession;
import com.holdmyspot.cat.common.installer.engine.InstallCompletion;
import com.holdmyspot.cat.common.installer.engine.InstallEnvironment;
import com.holdmyspot.cat.common.installer.engine.InstallRequest;
import com.holdmyspot.cat.common.installer.engine.InstallerCopy;
import com.holdmyspot.cat.common.installer.engine.ReadOnlyHomeFiles;
import com.holdmyspot.cat.common.installer.engine.UninstallResult;
import com.holdmyspot.cat.common.installer.engine.Uninstaller;
import com.holdmyspot.cat.common.installer.engine.UpdateEngine;
import com.holdmyspot.cat.common.installer.engine.UpdateResult;
import com.holdmyspot.cat.common.installer.engine.UpdateResult.Result;
import com.holdmyspot.cat.common.installer.engine.InstallerState;
import com.holdmyspot.cat.common.installer.engine.PermissionRecord;
import com.holdmyspot.cat.common.installer.engine.PluginInstall;
import com.holdmyspot.cat.common.installer.engine.Preparation;
import com.holdmyspot.cat.common.installer.engine.ProcessElevation;
import com.holdmyspot.cat.common.installer.engine.ProcessMigrationRunner;
import com.holdmyspot.cat.common.installer.engine.ReleaseConnection;
import com.holdmyspot.cat.common.installer.engine.ReleaseProbe;
import com.holdmyspot.cat.common.installer.engine.StagedInstall;
import com.holdmyspot.cat.common.installer.engine.StartupCacheWarnings;
import com.holdmyspot.cat.common.installer.engine.internal.FailureText;
import com.holdmyspot.cat.common.installer.trust.ReleaseVersion;
import com.holdmyspot.cat.common.runner.PluginDirectory;
import com.holdmyspot.cat.common.installer.trust.TrustException;
import com.holdmyspot.cat.common.installer.trust.TrustPolicy;
import com.holdmyspot.cat.common.installer.trust.TrustedKey;
import com.holdmyspot.cat.common.release.EntryCommand;
import com.holdmyspot.cat.common.runner.policy.ProcessDescription;
import java.io.IOException;
import java.io.PrintStream;
import java.net.URI;
import java.nio.file.AccessDeniedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.StringJoiner;
import java.util.function.BooleanSupplier;
import java.util.stream.Collectors;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * Owns one installer process's explicit inputs, output streams and command dispatch. An installer that runs from a
 * version folder acts only on the harness whose version folders contain it, except that it installs CAT, of its own
 * release, into another harness that has none.
 */
public final class Invocation
{
	/**
	 * The reason that a home which a nested session's runner installed CAT into is only reported, never changed.
	 */
	private static final String RUNNER_INSTALLED = "CAT is installed by the runner of a nested session, which " +
		"this installer cannot update or repair.";
	/**
	 * The connection deadline for the fixed policy release source.
	 */
	private static final Duration CONNECT_LIMIT = Duration.ofSeconds(30);
	/**
	 * The deadline for one release download request.
	 */
	private static final Duration REQUEST_LIMIT = Duration.ofMinutes(5);
	private final Path image;
	private final Platform platform;
	private final Map<String, String> environment;
	private final List<ProcessDescription> ancestors;
	private final EntryCommand entryCommand;
	private final List<PluginActivation> activations;
	private final List<HarnessIntegration> integrations;
	private final HarnessCliFactory cliFactory;
	private final Clock clock;
	private final Waiting waiting;
	private final FileReplacer replacer;
	private final Terminal terminal;
	private final ProcessStarter starter;
	private final ReleaseSources sources;
	private final InstallerProcess installers;
	private final BooleanSupplier elevation;
	private final PrintStream stdout;
	private final PrintStream stderr;
	private final JsonMapper mapper = JsonMapper.builder().build();
	/**
	 * The plugin data folder of the installation that the running installer belongs to, once it is known.
	 */
	private Path resolvedData;
	/**
	 * The harness of the installation that the running installer belongs to, once it is known.
	 */
	private String resolvedHarness;
	/**
	 * The user's home directory, which the environment names in the platform's home variable, as it does for the
	 * runtime; known once install, uninstall or {@code status --verbose} has checked that the environment sets it, and
	 * null for an uninstall whose environment does not set it.
	 */
	private Path userHome;
	/**
	 * The folder that the user ran the installer from, or null if it is not known.
	 */
	private final Path workingDirectory;
	/**
	 * The permission and sandbox entries that the report to a person lists, once the operation that lists them has
	 * read them.
	 */
	private ReportedEntries reportedEntries;
	/**
	 * Whether the result is described to a person instead of printed as JSON: unless the command line asks for
	 * {@code --json}.
	 */
	private boolean describesToPerson;
	/**
	 * The harness installation that an install changes and the CAT version that it had before the install, once the
	 * install has read it, so that a failure says which version the install left installed; null for other
	 * operations and before it is known.
	 */
	private InstallTarget installTarget;
	/**
	 * The warnings of the startup cache trainings that the operation ran, which a failure's result lists too.
	 */
	private final StartupCacheWarnings startupCacheWarnings = new StartupCacheWarnings();

	/**
	 * Creates one process invocation that downloads releases over HTTPS, with its other boundaries explicit.
	 *
	 * @param image        the plugin folder that the running installer runs from: the extracted plugin archive for
	 *                     install, otherwise the version folder of the installed plugin
	 * @param platform     the running platform
	 * @param environment  the boundary-captured environment; routine path authority never comes from this map
	 * @param ancestors    the processes that run the installer, from its parent up, which show whether a session of a
	 *                     harness runs it
	 * @param accountHome  the home directory that the user database records for the account that runs the installer,
	 *                     or null if it cannot be determined; a message that tells the user to run the CAT entry
	 *                     command writes the environment's {@code HOME} into it unless {@code HOME} is this directory
	 * @param workingDirectory the absolute folder that the user ran the installer from, whose project's sandbox
	 *                     settings an install that replaces the recorded harness program reads, or null if it is not
	 *                     known
	 * @param activations  the installed activation services
	 * @param integrations the installed harness integration services
	 * @param cliFactory   runs the recorded harness program
	 * @param clock        supplies UTC diagnostic times
	 * @param waiting      creates pauses between installer lock attempts and between the attempts to start an
	 *                     extracted installer launcher
	 * @param replacer     atomically replaces installed files, with platform-appropriate retry waiting
	 * @param terminal     asks the user whether they allow a change that needs their permission
	 * @param starter      starts the program that deletes, once the installer's process has exited, the folders that
	 *                     it cannot delete while it runs
	 * @param stdout       receives exactly one JSON result where the command asks for {@code --json}, and otherwise a
	 *                     report to a person
	 * @param stderr       receives human diagnostics
	 * @throws NullPointerException if any of the arguments are null
	 */
	public Invocation(Path image, Platform platform, Map<String, String> environment,
		List<ProcessDescription> ancestors, Path accountHome,
		Path workingDirectory, List<PluginActivation> activations, List<HarnessIntegration> integrations,
		HarnessCliFactory cliFactory, Clock clock, Waiting waiting, FileReplacer replacer, Terminal terminal,
		ProcessStarter starter,
		PrintStream stdout, PrintStream stderr)
	{
		this(image, platform, environment, ancestors, accountHome, workingDirectory, activations, integrations,
			cliFactory, clock, waiting, replacer, terminal, starter, ProcessElevation::isElevated, stdout, stderr);
	}

	/**
	 * Creates one process invocation that downloads releases over HTTPS, with its other boundaries explicit,
	 * including the check of administrative rights, for isolated tests.
	 *
	 * @param image        the plugin folder that the running installer runs from: the extracted plugin archive for
	 *                     install, otherwise the version folder of the installed plugin
	 * @param platform     the running platform
	 * @param environment  the boundary-captured environment; routine path authority never comes from this map
	 * @param ancestors    the processes that run the installer, from its parent up, which show whether a session of a
	 *                     harness runs it
	 * @param accountHome  the home directory that the user database records for the account that runs the installer,
	 *                     or null if it cannot be determined; a message that tells the user to run the CAT entry
	 *                     command writes the environment's {@code HOME} into it unless {@code HOME} is this directory
	 * @param workingDirectory the absolute folder that the user ran the installer from, whose project's sandbox
	 *                     settings an install that replaces the recorded harness program reads, or null if it is not
	 *                     known
	 * @param activations  the installed activation services
	 * @param integrations the installed harness integration services
	 * @param cliFactory   runs the recorded harness program
	 * @param clock        supplies UTC diagnostic times
	 * @param waiting      creates pauses between installer lock attempts and between the attempts to start an
	 *                     extracted installer launcher
	 * @param replacer     atomically replaces installed files, with platform-appropriate retry waiting
	 * @param terminal     asks the user whether they allow a change that needs their permission
	 * @param starter      starts the program that deletes, once the installer's process has exited, the folders that
	 *                     it cannot delete while it runs
	 * @param elevation    tells whether this process runs with administrative rights, which decides whether startup
	 *                     cache training launches
	 * @param stdout       receives exactly one JSON result where the command asks for {@code --json}, and otherwise a
	 *                     report to a person
	 * @param stderr       receives human diagnostics
	 * @throws NullPointerException if any of the arguments are null
	 */
	public Invocation(Path image, Platform platform, Map<String, String> environment,
		List<ProcessDescription> ancestors, Path accountHome,
		Path workingDirectory, List<PluginActivation> activations, List<HarnessIntegration> integrations,
		HarnessCliFactory cliFactory, Clock clock, Waiting waiting, FileReplacer replacer, Terminal terminal,
		ProcessStarter starter, BooleanSupplier elevation, PrintStream stdout, PrintStream stderr)
	{
		this(image, platform, environment, ancestors, accountHome, workingDirectory, activations, integrations,
			cliFactory, clock, waiting, replacer, terminal, starter,
			releaseBaseUrl -> new HttpsReleaseSource(releaseBaseUrl, environment,
				CONNECT_LIMIT, REQUEST_LIMIT), new InstallerProcess(platform, environment,
				ExecutableFiles.retrying(waiting)), elevation, stdout, stderr);
	}

	/**
	 * Creates one process invocation with explicit boundaries, including the release source and the runner of another
	 * version folder's installer, for isolated tests.
	 *
	 * @param image        the plugin folder that the running installer runs from: the extracted plugin archive for
	 *                     install, otherwise the version folder of the installed plugin
	 * @param platform     the running platform
	 * @param environment  the boundary-captured environment; routine path authority never comes from this map
	 * @param ancestors    the processes that run the installer, from its parent up, which show whether a session of a
	 *                     harness runs it
	 * @param accountHome  the home directory that the user database records for the account that runs the installer,
	 *                     or null if it cannot be determined; a message that tells the user to run the CAT entry
	 *                     command writes the environment's {@code HOME} into it unless {@code HOME} is this directory
	 * @param workingDirectory the absolute folder that the user ran the installer from, whose project's sandbox
	 *                     settings an install that replaces the recorded harness program reads, or null if it is not
	 *                     known
	 * @param activations  the installed activation services
	 * @param integrations the installed harness integration services
	 * @param cliFactory   runs the recorded harness program
	 * @param clock        supplies UTC diagnostic times
	 * @param waiting      creates pauses between installer lock attempts
	 * @param replacer     atomically replaces installed files, with platform-appropriate retry waiting
	 * @param terminal     asks the user whether they allow a change that needs their permission
	 * @param starter      starts the program that deletes, once the installer's process has exited, the folders that
	 *                     it cannot delete while it runs
	 * @param sources      opens the release source at a policy's release location
	 * @param installers   runs the installer of the version folder that an install of another version installed
	 * @param stdout       receives exactly one JSON result where the command asks for {@code --json}, and otherwise a
	 *                     report to a person
	 * @param stderr       receives human diagnostics
	 * @throws NullPointerException if any of the arguments are null
	 */
	public Invocation(Path image, Platform platform, Map<String, String> environment,
		List<ProcessDescription> ancestors, Path accountHome,
		Path workingDirectory, List<PluginActivation> activations, List<HarnessIntegration> integrations,
		HarnessCliFactory cliFactory, Clock clock, Waiting waiting, FileReplacer replacer, Terminal terminal,
		ProcessStarter starter,
		ReleaseSources sources, InstallerProcess installers, PrintStream stdout, PrintStream stderr)
	{
		this(image, platform, environment, ancestors, accountHome, workingDirectory, activations, integrations,
			cliFactory, clock, waiting, replacer, terminal, starter, sources, installers, ProcessElevation::isElevated,
			stdout, stderr);
	}

	/**
	 * Creates one process invocation with explicit boundaries, including the release source, the runner of another
	 * version folder's installer and the check of administrative rights, for isolated tests.
	 *
	 * @param image        the plugin folder that the running installer runs from: the extracted plugin archive for
	 *                     install, otherwise the version folder of the installed plugin
	 * @param platform     the running platform
	 * @param environment  the boundary-captured environment; routine path authority never comes from this map
	 * @param ancestors    the processes that run the installer, from its parent up, which show whether a session of a
	 *                     harness runs it
	 * @param accountHome  the home directory that the user database records for the account that runs the installer,
	 *                     or null if it cannot be determined; a message that tells the user to run the CAT entry
	 *                     command writes the environment's {@code HOME} into it unless {@code HOME} is this directory
	 * @param workingDirectory the absolute folder that the user ran the installer from, whose project's sandbox
	 *                     settings an install that replaces the recorded harness program reads, or null if it is not
	 *                     known
	 * @param activations  the installed activation services
	 * @param integrations the installed harness integration services
	 * @param cliFactory   runs the recorded harness program
	 * @param clock        supplies UTC diagnostic times
	 * @param waiting      creates pauses between installer lock attempts
	 * @param replacer     atomically replaces installed files, with platform-appropriate retry waiting
	 * @param terminal     asks the user whether they allow a change that needs their permission
	 * @param starter      starts the program that deletes, once the installer's process has exited, the folders that
	 *                     it cannot delete while it runs
	 * @param sources      opens the release source at a policy's release location
	 * @param installers   runs the installer of the version folder that an install of another version installed
	 * @param elevation    tells whether this process runs with administrative rights, which decides whether startup
	 *                     cache training launches
	 * @param stdout       receives exactly one JSON result where the command asks for {@code --json}, and otherwise a
	 *                     report to a person
	 * @param stderr       receives human diagnostics
	 * @throws NullPointerException if any of the arguments are null
	 */
	public Invocation(Path image, Platform platform, Map<String, String> environment,
		List<ProcessDescription> ancestors, Path accountHome,
		Path workingDirectory, List<PluginActivation> activations, List<HarnessIntegration> integrations,
		HarnessCliFactory cliFactory, Clock clock, Waiting waiting, FileReplacer replacer, Terminal terminal,
		ProcessStarter starter, ReleaseSources sources, InstallerProcess installers, BooleanSupplier elevation,
		PrintStream stdout, PrintStream stderr)
	{
		requireThat(elevation, "elevation").isNotNull();
		requireThat(image, "image").isNotNull();
		requireThat(platform, "platform").isNotNull();
		requireThat(cliFactory, "cliFactory").isNotNull();
		requireThat(clock, "clock").isNotNull();
		requireThat(waiting, "waiting").isNotNull();
		requireThat(replacer, "replacer").isNotNull();
		requireThat(terminal, "terminal").isNotNull();
		requireThat(starter, "starter").isNotNull();
		requireThat(sources, "sources").isNotNull();
		requireThat(installers, "installers").isNotNull();
		requireThat(stdout, "stdout").isNotNull();
		requireThat(stderr, "stderr").isNotNull();
		this.image = image;
		this.platform = platform;
		this.environment = Map.copyOf(environment);
		this.ancestors = List.copyOf(ancestors);
		this.entryCommand = new EntryCommand(platform, this.environment, accountHome);
		if (workingDirectory != null)
			requireThat(workingDirectory, "workingDirectory").isAbsolute();
		this.workingDirectory = workingDirectory;
		this.activations = List.copyOf(activations);
		this.integrations = List.copyOf(integrations);
		this.cliFactory = cliFactory;
		this.clock = clock;
		this.waiting = waiting;
		this.replacer = replacer;
		this.terminal = terminal;
		this.starter = starter;
		this.sources = sources;
		this.installers = installers;
		this.elevation = elevation;
		this.stdout = stdout;
		this.stderr = stderr;
	}

	/**
	 * Runs one complete command, reporting every operational failure as one JSON result where the command asks for
	 * {@code --json}, and otherwise as a report to a person.
	 *
	 * @param args the complete argument vector
	 * @return the documented shell exit status
	 */
	public int run(String[] args)
	{
		Set<String> harnesses = activations.stream().map(PluginActivation::harness).collect(Collectors.toSet());
		Arguments arguments;
		try
		{
			arguments = Arguments.parse(args, harnesses);
			describesToPerson = !arguments.json();
		}
		catch (IllegalArgumentException e)
		{
			describesToPerson = !Arrays.asList(args).contains("--json");
			return print(failure(Result.USAGE, "unknown", e.getMessage(), List.of()), null, null);
		}
		try
		{
			return execute(arguments);
		}
		catch (AccessDeniedException e)
		{
			Path denied = image;
			if (e.getFile() != null)
				denied = Path.of(e.getFile());
			if (arguments.operation() == Operation.STATUS)
			{
				return print(failure(Result.REFUSED, selectedHarness(arguments),
					"The installer cannot read " + denied + "; check its read permissions.", List.of(denied)), arguments,
					null);
			}
			return print(failure(Result.NOT_WRITABLE, selectedHarness(arguments),
				"The installer cannot write " + denied + "; check its permissions.", List.of(denied)), arguments, null);
		}
		catch (TrustException e)
		{
			return print(failure(Result.REFUSED, selectedHarness(arguments), e.getMessage(), List.of()), arguments,
				null);
		}
		catch (Exception e)
		{
			return print(unexpectedFailure(arguments, e), arguments, null);
		}
	}

	/**
	 * Describes an exception that no operation step anticipated. {@code status}, which never writes, is refused, and
	 * every other operation may have changed installed state before it stopped, which its next run repairs.
	 *
	 * @param arguments the validated operation
	 * @param cause     the exception
	 * @return the failure result, listing only the recovery files that exist
	 */
	private UpdateResult unexpectedFailure(Arguments arguments, Exception cause)
	{
		String harness = selectedHarness(arguments);
		String operation = arguments.operation().name().toLowerCase(Locale.ROOT);
		String message = "The installer could not complete " + operation + ": " + FailureText.describe(cause);
		List<Path> journals = List.of();
		if (resolvedData != null)
			journals = List.of(resolvedData.resolve("state/uninstall.json")).stream().filter(Files::exists).toList();
		return switch (arguments.operation())
		{
			case STATUS -> failure(Result.REFUSED, harness, message, journals);
			case INSTALL -> failure(Result.FAILED, harness, message + "; " +
				Locations.rerunEntryCommand(entryCommand, harness) + " to continue.", journals);
			case UNINSTALL -> failure(Result.FAILED, harness, message + "; run the same " + operation +
				" command again to continue.", journals);
		};
	}

	/**
	 * Selects install, or an operation on the installation whose version folder the running installer runs from.
	 *
	 * @param arguments the validated operation
	 * @return its printed result's status
	 * @throws IOException    if installation files cannot be read or replaced
	 * @throws TrustException if install, the running installer's location or policy validation refuses the operation
	 */
	private int execute(Arguments arguments) throws IOException, TrustException
	{
		if (arguments.operation() == Operation.INSTALL)
			return install(arguments);

		Locations locations = Locations.installed(image, integrations);
		resolvedData = locations.data();
		resolvedHarness = locations.harness();
		String own = locations.harness();
		if (!arguments.harness().isEmpty() && !arguments.harness().equals(own))
			return print(otherHarness(own, arguments.harness()), arguments, locations);
		if (runnerInstalled(locations.policy()))
		{
			if (arguments.operation() == Operation.STATUS)
				return runnerInstalledStatus(arguments, locations);
			return print(runnerRefusal(own, locations.policy()), arguments, locations);
		}
		if (arguments.operation() == Operation.UNINSTALL && Files.notExists(locations.policy(), NOFOLLOW_LINKS))
			return uninstallWithoutPolicy(arguments, locations);
		Managed managed = manage(own, locations.policy(), arguments.operation() == Operation.STATUS);
		if (managed.refusal() != null)
			return print(managed.refusal(), arguments, locations);
		if (arguments.operation() == Operation.STATUS)
		{
			// Status checks the entries that name the user's home folder only when the environment gives it
			Optional<UpdateResult> homeRefusal = readUserHome(own);
			try (ReleaseConnection source = sources.open(managed.policy().releaseBaseUrl()))
			{
				UpdateEngine engine = new UpdateEngine(locations.data(), managed.policy(), source, managed.activation(),
					platform.id(), clock, waiting, elevation, startupCacheWarnings, probe());
				HarnessIntegration integration = integrations.stream().
					filter(candidate -> candidate.harness().equals(own)).findFirst().orElseThrow();
				UpdateResult status;
				if (homeRefusal.isPresent())
					status = engine.status(integration);
				else
				{
					status = engine.status(integration, installEnvironment(own,
						ConsentCommand.launcher(locations.image(), platform) + " install --harness " + own,
						ConsentCommand.launcher(locations.image(), platform) + " --switch-environment install --harness " +
							own), otherInstallations(own), CapacityLocks.root(userHome), ReadOnlyHomeFiles.in(userHome));
				}
				ObjectNode object = encode(status);
				if (status.result() == Result.STATUS && status.version().isPresent())
				{
					Optional<String> update = findUpdateCommand(managed, locations, status, integration);
					if (update.isPresent())
						object.put("update_command", update.get());
					else
					{
						object.put("message", status.message() + " No existing installed launcher has matching configured " +
							"update permissions. Run the CAT installation entry command in your own terminal to repair " +
							"the installation, then restart the harness.");
					}
				}
				if (arguments.verbose() && status.version().isPresent())
				{
					// The report abbreviates the user's home folder in the entries' paths
					if (homeRefusal.isPresent())
						return print(homeRefusal.get(), arguments, locations);
					addRecordedEntries(object, locations, managed.home());
				}
				return print(status, object, arguments, locations);
			}
		}
		// Uninstall removes the user's own files that hold a secret for the harness's CAT sessions alone
		Optional<UpdateResult> homeRefusal = readUninstallHome(own);
		if (homeRefusal.isPresent())
			return print(homeRefusal.get(), arguments, locations);
		HarnessSession session = managed.session();
		UninstallResult result = new Uninstaller(locations.data(), managed.policy(), managed.activation(), session,
			locations.image(), userHome, clock, waiting).uninstall(arguments.deleteData());
		return printUninstall(result, arguments, locations);
	}

	/**
	 * Returns whether a home holds an installation that a nested session's runner made: it has no policy, and it has
	 * the runner's marker.
	 *
	 * @param policyFile the installation's policy file
	 * @return {@code true} if the policy is missing and the marker exists
	 */
	private static boolean runnerInstalled(Path policyFile)
	{
		return Files.notExists(policyFile, NOFOLLOW_LINKS) &&
			Files.isRegularFile(policyFile.resolveSibling(HarnessInstallation.RUNNER_MARKER), NOFOLLOW_LINKS);
	}

	/**
	 * Returns the refusal of an operation that changes an installation which a nested session's runner made.
	 *
	 * @param own        the harness
	 * @param policyFile the installation's policy file, which does not exist
	 * @return the refusal
	 */
	private static UpdateResult runnerRefusal(String own, Path policyFile)
	{
		return failure(Result.REFUSED, own, RUNNER_INSTALLED + " It has no installer policy, so install, update and " +
			"uninstall refuse there.", List.of(policyFile.resolveSibling(HarnessInstallation.RUNNER_MARKER)));
	}

	/**
	 * Reports the version of CAT that a nested session's runner installed, without contacting the release source.
	 *
	 * @param arguments the validated status operation
	 * @param locations the installation identified by the running version folder
	 * @return the printed result's status
	 * @throws IOException if the installation state cannot be read
	 */
	private int runnerInstalledStatus(Arguments arguments, Locations locations) throws IOException
	{
		String own = locations.harness();
		Optional<PluginActivation> activation = activations.stream().
			filter(provider -> provider.harness().equals(own)).findFirst();
		if (activation.isEmpty())
		{
			return print(failure(Result.REFUSED, own, "This installer has no plugin provider for " + own + ".",
				List.of()), arguments, locations);
		}
		InstalledState installed = activation.get().installed(locations.installation().home());
		List<String> warnings = List.of();
		if (!installed.consistent())
			warnings = List.of("Its installation state is incomplete.");
		UpdateResult status = new UpdateResult(Result.STATUS, own, installed.version(), Optional.empty(),
			RUNNER_INSTALLED, List.of(), installed.consistent(), List.of()).withWarnings(warnings);
		return print(status, encode(status), arguments, locations);
	}

	/**
	 * Removes the installation identified by the running version folder when its policy is missing.
	 *
	 * @param arguments the validated uninstall operation
	 * @param locations the installation identified by the running version folder
	 * @return the reported uninstall outcome's exit status
	 */
	private int uninstallWithoutPolicy(Arguments arguments, Locations locations)
	{
		String own = locations.harness();
		Optional<PluginActivation> activation = activations.stream().filter(provider -> provider.harness().equals(own)).
			findFirst();
		if (activation.isEmpty())
		{
			return print(failure(Result.REFUSED, own, "This installer has no plugin provider for " + own +
				".", List.of()), arguments, locations);
		}
		Optional<UpdateResult> homeRefusal = readUninstallHome(own);
		if (homeRefusal.isPresent())
			return print(homeRefusal.get(), arguments, locations);
		HarnessIntegration integration = integrations.stream().filter(provider -> provider.harness().equals(own)).
			findFirst().orElseThrow();
		UninstallResult result = new Uninstaller(locations.installation(), activation.get(), integration,
			locations.image(), userHome, clock, waiting).uninstall(arguments.deleteData());
		return printUninstall(result, arguments, locations);
	}

	/**
	 * Selects a configured update command for the selected version, then the running installed image. Missing
	 * launchers and commands without matching permissions do not qualify.
	 *
	 * @param managed     the protected installation
	 * @param locations   the running installer's locations
	 * @param status      the selected version
	 * @param integration checks actual permissions
	 * @return the command, or empty when repair requires an external installation entry command
	 * @throws IOException if permission configuration cannot be read
	 */
	private Optional<String> findUpdateCommand(Managed managed, Locations locations, UpdateResult status,
		HarnessIntegration integration) throws IOException
	{
		List<Path> candidates = new ArrayList<>();
		try
		{
			PluginVersion selected = PluginVersion.parse(status.version().orElseThrow());
			candidates.add(integration.installation(managed.home()).versionFolder(selected));
		}
		catch (IllegalArgumentException _)
		{
			// A version without a build cannot identify an installed launcher.
		}
		candidates.add(locations.image());
		Map<String, String> recorded = managed.policy().command(integration.harness()).orElseThrow().environment();
		for (Path candidate : candidates)
		{
			Path installer = PluginInstall.installer(candidate, platform.isWindows());
			if (integration.updateLaunchers(installer).stream().allMatch(path -> Files.isRegularFile(path, NOFOLLOW_LINKS)) &&
				integration.updatePermitted(recorded, managed.home(), installer))
			{
				return Optional.of(integration.latestUpdateCommand(recorded, installer));
			}
		}
		return Optional.empty();
	}

	/**
	 * Adds to a status the permission and sandbox entries that install recorded for the installation that the running
	 * installer belongs to, which the report to a person lists as the harness configuration holds them.
	 *
	 * @param object    the status's encoding, which receives the entries
	 * @param locations the installation's locations
	 * @param home      the installation's harness home
	 * @throws IOException if the record cannot be read
	 */
	private void addRecordedEntries(ObjectNode object, Locations locations, Path home) throws IOException
	{
		String harness = locations.harness();
		Map<String, List<String>> recorded = PermissionRecord.read(InstallerState.of(locations.data(), harness).
			permissions());
		putPermissions(object, recorded);
		HarnessIntegration integration = integrations.stream().
			filter(provider -> provider.harness().equals(harness)).findFirst().orElseThrow();
		Path installer = PluginInstall.installer(locations.image(), platform.isWindows());
		reportedEntries = new ReportedEntries(integration.describeEntries(recorded, installer), home, userHome,
			installer, true);
	}

	/**
	 * Reads the user's home folder from the environment into {@link #userHome}.
	 *
	 * @param harness the harness that the operation names
	 * @return the refusal if the environment does not set the platform's home variable to an absolute path
	 */
	private Optional<UpdateResult> readUserHome(String harness)
	{
		String refusal;
		try
		{
			Path home = platform.homeDirectory(platform.environment(environment));
			if (home.isAbsolute())
			{
				userHome = home;
				return Optional.empty();
			}
			refusal = home + " is not an absolute path";
		}
		catch (IOException e)
		{
			refusal = FailureText.describe(e);
		}
		return Optional.of(failure(Result.REFUSED, harness, "The user's home folder is wrong: " + refusal +
			". CAT takes it from " + platform.homeVariable() + " in the environment, as the runtime does; set it to " +
			"an absolute path and run the command again.", List.of()));
	}

	/**
	 * Reads the user's home folder from the environment into {@link #userHome} for uninstall, which needs it only to
	 * remove the user's files that hold a secret for the harness's CAT sessions alone. When the environment does not
	 * set the platform's home variable, {@link #userHome} stays null and the uninstall reports those files instead of
	 * removing them, so that a user can always uninstall.
	 *
	 * @param harness the harness that the operation names
	 * @return the refusal if the environment sets the platform's home variable to a relative path
	 */
	private Optional<UpdateResult> readUninstallHome(String harness)
	{
		try
		{
			platform.homeDirectory(platform.environment(environment));
		}
		catch (IOException _)
		{
			// Platform.homeDirectory throws only when the environment does not set the home variable
			return Optional.empty();
		}
		return readUserHome(harness);
	}

	/**
	 * Adds permission and sandbox entries to a result's encoding.
	 *
	 * @param object  the encoding
	 * @param entries the entries, keyed by the file and the setting that hold them
	 */
	private static void putPermissions(ObjectNode object, Map<String, List<String>> entries)
	{
		ObjectNode permissions = object.putObject("permissions");
		for (Map.Entry<String, List<String>> entry : entries.entrySet())
		{
			ArrayNode values = permissions.putArray(entry.getKey());
			entry.getValue().forEach(values::add);
		}
	}

	/**
	 * Installs a harness's plugin: through the installation whose version folder the running installer runs from, from
	 * the extracted plugin archive that the running installer belongs to, or, for a harness other than the one whose
	 * version folder the running installer runs from, from that harness's plugin of the running installer's release.
	 * Install refuses, changing nothing, unless the environment sets the platform's home variable to an absolute path,
	 * because the user's home holds the capacity locks and the harness homes that the environment does not name. An
	 * install through the installation that registers a version runs none of its steps in the version folder, which
	 * the harness may delete while it registers the version: it hands the install to a copy of the newer of the two
	 * installers outside every folder that the harness manages, which runs every step.
	 *
	 * @param arguments the validated install operation
	 * @return its printed result's status
	 * @throws IOException    if installation files cannot be read or replaced
	 * @throws TrustException if install refuses
	 */
	private int install(Arguments arguments) throws IOException, TrustException
	{
		Optional<UpdateResult> homeRefusal = readUserHome(arguments.harness());
		if (homeRefusal.isPresent())
			return print(homeRefusal.get(), arguments, null);
		Locations locations;
		try
		{
			locations = Locations.installed(image, integrations);
		}
		catch (TrustException _)
		{
			return installArchive(arguments);
		}
		resolvedData = locations.data();
		resolvedHarness = locations.harness();
		String own = locations.harness();
		if (!arguments.harness().equals(own))
			return installOther(arguments, locations);
		Managed managed = manage(own, locations.policy(), false);
		if (managed.refusal() != null)
			return print(managed.refusal(), arguments, locations);
		installTarget = new InstallTarget(managed.activation(), managed.home(),
			managed.activation().installed(managed.home()).version());
		Optional<UpdateResult> otherHome = refuseOtherHome(own, arguments.home(), managed.home());
		if (otherHome.isPresent())
			return print(otherHome.get(), arguments, locations);
		InstallEnvironment installEnvironment = installEnvironment(own,
			ConsentCommand.rerun(locations.image(), platform, arguments, false),
			ConsentCommand.rerun(locations.image(), platform, arguments, true));
		Optional<UpdateResult> differentEnvironment = refuseEnvironment(own, locations.data(), installEnvironment,
			arguments);
		if (differentEnvironment.isPresent())
			return print(differentEnvironment.get(), arguments, locations);
		Program program = checkProgram(own, locations.policy(), managed);
		if (program.refusal() != null)
			return print(program.refusal(), arguments, locations);
		managed = program.managed();
		UpdateResult result;
		try (ReleaseConnection source = sources.open(managed.policy().releaseBaseUrl()))
		{
			UpdateEngine engine = new UpdateEngine(locations.data(), managed.policy(), source, managed.activation(),
				platform.id(), clock, waiting, elevation, startupCacheWarnings, probe());
			UserConsent consent = new UserConsent(arguments.createProfile());
			Preparation preparation = engine.prepare(arguments.tag(), request(managed, locations.image(), consent,
				installEnvironment, arguments.switchEnvironment()));
			if (preparation instanceof Preparation.HandOff handOff)
				return handOff(handOff, program, arguments, managed, locations);
			result = ((Preparation.Completed) preparation).result();
			if (result.result() == Result.REFUSED && consent.withheld(result.message()))
				return print(result, withheld(result, consent, arguments, locations.image()), arguments, locations);
		}
		result = program.report(result, locations.policy());
		return print(result, arguments, locations);
	}

	/**
	 * Returns the probe that checks an installed release and lists the running programs.
	 *
	 * @return the probe, which runs the installed release's own installer through this installer's runner
	 */
	private ReleaseProbe probe()
	{
		return new ProcessReleaseProbe(installers, platform);
	}

	/**
	 * Runs the copy of the newer installer that an install hands itself to, with this installer's standard streams and
	 * environment, the install's options, the installation's home, and the release's tag when the copy installs
	 * another release; the environment names this installer's version folder in {@link InstallerProcess#STARTED_FROM}
	 * and holds this installer's warnings in {@link InstallerProcess#WARNINGS}. It then deletes the copy and returns the
	 * copy's status. The copy prints the install's one result, which lists this installer's warnings before its own.
	 *
	 * @param handOff   the hand-off
	 * @param program   the checked harness program
	 * @param arguments the validated install operation
	 * @param managed   the checked installation
	 * @param locations the installation that the running installer belongs to
	 * @return the copy's exit status, or the printed failure's status when the copy could not be started
	 */
	private int handOff(Preparation.HandOff handOff, Program program, Arguments arguments, Managed managed,
		Locations locations)
	{
		List<String> warnings = new ArrayList<>(handOff.warnings());
		if (program.notice() != null)
			warnings.add(program.notice());
		Map<String, String> variables = new HashMap<>();
		variables.put(InstallerProcess.STARTED_FROM, locations.image().toString());
		if (!warnings.isEmpty())
			variables.put(InstallerProcess.WARNINGS, mapper.writeValueAsString(warnings));
		stderr.flush();
		stdout.flush();
		// The command line of the extracted plugin archive's install, which every release accepts
		List<String> line = new ArrayList<>();
		if (arguments.json())
			line.add("--json");
		line.addAll(List.of("--home", managed.home().toString()));
		if (arguments.createProfile())
			line.add("--create-profile");
		if (arguments.switchEnvironment())
			line.add("--switch-environment");
		line.addAll(List.of("install", "--harness", arguments.harness()));
		handOff.copy().tag().ifPresent(line::add);
		// Set by the copy's run or its failure to start, and kept when the copy cannot be deleted
		int status = Result.FAILED.exitStatus();
		try (InstallerCopy copy = handOff.copy())
		{
			Path launcher = PluginInstall.installer(copy.plugin(), platform.isWindows());
			try
			{
				status = installers.relay(launcher, line, variables);
			}
			catch (IOException e)
			{
				status = print(failure(Result.FAILED, arguments.harness(), "The copy of CAT's installer that runs the " +
					"install could not be started, so CAT changed nothing: " + FailureText.describe(e), List.of(launcher)).
					withWarnings(warnings), arguments, locations);
			}
		}
		catch (IOException e)
		{
			// The copy printed the result, so the warning follows it
			String warning = "The copy of CAT's installer that ran the install could not be deleted, so the next " +
				"install deletes it: " + FailureText.describe(e);
			if (describesToPerson)
				warning = HumanReport.warning(warning);
			stderr.println(warning);
		}
		return status;
	}

	/**
	 * Runs the installer of the version folder that an install of another version activated, once, by the absolute
	 * path of its launcher and with the install's arguments, except that they name the installed release, so that a
	 * release published in between cannot make that run install again. The running installer's code wrote the
	 * settings entries, and an older build's code may write entries that the installed version no longer writes; the
	 * installed version's installer finds its version active and rewrites every entry with its own code. That run asks
	 * no question, so what the user decided during the install stands. The harness lock is free by then, so that run
	 * takes it. When that run fails, the install restores the version that the harness had before it, or, when it kept
	 * nothing that restores that version, names the command that writes the installed version's entries.
	 *
	 * @param update    the outcome of the install, which activated {@code installed}
	 * @param install   the install, which keeps or restores the earlier version
	 * @param managed   the checked installation
	 * @param arguments the validated install operation
	 * @param running   the plugin version of the running installer
	 * @param installed the plugin version that the install activated
	 * @return the install's outcome together with the outcome of that run, or, when that run fails, a failure that
	 * 	reports the restored earlier version or names the command that writes the installed version's entries
	 * @throws TrustException if the installed version's release is not a release version
	 */
	private UpdateResult writeInstalledEntries(UpdateResult update, UpdateEngine.Restorable install, Managed managed,
		Arguments arguments, PluginVersion running, PluginVersion installed) throws TrustException
	{
		Path folder = managed.session().integration().installation(managed.home()).versionFolder(installed);
		List<String> line = installArguments(arguments, ReleaseVersion.parse(installed.release()).tag());
		// This installer parses the result, so the run asks for JSON, in the position that every installer release accepts
		List<String> parsed = new ArrayList<>();
		parsed.add("--json");
		parsed.addAll(line);
		String reason;
		try
		{
			CommandResult run = installers.run(PluginInstall.installer(folder, platform.isWindows()), parsed);
			String reported = reportedMessage(run.output());
			if (run.exitCode() == 0)
			{
				// One result reports the whole operation: the installed version's installer adds what it says about
				// the entries that it rewrote
				List<String> notices = reportedSentences(run.output(), "notices");
				List<String> warnings = reportedSentences(run.output(), "warnings");
				if (notices.isEmpty() && warnings.isEmpty())
					notices = notesInMessage(run.output());
				return install.keep(new UpdateResult(update.result(), update.harness(), update.version(),
					update.previousVersion(), update.message(), update.paths(), update.consistent(), update.keyIds(),
					update.aotCache(), update.exitDeletions(), update.notices(), update.warnings(), update.command()).
					withNotices(notices).withWarnings(warnings));
			}
			reason = "It exited with status " + run.exitCode() + " and reported: " + reported;
		}
		catch (IOException e)
		{
			reason = "It could not run: " + FailureText.describe(e);
		}
		if (install.restorable())
		{
			return withHandedWarnings(install.restore("The installer of CAT " + installed + " could not write its " +
				"settings entries. " + sentence(reason)));
		}
		StringJoiner command = new StringJoiner(" ").add(ConsentCommand.launcher(folder, platform));
		for (int i = 0; i < line.size(); ++i)
		{
			if (i > 0 && line.get(i - 1).equals("--home"))
				command.add(ConsentCommand.quote(line.get(i), platform));
			else
				command.add(line.get(i));
		}
		if (arguments.json())
			command.add("--json");
		return new UpdateResult(Result.FAILED, update.harness(), update.version(), update.previousVersion(),
			"The installer of CAT " + installed + " could not rewrite the settings entries, so they are still those " +
				"that CAT " + running + " wrote. " + sentence(reason) + " To write the entries of CAT " + installed +
				", run the command below.", update.paths(), update.consistent(), update.keyIds(), update.aotCache(),
			update.exitDeletions(), update.notices(), update.warnings(), Optional.of(command.toString()));
	}

	/**
	 * Returns the arguments of an install that names a release, in the order that the installer's grammar gives them,
	 * without {@code --json}.
	 *
	 * @param arguments the validated install operation, whose release is replaced
	 * @param tag       the tag of the release that the arguments name
	 * @return the command line after the installer launcher
	 */
	private static List<String> installArguments(Arguments arguments, String tag)
	{
		List<String> line = new ArrayList<>();
		if (arguments.home() != null)
			line.addAll(List.of("--home", arguments.home().toString()));
		if (arguments.createProfile())
			line.add("--create-profile");
		line.addAll(List.of("install", "--harness", arguments.harness(), tag));
		return line;
	}

	/**
	 * Returns the message of the result that an installer printed.
	 *
	 * @param output the installer's standard output
	 * @return the result's message, or the output itself when it holds no result
	 */
	private String reportedMessage(String output)
	{
		String text = output.strip();
		try
		{
			JsonNode message = mapper.readTree(text).path("message");
			if (message.isString())
				return message.stringValue();
		}
		catch (JacksonException _)
		{
			// The output is no result, so it is reported as it is
		}
		if (text.isEmpty())
			return "nothing";
		return text;
	}

	/**
	 * Returns the sentences of one kind that the result of an installer lists.
	 *
	 * @param output the installer's standard output
	 * @param field  the name of the result's list of sentences, {@code notices} or {@code warnings}
	 * @return the sentences, empty when the output holds no result or the result lists none
	 */
	private List<String> reportedSentences(String output, String field)
	{
		List<String> sentences = new ArrayList<>();
		try
		{
			for (JsonNode sentence : mapper.readTree(output.strip()).path(field))
			{
				if (sentence.isString())
					sentences.add(sentence.stringValue());
			}
		}
		catch (JacksonException _)
		{
			// The output is no result, so it lists none
		}
		return sentences;
	}

	/**
	 * Returns the notes that the result of an installer from a release that lists no notices or warnings apart from
	 * its message holds in the message: such a release joins them to the sentence that states the outcome, which comes
	 * first, so that the notes of the installed version's installer are not lost when it is such a release.
	 *
	 * @param output the installer's standard output
	 * @return the message's text after its first sentence as one notice, or nothing when the output holds no result
	 * 	or the message is one sentence
	 */
	private List<String> notesInMessage(String output)
	{
		String message;
		try
		{
			message = mapper.readTree(output.strip()).path("message").stringValue("");
		}
		catch (JacksonException _)
		{
			// The output is no result, so it holds no notes
			return List.of();
		}
		int end = message.indexOf(". ");
		if (end == -1)
			return List.of();
		String notes = message.substring(end + 2).strip();
		if (notes.isEmpty())
			return List.of();
		return List.of(notes);
	}

	/**
	 * Ends a text as a sentence.
	 *
	 * @param text the text
	 * @return the text, followed by a period unless it already ends with one
	 */
	private static String sentence(String text)
	{
		if (text.endsWith("."))
			return text;
		return text + ".";
	}

	/**
	 * Installs CAT into a harness other than the one whose version folder the running installer runs from. Where that
	 * harness has no CAT version, the plugin archive of that harness in the running installer's own release is
	 * downloaded from the release location of the running installer's policy, verified with the policy's release keys
	 * as every release that the installation installs is, and installed as a first install from that archive is. A tag
	 * of another release, a harness that already has CAT, which its own installer updates, and a policy that trusts no
	 * release key are refused.
	 *
	 * @param arguments the validated install operation, which names the other harness
	 * @param locations the installation that the running installer belongs to
	 * @return its printed result's status
	 * @throws IOException    if installation files cannot be read or replaced
	 * @throws TrustException if install refuses
	 */
	private int installOther(Arguments arguments, Locations locations) throws IOException, TrustException
	{
		String harness = arguments.harness();
		Optional<HarnessIntegration> integration = integrations.stream().
			filter(provider -> provider.harness().equals(harness)).findFirst();
		if (integration.isEmpty())
		{
			return print(failure(Result.REFUSED, harness, "This installer has no harness integration for " + harness +
				".", List.of()), arguments, locations);
		}
		PluginActivation activation = activations.stream().filter(provider -> provider.harness().equals(harness)).
			findFirst().orElseThrow();
		ReleaseVersion release = ReleaseVersion.parse(PluginVersion.parse(locations.image().getFileName().toString()).
			release());
		Path home = arguments.home();
		if (home == null)
			home = integration.get().installation(environment, userHome).home();
		if (home.isAbsolute() && Files.isDirectory(home))
		{
			Path real = home.toRealPath();
			Optional<String> installed = activation.installed(real).version();
			if (installed.isPresent())
			{
				return print(installedOther(arguments, integration.get().installation(real), installed.get(), release),
					arguments, locations);
			}
		}
		if (arguments.tag() != null && !arguments.tag().equals(release.tag()))
		{
			return print(failure(Result.REFUSED, harness, "This installer installs CAT into " + harness + " only " +
				"from its own release " + release + ", not from release " + arguments.tag() + "; run install " +
				"without a release.", List.of()), arguments, locations);
		}
		Managed managed = manage(locations.harness(), locations.policy(), true);
		if (managed.refusal() != null)
			return print(managed.refusal(), arguments, locations);
		if (managed.policy().keys().isEmpty())
		{
			return print(failure(Result.REFUSED, harness, "This installer's policy trusts no release key, as a " +
				"development build's does, so it cannot verify a download of the " + harness + " plugin; install " +
				"CAT into " + harness + " with the CAT entry command instead: " + entryCommand.forHarness(harness) + ".",
				List.of()), arguments, locations);
		}
		OtherInstall install = new OtherInstall(arguments, activation, integration.get());
		UpdateResult result;
		try (ReleaseConnection source = sources.open(managed.policy().releaseBaseUrl()))
		{
			UpdateEngine engine = new UpdateEngine(locations.data(), managed.policy(), source, managed.activation(),
				platform.id(), clock, waiting, elevation, startupCacheWarnings, probe());
			result = engine.installOther(activation, release, install);
		}
		return install.print(result);
	}

	/**
	 * Returns the refusal of an install of CAT into another harness that already has a CAT version, naming the
	 * command of that installation's own installer that updates it to the running installer's release.
	 *
	 * @param arguments    the validated install operation
	 * @param installation the other harness's installation
	 * @param installed    the CAT version that the other harness has
	 * @param release      the running installer's release
	 * @return the refusal
	 */
	private UpdateResult installedOther(Arguments arguments, HarnessInstallation installation, String installed,
		ReleaseVersion release)
	{
		String harness = arguments.harness();
		String update = "with the CAT entry command: " + entryCommand.forHarness(harness);
		try
		{
			Path folder = installation.versionFolder(PluginVersion.parse(installed));
			if (Files.isDirectory(folder))
			{
				StringBuilder command = new StringBuilder(ConsentCommand.launcher(folder, platform));
				if (arguments.home() != null)
					command.append(" --home ").append(ConsentCommand.quote(arguments.home().toString(), platform));
				command.append(" install --harness ").append(harness).append(' ').append(release.tag());
				if (arguments.json())
					command.append(" --json");
				update = "with that installation's installer: " + command;
			}
		}
		catch (IllegalArgumentException _)
		{
			// A version without a build has no version folder
		}
		return failure(Result.REFUSED, harness, "CAT " + installed + " is already installed in " + harness + ", and " +
			"only that installation updates it; update it to release " + release + " " + update + ".", List.of());
	}

	/**
	 * Installs a harness's plugin from the extracted plugin archive that the running installer belongs to. Where the
	 * harness already has a CAT version and a valid policy of this installation, the archive's version is installed
	 * under the policy like a signed release; otherwise install writes the policy and installs the archive's version.
	 * Only the user runs the archive's installer, through the CAT entry command, so where the existing policy lists no
	 * release key, a successful install adds the signing keys that the archive's default policy names to it, keeping its
	 * other values; a policy that lists a key keeps it.
	 * <p>
	 * The installer of a version folder runs a copy of itself or of the incoming plugin this way, with the folder in
	 * {@link InstallerProcess#STARTED_FROM}, which this install then treats as the running installer's. A copy whose
	 * build is the active one also installs a named release, the older one of a downgrade, and then runs the installed
	 * version's installer once to rewrite the settings entries with that version's code.
	 *
	 * @param arguments the validated install operation
	 * @return its printed result's status
	 * @throws IOException    if installation files cannot be read or replaced
	 * @throws TrustException if install refuses
	 */
	private int installArchive(Arguments arguments) throws IOException, TrustException
	{
		String harness = arguments.harness();
		Optional<HarnessIntegration> integration = integrations.stream().
			filter(provider -> provider.harness().equals(harness)).findFirst();
		if (integration.isEmpty())
		{
			return print(failure(Result.REFUSED, harness, "This installer has no harness integration for " + harness +
				".", List.of()), arguments, null);
		}
		PluginActivation activation = activations.stream().filter(provider -> provider.harness().equals(harness)).
			findFirst().orElseThrow();
		Path home = arguments.home();
		if (home == null)
			home = integration.get().installation(environment, userHome).home();
		if (home.isAbsolute() && Files.isDirectory(home))
		{
			Path real = home.toRealPath();
			HarnessInstallation installation = integration.get().installation(real);
			Optional<String> active = activation.installed(real).version();
			installTarget = new InstallTarget(activation, real, active);
			if (Files.isRegularFile(installation.policy(), NOFOLLOW_LINKS) && active.isPresent())
			{
				Managed managed = manage(harness, installation.policy(), false);
				if (managed.refusal() == null && refuseOtherHome(harness, real, managed.home()).isEmpty())
				{
					if (arguments.tag() != null && !active.get().equals(ownVersion().toString()))
						return print(withHandedWarnings(refuseTag(arguments)), arguments, null);
					Optional<Path> startedFrom = startedFrom();
					InstallEnvironment installEnvironment = archiveEnvironment(arguments, startedFrom,
						integration.get(), real, active.get(), managed.policy().releaseBaseUrl());
					Optional<UpdateResult> differentEnvironment = refuseEnvironment(harness,
						installation.dataDirectory(), installEnvironment, arguments);
					if (differentEnvironment.isPresent())
						return print(withHandedWarnings(differentEnvironment.get()), arguments, null);
					Program program = checkProgram(harness, installation.policy(), managed);
					if (program.refusal() != null)
						return print(withHandedWarnings(program.refusal()), arguments, null);
					managed = program.managed();
					resolvedData = installation.dataDirectory();
					resolvedHarness = harness;
					List<TrustedKey> releaseKeys = List.of();
					if (managed.policy().keys().isEmpty())
						releaseKeys = Install.defaultPolicy(image).keys();
					try (ReleaseConnection source = sources.open(managed.policy().releaseBaseUrl()))
					{
						UpdateEngine engine = new UpdateEngine(installation.dataDirectory(), managed.policy(), source,
							activation, platform.id(), clock, waiting, elevation, startupCacheWarnings, probe());
						UserConsent consent = new UserConsent(arguments.createProfile());
						InstallRequest request = request(managed, startedFrom.orElse(image), consent,
							installEnvironment, arguments.switchEnvironment());
						UpdateResult result;
						Optional<UpdateEngine.Restorable> install = Optional.empty();
						if (arguments.tag() == null)
							result = engine.installFrom(image, request);
						else
						{
							install = Optional.of(engine.installRestorably(arguments.tag(), request));
							result = install.get().outcome();
						}
						result = withHandedWarnings(result);
						if (result.result() == Result.REFUSED && consent.withheld(result.message()))
						{
							if (startedFrom.isEmpty())
								return print(result, withheld(result, consent, arguments, null), arguments, null);
							// The installer that started this copy repeats the install of the release that it names
							Arguments repeated = new Arguments(arguments.operation(), harness,
								Objects.requireNonNullElse(arguments.tag(), ReleaseVersion.parse(ownVersion().release()).
									tag()), arguments.home(), arguments.deleteData(), arguments.createProfile(),
								arguments.switchEnvironment(), arguments.json(), arguments.verbose());
							return print(result, withheld(result, consent, repeated, startedFrom.get()), arguments,
								null);
						}
						boolean succeeded = result.result().exitStatus() == 0;
						if (arguments.tag() != null && succeeded)
						{
							PluginVersion own = ownVersion();
							PluginVersion installed = PluginVersion.parse(result.version().orElseThrow());
							UpdateEngine.Restorable restorable = install.orElseThrow();
							if (installed.equals(own))
							{
								result = restorable.keep(result);
								// A release that fails its check is rolled back, which leaves no install for the keys
								succeeded = result.result().exitStatus() == 0;
							}
							else
							{
								result = writeInstalledEntries(result, restorable, managed, arguments, own,
									installed);
								// A failure that restored the earlier version left no install for the keys to join
								succeeded = result.result().exitStatus() == 0 || !restorable.restorable();
							}
						}
						if (succeeded && !releaseKeys.isEmpty())
							result = addReleaseKeys(result, managed.policy(), installation.policy(), releaseKeys);
						result = program.report(result, installation.policy());
						return print(result, arguments, null);
					}
				}
			}
		}
		if (arguments.tag() != null)
			return print(refuseTag(arguments), arguments, null);
		return installFirst(arguments, activation, integration.get());
	}

	/**
	 * Returns the refusal of an install of a named release by an installer outside every version folder whose build is
	 * not the active one.
	 *
	 * @param arguments the validated install operation, which names a release
	 * @return the refusal
	 */
	private static UpdateResult refuseTag(Arguments arguments)
	{
		return failure(Result.REFUSED, arguments.harness(), "The extracted plugin archive installs only its own " +
			"version; run the installer in the installed version folder to install release " + arguments.tag() + ".",
			List.of());
	}

	/**
	 * Returns the plugin version of the extracted plugin that the running installer belongs to.
	 *
	 * @return the version that its {@code bin/VERSION} states
	 * @throws IOException if the version cannot be read
	 */
	private PluginVersion ownVersion() throws IOException
	{
		return PluginVersion.parse(Files.readString(image.resolve(PluginDirectory.VERSION), UTF_8).strip());
	}

	/**
	 * Returns a result with the warnings of the installer that started this installer to run an install in its place
	 * before the result's own, so that the install has one result.
	 *
	 * @param result the result of this installer
	 * @return the result, with the warnings that {@link InstallerProcess#WARNINGS} lists first; {@code result} when it
	 * 	lists none or is no JSON array of strings
	 */
	private UpdateResult withHandedWarnings(UpdateResult result)
	{
		String value = platform.environment(environment).get(InstallerProcess.WARNINGS);
		if (value == null || value.isBlank())
			return result;
		List<String> warnings = handedWarnings(value);
		if (warnings.isEmpty())
			return result;
		return new UpdateResult(result.result(), result.harness(), result.version(), result.previousVersion(),
			result.message(), result.paths(), result.consistent(), result.keyIds(), result.aotCache(),
			result.exitDeletions(), result.notices(), warnings, result.command()).withWarnings(result.warnings());
	}

	/**
	 * Returns the warnings that the installer that started this installer passed.
	 *
	 * @param value the value of {@link InstallerProcess#WARNINGS}
	 * @return the strings of the JSON array, or none when the value is no JSON array
	 */
	private List<String> handedWarnings(String value)
	{
		List<String> warnings = new ArrayList<>();
		try
		{
			JsonNode array = mapper.readTree(value);
			if (!array.isArray())
				return List.of();
			for (JsonNode warning : array)
			{
				if (warning.isString())
					warnings.add(warning.stringValue());
			}
		}
		catch (JacksonException _)
		{
			// The value is no JSON, so it passes no warning
		}
		return warnings;
	}

	/**
	 * Returns the version folder of the installer that started this installer to run an install in its place.
	 *
	 * @return the folder that {@link InstallerProcess#STARTED_FROM} names, or empty when it names no absolute path
	 */
	private Optional<Path> startedFrom()
	{
		String value = platform.environment(environment).get(InstallerProcess.STARTED_FROM);
		if (value == null || value.isBlank())
			return Optional.empty();
		Path folder = Path.of(value);
		if (!folder.isAbsolute())
			return Optional.empty();
		return Optional.of(folder.normalize());
	}

	/**
	 * Adds the signing keys of the running installer's release to an installation's policy that lists no release key,
	 * keeping the policy's other values, and adds the change to the result of the install that preceded it.
	 *
	 * @param result     the result of the install
	 * @param policy     the installation's policy, which lists no release key
	 * @param policyFile the installation's policy file
	 * @param keys       the signing keys of the running installer's release
	 * @return the result, which reports the added keys
	 * @throws IOException    if the policy cannot be written
	 * @throws TrustException if two keys have the same id
	 */
	private UpdateResult addReleaseKeys(UpdateResult result, TrustPolicy policy, Path policyFile,
		List<TrustedKey> keys) throws IOException, TrustException
	{
		Install.writePolicy(policy.withKeys(keys), policyFile, replacer);
		List<String> ids = keys.stream().map(TrustedKey::id).toList();
		String added;
		if (ids.size() == 1)
			added = "key " + ids.getFirst();
		else
			added = "keys " + String.join(", ", ids);
		List<Path> paths = new ArrayList<>(result.paths());
		paths.add(policyFile);
		return new UpdateResult(result.result(), result.harness(), result.version(), result.previousVersion(),
			result.message(), paths, result.consistent(), ids, result.aotCache(), result.exitDeletions(),
			result.notices(), result.warnings(), result.command()).
			withNotices(List.of("The policy " + policyFile + " listed no release key, so install added this " +
				"release's signing " + added + " to it, which lets the installed installer verify later releases."));
	}

	/**
	 * Returns the refusal of an operation on a harness other than the one whose version folders contain the running
	 * installer.
	 *
	 * @param own     the harness of the running installer
	 * @param named   the harness that the operation names
	 * @return the refusal
	 */
	private static UpdateResult otherHarness(String own, String named)
	{
		return failure(Result.REFUSED, own, "This installation manages " + own + " only; use the installer of the " +
			named + " installation for " + named + ".", List.of());
	}

	/**
	 * Refuses a harness home other than the one that the policy records.
	 *
	 * @param harness  the harness
	 * @param named    the harness home that install names, or null when it names none
	 * @param recorded the harness home that the policy records
	 * @return the refusal, or empty when install names no other home
	 * @throws IOException if a home cannot be resolved
	 */
	private static Optional<UpdateResult> refuseOtherHome(String harness, Path named, Path recorded)
		throws IOException
	{
		if (named == null)
			return Optional.empty();
		Path real = Locations.resolveExistingAncestor(named.toAbsolutePath().normalize());
		if (real.equals(Locations.resolveExistingAncestor(recorded)))
			return Optional.empty();
		return Optional.of(failure(Result.REFUSED, harness, "This installation manages the " + harness + " home " +
			recorded + " only, not " + named + "; install CAT into " + named + " with the CAT entry command.",
			List.of()));
	}

	/**
	 * Reads and checks the policy of a harness's installation and selects the harness's providers.
	 *
	 * @param own           the harness
	 * @param policyFile    the installation's policy
	 * @param readOnly      true when the operation only reads the installation, and needs no harness integration
	 * @return the checked installation, or its refusal
	 * @throws IOException    if the policy cannot be read
	 * @throws TrustException if the policy is invalid
	 */
	private Managed manage(String own, Path policyFile, boolean readOnly)
		throws IOException, TrustException
	{
		if (!Files.isRegularFile(policyFile) && runnerInstalled(policyFile))
			return Managed.refused(runnerRefusal(own, policyFile));
		if (!Files.isRegularFile(policyFile))
		{
			return Managed.refused(failure(Result.REFUSED, own, "Installer policy is missing; " +
				Locations.rerunEntryCommand(entryCommand, own) + ".", List.of(policyFile)));
		}
		TrustPolicy policy = TrustPolicy.read(policyFile);
		if (!policy.harnesses().keySet().equals(Set.of(own)))
		{
			return Managed.refused(failure(Result.REFUSED, own, "The policy " + policyFile + " records the " +
				"harnesses " + policy.harnesses().keySet() + ", but this installation manages " + own + " only; " +
				Locations.rerunEntryCommand(entryCommand, own) + ".", List.of(policyFile)));
		}
		Optional<HarnessCommand> command = policy.command(own);
		if (command.isEmpty())
		{
			return Managed.refused(failure(Result.REFUSED, own, "The policy was written by an earlier release and " +
				"does not record the harness program; " + Locations.rerunEntryCommand(entryCommand, own) + ".",
				List.of(policyFile)));
		}
		Optional<PluginActivation> activation = activations.stream().
			filter(provider -> provider.harness().equals(own)).findFirst();
		if (activation.isEmpty())
		{
			return Managed.refused(failure(Result.REFUSED, own, "This installer has no plugin provider for " + own +
				".", List.of()));
		}
		Path home = policy.harnesses().get(own);
		if (readOnly)
			return new Managed(policy, activation.get(), home, null, null);
		Optional<HarnessIntegration> integration = integrations.stream().
			filter(provider -> provider.harness().equals(own)).findFirst();
		if (integration.isEmpty())
		{
			return Managed.refused(failure(Result.REFUSED, own, "This installer has no harness integration for " +
				own + ".", List.of()));
		}
		HarnessSession session = new HarnessSession(integration.get(), cliFactory.create(command.get(), home),
			replacer);
		return new Managed(policy, activation.get(), home, session, null);
	}

	/**
	 * Checks the harness program that an install is about to run. A recorded program that exists is reused, and
	 * refused when it can no longer be used; for a harness whose integration asks for it, install warns when the search
	 * path names another program first. A recorded program that is gone, because it no longer exists or is not
	 * executable, is replaced by the first program of the harness on the user's search path, which is recorded in the
	 * policy, as a first install records its program. Uninstall needs no such check: it runs the program only to
	 * unregister the plugin, and skips that step when the program is gone.
	 *
	 * @param own        the harness
	 * @param policyFile the installation's policy
	 * @param managed    the checked installation, which records the program
	 * @return the installation that install runs, or the refusal
	 * @throws IOException if the policy cannot be written
	 */
	private Program checkProgram(String own, Path policyFile, Managed managed) throws IOException
	{
		HarnessCommand command = managed.policy().command(own).orElseThrow();
		HarnessIntegration integration = integrations.stream().
			filter(provider -> provider.harness().equals(own)).findFirst().orElseThrow();
		try
		{
			if (!HarnessProgram.isGone(command))
			{
				HarnessProgram.requireRecorded(command, managed.home(), policyFile, integration, cliFactory,
					entryCommand);
				String otherProgramWarning = HarnessProgram.otherProgramWarning(command, platform, policyFile,
					integration, ancestors, environment, entryCommand).orElse(null);
				return new Program(managed, null, null, otherProgramWarning);
			}
			HarnessCommand replacement = HarnessProgram.replacement(command, platform, integration, managed.home(),
				environment, cliFactory);
			TrustPolicy changed = managed.policy().withCommand(own, replacement);
			Install.writePolicy(changed, policyFile, replacer);
			List<HarnessIntegration> others = integrations.stream().
				filter(provider -> !provider.harness().equals(own)).toList();
			String notice = HarnessProgram.replacementNotice(command, replacement, policyFile, integration,
				managed.home(), others, environment, userHome, workingDirectory, cliFactory);
			HarnessSession session = new HarnessSession(integration, cliFactory.create(replacement, managed.home()),
				replacer);
			Managed replaced = new Managed(changed, managed.activation(), managed.home(), session, null);
			return new Program(replaced, null, notice, null);
		}
		catch (TrustException e)
		{
			return new Program(managed, failure(Result.REFUSED, own, e.getMessage(),
				List.of(Path.of(command.command().getLast()), policyFile)), null, null);
		}
	}

	/**
	 * Returns where each harness other than the given one keeps CAT's installation, at the harness homes that the
	 * environment selects, whether or not CAT is installed there. Needs {@link #userHome}.
	 *
	 * @param harness the harness that the operation names
	 * @return the installations, one for each other harness
	 */
	private List<HarnessInstallation> otherInstallations(String harness)
	{
		return integrations.stream().filter(provider -> !provider.harness().equals(harness)).
			map(provider -> provider.installation(environment, userHome)).toList();
	}

	/**
	 * Returns the request of an install that the running installer performs.
	 *
	 * @param managed the checked installation
	 * @param plugin  the plugin folder that the running installer runs from
	 * @param consent decides whether the user allows a change that needs their permission
	 * @param installEnvironment the environment that runs the install
	 * @param switchEnvironment true if the user asks to install the harness home for that environment
	 * @return the request
	 */
	private InstallRequest request(Managed managed, Path plugin, Consent consent,
		InstallEnvironment installEnvironment, boolean switchEnvironment)
	{
		List<HarnessInstallation> others = otherInstallations(managed.activation().harness());
		return new InstallRequest(managed.session(), plugin, others, CapacityLocks.root(userHome),
			PluginInstall.formerLauncherState(userHome), ReadOnlyHomeFiles.in(userHome), consent, installEnvironment,
			switchEnvironment);
	}

	/**
	 * Returns the environment that runs an install: the user's home folder and each other harness's home, which the
	 * entries that the install maintains in the harness's configuration name. Both fixes run an installer that accepts
	 * {@code --switch-environment}.
	 *
	 * @param harness       the harness whose home the install changes
	 * @param rerun         the command that runs the same install again, without the environment
	 * @param switchRerun   the command that runs the same install again and installs the harness home for this
	 *                      environment
	 * @return the environment
	 */
	private InstallEnvironment installEnvironment(String harness, String rerun, String switchRerun)
	{
		return installEnvironment(harness, rerun, switchRerun, null, false);
	}

	/**
	 * Returns the environment that runs an install: the user's home folder and each other harness's home, which the
	 * entries that the install maintains in the harness's configuration name.
	 *
	 * @param harness         the harness whose home the install changes
	 * @param rerun           the command that runs the same install again, without the environment
	 * @param switchRerun     the command that runs the same install again and installs the harness home for this
	 *                        environment
	 * @param download        the entry command's download, which keeps the recorded environment when no installed
	 *                        installer can run {@code rerun}, or null to run {@code rerun}
	 * @param switchAfterKeep true if the command that keeps the recorded environment must run before
	 *                        {@code switchRerun}
	 * @return the environment
	 */
	private InstallEnvironment installEnvironment(String harness, String rerun, String switchRerun,
		InstallEnvironment.Download download, boolean switchAfterKeep)
	{
		List<InstallEnvironment.Home> homes = new ArrayList<>();
		homes.add(new InstallEnvironment.Home(platform.homeVariable(), "The user's home folder",
			userHome.toAbsolutePath().normalize()));
		for (HarnessIntegration other : integrations)
		{
			if (other.harness().equals(harness))
				continue;
			homes.add(new InstallEnvironment.Home(other.homeVariable(), "The " + other.harness() + " home folder",
				other.installation(environment, userHome).home().toAbsolutePath().normalize()));
		}
		return new InstallEnvironment(homes, rerun, switchRerun, download, switchAfterKeep);
	}

	/**
	 * Returns the entry script that installs a harness's plugin, without the variables that the entry command sets.
	 *
	 * @param harness the harness
	 * @return the script's name
	 */
	private String entryScript(String harness)
	{
		if (platform.isWindows())
			return harness + "-installer.ps1";
		return harness + "-installer.sh";
	}

	/**
	 * Returns the download of a release's entry script, which installs the release for a harness home.
	 *
	 * @param integration the harness's integration
	 * @param home        the harness home
	 * @param baseUrl     the release source's address, which holds a folder for each release
	 * @param version     the plugin version whose release the script installs
	 * @return the download
	 * @throws TrustException if the release is malformed
	 */
	private InstallEnvironment.Download download(HarnessIntegration integration, Path home, URI baseUrl,
		PluginVersion version) throws TrustException
	{
		String base = baseUrl.toString();
		if (base.endsWith("/"))
			base = base.substring(0, base.length() - 1);
		String url = base + "/" + ReleaseVersion.parse(version.release()).tag() + "/" +
			entryScript(integration.harness());
		return new InstallEnvironment.Download(url, new InstallEnvironment.Home(integration.homeVariable(),
			"The " + integration.harness() + " home folder", home.toAbsolutePath().normalize()));
	}

	/**
	 * Returns the refusal of an install from another environment than the one that the harness home is installed for,
	 * unless the user asked to switch. The refusal precedes every change, including a replacement of the policy's
	 * harness program.
	 *
	 * @param harness           the harness
	 * @param dataDirectory     the harness's data directory
	 * @param installEnvironment the environment that runs the install
	 * @param arguments         the validated install operation
	 * @return the refusal, or empty when the install may go on
	 * @throws IOException if the record cannot be read
	 */
	private Optional<UpdateResult> refuseEnvironment(String harness, Path dataDirectory,
		InstallEnvironment installEnvironment, Arguments arguments) throws IOException
	{
		Path record = InstallerState.of(dataDirectory, harness).environment();
		Optional<String> message = installEnvironment.refusal(record, arguments.switchEnvironment(),
			platform.isWindows());
		return message.map(text -> failure(Result.REFUSED, harness, text, List.of(record)));
	}

	/**
	 * Returns the environment of an install that runs from an extracted plugin archive. The archive's installer runs
	 * from a copy that an installer of a version folder started, or from the archive that the entry command
	 * downloaded. The entry command takes no argument, so the fixes of the latter run the installed version's
	 * installer, which names this archive's release, or the entry command itself when no installer is installed.
	 *
	 * @param arguments   the validated install operation
	 * @param startedFrom the version folder of the installer that started this installer, if any
	 * @param integration the harness's integration
	 * @param home        the harness home
	 * @param active      the harness's CAT version
	 * @param baseUrl     the release source's address
	 * @return the environment
	 * @throws IOException    if the archive's version cannot be read
	 * @throws TrustException if the archive's release is malformed
	 */
	private InstallEnvironment archiveEnvironment(Arguments arguments, Optional<Path> startedFrom,
		HarnessIntegration integration, Path home, String active, URI baseUrl) throws IOException, TrustException
	{
		String harness = arguments.harness();
		if (startedFrom.isPresent())
		{
			return installEnvironment(harness, ConsentCommand.rerun(startedFrom.get(), platform, arguments, false),
				ConsentCommand.rerun(startedFrom.get(), platform, arguments, true));
		}
		PluginVersion own = ownVersion();
		Optional<Path> installed = Optional.empty();
		try
		{
			Path folder = integration.installation(home).versionFolder(PluginVersion.parse(active));
			if (Files.isRegularFile(PluginInstall.installer(folder, platform.isWindows())))
				installed = Optional.of(folder);
		}
		catch (IllegalArgumentException _)
		{
			// A version without a build has no version folder to run
		}
		return archiveFixes(arguments, integration, home, baseUrl, own, installed, active.equals(own.toString()));
	}

	/**
	 * Returns the environment of an install that the entry command runs. The fix that keeps the recorded environment
	 * runs the installed version's installer, which installs this archive's release, or the entry command when no
	 * installer is installed. The fix that switches runs this archive's version's installer, which exists once the
	 * first fix ran, unless the installed installer already is this archive's version's.
	 *
	 * @param arguments   the validated install operation
	 * @param integration the harness's integration
	 * @param home        the harness home
	 * @param baseUrl     the release source's address
	 * @param own         the archive's plugin version
	 * @param installed   the version folder of the installed version when its installer exists
	 * @param ownInstalled true if the installed version is the archive's
	 * @return the environment
	 * @throws TrustException if the archive's release is malformed
	 */
	private InstallEnvironment archiveFixes(Arguments arguments, HarnessIntegration integration, Path home,
		URI baseUrl, PluginVersion own, Optional<Path> installed, boolean ownInstalled) throws TrustException
	{
		String harness = arguments.harness();
		Arguments tagged = new Arguments(arguments.operation(), harness, ReleaseVersion.parse(own.release()).tag(),
			arguments.home(), arguments.deleteData(), arguments.createProfile(), false, arguments.json(),
			arguments.verbose());
		String switchRerun = ConsentCommand.rerun(integration.installation(home).versionFolder(own), platform, tagged,
			true);
		boolean switchAfterKeep = installed.isEmpty() || !ownInstalled;
		if (installed.isPresent())
		{
			return installEnvironment(harness, ConsentCommand.rerun(installed.get(), platform, tagged, false),
				switchRerun, null, switchAfterKeep);
		}
		return installEnvironment(harness, entryScript(harness), switchRerun, download(integration, home, baseUrl, own),
			switchAfterKeep);
	}

	/**
	 * Installs a harness's plugin from the extracted plugin archive that the running installer belongs to and writes
	 * the installation's policy, then completes the install as every later install does.
	 *
	 * @param arguments   the validated install operation
	 * @param activation  the harness's activation provider
	 * @param integration the harness's integration
	 * @return its printed result's status
	 * @throws IOException    if installation files cannot be read or replaced
	 * @throws TrustException if install refuses
	 */
	private int installFirst(Arguments arguments, PluginActivation activation, HarnessIntegration integration)
		throws IOException, TrustException
	{
		Printed printed = firstInstall(arguments, image, null, activation, integration);
		return print(printed.result(), printed.object(), arguments, null);
	}

	/**
	 * Installs a harness's plugin from an extracted plugin archive and writes the installation's policy, then
	 * completes the install as every later install does.
	 *
	 * @param arguments   the validated install operation
	 * @param plugin      the extracted plugin archive
	 * @param installer   the version folder whose installer launcher runs the install again, or null when only the
	 *                    entry command runs it
	 * @param activation  the harness's activation provider
	 * @param integration the harness's integration
	 * @return the install's outcome and its encoding
	 * @throws IOException    if installation files cannot be read or replaced
	 * @throws TrustException if install refuses
	 */
	private Printed firstInstall(Arguments arguments, Path plugin, Path installer, PluginActivation activation,
		HarnessIntegration integration) throws IOException, TrustException
	{
		String harness = arguments.harness();
		List<HarnessIntegration> others = integrations.stream().
			filter(provider -> !provider.harness().equals(harness)).toList();
		Optional<Path> target = targetHome(arguments, integration);
		InstallEnvironment installEnvironment = firstInstallEnvironment(arguments, plugin, installer, integration,
			target);
		Optional<Map<String, Path>> replaced = Optional.empty();
		if (target.isPresent())
		{
			Path record = InstallerState.of(integration.installation(target.get()).dataDirectory(), harness).
				environment();
			Optional<String> refusal = installEnvironment.refusal(record, arguments.switchEnvironment(),
				platform.isWindows());
			if (refusal.isPresent())
			{
				UpdateResult refused = failure(Result.REFUSED, harness, refusal.get(), List.of(record));
				return new Printed(refused, encode(refused));
			}
			replaced = EnvironmentRecord.read(record).filter(earlier -> !earlier.equals(installEnvironment.folders()));
		}
		UserConsent consent = new UserConsent(arguments.createProfile());
		Install.Outcome outcome;
		try
		{
			outcome = new Install(plugin, platform, replacer, cliFactory, elevation,
				new ProcessMigrationRunner(), entryCommand, waiting, startupCacheWarnings).
				install(harness, arguments.home(), environment, ancestors, userHome, workingDirectory, activation,
					integration, others, consent, installEnvironment);
		}
		catch (TrustException e)
		{
			if (!consent.withheld(e.getMessage()))
				throw e;
			UpdateResult refusal = failure(Result.REFUSED, harness, e.getMessage(), List.of());
			return new Printed(refusal, withheld(refusal, consent, arguments, installer));
		}
		HarnessInstallation installation = integration.installation(outcome.policy().harnesses().get(harness));
		resolvedData = installation.dataDirectory();
		resolvedHarness = harness;
		Optional<String> failedCheck = probe().check(outcome.versionFolder(), outcome.version());
		if (failedCheck.isPresent())
		{
			// Nothing was installed over a release that the harness ran, so there is nothing to restore; the folders of
			// older releases stay, and running install again repeats the check
			UpdateResult failed = failure(Result.FAILED, harness, "CAT " + outcome.version() + " was installed but " +
				"failed its check: " + failedCheck.get() + ". No older release was deleted; run install again after " +
				"fixing the cause.", List.of(outcome.versionFolder()));
			return new Printed(failed, encode(failed));
		}
		FolderRetention retention = new InstallCompletion(integration, installation, waiting, probe()).
			completeLocked(outcome.version(), image, clock, waiting);
		UpdateResult result = retention.addedTo(outcome.entries().addedTo(new UpdateResult(Result.INSTALLED, harness,
			Optional.of(outcome.version().release()), Optional.empty(), "CAT is installed for " + harness + ".",
			List.of(outcome.versionFolder(), installation.policy()), true,
			outcome.policy().keys().stream().map(TrustedKey::id).toList()))).
			withExitDeletions(retention.exitDeletions());
		if (replaced.isPresent())
			result = result.withWarning(installEnvironment.switched(replaced.get()));
		ObjectNode object = encode(result);
		object.put("plugin_version", outcome.version().toString());
		object.put("aot_cache", outcome.startupCache());
		object.put("launcher", outcome.installer().toString());
		Map<String, List<String>> recorded = outcome.entries().recorded();
		putPermissions(object, recorded);
		reportedEntries = new ReportedEntries(integration.describeEntries(recorded, outcome.installer()),
			installation.home(), userHome, outcome.installer(), false);
		return new Printed(result, object);
	}

	/**
	 * Returns the harness home that a first install changes, as the install resolves it.
	 *
	 * @param arguments   the validated install operation
	 * @param integration the harness's integration
	 * @return the home with its links resolved, or empty when it is no existing absolute folder, which the install
	 * 	refuses itself
	 * @throws IOException if the home cannot be resolved
	 */
	private Optional<Path> targetHome(Arguments arguments, HarnessIntegration integration) throws IOException
	{
		Path home = arguments.home();
		if (home == null)
			home = integration.installation(environment, userHome).home();
		if (!home.isAbsolute() || !Files.isDirectory(home))
			return Optional.empty();
		return Optional.of(home.toRealPath());
	}

	/**
	 * Returns the environment of a first install and the commands that fix a refusal of it. An installer that another
	 * installer's version folder runs repeats the install itself. The entry command takes no argument, so the fixes
	 * of the entry command's install run the entry command and then the installer of the version that it installs.
	 *
	 * @param arguments   the validated install operation
	 * @param plugin      the extracted plugin archive
	 * @param installer   the version folder whose installer launcher runs the install again, or null when only the
	 *                    entry command runs it
	 * @param integration the harness's integration
	 * @param target      the harness home that the install changes, if it exists
	 * @return the environment
	 * @throws IOException    if the archive's version or default policy cannot be read
	 * @throws TrustException if the archive's version or default policy is malformed
	 */
	private InstallEnvironment firstInstallEnvironment(Arguments arguments, Path plugin, Path installer,
		HarnessIntegration integration, Optional<Path> target) throws IOException, TrustException
	{
		String harness = arguments.harness();
		if (installer != null)
		{
			return installEnvironment(harness, ConsentCommand.rerun(installer, platform, arguments, false),
				ConsentCommand.rerun(installer, platform, arguments, true));
		}
		if (target.isEmpty())
			return installEnvironment(harness, entryScript(harness), entryScript(harness));
		PluginVersion version;
		try
		{
			version = PluginVersion.parse(Files.readString(plugin.resolve(PluginDirectory.VERSION), UTF_8).strip());
		}
		catch (IllegalArgumentException e)
		{
			throw new TrustException(TrustException.Reason.MALFORMED_VERSION, "The plugin version of " + plugin +
				" is malformed: " + e.getMessage());
		}
		return archiveFixes(arguments, integration, target.get(), Install.defaultPolicy(plugin).releaseBaseUrl(),
			version, Optional.empty(), false);
	}

	/**
	 * Encodes the refusal of an install whose change the user did not allow, saying how to allow it.
	 *
	 * @param refusal   the refusal, whose message is the question that install asked
	 * @param consent   the user's answer
	 * @param arguments the validated install operation
	 * @param plugin    the version folder that the running installer runs from, or that the installer which started
	 *                  it runs from, or null when the entry command ran the extracted plugin archive
	 * @return the encoded refusal
	 */
	private ObjectNode withheld(UpdateResult refusal, UserConsent consent, Arguments arguments, Path plugin)
	{
		String command = null;
		String answer;
		if (consent.declined(refusal.message()))
			answer = "You answered no, so CAT changed nothing.";
		else if (plugin == null)
		{
			answer = "CAT changed nothing. To allow it, open a terminal and " +
				Locations.rerunEntryCommand(entryCommand, refusal.harness()) + "; install then asks for your permission.";
		}
		else
		{
			command = ConsentCommand.of(plugin, platform, arguments);
			answer = "CAT changed nothing. To allow it, run: " + command;
		}
		ObjectNode object = encode(new UpdateResult(refusal.result(), refusal.harness(), refusal.version(),
			refusal.previousVersion(), refusal.message() + " " + answer, refusal.paths(), refusal.consistent(),
			refusal.keyIds()));
		if (command != null)
			object.put("consent_command", command);
		return object;
	}

	/**
	 * Prints an uninstall's result, with whether the plugin was unregistered through the harness program when the
	 * uninstall completed.
	 *
	 * @param result    the uninstall's outcome
	 * @param arguments the validated operation
	 * @param locations the installation's locations
	 * @return the printed result's status
	 */
	private int printUninstall(UninstallResult result, Arguments arguments, Locations locations)
	{
		ObjectNode object = encode(result.outcome());
		if (result.outcome().result() == Result.UNINSTALLED)
			object.put("unregistered", result.unregistered());
		return print(result.outcome(), object, arguments, locations);
	}

	/**
	 * Writes exactly one result object, adding provider-owned exemptions when the user must configure them.
	 *
	 * @param result    the operation outcome
	 * @param arguments the validated operation, or null for usage
	 * @param locations the resolved locations, or null before resolution
	 * @return the result's shell status
	 */
	private int print(UpdateResult result, Arguments arguments, Locations locations)
	{
		return print(result, encode(result), arguments, locations);
	}

	/**
	 * Writes exactly one encoded result object, then deletes the folders that the outcome leaves for deletion once the
	 * installer no longer needs its own files. A failure's object also lists the warning of each startup cache training
	 * that the operation ran.
	 *
	 * @param result    the operation outcome
	 * @param object    the outcome's encoding
	 * @param arguments the validated operation, or null for usage
	 * @param locations the resolved locations, or null before resolution
	 * @return the result's shell status
	 */
	private int print(UpdateResult result, ObjectNode object, Arguments arguments, Locations locations)
	{
		if (result.result().exitStatus() != 0)
		{
			// The report to a person holds the message
			if (!describesToPerson)
				stderr.println(result.message());
			appendDiagnostic(arguments, locations, result.message());
			if (installTarget != null)
				putInstalledVersion(object);
			putStartupCacheWarnings(object);
		}
		String text = ReportAudience.text(object, describesToPerson, productName(result.harness()), reportedEntries);
		stdout.println(text);
		stdout.flush();
		new ExitDeletion(platform, environment, starter, stderr).delete(result.exitDeletions());
		return result.result().exitStatus();
	}

	/**
	 * Puts into the encoding of a failed operation the warnings of its startup cache trainings. A failure's result is
	 * built from the step that failed, so it does not hold what an earlier training said about the cache.
	 *
	 * @param object the encoding of the failure, which receives the warnings
	 */
	private void putStartupCacheWarnings(ObjectNode object)
	{
		List<String> listed = new ArrayList<>();
		for (JsonNode warning : object.path("warnings"))
			listed.add(warning.stringValue());
		List<String> warnings = startupCacheWarnings.addedTo(listed);
		if (!warnings.isEmpty())
			object.set("warnings", mapper.valueToTree(warnings));
	}

	/**
	 * Puts into the encoding of a failed install the CAT version that the harness has now, as the harness reports it,
	 * rather than as the step that failed recorded it, and the version that it had before the install: whether a
	 * version is installed in {@code installed}, that version in {@code version} and the earlier one in
	 * {@code previous_version}. A version that differs from the earlier one is one that the install registered before
	 * it failed. Nothing is put when the harness cannot be read, because the installed version is then unknown.
	 *
	 * @param object the encoding of the failure, which receives the fields
	 */
	private void putInstalledVersion(ObjectNode object)
	{
		Optional<String> installed;
		try
		{
			installed = installTarget.activation().installed(installTarget.home()).version();
		}
		catch (IOException _)
		{
			// A failure must not claim a version that it could not read
			return;
		}
		object.put("installed", installed.isPresent());
		object.put("version", installed.orElse(""));
		object.remove("previous_version");
		installTarget.before().ifPresent(version -> object.put("previous_version", version));
	}

	/**
	 * Returns the name by which the users of a harness know it.
	 *
	 * @param harness the harness
	 * @return the product name, or empty if this installer has no integration for the harness
	 */
	private Optional<String> productName(String harness)
	{
		return integrations.stream().filter(integration -> integration.harness().equals(harness)).findFirst().
			map(HarnessIntegration::productName);
	}

	/**
	 * Converts an engine outcome to the installer's snake_case output contract.
	 *
	 * @param result the outcome
	 * @return the JSON object
	 */
	private ObjectNode encode(UpdateResult result)
	{
		ObjectNode object = mapper.createObjectNode();
		object.put("result", result.result().name().toLowerCase(Locale.ROOT));
		object.put("harness", result.harness());
		object.put("version", result.version().orElse(""));
		result.previousVersion().ifPresent(version -> object.put("previous_version", version));
		object.put("message", result.message());
		ArrayNode paths = object.putArray("paths");
		for (Path path : result.paths())
			paths.add(path.toString());
		object.put("consistent", result.consistent());
		object.set("key_ids", mapper.valueToTree(result.keyIds()));
		if (result.result() == Result.STATUS)
			object.put("installed", result.version().isPresent());
		result.aotCache().ifPresent(written -> object.put("aot_cache", written));
		putSentences(object, result);
		return object;
	}

	/**
	 * Puts the sentences that a result adds to its message, and the command that the user runs next, into its
	 * encoding.
	 *
	 * @param object the result's encoding, which receives the fields
	 * @param result the outcome
	 */
	private void putSentences(ObjectNode object, UpdateResult result)
	{
		object.remove(List.of("notices", "warnings", "next_command"));
		if (!result.notices().isEmpty())
			object.set("notices", mapper.valueToTree(result.notices()));
		if (!result.warnings().isEmpty())
			object.set("warnings", mapper.valueToTree(result.warnings()));
		result.command().ifPresent(command -> object.put("next_command", command));
	}

	/**
	 * Appends a diagnostic only where a mutating operation already has its protected state directory.
	 * Status remains read-only, including its failure paths.
	 *
	 * @param arguments the validated command, or null for usage
	 * @param locations the resolved protected locations, or null before resolution
	 * @param message   the diagnostic
	 */
	private void appendDiagnostic(Arguments arguments, Locations locations, String message)
	{
		if (arguments == null || arguments.operation() == Operation.STATUS)
			return;
		Path data = resolvedData;
		if (locations != null)
			data = locations.data();
		if (data == null)
			return;
		Path log = InstallerState.of(data, selectedHarness(arguments)).log();
		if (!Files.isDirectory(log.getParent()))
			return;
		try
		{
			Files.writeString(log,
				clock.instant() + " " + message.replace('\n', ' ').replace('\r', ' ') + "\n", UTF_8,
				StandardOpenOption.CREATE, StandardOpenOption.APPEND);
		}
		catch (IOException e)
		{
			stderr.println("Could not append installer diagnostic: " + FailureText.describe(e));
		}
	}

	/**
	 * Creates a complete non-activation outcome.
	 *
	 * @param result  the outcome and status
	 * @param harness the selected provider or a diagnostic scope
	 * @param message the actionable diagnostic
	 * @param paths   affected paths
	 * @return the outcome without recorded versions
	 */
	private static UpdateResult failure(Result result, String harness, String message, List<Path> paths)
	{
		return new UpdateResult(result, harness, Optional.empty(), Optional.empty(), message, paths,
			result != Result.FAILED, List.of());
	}

	/**
	 * Returns the harness that an operation acts on, for diagnostics.
	 *
	 * @param arguments the validated operation
	 * @return the named harness, or else the harness of the installation that the running installer belongs to, or
	 *         {@code unknown} before it is known
	 */
	private String selectedHarness(Arguments arguments)
	{
		if (!arguments.harness().isEmpty())
			return arguments.harness();
		if (resolvedHarness != null)
			return resolvedHarness;
		return "unknown";
	}

	/**
	 * The user's permission for a change that install needs, given by the command line or asked in the terminal. An
	 * installer whose environment sets {@link InstallerProcess#NO_QUESTIONS} asks nothing, as one without a terminal
	 * does: it is the run that ends an update, and the update already asked the user.
	 */
	private final class UserConsent implements Consent
	{
		private final boolean given;
		/**
		 * The questions that the user answered no to.
		 */
		private final Set<String> declined = new HashSet<>();
		/**
		 * The questions that install could not ask.
		 */
		private final Set<String> unasked = new HashSet<>();

		/**
		 * Creates the user's permission.
		 *
		 * @param given true if the command line gives it
		 */
		UserConsent(boolean given)
		{
			this.given = given;
		}

		@Override
		public boolean grants(String request) throws IOException
		{
			requireThat(request, "request").isNotNull();
			if (given)
				return true;
			if (!environment.getOrDefault(InstallerProcess.NO_QUESTIONS, "").isEmpty())
			{
				unasked.add(request);
				return false;
			}
			ConsentReply reply = ConsentReply.of(terminal.ask(request + " Allow this change? [y/N] "));
			if (reply == ConsentReply.ALLOWED)
				return true;
			if (reply == ConsentReply.DECLINED)
				declined.add(request);
			else
				unasked.add(request);
			return false;
		}

		/**
		 * Returns whether the user withheld a permission that install asked for.
		 *
		 * @param request the question that install asked
		 * @return true if the user answered no or install could not ask them
		 */
		boolean withheld(String request)
		{
			return declined.contains(request) || unasked.contains(request);
		}

		/**
		 * Returns whether the user answered no to a question.
		 *
		 * @param request the question that install asked
		 * @return true if the user answered no in the terminal
		 */
		boolean declined(String request)
		{
			return declined.contains(request);
		}
	}

	/**
	 * An outcome and the encoding that is printed for it.
	 *
	 * @param result the outcome
	 * @param object the outcome's encoding
	 */
	private record Printed(UpdateResult result, ObjectNode object)
	{
	}

	/**
	 * The first install of another harness's plugin from its downloaded, verified archive. It keeps the install's
	 * outcome, and any exception that the install threw, until the release's download area is released, so that they
	 * are reported as those of a first install from that archive.
	 */
	private final class OtherInstall implements StagedInstall
	{
		private final Arguments arguments;
		private final PluginActivation activation;
		private final HarnessIntegration integration;
		private Printed printed;
		private Exception failure;

		/**
		 * Creates the install.
		 *
		 * @param arguments   the validated install operation
		 * @param activation  the other harness's activation provider
		 * @param integration the other harness's integration
		 */
		OtherInstall(Arguments arguments, PluginActivation activation, HarnessIntegration integration)
		{
			this.arguments = arguments;
			this.activation = activation;
			this.integration = integration;
		}

		@Override
		public UpdateResult install(Path plugin)
		{
			try
			{
				printed = firstInstall(arguments, plugin, image, activation, integration);
				return printed.result();
			}
			catch (Exception e)
			{
				failure = e;
				return failure(Result.FAILED, arguments.harness(), "The install stopped: " + FailureText.describe(e),
					List.of());
			}
		}

		/**
		 * Prints the outcome of the install, or rethrows the exception that the install threw.
		 *
		 * @param result the outcome of the download and the install, whose message tells what the download area's
		 *               release adds to the install's message
		 * @return the printed result's status
		 * @throws IOException    if the install failed
		 * @throws TrustException if the install refused
		 */
		int print(UpdateResult result) throws IOException, TrustException
		{
			switch (failure)
			{
				case null ->
				{
				}
				case IOException e -> throw e;
				case TrustException e -> throw e;
				case RuntimeException e -> throw e;
				default -> throw new IOException(FailureText.describe(failure), failure);
			}
			if (printed == null)
				return Invocation.this.print(result, arguments, null);
			printed.object().put("message", result.message());
			putSentences(printed.object(), result);
			return Invocation.this.print(printed.result(), printed.object(), arguments, null);
		}
	}

	/**
	 * The outcome of checking the harness program that an install is about to run.
	 *
	 * @param managed             the installation that install runs, which records the program that it runs
	 * @param refusal             the refusal, or null when install can run the program
	 * @param notice              what install tells the user about the program that replaced a recorded program that
	 *                            is gone, or null when it replaced none
	 * @param otherProgramWarning the warning that the search path names another program than the recorded one that
	 *                            install runs, or null when there is none to give
	 */
	private record Program(Managed managed, UpdateResult refusal, String notice, String otherProgramWarning)
	{
		/**
		 * Adds to the result of an install what it tells the user about the program: that the program was replaced, as a
		 * warning with the policy among the result's paths, or that the search path names another program.
		 *
		 * @param result     the result of the install
		 * @param policyFile the installation's policy, which records the program
		 * @return the result, which reports it, or {@code result} when there is nothing to add
		 */
		UpdateResult report(UpdateResult result, Path policyFile)
		{
			if (otherProgramWarning != null)
			{
				// The result can hold the same warning from the installed version's installer, which ran for it
				if (result.warnings().contains(otherProgramWarning))
					return result;
				return result.withWarning(otherProgramWarning);
			}
			if (notice == null)
				return result;
			List<Path> paths = new ArrayList<>(result.paths());
			if (!paths.contains(policyFile))
				paths.add(policyFile);
			return new UpdateResult(result.result(), result.harness(), result.version(), result.previousVersion(),
				result.message(), paths, result.consistent(), result.keyIds(), result.aotCache(),
				result.exitDeletions(), result.notices(), result.warnings(), result.command()).withWarning(notice);
		}
	}

	/**
	 * The harness installation that an install changes.
	 *
	 * @param activation reads the harness's CAT version
	 * @param home       the harness home
	 * @param before     the CAT version that the harness had before the install, or empty when it had none
	 */
	private record InstallTarget(PluginActivation activation, Path home, Optional<String> before)
	{
	}

	/**
	 * A harness's installation whose policy passed the checks, or the refusal of an operation on it.
	 *
	 * @param policy     the installation's policy, or null for a refusal
	 * @param activation the harness's activation provider, or null for a refusal
	 * @param home       the harness home that the policy records, or null for a refusal
	 * @param session    runs the harness program that install recorded, or null for a refusal or an operation that
	 *                   only reads the installation
	 * @param refusal    the refusal, or null when the checks passed
	 */
	private record Managed(TrustPolicy policy, PluginActivation activation, Path home, HarnessSession session,
		UpdateResult refusal)
	{
		/**
		 * Returns the refusal of an operation.
		 *
		 * @param refusal the refusal
		 * @return the refused installation
		 */
		static Managed refused(UpdateResult refusal)
		{
			return new Managed(null, null, null, null, refusal);
		}
	}
}
