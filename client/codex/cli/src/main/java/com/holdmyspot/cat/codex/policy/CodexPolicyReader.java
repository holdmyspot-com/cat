package com.holdmyspot.cat.codex.policy;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.codex.installer.CodexParentProcess;
import com.holdmyspot.cat.codex.installer.CodexReleaseFacts;
import com.holdmyspot.cat.codex.installer.CodexWindowsSandbox;
import com.holdmyspot.cat.codex.installer.CodexWriteGrants;
import com.holdmyspot.cat.codex.layout.CodexInstallation;
import com.holdmyspot.cat.codex.optimizer.RolloutInterruptSignal;
import com.holdmyspot.cat.common.HarnessExecutable;
import com.holdmyspot.cat.common.Platform;
import com.holdmyspot.cat.common.SandboxWrites;
import com.holdmyspot.cat.common.WriteGrant;
import com.holdmyspot.cat.common.facts.FactSelection;
import com.holdmyspot.cat.common.facts.DetectedDifferences;
import com.holdmyspot.cat.common.facts.HarnessRelease;
import com.holdmyspot.cat.common.facts.VersionDifferences;
import com.holdmyspot.cat.common.optimizer.cli.HarnessVersion;
import com.holdmyspot.cat.common.runner.policy.ProcessDescription;
import com.holdmyspot.cat.common.runner.policy.HostAccess;
import com.holdmyspot.cat.common.runner.policy.ParentPolicy;
import com.holdmyspot.cat.common.runner.policy.PolicyRefusal;
import com.holdmyspot.cat.common.runner.policy.WriteUncertainty;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Pattern;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * Reads the sandbox policy of the Codex session that runs a hook, by the facts of the release that the session's Codex
 * program reports with {@code --version}.
 * <p>
 * The reader rebuilds the policy from the nearest Codex process's command line and Codex's configuration files. It
 * then narrows it by the policy that Codex recorded for the latest turn of the session and, when a subagent thread
 * asks, of that thread. So a record can only narrow what the configuration allows, and a thread identifier that does
 * not name a thread of this session changes nothing.
 * <p>
 * Every file that the policy comes from must lie outside what the session's commands may write, so that they cannot
 * have changed it. A sandbox mode, built-in profile, permission profile type or file system type that the reader does
 * not know is refused at any release. Where the launch is sandboxed and an option that decides the sandbox is given in
 * a form that the reader cannot read, the commands may write any of those files, so a session that has one is refused.
 * <p>
 * The same holds for the program that CAT runs to learn the release: the reader runs it once for each Codex process,
 * and only when it reads what selects the sandbox and no reading of where that sandbox may let commands write holds the
 * program. It also does not run the program where the launch is sandboxed, a reading says that the commands may write
 * more than CAT read, and CAT cannot read all of a latest turn record; it then reads the session as one of an unscanned
 * release. Otherwise it reads a session whose program it does not run as one of an unknown release.
 * <p>
 * <b>Thread Safety:</b> This class is thread-safe.
 */
public final class CodexPolicyReader
{
	/**
	 * The form of a Codex thread identifier.
	 */
	static final Pattern THREAD_ID = Pattern.compile(
		"[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}");
	/**
	 * The settings that choose Codex's Windows sandbox implementation, by dotted name.
	 */
	private static final List<String> SANDBOX_SELECTION = List.of("windows.sandbox", "windows.allow_mxc",
		"features.prefer_mxc");
	private final CodexSystemFiles systemFiles;
	private final HarnessVersion.Launcher versionLauncher;
	/**
	 * The differences that the readings have detected between a session and the facts that it is read by.
	 */
	private final DetectedDifferences detected = new DetectedDifferences();
	/**
	 * The facts that the session of each Codex process is read by. Its monitor guards it.
	 */
	private final Map<ProcessDescription, FactSelection> factsByProcess = new HashMap<>();

	/**
	 * Creates a reader.
	 *
	 * @param systemFiles     the machine-wide files that Codex reads
	 * @param versionLauncher runs {@code --version} of the session's Codex program
	 * @throws NullPointerException if any of the arguments are null
	 */
	public CodexPolicyReader(CodexSystemFiles systemFiles, HarnessVersion.Launcher versionLauncher)
	{
		requireThat(systemFiles, "systemFiles").isNotNull();
		requireThat(versionLauncher, "versionLauncher").isNotNull();
		this.systemFiles = systemFiles;
		this.versionLauncher = versionLauncher;
	}

	/**
	 * Reads the policy of a session that runs a command, as {@link #read(CodexSession, Optional)} does, except that a
	 * session that Codex's shared background server runs, whose command line gives no session's sandbox, has the
	 * latest turn policy that the asking thread's rollout records, and a thread whose rollout records none is refused.
	 * A command runs inside a turn, so its thread's rollout records that turn's policy before the command starts.
	 *
	 * @param session  the session
	 * @param threadId the {@code CODEX_THREAD_ID} of the thread that asks, or empty for the session's main thread
	 * @return the policy
	 * @throws NullPointerException if any of the arguments are null
	 * @throws IOException          if a source of the policy cannot be read
	 * @throws PolicyRefusal        if the policy cannot be established safely
	 */
	public ParentPolicy readForCommand(CodexSession session, Optional<String> threadId)
		throws IOException, PolicyRefusal
	{
		requireThat(session, "session").isNotNull();
		requireThat(threadId, "threadId").isNotNull();
		VersionDifferences differences = detected.reading(versionFacts(session, threadId));
		return readSession(session, threadId, differences).requireNetwork();
	}

