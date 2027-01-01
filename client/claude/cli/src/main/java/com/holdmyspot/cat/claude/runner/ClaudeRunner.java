package com.holdmyspot.cat.claude.runner;

import static com.holdmyspot.cat.claude.ClaudePluginInfo.HARNESS_ID;

import com.holdmyspot.cat.claude.ClaudeConfiguration;
import com.holdmyspot.cat.claude.installer.Integration;
import com.holdmyspot.cat.claude.layout.ClaudeInstallation;
import com.holdmyspot.cat.claude.optimizer.InstalledPlugins;
import com.holdmyspot.cat.claude.runner.ClaudeSessionSandbox.ProbeResult;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.CommandLineArguments;
import com.holdmyspot.cat.common.ExecutableFiles;
import com.holdmyspot.cat.common.FileReplacer;
import com.holdmyspot.cat.common.Platform;
import com.holdmyspot.cat.common.ProjectRuleLoader;
import com.holdmyspot.cat.common.StubDirectory;
import com.holdmyspot.cat.common.StubbedPrograms;
import com.holdmyspot.cat.common.Waiting;
import com.holdmyspot.cat.common.installation.NestedSessionFolders;
import com.holdmyspot.cat.common.runner.AbstractHarnessRunnerScope;
import com.holdmyspot.cat.common.runner.CatDenials;
import com.holdmyspot.cat.common.runner.CopyDenials;
import com.holdmyspot.cat.common.runner.HarnessArtifact;
import com.holdmyspot.cat.common.runner.HarnessCommand;
import com.holdmyspot.cat.common.runner.HarnessDependencyCache;
import com.holdmyspot.cat.common.runner.HarnessDependencyCaches;
import com.holdmyspot.cat.common.runner.HarnessEnvironment;
import com.holdmyspot.cat.common.runner.HarnessEventListener;
import com.holdmyspot.cat.common.runner.HarnessProcess;
import com.holdmyspot.cat.common.runner.HarnessProcessResult;
import com.holdmyspot.cat.common.runner.HarnessProcessStarter;
import com.holdmyspot.cat.common.runner.HarnessProcessTermination;
import com.holdmyspot.cat.common.runner.HarnessProjectRepository;
import com.holdmyspot.cat.common.runner.HarnessRunnerOptions;
import com.holdmyspot.cat.common.runner.HarnessRunnerScope;
import com.holdmyspot.cat.common.runner.HarnessSessionTranscripts;
import com.holdmyspot.cat.common.runner.LaunchDenials;
import com.holdmyspot.cat.common.runner.LauncherArgumentFile;
import com.holdmyspot.cat.common.runner.LinkGrantRecord;
import com.holdmyspot.cat.common.runner.LiveNestedSession;
import com.holdmyspot.cat.common.runner.MainHarnessRunnerScope;
import com.holdmyspot.cat.common.runner.NestedSession;
import com.holdmyspot.cat.common.runner.NestedSessionLock;
import com.holdmyspot.cat.common.runner.NestedSessionManager;
import com.holdmyspot.cat.common.runner.PluginDirectory;
import com.holdmyspot.cat.common.runner.PluginManifest;
import com.holdmyspot.cat.common.runner.SessionCommandLimits;
import com.holdmyspot.cat.common.runner.SessionRequestAccess;
import com.holdmyspot.cat.common.runner.SetupCommands;
import com.holdmyspot.cat.common.runner.TurnMode;
import com.holdmyspot.cat.common.runner.UserRuleTree;
import com.holdmyspot.cat.common.runner.login.CodexLoginService;
import com.holdmyspot.cat.common.runner.policy.ChildNeedsReport;
import com.holdmyspot.cat.common.runner.policy.ChildPolicy;
import com.holdmyspot.cat.common.runner.policy.HostAccess;
import com.holdmyspot.cat.common.runner.policy.ParentPolicy;
import com.holdmyspot.cat.common.runner.policy.ParentWrites;
import com.holdmyspot.cat.common.runner.policy.PolicyRefusal;
import com.holdmyspot.cat.common.runner.policy.ExtraPermissions;
import com.holdmyspot.cat.common.runner.policy.SessionRefusedException;
import com.holdmyspot.cat.common.runner.policy.WriteUncertainty;

import java.io.ByteArrayOutputStream;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.PrintWriter;

import static java.nio.charset.StandardCharsets.UTF_8;
import static java.nio.file.LinkOption.NOFOLLOW_LINKS;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.UserPrincipal;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import java.util.stream.Stream;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * Creates an isolated Claude configuration and starts one persistent Claude CLI process, optionally with CAT.
 */
public final class ClaudeRunner
{
	/**
	 * The name of the file that holds the settings which the runner adds, in the isolated home of a session whose Claude
	 * Code runs in a harness home of the caller's choice.
	 */
	private static final String SESSION_SETTINGS = "cat-session-settings.json";
	/**
	 * The variable with which a caller asks Claude Code to remove credentials and other settings from its commands'
	 * environment. No session sets it: it would also take Git, SSH, cloud and tool settings from every command, and the
	 * session's Claude process holds no token for it to remove.
	 */
	private static final String SCRUB_VARIABLE = "CLAUDE_CODE_SUBPROCESS_ENV_SCRUB";
	/**
	 * CAT in Claude Code's install records and {@code enabledPlugins} setting, as {@code name@marketplace}.
	 */
	private static final String CAT_PLUGIN_ID = "cat@cat";
	/**
	 * The path of a Claude plugin's manifest, relative to the plugin directory.
	 */
	static final Path MANIFEST = Path.of(".claude-plugin/plugin.json");
	/**
	 * What a session's commands may write when CAT knows none of it. It counts every path that no harness protects as
	 * one that the commands may change.
	 */
	private static final ParentPolicy UNKNOWN_WRITES = new ParentPolicy(true, List.of(), List.of(), List.of(),
		List.of(), HostAccess.NONE, false, false, List.of(), Set.of(WriteUncertainty.MAY_WRITE_MORE));
	private final Waiting waiting;
	private final ArtifactCheck artifactCheck;
	private final PrintWriter notices;
	/**
	 * The check of a session's project files against those of the session that requested it, or {@code null} when no
	 * session with a sandbox requested it, so that its project files are not restricted.
	 */
	private final RequesterProjectFiles requesterFiles;

	/**
	 * Resolves the launch configuration Bubblewrap inspects beside one nested session's Claude temporary directory.
	 *
	 * @param claudeTemporaryDirectory the session-owned Claude temporary directory
	 * @return the required launch configuration path
	 */
	public static Path launchConfigurationPath(Path claudeTemporaryDirectory)
	{
		requireThat(claudeTemporaryDirectory, "claudeTemporaryDirectory").isNotNull();
		Path parent = claudeTemporaryDirectory.toAbsolutePath().normalize().getParent();
		if (parent == null)
			throw new IllegalArgumentException("Claude temporary directory has no parent: " + claudeTemporaryDirectory);
		return parent.resolve(".claude/launch.json");
	}

	/**
	 * Creates a Claude artifact runner. Each nested session obtains executable-file services from its owned scope.
	 *
	 * @param waiting how each nested session waits between the attempts of a retried operation
	 * @param notices receives what a launch tells the person who started it about a session that starts
	 * @throws NullPointerException if any of the arguments are null
	 */
	public ClaudeRunner(Waiting waiting, PrintWriter notices)
	{
		this(waiting, artifact -> HarnessArtifact.validate(artifact, MANIFEST), notices);
	}

	/**
	 * Creates a Claude artifact runner that checks the artifact of each launch with a check of its own, for a caller
	 * that has no installed CAT plugin to check, such as a test of the runner's effect on the folders that a launch
	 * names.
	 *
	 * @param waiting       how each nested session waits between the attempts of a retried operation
	 * @param artifactCheck checks the artifact that a launch names
	 * @param notices       receives what a launch tells the person who started it about a session that starts
	 * @throws NullPointerException if any of the arguments are null
	 */
	public ClaudeRunner(Waiting waiting, ArtifactCheck artifactCheck, PrintWriter notices)
	{
		requireThat(waiting, "waiting").isNotNull();
		requireThat(artifactCheck, "artifactCheck").isNotNull();
		requireThat(notices, "notices").isNotNull();
		this.waiting = waiting;
		this.artifactCheck = artifactCheck;
		this.notices = notices;
		this.requesterFiles = null;
	}

	/**
	 * Creates a runner that restricts the project files of the sessions that it starts.
	 *
	 * @param waiting        how each nested session waits between the attempts of a retried operation
	 * @param artifactCheck  checks the artifact that a launch names
	 * @param notices        receives what a launch tells the person who started it about a session that starts
	 * @param requesterFiles the check of each session's project files
	 * @throws NullPointerException if any of the arguments are null
	 */
	private ClaudeRunner(Waiting waiting, ArtifactCheck artifactCheck, PrintWriter notices,
		RequesterProjectFiles requesterFiles)
	{
		requireThat(waiting, "waiting").isNotNull();
		requireThat(artifactCheck, "artifactCheck").isNotNull();
		requireThat(notices, "notices").isNotNull();
		requireThat(requesterFiles, "requesterFiles").isNotNull();
		this.waiting = waiting;
		this.artifactCheck = artifactCheck;
		this.notices = notices;
		this.requesterFiles = requesterFiles;
	}

	/**
	 * Returns a runner for the sessions that a session with a sandbox requests. It starts or resumes a session only when
	 * the Claude Code configuration files that the session reads for its project are those of the requesting session's
	 * project, as {@link RequesterProjectFiles} describes; otherwise {@code start} fails with a
	 * {@link SessionRefusedException} before Claude Code runs.
	 *
	 * @param requesterProject the requesting session's project folder
	 * @param user             the user that the sessions run as
	 * @param userHome         the home folder of {@code user}
	 * @param platform         the platform that the sessions run on
	 * @return the runner, which otherwise behaves as this one does
	 * @throws NullPointerException     if any of the arguments are null
	 * @throws IllegalArgumentException if {@code requesterProject} or {@code userHome} are not absolute
	 */
	public ClaudeRunner withRequesterProject(Path requesterProject, UserPrincipal user, Path userHome,
		Platform platform)
	{
		return new ClaudeRunner(waiting, artifactCheck, notices,
			new RequesterProjectFiles(requesterProject, user, userHome, platform));
	}

	/**
	 * Checks the artifact of a launch.
	 */
	@FunctionalInterface
	public interface ArtifactCheck
	{
		/**
		 * Returns the artifact's folder.
		 *
		 * @param artifact the artifact that the launch names
		 * @return the artifact's normalized folder
		 * @throws IOException if the artifact cannot be used
		 */
		Path check(Path artifact) throws IOException;
	}

	/**
	 * Starts a validator with the completed evidence of the run that it validates mounted outside its writable workspace.
	 *
	 * @param artifact the complete Claude artifact that the session installs as CAT and whose launcher the session
	 *   requests sessions through
	 * @param project the validator project
	 * @param workspace the optional directory whose files are copied into the project on top of {@code project}
	 * @param trialPlugins the trial plugins, each installed into the isolated home from the marketplace that bears its
	 *   manifest's name, beside CAT when {@code installCat} is set
	 * @param manager the nested-session manager
	 * @param executable the Claude executable
	 * @param environment the isolated environment
	 * @param model the requested model
	 * @param effort the requested reasoning effort
	 * @param agent the optional CAT agent selected for the session
	 * @param installCat whether CAT is installed, along with a copy of the parent user's rules in the isolated home
	 * @param readOnlyEvidence the validated run's evidence, exposed through added directories
	 * @param deniedReads the files and directories that the session must not read
	 * @param instructionFilesMode the choice of which instruction files load, such as {@code claude-md}, or an empty
	 *   string to keep the parent's choice
	 * @param sessionTranscripts whether the nested session copies the session's transcripts, its subagents' included,
	 *   into the nested session's harness session transcripts directory when the session closes
	 * @param sessionRequests how many sessions the session may request; with any, the nested session gets its requests
	 *   and responses directories
	 * @param bound the policy that bounds the session's sandbox policy, or {@code null} if nothing bounds it
	 * @param policyListener receives the session's sandbox policy before its Claude Code process starts
	 * @param extraPermissions the writes and hosts that the session's commands need beyond what Claude Code needs
	 * @param role the session's role, which decides its tools, its prompt cache's lifetime and whether it runs inside a
	 *   sandbox, or {@code null} to keep Claude Code's defaults
	 * @param resumedSession the session that the nested session of {@code manager}'s slot records and that the runner
	 *   continues, or {@code null} to start a session in a new nested session. A resumed nested session keeps its
	 *   project, its installed plugins and its session store; the runner writes its settings again under the current
	 *   bound, runs the session under {@code model} and {@code effort} whatever {@code agent} names, and records no end
	 *   if the session cannot start.
	 * @param authentication the credential that the session takes from the launch's source home, which a resumed
	 *   session takes from the resuming launch's source home
	 * @return the live nested session
	 * @throws SessionRefusedException if the session's sandbox would not confine it as its policy requires: its
	 *   bound does not let it write what Claude Code writes outside the session's session folder, which the bound always
	 *   lets it write, or a settings file that Claude Code also loads would widen it; or if the session runs without a
	 *   sandbox and its tools include one beyond {@link ClaudeSessionSandbox#READ_ONLY_TOOLS}; or if the session runs
	 *   inside a sandbox that Claude Code could not start, before the nested session is created or resumed, as
	 *   {@link ClaudeSessionSandbox#startRefusal} decides
	 * @throws IOException if startup fails
	 */
	public LiveNestedSession start(Path artifact, Path project, Path workspace, List<Path> trialPlugins,
		NestedSessionManager manager, String executable, Map<String, String> environment, String model, String effort,
		ClaudeAgentDefinition agent, boolean installCat, List<Path> readOnlyEvidence,
		List<Path> deniedReads, String instructionFilesMode, boolean sessionTranscripts, int sessionRequests,
		ChildPolicy bound, Consumer<ChildPolicy> policyListener,
		ExtraPermissions extraPermissions, ClaudeSessionRole role, String resumedSession,
		ClaudeAuthentication authentication) throws IOException
	{
		return start(artifact, project, workspace, trialPlugins, manager, executable, environment, model, effort, agent,
			installCat, readOnlyEvidence, deniedReads, instructionFilesMode, sessionTranscripts, sessionRequests, bound,
			policyListener, extraPermissions, role, resumedSession, authentication, false);
	}

