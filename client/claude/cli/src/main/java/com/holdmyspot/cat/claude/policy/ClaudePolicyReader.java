package com.holdmyspot.cat.claude.policy;

import com.holdmyspot.cat.claude.installer.ClaudeReleaseFacts;
import com.holdmyspot.cat.claude.installer.ClaudeReleaseFacts.SettingsLayout;
import com.holdmyspot.cat.claude.installer.ClaudeWriteGrants;
import com.holdmyspot.cat.common.BoundedInput;
import com.holdmyspot.cat.common.Platform;
import com.holdmyspot.cat.common.SandboxPlaceholderFiles;
import com.holdmyspot.cat.common.facts.DetectedDifferences;
import com.holdmyspot.cat.common.facts.VersionDifferences;
import com.holdmyspot.cat.common.runner.policy.ProcessDescription;
import com.holdmyspot.cat.common.runner.policy.HarnessProcesses;
import com.holdmyspot.cat.common.runner.policy.ParentPolicy;
import com.holdmyspot.cat.common.runner.policy.PolicyRefusal;
import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

/**
 * Reads the sandbox policy of a Claude Code session from its process's command line and the settings files that the
 * session loads.
 * <p>
 * Each source that CAT cannot read is refused. A source whose effect on the session is uncertain, such as a settings
 * file that appeared after the session started, contributes only the entries that narrow the policy.
 * <p>
 * The session is read by the facts of its release of Claude Code. Where that release was not scanned, what those facts
 * do not list is not refused; {@link #versionNotice(ClaudeSession)} and {@link #laterVersionDifferences()} name it.
 * Where CAT cannot read all of the paths that such a release lets commands write, the session is refused if CAT reads
 * a settings file that the release does not protect, such as managed settings, since the commands may change it.
 */
public final class ClaudePolicyReader
{
	/**
	 * The name of the harness as the user knows it, for {@link PolicyRefusal#messageFor(String)}.
	 */
	public static final String HARNESS_NAME = "Claude Code";
	/**
	 * The largest settings file that CAT reads.
	 */
	private static final int MAXIMUM_SETTINGS_BYTES = 1024 * 1024;
	/**
	 * The most sources of uncertain effect that one reading combines.
	 */
	private static final int MAXIMUM_UNCERTAIN_SOURCES = 8;
	/**
	 * The fix of a refusal that a settings file causes.
	 */
	private static final String FILE_FIX = "Correct or remove that file, then start a new session";
	/**
	 * The fix of a refusal that the session's process causes.
	 */
	private static final String PROCESS_FIX = "Start a new Claude Code session";
	/**
	 * The running processes.
	 */
	private final HarnessProcesses processes;
	/**
	 * The platform that the sessions run on.
	 */
	private final Platform platform;
	/**
	 * The JSON parser.
	 */
	private final JsonMapper json = JsonMapper.builder().build();
	/**
	 * The differences that the readings have detected between a session and the facts that it is read by.
	 */
	private final DetectedDifferences detected = new DetectedDifferences();

	/**
	 * Creates a reader.
	 *
	 * @param processes the running processes
	 * @param platform  the platform that the sessions run on
	 * @throws NullPointerException if any of the arguments are null
	 */
	public ClaudePolicyReader(HarnessProcesses processes, Platform platform)
	{
		requireThat(processes, "processes").isNotNull();
		requireThat(platform, "platform").isNotNull();
		this.processes = processes;
		this.platform = platform;
	}

	/**
	 * Returns the platform that the sessions run on.
	 *
	 * @return the platform
	 */
	public Platform platform()
	{
		return platform;
	}

	/**
	 * Reads a session's policy when CAT first meets the session.
	 *
	 * @param session the session
	 * @return the reading
	 * @throws NullPointerException if {@code session} is null
	 * @throws IOException          if a file cannot be read
	 * @throws PolicyRefusal        if CAT cannot read the policy safely
	 */
	public ClaudePolicyReading read(ClaudeSession session) throws IOException, PolicyRefusal
	{
		requireThat(session, "session").isNotNull();
		return read(session, null, false, detected.reading(session.facts()));
	}