	/**
	 * Returns each claim of what the session's commands may do, which a check of what CAT trusts applies one by one. A
	 * session whose network is off is read too.
	 *
	 * @param session  the session
	 * @param threadId the thread that asks, or empty for the session's main thread
	 * @return the claims
	 * @throws NullPointerException if any argument is null
	 * @throws IOException          if a source of the policy cannot be read
	 * @throws PolicyRefusal        if the policy cannot be established safely
	 */
	public List<ParentPolicy> readClaims(CodexSession session, Optional<String> threadId)
		throws IOException, PolicyRefusal
	{
		requireThat(session, "session").isNotNull();
		requireThat(threadId, "threadId").isNotNull();
		VersionDifferences differences = detected.reading(versionFacts(session, threadId));
		return List.copyOf(readSession(session, threadId, differences).claims());
	}

	/**
	 * Reads the policy.
	 *
	 * @param session  the session
	 * @param threadId the {@code CODEX_THREAD_ID} of the thread that asks, or empty for the session's main thread
	 * @return the policy
	 * @throws NullPointerException if any argument is null
	 * @throws IOException          if a file cannot be read
	 * @throws PolicyRefusal        if the policy cannot be read safely, or the session's network is off
	 */
	public ParentPolicy read(CodexSession session, Optional<String> threadId) throws IOException, PolicyRefusal
	{
		requireThat(session, "session").isNotNull();
		requireThat(threadId, "threadId").isNotNull();
		VersionDifferences differences = detected.reading(versionFacts(session, threadId));
		return readPolicy(session, threadId, differences).requireNetwork();
	}

	/**
	 * Returns what CAT tells the user about the release of the Codex that runs a session: for a release other than a
	 * scanned one, the releases that were scanned, the release whose facts CAT read the session by, and each difference
	 * from those facts that reading the session's policy meets.
	 *
	 * @param session  the session
	 * @param threadId the thread that asks, or empty for the session's main thread
	 * @return the notice, or empty if the release is scanned or unknown
	 * @throws NullPointerException if any argument is null
	 */
	public Optional<String> versionNotice(CodexSession session, Optional<String> threadId)
	{
		requireThat(session, "session").isNotNull();
		requireThat(threadId, "threadId").isNotNull();
		VersionDifferences differences = detected.noticeReading(versionFacts(session, threadId));
		if (differences.selection().keepsRefusals())
			return differences.notice();
		try
		{
			readSession(session, threadId, differences);
		}
		catch (PolicyRefusal e)
		{
			differences.readingFailed(e.messageFor(CodexReleaseFacts.HARNESS));
		}
		catch (IOException e)
		{
			differences.readingFailed(e.toString());
		}
		return differences.notice();
	}

	/**
	 * Returns a message about each difference that a reading of a session detected and that neither an earlier call of
	 * this method nor {@link #versionNotice(CodexSession, Optional)} has named.
	 *
	 * @return the messages, in the order that the readings first detected the differences
	 */
	public List<String> laterVersionDifferences()
	{
		return detected.takeUntold();
	}

	/**
	 * Reads the Windows sandbox selection that wins for a session's launch: the values of the settings that choose
	 * Codex's Windows sandbox implementation, {@code [windows] sandbox}, {@code [windows] allow_mxc} and
	 * {@code [features] prefer_mxc}, in the session's merged configuration, its profile file and {@code -c} overrides
	 * included. A session that Codex's shared background server runs, whose command line names neither, takes them
	 * from the configuration files alone.
	 * <p>
	 * On Windows, these settings choose the implementation that enforces the read denials of a session that this one
	 * asks for. So when this session's own policy, or an earlier policy that still bounds what the session asks for,
	 * denies a read there, the commands of each of those policies must be unable to change or create any file that the
	 * configuration is read from, or to put another file in its place by moving a folder above it. This includes a
	 * trusted project folder's configuration file.
	 * <p>
	 * A session can also change which project folders' files Codex reads, by creating a project root marker or
	 * {@code .git} in its working directory. The same therefore holds for a file that Codex does not read now although
	 * the trust entries could make it, as {@link CodexConfiguration#findUnreadProjectSources} finds them, and each of
	 * these settings that such a file sets must have the value that the session's configuration gives it.
	 *
	 * @param session         the session
	 * @param threadId        the thread that asks, or empty for the session's main thread
	 * @param platform        the platform that the session runs on
	 * @param earlierPolicies the policies that earlier readings of the session gave and that still bound what it asks
	 *                        for
	 * @return each setting that the configuration sets, by dotted name, and its value as TOML spells a string or a
	 *   boolean; empty if it sets none
	 * @throws NullPointerException if any argument is null
	 * @throws IOException          if a file cannot be read
	 * @throws PolicyRefusal        if the configuration cannot be read safely; on Windows, also if the session's policy
	 *                              cannot be read safely, or that policy or an earlier one denies a read and the
	 *                              commands of one of them may change, create or replace a file that the configuration
	 *                              is or could be read from, or a file that Codex does not read for the session sets
	 *                              one of these settings to another value than the session's configuration gives it
	 */
	public Map<String, String> readSandboxSelection(CodexSession session, Optional<String> threadId, Platform platform,
		List<ParentPolicy> earlierPolicies) throws IOException, PolicyRefusal
	{
		requireThat(session, "session").isNotNull();
		requireThat(threadId, "threadId").isNotNull();
		requireThat(platform, "platform").isNotNull();
		requireThat(earlierPolicies, "earlierPolicies").isNotNull();
		VersionDifferences differences = detected.reading(versionFacts(session, threadId));
		List<String> arguments = codexArguments(session);
		if (CodexCommandLine.runsSharedServer(arguments, differences.selection()))
			arguments = List.of();
		CodexLaunch launch = CodexCommandLine.parse(arguments, differences);
		Path codexHome = CodexInstallation.resolveHome(session.environment(), session.accountHome(), session.cwd());
		CodexConfiguration configuration = CodexConfiguration.load(systemFiles, codexHome, session.cwd(), launch,
			differences);
		if (platform.isWindows())
		{
			PolicyReading reading = readSession(session, threadId, differences);
			boolean deniesRead = !reading.policy().readDenials().isEmpty() ||
				earlierPolicies.stream().anyMatch(earlier -> !earlier.readDenials().isEmpty());
			if (deniesRead)
			{
				List<ParentPolicy> claims = new ArrayList<>(reading.claims());
				claims.addAll(earlierPolicies);
				List<Path> unreadSources = configuration.findUnreadProjectSources(
					CodexReleaseFacts.layout(differences.selection()), codexHome, session.cwd());
				requireImmovableSources(configuration.possibleSources(), claims);
				requireImmovableSources(unreadSources, claims);
				requireSameSandboxSelection(unreadSources, sandboxSelection(configuration.merged()));
			}
		}
		return sandboxSelection(configuration.merged());
	}

