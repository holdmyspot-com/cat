package com.holdmyspot.cat.common.installer.engine.test;

import com.holdmyspot.cat.common.FileReplacer;
import com.holdmyspot.cat.common.Platform;
import com.holdmyspot.cat.common.SandboxWrites;
import com.holdmyspot.cat.common.Waiting;
import com.holdmyspot.cat.common.installer.activation.CommandResult;
import com.holdmyspot.cat.common.installer.activation.ConsentRequest;
import com.holdmyspot.cat.common.installer.activation.HarnessCli;
import com.holdmyspot.cat.common.installer.activation.EntryEffect;
import com.holdmyspot.cat.common.installer.activation.EntryGroup;
import com.holdmyspot.cat.common.installer.activation.HarnessIntegration;
import com.holdmyspot.cat.common.installer.activation.PermissionRecorder;
import com.holdmyspot.cat.common.installation.HarnessInstallation;
import com.holdmyspot.cat.common.installation.PluginVersion;
import com.holdmyspot.cat.common.installer.activation.SessionProgram;
import com.holdmyspot.cat.common.installer.engine.HarnessSession;
import com.holdmyspot.cat.common.installer.engine.LinkSafeDeletion;
import com.holdmyspot.cat.common.installer.engine.TreeCopy;
import com.holdmyspot.cat.common.installer.fakes.test.HarnessProgram;
import com.holdmyspot.cat.common.runner.PluginDirectory;
import com.holdmyspot.cat.common.runner.policy.ProcessDescription;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.time.Clock;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * A harness integration for a generic harness, {@code harness-a} unless a test names another, that records each call
 * and fails the calls that a test names. It never runs a program. Its harness keeps CAT's installation as
 * {@link Layout} describes, with the version folders of {@code harness-a} in {@code plugins/cache/cat/cat} and those
 * of any other harness in {@code plugins/cache/<harness>/cat}, so that no folder is a version folder of two harnesses,
 * and installs a plugin as a harness does: {@code register} copies the plugin in the
 * marketplace folder into the folder of the version that it is asked to register, and records that version in
 * {@link #registeredVersion(Path)}. Each home's configuration holds the permission, sandbox and consented entries that
 * the integration added and did not remove, so each entry is added once. The harness integration contract checks this
 * behavior on this integration and on the Claude Code and Codex integrations; the failures that a test names and the
 * recorded calls are test controls and observations.
 */
public final class RecordingIntegration implements HarnessIntegration
{
	/**
	 * Waits for nothing, as the harness program does not retry its deletions.
	 */
	private static final Waiting NO_WAIT = interval -> () ->
	{
	};
	/**
	 * The harness.
	 */
	private final String harness;
	/**
	 * Each call's name followed by its home, in call order.
	 */
	private final List<String> calls = new ArrayList<>();
	/**
	 * The calls that throw an {@code IOException}, as a harness program that fails would.
	 */
	private final Map<String, IOException> failing = new HashMap<>();
	/**
	 * The calls that throw an unchecked exception, standing in for a process that stops mid-operation.
	 */
	private final Set<String> crashing = new HashSet<>();
	/**
	 * The entries that {@code permissions} reports as maintained, which {@code installPermissions} adds.
	 */
	private final Map<String, List<String>> maintained = new LinkedHashMap<>();
	/**
	 * The entries that each home's configuration holds, by home.
	 */
	private final Map<Path, Map<String, List<String>>> configurations = new HashMap<>();
	/**
	 * The entries that each {@code removePermissions} call received.
	 */
	private final List<Map<String, List<String>>> removed = new ArrayList<>();
	/**
	 * The sandbox entries that {@code sandboxEntries} reports as maintained, which {@code installSandboxEntries} adds.
	 */
	private Map<String, List<String>> sandbox = Map.of();
	/**
	 * The version that each {@code register} call received, in call order.
	 */
	private final List<PluginVersion> registered = new ArrayList<>();
	/**
	 * The question that {@code consentRequest} returns, or null when install needs no permission.
	 */
	private String question;
	/**
	 * Whether install stops when the user withholds the permission that {@code question} asks for.
	 */
	private boolean required = true;
	/**
	 * The entries that {@code installConsentedEntries} adds, which {@code sandboxEntries} also reports as maintained
	 * once they are added.
	 */
	private Map<String, List<String>> consented = Map.of();
	/**
	 * The sentence that {@code describeAdded} returns when the added entries hold a consented entry.
	 */
	private String consentNotice = "";
	/**
	 * The sentence that {@code describeAdded} returns for each added entry key, standing for an entry that a setting
	 * of the user's shares.
	 */
	private final Map<String, String> notices = new LinkedHashMap<>();
	/**
	 * The sentence that {@code describeRetained} returns for each entry key that the user changed after install
	 * added it.
	 */
	private final Map<String, String> changed = new LinkedHashMap<>();
	/**
	 * Whether {@code installReadOnlyEntries} adds entries for its files.
	 */
	private boolean readOnly;
	/**
	 * Whether the sandbox entries for another harness name that harness's home, as the entries of a real harness do.
	 */
	private boolean namingOtherHomes;
	/**
	 * Where this harness's sandbox lets its commands write.
	 */
	private SandboxWrites writes = SandboxWrites.NONE;
	/**
	 * The working directories that the installer passed when it asked where this harness's sandbox lets its commands
	 * write.
	 */
	private final List<Path> askedWorkingDirectories = new ArrayList<>();
	/**
	 * What the program that the installer passed, each time it asked where this harness's sandbox lets its commands
	 * write, answered to {@code --version}, or empty where the installer passed none.
	 */
	private final List<Optional<String>> askedPrograms = new ArrayList<>();
	/**
	 * The recommendation on the harness's sandbox that this harness gives at install, or empty for none.
	 */
	private Optional<String> sandboxRecommendation = Optional.empty();
	/**
	 * The platforms that the installer passed each time it asked for a recommendation on the harness's sandbox.
	 */
	private final List<Platform> recommendationPlatforms = new ArrayList<>();
	/**
	 * The {@code keepData} argument of each {@code unregister} call, in call order.
	 */
	private final List<Boolean> keptData = new ArrayList<>();
	/**
	 * Whether {@code unregister} deletes the plugin data directory unless it is asked to keep it, as Claude Code does.
	 */
	private boolean deletesData;
	/**
	 * The files, relative to the user's home folder, that hold a secret for the harness's CAT sessions alone, which
	 * {@code removeUserSecrets} deletes when they exist.
	 */
	private final List<String> userSecrets = new ArrayList<>();
	/**
	 * Whether the harness runs the plugin from the version folder with the greatest name, as Codex does, instead of
	 * the version that it registered.
	 */
	private boolean greatestName;
	/**
	 * Whether {@code register} deletes the version folder of every other version, as Codex does when it replaces the
	 * plugin.
	 */
	private boolean deletesReplaced;
	/**
	 * Whether {@code preparePermissions} records and returns every maintained entry on each run, as Codex does when it
	 * writes the pending rules of the incoming version, instead of only the entries that the configuration lacks.
	 */
	private boolean preparesEveryRun;
	/**
	 * The number of times that the installer asked the harness to record the approval of CAT's hooks.
	 */
	private int hookTrustRefreshes;
	/**
	 * The sentence that {@code refreshHookTrust} returns as a notice, standing for a harness that will ask the user to
	 * review CAT's hooks, or empty when the harness runs them without a review.
	 */
	private Optional<String> hookTrustNotice = Optional.empty();

	/**
	 * Whether install warns when the search path names another program than the recorded one.
	 */
	private boolean warnsOfOtherProgram;

	/**
	 * Creates an integration of {@code harness-a} whose calls all succeed.
	 */
	public RecordingIntegration()
	{
		this("harness-a");
	}

	/**
	 * Creates an integration whose calls all succeed.
	 *
	 * @param harness the harness
	 */
	public RecordingIntegration(String harness)
	{
		this.harness = harness;
	}

	/**
	 * Makes a call fail with an {@code IOException} until {@link #succeed(String)} is called.
	 *
	 * @param call the call's name, such as {@code register}
	 * @return this integration
	 */
	public RecordingIntegration fail(String call)
	{
		return fail(call, new IOException(harness + " refused " + call));
	}

	/**
	 * Makes a call report a specific configuration failure until {@link #succeed(String)} is called.
	 *
	 * @param call the call's name
	 * @param failure the exception to throw
	 * @return this integration
	 */
	public RecordingIntegration fail(String call, IOException failure)
	{
		failing.put(call, failure);
		return this;
	}

	/**
	 * Makes a call stop with an unchecked exception, as if the process ended during it.
	 *
	 * @param call the call's name
	 * @return this integration
	 */
	public RecordingIntegration crash(String call)
	{
		crashing.add(call);
		return this;
	}

	/**
	 * Makes a call succeed again.
	 *
	 * @param call the call's name
	 * @return this integration
	 */
	public RecordingIntegration succeed(String call)
	{
		failing.remove(call);
		crashing.remove(call);
		return this;
	}

	/**
	 * Adds entries to those that the integration maintains, which the next permission installation adds to each home
	 * whose configuration lacks them.
	 *
	 * @param entries each configuration's maintained entries
	 * @return this integration
	 */
	public RecordingIntegration maintain(Map<String, List<String>> entries)
	{
		for (Map.Entry<String, List<String>> entry : entries.entrySet())
		{
			List<String> values = new ArrayList<>(maintained.getOrDefault(entry.getKey(), List.of()));
			for (String value : entry.getValue())
			{
				if (!values.contains(value))
					values.add(value);
			}
			maintained.put(entry.getKey(), List.copyOf(values));
		}
		return this;
	}

	/**
	 * Sets the sandbox entries that the integration maintains, which the next sandbox installation adds to each home
	 * whose configuration lacks them.
	 *
	 * @param entries each configuration's sandbox entries
	 * @return this integration
	 */
	public RecordingIntegration sandboxing(Map<String, List<String>> entries)
	{
		this.sandbox = Map.copyOf(entries);
		return this;
	}

	/**
	 * Makes install ask the user a question before it changes anything, as a configuration that shares the setting
	 * that CAT must change does, and sets the entries that it adds once the user agrees.
	 *
	 * @param question the question
	 * @param entries  the entries that {@code installConsentedEntries} adds
	 * @param notice   the sentence that tells the user that the entries change a shared setting
	 * @return this integration
	 */
	public RecordingIntegration asking(String question, Map<String, List<String>> entries, String notice)
	{
		this.question = question;
		this.required = true;
		this.consented = Map.copyOf(entries);
		this.consentNotice = notice;
		return this;
	}

	/**
	 * Makes install ask the user a question before it changes anything, as {@link #asking} does, for a change without
	 * which install goes on.
	 *
	 * @param question the question
	 * @param entries  the entries that {@code installConsentedEntries} adds
	 * @param notice   the sentence that tells the user that the entries change a shared setting
	 * @return this integration
	 */
	public RecordingIntegration askingOptionally(String question, Map<String, List<String>> entries, String notice)
	{
		asking(question, entries, notice);
		this.required = false;
		return this;
	}

	/**
	 * Makes an entry that installation adds one that a setting of the user's shares, so that the user is told about
	 * it.
	 *
	 * @param key      the entry's key
	 * @param sentence the sentence that {@code describeAdded} returns when the key is among the added entries
	 * @return this integration
	 */
	public RecordingIntegration describing(String key, String sentence)
	{
		notices.put(key, sentence);
		return this;
	}

	/**
	 * Stands for the user's change of an entry that install added, so that uninstall tells the user that it left it.
	 *
	 * @param key      the entry's key
	 * @param sentence the sentence that {@code describeRetained} returns when the key is among the added entries
	 * @return this integration
	 */
	public RecordingIntegration retaining(String key, String sentence)
	{
		changed.put(key, sentence);
		return this;
	}

	/**
	 * Makes {@code installReadOnlyEntries} add an entry for each of its files.
	 *
	 * @return this integration
	 */
	public RecordingIntegration denyingWrites()
	{
		this.readOnly = true;
		return this;
	}

	/**
	 * Makes the sandbox entries for another harness hold an entry {@code sandbox.json#other-home} that names that
	 * harness's home, so that an install for another set of homes retires the entries that name the earlier homes.
	 *
	 * @return this integration
	 */
	public RecordingIntegration namingOtherHomes()
	{
		this.namingOtherHomes = true;
		return this;
	}

	/**
	 * Makes {@link #sandboxWrites} return the given writes, as the user-level settings of this harness's home give them.
	 *
	 * @param writes where this harness's sandbox lets its commands write
	 * @return this integration
	 */
	public RecordingIntegration allowingWrites(SandboxWrites writes)
	{
		this.writes = writes;
		return this;
	}

	/**
	 * Makes {@link #sandboxRecommendation} return a recommendation.
	 *
	 * @param recommendation the recommendation
	 * @return this integration
	 */
	public RecordingIntegration recommendingSandbox(String recommendation)
	{
		this.sandboxRecommendation = Optional.of(recommendation);
		return this;
	}

	/**
	 * Returns the platforms that the installer passed each time it asked for a recommendation on the harness's
	 * sandbox.
	 *
	 * @return the platforms
	 */
	public List<Platform> recommendationPlatforms()
	{
		return List.copyOf(recommendationPlatforms);
	}

	/**
	 * Makes {@code unregister} delete the plugin data directory unless it is asked to keep it, as Claude Code's
	 * plugin uninstall does.
	 *
	 * @return this integration
	 */
	public RecordingIntegration deletingData()
	{
		this.deletesData = true;
		return this;
	}

	/**
	 * Makes a file of the user's home folder one that holds a secret for the harness's CAT sessions alone, which
	 * {@code removeUserSecrets} deletes when it exists.
	 *
	 * @param file the file, relative to the user's home folder
	 * @return this integration
	 */
	public RecordingIntegration holdingUserSecret(String file)
	{
		userSecrets.add(file);
		return this;
	}

	/**
	 * Makes the harness run the plugin from the version folder with the greatest name, as Codex does, instead of the
	 * version that it registered.
	 *
	 * @return this integration
	 */
	public RecordingIntegration runningGreatestName()
	{
		this.greatestName = true;
		return this;
	}

	/**
	 * Makes registration delete the version folder of every other version, as Codex does when it replaces the plugin,
	 * including the folder that the running installer belongs to.
	 *
	 * @return this integration
	 */
	public RecordingIntegration deletingReplaced()
	{
		this.deletesReplaced = true;
		return this;
	}

	/**
	 * Makes {@code preparePermissions} record and return every maintained entry on each run, as Codex does when it
	 * writes the pending rules of the incoming version, even when the configuration already holds them.
	 *
	 * @return this integration
	 */
	public RecordingIntegration preparingEveryRun()
	{
		this.preparesEveryRun = true;
		return this;
	}

	/**
	 * Makes install warn when the search path names another program than the recorded one, as it does for Codex.
	 *
	 * @return this integration
	 */
	public RecordingIntegration warningOfOtherProgram()
	{
		this.warnsOfOtherProgram = true;
		return this;
	}

	/**
	 * Returns the {@code keepData} argument of each unregistration.
	 *
	 * @return the arguments, in call order
	 */
	public List<Boolean> keptData()
	{
		return List.copyOf(keptData);
	}

	/**
	 * Returns the calls made so far with what each received.
	 *
	 * @return each call's name followed by a space and its subject, such as the harness home, in call order
	 */
	public List<String> callsWithSubjects()
	{
		return List.copyOf(calls);
	}

	/**
	 * Returns the calls made so far.
	 *
	 * @return each call's name, in call order
	 */
	public List<String> calls()
	{
		return calls.stream().map(call -> call.substring(0, call.indexOf(' '))).toList();
	}

	/**
	 * Returns the versions that registration was asked to register.
	 *
	 * @return each {@code register} call's version, in call order
	 */
	public List<PluginVersion> registered()
	{
		return List.copyOf(registered);
	}

	/**
	 * Returns the entries that each permission removal received.
	 *
	 * @return the removed entries, in call order
	 */
	public List<Map<String, List<String>>> removed()
	{
		return List.copyOf(removed);
	}

	/**
	 * Returns a harness session that uses this integration, a harness program that always succeeds and a replacer that
	 * never waits.
	 *
	 * @return the session
	 */
	public HarnessSession session()
	{
		return new HarnessSession(this, cli(), new FileReplacer(Platform.current(), () ->
		{
		}, Clock.systemUTC()));
	}

	/**
	 * Creates the {@code harness-a} program file that install finds on the search path of the platform that runs the
	 * test. Install never starts it.
	 *
	 * @param directory the directory to create the program in
	 * @return the program
	 * @throws IOException if the program cannot be written
	 */
	public static Path program(Path directory) throws IOException
	{
		// Windows finds only a program with one of the extensions that PATHEXT names
		String name = "harness-a";
		if (Platform.current().isWindows())
			name += ".exe";
		Path program = Files.writeString(Files.createDirectories(directory).resolve(name), "#!/bin/sh\n");
		// The file system's views stand for its stores' views here; asking the store would read the kernel's mount table
		if (program.getFileSystem().supportedFileAttributeViews().contains("posix"))
			Files.setPosixFilePermissions(program, PosixFilePermissions.fromString("rwx------"));
		return program;
	}

	/**
	 * Returns the variables of the test process's environment that install needs on Windows to record a program.
	 *
	 * @return {@code SystemRoot} on Windows, or no variable elsewhere
	 */
	public static Map<String, String> windowsVariables()
	{
		String systemRoot = System.getenv("SystemRoot");
		if (!Platform.current().isWindows() || systemRoot == null)
			return Map.of();
		return Map.of("SystemRoot", systemRoot);
	}

	/**
	 * Returns the variables that install records for a program on Windows, beside the harness's own variables and
	 * {@code PATH}, when the environment holds {@link #windowsVariables()}.
	 *
	 * @return the variables on Windows, or no variable elsewhere
	 */
	public static Map<String, String> recordedWindowsVariables()
	{
		Map<String, String> variables = new LinkedHashMap<>(windowsVariables());
		if (Platform.current().isWindows())
			variables.put("NoDefaultCurrentDirectoryInExePath", "1");
		return variables;
	}

	/**
	 * Returns where a harness keeps CAT's installation.
	 *
	 * @param harness the harness
	 * @param home    the absolute harness home
	 * @return the layout
	 */
	public static Layout layout(String harness, Path home)
	{
		String cacheFolder = "cat";
		if (!harness.equals("harness-a"))
			cacheFolder = harness;
		return new Layout(home, cacheFolder);
	}

	/**
	 * Returns the runner of a {@code harness-a} program that exits with status 0 and no output for every command. The
	 * runner is the installer's own, and only the program's process is a stand-in, so no program starts.
	 *
	 * @return the runner
	 */
	public static HarnessCli cli()
	{
		return HarnessProgram.cli(_ -> new CommandResult(0, ""));
	}

	@Override
	public String harness()
	{
		return harness;
	}

	@Override
	public String productName()
	{
		return "Product " + harness;
	}

	/**
	 * Returns the variable that names the harness home, such as {@code HARNESS_A_HOME}.
	 *
	 * @return the variable's name
	 */
	@Override
	public String homeVariable()
	{
		return harness.toUpperCase(Locale.ROOT).replace('-', '_') + "_HOME";
	}

	@Override
	public HarnessInstallation installation(Path home)
	{
		return layout(harness, home);
	}

	/**
	 * Returns the installation at the home that {@code <HARNESS>_HOME} names, or else at
	 * {@code <user home>/<harness>-home}.
	 */
	@Override
	public HarnessInstallation installation(Map<String, String> environment, Path userHome)
	{
		return layout(harness, HarnessInstallation.resolveHome(environment, homeVariable(), userHome,
			Path.of(harness + "-home")));
	}

	@Override
	public Path marketplaceFolder(Path home, PluginVersion version)
	{
		return layout(harness, home).marketplacePlugin();
	}

	/**
	 * Returns the file in which the harness records the version that it was last asked to install.
	 */
	@Override
	public List<Path> updatedFiles(Path home, Path plugin, PluginVersion version)
	{
		return List.of(registeredVersion(home));
	}

	@Override
	public SandboxWrites sandboxWrites(Path home, Path userHome, Path workingDirectory, Optional<HarnessCli> program)
	{
		askedWorkingDirectories.add(workingDirectory);
		askedPrograms.add(program.map(RecordingIntegration::versionAnswer));
		return writes;
	}

	/**
	 * Returns what a program answers to {@code --version}.
	 *
	 * @param program runs the program
	 * @return the output
	 * @throws UncheckedIOException if the program cannot be run
	 */
	private static String versionAnswer(HarnessCli program)
	{
		try
		{
			return program.run(List.of("--version")).output();
		}
		catch (IOException e)
		{
			throw new UncheckedIOException(e);
		}
	}

	/**
	 * Returns what the program that the installer passed, each time it asked where this harness's sandbox lets its
	 * commands write, answered to {@code --version}.
	 *
	 * @return the answers, each empty where the installer passed no program
	 */
	public List<Optional<String>> askedPrograms()
	{
		return Collections.unmodifiableList(askedPrograms);
	}

	@Override
	public Optional<String> sandboxRecommendation(Platform platform, Path home)
	{
		recommendationPlatforms.add(platform);
		return sandboxRecommendation;
	}

	/**
	 * Returns the working directories that the installer passed each time it asked where this harness's sandbox lets
	 * its commands write.
	 *
	 * @return the working directories, each null if the installer did not know one
	 */
	public List<Path> askedWorkingDirectories()
	{
		return Collections.unmodifiableList(askedWorkingDirectories);
	}

	@Override
	public String programName()
	{
		return "harness-a";
	}

	/**
	 * Returns {@code HARNESS_A_HOME}, naming the harness home.
	 */
	@Override
	public Map<String, String> programEnvironment(Path home, Map<String, String> environment)
	{
		return Map.of(homeVariable(), home.toString());
	}

	/**
	 * Records the call as {@code requireIdentity} and fails it when the test asked for that.
	 */
	@Override
	public void requireIdentity(CommandResult version) throws IOException
	{
		record("requireIdentity", "exit status " + version.exitCode());
		if (version.exitCode() != 0)
			throw new IOException(programName() + " --version failed with exit status " + version.exitCode());
	}

	@Override
	public boolean warnsOfOtherProgram()
	{
		return warnsOfOtherProgram;
	}

	/**
	 * A session of the harness runs the installer whenever it has a parent process: the nearest one stands for the
	 * session, and its command, which it may not report, for the session's program.
	 */
	@Override
	public Optional<SessionProgram> sessionProgram(List<ProcessDescription> ancestors,
		Map<String, String> environment)
	{
		return ancestors.stream().findFirst().map(parent -> new SessionProgram(parent.command().map(Path::of)));
	}

	@Override
	public void validateConfiguration(Path home) throws IOException
	{
		record("validateConfiguration", home);
	}

	/**
	 * Records the call and, when the marketplace folder holds a plugin, copies it into the folder of
	 * {@code version}, replacing an earlier copy.
	 */
	@Override
	public void register(Path home, PluginVersion version, HarnessCli cli, FileReplacer replacer) throws IOException
	{
		record("register", home);
		registered.add(version);
		Layout layout = layout(harness, home);
		Path source = layout.marketplacePlugin();
		if (!Files.isRegularFile(source.resolve(PluginDirectory.VERSION)))
			throw new IOException("The marketplace folder holds no plugin: " + source);
		Path target = layout.versionFolder(version);
		Files.createDirectories(target.getParent());
		LinkSafeDeletion.delete(target, target.getParent(), NO_WAIT);
		if (deletesReplaced)
		{
			try (DirectoryStream<Path> folders = Files.newDirectoryStream(target.getParent()))
			{
				for (Path folder : folders)
					LinkSafeDeletion.delete(folder, target.getParent(), NO_WAIT);
			}
		}
		TreeCopy.copy(source, target, replacer);
		Files.writeString(registeredVersion(home), version + "\n");
	}

	/**
	 * Returns the file in which the harness records the version that it was last asked to install.
	 *
	 * @param home the harness home
	 * @return the file
	 */
	public static Path registeredVersion(Path home)
	{
		return home.resolve("registered-version");
	}

	@Override
	public void unregister(Path home, HarnessCli cli, boolean keepData) throws IOException
	{
		record("unregister", home);
		keptData.add(keepData);
		if (!keepData && deletesData)
			LinkSafeDeletion.delete(layout(harness, home).dataDirectory(), home, NO_WAIT);
	}

	@Override
	public List<Path> removeUserSecrets(Path userHome) throws IOException
	{
		record("removeUserSecrets", userHome);
		List<Path> deleted = new ArrayList<>();
		for (String secret : userSecrets)
		{
			Path file = userHome.resolve(secret);
			if (Files.deleteIfExists(file))
				deleted.add(file);
		}
		return deleted;
	}

	/**
	 * Returns, for each file that {@link #holdingUserSecret} made one that holds a secret, the sentence
	 * {@code CAT could not look for <file> in the user's home folder.}, with the file relative to the home folder.
	 *
	 * @return the sentences
	 */
	@Override
	public List<String> describeUnsearchedUserSecrets()
	{
		calls.add("describeUnsearchedUserSecrets " + userSecrets);
		return userSecrets.stream().map(secret -> "CAT could not look for " + secret + " in the user's home folder.").
			toList();
	}

	@Override
	public List<String> describeUninstallWithoutPolicy(Path home, boolean keepData)
	{
		return List.of();
	}

	@Override
	public boolean runsInstead(PluginVersion candidate, PluginVersion active)
	{
		return greatestName && candidate.toString().compareTo(active.toString()) > 0;
	}

	@Override
	public Map<String, List<String>> installPermissions(Map<String, String> environment, Path home, Path installer,
		FileReplacer replacer, PermissionRecorder recorder)
		throws IOException
	{
		record("installPermissions", installer);
		recordAdditions(home, recorder);
		return add(home, maintained);
	}

	/**
	 * Adds incoming permissions without retiring those of the selected version; failure represents a configuration
	 * write rejected before registration.
	 *
	 * @param environment the recorded harness environment
	 * @param home        the harness home
	 * @param installer   the incoming launcher
	 * @param replacer    the configuration replacer
	 * @param recorder    records ownership before configuration replacement
	 * @return the added entries
	 * @throws IOException if the test rejects preparation
	 */
	@Override
	public Map<String, List<String>> preparePermissions(Map<String, String> environment, Path home, Path installer,
		FileReplacer replacer, PermissionRecorder recorder) throws IOException
	{
		record("preparePermissions", installer);
		if (preparesEveryRun)
		{
			recorder.record(Map.copyOf(maintained));
			add(home, maintained);
			return Map.copyOf(maintained);
		}
		recordAdditions(home, recorder);
		return add(home, maintained);
	}

	/**
	 * Records only absent entries, before the fake configuration changes.
	 *
	 * @param home     the harness home
	 * @param recorder records additions
	 * @throws IOException if recording fails
	 */
	private void recordAdditions(Path home, PermissionRecorder recorder) throws IOException
	{
		Map<String, List<String>> missing = new LinkedHashMap<>();
		for (Map.Entry<String, List<String>> entry : maintained.entrySet())
		{
			List<String> present = configuration(home).getOrDefault(entry.getKey(), List.of());
			missing.put(entry.getKey(), entry.getValue().stream().filter(value -> !present.contains(value)).toList());
		}
		recorder.record(missing);
	}

	@Override
	public boolean permissionsInstalled(Map<String, String> environment, Path home, Path installer)
	{
		return updatePermitted(environment, home, installer);
	}

	@Override
	public boolean updatePermitted(Map<String, String> environment, Path home, Path installer)
	{
		return maintained.entrySet().stream().allMatch(entry -> configuration(home).
			getOrDefault(entry.getKey(), List.of()).containsAll(entry.getValue()));
	}

	@Override
	public Map<String, List<String>> permissions(Map<String, String> environment, Path installer)
	{
		return Map.copyOf(maintained);
	}

	@Override
	public String latestUpdateCommand(Map<String, String> environment, Path installer)
	{
		return "recorded latest update";
	}

	/**
	 * Records the call with the other harness's home and the lock directory, and returns the entries that the test set.
	 */
	@Override
	public Map<String, List<String>> installSandboxEntries(Path home, HarnessInstallation other, Path catLocks,
		FileReplacer replacer) throws IOException
	{
		record("installSandboxEntries", other.home() + " " + catLocks);
		return add(home, otherEntries(other));
	}

	@Override
	public Map<String, List<String>> sandboxEntries(Path home, HarnessInstallation other, Path catLocks)
	{
		Map<String, List<String>> entries = new LinkedHashMap<>(otherEntries(other));
		if (consentedAdded(home))
			entries.putAll(consented);
		return entries;
	}

	/**
	 * Returns the sandbox entries for another harness.
	 *
	 * @param other the other harness's installation
	 * @return the entries that the test set, and the entry that names the other harness's home when the test asked
	 */
	private Map<String, List<String>> otherEntries(HarnessInstallation other)
	{
		Map<String, List<String>> entries = new LinkedHashMap<>(sandbox);
		if (namingOtherHomes)
			entries.put("sandbox.json#other-home", List.of(other.home().toString()));
		return entries;
	}

	/**
	 * Records the call with the files, and adds the entries that {@code readOnlyEntries} returns.
	 */
	@Override
	public Map<String, List<String>> installReadOnlyEntries(Path home, List<Path> files, FileReplacer replacer)
		throws IOException
	{
		record("installReadOnlyEntries", files.toString());
		return add(home, readOnlyEntries(home, files));
	}

	/**
	 * Returns an entry {@code read-only.json#denied} for each file once the test called {@link #denyingWrites()},
	 * otherwise none.
	 */
	@Override
	public Map<String, List<String>> readOnlyEntries(Path home, List<Path> files)
	{
		if (!readOnly || files.isEmpty())
			return Map.of();
		return Map.of("read-only.json#denied", files.stream().map(Path::toString).toList());
	}

	/**
	 * Returns the entries that {@code sandboxEntries} and {@code readOnlyEntries} report and that the home's
	 * configuration lacks.
	 */
	@Override
	public Map<String, List<String>> missingEntries(Path home, List<HarnessInstallation> others, Path catLocks,
		List<Path> startupFiles)
	{
		Map<String, List<String>> expected = new LinkedHashMap<>();
		for (HarnessInstallation other : others)
			expected.putAll(sandboxEntries(home, other, catLocks));
		expected.putAll(readOnlyEntries(home, startupFiles));
		Map<String, List<String>> missing = new LinkedHashMap<>();
		for (Map.Entry<String, List<String>> entry : expected.entrySet())
		{
			List<String> present = configuration(home).getOrDefault(entry.getKey(), List.of());
			List<String> absent = entry.getValue().stream().filter(value -> !present.contains(value)).toList();
			if (!absent.isEmpty())
				missing.put(entry.getKey(), absent);
		}
		return Map.copyOf(missing);
	}

	/**
	 * Returns the question that the test set, until the user's change was made.
	 */
	@Override
	public Optional<ConsentRequest> consentRequest(Path home, Path catLocks)
	{
		if (consentedAdded(home) || question == null)
			return Optional.empty();
		return Optional.of(new ConsentRequest(question, required));
	}

	/**
	 * Records the call and returns the entries that the test set.
	 */
	@Override
	public Map<String, List<String>> installConsentedEntries(Path home, FileReplacer replacer) throws IOException
	{
		record("installConsentedEntries", home);
		if (question == null)
			return Map.of();
		return add(home, consented);
	}

	@Override
	public List<String> describeAdded(Path home, Map<String, List<String>> added)
	{
		List<String> sentences = new ArrayList<>(describe(notices, added));
		if (consented.keySet().stream().anyMatch(added::containsKey))
			sentences.add(consentNotice);
		return List.copyOf(sentences);
	}

	/**
	 * Makes {@link #refreshHookTrust} return a notice, standing for a harness that will ask the user to review CAT's
	 * hooks.
	 *
	 * @param notice the sentence
	 * @return this integration
	 */
	public RecordingIntegration noticeOnHookTrust(String notice)
	{
		this.hookTrustNotice = Optional.of(notice);
		return this;
	}

	/**
	 * Counts the call and returns the notice that {@link #noticeOnHookTrust} set, or no sentence, standing for a harness
	 * that runs plugin hooks without a review.
	 */
	@Override
	public List<String> refreshHookTrust(Path home, Path installer, HarnessCli cli, FileReplacer replacer)
	{
		++hookTrustRefreshes;
		return hookTrustNotice.stream().toList();
	}

	/**
	 * Returns how many times the installer asked the harness to record the approval of CAT's hooks, which starts a
	 * process of the harness.
	 *
	 * @return the number of {@code refreshHookTrust} calls
	 */
	public int hookTrustRefreshes()
	{
		return hookTrustRefreshes;
	}

	/**
	 * Returns a group of the values that each key records, as values that its setting is set to.
	 */
	@Override
	public List<EntryGroup> describeEntries(Map<String, List<String>> recorded, Path installer)
	{
		List<EntryGroup> groups = new ArrayList<>();
		for (Map.Entry<String, List<String>> entry : recorded.entrySet())
		{
			String[] location = entry.getKey().split("#", 2);
			String setting = "";
			if (location.length == 2)
				setting = location[1];
			groups.add(new EntryGroup(EntryEffect.SETS_VALUE, Path.of(location[0]), setting, entry.getValue(),
				entry.getValue()));
		}
		return groups;
	}

	@Override
	public List<String> describeRetained(Path home, Map<String, List<String>> added)
	{
		return describe(changed, added);
	}

	/**
	 * Returns the sentences for the keys among the added entries.
	 *
	 * @param sentences each key's sentence
	 * @param added     the added entries
	 * @return the sentences, in the order in which the test set them
	 */
	private static List<String> describe(Map<String, String> sentences, Map<String, List<String>> added)
	{
		return sentences.entrySet().stream().filter(entry -> added.containsKey(entry.getKey())).
			map(Map.Entry::getValue).toList();
	}

	@Override
	public void removePermissions(Path home, Map<String, List<String>> entries, FileReplacer replacer)
		throws IOException
	{
		record("removePermissions", home);
		removed.add(Map.copyOf(entries));
		Map<String, List<String>> configuration = configuration(home);
		for (Map.Entry<String, List<String>> entry : entries.entrySet())
		{
			List<String> values = new ArrayList<>(configuration.getOrDefault(entry.getKey(), List.of()));
			values.removeAll(entry.getValue());
			if (values.isEmpty())
				configuration.remove(entry.getKey());
			else
				configuration.put(entry.getKey(), List.copyOf(values));
		}
	}

	/**
	 * Returns a copy of the entries that a home's configuration holds.
	 *
	 * @param home the harness home
	 * @return the entries currently held by the home
	 */
	public Map<String, List<String>> installedEntries(Path home)
	{
		return Map.copyOf(configuration(home));
	}

	/**
	 * Removes entries from a home's configuration, as a program that rewrites the configuration from an older copy
	 * would, without recording anything.
	 *
	 * @param home    the harness home
	 * @param entries the entries to remove
	 */
	public void loseEntries(Path home, Map<String, List<String>> entries)
	{
		Map<String, List<String>> configuration = configuration(home);
		for (Map.Entry<String, List<String>> entry : entries.entrySet())
		{
			List<String> values = new ArrayList<>(configuration.getOrDefault(entry.getKey(), List.of()));
			values.removeAll(entry.getValue());
			if (values.isEmpty())
				configuration.remove(entry.getKey());
			else
				configuration.put(entry.getKey(), List.copyOf(values));
		}
	}

	/**
	 * Adds the entries that a home's configuration lacks.
	 *
	 * @param home    the harness home
	 * @param entries the entries to hold
	 * @return the entries that were added
	 */
	private Map<String, List<String>> add(Path home, Map<String, List<String>> entries)
	{
		Map<String, List<String>> configuration = configuration(home);
		Map<String, List<String>> added = new LinkedHashMap<>();
		for (Map.Entry<String, List<String>> entry : entries.entrySet())
		{
			List<String> values = new ArrayList<>(configuration.getOrDefault(entry.getKey(), List.of()));
			List<String> missing = entry.getValue().stream().filter(value -> !values.contains(value)).toList();
			if (missing.isEmpty())
				continue;
			values.addAll(missing);
			configuration.put(entry.getKey(), List.copyOf(values));
			added.put(entry.getKey(), missing);
		}
		return Map.copyOf(added);
	}

	/**
	 * Returns whether a home's configuration holds every consented entry.
	 *
	 * @param home the harness home
	 * @return true if the consented entries were added and not removed
	 */
	private boolean consentedAdded(Path home)
	{
		if (question == null)
			return false;
		Map<String, List<String>> configuration = configuration(home);
		return consented.entrySet().stream().allMatch(entry ->
			configuration.getOrDefault(entry.getKey(), List.of()).containsAll(entry.getValue()));
	}

	/**
	 * Returns the entries that a home's configuration holds.
	 *
	 * @param home the harness home
	 * @return the modifiable entries
	 */
	private Map<String, List<String>> configuration(Path home)
	{
		return configurations.computeIfAbsent(home, _ -> new LinkedHashMap<>());
	}

	/**
	 * Records a call and fails it when the test asked for that.
	 *
	 * @param call the call's name
	 * @param subject what it received, such as the harness home
	 * @throws IOException if the test made the call fail
	 */
	private void record(String call, Object subject) throws IOException
	{
		calls.add(call + " " + subject);
		if (crashing.contains(call))
			throw new IllegalStateException(harness + " stopped during " + call);
		IOException failure = failing.get(call);
		if (failure != null)
			throw failure;
	}

	/**
	 * Where the generic harness keeps CAT's installation: its marketplace in {@code plugins/cat-marketplace}, with the
	 * plugin in {@code plugins/cat}, the version folders in {@code plugins/cache/<cache folder>/cat} and the plugin
	 * data in {@code plugins/data/cat-cat}. The harness also keeps a copy of each version in {@code plugins/copies},
	 * named {@code copy-} and then the version, which stands for a harness, such as Claude Code, that keeps its own
	 * copies under other names.
	 *
	 * @param home        the absolute harness home
	 * @param cacheFolder the folder in {@code plugins/cache} that holds the folder of the version folders
	 */
	public record Layout(Path home, String cacheFolder) implements HarnessInstallation
	{
		/**
		 * The text before the version in the name of the harness's copy of a plugin version.
		 */
		private static final String COPY_PREFIX = "copy-";

		/**
		 * Creates the layout of {@code harness-a}, whose version folders lie in {@code plugins/cache/cat/cat}.
		 *
		 * @param home the absolute harness home
		 */
		public Layout(Path home)
		{
			this(home, "cat");
		}

		/**
		 * Creates the layout.
		 *
		 * @param home        the absolute harness home
		 * @param cacheFolder the folder in {@code plugins/cache} that holds the folder of the version folders
		 */
		public Layout
		{
			if (!home.isAbsolute())
				throw new IllegalArgumentException("home must be absolute: " + home);
			home = home.normalize();
		}

		@Override
		public Path marketplaceRoot()
		{
			return home.resolve("plugins/cat-marketplace");
		}

		@Override
		public Path marketplacePlugin()
		{
			return marketplaceRoot().resolve("plugins/cat");
		}

		@Override
		public Path cacheRoot()
		{
			return home.resolve("plugins/cache");
		}

		@Override
		public Path versionFolders()
		{
			return cacheRoot().resolve(cacheFolder).resolve("cat");
		}

		@Override
		public List<Path> versionCopyFolders()
		{
			return List.of(versionFolders(), copies());
		}

		@Override
		public Optional<PluginVersion> copiedVersion(Path folder, String name)
		{
			if (!folder.equals(copies()))
				return HarnessInstallation.super.copiedVersion(folder, name);
			if (!name.startsWith(COPY_PREFIX))
				return Optional.empty();
			return HarnessInstallation.super.copiedVersion(folder, name.substring(COPY_PREFIX.length()));
		}

		@Override
		public Path dataDirectory()
		{
			return home.resolve("plugins/data/cat-cat");
		}

		/**
		 * Returns the harness's copy of a plugin version.
		 *
		 * @param version the plugin version
		 * @return the copy's folder
		 */
		public Path copy(PluginVersion version)
		{
			return copies().resolve(COPY_PREFIX + version);
		}

		/**
		 * Returns the folder of the harness's own copies of the plugin versions.
		 *
		 * @return the folder
		 */
		private Path copies()
		{
			return home.resolve("plugins/copies");
		}
	}
}