	/**
	 * Starts a session as the overload without {@code readOnlyLinks} does, and holds every file or directory that the
	 * project's links lead to outside it read-only when {@code readOnlyLinks} is {@code true}. Without it, the session
	 * reaches each such target as the caller does, writing it where {@code bound} lets its commands write it.
	 *
	 * @param artifact the complete Claude artifact that the session installs as CAT
	 * @param project the project
	 * @param workspace the optional directory whose files are copied into the project on top of {@code project}
	 * @param trialPlugins the trial plugins
	 * @param manager the nested-session manager
	 * @param executable the Claude executable
	 * @param environment the isolated environment
	 * @param model the requested model
	 * @param effort the requested reasoning effort
	 * @param agent the optional CAT agent selected for the session
	 * @param installCat whether CAT is installed
	 * @param readOnlyEvidence the validated run's evidence, exposed through added directories
	 * @param deniedReads the files and directories that the session must not read
	 * @param instructionFilesMode the choice of which instruction files load
	 * @param sessionTranscripts whether the nested session copies the session's transcripts
	 * @param sessionRequests how many sessions the session may request
	 * @param bound the policy that bounds the session's sandbox policy, or {@code null} if nothing bounds it
	 * @param policyListener receives the session's sandbox policy before its Claude Code process starts
	 * @param extraPermissions the writes and hosts that the session's commands need beyond what Claude Code needs
	 * @param role the session's role, or {@code null} to keep Claude Code's defaults
	 * @param resumedSession the session that the runner continues, or {@code null} to start a new one
	 * @param authentication the credential that the session takes from the launch's source home
	 * @param readOnlyLinks whether every target of the project's links outside it is read-only for the session
	 * @return the live nested session
	 * @throws SessionRefusedException as the overload without {@code readOnlyLinks} does
	 * @throws IOException if startup fails
	 */
	public LiveNestedSession start(Path artifact, Path project, Path workspace, List<Path> trialPlugins,
		NestedSessionManager manager, String executable, Map<String, String> environment, String model, String effort,
		ClaudeAgentDefinition agent, boolean installCat, List<Path> readOnlyEvidence,
		List<Path> deniedReads, String instructionFilesMode, boolean sessionTranscripts, int sessionRequests,
		ChildPolicy bound, Consumer<ChildPolicy> policyListener,
		ExtraPermissions extraPermissions, ClaudeSessionRole role, String resumedSession,
		ClaudeAuthentication authentication, boolean readOnlyLinks) throws IOException
	{
		return start(artifact, project, workspace, trialPlugins, manager, executable, environment, model, effort, agent,
			installCat, readOnlyEvidence, deniedReads, instructionFilesMode, sessionTranscripts, sessionRequests, bound,
			policyListener, extraPermissions, role, resumedSession, authentication, readOnlyLinks, null);
	}

	/**
	 * Starts a session without a stub directory, as the overload with {@code stubDirectory} does when it is
	 * {@code null}.
	 *
	 * @param artifact the complete Claude artifact
	 * @param project the project
	 * @param workspace the optional directory whose files are copied into the project on top of {@code project}
	 * @param trialPlugins the trial plugins, which must be empty with a harness home
	 * @param manager the nested-session manager
	 * @param executable the Claude executable
	 * @param environment the isolated environment
	 * @param model the requested model
	 * @param effort the requested reasoning effort
	 * @param agent the optional CAT agent selected for the session, which must be {@code null} with a harness home
	 * @param installCat whether CAT is installed, which must be {@code false} with a harness home
	 * @param readOnlyEvidence the validated run's evidence, exposed through added directories
	 * @param deniedReads the files and directories that the session must not read
	 * @param instructionFilesMode the choice of which instruction files load
	 * @param sessionTranscripts whether the nested session copies the session's transcripts
	 * @param sessionRequests how many sessions the session may request
	 * @param bound the policy that bounds the session's sandbox policy, or {@code null} if nothing bounds it
	 * @param policyListener receives the session's sandbox policy before its Claude Code process starts
	 * @param extraPermissions the writes and hosts that the session's commands need beyond what Claude Code needs
	 * @param role the session's role, or {@code null} to keep Claude Code's defaults
	 * @param resumedSession the session that the runner continues, or {@code null} to start a new one
	 * @param authentication the session's authentication
	 * @param readOnlyLinks whether every target of the project's links outside it is read-only for the session
	 * @param harnessHome the absolute folder that is Claude Code's configuration directory, or {@code null} for an
	 *   isolated one
	 * @return the live nested session
	 * @throws SessionRefusedException as the overload without {@code readOnlyLinks} does, and if {@code harnessHome} has
	 *   CAT installed
	 * @throws IOException if startup fails
	 */
	public LiveNestedSession start(Path artifact, Path project, Path workspace, List<Path> trialPlugins,
		NestedSessionManager manager, String executable, Map<String, String> environment, String model, String effort,
		ClaudeAgentDefinition agent, boolean installCat, List<Path> readOnlyEvidence,
		List<Path> deniedReads, String instructionFilesMode, boolean sessionTranscripts, int sessionRequests,
		ChildPolicy bound, Consumer<ChildPolicy> policyListener,
		ExtraPermissions extraPermissions, ClaudeSessionRole role, String resumedSession,
		ClaudeAuthentication authentication, boolean readOnlyLinks, Path harnessHome) throws IOException
	{
		return start(artifact, project, workspace, trialPlugins, manager, executable, environment, model, effort, agent,
			installCat, readOnlyEvidence, deniedReads, instructionFilesMode, sessionTranscripts, sessionRequests, bound,
			policyListener, extraPermissions, role, resumedSession, authentication, readOnlyLinks, harnessHome, null);
	}

	/**
	 * Starts a session as the overload without {@code stubDirectory} does, with the programs of a directory of the
	 * workspace copy first on the command search path of the session's Claude Code process, whose commands inherit it.
	 * <p>
	 * Without {@code harnessHome}, the session runs in an isolated harness home. With {@code harnessHome}, which is not
	 * {@code null}: Claude Code's configuration directory is that folder, and the runner
	 * writes, moves and deletes nothing in it. The session's settings that the runner adds reach Claude Code through
	 * {@code --settings}, from a file in the nested session's isolated home, and the folder's own settings are the
	 * source of the permission restrictions that the session keeps. The runner installs no plugin, writes no key file and
	 * creates no hook-results folder or alias, so the session's authentication holds no credential that the runner
	 * copies. The isolated home stays the session's commands' home folder. A harness home that has CAT installed is
	 * refused, since CAT's settings there would keep the session from writing its own folder.
	 *
	 * @param artifact the complete Claude artifact
	 * @param project the project
	 * @param workspace the optional directory whose files are copied into the project on top of {@code project}
	 * @param trialPlugins the trial plugins, which must be empty with a harness home
	 * @param manager the nested-session manager
	 * @param executable the Claude executable
	 * @param environment the isolated environment
	 * @param model the requested model
	 * @param effort the requested reasoning effort
	 * @param agent the optional CAT agent selected for the session, which must be {@code null} with a harness home
	 * @param installCat whether CAT is installed, which must be {@code false} with a harness home
	 * @param readOnlyEvidence the validated run's evidence, exposed through added directories
	 * @param deniedReads the files and directories that the session must not read
	 * @param instructionFilesMode the choice of which instruction files load
	 * @param sessionTranscripts whether the nested session copies the session's transcripts
	 * @param sessionRequests how many sessions the session may request
	 * @param bound the policy that bounds the session's sandbox policy, or {@code null} if nothing bounds it
	 * @param policyListener receives the session's sandbox policy before its Claude Code process starts
	 * @param extraPermissions the writes and hosts that the session's commands need beyond what Claude Code needs
	 * @param role the session's role, or {@code null} to keep Claude Code's defaults
	 * @param resumedSession the session that the runner continues, or {@code null} to start a new one
	 * @param authentication the session's authentication
	 * @param readOnlyLinks whether every target of the project's links outside it is read-only for the session
	 * @param harnessHome the absolute folder that is Claude Code's configuration directory, or {@code null} for an
	 *   isolated one
	 * @param stubDirectory the directory of {@code workspace}, relative to its root and written with {@code /}, whose
	 *   programs the session's commands find before the same-named programs of the rest of the command search path, or
	 *   {@code null} to leave the command search path as it is. With a stub directory, the settings that the runner gives
	 *   Claude Code also hold the {@link StubFunctionRemovalHook} of its stubs
	 * @return the live nested session
	 * @throws SessionRefusedException as the overload without {@code readOnlyLinks} does, and if {@code harnessHome} has
	 *   CAT installed
	 * @throws IllegalArgumentException if {@code stubDirectory} is not a valid relative path
	 * @throws IOException if startup fails, if {@code harnessHome} is set with an agent, CAT or a trial plugin, or if
	 *   {@code stubDirectory} names no directory of the workspace copy that lies inside it
	 */
	public LiveNestedSession start(Path artifact, Path project, Path workspace, List<Path> trialPlugins,
		NestedSessionManager manager, String executable, Map<String, String> environment, String model, String effort,
		ClaudeAgentDefinition agent, boolean installCat, List<Path> readOnlyEvidence,
		List<Path> deniedReads, String instructionFilesMode, boolean sessionTranscripts, int sessionRequests,
		ChildPolicy bound, Consumer<ChildPolicy> policyListener,
		ExtraPermissions extraPermissions, ClaudeSessionRole role, String resumedSession,
		ClaudeAuthentication authentication, boolean readOnlyLinks, Path harnessHome, String stubDirectory)
		throws IOException
	{
		return start(artifact, project, workspace, trialPlugins, manager, executable, environment, model, effort, agent,
			installCat, readOnlyEvidence, deniedReads, instructionFilesMode, sessionTranscripts, sessionRequests, bound,
			policyListener, extraPermissions, role, resumedSession, authentication, readOnlyLinks, harnessHome,
			stubDirectory, null, CatDenials.NONE);
	}