	/**
	 * Returns what CAT tells the user about the release of the Claude Code that runs a session.
	 *
	 * @param session the session
	 * @return the notice: where the release was not scanned, the scanned releases, the release whose facts CAT reads
	 *   the session by and each difference from them that CAT detected; where the release is not known, that it is not
	 *   known; or empty where the release was scanned
	 * @throws NullPointerException if {@code session} is null
	 */
	public Optional<String> versionNotice(ClaudeSession session)
	{
		requireThat(session, "session").isNotNull();
		VersionDifferences differences = detected.noticeReading(session.facts());
		try
		{
			read(session, null, false, differences);
		}
		catch (PolicyRefusal e)
		{
			differences.readingFailed(e.messageFor(HARNESS_NAME));
		}
		catch (IOException e)
		{
			differences.readingFailed(e.toString());
		}
		return differences.notice();
	}

	/**
	 * Returns a message about each difference that a reading of a session detected and that neither an earlier call of
	 * this method nor {@link #versionNotice(ClaudeSession)} has named.
	 *
	 * @return the messages, in the order that the readings first detected the differences
	 */
	public List<String> laterVersionDifferences()
	{
		return detected.takeUntold();
	}

	/**
	 * Reads the options of the command line that started a session, for the reading of where its sandbox lets commands
	 * write. It does not read any settings file.
	 *
	 * @param session the session
	 * @return the options that decide which settings apply to the session
	 * @throws NullPointerException if {@code session} is null
	 * @throws PolicyRefusal        if the session's process is not running, the operating system does not report its
	 *                              command line, or the command line holds an option that CAT cannot read
	 */
	public ClaudeWriteGrants.Launch readLaunch(ClaudeSession session) throws PolicyRefusal
	{
		requireThat(session, "session").isNotNull();
		long processId = session.processId();
		ProcessDescription process = processes.find(processId).orElseThrow(() -> new PolicyRefusal("the session's " +
			"Claude Code process " + processId + " is not running", PROCESS_FIX));
		if (process.command().isEmpty() || process.arguments().isEmpty())
		{
			throw new PolicyRefusal("the operating system does not report the command line of the Claude Code " +
				"process " + processId, PROCESS_FIX);
		}
		ClaudeCommandLine commandLine = ClaudeCommandLine.parse(process.arguments().get(),
			detected.reading(session.facts()));
		Optional<Set<String>> sources = Optional.empty();
		if (commandLine.settingSources().isPresent())
		{
			Set<String> names = new LinkedHashSet<>();
			for (Map.Entry<String, SettingsScope> entry : ClaudeOptionFacts.SETTING_SOURCE_NAMES.entrySet())
			{
				if (commandLine.settingSources().get().contains(entry.getValue()))
					names.add(entry.getKey());
			}
			sources = Optional.of(names);
		}
		return new ClaudeWriteGrants.Launch(commandLine.addDirectories(), commandLine.settings(), sources,
			commandLine.deniedTools(), commandLine.restricted());
	}

	/**
	 * Reads a session's policy again, for a child session that the parent requests.
	 *
	 * @param session  the session
	 * @param snapshot the reading of the session when CAT first met it
	 * @return the accesses that both readings give
	 * @throws NullPointerException if any of the arguments are null
	 * @throws IOException          if a file cannot be read
	 * @throws PolicyRefusal        if CAT cannot read the policy safely, or the session's process is not the one of
	 *                              {@code snapshot}
	 */
	public ParentPolicy reread(ClaudeSession session, ClaudePolicyReading snapshot) throws IOException, PolicyRefusal
	{
		requireThat(snapshot, "snapshot").isNotNull();
		return snapshot.policy().intersect(currentPolicy(session, snapshot));
	}

	/**
	 * Reads the current policy of the same process without intersecting it with the startup policy.
	 *
	 * @param session the session
	 * @param snapshot the first authenticated reading
	 * @return the current reading, used alongside the startup policy for source trust checks
	 * @throws NullPointerException if either argument is null
	 * @throws IOException if a file cannot be read
	 * @throws PolicyRefusal if CAT cannot authenticate the process or safely read its policy
	 */
	public ParentPolicy currentPolicy(ClaudeSession session, ClaudePolicyReading snapshot)
		throws IOException, PolicyRefusal
	{
		requireThat(session, "session").isNotNull();
		requireThat(snapshot, "snapshot").isNotNull();
		return read(session, snapshot, false, detected.reading(session.facts())).policy();
	}