	/**
	 * Returns the settings of a configuration that select the Windows sandbox implementation.
	 *
	 * @param values the configuration's values
	 * @return each such setting that the values hold as a string or a boolean, by dotted name, and its value
	 */
	private static Map<String, String> sandboxSelection(JsonNode values)
	{
		Map<String, String> selection = new TreeMap<>();
		for (String key : SANDBOX_SELECTION)
		{
			int dot = key.indexOf('.');
			JsonNode value = values.path(key.substring(0, dot)).path(key.substring(dot + 1));
			if (value.isString() || value.isBoolean())
				selection.put(key, value.asString());
		}
		return selection;
	}

	/**
	 * Requires that each configuration file that Codex does not read, but could, sets each Windows sandbox selection
	 * that it holds to the value that the session's configuration gives it.
	 *
	 * @param files     the files, which need not exist
	 * @param selection the sandbox selection of the session's configuration, by dotted name
	 * @throws IOException   if a file cannot be read
	 * @throws PolicyRefusal if a file cannot be parsed or sets a sandbox selection to another value than the session's
	 */
	private static void requireSameSandboxSelection(List<Path> files, Map<String, String> selection)
		throws IOException, PolicyRefusal
	{
		for (Path file : files)
		{
			if (!Files.exists(file))
				continue;
			for (Map.Entry<String, String> setting : sandboxSelection(CodexConfiguration.parse(file)).entrySet())
			{
				String key = setting.getKey();
				if (setting.getValue().equals(selection.get(key)))
					continue;
				throw new PolicyRefusal("the Codex configuration file " + file + " sets \"" + key + "\" to another value " +
					"than the new session would get, and Codex does not read that file for this session, which is denied " +
					"a read and could have caused that by creating a project root marker or .git below the file's folder",
					"Remove \"" + key + "\" from " + file + ", or, if this session's configuration sets \"" + key +
					"\", give it the same value in that file, or remove the project root marker or .git that keeps " +
					"Codex from reading the file, then start a new session");
			}
		}
	}

	/**
	 * Returns the recommendation of Codex's {@code mxc} Windows sandbox implementation for a session, as
	 * {@link CodexWindowsSandbox#recommendation} gives it for the session's command line. A session whose command line
	 * CAT cannot read, or that Codex's shared background server runs, has an unknown command line.
	 *
	 * @param session  the session
	 * @param platform the platform that the session runs on
	 * @return the recommendation, or empty off native Windows or when Codex applies {@code mxc} to the session
	 * @throws NullPointerException if any of the arguments are null
	 * @throws IOException          if Codex's home cannot be resolved
	 */
	public Optional<String> sandboxRecommendation(CodexSession session, Platform platform) throws IOException
	{
		requireThat(session, "session").isNotNull();
		requireThat(platform, "platform").isNotNull();
		if (!platform.isWindows())
			return Optional.empty();
		Optional<CodexWriteGrants.Launch> launch = Optional.empty();
		try
		{
			VersionDifferences differences = detected.reading(versionFacts(session, Optional.empty()));
			List<String> arguments = codexArguments(session);
			if (!CodexCommandLine.runsSharedServer(arguments, differences.selection()))
			{
				CodexLaunch parsed = CodexCommandLine.parse(arguments, differences);
				launch = Optional.of(new CodexWriteGrants.Launch(parsed.overrides(), parsed.profile(),
					parsed.sandboxMode(), parsed.bypassSandbox(), parsed.addDirs(), parsed.ignoreUserConfig()));
			}
		}
		catch (PolicyRefusal _)
		{
			// The command line is then unknown, and so is the implementation that it selects
		}
		Path codexHome = CodexInstallation.resolveHome(session.environment(), session.accountHome(), session.cwd());
		return CodexWindowsSandbox.recommendation(platform, systemFiles.system(), codexHome, launch);
	}