	/**
	 * Starts a session as the overload without {@code answerSchema} does, whose final answers Claude Code holds to a
	 * JSON schema.
	 *
	 * @param artifact             the complete Claude artifact
	 * @param project              the project
	 * @param workspace            the optional directory whose files are copied into the project on top of
	 *   {@code project}
	 * @param trialPlugins         the trial plugins, which must be empty with a harness home
	 * @param manager              the nested-session manager
	 * @param executable           the Claude executable
	 * @param environment          the isolated environment
	 * @param model                the requested model
	 * @param effort               the requested reasoning effort
	 * @param agent                the optional CAT agent selected for the session, which must be {@code null} with a
	 *   harness home
	 * @param installCat           whether CAT is installed, which must be {@code false} with a harness home
	 * @param readOnlyEvidence     the validated run's evidence, exposed through added directories
	 * @param deniedReads          the files and directories that the session must not read
	 * @param instructionFilesMode the choice of which instruction files load
	 * @param sessionTranscripts   whether the nested session copies the session's transcripts
	 * @param sessionRequests      how many sessions the session may request
	 * @param bound                the policy that bounds the session's sandbox policy, or {@code null} if nothing bounds
	 *   it
	 * @param policyListener       receives the session's sandbox policy before its Claude Code process starts
	 * @param extraPermissions     the writes and hosts that the session's commands need beyond what Claude Code needs
	 * @param role                 the session's role, or {@code null} to keep Claude Code's defaults
	 * @param resumedSession       the session that the runner continues, or {@code null} to start a new one
	 * @param authentication       the session's authentication
	 * @param readOnlyLinks        whether every target of the project's links outside it is read-only for the session
	 * @param harnessHome          the absolute folder that is Claude Code's configuration directory, or {@code null} for
	 *   an isolated one
	 * @param stubDirectory        the directory of {@code workspace}, relative to its root and written with {@code /},
	 *   whose programs the session's commands find first, or {@code null} to leave the command search path as it is
	 * @param answerSchema         the JSON schema that Claude Code holds each final answer to, as JSON text, or
	 *   {@code null} if the answers follow no schema
	 * @param catDenials           the paths of {@code deniedReads} that only CAT's own options name; the session still
	 *   reads its evidence and what its links lead to below them, unless a launch denial covers these
	 * @return the live nested session
	 * @throws SessionRefusedException  as the overload without {@code readOnlyLinks} does, or if
	 *   {@code extraPermissions} lets the session write inside a path that its launch denies it reading
	 * @throws IllegalArgumentException if {@code stubDirectory} is not a valid relative path
	 * @throws IOException              as the overload without {@code answerSchema} does
	 */
	@SuppressWarnings("PMD.CloseResource")
	public LiveNestedSession start(Path artifact, Path project, Path workspace, List<Path> trialPlugins,
		NestedSessionManager manager, String executable, Map<String, String> environment, String model, String effort,
		ClaudeAgentDefinition agent, boolean installCat, List<Path> readOnlyEvidence,
		List<Path> deniedReads, String instructionFilesMode, boolean sessionTranscripts, int sessionRequests,
		ChildPolicy bound, Consumer<ChildPolicy> policyListener,
		ExtraPermissions extraPermissions, ClaudeSessionRole role, String resumedSession,
		ClaudeAuthentication authentication, boolean readOnlyLinks, Path harnessHome, String stubDirectory,
		String answerSchema, CatDenials catDenials) throws IOException
	{
		requireThat(catDenials, "catDenials").isNotNull();
		requireThat(policyListener, "policyListener").isNotNull();
		requireThat(authentication, "authentication").isNotNull();
		requireThat(extraPermissions, "extraPermissions").isNotNull();
		requireThat(artifact, "artifact").isNotNull();
		requireThat(project, "project").isNotNull();
		requireThat(trialPlugins, "trialPlugins").isNotNull();
		requireThat(manager, "manager").isNotNull();
		requireThat(executable, "executable").isNotBlank();
		requireThat(environment, "environment").isNotNull();
		requireThat(model, "model").isNotBlank();
		requireThat(effort, "effort").isNotBlank();
		requireThat(instructionFilesMode, "instructionFilesMode").isNotNull();
		if (agent != null && !installCat)
			throw new IOException("A direct CAT agent requires --install-cat");
		if (stubDirectory != null)
		{
			String problem = StubDirectory.problem(stubDirectory);
			if (problem != null)
				throw new IllegalArgumentException("The stub directory \"" + stubDirectory + "\" is invalid: " + problem);
			if (workspace == null)
				throw new IllegalArgumentException("The stub directory \"" + stubDirectory + "\" needs a workspace");
		}
		if (harnessHome != null && (installCat || !trialPlugins.isEmpty() || agent != null))
		{
			throw new IOException("A harness home takes no CAT, trial plugin or agent that the runner would install " +
				"into it");
		}
		// Before the nested session is created or resumed, so that a refused launch leaves nothing behind
		if (harnessHome != null)
			requireHomeWithoutCat(harnessHome, environment);
		// A session whose parent has no sandbox runs without one, whatever its role
		boolean confined = sandboxed(role) && (bound == null || bound.sandboxed());
		// Before the nested session is created or resumed, so that a refused launch leaves nothing behind
		if (confined)
		{
			requireSandboxStart(project, environment, bound);
			// A harness home's own helper runs outside this session's sandbox, so it is checked as a source's helper is
			authentication = authentication.withConfinedSessionHelper(Stream.of(project, workspace).
				filter(Objects::nonNull).
				map(Path::toAbsolutePath).
				toList());
		}
		Path artifactRoot = artifactCheck.check(artifact);
		// The session's copies leave out what the launch denies it reading. The login's own files that no --deny-read
		// names are left to removeProjectCopies, which keeps a key that the helper reads by a relative path. Git data can
		// still record such a file, so one inside a source folder makes the copies leave Git data out
		List<Path> sourceFolders = Stream.of(project, workspace).filter(Objects::nonNull).toList();
		List<Path> namedReads = catDenials.findNamed(deniedReads);
		manager.requireSourcesNotDenied(project, workspace, namedReads);
		// The copies never hold a login file that the requesting session's launch denies, as they hold no named path
		authentication.requireKeysCopied(sourceFolders, namedReads, catDenials.requesterLoginFiles());
		Set<Path> copiedLoginFiles = new HashSet<>(authentication.deniedFiles());
		namedReads.forEach(copiedLoginFiles::remove);
		catDenials.requesterLoginFiles().forEach(copiedLoginFiles::remove);
		List<Path> leftOut = new ArrayList<>(deniedReads);
		leftOut.removeAll(copiedLoginFiles);
		ParentPolicy denialBound;
		if (bound == null)
			denialBound = ParentPolicy.UNSANDBOXED;
		else
			denialBound = bound.asParentPolicy();
		boolean deniesReading = LaunchDenials.deniesReading(deniedReads, catDenials, denialBound);
		NestedSession nestedSession;
		boolean resumes = resumedSession != null;
		if (resumes)
		{
			ClaudeAuthentication login = authentication;
			nestedSession = manager.resume(HARNESS_ID, resumedSession, deniesReading, session ->
			{
				manager.requireDeniedNotCopied(session, project, workspace, leftOut, namedReads, copiedLoginFiles);
				List<Path> loginDenials = findLoginDenials(login, catDenials, session.directory().resolve("project"));
				LaunchDenials resumeDenials = LaunchDenials.of(deniedReads, catDenials, denialBound,
					session.directory().toAbsolutePath());
				List<Path> opened = resumeDenials.findOpened(session.directory(), readOnlyEvidence, List.of());
				manager.requireNewPolicyReadsNotCopied(session, project, workspace, resumeDenials, opened, confined);
				manager.requireDeniedNotInRepository(session, project, workspace, namedReads, loginDenials,
					catDenials.paths(), opened, resumeDenials, confined, environment, ExecutableFiles.retrying(waiting));
			});
		}
		else
			nestedSession = manager.create(HARNESS_ID);
		NestedSessionLock lock = null;
		AbstractHarnessRunnerScope scope = new MainHarnessRunnerScope(environment, waiting);
		ExecutableFiles executables = scope.executableFiles();
		try
		{
			Path worktree = nestedSession.directory().resolve("project");
			// The empty files keep Claude Code's sandbox from mounting a file that the session's tools could not find
			if (confined)
				ClaudeMarketplace.writeEmptyMcpConfiguration(manager.root());
			// A resumed nested session keeps the project that its start copied, as its session left it
			if (!resumes)
			{
				CopyDenials copyDenials = manager.findCopyDenials(project, workspace, leftOut, namedReads,
					copiedLoginFiles, deniesReading);
				manager.copyProject(project, nestedSession, copyDenials);
				if (workspace != null)
				{
					ParentPolicy caller = null;
					if (bound != null)
						caller = bound.asParentPolicy();
					manager.copyWorkspace(workspace, nestedSession, caller, readOnlyLinks, copyDenials);
				}
			}
			// The session takes its login from the source home or the harness home, so its project needs no copy of that
			// folder's login files, and a resume removes a copy that an earlier launch left. The helper reads a key that it
			// names by an absolute path where the path leads, so a new project needs no copy of it either, apart from a
			// key that a relative path names too
			List<Path> filesNeedingNoCopy = new ArrayList<>(authentication.folderLoginFiles());
			if (!resumes)
				filesNeedingNoCopy.addAll(authentication.findAbsoluteKeys());
			List<Path> removedCopies = manager.removeProjectCopies(nestedSession, sourceFolders, filesNeedingNoCopy,
				authentication.findRelativeSecrets(worktree));
			if (!resumes)
				manager.snapshotProject(nestedSession);
			// The project and the workspace can hold files with the session's secrets, and the session must read no copy of
			// one
			List<Path> secretCopies = new ArrayList<>(manager.findProjectCopies(nestedSession, sourceFolders,
				authentication.deniedFiles()));
			secretCopies.addAll(authentication.findRelativeSecrets(worktree));
			if (!resumes)
			{
				manager.recordRemovedAtStart(nestedSession, removedCopies);
				HarnessProjectRepository.initialize(project, worktree, nestedSession.directory(), environment, executables,
					stubDirectory, secretCopies);
			}
			// After everything that writes into the session's project folder, and before Claude Code reads it
			if (requesterFiles != null)
			{
				requesterFiles.requireIdentical(nestedSession.directory().resolve("project"),
					evidenceDirectories(readOnlyEvidence), requesterWrites(bound),
					childWrites(bound, nestedSession.directory()));
			}
			// The workspace copy holds the stub directory, in a resumed nested session as the session left it
			Path stubPath = null;
			String program = executable;
			// What the launch itself hides from the session, beside what its caller denies: also the copies that an earlier
			// launch of a resumed session found, such as one of a key that has since been removed
			List<Path> hiddenFiles = new ArrayList<>(manager.recordHiddenFiles(nestedSession, secretCopies));
			// A check of the helper can find key files that the launch's denied reads do not name yet
			hiddenFiles.addAll(authentication.deniedFiles());
			List<String> stubbedCommands = List.of();
			if (stubDirectory != null)
			{
				stubPath = stubDirectory(nestedSession.directory().resolve("project"), stubDirectory);
				// Found before the stubs come first on the search path, so that no stub of Claude Code runs the session
				program = Platform.current().findProgram(executable, environment);
				// The names come from the workspace, because a resumed session may have changed its copy
				Path workspaceStubs = stubDirectory(workspace, stubDirectory);
				hiddenFiles.addAll(StubbedPrograms.find(workspaceStubs, HARNESS_ID, program, false, Platform.current(),
					environment));
				stubbedCommands = StubbedPrograms.commandNames(workspaceStubs, Platform.current());
			}
			Path hostConfiguration;
			if (harnessHome != null)
				hostConfiguration = harnessHome;
			else
				hostConfiguration = claudeConfigDirectory(environment, Platform.current());
			Path claudeTemporaryDirectory = nestedSession.directory().resolve("claude");
			if (confined)
				ClaudeMarketplace.writeEmptyLaunchConfiguration(launchConfigurationPath(claudeTemporaryDirectory));
			// The nested-session manager places every project, home, and Claude temporary directory beneath CAT's isolated
			// work root. This keeps concurrent nested sessions separate without diverting CAT-owned state to the shared
			// system temporary directory.
			Path isolatedProcessHome = nestedSession.directory().resolve("home");
			Path isolatedConfiguration = isolatedProcessHome.resolve(".claude");
			// The settings that the runner adds reach a harness home's Claude Code through --settings, from a file that
			// lies outside the folder, so that the runner writes nothing into it
			Path settingsFile = isolatedConfiguration.resolve("settings.json");
			Path configurationDirectory = isolatedConfiguration;
			if (harnessHome != null)
			{
				settingsFile = isolatedProcessHome.resolve(SESSION_SETTINGS);
				configurationDirectory = harnessHome;
			}
			if (installCat && !resumes)
				UserRuleTree.copy(userRulesRoot(environment), ProjectRuleLoader.rulesDirectory(isolatedProcessHome));
			// Each nested session gets an isolated HOME, but packages belong in the parent's explicitly writable shared
			// caches so independent trials do not redownload the same immutable registry artifacts.
			HarnessDependencyCaches caches = HarnessDependencyCache.verify(environment);
			SessionRequestAccess requestAccess = SessionRequestAccess.allowing(nestedSession, artifactRoot, sessionRequests,
				Platform.current(), SessionRequestAccess.Shell.POSIX).orElse(null);
			Map<String, String> isolatedEnvironment = processEnvironment(scope, environment, caches,
				hostConfiguration.resolve("settings.json"), isolatedProcessHome, configurationDirectory, requestAccess,
				authentication, stubPath);
			// A session whose start recorded no grant, such as one that an earlier version started, gets none
			if (resumes)
				LinkGrantRecord.retainFirstGranted(nestedSession.directory(), List.of());
			ChildPolicy policy = ClaudeConnectionSettings.writeIsolatedSettings(scope,
				hostConfiguration.resolve("settings.json"), settingsFile,
				claudeTemporaryDirectory, isolatedProcessHome, caches.directories(), nestedSession.directory(),
				deniedReads, catDenials,
				sessionDeniedReads(manager, nestedSession, hiddenFiles, environment, harnessHome != null),
				NestedSessionManager.findSessionRoots(manager.root()),
				CodexLoginService.findFolder(environment).stream().toList(), readOnlyEvidence, instructionFilesMode,
				requestAccess, worktree, nestedSession.directory(), bound, extraPermissions, authentication.modelHost(),
				promptCacheTtl(role), sandboxed(role), tools(role), authentication, readOnlyLinks, harnessHome != null);
			StubFunctionRemovalHook.addTo(scope.json(), settingsFile, stubbedCommands);
			requireNoWidening(scope, Platform.current(), worktree, policy, isolatedProcessHome, harnessHome);
			// Before Claude Code reads anything, so that a later resume knows what this launch let the session read
			LaunchDenials launchDenials = LaunchDenials.of(deniedReads, catDenials, denialBound,
				nestedSession.directory().toAbsolutePath());
			// The first launch's grants are recorded, so this returns those of them that the project still links to
			List<Path> grantedTargets = LinkGrantRecord.retainFirstGranted(nestedSession.directory(),
				launchDenials.uncovered(NestedSessionManager.outsideLinkTargets(worktree)));
			recordDeniedReads(manager, nestedSession, resumes, namedReads, authentication, catDenials, launchDenials,
				launchDenials.findOpened(nestedSession.directory(), readOnlyEvidence, grantedTargets), confined);
			policyListener.accept(policy);
			// The copied project already has its owned baseline. A second initial commit
			// would be empty, so Git would reject it before Claude can start.
			HarnessEnvironment.preventGitDiscoveryAbove(isolatedEnvironment, nestedSession.directory());
			List<Path> plugins;
			if (harnessHome != null)
				plugins = List.of();
			else if (resumes)
			{
				plugins = installedPlugins(installCat, trialPlugins, isolatedConfiguration, isolatedEnvironment,
					FileReplacer.retrying(waiting), scope.json());
			}
			else
			{
				plugins = installPlugins(program, artifact, installCat, trialPlugins, isolatedConfiguration,
					isolatedEnvironment, FileReplacer.retrying(waiting), scope.json(),
					(command, step) -> HarnessCommand.execute(command, worktree, isolatedEnvironment, executables, manager,
						nestedSession, step), notices);
			}
			// The first plugin is CAT's when the nested session installs it, and its launchers are the ones that the
			// session's requested sessions may read
			Path catPlugin = null;
			if (installCat)
				catPlugin = plugins.getFirst();
			// Claude Code writes its transcripts below the folder's projects directory itself
			Path hookResults;
			if (harnessHome != null)
				hookResults = harnessHome.resolve("projects");
			else
				hookResults = createHookResultsDirectory(isolatedConfiguration, nestedSession);
			String selectedModel = model;
			String selectedEffort = effort;
			String selectedAgent = "";
			if (agent != null)
			{
				// A resumed session runs under the model and effort of the launch that resumes it
				if (!resumes)
				{
					selectedModel = agent.model();
					selectedEffort = agent.effort();
				}
				selectedAgent = agent.name();
			}
			List<String> command = command(program, selectedModel, selectedEffort, selectedAgent, plugins, hookResults,
				readOnlyEvidence, tools(role));
			if (harnessHome != null)
				command = withSettings(command, settingsFile);
			command = withAnswerSchema(command, answerSchema, Platform.current());
			if (resumes)
				command = resumed(command, resumedSession);
			manager.initialize(nestedSession, artifact, project, "claude_stream_json", command,
				authentication.evidence());
			lock = manager.acquireLock(nestedSession);
			Path projectDirectory = null;
			HarnessSessionTranscripts transcripts = null;
			if (sessionTranscripts)
			{
				// Claude names the root session's transcript after the session, below the directory it names for the worktree
				projectDirectory = hookResults.resolve(claudeProjectDirectory(worktree.toAbsolutePath().normalize()));
				transcripts = new HarnessSessionTranscripts(hookResults, nestedSession.sessionTranscripts(),
					name -> name.endsWith(".jsonl"));
			}
			// A session without a sandbox has none whose failure to confine the watch could report
			SandboxWatch watch = null;
			ProcessOwnership child = new ProcessOwnership();
			ClaudeProcess process = null;
			boolean identityRecorded = false;
			manager.markHarnessStarting(nestedSession);
			try
			{
				// Written last, so that the token rests in the slot only while the Claude process can need it
				// A harness home holds the login itself, and the runner writes nothing into it
				if (harnessHome == null)
					authentication.writeKeyFile(isolatedConfiguration);
				child.start(command, worktree, isolatedEnvironment, executables);
				if (confined)
				{
					watch = new SandboxWatch(child.process(), scope.json());
					process = new ClaudeProcess(scope, watch.process(), projectDirectory, transcripts);
				}
				else
					process = new ClaudeProcess(scope, child.process(), projectDirectory, transcripts);
				manager.recordHarnessProcess(nestedSession, process.pid(), process.processStart());
				identityRecorded = true;
				HarnessProcess session = process;
				if (watch != null)
					session = watch.guard(process);
				if (harnessHome == null)
					session = removingKeyFile(session, isolatedConfiguration);
				LiveNestedSession live = new LiveNestedSession(nestedSession, session, scope, lock, catPlugin,
					policy.asParentPolicy());
				child.release();
				return live;
			}
			catch (IOException | RuntimeException e)
			{
				cleanupLaunchFailure(child, process, manager, nestedSession, identityRecorded, e);
				if (harnessHome == null)
					deleteKeyFile(isolatedConfiguration, e);
				throw e;
			}
		}
		catch (IOException e)
		{
			if (lock != null)
			{
				Exception failure = close(lock);
				if (failure != null)
					e.addSuppressed(failure);
			}
			scope.close();
			// A resumed nested session whose session could not start stays retained for a later launch
			if (!resumes)
				manager.fail(nestedSession, e.getMessage());
			throw e;
		}
	}