	/**
	 * Reads the current policy of the sandbox that confines a command of the same process, for a command that showed
	 * by its probe that the sandbox confines it: the policy that the current settings give the sandbox once it runs,
	 * whatever they say about turning it on.
	 *
	 * @param session  the session
	 * @param snapshot the first authenticated reading
	 * @return the policy, or one without a sandbox if the managed settings keep the sandbox from running on the
	 *   session's platform
	 * @throws NullPointerException if either argument is null
	 * @throws IOException          if a file cannot be read
	 * @throws PolicyRefusal        if CAT cannot authenticate the process or safely read its policy
	 */
	public ParentPolicy confinedPolicy(ClaudeSession session, ClaudePolicyReading snapshot)
		throws IOException, PolicyRefusal
	{
		requireThat(session, "session").isNotNull();
		requireThat(snapshot, "snapshot").isNotNull();
		return read(session, snapshot, true, detected.reading(session.facts())).policy();
	}

	/**
	 * Reads a session's policy.
	 *
	 * @param session     the session
	 * @param snapshot    the earlier reading, or null if there is none
	 * @param confined    {@code true} for the policy of the sandbox that confines a command of the session, whatever
	 *                    the settings say about turning it on
	 * @param differences the facts to read the session by, which collects the differences from them
	 * @return the reading
	 * @throws IOException   if a file cannot be read
	 * @throws PolicyRefusal if CAT cannot read the policy safely
	 */
	private ClaudePolicyReading read(ClaudeSession session, ClaudePolicyReading snapshot, boolean confined,
		VersionDifferences differences) throws IOException, PolicyRefusal
	{
		SettingsLayout layout = ClaudeReleaseFacts.layout(differences.selection());
		long processId = session.processId();
		ProcessDescription process = processes.find(processId).orElseThrow(() -> new PolicyRefusal("the session's " +
			"Claude Code process " + processId + " is not running", PROCESS_FIX));
		String start = process.start().orElseThrow(() -> new PolicyRefusal("the operating system does not report " +
			"when the Claude Code process " + processId + " started, so CAT cannot tell it from a later process " +
			"with the same ID", PROCESS_FIX));
		if (snapshot != null && !start.equals(snapshot.processStart()))
		{
			throw new PolicyRefusal("the session's Claude Code process " + processId + " has ended, and another " +
				"process now has its ID", PROCESS_FIX);
		}
		if (process.command().isEmpty() || process.arguments().isEmpty())
		{
			throw new PolicyRefusal("the operating system does not report the command line of the Claude Code " +
				"process " + processId, PROCESS_FIX);
		}
		ClaudeCommandLine commandLine = ClaudeCommandLine.parse(process.arguments().get(), differences);

		for (Path source : session.unreadableManagedSources())
		{
			if (Files.exists(source))
			{
				throw new PolicyRefusal("the managed settings in " + source + " are in a form that CAT cannot read",
					"Move those settings to " + session.managedDirectory().resolve(layout.managedFile()) +
						", then start a new session");
			}
		}

		// Each group is a set of sources whose effect is either certain, or uncertain as a whole
		List<SettingsLayer> certain = new ArrayList<>();
		List<List<SettingsLayer>> uncertain = new ArrayList<>();
		List<SettingsLayer> fileManaged = managedLayers(session.managedDirectory(), layout);
		List<List<SettingsLayer>> otherManaged = new ArrayList<>();
		Path remote = session.configurationDirectory().resolve(layout.remoteSettings());
		if (Files.exists(remote))
			otherManaged.add(List.of(fileLayer(SettingsScope.MANAGED, remote, session.configurationDirectory())));
		for (Path directory : session.otherManagedDirectories())
		{
			List<SettingsLayer> layers = managedLayers(directory, layout);
			if (!layers.isEmpty())
				otherManaged.add(layers);
		}
		if (otherManaged.isEmpty())
			certain.addAll(fileManaged);
		else
		{
			// Which managed source wins when several exist is not certain
			if (!fileManaged.isEmpty())
				uncertain.add(fileManaged);
			uncertain.addAll(otherManaged);
		}
		certain.addAll(scopedLayers(session, commandLine, layout));

		Set<Path> sources = new LinkedHashSet<>();
		for (SettingsLayer layer : certain)
			layer.file().ifPresent(sources::add);
		for (List<SettingsLayer> group : uncertain)
		{
			for (SettingsLayer layer : group)
				layer.file().ifPresent(sources::add);
		}
		if (snapshot != null)
		{
			// The session may not have loaded a settings file that appeared after CAT first read its policy
			for (SettingsLayer layer : List.copyOf(certain))
			{
				if (layer.file().isPresent() && !snapshot.sources().contains(layer.file().get()))
				{
					certain.remove(layer);
					uncertain.add(List.of(layer));
				}
			}
		}
		if (uncertain.size() > MAXIMUM_UNCERTAIN_SOURCES)
		{
			throw new PolicyRefusal(uncertain.size() + " of the session's settings sources may or may not apply " +
				"to it, more than CAT combines", "Remove the settings files that appeared after the session " +
				"started, then start a new session");
		}

		ParentPolicy policy = null;
		Set<String> portLimitedDomains = new LinkedHashSet<>();
		for (int subset = 0; subset < 1 << uncertain.size(); ++subset)
		{
			List<SettingsLayer> layers = new ArrayList<>(certain);
			for (int i = 0; i < uncertain.size(); ++i)
			{
				if ((subset & 1 << i) != 0)
					layers.addAll(uncertain.get(i));
			}
			// A stable sort keeps the order of the layers within a scope
			layers.sort(Comparator.comparingInt((SettingsLayer layer) ->
				layout.scopesHighestFirst().indexOf(layer.scope().name().toLowerCase(Locale.ROOT))));
			ClaudePolicyComputation.Computed computed = ClaudePolicyComputation.compute(layers, commandLine, session,
				platform, confined, differences);
			portLimitedDomains.addAll(computed.portLimitedDomains());
			if (policy == null)
				policy = computed.policy();
			else
				policy = policy.intersect(computed.policy());
		}
		assert policy != null;
		for (Path source : sources)
			policy.requireTrustedDespiteUnreadWrites(source);
		return new ClaudePolicyReading(policy, start, sources, portLimitedDomains);
	}