	/**
	 * What the write test of a session replays of the session's launch.
	 *
	 * @param permissionsProfile the permissions profile that the session's {@code default_permissions} selects, or
	 *                           empty if the legacy {@code sandbox_mode} or Codex's default selects its sandbox
	 * @param selectingSetting   the setting that selects the session's sandbox, as a message names it
	 * @param overrides          the {@code key=value} overrides of the session's command line, in the order that
	 *                           Codex applies them
	 * @param configProfile      the configuration profile that the session's {@code -p} selects, or empty if none
	 */
	public record WriteTestLaunch(Optional<String> permissionsProfile, String selectingSetting, List<String> overrides,
		Optional<String> configProfile)
	{
		/**
		 * Creates a launch.
		 *
		 * @param permissionsProfile the permissions profile that the session selects, or empty
		 * @param selectingSetting   the setting that selects the session's sandbox
		 * @param overrides          the overrides of the session's command line
		 * @param configProfile      the configuration profile of the session's {@code -p}, or empty
		 * @throws NullPointerException     if any argument is null
		 * @throws IllegalArgumentException if {@code selectingSetting} is blank
		 */
		public WriteTestLaunch
		{
			requireThat(permissionsProfile, "permissionsProfile").isNotNull();
			requireThat(selectingSetting, "selectingSetting").isNotBlank();
			overrides = List.copyOf(overrides);
			requireThat(configProfile, "configProfile").isNotNull();
		}
	}

	/**
	 * Reads what the write test of a session replays of its launch: the permissions profile that the session selects,
	 * or the setting that selects its sandbox without one, and the command line's overrides and configuration
	 * profile. A session that Codex's shared background server runs has none of its own.
	 *
	 * @param session the session
	 * @return the launch
	 * @throws NullPointerException if {@code session} is null
	 * @throws IOException          if a file cannot be read
	 * @throws PolicyRefusal        if the command line or configuration cannot be read safely
	 */
	public WriteTestLaunch readWriteTestLaunch(CodexSession session) throws IOException, PolicyRefusal
	{
		requireThat(session, "session").isNotNull();
		VersionDifferences differences = detected.reading(versionFacts(session, Optional.empty()));
		List<String> arguments = codexArguments(session);
		if (CodexCommandLine.runsSharedServer(arguments, differences.selection()))
			arguments = List.of();
		CodexLaunch launch = CodexCommandLine.parse(arguments, differences);
		Path codexHome = CodexInstallation.resolveHome(session.environment(), session.accountHome(), session.cwd());
		CodexConfiguration configuration = CodexConfiguration.load(systemFiles, codexHome, session.cwd(), launch,
			differences);
		String setting;
		if (launch.sandboxMode().isPresent())
			setting = "the --sandbox option of the session's command line";
		else if (configuration.merged().has("sandbox_mode"))
			setting = "sandbox_mode";
		else if (configuration.merged().has("default_permissions"))
			setting = "default_permissions";
		else
			setting = "Codex's default sandbox, which neither sandbox_mode nor default_permissions sets";
		return new WriteTestLaunch(CodexPermissions.selectedProfile(configuration, launch), setting,
			launch.overrides(), launch.profile());
	}

	/**
	 * Indicates whether the user's {@code config.toml} in the session's Codex home alone selects the session's sandbox,
	 * so that a change to that file applies when the session starts again: the session's Codex process is not Codex's
	 * shared background server, whose command line does not give a session's sandbox; its command line neither selects
	 * a sandbox mode, bypasses the sandbox nor skips the user's configuration; the file sets
	 * {@code default_permissions} or {@code sandbox_mode}; and no configuration layer above the file, such as the
	 * profile file of {@code -p}, a project's configuration, the {@code -c} overrides or the machine's managed
	 * configuration, sets {@code default_permissions}, {@code sandbox_mode} or {@code permissions}.
	 *
	 * @param session the session
	 * @return {@code true} if the user's {@code config.toml} alone selects the session's sandbox
	 * @throws NullPointerException if {@code session} is null
	 * @throws IOException          if a file cannot be read
	 * @throws PolicyRefusal        if the command line or configuration cannot be read safely
	 */
	public boolean userConfigurationSelectsSandbox(CodexSession session) throws IOException, PolicyRefusal
	{
		requireThat(session, "session").isNotNull();
		VersionDifferences differences = detected.reading(versionFacts(session, Optional.empty()));
		List<String> arguments = codexArguments(session);
		if (CodexCommandLine.runsSharedServer(arguments, differences.selection()))
			return false;
		CodexLaunch launch = CodexCommandLine.parse(arguments, differences);
		if (launch.sandboxMode().isPresent() || launch.bypassSandbox() || launch.ignoreUserConfig())
			return false;
		Path codexHome = CodexInstallation.resolveHome(session.environment(), session.accountHome(), session.cwd());
		String userFileName = CodexReleaseFacts.layout(differences.selection()).userConfiguration();
		Optional<Path> userFile = Optional.of(codexHome.resolve(userFileName));
		CodexConfiguration configuration = CodexConfiguration.load(systemFiles, codexHome, session.cwd(), launch,
			differences);
		boolean selects = false;
		for (CodexConfiguration.Layer layer : configuration.layers())
		{
			ObjectNode values = layer.values();
			if (!layer.flags() && layer.file().equals(userFile))
				selects = values.has("default_permissions") || values.has("sandbox_mode");
			else if (selects && (values.has("default_permissions") || values.has("sandbox_mode") ||
				values.has("permissions")))
			{
				return false;
			}
		}
		return selects;
	}