	/**
	 * Refuses a harness home that has CAT installed. CAT's installation adds to the home's settings a
	 * {@code permissions.deny} entry that keeps Claude Code's file tools from writing under the folder of all requested
	 * sessions, where the launched session keeps its own folder, and the runner changes nothing in a harness home, so
	 * the session cannot run without that entry.
	 *
	 * @param harnessHome the harness home
	 * @param environment the caller's environment, whose home variable names the user's home directory
	 * @throws SessionRefusedException if the home's install records name CAT, or its {@code settings.json} holds the
	 *                                 entry
	 * @throws IOException             if the records or the settings cannot be read, so CAT cannot tell
	 */
	private void requireHomeWithoutCat(Path harnessHome, Map<String, String> environment) throws IOException
	{
		Path userHome = Platform.current().homeDirectory(environment).toAbsolutePath().normalize();
		try (AbstractHarnessRunnerScope scope = new MainHarnessRunnerScope(environment, waiting))
		{
			boolean hasCat = InstalledPlugins.names(harnessHome, scope.json()).contains(CAT_PLUGIN_ID) ||
				ClaudeConnectionSettings.holdsNestedFoldersDenial(scope.json(), harnessHome.resolve("settings.json"),
					userHome);
			if (hasCat)
			{
				throw new SessionRefusedException("CAT is installed in " + harnessHome + ": CAT's settings deny writes " +
					"under " + NestedSessionFolders.root(userHome) + ", where requested sessions keep their folders, and " +
					"CAT cannot leave that entry out of a harness home's settings. Give a harness home without CAT, or " +
					"give no harness home.");
			}
		}
	}

	/**
	 * Refuses a launch whose Claude Code sandbox would not start, once, before the session's Claude process exists. The
	 * check reads the {@code PATH} and the temporary folder from the environment that the Claude process gets, the
	 * {@code TMPDIR} and {@code sandbox.bwrapPath} of the settings files that Claude Code loads beside the session's own,
	 * and runs the program that tries to start a sandbox, only if every cheaper check passed.
	 *
	 * @param project     the project whose settings files Claude Code loads in the session
	 * @param environment the caller's environment
	 * @param bound       the policy that bounds the launch, or {@code null} if nothing bounds it
	 * @throws SessionRefusedException if the sandbox would not start, as
	 *   {@link ClaudeSessionSandbox#startRefusal} decides, or the commands of a session above the launch may have
	 *   changed the program that starts it
	 * @throws IOException             if a settings file cannot be read
	 */
	private void requireSandboxStart(Path project, Map<String, String> environment, ChildPolicy bound)
		throws IOException
	{
		Platform platform = Platform.current();
		Map<String, String> processEnvironment = ClaudeProcessEnvironment.baseEnvironment(environment);
		String path = processEnvironment.getOrDefault("PATH", "");
		Path temporaryFolder = ClaudeSessionSandbox.temporaryFolder(processEnvironment);
		Path sandboxExecutable = ClaudeSessionSandbox.MACOS_SANDBOX_EXECUTABLE;
		try (AbstractHarnessRunnerScope scope = new MainHarnessRunnerScope(environment, waiting))
		{
			// From the lowest precedence to the highest: the project's files, which the managed files override
			List<Path> files = new ArrayList<>();
			files.add(project.resolve(".claude/settings.json"));
			files.add(project.resolve(".claude/settings.local.json"));
			files.addAll(ClaudeConnectionSettings.managedSettings(platform));
			ClaudeSandboxSettings settings = ClaudeSandboxSettings.read(scope.json(), files);
			Optional<String> refusal = ClaudeSessionSandbox.startRefusal(platform, path, temporaryFolder,
				settings.temporaryFolder(), settings.bwrapPath(), sandboxExecutable, null, null);
			if (refusal.isEmpty())
			{
				IOException temporaryFileFailure = null;
				if (platform.isLinux())
					temporaryFileFailure = SandboxProbe.fileCreationFailure(temporaryFolder).orElse(null);
				Optional<List<String>> command;
				try
				{
					command = ClaudeSessionSandbox.probeCommand(platform, path, settings.bwrapPath(), sandboxExecutable,
						bound);
				}
				catch (PolicyRefusal e)
				{
					throw new SessionRefusedException(e.getMessage(), e);
				}
				ProbeResult probe = null;
				if (temporaryFileFailure == null && command.isPresent())
				{
					probe = SandboxProbe.run(command.get(), Path.of("").toAbsolutePath(), processEnvironment,
						scope.executableFiles());
				}
				refusal = ClaudeSessionSandbox.startRefusal(platform, path, temporaryFolder, settings.temporaryFolder(),
					settings.bwrapPath(), sandboxExecutable, temporaryFileFailure, probe);
			}
			if (refusal.isPresent())
				throw new SessionRefusedException(refusal.get());
		}
	}

	/**
	 * Returns a session's harness process whose close also deletes the session's key file, once the session's Claude
	 * process has exited and before the caller retains or empties the session's slot, so that the token rests in the
	 * slot only while the Claude process runs.
	 *
	 * @param session      the session's harness process
	 * @param claudeFolder the session's Claude folder, which holds its key file
	 * @return the harness process
	 * @throws NullPointerException if any of the arguments are null
	 */
	public static HarnessProcess removingKeyFile(HarnessProcess session, Path claudeFolder)
	{
		requireThat(session, "session").isNotNull();
		requireThat(claudeFolder, "claudeFolder").isNotNull();
		return new KeyFileRemoval(session, claudeFolder);
	}

	/**
	 * Records what a launch of a nested session lets it read, so that a later resume searches the session's repository
	 * only for what it may have read. A start creates the record and each resume narrows it.
	 *
	 * @param manager       the nested-session manager
	 * @param nestedSession the session's nested session
	 * @param resumes       {@code true} if the launch resumes the session, or {@code false} if it starts it
	 * @param namedReads    the files and folders that the launch's caller names as unreadable
	 * @param login         the session's login
	 * @param catDenials    the files that CAT denies the session itself
	 * @param launchDenials the launch's denials, with those of the sandbox of the session that asks for it
	 * @param openedPaths   the files and folders that the launch lets the session read even below a folder that it denies
	 * @param enforcesReads {@code true} if the session's commands cannot read what the launch denies
	 * @throws IOException if a file cannot be read or the record cannot be written
	 */
	private static void recordDeniedReads(NestedSessionManager manager, NestedSession nestedSession, boolean resumes,
		List<Path> namedReads, ClaudeAuthentication login, CatDenials catDenials, LaunchDenials launchDenials,
		List<Path> openedPaths, boolean enforcesReads) throws IOException
	{
		// Claude Code's sandbox denies these whether or not a file is there, and the other login files only where they
		// exist
		List<Path> alwaysDenied = new ArrayList<>(namedReads);
		alwaysDenied.addAll(login.deniedFiles());
		alwaysDenied.addAll(launchDenials.findPolicyReads());
		List<Path> reallowed = launchDenials.findReallowedReads();
		List<Path> loginDenials = findLoginDenials(login, catDenials, nestedSession.directory().resolve("project"));
		if (resumes)
		{
			manager.narrowRecordedDenials(nestedSession, alwaysDenied, loginDenials, catDenials.paths(), openedPaths,
				reallowed, enforcesReads);
		}
		else
		{
			manager.recordDeniedAtStart(nestedSession, alwaysDenied, loginDenials, catDenials.paths(), openedPaths,
				reallowed, enforcesReads);
		}
	}

	/**
	 * Returns the login and key files that a launch of a nested session denies it reading, beside the files that the
	 * launch's caller names. A resumed session's repository is searched for them, also for one that the caller names.
	 *
	 * @param login          the session's login
	 * @param catDenials     the files that CAT denies the session itself
	 * @param sessionProject the session's project folder
	 * @return the files, in a list that holds one once for each reason that denies it
	 * @throws SessionRefusedException if a key path that is relative to the project leads out of it to a file that does
	 *                                 not hold its secret safely
	 * @throws IOException             if a file cannot be read
	 */
	private static List<Path> findLoginDenials(ClaudeAuthentication login, CatDenials catDenials, Path sessionProject)
		throws IOException
	{
		List<Path> denials = new ArrayList<>(login.deniedFiles());
		denials.addAll(login.folderLoginFiles());
		denials.addAll(login.findRelativeSecrets(sessionProject));
		denials.addAll(catDenials.loginFiles());
		denials.addAll(catDenials.requesterLoginFiles());
		return denials;
	}

	/**
	 * Deletes a session's key file after its launch failed.
	 *
	 * @param claudeFolder the session's Claude folder
	 * @param primary      the launch failure, which receives a failure to delete the file
	 */
	private static void deleteKeyFile(Path claudeFolder, Throwable primary)
	{
		try
		{
			Files.deleteIfExists(ClaudeAuthentication.keyFile(claudeFolder));
		}
		catch (IOException e)
		{
			primary.addSuppressed(e);
		}
	}

	/**
	 * A session's harness process whose close also deletes the session's key file.
	 */
	private static final class KeyFileRemoval implements HarnessProcess
	{
		private final HarnessProcess session;
		private final Path keyFile;

		/**
		 * Creates a harness process.
		 *
		 * @param session      the session's harness process
		 * @param claudeFolder the session's Claude folder
		 */
		private KeyFileRemoval(HarnessProcess session, Path claudeFolder)
		{
			this.session = session;
			this.keyFile = ClaudeAuthentication.keyFile(claudeFolder);
		}

		@Override
		public void prepareTurn()
		{
			session.prepareTurn();
		}

		@Override
		public HarnessProcessResult sendTurn(String request) throws IOException
		{
			return session.sendTurn(request);
		}

		@Override
		public HarnessProcessResult sendTurn(String request, HarnessEventListener listener) throws IOException
		{
			return session.sendTurn(request, listener);
		}

		@Override
		public HarnessProcessResult sendTurn(String request, HarnessEventListener listener, TurnMode mode)
			throws IOException
		{
			return session.sendTurn(request, listener, mode);
		}

		@Override
		public void steer(String request) throws IOException
		{
			session.steer(request);
		}

		@Override
		public void interrupt() throws IOException
		{
			session.interrupt();
		}

		@Override
		public Optional<Path> sessionTranscript()
		{
			return session.sessionTranscript();
		}

		@Override
		public Optional<String> harnessSessionId()
		{
			return session.harnessSessionId();
		}

		@Override
		public boolean isAlive()
		{
			return session.isAlive();
		}

		/**
		 * Closes the session's harness process, which ends its Claude process, then deletes the key file, even if the
		 * close failed.
		 *
		 * @throws IOException if the close fails or the file cannot be deleted
		 */
		@Override
		public void close() throws IOException
		{
			try
			{
				session.close();
			}
			catch (IOException | RuntimeException e)
			{
				deleteKeyFile(keyFile.getParent(), e);
				throw e;
			}
			Files.deleteIfExists(keyFile);
		}
	}

	/**
	 * Returns the directory of each plugin that a resumed nested session's start installed, and merges into the isolated
	 * configuration's {@code settings.json} again the entries that the resumed nested session's settings replaced: CAT's
	 * installer entries and each installed plugin's {@code enabledPlugins} entry.
	 *
	 * @param installCat {@code true} if the nested session's start installed CAT
	 * @param trialPlugins the trial plugins that the nested session's start installed
	 * @param isolatedConfiguration the isolated Claude configuration directory
	 * @param environment the environment of the nested session's Claude process
	 * @param replacer replaces {@code settings.json}
	 * @param json parses Claude Code's install records
	 * @return the directory of each installed plugin, CAT first
	 * @throws IOException if a plugin's manifest cannot be read, Claude Code's install records cannot be read or
	 *   {@code settings.json} cannot be changed
	 */
	public static List<Path> installedPlugins(boolean installCat, List<Path> trialPlugins,
		Path isolatedConfiguration, Map<String, String> environment, FileReplacer replacer, JsonMapper json)
		throws IOException
	{
		requireThat(trialPlugins, "trialPlugins").isNotNull();
		requireThat(isolatedConfiguration, "isolatedConfiguration").isNotNull();
		requireThat(environment, "environment").isNotNull();
		requireThat(replacer, "replacer").isNotNull();
		requireThat(json, "json").isNotNull();
		List<Path> plugins = new ArrayList<>();
		List<String> enabled = new ArrayList<>();
		if (installCat)
		{
			enabled.add(CAT_PLUGIN_ID);
			Path plugin = isolatedConfiguration.resolve("plugins/cat-marketplace/plugins/cat");
			installPermissions(isolatedConfiguration, environment, plugin, replacer, json);
			writeRunnerMarker(new ClaudeInstallation(isolatedConfiguration.toAbsolutePath().normalize()));
			plugins.add(plugin);
		}
		for (Path trialPlugin : trialPlugins)
		{
			String name = PluginManifest.name(trialPlugin, MANIFEST);
			plugins.add(isolatedConfiguration.resolve("plugins/" + name + "-marketplace/plugins/" + name));
			enabled.add(name + "@" + name);
		}
		enablePlugins(isolatedConfiguration, enabled, replacer, json);
		return plugins;
	}

	/**
	 * Sets each plugin to enabled in {@code enabledPlugins} of the isolated configuration's {@code settings.json}, which
	 * Claude Code's plugin install writes for a new session and a resumed session's rewritten settings lack. The file's
	 * other entries stay.
	 *
	 * @param isolatedConfiguration the isolated Claude configuration directory
	 * @param plugins the plugins to enable, each as {@code name@marketplace}
	 * @param replacer replaces {@code settings.json}
	 * @param json reads and writes {@code settings.json}
	 * @throws IOException if {@code settings.json} cannot be read as a JSON object or changed
	 */
	private static void enablePlugins(Path isolatedConfiguration, List<String> plugins, FileReplacer replacer,
		JsonMapper json) throws IOException
	{
		if (plugins.isEmpty())
			return;
		Path settingsFile = isolatedConfiguration.resolve("settings.json");
		ObjectNode root;
		if (Files.exists(settingsFile))
		{
			JsonNode existing = json.readTree(Files.readString(settingsFile, UTF_8));
			if (!(existing instanceof ObjectNode object))
				throw new IOException("The settings file " + settingsFile + " is not a JSON object.");
			root = object;
		}
		else
			root = json.createObjectNode();
		ObjectNode enabled = root.withObject("/enabledPlugins");
		for (String plugin : plugins)
			enabled.put(plugin, true);
		Files.createDirectories(settingsFile.getParent());
		Path temporary = Files.createTempFile(settingsFile.getParent(), ".settings.json.", ".new");
		try
		{
			Files.writeString(temporary, json.writerWithDefaultPrettyPrinter().writeValueAsString(root) + "\n", UTF_8);
			replacer.replace(temporary, settingsFile);
		}
		finally
		{
			Files.deleteIfExists(temporary);
		}
	}