	/**
	 * Returns the managed settings of a folder.
	 *
	 * @param directory the folder
	 * @param layout    where the session's release finds its settings
	 * @return the settings, from the highest precedence to the lowest
	 * @throws IOException   if a file cannot be read
	 * @throws PolicyRefusal if a file cannot be parsed
	 */
	private List<SettingsLayer> managedLayers(Path directory, SettingsLayout layout)
		throws IOException, PolicyRefusal
	{
		List<SettingsLayer> layers = new ArrayList<>();
		Path dropIns = directory.resolve(layout.managedDropIns());
		if (Files.isDirectory(dropIns))
		{
			List<Path> files = new ArrayList<>();
			try (DirectoryStream<Path> stream = Files.newDirectoryStream(dropIns, "*.json"))
			{
				for (Path file : stream)
					files.add(file);
			}
			// Later files override earlier ones
			files.sort(Comparator.comparing((Path file) -> file.getFileName().toString()).reversed());
			for (Path file : files)
				layers.add(fileLayer(SettingsScope.MANAGED, file, directory));
		}
		Path file = directory.resolve(layout.managedFile());
		if (Files.exists(file))
			layers.add(fileLayer(SettingsScope.MANAGED, file, directory));
		return layers;
	}

	/**
	 * Returns the settings of the command line and of the user, project and local scopes that the session loads.
	 *
	 * @param session     the session
	 * @param commandLine the command line
	 * @param layout      where the session's release finds its settings
	 * @return the settings, from the highest precedence to the lowest
	 * @throws IOException   if a file cannot be read
	 * @throws PolicyRefusal if a file cannot be read or parsed
	 */
	private List<SettingsLayer> scopedLayers(ClaudeSession session, ClaudeCommandLine commandLine,
		SettingsLayout layout) throws IOException, PolicyRefusal
	{
		List<SettingsLayer> layers = new ArrayList<>();
		Path project = session.projectDirectory();
		if (commandLine.settings().isPresent())
		{
			String value = commandLine.settings().get();
			if (value.strip().startsWith("{"))
			{
				layers.add(new SettingsLayer(SettingsScope.FLAG, "the settings of Claude Code's option --settings",
					Optional.empty(), parse(value, "the settings of Claude Code's option --settings",
						"Correct the JSON of Claude Code's option --settings, then start a new session"),
					project));
			}
			else
			{
				Path file;
				try
				{
					file = project.resolve(value).normalize();
				}
				catch (InvalidPathException _)
				{
					throw new PolicyRefusal("the settings file " + value + " of Claude Code's option --settings " +
						"does not exist", "Start Claude Code with an existing settings file, then start a new session");
				}
				if (!Files.isRegularFile(file))
				{
					throw new PolicyRefusal("the settings file " + file + " of Claude Code's option --settings " +
						"does not exist", "Start Claude Code with an existing settings file, then start a new session");
				}
				layers.add(fileLayer(SettingsScope.FLAG, file, file.getParent()));
			}
		}
		Set<SettingsScope> scopes = EnumSet.of(SettingsScope.LOCAL, SettingsScope.PROJECT, SettingsScope.USER);
		if (commandLine.restricted())
			scopes.clear();
		commandLine.settingSources().ifPresent(scopes::retainAll);
		if (scopes.contains(SettingsScope.LOCAL))
			optionalLayer(layers, SettingsScope.LOCAL, project.resolve(layout.localSettings()), project);
		if (scopes.contains(SettingsScope.PROJECT))
			optionalLayer(layers, SettingsScope.PROJECT, project.resolve(layout.projectSettings()), project);
		if (scopes.contains(SettingsScope.USER))
		{
			Path configuration = session.configurationDirectory();
			optionalLayer(layers, SettingsScope.USER, configuration.resolve(layout.userSettings()), configuration);
		}
		return layers;
	}