	/**
	 * Reads where the session's sandbox may let commands write, with the overestimating reading that the folders-on-PATH
	 * check needs: it reports every grant that CAT cannot rule out, marks a grant possible when it cannot be sure that
	 * the sandbox applies it, and lists in the problems everything that it could not read. Unlike the reading that
	 * bounds a child session, a part of the policy that cannot be read never hides a grant: it becomes a problem, and
	 * the grants that it might have given are reported as possible.
	 *
	 * @param session  the session
	 * @param threadId the thread that asks, or empty for the session's main thread
	 * @return the grants, the denials that CAT is sure of, and the problems
	 * @throws NullPointerException if any argument is null
	 */
	public SandboxWrites readWideWrites(CodexSession session, Optional<String> threadId)
	{
		requireThat(session, "session").isNotNull();
		requireThat(threadId, "threadId").isNotNull();
		return writeGrants(session, threadId, detected.reading(versionFacts(session, threadId)));
	}

	/**
	 * Reads where the session's sandbox may let commands write, without running any program.
	 *
	 * @param session     the session
	 * @param threadId    the thread that asks, or empty for the session's main thread
	 * @param differences the facts to read the session by, which collects the differences from them
	 * @return the grants, the denials that CAT is sure of, and the problems
	 */
	private SandboxWrites writeGrants(CodexSession session, Optional<String> threadId, VersionDifferences differences)
	{
		List<String> problems = new ArrayList<>();
		Optional<CodexWriteGrants.Launch> launch = Optional.empty();
		try
		{
			List<String> arguments = codexArguments(session);
			if (!CodexCommandLine.runsSharedServer(arguments, differences.selection()))
			{
				CodexLaunch parsed = CodexCommandLine.parse(arguments, differences);
				launch = Optional.of(new CodexWriteGrants.Launch(parsed.overrides(), parsed.profile(),
					parsed.sandboxMode(), parsed.bypassSandbox(), parsed.addDirs(), parsed.ignoreUserConfig()));
			}
		}
		catch (PolicyRefusal e)
		{
			problems.add("CAT could not read this session's command line: " + e.reason() + ", so every grant that " +
				"the configuration could give is reported as possible");
		}
		Path codexHome = session.accountHome().resolve(".codex");
		try
		{
			codexHome = CodexInstallation.resolveHome(session.environment(), session.accountHome(), session.cwd());
		}
		catch (IOException | IllegalArgumentException e)
		{
			problems.add("CAT could not find Codex's home, so it read " + codexHome + ": " + e.getMessage());
		}
		List<CodexWriteGrants.Recorded> recorded = new ArrayList<>();
		List<Path> rollouts = new ArrayList<>();
		session.transcript().filter(Files::isRegularFile).ifPresent(rollouts::add);
		try
		{
			threadRollout(codexHome, session, threadId).ifPresent(rollouts::add);
		}
		catch (IOException e)
		{
			problems.add("CAT could not find the rollout of the asking thread: " + e.getMessage());
		}
		for (Path rollout : rollouts)
		{
			try
			{
				Optional<CodexRollout.TurnSandbox> turn = CodexRollout.latestTurn(rollout, session.environment(),
					systemFiles.slashTmp(), differences);
				if (turn.isPresent())
				{
					ParentPolicy policy = turn.get().sandbox().toParentPolicy(differences.selection());
					recorded.add(new CodexWriteGrants.Recorded(policy.sandboxed(), policy.writeRoots()));
					if (policy.writeUncertainties().contains(WriteUncertainty.MAY_WRITE_MORE))
					{
						problems.add("CAT could not read all of the policy that " + rollout + " records, so its commands " +
							"may write folders that this list leaves out");
					}
				}
			}
			catch (IOException e)
			{
				problems.add("CAT could not read the policy that " + rollout + " records: " + e.getMessage());
			}
			catch (PolicyRefusal e)
			{
				problems.add("CAT could not read the policy that " + rollout + " records: " + e.reason());
			}
		}
		Optional<Path> slashTmp = Optional.ofNullable(systemFiles.slashTmp());
		List<Path> preferences = CodexWriteGrants.managedPreferences(System.getProperty("user.name", ""),
			session.accountHome());
		SandboxWrites writes = CodexWriteGrants.read(new CodexWriteGrants.Session(systemFiles.system(), preferences,
			codexHome, session.accountHome(), session.cwd(), session.environment(), slashTmp, launch, recorded,
			differences.selection()));
		problems.addAll(writes.problems());
		return new SandboxWrites(writes.grants(), writes.denials(), problems);
	}