	/**
	 * Closes a failed harness launch and clears the starting marker only after child exit is confirmed.
	 *
	 * @param child the raw process returned by the operating system, if spawned
	 * @param wrapper the process wrapper, if constructed
	 * @param manager the nested-session manager
	 * @param nestedSession the nested session being launched
	 * @param identityRecorded whether the manifest already contains the child identity
	 * @param primary the launch failure
	 */
	@SuppressWarnings("PMD.CloseResource")
	private static void cleanupLaunchFailure(ProcessOwnership child, ClaudeProcess wrapper, NestedSessionManager manager,
		NestedSession nestedSession, boolean identityRecorded, Throwable primary)
	{
		Process rawProcess = child.processOrNull();
		if (rawProcess != null)
		{
			try
			{
				HarnessProcessTermination.terminateKeepingOutput(rawProcess, "claude");
				if (rawProcess.isAlive())
					throw new IOException("Claude child remained alive after launch cleanup");
			}
			catch (IOException | RuntimeException e)
			{
				primary.addSuppressed(e);
			}
		}
		if (wrapper != null && (rawProcess == null || !rawProcess.isAlive()))
		{
			try
			{
				wrapper.close();
			}
			catch (IOException e)
			{
				primary.addSuppressed(e);
			}
		}
		if (!identityRecorded && (rawProcess == null || !rawProcess.isAlive()))
		{
			try
			{
				manager.recordNoHarnessProcess(nestedSession);
			}
			catch (IOException e)
			{
				primary.addSuppressed(e);
			}
		}
	}

	/**
	 * Owns a raw child until its durable identity and wrapper have been accepted by the nested session.
	 */
	private static final class ProcessOwnership
	{
		private Process process;

		/**
		 * Starts and retains the raw child.
		 *
		 * @param command the command
		 * @param worktree the working directory
		 * @param environment the child environment
		 * @param executables the process launcher
		 * @throws IOException if the child cannot be started
		 */
		private void start(List<String> command, Path worktree, Map<String, String> environment,
			ExecutableFiles executables) throws IOException
		{
			process = HarnessProcessStarter.start(command, worktree, environment, executables);
		}

		/**
		 * Returns the retained child.
		 *
		 * @return the raw child process
		 */
		private Process process()
		{
			return process;
		}

		/**
		 * Returns the child if launch cleanup still owns it.
		 *
		 * @return the raw child, or null if ownership transferred
		 */
		private Process processOrNull()
		{
			return process;
		}

		/**
		 * Transfers ownership to the returned harness session.
		 */
		private void release()
		{
			process = null;
		}
	}

	/**
	 * Refuses a session if a settings file that Claude Code loads beside the session's own would widen the session's
	 * sandbox beyond its policy: a managed settings file, or the project's shared or local settings.
	 *
	 * @param scope    services owned for the nested session
	 * @param platform the platform that the session runs on
	 * @param project  the session's project
	 * @param policy   the session's sandbox policy
	 * @param home        the session's home directory
	 * @param harnessHome the session's harness home, whose {@code settings.json} Claude Code loads as the user's settings
	 *                    and merges with the runner's, or {@code null} if the session has an isolated one
	 * @throws SessionRefusedException if a settings file would widen the session
	 * @throws IOException             if a settings file cannot be read
	 */
	private static void requireNoWidening(AbstractHarnessRunnerScope scope, Platform platform, Path project,
		ChildPolicy policy, Path home, Path harnessHome) throws IOException
	{
		Optional<String> widening = ClaudeConnectionSettings.findWidening(scope.json(),
			ClaudeConnectionSettings.managedSettings(platform), policy, home);
		if (widening.isEmpty())
			widening = ClaudeConnectionSettings.findProjectWidening(scope.json(), project, policy, home);
		if (widening.isEmpty() && harnessHome != null)
		{
			widening = ClaudeConnectionSettings.findHarnessHomeWidening(scope.json(),
				harnessHome.resolve("settings.json"), policy, home);
		}
		if (widening.isPresent())
			throw new SessionRefusedException(widening.get());
	}

	/**
	 * Returns the environment of a nested session's Claude process. It holds the caller's generic operating-system
	 * variables and its settings for starting subagents, each from its environment or else its Claude settings, so that
	 * the session starts subagents the way the caller does, and the shared dependency caches; the nested session's home
	 * as the home directory and its {@code .claude} as Claude's configuration directory; the variables of the source
	 * home's authentication, as {@link ClaudeAuthentication#environment()} lists them; and the request for Claude's
	 * session state events, which the turn boundary depends on.
	 * <p>
	 * The session's credential comes only from the source home: the environment holds none of the caller's values of
	 * {@link ClaudeAuthentication#CREDENTIAL_VARIABLES}, from its environment or its Claude settings, and none of its
	 * {@code CLAUDE_CODE_SUBPROCESS_ENV_SCRUB}. It names no login store, so the session's
	 * Claude Code keeps any login that {@code /login} stores in the session's own {@code .claude} folder and never reads,
	 * refreshes or replaces the user's. The environment holds no token: a token that the source home selects reaches
	 * Claude Code only through the session's key file, so the commands and hooks that Claude Code starts inherit no
	 * credential, and no request to remove credentials from them. Claude Code keeps the project's
	 * {@code .git/worktrees} read-only in its sandbox whether or not that is asked, so the session's commands register no
	 * worktree; the prompt optimizer's registration operations run outside the sandbox.
	 *
	 * @param scope          services shared for the runner process lifetime
	 * @param environment    the caller's environment
	 * @param caches         the shared dependency caches
	 * @param hostSettings   the caller's Claude settings file
	 * @param processHome    the nested session's isolated home
	 * @param requestAccess  the session's access to requested sessions, whose variables the environment adds, or
	 *                       {@code null} if the session may request none
	 * @param authentication the credential that the session takes from the launch's source home
	 * @return the environment, which the caller may change
	 * @throws NullPointerException if any of the arguments other than {@code requestAccess} are null
	 * @throws IOException          if the settings file cannot be read
	 */
	public static Map<String, String> processEnvironment(HarnessRunnerScope scope, Map<String, String> environment,
		HarnessDependencyCaches caches, Path hostSettings, Path processHome, SessionRequestAccess requestAccess,
		ClaudeAuthentication authentication) throws IOException
	{
		return processEnvironment(scope, environment, caches, hostSettings, processHome,
			processHome.resolve(".claude"), requestAccess, authentication);
	}

	/**
	 * Adds to a Claude Code command the file whose settings Claude Code merges with those of its configuration
	 * directory, so that a session in a harness home receives the settings that the runner adds without a file written
	 * into the folder.
	 *
	 * @param command      the command
	 * @param settingsFile the settings file
	 * @return the command followed by {@code --settings} and the file
	 * @throws NullPointerException if any of the arguments are null
	 */
	public static List<String> withSettings(List<String> command, Path settingsFile)
	{
		requireThat(command, "command").isNotNull();
		requireThat(settingsFile, "settingsFile").isNotNull();
		List<String> result = new ArrayList<>(command);
		result.add("--settings");
		result.add(settingsFile.toString());
		return List.copyOf(result);
	}

	/**
	 * Adds to a Claude Code command the JSON schema that Claude Code holds the session's answers to, so that the model
	 * cannot finish a turn with an answer that the schema rejects.
	 *
	 * @param command  the command
	 * @param schema   the schema as JSON text, or {@code null} if the session's answers follow no schema
	 * @param platform the platform that runs the command
	 * @return the command followed by {@code --json-schema} and the schema, or {@code command} if {@code schema} is
	 *   null
	 * @throws NullPointerException if {@code command} or {@code platform} are null
	 */
	public static List<String> withAnswerSchema(List<String> command, String schema, Platform platform)
	{
		requireThat(command, "command").isNotNull();
		requireThat(platform, "platform").isNotNull();
		if (schema == null)
			return command;
		List<String> result = new ArrayList<>(command);
		result.add("--json-schema");
		// Java passes the double quotes inside a Windows argument unescaped, so that the program would read another value
		if (platform.isWindows())
			result.add(CommandLineArguments.quote(schema));
		else
			result.add(schema);
		return List.copyOf(result);
	}

	/**
	 * Returns the environment of a session's Claude process as the overload without {@code configurationDirectory}
	 * does, except that {@code CLAUDE_CONFIG_DIR} names {@code configurationDirectory}, which is a harness home of the
	 * caller's choice when it is not the isolated home's {@code .claude}.
	 *
	 * @param scope                  services shared for the runner process lifetime
	 * @param environment            the caller's environment
	 * @param caches                 the shared dependency caches
	 * @param hostSettings           the Claude settings file that the environment copies
	 * @param processHome            the nested session's isolated home, which is the home directory
	 * @param configurationDirectory Claude Code's configuration directory
	 * @param requestAccess          the session's access to requested sessions, or {@code null} if it may request none
	 * @param authentication         the session's authentication
	 * @return the environment, which the caller may change
	 * @throws NullPointerException if any of the arguments other than {@code requestAccess} are null
	 * @throws IOException          if the settings file cannot be read
	 */
	public static Map<String, String> processEnvironment(HarnessRunnerScope scope, Map<String, String> environment,
		HarnessDependencyCaches caches, Path hostSettings, Path processHome, Path configurationDirectory,
		SessionRequestAccess requestAccess, ClaudeAuthentication authentication) throws IOException
	{
		return processEnvironment(scope, environment, caches, hostSettings, processHome, configurationDirectory,
			requestAccess, authentication, null);
	}

	/**
	 * Returns the stub directory of a session's workspace or of the project that holds its copy.
	 *
	 * @param project       the workspace, or the nested session's project, which holds the workspace copy
	 * @param stubDirectory the directory, relative to {@code project} and written with {@code /}
	 * @return the absolute directory
	 * @throws IOException if {@code project} holds no such directory, or it leaves {@code project}
	 */
	private static Path stubDirectory(Path project, String stubDirectory) throws IOException
	{
		try
		{
			return StubDirectory.resolve(project.toAbsolutePath().normalize(), stubDirectory);
		}
		catch (IllegalArgumentException e)
		{
			throw new IOException(e.getMessage(), e);
		}
	}

	/**
	 * Returns the environment of a session's Claude process as the overload without {@code stubDirectory} does, with
	 * {@code stubDirectory} first on the command search path, after the entries that the environment drops because
	 * they name no directory. The Claude Code commands of the session inherit the search path, so a command that they
	 * run by the name of a program in the directory runs that program.
	 *
	 * @param scope                  services shared for the runner process lifetime
	 * @param environment            the caller's environment
	 * @param caches                 the shared dependency caches
	 * @param hostSettings           the Claude settings file that the environment copies
	 * @param processHome            the nested session's isolated home, which is the home directory
	 * @param configurationDirectory Claude Code's configuration directory
	 * @param requestAccess          the session's access to requested sessions, or {@code null} if it may request none
	 * @param authentication         the session's authentication
	 * @param stubDirectory          the absolute directory whose programs the session's commands find first, or
	 *                               {@code null} to leave the search path as it is
	 * @return the environment, which the caller may change
	 * @throws NullPointerException     if any of the arguments other than {@code requestAccess} and
	 *                                  {@code stubDirectory} are null
	 * @throws IllegalArgumentException if {@code stubDirectory} is not absolute
	 * @throws IOException              if the settings file cannot be read
	 */
	public static Map<String, String> processEnvironment(HarnessRunnerScope scope, Map<String, String> environment,
		HarnessDependencyCaches caches, Path hostSettings, Path processHome, Path configurationDirectory,
		SessionRequestAccess requestAccess, ClaudeAuthentication authentication, Path stubDirectory)
		throws IOException
	{
		requireThat(configurationDirectory, "configurationDirectory").isNotNull();
		requireThat(scope, "scope").isNotNull();
		requireThat(environment, "environment").isNotNull();
		requireThat(caches, "caches").isNotNull();
		requireThat(hostSettings, "hostSettings").isNotNull();
		requireThat(processHome, "processHome").isNotNull();
		requireThat(authentication, "authentication").isNotNull();
		Map<String, String> isolatedEnvironment = ClaudeProcessEnvironment.baseEnvironment(environment);
		ClaudeConnectionSettings.copyProcessEnvironment(environment, isolatedEnvironment);
		isolatedEnvironment.putAll(caches.environment());
		ClaudeConnectionSettings.copy(scope.json(), hostSettings, isolatedEnvironment);
		// A credential that the caller's environment held would otherwise outrank the source home's, or bill another
		// login than the one that the user's own Claude Code in the source home uses
		isolatedEnvironment.keySet().removeAll(ClaudeAuthentication.CREDENTIAL_VARIABLES);
		isolatedEnvironment.remove(SCRUB_VARIABLE);
		HarnessEnvironment.setHomeDirectory(isolatedEnvironment, processHome);
		isolatedEnvironment.put("CLAUDE_CONFIG_DIR", configurationDirectory.toString());
		isolatedEnvironment.putAll(authentication.environment());
		// The turn boundary in ClaudeProcess depends on Claude's session_state_changed lines. Set it after
		// copying the caller's settings so that no inherited value turns it off.
		ClaudeProcessEnvironment.requestSessionStateEvents(isolatedEnvironment);
		// Set after the caller's settings too, so that the session's commands send their sessions to this nested session's
		// runner
		isolatedEnvironment.put(HarnessEnvironment.NESTED_SESSION_VARIABLE, HarnessEnvironment.NESTED_SESSION_VALUE);
		// Claude Code passes these to the commands that it starts
		if (requestAccess != null)
			isolatedEnvironment.putAll(requestAccess.environment());
		// After the entries that name no directory are dropped, so that the filter cannot drop it
		if (stubDirectory != null)
			HarnessEnvironment.putFirstOnPath(isolatedEnvironment, stubDirectory);
		return isolatedEnvironment;
	}