	/**
	 * Adds the settings of a file if the file exists and is not what Claude Code's Linux sandbox puts at a protected
	 * settings path that does not exist.
	 *
	 * @param layers the settings to add to
	 * @param scope  the scope of the file
	 * @param file   the file
	 * @param root   the folder that relative sandbox paths of the file are relative to
	 * @throws IOException   if the file cannot be read
	 * @throws PolicyRefusal if the file cannot be parsed
	 */
	private void optionalLayer(List<SettingsLayer> layers, SettingsScope scope, Path file, Path root)
		throws IOException, PolicyRefusal
	{
		if (Files.exists(file) && !isSandboxPlaceholder(file))
			layers.add(fileLayer(scope, file, root));
	}

	/**
	 * Indicates whether a settings path holds what Claude Code's Linux sandbox puts at a protected path that does not
	 * exist: the null device that it mounts over the path for the commands it runs, or the empty file that nobody may
	 * write that it leaves on the host while such a command runs. Either sets no setting.
	 *
	 * @param file the settings path
	 * @return {@code true} if {@code file} is the null device or a sandbox placeholder file
	 * @throws IOException if the file's type or mode cannot be read, or Git fails
	 */
	private static boolean isSandboxPlaceholder(Path file) throws IOException
	{
		if (SandboxPlaceholderFiles.isPlaceholder(file))
			return true;
		// Windows has no null device in its file system
		Path nullDevice = Path.of("/dev/null");
		return Files.exists(nullDevice) && Files.isSameFile(file, nullDevice);
	}

	/**
	 * Returns the settings of a file. An empty file holds no settings.
	 *
	 * @param scope the scope of the file
	 * @param file  the file
	 * @param root  the folder that relative sandbox paths of the file are relative to
	 * @return the settings
	 * @throws IOException   if the file cannot be read
	 * @throws PolicyRefusal if the file is not empty and cannot be parsed
	 */
	private SettingsLayer fileLayer(SettingsScope scope, Path file, Path root) throws IOException, PolicyRefusal
	{
		String source = "the settings file " + file;
		String text = BoundedInput.readUtf8(file, MAXIMUM_SETTINGS_BYTES, "Claude Code settings");
		JsonNode settings;
		if (text.isEmpty())
			settings = json.createObjectNode();
		else
			settings = parse(text, source, FILE_FIX);
		return new SettingsLayer(scope, source, Optional.of(file), settings, root);
	}

	/**
	 * Parses settings.
	 *
	 * @param text   the settings as JSON
	 * @param source the source of the settings, as the user knows it
	 * @param fix    the fix of a refusal
	 * @return the settings
	 * @throws PolicyRefusal if the text is not a JSON object
	 */
	private JsonNode parse(String text, String source, String fix) throws PolicyRefusal
	{
		JsonNode settings;
		try
		{
			settings = json.readTree(text);
		}
		catch (JacksonException e)
		{
			throw new PolicyRefusal(source + " cannot be parsed as JSON: " + e.getOriginalMessage(), fix);
		}
		if (settings == null || !settings.isObject())
			throw new PolicyRefusal(source + " does not hold a JSON object", fix);
		return settings;
	}
}