	/**
	 * Selects the facts of the release of the Codex that runs a session: the one that the program of the nearest Codex
	 * process reports with {@code --version}. The first call for a process decides.
	 *
	 * @param session  the session
	 * @param threadId the thread that asks, or empty for the session's main thread
	 * @return the facts; those of an unknown release if no ancestor is a Codex process with a known program, CAT cannot
	 *         tell that the session's commands may not write the program, or the program does not report its release
	 */
	private FactSelection versionFacts(CodexSession session, Optional<String> threadId)
	{
		Optional<ProcessDescription> codex = CodexParentProcess.nearest(session.ancestors());
		if (codex.isEmpty() || codex.get().command().isEmpty())
			return CodexReleaseFacts.select(null);
		String program = codex.get().command().get();
		synchronized (factsByProcess)
		{
			FactSelection facts = factsByProcess.get(codex.get());
			if (facts != null)
				return facts;
			Optional<SessionReadings> readings = readEveryClaim(session, threadId);
			HarnessRelease release = null;
			if (readings.isPresent() && isUnwritable(session, readings.get(), Path.of(program)))
				release = CodexReleaseFacts.release(HarnessVersion.read(program, versionLauncher)).orElse(null);
			facts = CodexReleaseFacts.select(release);
			factsByProcess.put(codex.get(), facts);
			return facts;
		}
	}

	/**
	 * Reads every claim of what the session's commands may do, by the facts of the newest scanned release. A difference
	 * from those facts does not stop the reading.
	 *
	 * @param session  the session
	 * @param threadId the thread that asks, or empty for the session's main thread
	 * @return the readings, or empty if CAT cannot read the session's policy safely
	 */
	private Optional<SessionReadings> readEveryClaim(CodexSession session, Optional<String> threadId)
	{
		VersionDifferences differences = VersionDifferences.noting(CodexReleaseFacts.select(null));
		try
		{
			PolicyReading reading = readSession(session, threadId, differences);
			// A reading of the policy takes what it cannot tell as writing nothing; this one takes it as writing
			SandboxWrites writes = writeGrants(session, threadId, differences);
			return Optional.of(new SessionReadings(reading, new ParentPolicy(true,
				writes.grants().stream().map(WriteGrant::path).toList(), writes.denials(), List.of(), List.of(),
				HostAccess.NONE, false, List.of())));
		}
		catch (IOException | PolicyRefusal _)
		{
			return Optional.empty();
		}
	}

	/**
	 * Indicates whether CAT can tell that the session's commands may not write a program: no claim says that they may
	 * write more than CAT read, and neither a claim nor the widest reading of where the sandbox may let commands write
	 * holds the program or a file that it runs from.
	 *
	 * @param session  the session
	 * @param readings the readings of the session
	 * @param program  the program
	 * @return {@code false} if the commands may write the program, or CAT cannot tell that they may not
	 */
	private static boolean isUnwritable(CodexSession session, SessionReadings readings, Path program)
	{
		if (!program.isAbsolute())
			return false;
		try
		{
			HarnessExecutable executable = HarnessExecutable.resolve(program, Platform.current(), session.environment());
			for (ParentPolicy claim : readings.reading().claims())
				claim.requireTrustedProgramDespiteUnreadWrites(executable);
			readings.widestWrites().requireTrustedProgram(executable);
			return true;
		}
		catch (IOException | PolicyRefusal _)
		{
			return false;
		}
	}

	/**
	 * Reads the policy of a session, which comes from its rollouts alone if Codex's shared background server runs it.
	 *
	 * @param session     the session
	 * @param threadId    the thread that asks, or empty for the session's main thread
	 * @param differences the facts to read the session by, which collects the differences from them
	 * @return the policy
	 * @throws IOException   if a file cannot be read
	 * @throws PolicyRefusal if the policy cannot be read safely
	 */
	private PolicyReading readSession(CodexSession session, Optional<String> threadId, VersionDifferences differences)
		throws IOException, PolicyRefusal
	{
		if (CodexCommandLine.runsSharedServer(codexArguments(session), differences.selection()))
			return readSharedServer(session, threadId, differences);
		return readPolicy(session, threadId, differences);
	}