	/**
	 * Returns what a Claude child session needs beyond its session folder, as a request server asks for it before it
	 * starts the child: the shared dependency caches, which the child writes, the host of the model provider that the
	 * child's Claude Code connects to, which its commands reach, and the source files that hold the child's credential,
	 * which the requesting session must be allowed to read.
	 *
	 * @param scope          services shared for the runner process lifetime
	 * @param environment    the caller's environment
	 * @param authentication the credential that the child takes from the launch's source home
	 * @return the needs
	 * @throws NullPointerException if any of the arguments are null
	 * @throws IOException          if a cache cannot be used
	 */
	public static ChildNeedsReport childNeeds(HarnessRunnerScope scope, Map<String, String> environment,
		ClaudeAuthentication authentication) throws IOException
	{
		requireThat(scope, "scope").isNotNull();
		requireThat(environment, "environment").isNotNull();
		requireThat(authentication, "authentication").isNotNull();
		HarnessDependencyCaches caches = HarnessDependencyCache.verify(environment);
		return new ChildNeedsReport(caches.directories(), Set.of(authentication.modelHost()),
			authentication.sourceFiles(), authentication.sourceHomeFiles());
	}

	/**
	 * Returns the files and directories that a session of a nested session must not read: those that the caller denies,
	 * the results folder, the folder of the request server's Codex login service that
	 * {@link CodexLoginService#findFolder(Map)} finds in {@code environment}, and every harness's login and
	 * configuration files in the session's home and in the user's home, as
	 * {@link SessionCommandLimits#harnessFiles(Map, Platform)} names them. The runner puts no login file in the
	 * session's home: the session's Claude Code takes its credential from the source home, whose files that hold a
	 * secret the caller denies the session through {@code deniedReads}, as {@link ClaudeAuthentication#withDeniedReads}
	 * adds them. No command receives a credential in its environment, so a Claude process that a command starts directly
	 * has none. The session therefore cannot read the runner's records of its own nested session or of any other nested
	 * session, the workspace files of any nested session, any login file, such as the user's own Claude and Codex
	 * logins, or a configuration that would let a harness started from a command reach the model provider.
	 * <p>
	 * The results folder is denied with each directory that a symbolic link directly in it leads to, as {@link
	 * NestedSessionManager#findSessionRoots(Path)} lists them, since nested sessions can lie in those.
	 * <p>
	 * A directory is denied whole, as it is on disk when the session starts, and not as the entries that it holds, so
	 * that an entry that appears later, such as the nested session of a session that starts at the same time, is denied
	 * too. A denied directory that holds the session's project, home, Claude temporary
	 * directory, evidence or requests and responses directories, such as the results folder or the project that holds
	 * it, does not deny those: {@link ClaudeConnectionSettings#writeIsolatedSettings} leaves them readable and denies
	 * every other name in the directories that lead to them, as {@link ReadDenialGlobs#around(Path, List)} describes,
	 * and, for the commands' sandbox, every other entry that exists then. Of the paths that this method returns, only
	 * the results folder and its linked directories leave evidence below them readable: evidence below another, such as a
	 * login folder, stays denied.
	 * <p>
	 * A login or configuration file that does not exist when the session starts is left out, because Claude's sandbox
	 * creates an empty file at a missing denied path, which would change the user's harness configuration; the
	 * session's own settings file and its key file, which the runner writes before the session starts, are always
	 * included.
	 *
	 * @param manager       the nested-session manager
	 * @param nestedSession the session's nested session
	 * @param deniedReads   the files and directories that the caller denies the session reading
	 * @param environment   the caller's environment, which names the user's home and harness directories and the login
	 *                      service's folder
	 * @return the paths to deny, each once
	 * @throws NullPointerException if any of the arguments are null
	 * @throws IOException          if the results folder cannot be listed or a link in it cannot be resolved
	 */
	public static List<Path> sessionDeniedReads(NestedSessionManager manager, NestedSession nestedSession,
		List<Path> deniedReads, Map<String, String> environment) throws IOException
	{
		return sessionDeniedReads(manager, nestedSession, deniedReads, environment, false);
	}

	/**
	 * Returns the paths that a session's commands and file tools must not read, as the overload without
	 * {@code harnessHome} does. A session in a harness home of the caller's choice has no settings file or key file of
	 * its own in its isolated home's {@code .claude} folder, which the runner never creates, so it denies neither.
	 *
	 * @param manager       the nested-session manager
	 * @param nestedSession the session's nested session
	 * @param deniedReads   the files and directories that the caller denies the session reading
	 * @param environment   the caller's environment, which names the user's home and harness directories and the login
	 *                      service's folder
	 * @param harnessHome   {@code true} if the session runs in a harness home of the caller's choice
	 * @return the paths to deny, each once
	 * @throws NullPointerException if any of the arguments are null
	 * @throws IOException          if the results folder cannot be listed or a link in it cannot be resolved
	 */
	public static List<Path> sessionDeniedReads(NestedSessionManager manager, NestedSession nestedSession,
		List<Path> deniedReads, Map<String, String> environment, boolean harnessHome) throws IOException
	{
		requireThat(manager, "manager").isNotNull();
		requireThat(nestedSession, "nestedSession").isNotNull();
		requireThat(deniedReads, "deniedReads").isNotNull();
		requireThat(environment, "environment").isNotNull();
		Path home = nestedSession.directory().resolve("home");
		Set<Path> result = new LinkedHashSet<>();
		result.addAll(deniedReads);
		result.addAll(NestedSessionManager.findSessionRoots(manager.root()));
		// Keeps the session's commands and file tools out of the folder where the request server's Codex login service
		// listens: a command that could change it could put its own socket in the service's place and receive the key
		// that the next runner presents. The service listens there for every session of its server, so a runner that
		// got no socket of its own denies the folder too
		CodexLoginService.findFolder(environment).ifPresent(result::add);
		// The Claude process reads the logins and settings itself; the denial confines only the session's tools and
		// commands
		Platform platform = Platform.current();
		List<Path> harnessFiles = new ArrayList<>(SessionCommandLimits.harnessFiles(environment, platform));
		harnessFiles.addAll(SessionCommandLimits.harnessFiles(SessionCommandLimits.homeEnvironment(home, platform),
			platform));
		for (Path file : harnessFiles)
		{
			if (Files.exists(file, NOFOLLOW_LINKS))
				result.add(file);
		}
		if (!harnessHome)
		{
			result.add(home.resolve(".claude").resolve("settings.json"));
			result.add(ClaudeAuthentication.keyFile(home.resolve(".claude")));
		}
		return List.copyOf(result);
	}

	/**
	 * Creates the session-owned directory Claude may read for spilled hook context. A resumed nested session finds the
	 * alias that its first start created and keeps it.
	 *
	 * @param isolatedHome the isolated Claude configuration directory
	 * @param nestedSession the owned Claude run
	 * @return the directory containing spilled hook context
	 * @throws IOException if the directory or its narrowly scoped Claude path alias cannot be created, or if the
	 *   alias's location holds anything other than this session's alias
	 */
	public static Path createHookResultsDirectory(Path isolatedHome, NestedSession nestedSession) throws IOException
	{
		assert isolatedHome != null;
		assert nestedSession != null;
		Path hookResults = Files.createDirectories(isolatedHome.resolve("projects"));
		Path worktree = nestedSession.directory().resolve("project").toAbsolutePath().normalize();
		Path canonicalProjectDirectory = Files.createDirectories(hookResults.resolve(claudeProjectDirectory(worktree)));
		Path harnessDirectory = nestedSession.directory().toAbsolutePath().normalize().getParent();
		Path resultsFolder = harnessDirectory.getParent();
		Path reportedParent = Files.createDirectories(hookResults.resolve(claudeProjectDirectory(resultsFolder)).
			resolve(harnessDirectory.getFileName()));
		Path reportedProjectDirectory = reportedParent.resolve(nestedSession.id() + "-project");
		Path aliasTarget = reportedParent.relativize(canonicalProjectDirectory);
		if (Files.exists(reportedProjectDirectory, NOFOLLOW_LINKS))
		{
			// A resumed nested session starts in the home that its first start prepared, so it finds its own alias
			if (Files.isSymbolicLink(reportedProjectDirectory) &&
				Files.readSymbolicLink(reportedProjectDirectory).equals(aliasTarget))
			{
				return hookResults;
			}
			throw new IOException("Claude spill-context alias already exists: " + reportedProjectDirectory);
		}
		// Claude writes the canonicalized path but reports the runner's <harness> directory uncanonicalized
		// to a worktree subagent. This symlink exposes only that nested session's already-authorized hook-results directory
		// at the reported location; it neither grants access to the isolated home nor changes a model-supplied path.
		Files.createSymbolicLink(reportedProjectDirectory, aliasTarget);
		return hookResults;
	}

	/**
	 * Renders the path component Claude uses beneath its {@code projects} directory for a worktree.
	 *
	 * @param worktree an absolute normalized worktree path
	 * @return the corresponding Claude project-directory name
	 */
	public static String claudeProjectDirectory(Path worktree)
	{
		assert worktree != null;
		String path = worktree.toString();
		int prefixLimit = 200;
		StringBuilder directory = new StringBuilder();
		// Claude Code 2.1.317 replaces UTF-16 code units, so an astral character contributes two hyphens.
		for (int index = 0; index < Math.min(path.length(), prefixLimit); ++index)
		{
			char character = path.charAt(index);
			boolean asciiAlphanumeric = (character >= 'a' && character <= 'z') ||
				(character >= 'A' && character <= 'Z') || (character >= '0' && character <= '9');
			if (asciiAlphanumeric)
				directory.append(character);
			else
				directory.append('-');
		}
		if (path.length() > prefixLimit)
		{
			// Claude hashes the original path, and Java's hashCode has the same signed 32-bit UTF-16 arithmetic.
			long hashMagnitude = Math.abs((long) path.hashCode());
			directory.append('-').append(Long.toString(hashMagnitude, 36));
		}
		return directory.toString();
	}

	/**
	 * Resolves the host Claude configuration directory without copying arbitrary home state.
	 *
	 * @param environment the caller environment
	 * @param platform    the platform whose home variable names the caller's home directory
	 * @return the host Claude configuration directory
	 */
	private static Path claudeConfigDirectory(Map<String, String> environment, Platform platform)
	{
		assert environment != null;
		assert platform != null;
		return ClaudeConfiguration.resolveDirectory(homeDirectory(environment, platform),
			environment.get("CLAUDE_CONFIG_DIR"));
	}

	/**
	 * Returns the caller's home directory.
	 *
	 * @param environment the caller environment
	 * @param platform    the platform whose home variable names the caller's home directory
	 * @return the directory that the home variable names, or else the working directory
	 */
	private static Path homeDirectory(Map<String, String> environment, Platform platform)
	{
		assert environment != null;
		assert platform != null;
		String home = environment.get(platform.homeVariable());
		// Retain the runner's working-directory fallback for optional host settings.
		if (home == null || home.isBlank())
			return Path.of("").toAbsolutePath();
		return Path.of(home);
	}

	/**
	 * Derives the non-repository CAT user-rule directory from the parent process's harness home directory.
	 *
	 * @param environment the parent process environment
	 * @return the CAT user-rule directory
	 * @throws IOException if the harness home directory is unavailable
	 */
	private static Path userRulesRoot(Map<String, String> environment) throws IOException
	{
		Path userHome = Platform.current().homeDirectory(environment).toAbsolutePath().normalize();
		return ProjectRuleLoader.rulesDirectory(userHome);
	}

	/**
	 * Closes a lock while preserving the original startup failure.
	 *
	 * @param lock the acquired lock
	 * @return an exception representing lock closure failure, or {@code null}
	 */
	private static Exception close(NestedSessionLock lock)
	{
		assert lock != null;
		try
		{
			lock.close();
			return null;
		}
		catch (IOException e)
		{
			return e;
		}
	}

	/**
	 * Builds a Claude command with an explicit profile, optional direct agent, and immutable evidence directories.
	 *
	 * @param executable the Claude executable
	 * @param model the requested model
	 * @param effort the requested reasoning effort
	 * @param agent the optional direct CAT agent name
	 * @param marketplace the optional marketplace
	 * @param installCat whether CAT is installed
	 * @param hookResults the hook context directory
	 * @param readOnlyEvidence the validated run's evidence, exposed through added directories
	 * @return the complete harness command
	 */
	public static List<String> command(String executable, String model, String effort, String agent, Path marketplace,
		boolean installCat, Path hookResults, List<Path> readOnlyEvidence)
	{
		List<Path> plugins = List.of();
		if (installCat)
		{
			requireThat(marketplace, "marketplace").isNotNull();
			plugins = List.of(marketplace.resolve("plugins/cat"));
		}
		return command(executable, model, effort, agent, plugins, hookResults, readOnlyEvidence);
	}

	/**
	 * Returns the commands that add a local plugin marketplace and install the plugin that bears its name.
	 *
	 * @param executable the Claude executable
	 * @param marketplace the local marketplace root
	 * @param name the plugin's manifest name, which also names its marketplace
	 * @return the marketplace and install commands, in execution order
	 * @throws NullPointerException if {@code marketplace} is null
	 * @throws IllegalArgumentException if {@code executable} or {@code name} are blank
	 */
	public static List<List<String>> pluginSetupCommands(String executable, Path marketplace, String name)
	{
		requireThat(executable, "executable").isNotBlank();
		requireThat(marketplace, "marketplace").isNotNull();
		requireThat(name, "name").isNotBlank();
		return List.of(
			List.of(executable, "plugin", "marketplace", "add", marketplace.toString()),
			List.of(executable, "plugin", "install", name + "@" + name));
	}

	/**
	 * Installs CAT, when requested, and each trial plugin into an isolated Claude configuration, each from a
	 * marketplace of its own. Claude Code runs an installed plugin's hooks without asking for approval, so no approval
	 * is copied.
	 * <p>
	 * Each installed copy of a plugin, both the one in its marketplace and each one that Claude Code's install records
	 * name, gets its launcher argument file, as {@link LauncherArgumentFile#writeOrReport} writes it, before anything
	 * runs from the copy. A copy whose file cannot be written keeps launchers that pass Java its options on the command
	 * line, and so do the copies that only unreadable install records name.
	 * <p>
	 * Installing CAT also merges into the isolated configuration's {@code settings.json} the entries that CAT's
	 * installer writes for an installed plugin: the sandbox exclusions and permissions for its installer and request
	 * server. They name the copy of CAT in the nested session's marketplace, and each copy that Claude Code's install
	 * records name for CAT. The installer's other entries, which cover the user's read-only files, the capacity locks
	 * and the other harness's installation, are left out: the nested session's own sandbox policy covers its files, and
	 * the nested session shares neither locks nor an installation with the user's.
	 *
	 * @param executable the Claude executable
	 * @param artifact the complete Claude artifact, which is installed as CAT
	 * @param installCat {@code true} to install CAT
	 * @param trialPlugins the trial plugins, each installed under its manifest's name
	 * @param isolatedConfiguration the isolated Claude configuration directory
	 * @param environment the environment of the nested session's Claude process, which CAT's installer records as the
	 *   harness environment
	 * @param replacer replaces {@code settings.json}
	 * @param json parses Claude Code's install records
	 * @param commands runs the commands that add each marketplace and install each plugin
	 * @param notices receives one line for each problem that leaves a plugin copy without its launcher argument file
	 * @return the directory of each installed plugin, CAT first
	 * @throws NullPointerException if any of the arguments are null
	 * @throws IllegalArgumentException if {@code executable} is blank
	 * @throws IOException if a plugin's manifest cannot be read, a marketplace cannot be created, a command fails or,
	 *   when CAT is installed, Claude Code's install records cannot be read or {@code settings.json} cannot be changed
	 */
	public static List<Path> installPlugins(String executable, Path artifact, boolean installCat,
		List<Path> trialPlugins, Path isolatedConfiguration, Map<String, String> environment, FileReplacer replacer,
		JsonMapper json, SetupCommands commands, PrintWriter notices) throws IOException
	{
		requireThat(executable, "executable").isNotBlank();
		requireThat(artifact, "artifact").isNotNull();
		requireThat(trialPlugins, "trialPlugins").isNotNull();
		requireThat(isolatedConfiguration, "isolatedConfiguration").isNotNull();
		requireThat(environment, "environment").isNotNull();
		requireThat(replacer, "replacer").isNotNull();
		requireThat(json, "json").isNotNull();
		requireThat(commands, "commands").isNotNull();
		requireThat(notices, "notices").isNotNull();
		List<Path> plugins = new ArrayList<>();
		if (installCat)
		{
			Path marketplace = ClaudeMarketplace.create(artifact, isolatedConfiguration);
			List<List<String>> pluginCommands = pluginSetupCommands(executable, marketplace, "cat");
			commands.execute(pluginCommands.get(0), "marketplace-add");
			commands.execute(pluginCommands.get(1), "plugin-install");
			Path plugin = marketplace.resolve("plugins/cat");
			writeArgumentFiles(isolatedConfiguration, CAT_PLUGIN_ID, plugin, replacer, json, notices);
			installPermissions(isolatedConfiguration, environment, plugin, replacer, json);
			writeRunnerMarker(new ClaudeInstallation(isolatedConfiguration.toAbsolutePath().normalize()));
			plugins.add(plugin);
		}
		for (Path trialPlugin : trialPlugins)
		{
			String name = PluginManifest.name(trialPlugin, MANIFEST);
			Path marketplace = ClaudeMarketplace.create(trialPlugin, name, name, isolatedConfiguration);
			List<List<String>> pluginCommands = pluginSetupCommands(executable, marketplace, name);
			// Each plugin's steps are named after it, so that the nested session's log tells the plugins apart
			commands.execute(pluginCommands.get(0), "trial-plugin-" + name + "-marketplace-add");
			commands.execute(pluginCommands.get(1), "trial-plugin-" + name + "-install");
			Path plugin = marketplace.resolve("plugins/" + name);
			writeArgumentFiles(isolatedConfiguration, name + "@" + name, plugin, replacer, json, notices);
			plugins.add(plugin);
		}
		return plugins;
	}

	/**
	 * Writes the launcher argument file of each copy of a plugin that the nested session's configuration holds, or
	 * reports why a copy has none. When Claude Code's install records cannot be read, only the copy in the plugin's
	 * marketplace gets one.
	 *
	 * @param isolatedConfiguration the isolated Claude configuration directory
	 * @param pluginId the plugin, as {@code name@marketplace}
	 * @param marketplacePlugin the plugin's copy in its marketplace
	 * @param replacer puts each file in place
	 * @param json parses Claude Code's install records
	 * @param notices receives one line for each problem that leaves a copy without its file
	 */
	private static void writeArgumentFiles(Path isolatedConfiguration, String pluginId, Path marketplacePlugin,
		FileReplacer replacer, JsonMapper json, PrintWriter notices)
	{
		Set<Path> copies;
		try
		{
			copies = installedCopies(isolatedConfiguration, pluginId, marketplacePlugin, json);
		}
		catch (IOException e)
		{
			notices.println("CAT could not find the copies of " + pluginId + " that Claude Code installed, so their " +
				"launchers pass Java its options on the command line: " + e.getMessage());
			copies = Set.of(marketplacePlugin);
		}
		for (Path copy : copies)
			LauncherArgumentFile.writeOrReport(copy, replacer, notices);
	}

	/**
	 * Returns each copy of a plugin that the nested session's configuration holds.
	 *
	 * @param isolatedConfiguration the isolated Claude configuration directory
	 * @param pluginId the plugin, as {@code name@marketplace}
	 * @param marketplacePlugin the plugin's copy in its marketplace
	 * @param json parses Claude Code's install records
	 * @return the absolute directory of each copy: the one in the marketplace, then each other one that Claude Code's
	 *   install records name
	 * @throws IOException if the install records cannot be read
	 */
	private static Set<Path> installedCopies(Path isolatedConfiguration, String pluginId, Path marketplacePlugin,
		JsonMapper json) throws IOException
	{
		Set<Path> copies = new LinkedHashSet<>();
		copies.add(marketplacePlugin.toAbsolutePath().normalize());
		copies.addAll(InstalledPlugins.of(isolatedConfiguration.toAbsolutePath().normalize(), pluginId, json));
		return copies;
	}

	/**
	 * Records that the runner, not CAT's installer, installed CAT into the isolated configuration. The installation has
	 * no installer policy, so its installer reports the installed version and changes nothing.
	 *
	 * @param installation the isolated installation
	 * @throws IOException if the marker cannot be written
	 */
	private static void writeRunnerMarker(ClaudeInstallation installation) throws IOException
	{
		Path marker = installation.runnerMarker();
		Files.createDirectories(marker.getParent());
		Files.writeString(marker, "");
	}

	/**
	 * Writes the entries that CAT's installer writes into {@code settings.json} for each installed copy of CAT: the copy
	 * in the nested session's marketplace and each copy that Claude Code's install records name for CAT.
	 *
	 * @param isolatedConfiguration the isolated Claude configuration directory
	 * @param environment the environment of the nested session's Claude process, which CAT's installer records as the
	 *   harness environment
	 * @param marketplacePlugin the copy of CAT in the nested session's marketplace
	 * @param replacer replaces {@code settings.json}
	 * @param json parses Claude Code's install records
	 * @throws IOException if the install records cannot be read or {@code settings.json} cannot be changed
	 */
	private static void installPermissions(Path isolatedConfiguration, Map<String, String> environment,
		Path marketplacePlugin, FileReplacer replacer, JsonMapper json) throws IOException
	{
		Path configuration = isolatedConfiguration.toAbsolutePath().normalize();
		Integration integration = new Integration();
		for (Path copy : installedCopies(isolatedConfiguration, CAT_PLUGIN_ID, marketplacePlugin, json))
		{
			integration.installPermissions(environment, configuration, copy.resolve(PluginDirectory.INSTALLER), replacer,
				entries ->
				{
					// The nested session owns and removes this entire isolated configuration.
				});
		}
	}

	/**
	 * Builds a Claude command with an explicit profile, optional direct agent, installed plugins and immutable evidence
	 * directories. The session keeps its Claude Code session in the nested session's home, as every nested session's
	 * does, so that the session can continue after its runner ends.
	 *
	 * @param executable       the Claude executable
	 * @param model            the requested model
	 * @param effort           the requested reasoning effort; {@code none} starts Claude Code with extended thinking
	 *   turned off ({@code --thinking disabled}) and no {@code --effort}, because Claude Code ignores an
	 *   {@code --effort} it does not list and applies its default effort instead
	 * @param agent            the optional direct CAT agent name
	 * @param plugins          the directories of the plugins installed in the isolated home
	 * @param hookResults      the hook context directory
	 * @param readOnlyEvidence the validated run's evidence, exposed through added directories
	 * @return the complete harness command
	 * @throws NullPointerException     if any argument is null
	 * @throws IllegalArgumentException if {@code executable}, {@code model} or {@code effort} is blank
	 */
	public static List<String> command(String executable, String model, String effort, String agent, List<Path> plugins,
		Path hookResults, List<Path> readOnlyEvidence)
	{
		return command(executable, model, effort, agent, plugins, hookResults, readOnlyEvidence, List.of());
	}

	/**
	 * Builds a Claude command as {@link #command(String, String, String, String, List, Path, List)} does, except that
	 * the session's model is offered only {@code tools}.
	 *
	 * @param executable       the Claude executable
	 * @param model            the requested model
	 * @param effort           the requested reasoning effort
	 * @param agent            the optional direct CAT agent name
	 * @param plugins          the directories of the plugins installed in the isolated home
	 * @param hookResults      the hook context directory
	 * @param readOnlyEvidence the validated run's evidence, exposed through added directories
	 * @param tools            the only tools that the session's model is offered, or none to keep every tool. The
	 *   option {@code --tools} removes the other tools' definitions from the model's requests, which
	 *   {@code --allowedTools} does not
	 * @return the complete harness command
	 * @throws NullPointerException     if any argument is null
	 * @throws IllegalArgumentException if {@code executable}, {@code model} or {@code effort} is blank
	 */
	public static List<String> command(String executable, String model, String effort, String agent, List<Path> plugins,
		Path hookResults, List<Path> readOnlyEvidence, List<String> tools)
	{
		requireThat(tools, "tools").isNotNull();
		requireThat(executable, "executable").isNotBlank();
		requireThat(model, "model").isNotBlank();
		requireThat(effort, "effort").isNotBlank();
		requireThat(agent, "agent").isNotNull();
		requireThat(plugins, "plugins").isNotNull();
		requireThat(hookResults, "hookResults").isNotNull();
		List<String> command = new ArrayList<>(List.of(executable, "--print", "--input-format", "stream-json",
			"--output-format", "stream-json", "--permission-mode", "acceptEdits",
			"--verbose", "--include-partial-messages"));
		// Every nested session keeps its session in the nested session's home, so that the session can continue after its
		// runner ends. A runner launcher that the session's commands run also finds the session's sandbox policy from its
		// transcript.
		for (Path plugin : plugins)
		{
			command.add("--add-dir");
			command.add(plugin.toString());
		}
		if (!plugins.isEmpty())
		{
			// Claude writes spilled hook context under this session-owned directory. Allowing it lets the required
			// SessionStart instruction read it without granting the isolated home or disabling sandboxing.
			command.add("--add-dir");
			command.add(hookResults.toString());
		}
		for (Path evidence : evidenceDirectories(readOnlyEvidence))
		{
			// Claude accepts directories here. Mounting a result file's parent preserves the validator's read access without
			// copying evidence or granting it write access to the validated run's retained state.
			command.add("--add-dir");
			command.add(evidence.toString());
		}
		command.add("--model");
		command.add(model);
		if (!tools.isEmpty())
		{
			command.add("--tools");
			command.add(String.join(",", tools));
		}
		if (effort.equals(HarnessRunnerOptions.NO_REASONING))
		{
			command.add("--thinking");
			command.add("disabled");
		}
		else
		{
			command.add("--effort");
			command.add(effort);
		}
		if (!agent.isBlank())
		{
			command.add("--agent");
			command.add(agent);
		}
		return command;
	}

	/**
	 * Returns a harness command that continues a recorded session instead of starting one. Claude Code keeps a resumed
	 * session's identifier.
	 *
	 * @param command   the harness command
	 * @param sessionId the session that the command continues
	 * @return the command that resumes the session
	 * @throws NullPointerException     if any of the arguments are null
	 * @throws IllegalArgumentException if {@code sessionId} is blank
	 */
	public static List<String> resumed(List<String> command, String sessionId)
	{
		requireThat(command, "command").isNotNull();
		requireThat(sessionId, "sessionId").isNotBlank();
		List<String> resumed = new ArrayList<>(command);
		resumed.add("--resume");
		resumed.add(sessionId);
		return resumed;
	}


	/**
	 * Returns the tools that a session's model is offered.
	 *
	 * @param role the session's role, or {@code null} if it has none
	 * @return the tool names, empty to keep every tool
	 */
	private static List<String> tools(ClaudeSessionRole role)
	{
		if (role == null)
			return List.of();
		return role.tools();
	}

	/**
	 * Indicates whether Claude Code confines a session's commands in a sandbox.
	 *
	 * @param role the session's role, or {@code null} if it has none
	 * @return {@code true} if it does, which is also the case for a session with no role
	 */
	private static boolean sandboxed(ClaudeSessionRole role)
	{
		return role == null || role.sandboxed();
	}

	/**
	 * Returns the lifetime of a session's prompt cache in the notation of Claude Code's {@code promptCacheTtl}
	 * setting.
	 *
	 * @param role the session's role, or {@code null} if it has none
	 * @return the lifetime, or an empty string to keep Claude Code's default
	 */
	private static String promptCacheTtl(ClaudeSessionRole role)
	{
		if (role == null)
			return "";
		return role.promptCacheTtl();
	}

	/**
	 * Returns what the commands of a session's requester, and of the sandboxed sessions above the requester, may write.
	 *
	 * @param bound the policy that bounds the requested session's policy, or {@code null} if nothing bounds it
	 * @return the writes of each reading of those sessions' policies, or unknown writes if {@code bound} holds none
	 */
	private static List<ParentPolicy> requesterWrites(ChildPolicy bound)
	{
		if (bound == null || bound.parentWrites().isEmpty())
			return List.of(UNKNOWN_WRITES);
		return bound.parentWrites().stream().map(ParentWrites::asParentPolicy).toList();
	}

	/**
	 * Returns what a requested session's commands may write.
	 *
	 * @param bound         the policy that bounds the session's policy, or {@code null} if nothing bounds it
	 * @param sessionFolder the folder that holds the session's copy of its project
	 * @return what {@code bound} lets the commands write, which is unknown if no sandbox bounds them, and the session's
	 *   folder
	 */
	private static List<ParentPolicy> childWrites(ChildPolicy bound, Path sessionFolder)
	{
		assert sessionFolder != null;
		ParentPolicy bounded = UNKNOWN_WRITES;
		if (bound != null && bound.sandboxed())
			bounded = bound.asParentPolicy();
		ParentPolicy ownFolder = new ParentPolicy(true, List.of(sessionFolder), List.of(), List.of(), List.of(),
			HostAccess.NONE, false, List.of());
		return List.of(bounded, ownFolder);
	}