	/**
	 * Reads the policy.
	 *
	 * @param session     the session
	 * @param threadId    the thread that asks
	 * @param differences the facts to read the session by, which collects the differences from them
	 * @return the policy
	 * @throws IOException   if a file cannot be read
	 * @throws PolicyRefusal if the policy cannot be read safely
	 */
	private PolicyReading readPolicy(CodexSession session, Optional<String> threadId, VersionDifferences differences)
		throws IOException, PolicyRefusal
	{
		CodexLaunch launch = CodexCommandLine.parse(codexArguments(session), differences);
		for (Path preferences : systemFiles.managedPreferences())
		{
			if (Files.exists(preferences))
			{
				throw new PolicyRefusal("Codex reads managed preferences from " + preferences + ", which CAT " +
					"cannot parse", "Ask the administrator who manages Codex on this machine to deliver its " +
					"configuration through " + systemFiles.system().folder() + " instead, then start a new Codex session");
			}
		}
		Path codexHome = CodexInstallation.resolveHome(session.environment(), session.accountHome(), session.cwd());
		CodexConfiguration configuration = CodexConfiguration.load(systemFiles, codexHome, session.cwd(), launch,
			differences);
		CodexPermissions.Resolved resolved = CodexPermissions.resolve(configuration, launch, session.cwd(),
			session.environment(), systemFiles.slashTmp(), differences);
		ParentPolicy rebuilt = resolved.sandbox().toParentPolicy(differences.selection());
		if (rebuilt.sandboxed() && launch.unreadSandboxOption())
			rebuilt = rebuilt.withWriteUncertainties(Set.of(WriteUncertainty.MAY_WRITE_MORE));

		List<ParentPolicy> claims = new ArrayList<>();
		claims.add(rebuilt);
		List<Path> sources = new ArrayList<>(configuration.sources());
		ParentPolicy policy = rebuilt;
		Optional<Path> transcript = session.transcript().filter(Files::isRegularFile);
		if (transcript.isPresent())
		{
			sources.add(transcript.get());
			Optional<CodexRollout.TurnSandbox> turn = CodexRollout.latestTurn(transcript.get(), session.environment(),
				systemFiles.slashTmp(), differences);
			if (turn.isPresent())
			{
				ParentPolicy recorded = turn.get().sandbox().toParentPolicy(differences.selection());
				claims.add(recorded);
				policy = policy.intersect(recorded);
			}
		}
		Optional<Path> threadRollout = threadRollout(codexHome, session, threadId);
		if (threadRollout.isPresent())
		{
			sources.add(threadRollout.get());
			Optional<CodexRollout.TurnSandbox> turn = CodexRollout.latestTurn(threadRollout.get(), session.environment(),
				systemFiles.slashTmp(), differences);
			if (turn.isPresent())
			{
				ParentPolicy recorded = turn.get().sandbox().toParentPolicy(differences.selection());
				claims.add(recorded);
				policy = policy.intersect(recorded);
			}
		}
		requireTrustedSources(sources, claims);
		return new PolicyReading(policy, claims, resolved.profile());
	}

	/**
	 * Checks that the session's commands cannot have changed the files that CAT read the policy from. Each claim
	 * describes what the commands may write, so a file that any of them may write is suspect, and so is every file
	 * where a claim says that the commands may write more than CAT read.
	 *
	 * @param sources the files
	 * @param claims  the claims of the session's policy
	 * @throws IOException   if a symbolic link in a path cannot be read
	 * @throws PolicyRefusal if the commands may write one of the files
	 */
	private static void requireTrustedSources(List<Path> sources, List<ParentPolicy> claims)
		throws IOException, PolicyRefusal
	{
		for (ParentPolicy claim : claims)
		{
			for (Path source : sources)
				claim.requireTrustedDespiteUnreadWrites(source);
		}
	}

	/**
	 * Requires that the commands of none of the given policies can change or create a file that a configuration is or
	 * could be read from, or put another file in its place by moving a folder above it.
	 *
	 * @param files  the files, which need not exist
	 * @param claims the policies that bound the commands
	 * @throws IOException   if a symbolic link in a path cannot be read
	 * @throws PolicyRefusal if the commands of a policy may change, create or replace one of the files
	 */
	private static void requireImmovableSources(List<Path> files, List<ParentPolicy> claims)
		throws IOException, PolicyRefusal
	{
		for (ParentPolicy claim : claims)
		{
			for (Path file : files)
			{
				claim.requireTrustedWithParents(file, "Remove " + file + " and every folder above it from the paths " +
					"that the session's sandbox lets its commands write, then start a new session");
			}
		}
	}

	/**
	 * Reads the policy of a session that Codex's shared background server runs. The server's command line and
	 * configuration describe none of the sessions that it serves, so the policy is the latest turn policy that the
	 * asking thread's rollout records, narrowed by the latest one that the session's rollout records.
	 *
	 * @param session     the session
	 * @param threadId    the thread that asks, or empty for the session's main thread
	 * @param differences the facts to read the session by, which collects the differences from them
	 * @return the policy
	 * @throws IOException   if a rollout cannot be read
	 * @throws PolicyRefusal if the asking thread's rollout records no turn policy that CAT can read, the policy cannot
	 *                       be parsed, or a rollout is one that the policy lets the session's commands write
	 */
	private PolicyReading readSharedServer(CodexSession session, Optional<String> threadId,
		VersionDifferences differences) throws IOException, PolicyRefusal
	{
		Path codexHome = CodexInstallation.resolveHome(session.environment(), session.accountHome(), session.cwd());
		List<Path> sources = new ArrayList<>();
		session.transcript().filter(Files::isRegularFile).ifPresent(sources::add);
		Optional<Path> threadRollout = threadRollout(codexHome, session, threadId);
		threadRollout.ifPresent(sources::add);
		Optional<Path> asking = threadRollout.or(() -> session.transcript().filter(Files::isRegularFile));
		if (asking.isEmpty())
		{
			throw new PolicyRefusal("the session runs in Codex's shared background server, whose command line does " +
				"not give its sandbox, and CAT cannot find its rollout", "Start a new Codex session");
		}
		List<ParentPolicy> claims = new ArrayList<>();
		ParentPolicy policy = null;
		for (Path source : sources)
		{
			Optional<CodexRollout.TurnSandbox> turn = CodexRollout.latestTurn(source, session.environment(),
				systemFiles.slashTmp(), differences);
			// No configuration stands behind a shared server's session, so the asking thread's turn must be read whole
			if (source.equals(asking.get()) && !turn.map(CodexRollout.TurnSandbox::networkKnown).orElse(false))
			{
				throw new PolicyRefusal("the session runs in Codex's shared background server, whose command " +
					"line does not give its sandbox, and its rollout " + source + " records no turn policy that CAT " +
					"can read", "Start a new Codex session");
			}
			if (turn.isEmpty())
				continue;
			ParentPolicy recorded = turn.get().sandbox().toParentPolicy(differences.selection());
			claims.add(recorded);
			if (policy == null)
				policy = recorded;
			else
				policy = policy.intersect(recorded);
		}
		assert policy != null;
		requireTrustedSources(sources, claims);
		return new PolicyReading(policy, claims, Optional.empty());
	}