	/**
	 * Converts immutable evidence files to the narrowest directory accepted by Claude's {@code --add-dir} option.
	 *
	 * @param evidence the paths of the validated run's completed evidence
	 * @return distinct evidence directories in declaration order
	 */
	static List<Path> evidenceDirectories(List<Path> evidence)
	{
		assert evidence != null;
		Set<Path> directories = new LinkedHashSet<>();
		for (Path item : evidence)
		{
			Path directory = item;
			if (!Files.isDirectory(item))
				directory = item.getParent();
			if (directory == null)
				throw new IllegalArgumentException("Evidence file has no containing directory: " + item);
			directories.add(directory);
		}
		return List.copyOf(directories);
	}

	/**
	 * Watches a Claude Code process for the signs that its sandbox is not confining the session, in its
	 * {@code stream-json} output and its standard error, so that CAT refuses the session rather than letting its
	 * commands run unconfined.
	 * <p>
	 * When the sandbox that the settings require cannot start, Claude Code makes no model request, writes one
	 * {@code result} event whose {@code startup_failure_reason} is {@code sandbox_required_unavailable} and whose
	 * {@code errors} give the reason, and exits. When it runs the session without its sandbox, it writes a
	 * {@code Sandbox disabled:} notice to its standard error, or, if the sandbox is turned off, asks to approve a
	 * command that writes outside the session's working directories, which a {@code system} event of subtype
	 * {@code permission_denied} reports; a sandboxed command is not asked about, because the runner refuses settings
	 * whose denied paths are too many for the sandbox to apply, which make Claude Code ask about every command. Either
	 * of the latter means that the requirement stopped working, so the watch stops the process tree at once. Either
	 * way, the session's next turn is refused with Claude Code's reason.
	 * <p>
	 * The process that {@link #process()} returns is the watched process, which the session reads its output and
	 * standard error from, and the harness process that {@link #guard(HarnessProcess)} returns refuses the session's
	 * turns.
	 */
	public static final class SandboxWatch
	{
		/**
		 * The {@code startup_failure_reason} of the {@code result} event that Claude Code writes when its required
		 * sandbox cannot start.
		 */
		private static final String SANDBOX_UNAVAILABLE = "sandbox_required_unavailable";
		/**
		 * The text that starts Claude Code's reason, in that event's {@code errors}, when its required sandbox cannot
		 * start.
		 */
		private static final String UNAVAILABLE_PREFIX = "Sandbox required but unavailable: ";
		/**
		 * The text that starts Claude Code's advice, at the end of that reason, to let commands run without the
		 * sandbox, which CAT never does.
		 */
		private static final String UNSANDBOXED_ADVICE = " Set sandbox.failIfUnavailable=false";
		/**
		 * The subtype of the {@code system} event that reports a tool use that Claude Code denied.
		 */
		private static final String PERMISSION_DENIED = "permission_denied";
		/**
		 * The text of a denied command's message when Claude Code asked to approve a command because it writes
		 * outside the session's working directories, which it asks only about a command that no sandbox confines.
		 */
		private static final String UNCONFINED_COMMAND = "is outside the working directories for this session";
		/**
		 * The text that starts Claude Code's standard error notice when it runs the session without its sandbox.
		 */
		private static final String DISABLED_NOTICE = "Sandbox disabled: ";
		/**
		 * Where a refused session's user learns what Claude Code's sandbox needs.
		 */
		private static final String SANDBOX_GUIDE = "See the Claude Code sandbox requirements in CAT's installation " +
			"guide";
		/**
		 * The longest line that is checked; the rest of a longer line is ignored.
		 */
		private static final int MAXIMUM_LINE_BYTES = 65_536;
		/**
		 * How long a session whose process ended waits for the rest of the process's output and standard error.
		 */
		private static final Duration OUTPUT_WAIT = Duration.ofSeconds(5);
		private final Process process;
		private final JsonMapper json;
		private final Process watched;
		private final CountDownLatch streamsEnded = new CountDownLatch(2);
		private volatile String refusal;

		/**
		 * Creates a watch.
		 *
		 * @param process a Claude Code process whose output and standard error nothing has read yet
		 * @param json    the JSON mapper
		 * @throws NullPointerException if any of the arguments are null
		 */
		public SandboxWatch(Process process, JsonMapper json)
		{
			requireThat(process, "process").isNotNull();
			requireThat(json, "json").isNotNull();
			this.process = process;
			this.json = json;
			this.watched = new WatchedProcess(process, new ScanningStream(process.getInputStream(), this::checkEvent),
				new ScanningStream(process.getErrorStream(), this::checkError));
		}

		/**
		 * Returns the watched process, which reads the process's output and standard error through the watch.
		 *
		 * @return the process
		 */
		public Process process()
		{
			return watched;
		}

		/**
		 * Returns a harness process that refuses a session once the watch has seen a sign.
		 *
		 * @param session the session's harness process, which reads {@link #process()}
		 * @return the harness process
		 * @throws NullPointerException if {@code session} is null
		 */
		public HarnessProcess guard(HarnessProcess session)
		{
			requireThat(session, "session").isNotNull();
			return new GuardedProcess(session);
		}

		/**
		 * Checks one line of the process's {@code stream-json} output for an event that shows that the sandbox is not
		 * confining the session.
		 *
		 * @param line the line, without its line terminator
		 */
		private void checkEvent(String line)
		{
			if (refusal != null || !line.contains(SANDBOX_UNAVAILABLE) && !line.contains(PERMISSION_DENIED))
				return;
			JsonNode event;
			try
			{
				event = json.readTree(line);
			}
			catch (JacksonException _)
			{
				// The session's reader reports output that is not an event
				return;
			}
			String type = event.path("type").asString("");
			if (type.equals("result") && event.path("startup_failure_reason").asString("").equals(SANDBOX_UNAVAILABLE))
			{
				String reason = event.path("errors").path(0).asString("");
				if (reason.startsWith(UNAVAILABLE_PREFIX))
					reason = reason.substring(UNAVAILABLE_PREFIX.length());
				int advice = reason.indexOf(UNSANDBOXED_ADVICE);
				if (advice >= 0)
					reason = reason.substring(0, advice);
				refusal = "Claude Code cannot start the session's sandbox, which the session requires: " +
					reason.strip() + " " + SANDBOX_GUIDE + ".";
				return;
			}
			String message = event.path("message").asString("");
			if (type.equals("system") && event.path("subtype").asString("").equals(PERMISSION_DENIED) &&
				event.path("tool_name").asString("").equals("Bash") && message.contains(UNCONFINED_COMMAND))
			{
				stop("Claude Code asked to approve a command that its sandbox would confine, so the session's commands " +
					"run without the sandbox, which the session's settings forbid, and CAT stopped it: " + message.strip() +
					" " + SANDBOX_GUIDE + ".");
			}
		}

		/**
		 * Checks one line of the process's standard error for the notice that the session runs without its sandbox.
		 *
		 * @param line the line, without its line terminator
		 */
		private void checkError(String line)
		{
			if (refusal != null)
				return;
			int disabled = line.indexOf(DISABLED_NOTICE);
			if (disabled >= 0)
			{
				stop("Claude Code ran the session without its sandbox, which the session's settings forbid, so CAT " +
					"stopped it: " + line.substring(disabled + DISABLED_NOTICE.length()).strip() + " " + SANDBOX_GUIDE +
					".");
			}
		}

		/**
		 * Stops the process tree, then records a refusal, so that no caller sees the refusal while the process still
		 * runs.
		 *
		 * @param reason the refusal
		 */
		private void stop(String reason)
		{
			process.descendants().forEach(ProcessHandle::destroyForcibly);
			// Stopped through its handle, which leaves the output that was not read yet readable
			process.toHandle().destroyForcibly();
			refusal = reason;
		}

		/**
		 * Returns the refusal that the watch has seen.
		 *
		 * @param processAlive {@code true} if the session's process is still running; otherwise this method first waits
		 *                     a bounded time for the rest of its output and standard error
		 * @return the refusal, or {@code null} if the watch has seen none
		 */
		private String refusal(boolean processAlive)
		{
			if (!processAlive && refusal == null)
			{
				try
				{
					if (!streamsEnded.await(OUTPUT_WAIT.toMillis(), TimeUnit.MILLISECONDS))
						return refusal;
				}
				catch (InterruptedException _)
				{
					Thread.currentThread().interrupt();
				}
			}
			return refusal;
		}

		/**
		 * One stream of the watched process, which checks each line as it is read.
		 */
		private final class ScanningStream extends FilterInputStream
		{
			private final ByteArrayOutputStream line = new ByteArrayOutputStream();
			private final Consumer<String> checker;
			private final AtomicBoolean ended = new AtomicBoolean();

			/**
			 * Creates a stream.
			 *
			 * @param input   the process's stream
			 * @param checker checks each line of the stream
			 */
			ScanningStream(InputStream input, Consumer<String> checker)
			{
				super(input);
				this.checker = checker;
			}

			@Override
			public int read() throws IOException
			{
				int value = super.read();
				if (value < 0)
					ended();
				else
					accept((byte) value);
				return value;
			}

			@Override
			public int read(byte[] buffer, int offset, int length) throws IOException
			{
				int count = super.read(buffer, offset, length);
				if (count < 0)
					ended();
				for (int index = 0; index < count; ++index)
					accept(buffer[offset + index]);
				return count;
			}

			@Override
			public void close() throws IOException
			{
				try
				{
					super.close();
				}
				finally
				{
					ended();
				}
			}

			/**
			 * Adds a byte to the current line, and checks the line when the byte ends it.
			 *
			 * @param value the byte
			 */
			private void accept(byte value)
			{
				if (value == '\n')
				{
					checkLine();
					return;
				}
				if (line.size() < MAXIMUM_LINE_BYTES)
					line.write(value);
			}

			/**
			 * Checks the current line and starts the next one.
			 */
			private void checkLine()
			{
				checker.accept(line.toString(UTF_8));
				line.reset();
			}

			/**
			 * Checks the last line and records that the stream ended.
			 */
			private void ended()
			{
				if (!ended.compareAndSet(false, true))
					return;
				if (line.size() > 0)
					checkLine();
				streamsEnded.countDown();
			}
		}

		/**
		 * A harness process that refuses the session once the watch has seen a sign.
		 */
		private final class GuardedProcess implements HarnessProcess
		{
			private final HarnessProcess session;

			/**
			 * Creates a harness process.
			 *
			 * @param session the session's harness process
			 */
			GuardedProcess(HarnessProcess session)
			{
				this.session = session;
			}

			@Override
			public void prepareTurn()
			{
				session.prepareTurn();
			}

			@Override
			public HarnessProcessResult sendTurn(String request) throws IOException
			{
				return sendTurn(request, _ ->
				{
				});
			}

			@Override
			public HarnessProcessResult sendTurn(String request, HarnessEventListener listener) throws IOException
			{
				return sendTurn(request, listener, TurnMode.STANDARD);
			}

			@Override
			public HarnessProcessResult sendTurn(String request, HarnessEventListener listener, TurnMode mode)
				throws IOException
			{
				requireNoRefusal();
				HarnessProcessResult result;
				try
				{
					result = session.sendTurn(request, listener, mode);
				}
				catch (IOException e)
				{
					String seen = refusal(session.isAlive());
					if (seen == null)
						throw e;
					SessionRefusedException refused = new SessionRefusedException(seen);
					refused.addSuppressed(e);
					throw refused;
				}
				requireNoRefusal();
				return result;
			}

			/**
			 * Refuses the session if the watch has seen a sign.
			 *
			 * @throws SessionRefusedException if the watch has seen a sign
			 */
			private void requireNoRefusal() throws SessionRefusedException
			{
				String seen = refusal(session.isAlive());
				if (seen != null)
					throw new SessionRefusedException(seen);
			}

			@Override
			public void steer(String request) throws IOException
			{
				session.steer(request);
			}

			@Override
			public void interrupt() throws IOException
			{
				session.interrupt();
			}

			@Override
			public Optional<Path> sessionTranscript()
			{
				return session.sessionTranscript();
			}

			@Override
			public Optional<String> harnessSessionId()
			{
				return session.harnessSessionId();
			}

			/**
			 * {@inheritDoc}
			 * <p>
			 * A session whose process ended after a sign counts as alive, so that its next turn reports the refusal
			 * rather than the ended process.
			 */
			@Override
			public boolean isAlive()
			{
				return session.isAlive() || refusal(false) != null;
			}

			@Override
			public void close() throws IOException
			{
				session.close();
			}
		}
	}

	/**
	 * A process whose output and standard error are read through streams other than its own.
	 */
	private static final class WatchedProcess extends Process
	{
		private final Process process;
		private final InputStream output;
		private final InputStream standardError;

		/**
		 * Creates a process.
		 *
		 * @param process       the process
		 * @param output        the stream that its output is read through
		 * @param standardError the stream that its standard error is read through
		 */
		WatchedProcess(Process process, InputStream output, InputStream standardError)
		{
			this.process = process;
			this.output = output;
			this.standardError = standardError;
		}

		@Override
		public OutputStream getOutputStream()
		{
			return process.getOutputStream();
		}

		@Override
		public InputStream getInputStream()
		{
			return output;
		}

		@Override
		public InputStream getErrorStream()
		{
			return standardError;
		}

		@Override
		public int waitFor() throws InterruptedException
		{
			return process.waitFor();
		}

		@Override
		public boolean waitFor(long timeout, TimeUnit unit) throws InterruptedException
		{
			return process.waitFor(timeout, unit);
		}

		@Override
		public int exitValue()
		{
			return process.exitValue();
		}

		@Override
		public void destroy()
		{
			process.destroy();
		}

		@Override
		public Process destroyForcibly()
		{
			process.destroyForcibly();
			return this;
		}

		@Override
		public boolean supportsNormalTermination()
		{
			return process.supportsNormalTermination();
		}

		@Override
		public boolean isAlive()
		{
			return process.isAlive();
		}

		@Override
		public long pid()
		{
			return process.pid();
		}

		@Override
		public CompletableFuture<Process> onExit()
		{
			return process.onExit().thenApply(_ -> this);
		}

		@Override
		public ProcessHandle toHandle()
		{
			return process.toHandle();
		}

		@Override
		public ProcessHandle.Info info()
		{
			return process.info();
		}

		@Override
		public Stream<ProcessHandle> children()
		{
			return process.children();
		}

		@Override
		public Stream<ProcessHandle> descendants()
		{
			return process.descendants();
		}
	}
}