	/**
	 * Returns the arguments of the nearest Codex process that started the hook, skipping a Codex sandbox helper whose
	 * argv[0] basename is {@code codex-linux-sandbox}.
	 *
	 * @param session the session
	 * @return the arguments after the executable
	 * @throws PolicyRefusal if no ancestor is a Codex process, or its command line cannot be read
	 */
	private static List<String> codexArguments(CodexSession session) throws PolicyRefusal
	{
		Optional<ProcessDescription> codex = CodexParentProcess.nearest(session.ancestors());
		if (codex.isEmpty())
		{
			throw new PolicyRefusal("CAT cannot find the Codex process that runs this session among the hook's " +
				"parent processes", "Start the session with the codex command, then start a new Codex session");
		}
		ProcessDescription process = codex.get();
		if (process.arguments().isEmpty())
		{
			String executable = process.command().orElse("");
			throw new PolicyRefusal("CAT cannot read the command line of the Codex process " + executable,
				"Run Codex as the same user as CAT, then start a new Codex session");
		}
		return process.arguments().get();
	}

	/**
	 * Finds the rollout of the thread that asks, if it belongs to the session.
	 *
	 * @param codexHome Codex's home
	 * @param session   the session
	 * @param threadId  the thread, or empty for the main thread
	 * @return the rollout, or empty if the identifier is malformed, names the main thread, or names no thread of the
	 *         session
	 * @throws IOException if a folder or file cannot be read
	 */
	private static Optional<Path> threadRollout(Path codexHome, CodexSession session, Optional<String> threadId)
		throws IOException
	{
		if (threadId.isEmpty() || !THREAD_ID.matcher(threadId.get()).matches() ||
			threadId.get().equalsIgnoreCase(session.sessionId()))
		{
			return Optional.empty();
		}
		Optional<Path> rollout = RolloutInterruptSignal.locate(codexHome, threadId.get());
		if (rollout.isEmpty())
			return Optional.empty();
		Optional<String> owner = CodexRollout.sessionId(rollout.get());
		if (owner.filter(session.sessionId()::equals).isEmpty())
			return Optional.empty();
		return rollout;
	}

	/**
	 * Indicates whether an access reaches no host.
	 *
	 * @param hosts the access
	 * @return {@code true} if it reaches none
	 */
	private static boolean reachesNoHost(HostAccess hosts)
	{
		return hosts.equals(HostAccess.NONE) ||
			(hosts instanceof HostAccess.ListedHosts listed && listed.patterns().isEmpty());
	}

	/**
	 * Returns the refusal of a session whose network is off.
	 *
	 * @param profile the user permissions profile that the session uses, or empty if none
	 * @return the refusal
	 */
	private static PolicyRefusal networkOff(Optional<String> profile)
	{
		String name = profile.orElse("<profile>");
		return new PolicyRefusal("the Codex sandbox that runs it has network access off, so the session could " +
			"not reach its model", "Set sandbox_workspace_write.network_access = true in Codex's config.toml, or " +
			"[permissions." + name + ".network] enabled = true if the session uses the permissions profile " + name +
			", and start a new Codex session");
	}

	/**
	 * A policy that the reader established, before it requires that the session can reach its model.
	 *
	 * @param policy  the policy
	 * @param claims  the reading of each source that says what the session's commands may do, whose intersection is
	 *                the policy
	 * @param profile the user permissions profile that the session uses, or empty if none
	 */
	private record PolicyReading(ParentPolicy policy, List<ParentPolicy> claims, Optional<String> profile)
	{
		/**
		 * Creates a reading.
		 *
		 * @param policy  the policy
		 * @param claims  the reading of each source
		 * @param profile the user permissions profile that the session uses, or empty
		 * @throws NullPointerException if any argument is null
		 */
		private PolicyReading
		{
			requireThat(policy, "policy").isNotNull();
			claims = List.copyOf(claims);
			requireThat(profile, "profile").isNotNull();
		}

		/**
		 * Returns the policy of a session that can reach its model.
		 *
		 * @return the policy
		 * @throws PolicyRefusal if the session's network is off
		 */
		ParentPolicy requireNetwork() throws PolicyRefusal
		{
			if (policy.sandboxed() && reachesNoHost(policy.hosts()))
				throw networkOff(profile);
			return policy;
		}
	}

	/**
	 * What CAT reads of a session before it knows the release of the session's Codex.
	 *
	 * @param reading      the policy and its claims
	 * @param widestWrites the widest reading of where the sandbox may let commands write
	 */
	private record SessionReadings(PolicyReading reading, ParentPolicy widestWrites)
	{
		/**
		 * Creates the readings.
		 *
		 * @param reading      the policy and its claims
		 * @param widestWrites the widest reading of where the sandbox may let commands write
		 * @throws NullPointerException if any argument is null
		 */
		private SessionReadings
		{
			requireThat(reading, "reading").isNotNull();
			requireThat(widestWrites, "widestWrites").isNotNull();
		}
	}
}
