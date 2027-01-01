package com.holdmyspot.cat.codex.runner;

import static com.holdmyspot.cat.codex.CodexPluginInfo.HARNESS_ID;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static java.nio.file.LinkOption.NOFOLLOW_LINKS;

import com.holdmyspot.cat.codex.installer.CodexIntegration;
import com.holdmyspot.cat.codex.installer.CodexReleaseFacts;
import com.holdmyspot.cat.codex.layout.CodexInstallation;
import com.holdmyspot.cat.codex.layout.CodexSystemFolder;
import com.holdmyspot.cat.codex.optimizer.CodexHookApprovals;
import com.holdmyspot.cat.codex.optimizer.InstalledPlugins;
import com.holdmyspot.cat.codex.runner.CodexSessionSandbox.ReadDenials;
import com.holdmyspot.cat.common.BoundedInput;
import com.holdmyspot.cat.common.ExecutableFiles;
import com.holdmyspot.cat.common.FileReplacer;
import com.holdmyspot.cat.common.HarnessExecutable;
import com.holdmyspot.cat.common.Platform;
import com.holdmyspot.cat.common.PluginInfo;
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
import com.holdmyspot.cat.common.runner.RequestedRunner;
import com.holdmyspot.cat.common.runner.SessionCommandLimits;
import com.holdmyspot.cat.common.runner.SessionRequestAccess;
import com.holdmyspot.cat.common.runner.SetupCommands;
import com.holdmyspot.cat.common.runner.TrialPluginInput;
import com.holdmyspot.cat.common.runner.TurnMode;
import com.holdmyspot.cat.common.runner.login.CodexLoginService;
import com.holdmyspot.cat.common.runner.policy.ChildNeeds;
import com.holdmyspot.cat.common.runner.policy.ChildNeedsReport;
import com.holdmyspot.cat.common.runner.policy.ChildPolicy;
import com.holdmyspot.cat.common.runner.policy.ExtraPermissions;
import com.holdmyspot.cat.common.runner.policy.ParentPolicy;
import com.holdmyspot.cat.common.runner.policy.ParentWrites;
import com.holdmyspot.cat.common.runner.policy.RealPaths;
import com.holdmyspot.cat.common.runner.policy.PolicyRefusal;
import com.holdmyspot.cat.common.runner.policy.SessionRefusedException;

import java.io.IOException;
import java.io.PrintWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Map.Entry;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.StringJoiner;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.Consumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Creates an isolated Codex configuration and starts one persistent Codex CLI process, optionally with CAT.
 */
public final class CodexRunner
{
	/**
	 * The variable that names the Codex home, which holds Codex's login, configuration and state.
	 */
	private static final String CODEX_HOME = "CODEX_HOME";
	/**
	 * The variable in which Codex names the thread whose tool shell runs a command.
	 */
	private static final String THREAD_ID = "CODEX_THREAD_ID";
	/**
	 * The path of a Codex plugin's manifest, relative to the plugin directory.
	 */
	static final Path MANIFEST = Path.of(".codex-plugin/plugin.json");
	/**
	 * The check of a launch's artifact that requires a complete Codex plugin of the version of the CAT that runs the
	 * check, with a usable runtime.
	 */
	static final ArtifactCheck INSTALLED_PLUGIN_CHECK = artifact -> HarnessArtifact.validate(artifact, MANIFEST);
	/**
	 * CAT as Codex identifies an installed plugin: its name and its marketplace's.
	 */
	private static final String CAT_PLUGIN_ID = CodexMarketplace.CAT + "@" + CodexMarketplace.CAT;
	/**
	 * The text of Codex's failure to start a thread when bubblewrap cannot set up the sandbox's loopback interface.
	 */
	private static final String SANDBOX_LOOPBACK_FAILURE = "bwrap: loopback: Failed RTM_NEWADDR";
	private static final String SANDBOX_UID_MAP_FAILURE = "bwrap: setting up uid map: Permission denied";
	/**
	 * The file in a session's Codex rules folder that refuses {@code codex login} and {@code codex logout}.
	 */
	private static final String LOGIN_RULES = "cat-nested-login.rules";
	private static final int MAXIMUM_COMMAND_OUTPUT_BYTES = 1_048_576;
	/**
	 * The longest name, without its suffix, of the files that keep a Codex command's output. A file system limits one
	 * name to 255 bytes, and the nested session first writes each file under a temporary name that adds about 30 to
	 * this one. A longer name is shortened.
	 */
	private static final int MAXIMUM_OUTPUT_NAME_LENGTH = 100;
	/**
	 * The hexadecimal digits of the digest of a command's arguments that a shortened name of an output file holds, which
	 * keeps the few commands of one session apart.
	 */
	private static final int OUTPUT_NAME_DIGEST_LENGTH = 16;
	/**
	 * The most bytes of a nested session's configuration that a move from the earlier layout rewrites.
	 */
	private static final int MAXIMUM_CONFIGURATION_BYTES = 1_048_576;
	/**
	 * The name of Codex's configuration file in its folder.
	 */
	private static final String CONFIGURATION = "config.toml";
	/**
	 * The folder of a nested session's home that receives its Codex files from the earlier layout before it becomes
	 * the home's Codex folder.
	 */
	private static final String EARLIER_LAYOUT_STAGING = ".codex-moving";
	private final Waiting waiting;
	private final ArtifactCheck artifactCheck;
	private final Platform platform;
	private final PrintWriter notices;

	/**
	 * Creates a Codex artifact runner. Each nested session obtains executable-file services from its owned scope.
	 *
	 * @param waiting how each nested session waits between the attempts of a retried operation
	 * @param notices receives what a launch tells the person who started it about a session that starts
	 * @throws NullPointerException if any of the arguments are null
	 */
	public CodexRunner(Waiting waiting, PrintWriter notices)
	{
		this(waiting, INSTALLED_PLUGIN_CHECK, notices);
	}

	/**
	 * Creates a Codex artifact runner that checks the artifact of each launch with a check of its own, for a caller
	 * that has no installed CAT plugin to check, such as a test of the runner's effect on the folders that a launch
	 * names.
	 *
	 * @param waiting       how each nested session waits between the attempts of a retried operation
	 * @param artifactCheck checks the artifact that a launch names
	 * @param notices       receives what a launch tells the person who started it about a session that starts
	 * @throws NullPointerException if any of the arguments are null
	 */
	public CodexRunner(Waiting waiting, ArtifactCheck artifactCheck, PrintWriter notices)
	{
		this(waiting, artifactCheck, Platform.current(), notices);
	}

	/**
	 * Creates a Codex artifact runner that starts sessions as it would on a platform that the caller names, so that a
	 * caller such as a test can check which launches the runner refuses there. A launch that the runner does not refuse
	 * must name the platform that this machine runs.
	 *
	 * @param waiting       how each nested session waits between the attempts of a retried operation
	 * @param artifactCheck checks the artifact that a launch names
	 * @param platform      the platform that decides how each session's sandbox is set up
	 * @param notices       receives what a launch tells the person who started it about a session that starts
	 * @throws NullPointerException if any of the arguments are null
	 */
	public CodexRunner(Waiting waiting, ArtifactCheck artifactCheck, Platform platform, PrintWriter notices)
	{
		requireThat(waiting, "waiting").isNotNull();
		requireThat(artifactCheck, "artifactCheck").isNotNull();
		requireThat(platform, "platform").isNotNull();
		requireThat(notices, "notices").isNotNull();
		this.waiting = waiting;
		this.artifactCheck = artifactCheck;
		this.platform = platform;
		this.notices = notices;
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
	 * Starts a runner whose validator may read, but not modify, the completed evidence of the run that it validates.
	 *
	 * @param artifact the complete Codex artifact that the session installs as CAT and whose launcher the session
	 *   requests sessions through
	 * @param project the validator project
	 * @param workspace the optional directory whose files are copied into the project on top of {@code project}
	 * @param trialPlugins the trial plugins, each installed into the isolated home from the marketplace that bears its
	 *   manifest's name, beside CAT when {@code installCat} is set, with the user's approvals of its hooks
	 * @param manager the nested-session manager
	 * @param executable the Codex executable
	 * @param environment the scrubbed isolated environment
	 * @param model the Codex model name
	 * @param effort the reasoning effort of each turn
	 * @param installCat whether CAT is installed in the isolated home
	 * @param agent the optional direct CAT agent definition, whose model and effort replace {@code model} and
	 *   {@code effort}
	 * @param readOnlyEvidence the completed evidence files and directories that the session may read but not change
	 * @param deniedReads the existing files and directories that the session must not read, besides the records of
	 *   its own nested session
	 * @param toolOutputTokenLimit the most tokens of each tool output that the session keeps, or {@code 0} for
	 *   Codex's default
	 * @param sessionTranscripts whether the nested session copies its threads' rollouts into its session transcripts
	 *   directory when the session closes. Codex keeps every thread in the nested session's home either way, so that the
	 *   nested session's harness session can continue after its runner ends
	 * @param sessionRequests how many sessions the session may request over its nested session, or {@code 0} if it may
	 *   request none
	 * @param bound the policy that bounds the session's sandbox: the session gets its session folder, the dependency
	 *   caches and its model host only within it. The session runs in its sandbox type: without a sandbox if the bound
	 *   has none, otherwise, on Windows, in the Windows sandbox implementation that the bound's selection names
	 * @param policyListener receives the session's sandbox policy before its Codex process starts
	 * @param extraPermissions the writes and hosts that the session's commands need beyond what Codex needs
	 * @param resumedSession the thread that the nested session of {@code manager}'s slot records and that the runner
	 *   continues, or {@code null} to start a thread in a new nested session. A resumed nested session keeps its project
	 *   and its installed plugins, and its thread keeps the developer instructions and agent contract that its start gave
	 *   it, but runs under {@code model} and {@code effort} and the sandbox that {@code bound} allows now.
	 * @param login the opened login that the session takes from its launch's source home. The session's Codex folder,
	 *   {@code .codex} in the nested session's home, receives its settings, its key file, which the session's commands
	 *   may not read and which is removed when the app-server ends or the launch fails, and the rules that refuse
	 *   {@code codex login} and {@code codex logout} to the session's commands. The login ends when the app-server
	 *   ends.
	 * @return the live owned Codex run session
	 * @throws SessionRefusedException if the session's sandbox would be wider than its policy or cannot confine it,
	 *                                 or on Windows would run in no sandbox implementation that the bound's
	 *                                 selection or the machine-wide configuration names, or would run in the one that
	 *                                 cannot deny a read while the asking session's own policy denies one. Under a
	 *                                 sandboxed session above the launch, also if
	 *                                 {@code executable} is not an absolute path and that session's commands may have
	 *                                 changed the file that it names, or the search of the {@code PATH} of
	 *                                 {@code environment} finds no file by an absolute path
	 * @throws IOException             if validation, copying, or process startup fails
	 */
	LiveNestedSession start(Path artifact, Path project, Path workspace, List<TrialPluginInput> trialPlugins,
		NestedSessionManager manager, String executable, Map<String, String> environment, String model, String effort,
		boolean installCat, CodexAgentDefinition agent, List<Path> readOnlyEvidence, List<Path> deniedReads,
		int toolOutputTokenLimit, boolean sessionTranscripts, int sessionRequests, ChildPolicy bound,
		Consumer<ChildPolicy> policyListener, ExtraPermissions extraPermissions,
		String resumedSession, CodexSessionLogin login) throws IOException
	{
		return start(artifact, project, workspace, trialPlugins, manager, executable, environment, model, effort,
			installCat, agent, readOnlyEvidence, deniedReads, toolOutputTokenLimit, sessionTranscripts, sessionRequests,
			bound, policyListener, extraPermissions, resumedSession, login, false);
	}

	/**
	 * Starts a session as the overload without {@code readOnlyLinks} does, and holds every file or directory that the
	 * project's links lead to outside it read-only when {@code readOnlyLinks} is {@code true}. Without it, the session
	 * reaches each such target as {@code bound} lets its commands: it writes the target where {@code bound} lets them
	 * write it, and reads and never writes it elsewhere.
	 *
	 * @param artifact the complete Codex artifact that the session installs as CAT
	 * @param project the project
	 * @param workspace the optional directory whose files are copied into the project on top of {@code project}
	 * @param trialPlugins the trial plugins
	 * @param manager the nested-session manager
	 * @param executable the Codex executable
	 * @param environment the isolated environment
	 * @param model the requested model
	 * @param effort the requested reasoning effort
	 * @param installCat whether CAT is installed
	 * @param agent the optional CAT agent selected for the session
	 * @param readOnlyEvidence the completed evidence that the session may read but not change
	 * @param deniedReads the files and directories that the session must not read
	 * @param toolOutputTokenLimit the session's tool output token limit
	 * @param sessionTranscripts whether the nested session copies the session's transcripts
	 * @param sessionRequests how many sessions the session may request
	 * @param bound the policy that bounds the session's sandbox
	 * @param policyListener receives the session's sandbox policy before its Codex process starts
	 * @param extraPermissions the writes and hosts that the session's commands need beyond what Codex needs
	 * @param resumedSession the thread that the runner continues, or {@code null} to start a new one
	 * @param login the opened login that the session takes from its launch's source home
	 * @param readOnlyLinks whether every target of the project's links outside it is read-only for the session
	 * @return the live owned Codex run session
	 * @throws SessionRefusedException as the overload without {@code readOnlyLinks} does
	 * @throws IOException             if validation, copying, or process startup fails
	 */
	LiveNestedSession start(Path artifact, Path project, Path workspace, List<TrialPluginInput> trialPlugins,
		NestedSessionManager manager, String executable, Map<String, String> environment, String model, String effort,
		boolean installCat, CodexAgentDefinition agent, List<Path> readOnlyEvidence, List<Path> deniedReads,
		int toolOutputTokenLimit, boolean sessionTranscripts, int sessionRequests, ChildPolicy bound,
		Consumer<ChildPolicy> policyListener, ExtraPermissions extraPermissions,
		String resumedSession, CodexSessionLogin login, boolean readOnlyLinks) throws IOException
	{
		return start(artifact, project, workspace, trialPlugins, manager, executable, environment, model, effort,
			installCat, agent, readOnlyEvidence, deniedReads, toolOutputTokenLimit, sessionTranscripts, sessionRequests,
			bound, policyListener, extraPermissions, resumedSession, login, readOnlyLinks, null);
	}

	/**
	 * Starts a session without a stub directory, as the overload with {@code stubDirectory} does when it is
	 * {@code null}.
	 *
	 * @param artifact the complete Codex artifact that the session installs as CAT
	 * @param project the project
	 * @param workspace the optional directory whose files are copied into the project on top of {@code project}
	 * @param trialPlugins the trial plugins
	 * @param manager the nested-session manager
	 * @param executable the Codex executable
	 * @param environment the isolated environment
	 * @param model the requested model
	 * @param effort the requested reasoning effort
	 * @param installCat whether CAT is installed
	 * @param agent the optional CAT agent selected for the session
	 * @param readOnlyEvidence the completed evidence that the session may read but not change
	 * @param deniedReads the files and directories that the session must not read
	 * @param toolOutputTokenLimit the session's tool output token limit
	 * @param sessionTranscripts whether the nested session copies the session's transcripts
	 * @param sessionRequests how many sessions the session may request
	 * @param bound the policy that bounds the session's sandbox
	 * @param policyListener receives the session's sandbox policy before its Codex process starts
	 * @param extraPermissions the writes and hosts that the session's commands need beyond what Codex needs
	 * @param resumedSession the thread that the runner continues, or {@code null} to start a new one
	 * @param login the opened login that the session takes from its launch's source home
	 * @param readOnlyLinks whether every target of the project's links outside it is read-only for the session
	 * @param harnessHome the absolute folder that is the session's Codex home, or {@code null} for the nested session's
	 *   own
	 * @return the live owned Codex run session
	 * @throws SessionRefusedException as the overload without {@code readOnlyLinks} does
	 * @throws IOException             if validation, copying, or process startup fails
	 */
	public LiveNestedSession start(Path artifact, Path project, Path workspace, List<TrialPluginInput> trialPlugins,
		NestedSessionManager manager, String executable, Map<String, String> environment, String model, String effort,
		boolean installCat, CodexAgentDefinition agent, List<Path> readOnlyEvidence, List<Path> deniedReads,
		int toolOutputTokenLimit, boolean sessionTranscripts, int sessionRequests, ChildPolicy bound,
		Consumer<ChildPolicy> policyListener, ExtraPermissions extraPermissions,
		String resumedSession, CodexSessionLogin login, boolean readOnlyLinks, Path harnessHome) throws IOException
	{
		return start(artifact, project, workspace, trialPlugins, manager, executable, environment, model, effort,
			installCat, agent, readOnlyEvidence, deniedReads, toolOutputTokenLimit, sessionTranscripts, sessionRequests,
			bound, policyListener, extraPermissions, resumedSession, login, readOnlyLinks, harnessHome, null);
	}

	/**
	 * Starts a session as the overload without {@code harnessHome} does, in a harness home of the caller's choice when
	 * {@code harnessHome} is not null. The session's Codex then uses that folder as its Codex home, so that it
	 * reads the folder's login, configuration, rules, hooks and plugins as the user's own Codex does. The runner writes
	 * nothing into the folder and removes, moves or empties nothing in it: it keeps its own files, including the files
	 * that it writes for the login that it opens, in the nested session's own {@code .codex} folder, and gives the
	 * session's Codex the settings that it would write into a configuration through {@code -c} options on the
	 * app-server's command line. The session's commands keep the nested session's home as their home folder.
	 * <p>
	 * The runner cannot install CAT, trial plugins or an agent into a folder that it does not write, so it refuses those
	 * with a harness home. The tool output limit reaches the session's Codex as a {@code -c} setting and CAT's read part
	 * as a variable of the session's commands.
	 *
	 * @param artifact the complete Codex artifact that the session installs as CAT
	 * @param project the project
	 * @param workspace the optional directory whose files are copied into the project on top of {@code project}
	 * @param trialPlugins the trial plugins
	 * @param manager the nested-session manager
	 * @param executable the Codex executable
	 * @param environment the isolated environment
	 * @param model the requested model
	 * @param effort the requested reasoning effort
	 * @param installCat whether CAT is installed
	 * @param agent the optional CAT agent selected for the session
	 * @param readOnlyEvidence the completed evidence that the session may read but not change
	 * @param deniedReads the files and directories that the session must not read
	 * @param toolOutputTokenLimit the session's tool output token limit
	 * @param sessionTranscripts whether the nested session copies the session's transcripts
	 * @param sessionRequests how many sessions the session may request
	 * @param bound the policy that bounds the session's sandbox
	 * @param policyListener receives the session's sandbox policy before its Codex process starts
	 * @param extraPermissions the writes and hosts that the session's commands need beyond what Codex needs
	 * @param resumedSession the thread that the runner continues, or {@code null} to start a new one
	 * @param login the opened login that the session takes from its launch's source home
	 * @param readOnlyLinks whether every target of the project's links outside it is read-only for the session
	 * @param harnessHome the absolute folder that is the session's Codex home, or {@code null} for the nested session's
	 *   own
	 * @param stubDirectory the directory of {@code workspace}, relative to its root and written with {@code /}, whose
	 *   programs the session's commands find before the same-named programs of the rest of the command search path, or
	 *   {@code null} to leave the command search path as it is
	 * @return the live owned Codex run session
	 * @throws IllegalArgumentException if {@code stubDirectory} is not a valid relative path
	 * @throws SessionRefusedException as the overload without {@code harnessHome} does, or if a harness home comes with
	 *   a setting that the runner can pass only through a file in the folder
	 * @throws IOException             if validation, copying, or process startup fails, or if {@code stubDirectory} names
	 *   no directory of the workspace copy that lies inside it
	 */
	public LiveNestedSession start(Path artifact, Path project, Path workspace, List<TrialPluginInput> trialPlugins,
		NestedSessionManager manager, String executable, Map<String, String> environment, String model, String effort,
		boolean installCat, CodexAgentDefinition agent, List<Path> readOnlyEvidence, List<Path> deniedReads,
		int toolOutputTokenLimit, boolean sessionTranscripts, int sessionRequests, ChildPolicy bound,
		Consumer<ChildPolicy> policyListener, ExtraPermissions extraPermissions,
		String resumedSession, CodexSessionLogin login, boolean readOnlyLinks, Path harnessHome, String stubDirectory)
		throws IOException
	{
		return start(artifact, project, workspace, trialPlugins, manager, executable, environment, model, effort,
			installCat, agent, readOnlyEvidence, deniedReads, toolOutputTokenLimit, sessionTranscripts, sessionRequests,
			bound, policyListener, extraPermissions, resumedSession, login, readOnlyLinks, harnessHome, stubDirectory, null,
			CatDenials.NONE);
	}

	/**
	 * Starts a session as the overload without {@code answerSchema} does, whose turns' final answers Codex holds to a
	 * JSON schema.
	 *
	 * @param artifact             the complete Codex artifact that the session installs as CAT
	 * @param project              the project
	 * @param workspace            the optional directory whose files are copied into the project on top of
	 *   {@code project}
	 * @param trialPlugins         the trial plugins
	 * @param manager              the nested-session manager
	 * @param executable           the Codex executable
	 * @param environment          the isolated environment
	 * @param model                the requested model
	 * @param effort               the requested reasoning effort
	 * @param installCat           whether CAT is installed
	 * @param agent                the optional CAT agent selected for the session
	 * @param readOnlyEvidence     the completed evidence that the session may read but not change
	 * @param deniedReads          the files and directories that the session must not read
	 * @param toolOutputTokenLimit the session's tool output token limit
	 * @param sessionTranscripts   whether the nested session copies the session's transcripts
	 * @param sessionRequests      how many sessions the session may request
	 * @param bound                the policy that bounds the session's sandbox
	 * @param policyListener       receives the session's sandbox policy before its Codex process starts
	 * @param extraPermissions     the writes and hosts that the session's commands need beyond what Codex needs
	 * @param resumedSession       the thread that the runner continues, or {@code null} to start a new one
	 * @param login                the opened login that the session takes from its launch's source home
	 * @param readOnlyLinks        whether every target of the project's links outside it is read-only for the session
	 * @param harnessHome          the absolute folder that is the session's Codex home, or {@code null} for the nested
	 *   session's own
	 * @param stubDirectory        the directory of {@code workspace}, relative to its root and written with {@code /},
	 *   whose programs the session's commands find first, or {@code null} to leave the command search path as it is
	 * @param answerSchema         the JSON schema that Codex holds each turn's final answer to, as compact JSON text, or
	 *   {@code null} if the answers follow no schema
	 * @param catDenials           the entries of {@code deniedReads} that only CAT's own options name, such as the
	 *   results folder of a campaign; the session still reads its evidence there, unless a launch denial covers it
	 * @return the live owned Codex run session
	 * @throws IllegalArgumentException if {@code stubDirectory} is not a valid relative path
	 * @throws SessionRefusedException  as the overload without {@code answerSchema} does, or if
	 *   {@code extraPermissions} lets the session write inside a path that its launch denies it reading
	 * @throws IOException              as the overload without {@code answerSchema} does
	 */
	@SuppressWarnings("PMD.CloseResource")
	public LiveNestedSession start(Path artifact, Path project, Path workspace, List<TrialPluginInput> trialPlugins,
		NestedSessionManager manager, String executable, Map<String, String> environment, String model, String effort,
		boolean installCat, CodexAgentDefinition agent, List<Path> readOnlyEvidence, List<Path> deniedReads,
		int toolOutputTokenLimit, boolean sessionTranscripts, int sessionRequests, ChildPolicy bound,
		Consumer<ChildPolicy> policyListener, ExtraPermissions extraPermissions,
		String resumedSession, CodexSessionLogin login, boolean readOnlyLinks, Path harnessHome, String stubDirectory,
		String answerSchema, CatDenials catDenials) throws IOException
	{
		requireThat(catDenials, "catDenials").isNotNull();
		requireThat(artifact, "artifact").isNotNull();
		requireThat(project, "project").isNotNull();
		requireThat(trialPlugins, "trialPlugins").isNotNull();
		requireThat(manager, "manager").isNotNull();
		requireThat(executable, "executable").isNotBlank();
		requireThat(environment, "environment").isNotNull();
		requireThat(model, "model").isNotBlank();
		requireThat(effort, "effort").isNotBlank();
		requireThat(toolOutputTokenLimit, "toolOutputTokenLimit").isNotNegative();
		requireThat(sessionRequests, "sessionRequests").isNotNegative();
		requireThat(bound, "bound").isNotNull();
		requireThat(policyListener, "policyListener").isNotNull();
		requireThat(extraPermissions, "extraPermissions").isNotNull();
		requireThat(login, "login").isNotNull();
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
		requireHarnessHomeCompatible(harnessHome, installCat, trialPlugins, agent);
		artifact = artifactCheck.check(artifact);
		executable = checkedExecutable(executable, environment, bound);
		// The session's copies leave out what the launch denies it reading. The login's own files that no --deny-read
		// names are left to removeProjectCopies, which keeps a key that the token command reads by a relative path. Git
		// data can still record such a file, so one inside a source folder makes the copies leave Git data out
		List<Path> namedReads = catDenials.findNamed(deniedReads);
		manager.requireSourcesNotDenied(project, workspace, namedReads);
		Set<Path> copiedLoginFiles = new HashSet<>(login.secretFiles());
		copiedLoginFiles.addAll(login.folderLoginFiles());
		namedReads.forEach(copiedLoginFiles::remove);
		// The copies never hold a login file that the requesting session's launch denies, as they hold no named path
		catDenials.requesterLoginFiles().forEach(copiedLoginFiles::remove);
		List<Path> leftOut = new ArrayList<>(deniedReads);
		leftOut.removeAll(copiedLoginFiles);
		// CAT denies the session only the login files that exist
		List<Path> deniedLoginFiles = copiedLoginFiles.stream().filter(file -> Files.exists(file, NOFOLLOW_LINKS)).
			toList();
		boolean deniesReading = LaunchDenials.deniesReading(deniedReads, catDenials, bound.asParentPolicy());
		// Codex's unelevated Windows implementation cannot deny a read and refuses a configuration that denies one, so a
		// launch that it would run without the asking session's read denials is refused before a session is created or
		// resumed. Its elevated implementation fails the session's commands when a folder that holds their working folder
		// is denied
		CodexSystemFolder system = CodexSystemFolder.ofThisMachine(environment);
		ReadDenials denials = CodexSessionSandbox.launchReadDenials(platform, bound, system);
		boolean enforcesReads = bound.sandboxed() && denials != ReadDenials.NONE;
		// The session's repository can hold any login file, also one that the caller names, so a resume searches it for
		// those that the start did not deny
		List<Path> loginDenials = new ArrayList<>(login.secretFiles());
		loginDenials.addAll(login.folderLoginFiles());
		loginDenials.addAll(catDenials.loginFiles());
		loginDenials.addAll(catDenials.requesterLoginFiles());
		NestedSession nestedSession;
		boolean resumes = resumedSession != null;
		if (resumes)
		{
			nestedSession = manager.resume(HARNESS_ID, resumedSession, deniesReading, session ->
			{
				manager.requireDeniedNotCopied(session, project, workspace, leftOut, namedReads, deniedLoginFiles);
				LaunchDenials resumeDenials = LaunchDenials.of(deniedReads, catDenials, bound.asParentPolicy(),
					session.directory().toAbsolutePath());
				List<Path> opened = resumeDenials.findOpened(session.directory(), readOnlyEvidence, List.of());
				manager.requireNewPolicyReadsNotCopied(session, project, workspace, resumeDenials, opened, enforcesReads);
				manager.requireDeniedNotInRepository(session, project, workspace, namedReads, loginDenials,
					catDenials, opened, resumeDenials, enforcesReads, environment,
					ExecutableFiles.retrying(waiting));
			});
		}
		else
			nestedSession = manager.create(HARNESS_ID);
		NestedSessionLock lock = null;
		Path isolatedHome = nestedSession.directory().resolve("home");
		// The runner's own files stay in this folder, which the session's Codex uses as its home unless a harness home
		// replaces it. Everything below that writes, replaces or removes a file in a Codex folder takes this one
		Path codexFolder = isolatedHome.resolve(CodexAuthentication.FOLDER);
		Path codexHome = codexFolder;
		if (harnessHome != null)
			codexHome = harnessHome;
		AbstractHarnessRunnerScope scope = new MainHarnessRunnerScope(environment, waiting);
		ExecutableFiles executables = scope.executableFiles();
		try
		{
			List<Path> sourceFolders = Stream.of(project, workspace).filter(Objects::nonNull).toList();
			// A resumed nested session keeps the project that its start copied, as its thread left it
			if (!resumes)
			{
				CopyDenials copyDenials = manager.findCopyDenials(project, workspace, leftOut, namedReads,
					deniedLoginFiles, deniesReading);
				manager.copyProject(project, nestedSession, copyDenials);
				if (workspace != null)
					manager.copyWorkspace(workspace, nestedSession, bound.asParentPolicy(), readOnlyLinks, copyDenials);
			}
			// The session takes its login from the source home or the harness home, so its project needs no copy of that
			// home's login files, and a resume removes a copy that an earlier launch left. The token command reads a key
			// that it names only by an absolute path where the path leads, so a new project needs no copy of it either
			List<Path> filesNeedingNoCopy = new ArrayList<>(login.folderLoginFiles());
			if (!resumes)
				filesNeedingNoCopy.addAll(login.absoluteKeys());
			List<Path> removedCopies = manager.removeProjectCopies(nestedSession, sourceFolders, filesNeedingNoCopy,
				List.of());
			if (!resumes)
				manager.snapshotProject(nestedSession);
			Path worktree = nestedSession.directory().resolve("project");
			// The project and the workspace can hold files with the login's secrets, and the session must read no copy
			// of one. A file that can hold a login need not be among the login's secret files, so a copy of one that
			// stays, such as a link that leads out of the project, is denied too
			List<Path> secretFiles = new ArrayList<>(login.secretFiles());
			secretFiles.addAll(login.folderLoginFiles());
			List<Path> secretCopies = manager.findProjectCopies(nestedSession, sourceFolders, secretFiles);
			if (!resumes)
			{
				manager.recordRemovedAtStart(nestedSession, removedCopies);
				HarnessProjectRepository.initialize(project, worktree, nestedSession.directory(), environment, executables,
					stubDirectory, secretCopies);
			}
			// A nested session that an earlier runner started keeps its Codex files directly in its home
			if (resumes && harnessHome == null)
				moveEarlierLayout(isolatedHome);
			Files.createDirectories(codexFolder);
			// A harness home holds the user's own Codex files, which the app-server reads from there
			Path temporaryDirectory = Files.createDirectories(isolatedHome.resolve("tmp"));
			Path hostHome = CodexInstallation.resolveHome(environment);
			// Written before the sandbox is computed, which denies the session's commands only the files that exist.
			// A launch of an earlier version copied the source's login into the session's Codex folder
			Files.deleteIfExists(codexFolder.resolve(CodexAuthentication.LOGIN));
			login.writeKeyFile(codexFolder);
			writeLoginRules(codexFolder);
			Path isolatedConfiguration = configuration(codexFolder);
			HarnessDependencyCaches caches = HarnessDependencyCache.verify(environment);
			// A session reads what it may write, so no write of the launch's reaches into what it is denied reading
			if (enforcesReads)
			{
				LaunchDenials launchDenials = LaunchDenials.of(deniedReads, catDenials, bound.asParentPolicy(),
					nestedSession.directory().toAbsolutePath());
				launchDenials.requireWritesOutside(extraPermissions.writes());
				caches = new HarnessDependencyCaches(launchDenials.uncovered(caches.directories()), caches.environment());
			}
			SessionRequestAccess.Shell shell = SessionRequestAccess.Shell.POSIX;
			if (platform.isWindows())
				shell = SessionRequestAccess.Shell.POWERSHELL;
			SessionRequestAccess requestAccess = SessionRequestAccess.allowing(nestedSession, artifact, sessionRequests,
				platform, shell).orElse(null);
			// A runner that a Codex thread starts gives the session the multi-agent state that the thread runs with
			CodexParentMultiAgentState parentState = CodexParentMultiAgentState.read(scope.json(), hostHome,
				environment.get(THREAD_ID));
			// The session's commands may reach only the host that its own Codex sends model requests to
			Set<String> modelHosts = login.modelHosts();
			// The workspace copy holds the stub directory, in a resumed nested session as the session left it
			Path stubPath = null;
			// What the launch itself hides from the session, beside what its caller denies: also the copies that an earlier
			// launch of a resumed session found, such as one of a key that has since been removed
			List<Path> hiddenFiles = new ArrayList<>(manager.recordHiddenFiles(nestedSession, secretCopies));
			// The sandbox denies the login's own files, and a link of the project that leads to one would grant it again
			for (Path file : secretFiles)
			{
				if (Files.exists(file))
					hiddenFiles.add(file);
			}
			if (stubDirectory != null)
			{
				stubPath = stubDirectory(nestedSession.directory().resolve("project"), stubDirectory);
				// The names come from the workspace, because a resumed session may have changed its copy. On Linux Codex
				// starts each sandboxed command through its own program inside the sandbox
				hiddenFiles.addAll(StubbedPrograms.find(stubDirectory(workspace, stubDirectory), HARNESS_ID, executable, true,
					platform, environment));
			}
			// The session writes each file or directory that its project's links lead to outside it, as its caller may,
			// and only reads the others, which are all of them when the launch asks for it. A link opens nothing that the
			// launch hides or that the parent is denied reading, and no file or directory that the caller denies reading
			// A session whose start recorded no grant, such as one that an earlier version started, gets none
			if (resumes)
				LinkGrantRecord.retainFirstGranted(nestedSession.directory(), List.of());
			List<Path> linkTargets = grantedLinkTargets(manager, nestedSession, deniedReads, catDenials, hiddenFiles,
				platform, environment, requestAccess, bound.asParentPolicy(), harnessHome);
			// Before Codex reads anything, so that a later resume knows what this launch let the session read
			List<Path> launchReads = new ArrayList<>(namedReads);
			launchReads.addAll(loginDenials);
			LaunchDenials recordedDenials = LaunchDenials.of(deniedReads, catDenials, bound.asParentPolicy(),
				nestedSession.directory().toAbsolutePath());
			launchReads.addAll(recordedDenials.findPolicyReads());
			List<Path> opened = recordedDenials.findOpened(nestedSession.directory(), readOnlyEvidence, linkTargets);
			List<Path> reallowed = recordedDenials.findReallowedReads();
			// Codex's sandbox denies only a file that exists
			List<Path> catHidden = catDenials.paths().stream().filter(file -> Files.exists(file, NOFOLLOW_LINKS)).toList();
			if (resumes)
			{
				manager.narrowRecordedDenials(nestedSession, List.of(), launchReads, catHidden, opened, reallowed,
					enforcesReads);
			}
			else
			{
				manager.recordDeniedAtStart(nestedSession, List.of(), launchReads, catHidden, opened, reallowed,
					enforcesReads);
			}
			List<Path> writableTargets = new ArrayList<>();
			List<Path> readOnlyTargets = new ArrayList<>();
			for (Path linkTarget : linkTargets)
			{
				if (!readOnlyLinks && bound.asParentPolicy().mayWrite(linkTarget))
					writableTargets.add(linkTarget);
				else
					readOnlyTargets.add(linkTarget);
			}
			List<Path> sessionWrites = new ArrayList<>(extraPermissions.writes());
			sessionWrites.addAll(writableTargets);
			ExtraPermissions sessionPermissions = new ExtraPermissions(sessionWrites, extraPermissions.hosts());
			ChildPolicy policy = sessionPolicy(bound.asParentPolicy(),
				new ChildNeeds(nestedSession.directory().toAbsolutePath(), caches.directories(), List.of(),
					modelHosts).with(sessionPermissions), requestAccess, codexFolder);
			// The session gets its parent's type of sandbox
			policy = policy.inheriting(bound);
			// Codex receives a write denial as a grant to read the path, so a target that the session is not granted takes
			// none where Codex denies reads: denying the read also denies the write
			if (denials == ReadDenials.NONE)
			{
				for (Path linkTarget : NestedSessionManager.outsideLinkTargets(worktree))
				{
					boolean readOnly = readOnlyLinks || !bound.asParentPolicy().mayWrite(linkTarget);
					if (readOnly && !linkTargets.contains(linkTarget))
						readOnlyTargets.add(linkTarget);
				}
			}
			policy = policy.denyingWrites(readOnlyTargets);
			// The login service runs the source's token command outside every sandbox, also while the session runs
			login.requireUnchangeableBy(policy.asParentPolicy());
			if (denials == ReadDenials.NONE)
				policy = policy.withoutReadDenials();
			// It bounds the sessions that this one requests, and decides what CAT reads for this one
			ChildPolicy reportedPolicy = withLaunchReadDenials(policy, denials, nestedSession, readOnlyEvidence,
				deniedReads, catDenials, hiddenFiles, linkTargets, platform, environment, requestAccess, harnessHome);
			// A harness home holds the plugins and hooks that the user installed, and the session uses them
			boolean pluginsInstalled = installCat || !trialPlugins.isEmpty() || harnessHome != null;
			// A Codex that npm installed starts as its native program, also inside the bubblewrap around the app-server,
			// whose command names the program itself
			HarnessExecutable codex = HarnessExecutable.find(executable, platform, environment);
			String program = sessionProgram(executable, codex, stubDirectory != null);
			List<String> appServer = appServerCommand(program, pluginsInstalled);
			FileReplacer replacer = FileReplacer.retrying(waiting);
			// An interrupted resume must leave the installed plugin and trust records available for another attempt.
			Path stagedConfiguration;
			if (harnessHome == null)
				stagedConfiguration = Files.createTempFile(codexFolder, ".config-", ".toml");
			else
				stagedConfiguration = Files.createTempFile(temporaryDirectory, ".config-", ".toml");
			SessionSandbox sandbox;
			List<String> overrides = List.of();
			try
			{
				Path retainedConfiguration = null;
				if (resumes && harnessHome == null)
					retainedConfiguration = isolatedConfiguration;
				CodexConnectionConfiguration.copy(configuration(hostHome), stagedConfiguration, isolatedHome,
					login.settings(codexFolder), worktree, caches, temporaryDirectory, toolOutputTokenLimit,
					requestAccess, platform, parentState, policy, sessionPermissions, retainedConfiguration,
					harnessHome);
				if (policy.sandboxed())
				{
					CodexConnectionConfiguration.requireNarrowingLayers(system, policy);
					if (platform.isWindows())
						CodexSessionSandbox.requireSelectedImplementation(stagedConfiguration, system);
					policyListener.accept(reportedPolicy);
					sandbox = sessionSandbox(stagedConfiguration, manager, nestedSession, readOnlyEvidence, deniedReads,
						catDenials, hiddenFiles, platform, environment, requestAccess, appServer, policy, denials,
						harnessHome);
				}
				else
				{
					// Codex has no sandbox for a session whose parent runs without one
					policyListener.accept(reportedPolicy);
					sandbox = new SessionSandbox(CodexAppServerProtocol.FULL_ACCESS, appServer);
				}
				// A harness home keeps no configuration of the runner's: its settings go on the command line
				if (harnessHome == null)
					replacer.replace(stagedConfiguration, isolatedConfiguration);
				else
				{
					overrides = CodexConfigurationOverrides.of(stagedConfiguration);
					sandbox = new SessionSandbox(sandbox.profile(), withOverrides(sandbox.command(), appServer, overrides));
				}
			}
			finally
			{
				Files.deleteIfExists(stagedConfiguration);
			}
			Map<String, String> isolatedEnvironment = processEnvironment(environment, caches, isolatedHome,
				nestedSession.directory(), temporaryDirectory, platform, login, codexHome, stubPath);
			codex.applyTo(isolatedEnvironment);
			if (policy.sandboxed())
			{
				List<String> settings = overrides;
				requireNetworkProxy(arguments -> commandOutput(program, withLeading(settings, arguments), worktree,
					isolatedEnvironment, executables, manager, nestedSession), featureFlags(pluginsInstalled),
					policy.hosts());
			}
			// A resumed nested session keeps the plugins that its start installed in its home
			Path hookBindings = nestedSession.directory().resolve(CodexPluginHooks.BINDINGS_FILE);
			Map<String, String> boundHooks;
			if (harnessHome != null)
				boundHooks = Map.of();
			else if (resumes)
			{
				boundHooks = resumeBoundTrialHooks(trialPlugins, hookBindings, hostHome, codexFolder, project,
					temporaryDirectory, codex, installCat, bound, environment, scope, notices);
			}
			else
			{
				installPlugins(program, artifact, installCat, trialPlugins.stream().map(TrialPluginInput::path).toList(),
					hostHome, codexFolder,
					isolatedEnvironment, executables, replacer, (setup, step) ->
						HarnessCommand.execute(setup, worktree, isolatedEnvironment, executables, manager, nestedSession, step),
					notices);
				boundHooks = copyBoundTrialHooks(trialPlugins, hostHome, codexFolder, project, worktree, temporaryDirectory,
					codex, bound, environment, scope, notices);
				if (!boundHooks.isEmpty())
					CodexPluginHooks.saveBindings(scope.json(), hookBindings, boundHooks);
			}
			// The requested sessions of the session may read the CAT version that Codex installed, whose launchers the
			// session's commands run
			Path catPlugin = null;
			if (installCat)
				catPlugin = installedCat(codexFolder);
			List<String> command = sandbox.command();
			if (!boundHooks.isEmpty())
				command = protectHookBindings(command, hookBindings, bound, environment);
			manager.initialize(nestedSession, artifact, project, "codex_app_server", command,
				login.evidence());
			lock = manager.acquireLock(nestedSession);
			HarnessSessionTranscripts transcripts = null;
			if (sessionTranscripts)
				transcripts = CodexProcess.rollouts(codexHome, nestedSession.sessionTranscripts());
			manager.markHarnessStarting(nestedSession);
			ProcessOwnership child = new ProcessOwnership();
			CodexProcess process = null;
			boolean identityRecorded = false;
			try
			{
				child.start(command, worktree, isolatedEnvironment, executables);
				process = new CodexProcess(child.process(), scope, installCat, transcripts, answerSchema);
				manager.recordHarnessProcess(nestedSession, process.pid(), process.processStart());
				identityRecorded = true;
				String selectedModel = model;
				String agentInstructions = "";
				String selectedEffort = effort;
				// A resumed thread runs under the model and effort of the launch that resumes it
				if (agent != null && !resumes)
				{
					selectedModel = agent.model();
					agentInstructions = agent.developerInstructions();
					selectedEffort = agent.effort();
				}
				try
				{
					// A resumed thread keeps the developer instructions that its start gave it
					String instructions = "";
					if (!resumes)
					{
						instructions = developerInstructions(manager.root().toRealPath(), worktree, isolatedHome,
							agentInstructions);
					}
					process.initialize(worktree, selectedModel, instructions, selectedEffort, sandbox.profile(),
					resumedSession, boundHooks);
				}
				catch (IOException e)
				{
					throw refusalOf(e);
				}
				LiveNestedSession session = new LiveNestedSession(nestedSession, endingLogin(process, codexFolder, login),
					scope, lock, catPlugin, reportedPolicy.asParentPolicy());
				child.release();
				return session;
			}
			catch (IOException | RuntimeException e)
			{
				cleanupLaunchFailure(child, process, manager, nestedSession, identityRecorded, e);
				deleteLoginCopy(codexFolder, e);
				throw e;
			}
		}
		catch (RuntimeException e)
		{
			deleteLoginCopy(codexFolder, e);
			throw e;
		}
		catch (IOException e)
		{
			deleteLoginCopy(codexFolder, e);
			if (lock != null)
			{
				Exception failure = close(lock);
				if (failure != null)
					e.addSuppressed(failure);
			}
			scope.close();
			// A resumed nested session whose thread could not continue stays retained for a later launch
			if (!resumes)
				manager.fail(nestedSession, e.getMessage());
			throw e;
		}
	}

	/**
	 * Refuses a launch that names a harness home together with something that the runner can give the session's Codex
	 * only by installing files into the folder, which the runner never writes: CAT, trial plugins or an agent.
	 *
	 * @param harnessHome  the harness home, or {@code null} for none
	 * @param installCat   whether the launch installs CAT
	 * @param trialPlugins the launch's trial plugins
	 * @param agent        the launch's agent, or {@code null}
	 * @throws NullPointerException    if {@code trialPlugins} is null
	 * @throws SessionRefusedException if the launch names a harness home and one of the others, in which case the
	 *                                 message names it
	 */
	public static void requireHarnessHomeCompatible(Path harnessHome, boolean installCat,
		List<TrialPluginInput> trialPlugins, CodexAgentDefinition agent) throws SessionRefusedException
	{
		requireThat(trialPlugins, "trialPlugins").isNotNull();
		if (harnessHome == null)
			return;
		String refused = null;
		if (installCat)
			refused = "--install-cat";
		else if (!trialPlugins.isEmpty())
			refused = "--plugin";
		else if (agent != null)
			refused = "--agent";
		if (refused != null)
		{
			throw new SessionRefusedException("CAT does not start the session: " + refused + " installs files into the " +
				"session's Codex home, and CAT writes nothing into the harness home " + harnessHome + ". Install what " +
				"the session needs into that folder yourself and drop " + refused + ".");
		}
	}

	/**
	 * Gives the app-server of a session in a harness home its settings: the {@code -c} options follow the program, so
	 * that Codex reads them as options of the program, ahead of its subcommand.
	 *
	 * @param command   the session's app-server command, which may run under a sandbox that ends with
	 *                  {@code appServer}
	 * @param appServer the app-server command that {@code command} ends with
	 * @param overrides the options to give
	 * @return the command with the options after the program
	 * @throws NullPointerException if any of the arguments are null
	 * @throws IOException          if {@code command} does not end with {@code appServer}
	 */
	public static List<String> withOverrides(List<String> command, List<String> appServer, List<String> overrides)
		throws IOException
	{
		requireThat(command, "command").isNotNull();
		requireThat(appServer, "appServer").isNotEmpty();
		requireThat(overrides, "overrides").isNotNull();
		int start = command.size() - appServer.size();
		if (start < 0 || !command.subList(start, command.size()).equals(appServer))
			throw new IOException("The session's sandbox does not run the app-server command as it is: " + command);
		List<String> result = new ArrayList<>(command.subList(0, start));
		result.add(appServer.getFirst());
		result.addAll(overrides);
		result.addAll(appServer.subList(1, appServer.size()));
		return List.copyOf(result);
	}

	/**
	 * Puts options before a Codex command's own.
	 *
	 * @param leading   the options
	 * @param arguments the command's arguments
	 * @return the options followed by the arguments
	 */
	private static List<String> withLeading(List<String> leading, List<String> arguments)
	{
		List<String> result = new ArrayList<>(leading);
		result.addAll(arguments);
		return result;
	}

	/**
	 * Returns the Codex executable that a launch starts. A program's name is searched for again at each start of it, and
	 * a relative path names a file in the folder of whichever process starts it. Under a sandboxed session above the
	 * launch, either one is therefore resolved once, and the file that it names is checked.
	 *
	 * @param executable  the Codex program's name or path
	 * @param environment the environment of the runner
	 * @param bound       the policy that bounds the launch
	 * @return {@code executable} if it is an absolute path or no session above the launch has a sandbox, or else the real
	 *   path of the file that the search of the {@code PATH} of {@code environment} finds
	 * @throws SessionRefusedException if the commands of a session above the launch may have changed that file, or the
	 *                                 search finds no file by an absolute path
	 * @throws IOException             if the file cannot be resolved
	 */
	private static String checkedExecutable(String executable, Map<String, String> environment, ChildPolicy bound)
		throws IOException
	{
		if (Path.of(executable).isAbsolute())
			return executable;
		List<ParentPolicy> readings = bound.parentWrites().stream().map(ParentWrites::asParentPolicy).toList();
		try
		{
			return RequestedRunner.ProgramCheck.onSearchPath(executable, environment).requireTrusted(readings).
				map(Path::toString).orElse(executable);
		}
		catch (PolicyRefusal e)
		{
			throw new SessionRefusedException(e.getMessage(), e);
		}
	}

	/**
	 * Returns the Codex program that a session's commands name.
	 *
	 * @param executable the Codex executable
	 * @param codex      the program that it resolves to on the caller's command search path
	 * @param stubs      {@code true} if a directory of stubs comes first on the session's command search path, where
	 *                   {@code executable} could name a stub
	 * @return {@code executable} for a native Codex in a session without stubs, or else the path of the native program
	 */
	private static String sessionProgram(String executable, HarnessExecutable codex, boolean stubs)
	{
		if (codex.isNative() && !stubs)
			return executable;
		return codex.program().toString();
	}

	/**
	 * Returns the policy that a launch reports for its session, which bounds the sessions that the session requests and
	 * decides which files CAT reads for its requests. It is the session's sandbox policy, which also denies reading the
	 * paths of {@code deniedReads} and {@code hiddenFiles} and those that {@code findPrivatePaths} returns, apart from
	 * what the session still reads: its granted evidence, its link targets, its write roots and its responses folder.
	 * Without these denials, the session could have CAT read a file that its own commands cannot read. A session without
	 * a sandbox, and one in which Codex denies no read, reports its sandbox policy.
	 *
	 * @param policy           the session's sandbox policy
	 * @param denials          how Codex denies reads in the session
	 * @param nestedSession    the session's nested session
	 * @param readOnlyEvidence the caller's permitted read-only evidence
	 * @param deniedReads      the paths that the caller denies the session reading
	 * @param catDenials       the entries of {@code deniedReads} that only CAT's own options name
	 * @param hiddenFiles      the files and directories that the launch itself hides from the session
	 * @param linkTargets      the targets of the project's links that the session is granted
	 * @param platform         the platform that the session runs on
	 * @param environment      the caller's environment
	 * @param requestAccess    the session's request access, or {@code null} if it may request none
	 * @param harnessHome      the session's Codex home when it is a harness home, or {@code null}
	 * @return the policy
	 * @throws IOException if a symbolic link in a path cannot be read, or a folder of a denial cannot be listed
	 */
	private static ChildPolicy withLaunchReadDenials(ChildPolicy policy, ReadDenials denials,
		NestedSession nestedSession, List<Path> readOnlyEvidence, List<Path> deniedReads, CatDenials catDenials,
		List<Path> hiddenFiles, List<Path> linkTargets, Platform platform, Map<String, String> environment,
		SessionRequestAccess requestAccess, Path harnessHome) throws IOException
	{
		if (!policy.sandboxed() || denials == ReadDenials.NONE)
			return policy;
		List<Path> unreadable = new ArrayList<>(deniedReads);
		unreadable.addAll(hiddenFiles);
		unreadable.addAll(findPrivatePaths(nestedSession, platform, environment, requestAccess, harnessHome));
		// The caller can name a path that it denies relative to the runner's working folder
		unreadable.replaceAll(Path::toAbsolutePath);
		List<Path> readable = new ArrayList<>(findGrantedEvidence(nestedSession, readOnlyEvidence, deniedReads, catDenials,
			hiddenFiles, platform, environment, requestAccess, policy, denials, harnessHome));
		readable.addAll(linkTargets);
		readable.addAll(policy.writeRoots());
		if (requestAccess != null)
			readable.add(requestAccess.responses());
		return policy.denyingReads(unreadable).leavingReadable(readable);
	}

	/**
	 * Keeps the runner's trial hook bindings read-only in the native process and its descendants.
	 *
	 * @param command the app-server command with any existing outer sandbox
	 * @param file the runner-owned bindings file
	 * @param bound the policy that bounds the launch
	 * @param environment the launcher's environment
	 * @return the command with the existing or a new sandbox protecting the file
	 * @throws NullPointerException if any of the arguments are null
	 * @throws IOException          if the {@code PATH} of {@code environment} holds no {@code bwrap}, the parent's
	 *                              commands may change it, or a path cannot be resolved
	 */
	public static List<String> protectHookBindings(List<String> command, Path file, ChildPolicy bound,
		Map<String, String> environment) throws IOException
	{
		requireThat(command, "command").isNotNull();
		requireThat(file, "file").isNotNull();
		requireThat(bound, "bound").isNotNull();
		requireThat(environment, "environment").isNotNull();
		Path wrapper = trustedBubblewrap(bound, environment).orElseThrow(() ->
			new IOException("Codex cannot protect the retained trial's plugin hook bindings without bubblewrap"));
		try
		{
			bound.asParentPolicy().requireTrusted(wrapper.toAbsolutePath());
		}
		catch (PolicyRefusal e)
		{
			throw new IOException("Codex cannot protect trial hook bindings with an untrusted sandbox", e);
		}
		String bindings = file.toRealPath().toString();
		List<String> rootMount = List.of(wrapper.toString(), "--dev-bind", "/", "/");
		List<String> protectedCommand = new ArrayList<>(rootMount);
		protectedCommand.addAll(List.of("--ro-bind", bindings, bindings));
		if (command.size() >= rootMount.size() && command.subList(0, rootMount.size()).equals(rootMount))
		{
			protectedCommand.addAll(command.subList(rootMount.size(), command.size()));
		}
		else
		{
			protectedCommand.addAll(List.of("--die-with-parent", "--"));
			protectedCommand.addAll(command);
		}
		return protectedCommand;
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
	private static void cleanupLaunchFailure(ProcessOwnership child, CodexProcess wrapper, NestedSessionManager manager,
		NestedSession nestedSession, boolean identityRecorded, Throwable primary)
	{
		Process rawProcess = child.processOrNull();
		if (rawProcess != null)
		{
			try
			{
				HarnessProcessTermination.terminateKeepingOutput(rawProcess, "codex");
				if (rawProcess.isAlive())
					throw new IOException("Codex child remained alive after launch cleanup");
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
	 * Returns the environment of a nested session's app-server. It holds the caller's generic operating-system
	 * variables and the shared dependency caches, names the {@code .codex} folder of the nested session's home as
	 * the Codex home, and stops Git from finding a repository above the session folder. It holds none of the
	 * caller's Codex keys: the session takes its credential from its source home alone, and Codex gives the
	 * app-server's whole environment to every hook of the session. On Linux, it also names the nested session's
	 * temporary directory as {@code TMPDIR}, the directory that the nested session's configuration gives the
	 * session's shell commands.
	 *
	 * @param environment        the caller's environment
	 * @param caches             the shared dependency caches
	 * @param sessionHome        the nested session's home, which holds the session's Codex folder
	 * @param sessionFolder      the nested session's directory
	 * @param temporaryDirectory the nested session's temporary directory, which the nested session's configuration names
	 *                           as the shell commands' {@code TMPDIR}
	 * @param platform           the platform that the app-server runs on
	 * @param login              the opened login that the session takes from its source home
	 * @return the environment, which the caller may change
	 * @throws NullPointerException     if any of the arguments are null
	 * @throws IllegalArgumentException if {@code sessionFolder} is relative
	 */
	public static Map<String, String> processEnvironment(Map<String, String> environment,
		HarnessDependencyCaches caches, Path sessionHome, Path sessionFolder, Path temporaryDirectory,
		Platform platform, CodexSessionLogin login)
	{
		requireThat(sessionHome, "sessionHome").isNotNull();
		return processEnvironment(environment, caches, sessionHome, sessionFolder, temporaryDirectory, platform, login,
			sessionHome.resolve(CodexAuthentication.FOLDER));
	}

	/**
	 * Returns the environment of a session's app-server as the overload without {@code codexHome} does, with
	 * {@code codexHome} as the Codex home, which is a harness home of the caller's choice for a session that runs in one.
	 *
	 * @param environment        the caller's environment
	 * @param caches             the shared dependency caches
	 * @param sessionHome        the nested session's home
	 * @param sessionFolder      the nested session's directory
	 * @param temporaryDirectory the nested session's temporary directory
	 * @param platform           the platform that the app-server runs on
	 * @param login              the opened login that the session takes from its source home
	 * @param codexHome          the folder that {@code CODEX_HOME} names
	 * @return the environment, which the caller may change
	 * @throws NullPointerException     if any of the arguments are null
	 * @throws IllegalArgumentException if {@code sessionFolder} is relative
	 */
	public static Map<String, String> processEnvironment(Map<String, String> environment,
		HarnessDependencyCaches caches, Path sessionHome, Path sessionFolder, Path temporaryDirectory,
		Platform platform, CodexSessionLogin login, Path codexHome)
	{
		return processEnvironment(environment, caches, sessionHome, sessionFolder, temporaryDirectory, platform, login,
			codexHome, null);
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
	 * Returns the environment of a session's app-server as the overload without {@code stubDirectory} does, with
	 * {@code stubDirectory} first on the command search path. The commands that the session's Codex runs inherit the
	 * app-server's environment, apart from the credentials that the configuration excludes, so a command that they run
	 * by the name of a program in the directory runs that program.
	 *
	 * @param environment        the caller's environment
	 * @param caches             the shared dependency caches
	 * @param sessionHome        the nested session's isolated home
	 * @param sessionFolder      the nested session's folder
	 * @param temporaryDirectory the session's temporary directory
	 * @param platform           the platform
	 * @param login              the opened login
	 * @param codexHome          the Codex home
	 * @param stubDirectory      the absolute directory whose programs the session's commands find first, or
	 *                           {@code null} to leave the command search path as it is
	 * @return the environment, which the caller may change
	 * @throws NullPointerException     if any of the arguments other than {@code stubDirectory} are null
	 * @throws IllegalArgumentException if {@code stubDirectory} is not absolute
	 */
	public static Map<String, String> processEnvironment(Map<String, String> environment,
		HarnessDependencyCaches caches, Path sessionHome, Path sessionFolder, Path temporaryDirectory,
		Platform platform, CodexSessionLogin login, Path codexHome, Path stubDirectory)
	{
		requireThat(codexHome, "codexHome").isNotNull();
		requireThat(environment, "environment").isNotNull();
		requireThat(caches, "caches").isNotNull();
		requireThat(sessionHome, "sessionHome").isNotNull();
		requireThat(temporaryDirectory, "temporaryDirectory").isNotNull();
		requireThat(platform, "platform").isNotNull();
		requireThat(login, "login").isNotNull();
		Map<String, String> isolatedEnvironment = new HashMap<>(HarnessEnvironment.scrub(environment));
		// Each nested session gets an isolated HOME, but packages belong in the parent's explicitly writable shared caches
		// so independent trials do not redownload the same immutable registry artifacts.
		isolatedEnvironment.putAll(caches.environment());
		isolatedEnvironment.put(CODEX_HOME, codexHome.toString());
		HarnessEnvironment.preventGitDiscoveryAbove(isolatedEnvironment, sessionFolder);
		// The session's commands send their sessions to this nested session's runner
		isolatedEnvironment.put(HarnessEnvironment.NESTED_SESSION_VARIABLE, HarnessEnvironment.NESTED_SESSION_VALUE);
		if (platform.isLinux())
		{
			// Codex's Linux sandbox creates an empty directory for each protected path that a shell command's sandbox
			// mounts over, and records it in a file under TMPDIR so that no other sandbox removes it while the command
			// still needs it. The filesystem helpers that the app-server starts for a thread inherit the app-server's
			// TMPDIR. Without the shell commands' TMPDIR, a helper that a sibling thread's start launched records in a
			// different file, removes a running command's directory and makes that command fail before it starts.
			isolatedEnvironment.put("TMPDIR", temporaryDirectory.toString());
		}
		if (stubDirectory != null)
			HarnessEnvironment.putFirstOnPath(isolatedEnvironment, stubDirectory);
		return isolatedEnvironment;
	}

	/**
	 * Returns what a Codex child session needs beyond its session folder, as a request server asks for it before it
	 * starts the child: the shared dependency caches, which the child writes; the host that the child's Codex sends
	 * its model requests to, which its commands reach; and the source files that the child's runner reads for its
	 * credential.
	 *
	 * @param environment    the caller's environment
	 * @param authentication the credential that the child takes from its source home
	 * @return the needs
	 * @throws NullPointerException if any of the arguments are null
	 * @throws IOException          if a cache cannot be used
	 */
	public static ChildNeedsReport childNeeds(Map<String, String> environment, CodexAuthentication authentication)
		throws IOException
	{
		requireThat(environment, "environment").isNotNull();
		requireThat(authentication, "authentication").isNotNull();
		HarnessDependencyCaches caches = HarnessDependencyCache.verify(environment);
		return new ChildNeedsReport(caches.directories(), authentication.modelHosts(), authentication.sourceFiles(),
			authentication.sourceHomeFiles());
	}

	/**
	 * Locates the rollouts of a nested session's Codex threads, which its Codex writes under the {@code .codex} folder
	 * of the nested session's home.
	 *
	 * @param nestedSession the nested session
	 * @return the rollouts' location, which copies them into the nested session's session transcripts
	 * @throws NullPointerException if {@code nestedSession} is null
	 */
	public static HarnessSessionTranscripts sessionTranscripts(NestedSession nestedSession)
	{
		requireThat(nestedSession, "nestedSession").isNotNull();
		return CodexProcess.rollouts(nestedSession.directory().resolve("home").resolve(CodexAuthentication.FOLDER),
			nestedSession.sessionTranscripts());
	}

	/**
	 * Moves the Codex files of a nested session that an earlier runner started, which kept them directly in the nested
	 * session's home, into the home's {@code .codex} folder, before the session resumes. Every entry of the home moves
	 * except its temporary directory and the entries whose names begin with a dot, which the session's commands keep
	 * there as their home folder's files, and the configuration's paths that name a moved entry are rewritten to name
	 * it in its new place. A home that has a {@code .codex} folder, or no configuration, is left as it is.
	 * <p>
	 * The entries move into a staging folder that is renamed to {@code .codex} last, so that a move that was
	 * interrupted continues at the next resume.
	 *
	 * @param sessionHome the nested session's home
	 * @throws NullPointerException if {@code sessionHome} is null
	 * @throws IOException          if an entry cannot be moved or the configuration cannot be rewritten
	 */
	public static void moveEarlierLayout(Path sessionHome) throws IOException
	{
		requireThat(sessionHome, "sessionHome").isNotNull();
		Path home = sessionHome.toAbsolutePath().normalize();
		Path codexFolder = home.resolve(CodexAuthentication.FOLDER);
		Path staging = home.resolve(EARLIER_LAYOUT_STAGING);
		if (Files.exists(codexFolder, NOFOLLOW_LINKS))
			return;
		boolean interrupted = Files.isDirectory(staging, NOFOLLOW_LINKS);
		if (!interrupted && !Files.isRegularFile(home.resolve(CONFIGURATION), NOFOLLOW_LINKS))
			return;
		Files.createDirectories(staging);
		List<String> moved = new ArrayList<>();
		try (DirectoryStream<Path> entries = Files.newDirectoryStream(home))
		{
			for (Path entry : entries)
			{
				String name = entry.getFileName().toString();
				if (name.startsWith(".") || name.equals("tmp"))
					continue;
				Files.move(entry, staging.resolve(name), NOFOLLOW_LINKS);
				moved.add(name);
			}
		}
		// An interrupted move already moved some entries, whose paths the configuration may still name
		try (DirectoryStream<Path> entries = Files.newDirectoryStream(staging))
		{
			for (Path entry : entries)
			{
				String name = entry.getFileName().toString();
				if (!moved.contains(name))
					moved.add(name);
			}
		}
		Path configuration = staging.resolve(CONFIGURATION);
		if (Files.isRegularFile(configuration, NOFOLLOW_LINKS))
		{
			String text = BoundedInput.readUtf8(configuration, MAXIMUM_CONFIGURATION_BYTES, "Codex configuration");
			String rewritten = text;
			for (String name : moved)
			{
				// A path names the entry only where its name ends: at a separator, a quote, or the end of the value
				Pattern earlier = Pattern.compile(Pattern.quote(TomlStrings.escape(home.resolve(name).toString())) +
					"(?=[/\\\\\"'\\]]|$)", Pattern.MULTILINE);
				rewritten = earlier.matcher(rewritten).replaceAll(Matcher.quoteReplacement(
					TomlStrings.escape(codexFolder.resolve(name).toString())));
			}
			if (!rewritten.equals(text))
				Files.writeString(configuration, rewritten);
		}
		Files.move(staging, codexFolder);
	}

	/**
	 * Returns a session's harness process whose close also deletes the session's key file and ends its login, once the
	 * session's app-server has exited and before the caller retains or empties the session's slot, so that the key
	 * file rests in the slot, and the login service serves the session, only while the app-server runs.
	 *
	 * @param session     the session's harness process
	 * @param codexFolder the session's Codex folder, which holds the key file
	 * @param login       the session's login
	 * @return the harness process
	 * @throws NullPointerException if any of the arguments are null
	 */
	public static HarnessProcess endingLogin(HarnessProcess session, Path codexFolder, CodexSessionLogin login)
	{
		requireThat(session, "session").isNotNull();
		requireThat(codexFolder, "codexFolder").isNotNull();
		requireThat(login, "login").isNotNull();
		return new LoginEnding(session, codexFolder, login);
	}

	/**
	 * Writes the rules of a session's Codex that refuse {@code codex login} and {@code codex logout} to the session's
	 * commands: a nested session has no store to write a login to, and a logout would end no login of its own.
	 *
	 * @param codexFolder the session's Codex folder
	 * @throws NullPointerException if {@code codexFolder} is null
	 * @throws IOException          if the rules cannot be written
	 */
	public static void writeLoginRules(Path codexFolder) throws IOException
	{
		requireThat(codexFolder, "codexFolder").isNotNull();
		Path rules = Files.createDirectories(codexFolder.resolve("rules"));
		StringBuilder text = new StringBuilder(128);
		for (String operation : List.of("login", "logout"))
		{
			text.append("prefix_rule(pattern=[\"codex\", \"").append(operation).append("\"], decision=\"forbidden\")").
				append('\n');
		}
		Files.writeString(rules.resolve(LOGIN_RULES), text.toString());
	}

	/**
	 * Deletes a session's key file after its launch failed.
	 *
	 * @param codexFolder the session's Codex folder
	 * @param primary     the launch failure, which receives a failure to delete the file
	 */
	private static void deleteLoginCopy(Path codexFolder, Throwable primary)
	{
		try
		{
			CodexAuthentication.removeKeyFile(codexFolder);
		}
		catch (IOException e)
		{
			primary.addSuppressed(e);
		}
	}

	/**
	 * A session's harness process whose close also deletes the session's key file and ends its login.
	 */
	private static final class LoginEnding implements HarnessProcess
	{
		private final HarnessProcess session;
		private final Path codexFolder;
		private final CodexSessionLogin login;

		/**
		 * Creates a harness process.
		 *
		 * @param session     the session's harness process
		 * @param codexFolder the session's Codex folder
		 * @param login       the session's login
		 */
		private LoginEnding(HarnessProcess session, Path codexFolder, CodexSessionLogin login)
		{
			this.session = session;
			this.codexFolder = codexFolder;
			this.login = login;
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
		 * Closes the session's harness process, which ends its app-server, then deletes the key file and ends the login,
		 * even if the close failed.
		 *
		 * @throws IOException if the close fails, the key file cannot be deleted or the login service cannot be reached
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
				if (!login.isHarnessHome())
					deleteLoginCopy(codexFolder, e);
				try
				{
					login.close();
				}
				catch (IOException closing)
				{
					e.addSuppressed(closing);
				}
				throw e;
			}
			IOException failure = null;
			try
			{
				// A harness home holds no key file of the runner's, and the runner removes nothing from it
				if (!login.isHarnessHome())
					CodexAuthentication.removeKeyFile(codexFolder);
			}
			catch (IOException e)
			{
				failure = e;
			}
			try
			{
				login.close();
			}
			catch (IOException e)
			{
				if (failure == null)
					failure = e;
				else
					failure.addSuppressed(e);
			}
			if (failure != null)
				throw failure;
		}
	}

	/**
	 * Returns the developer instructions of a session: a note that the denied reads under the results folder cover
	 * neither the session's project nor its home, followed by the agent's contract, if any. Codex lists the results
	 * folder among the denied reads in the model's instructions, and without the note models answered that their own
	 * project was denied without trying to read it.
	 *
	 * @param root the results folder, as the denied reads name it
	 * @param project the session's project, which is its working directory
	 * @param home the session's Codex home
	 * @param agentInstructions the agent's contract, or an empty string for a session without an agent
	 * @return the developer instructions
	 * @throws NullPointerException if any of the arguments are null
	 */
	public static String developerInstructions(Path root, Path project, Path home, String agentInstructions)
	{
		requireThat(root, "root").isNotNull();
		requireThat(project, "project").isNotNull();
		requireThat(home, "home").isNotNull();
		requireThat(agentInstructions, "agentInstructions").isNotNull();
		String note = "The denied reads protect other sessions' projects in " + root + ". They do not apply to your " +
			"project " + project + ", your working directory, or to anything under it, nor to " + home + ": you have " +
			"full read and write access to both. Your project's files are not in your context; read one with a shell " +
			"command whenever a task needs it.";
		StringJoiner instructions = new StringJoiner("\n\n").add(note);
		if (!agentInstructions.isEmpty())
			instructions.add(agentInstructions);
		return instructions.toString();
	}

	/**
	 * Returns the policy of a session: its needs, which the policy that bounds it allows, with the session's responses
	 * directory readable. The bound may deny the folder that holds the session's own folder, as a requester's bound
	 * denies the folder that holds its requested sessions, but the session's commands read the responses to the
	 * requests that they make.
	 * <p>
	 * A session whose folder lies in the folder of all requested sessions, {@code .cat/nested} below a home directory,
	 * and whose bound has a sandbox is refused if its commands may write a folder that holds the folder of all requested
	 * sessions. Its policy also records its own folder, which confines every check of the policy to that folder among the
	 * requested sessions' folders, also against folders that are created after the launch.
	 *
	 * @param bound         the policy that bounds the session's
	 * @param needs         the session's needs
	 * @param requestAccess the session's access to requested sessions, or {@code null} if it may request none
	 * @return the session's policy
	 * @throws NullPointerException    if {@code bound} or {@code needs} are null
	 * @throws SessionRefusedException if the bound does not allow what the session needs, or if the session's commands
	 *                                 may write a folder that holds the folder of all requested sessions, as described
	 *                                 above
	 * @throws IOException             if a path of the policy cannot be resolved or listed
	 */
	public static ChildPolicy sessionPolicy(ParentPolicy bound, ChildNeeds needs, SessionRequestAccess requestAccess)
		throws IOException
	{
		requireThat(bound, "bound").isNotNull();
		requireThat(needs, "needs").isNotNull();
		ChildPolicy policy = ChildPolicy.intersect(bound, needs);
		if (bound.sandboxed())
		{
			policy.requireNoWriteHoldingNestedRoot(needs.sessionFolder());
			Path sessionFolder = needs.sessionFolder().toAbsolutePath();
			if (!NestedSessionFolders.rootsAbove(sessionFolder).isEmpty())
				policy = policy.confinedTo(List.of(sessionFolder));
		}
		if (requestAccess == null)
			return policy;
		return policy.leavingReadable(List.of(requestAccess.responses()));
	}

	/**
	 * Returns the policy of a session, as {@link #sessionPolicy(ParentPolicy, ChildNeeds, SessionRequestAccess)}
	 * returns it, that also reports the plugin folder that the session's profile keeps read-only inside its Codex
	 * folder, and with it the CAT plugin that the runner installs there.
	 *
	 * @param bound         the policy that bounds the session's
	 * @param needs         the session's needs
	 * @param requestAccess the session's access to requested sessions, or {@code null} if it may request none
	 * @param codexFolder   the session's Codex folder
	 * @return the session's policy
	 * @throws NullPointerException    if any argument other than {@code requestAccess} is null
	 * @throws SessionRefusedException if the bound does not allow what the session needs
	 * @throws IOException             if a path of the policy cannot be resolved or listed
	 */
	public static ChildPolicy sessionPolicy(ParentPolicy bound, ChildNeeds needs, SessionRequestAccess requestAccess,
		Path codexFolder) throws IOException
	{
		requireThat(codexFolder, "codexFolder").isNotNull();
		// The session's profile keeps this folder read-only to its commands, whatever the session installs into it
		return sessionPolicy(bound, needs, requestAccess).denyingWrites(List.of(codexFolder.resolve("plugins")));
	}

	/**
	 * Adds to a session's configuration the permission profile that its thread runs under, as
	 * {@link #addSessionProfile(Path, NestedSessionManager, NestedSession, List, List, Platform, Map,
	 * SessionRequestAccess)} does, and returns it with the command that starts the session's app-server.
	 * <p>
	 * When the caller's {@code PATH} has bubblewrap, that command runs the app-server under bubblewrap, as
	 * {@link #withHiddenDirectories(List, Path, List, List, List)} describes, which hides from the app-server each
	 * directory that {@link #hiddenDirectories(NestedSessionManager, List, List, Platform, Map)} returns, and reopens
	 * inside it the session's project and home and its requests directory and response area, if any, for writing and
	 * the session's responses and read-only evidence for reading only. The profile does not enumerate files beside the
	 * evidence, so its size does not grow with the number of runs or unrelated files. Otherwise, and when it hides
	 * nothing, the command is the app-server command itself.
	 * <p>
	 * A Linux session whose {@code readOnlyEvidence} lies inside a directory that it is denied, such as the results
	 * folder, cannot start without that bubblewrap, so the method refuses it before it changes the configuration.
	 *
	 * @param configuration    the session's isolated Codex configuration, which holds the CAT runner profile
	 * @param manager          the nested-session manager
	 * @param nestedSession    the session's nested session
	 * @param readOnlyEvidence the completed evidence directories and files that the caller lets the session read
	 * @param deniedReads      the files and directories that the caller denies the session reading
	 * @param platform         the platform that the session runs on
	 * @param environment      the caller's environment, which names the user's home, harness directories and
	 *                         {@code PATH}
	 * @param requestAccess    the session's access to requested sessions, or {@code null} if it may request none
	 * @param appServer        the command that starts the app-server
	 * @return the session's sandbox
	 * @throws NullPointerException if any of the arguments other than {@code requestAccess} are null
	 * @throws IOException          if the session runs on Linux without bubblewrap and its evidence lies inside a
	 *                              directory that it is denied, an evidence path does not exist, a denied directory
	 *                              cannot be listed, or the configuration cannot be updated
	 */
	public static SessionSandbox sessionSandbox(Path configuration, NestedSessionManager manager,
		NestedSession nestedSession,
		List<Path> readOnlyEvidence, List<Path> deniedReads, Platform platform, Map<String, String> environment,
		SessionRequestAccess requestAccess, List<String> appServer) throws IOException
	{
		return sessionSandbox(configuration, manager, nestedSession, readOnlyEvidence, deniedReads, platform,
			environment, requestAccess, appServer, null);
	}

	/**
	 * Prepares an app-server command and its thread profile together. If a Linux app-server already masks a
	 * directory, the thread profile relies on that mask and retains the policy's other read denials. The default
	 * runner profile still enforces the full policy for commands outside the app-server.
	 * <p>
	 * When the nested session's folder lies below a folder of all requested sessions, {@code ~/.cat/nested}, the session
	 * may read nothing there except what it works with: its project, its home, its request and response folders, its
	 * evidence and what its project's links lead to.
	 *
	 * @param configuration the isolated Codex configuration that contains the runner profile
	 * @param manager the nested-session manager
	 * @param nestedSession the session's nested session
	 * @param readOnlyEvidence the caller's permitted read-only evidence
	 * @param deniedReads the paths that the caller denies the session reading
	 * @param platform the session's platform
	 * @param environment the caller's environment
	 * @param requestAccess the session's request access, or {@code null} if it may request none
	 * @param appServer the command that starts the app-server
	 * @param policy the policy used to generate the runner profile, or {@code null} to use that profile as written
	 * @return the sandbox command and its matching thread profile
	 * @throws IOException if the sandbox cannot be prepared
	 */
	public static SessionSandbox sessionSandbox(Path configuration, NestedSessionManager manager,
		NestedSession nestedSession,
		List<Path> readOnlyEvidence, List<Path> deniedReads, Platform platform, Map<String, String> environment,
		SessionRequestAccess requestAccess, List<String> appServer, ChildPolicy policy) throws IOException
	{
		return sessionSandbox(configuration, manager, nestedSession, readOnlyEvidence, deniedReads, platform,
			environment, requestAccess, appServer, policy, ReadDenials.WHOLE_FOLDERS);
	}

	/**
	 * Prepares an app-server command and its thread profile together, as
	 * {@link #sessionSandbox(Path, NestedSessionManager, NestedSession, List, List, Platform, Map, SessionRequestAccess,
	 * List, ChildPolicy)} does, for a session whose Codex implementation may not deny reads.
	 *
	 * @param configuration    the isolated Codex configuration that contains the runner profile
	 * @param manager          the nested-session manager
	 * @param nestedSession    the session's nested session
	 * @param readOnlyEvidence the caller's permitted read-only evidence
	 * @param deniedReads      the paths that the caller denies the session reading
	 * @param platform         the session's platform
	 * @param environment      the caller's environment
	 * @param requestAccess    the session's request access, or {@code null} if it may request none
	 * @param appServer        the command that starts the app-server
	 * @param policy           the policy used to generate the runner profile, or {@code null} to use that profile as
	 *                         written
	 * @param denials          how Codex denies reads in the session. {@link ReadDenials#NONE} if Codex runs the session
	 *                         in an implementation that refuses a configuration that denies a read, in which case the
	 *                         thread's profile denies none, neither the caller's {@code deniedReads} nor the runner's
	 *                         own; {@link ReadDenials#BESIDE_THE_CHAIN} if a denied folder that holds the session's
	 *                         working folder makes its commands fail, in which case the results folder of a manager with
	 *                         a fixed slot and each folder of all requested sessions are denied entry by entry, beside
	 *                         the chain
	 * @return the sandbox command and its matching thread profile
	 * @throws IOException if the sandbox cannot be prepared
	 */
	public static SessionSandbox sessionSandbox(Path configuration, NestedSessionManager manager,
		NestedSession nestedSession, List<Path> readOnlyEvidence, List<Path> deniedReads, Platform platform,
		Map<String, String> environment, SessionRequestAccess requestAccess, List<String> appServer,
		ChildPolicy policy, ReadDenials denials) throws IOException
	{
		return sessionSandbox(configuration, manager, nestedSession, readOnlyEvidence, deniedReads, CatDenials.NONE,
			List.of(), platform, environment, requestAccess, appServer, policy, denials, null);
	}

	/**
	 * Prepares an app-server command and its thread profile together, as the overload without {@code harnessHome}
	 * does, for a session whose Codex home is a harness home of the caller's choice when {@code harnessHome} is not
	 * null. The method changes only {@code configuration} and the nested session's own folders. Unless {@code denials}
	 * is {@link ReadDenials#NONE}, evidence that is itself a file or directory that {@code deniedReads},
	 * {@code hiddenFiles} or {@code policy} denies the session reading grants nothing, and neither does evidence that a
	 * launch denial covers, as {@link LaunchDenials} describes, where the launch denials are the entries of
	 * {@code deniedReads} that {@code catDenials} does not hold and the read denials of {@code policy}. Nor does evidence
	 * that is, or lies inside, a file or directory that CAT hides from the session because it holds a login,
	 * configuration or session records, such as Claude Code's backups folder or the session's own session logs. Evidence
	 * inside a directory that only CAT's options deny, such as a results folder, is readable unless a launch denial
	 * covers it.
	 *
	 * @param configuration    the configuration that contains the runner profile, which is no file of the harness home
	 * @param manager          the nested-session manager
	 * @param nestedSession    the session's nested session
	 * @param readOnlyEvidence the caller's permitted read-only evidence
	 * @param deniedReads      the paths that the caller denies the session reading
	 * @param catDenials       the entries of {@code deniedReads} that only CAT's own options name
	 * @param hiddenFiles      the files and directories that the launch itself hides from the session, such as copies of
	 *                         secrets, which no link of the session's project opens
	 * @param platform         the session's platform
	 * @param environment      the caller's environment
	 * @param requestAccess    the session's request access, or {@code null} if it may request none
	 * @param appServer        the command that starts the app-server
	 * @param policy           the policy used to generate the runner profile, or {@code null} to use that profile as
	 *                         written
	 * @param denials          how Codex denies reads in the session
	 * @param harnessHome      the session's Codex home when it is a harness home, or {@code null}
	 * @return the sandbox command and its matching thread profile
	 * @throws IOException if the sandbox cannot be prepared
	 */
	public static SessionSandbox sessionSandbox(Path configuration, NestedSessionManager manager,
		NestedSession nestedSession, List<Path> readOnlyEvidence, List<Path> deniedReads, CatDenials catDenials,
		List<Path> hiddenFiles, Platform platform, Map<String, String> environment, SessionRequestAccess requestAccess,
		List<String> appServer, ChildPolicy policy, ReadDenials denials, Path harnessHome) throws IOException
	{
		requireThat(appServer, "appServer").isNotEmpty();
		requireThat(deniedReads, "deniedReads").isNotNull();
		requireThat(hiddenFiles, "hiddenFiles").isNotNull();
		requireThat(readOnlyEvidence, "readOnlyEvidence").isNotNull();
		List<Path> launchDenials = new ArrayList<>(deniedReads);
		launchDenials.addAll(hiddenFiles);
		// The session's policy lets its commands write its whole folder, so only a denial of the profile keeps what CAT
		// and other sessions store below the folder of requested sessions from them
		launchDenials.addAll(nestedRootsAbove(nestedSession));
		if (denials == ReadDenials.NONE)
			launchDenials = List.of();
		ParentPolicy bound = ParentPolicy.UNSANDBOXED;
		if (policy != null)
			bound = policy.asParentPolicy();
		List<Path> evidence = findGrantedEvidence(nestedSession, readOnlyEvidence, deniedReads, catDenials, hiddenFiles,
			platform, environment, requestAccess, policy, denials, harnessHome);
		requireBubblewrapForEvidence(manager, evidence, launchDenials, platform, environment);
		List<Path> linkTargets = grantedLinkTargets(manager, nestedSession, deniedReads, catDenials, hiddenFiles,
			platform, environment, requestAccess, bound, harnessHome);
		List<Path> writableTargets = writableLinkTargets(linkTargets, policy);
		List<Path> readOnly = sessionReadOnly(nestedSession, evidence, requestAccess, linkTargets, writableTargets);
		// The session reaches the targets that it may write as well as those that it may only read
		List<Path> reached = new ArrayList<>(readOnly);
		reached.addAll(writableTargets);
		List<Path> denied = List.of();
		if (denials != ReadDenials.NONE)
		{
			denied = sessionDeniedReads(manager, nestedSession, reached, launchDenials, platform, environment,
				requestAccess, denials, harnessHome);
			// The runner profile leaves a denial inside another one to the outer one, which a grant of evidence or of a
			// link target between the two would reopen
			if (policy != null)
				denied = withDenialsInside(denied, policy.readDenials(), reached);
		}
		Path project = nestedSession.directory().resolve("project");
		Optional<Path> bubblewrap = trustedBubblewrap(policy, environment);
		if (bubblewrap.isEmpty())
		{
			return new SessionSandbox(CodexConnectionConfiguration.addSessionProfile(configuration, readOnly, denied,
				CodexConnectionConfiguration.RUNNER_PERMISSION_PROFILE, List.of(project)), appServer);
		}
		List<Path> writable = new ArrayList<>(List.of(project, nestedSession.directory().resolve("home")));
		if (requestAccess != null)
		{
			writable.add(requestAccess.requests());
			// Codex starts no command when a folder that the thread's profile lets commands write is read-only around it
			writable.add(requestAccess.responseArea());
		}
		writable.addAll(writableTargets);
		OuterSandbox outer = outerSandbox(appServer, bubblewrap.get(),
			hiddenDirectories(manager, reached, launchDenials, platform, environment), writable, readOnly);
		String runner = CodexConnectionConfiguration.addMountedRunnerProfile(configuration, outer.masked(),
			outer.reopened(), policy);
		String profile = CodexConnectionConfiguration.addSessionProfile(configuration, readOnly, denied, runner,
			List.of(project));
		return new SessionSandbox(profile, outer.command());
	}

	/**
	 * Returns the read-only evidence that a session is granted, which leaves out what the session must not read, as
	 * {@code sessionSandbox} describes.
	 *
	 * @param nestedSession    the session's nested session
	 * @param readOnlyEvidence the caller's permitted read-only evidence
	 * @param deniedReads      the paths that the caller denies the session reading
	 * @param catDenials       the entries of {@code deniedReads} that only CAT's own options name
	 * @param hiddenFiles      the files and directories that the launch itself hides from the session
	 * @param platform         the session's platform
	 * @param environment      the caller's environment
	 * @param requestAccess    the session's request access, or {@code null} if it may request none
	 * @param policy           the session's sandbox policy, or {@code null} if it has none
	 * @param denials          how Codex denies reads in the session
	 * @param harnessHome      the session's Codex home when it is a harness home, or {@code null}
	 * @return the real paths of the granted evidence
	 * @throws IOException if a symbolic link in a path cannot be read
	 */
	private static List<Path> findGrantedEvidence(NestedSession nestedSession, List<Path> readOnlyEvidence,
		List<Path> deniedReads, CatDenials catDenials, List<Path> hiddenFiles, Platform platform,
		Map<String, String> environment, SessionRequestAccess requestAccess, ChildPolicy policy, ReadDenials denials,
		Path harnessHome) throws IOException
	{
		// Every check and the grant use the file that reading the evidence reaches: removing ".." with the name before it
		// would give another file where that name is a link
		List<Path> resolved = realPaths(readOnlyEvidence);
		if (denials == ReadDenials.NONE)
			return resolved;
		// Evidence is compared with these and no other denials, because the session reads evidence inside the folders of
		// requested sessions. A grant of evidence would replace or outrank the denial of the same path, or of a folder
		// around it
		List<Path> evidenceDenials = new ArrayList<>(deniedReads);
		evidenceDenials.addAll(hiddenFiles);
		ParentPolicy bound = ParentPolicy.UNSANDBOXED;
		if (policy != null)
		{
			evidenceDenials.addAll(policy.readDenials());
			bound = policy.asParentPolicy();
		}
		List<Path> uncovered = LaunchDenials.of(deniedReads, catDenials, bound, nestedSession.directory().toAbsolutePath()).
			uncovered(withoutDeniedPaths(resolved, evidenceDenials));
		// A grant of evidence would likewise open what CAT hides, because Codex applies the most specific entry
		return RealPaths.findOutside(uncovered,
			findPrivatePaths(nestedSession, platform, environment, requestAccess, harnessHome));
	}

	/**
	 * Returns the folders of all requested sessions that a nested session's folder lies below, as
	 * {@link NestedSessionFolders#rootsAbove(Path)} finds them.
	 *
	 * @param nestedSession the session's nested session
	 * @return the folders, absolute and normalized
	 * @throws IOException if a symbolic link in a path cannot be read
	 */
	private static List<Path> nestedRootsAbove(NestedSession nestedSession) throws IOException
	{
		return NestedSessionFolders.rootsAbove(nestedSession.directory().toAbsolutePath().normalize());
	}

	/**
	 * Refuses a Linux session that reads evidence inside a directory that it is denied when the caller's {@code PATH}
	 * has no bubblewrap. The Linux sandbox of Codex hides read-only paths inside a denied directory, so only the
	 * bubblewrap around the app-server can show the session its evidence while it hides the rest of that directory.
	 * Denying each other path under the directory instead makes the permission profile of a session beside thousands of
	 * nested sessions too long for Codex's sandbox helper, which then fails to start the session's thread.
	 *
	 * @param manager          the nested-session manager
	 * @param readOnlyEvidence the completed evidence directories and files that the caller lets the session read
	 * @param deniedReads      the files and directories that the caller denies the session reading
	 * @param platform         the platform that the session runs on
	 * @param environment      the caller's environment, whose {@code PATH} names bubblewrap
	 * @throws IOException if the session must be refused
	 */
	private static void requireBubblewrapForEvidence(NestedSessionManager manager, List<Path> readOnlyEvidence,
		List<Path> deniedReads, Platform platform, Map<String, String> environment) throws IOException
	{
		requireThat(manager, "manager").isNotNull();
		requireThat(readOnlyEvidence, "readOnlyEvidence").isNotNull();
		requireThat(deniedReads, "deniedReads").isNotNull();
		requireThat(platform, "platform").isNotNull();
		requireThat(environment, "environment").isNotNull();
		if (!platform.isLinux() || bubblewrap(environment).isPresent())
			return;
		List<Path> holding = deniedDirectoriesHolding(manager, readOnlyEvidence, deniedReads);
		if (holding.isEmpty())
			return;
		throw new IOException("On Linux, a Codex session that reads evidence needs bubblewrap (bwrap) to let it read " +
			readOnlyEvidence + " while it hides the rest of " + holding + ", but " + missingBubblewrap(environment));
	}

	/**
	 * Returns the end of a refusal of a session that needs bubblewrap: where the runner searched for it, and how to
	 * install it.
	 *
	 * @param environment the caller's environment, whose {@code PATH} has no bubblewrap
	 * @return the text, which continues a sentence
	 */
	private static String missingBubblewrap(Map<String, String> environment)
	{
		String path = environment.getOrDefault("PATH", "");
		String searched;
		if (path.isBlank())
			searched = "the PATH is empty";
		else
			searched = "none of the PATH directories " + path + " holds an executable bwrap file";
		return searched + ". Install your distribution's bubblewrap package, for example with " +
			"\"sudo apt install bubblewrap\" or \"sudo dnf install bubblewrap\", then start the session again.";
	}

	/**
	 * Adds to a session's configuration the permission profile that its thread runs under: the session may read but
	 * not change {@code readOnlyEvidence}, the targets of its project's links that {@link #grantedLinkTargets} returns
	 * for a session that no policy bounds, and its responses directory when it may request sessions, and may not read the
	 * paths that {@link #sessionDeniedReads(NestedSessionManager, NestedSession, List, List, Platform, Map,
	 * SessionRequestAccess)} returns. Evidence that is a file or directory of {@code deniedReads}, or lies inside one,
	 * grants nothing, so the session cannot read it. Neither does evidence that is, or lies inside, a file or directory
	 * that CAT hides from the session because it holds a login, configuration or session records.
	 *
	 * @param configuration    the session's isolated Codex configuration, which holds the CAT runner profile
	 * @param manager          the nested-session manager
	 * @param nestedSession    the session's nested session
	 * @param readOnlyEvidence the completed evidence directories and files that the caller lets the session read
	 * @param deniedReads      the files and directories that the caller denies the session reading
	 * @param platform         the platform that the session runs on
	 * @param environment      the caller's environment, which names the user's home and harness directories
	 * @param requestAccess    the session's access to requested sessions, or {@code null} if it may request none
	 * @return the profile that the thread names, or an empty string if the thread uses the workspace-write sandbox
	 * @throws NullPointerException if any of the arguments other than {@code requestAccess} are null
	 * @throws IOException          if an evidence path does not exist, a denied directory cannot be listed, or the
	 *                              configuration cannot be updated
	 */
	public static String addSessionProfile(Path configuration, NestedSessionManager manager, NestedSession nestedSession,
		List<Path> readOnlyEvidence, List<Path> deniedReads, Platform platform, Map<String, String> environment,
		SessionRequestAccess requestAccess) throws IOException
	{
		requireThat(configuration, "configuration").isNotNull();
		requireThat(readOnlyEvidence, "readOnlyEvidence").isNotNull();
		List<Path> linkTargets = grantedLinkTargets(manager, nestedSession, deniedReads, CatDenials.NONE, List.of(),
			platform, environment, requestAccess, ParentPolicy.UNSANDBOXED, null);
		// A grant of evidence would replace or outrank the denial of the same path, or of a folder around it
		LaunchDenials launchDenials = LaunchDenials.of(deniedReads, CatDenials.NONE, ParentPolicy.UNSANDBOXED,
			nestedSession.directory().toAbsolutePath());
		List<Path> evidence = RealPaths.findOutside(launchDenials.uncovered(realPaths(readOnlyEvidence)),
			findPrivatePaths(nestedSession, platform, environment, requestAccess, null));
		List<Path> sessionReadOnly = sessionReadOnly(nestedSession, evidence, requestAccess, linkTargets, List.of());
		return CodexConnectionConfiguration.addSessionProfile(configuration, sessionReadOnly,
			sessionDeniedReads(manager, nestedSession, sessionReadOnly, deniedReads, platform, environment, requestAccess),
			CodexConnectionConfiguration.RUNNER_PERMISSION_PROFILE, List.of(nestedSession.directory().resolve("project")));
	}

	/**
	 * Returns the completed files and directories that a session may read but not change where no policy bounds it and no
	 * policy lets it write a target of its project's links: the caller's read-only evidence, the real files and
	 * directories that the links of the nested session's project lead to outside it, and the nested session's responses
	 * directory when the session may request sessions, so that a link that the session plants there cannot redirect the
	 * runner's answers.
	 *
	 * @param nestedSession    the session's nested session
	 * @param readOnlyEvidence the completed evidence directories and files that the caller lets the session read
	 * @param requestAccess    the session's access to requested sessions, or {@code null} if it may request none
	 * @return the files and directories
	 * @throws NullPointerException if {@code nestedSession} or {@code readOnlyEvidence} are null
	 * @throws IOException          if the nested session's project cannot be listed
	 */
	public static List<Path> sessionReadOnly(NestedSession nestedSession, List<Path> readOnlyEvidence,
		SessionRequestAccess requestAccess) throws IOException
	{
		requireThat(nestedSession, "nestedSession").isNotNull();
		return sessionReadOnly(nestedSession, readOnlyEvidence, requestAccess,
			NestedSessionManager.outsideLinkTargets(nestedSession.directory().resolve("project")), List.of());
	}

	/**
	 * Returns the completed files and directories that a session may read but not change: the caller's read-only
	 * evidence, the granted targets of its project's links that it does not write, and the nested session's responses
	 * directory when the session may request sessions.
	 *
	 * @param nestedSession    the session's nested session
	 * @param readOnlyEvidence the completed evidence directories and files that the caller lets the session read
	 * @param requestAccess    the session's access to requested sessions, or {@code null} if it may request none
	 * @param linkTargets      the targets of the project's links that the session is granted
	 * @param writableTargets  the targets among {@code linkTargets} that the session writes
	 * @return the files and directories
	 * @throws NullPointerException if any of the arguments other than {@code requestAccess} are null
	 */
	private static List<Path> sessionReadOnly(NestedSession nestedSession, List<Path> readOnlyEvidence,
		SessionRequestAccess requestAccess, List<Path> linkTargets, List<Path> writableTargets)
	{
		requireThat(nestedSession, "nestedSession").isNotNull();
		requireThat(readOnlyEvidence, "readOnlyEvidence").isNotNull();
		requireThat(linkTargets, "linkTargets").isNotNull();
		requireThat(writableTargets, "writableTargets").isNotNull();
		List<Path> result = new ArrayList<>(readOnlyEvidence);
		for (Path target : linkTargets)
		{
			if (!writableTargets.contains(target))
				result.add(target);
		}
		if (requestAccess != null)
			result.add(requestAccess.responses());
		return List.copyOf(result);
	}

	/**
	 * Returns the targets of the links in a nested session's project that the session is granted: the real files and
	 * directories that the links lead to outside the project, except each one that lies inside a path that the launch
	 * hides from the session, each file or directory that the caller denies the session reading, each one that the
	 * parent's policy denies reading and, where the parent's commands have a sandbox, each one that would open the
	 * folders of other requested sessions. Nor is it granted a target that a launch denial covers, as
	 * {@link LaunchDenials} describes, where the launch denials are the entries of {@code deniedReads} that
	 * {@code catDenials} does not hold and the read denials of {@code bound}. The launch hides the paths that
	 * {@link #sessionDeniedReads(NestedSessionManager, NestedSession, List, List, Platform, Map, SessionRequestAccess,
	 * ReadDenials, Path)} returns for a session without evidence whose caller denies it only {@code hiddenFiles}.
	 * <p>
	 * The first call for a nested session records the targets that it returns in the session's control folder, and each
	 * later call returns only targets that the record holds.
	 *
	 * @param manager        the nested-session manager
	 * @param nestedSession  the session's nested session
	 * @param deniedReads    the files and directories that the caller denies the session reading
	 * @param catDenials     the entries of {@code deniedReads} that only CAT's own options name
	 * @param hiddenFiles    the files and directories that the launch hides beside those that CAT always hides, such as
	 *                      copies of secrets
	 * @param platform       the platform that the session runs on
	 * @param environment    the caller's environment, which names the user's home and harness directories
	 * @param requestAccess  the session's access to requested sessions, or {@code null} if it may request none
	 * @param bound          the policy that bounds the session's
	 * @param harnessHome    the session's Codex home when it is a harness home, or {@code null}
	 * @return the targets, each real and absolute and none below another, in a stable order
	 * @throws NullPointerException if any of the arguments other than {@code requestAccess} and {@code harnessHome} are
	 *                              null
	 * @throws IOException          if the project cannot be listed, a symbolic link cannot be read, the session log
	 *                              directory cannot be created, or the record of granted targets cannot be read or
	 *                              written
	 */
	public static List<Path> grantedLinkTargets(NestedSessionManager manager, NestedSession nestedSession,
		List<Path> deniedReads, CatDenials catDenials, List<Path> hiddenFiles, Platform platform,
		Map<String, String> environment, SessionRequestAccess requestAccess, ParentPolicy bound, Path harnessHome)
		throws IOException
	{
		requireThat(manager, "manager").isNotNull();
		requireThat(nestedSession, "nestedSession").isNotNull();
		requireThat(deniedReads, "deniedReads").isNotNull();
		requireThat(catDenials, "catDenials").isNotNull();
		requireThat(hiddenFiles, "hiddenFiles").isNotNull();
		requireThat(bound, "bound").isNotNull();
		Path project = nestedSession.directory().resolve("project");
		Path sessionFolder = nestedSession.directory().toAbsolutePath();
		List<Path> targets;
		if (bound.sandboxed())
			targets = NestedSessionManager.grantableOutsideLinkTargets(project, sessionFolder);
		else
			targets = NestedSessionManager.outsideLinkTargets(project);
		List<Path> readable = NestedSessionManager.readableLinkTargets(withoutDeniedPaths(targets, deniedReads), bound,
			sessionFolder, sessionDeniedReads(manager, nestedSession, List.of(), hiddenFiles, platform, environment,
				requestAccess, ReadDenials.WHOLE_FOLDERS, harnessHome));
		return LinkGrantRecord.retainFirstGranted(sessionFolder,
			LaunchDenials.of(deniedReads, catDenials, bound, sessionFolder).uncovered(readable));
	}

	/**
	 * Returns the targets of a session's project links that the session's policy lets its commands write, which the
	 * session reaches as its caller does.
	 *
	 * @param linkTargets the targets of the project's links that the session is granted
	 * @param policy      the session's policy, or {@code null} if it lets the session write none of them
	 * @return the targets, in the order of {@code linkTargets}
	 * @throws NullPointerException if {@code linkTargets} is null
	 * @throws IOException          if a symbolic link in a path cannot be read
	 */
	private static List<Path> writableLinkTargets(List<Path> linkTargets, ChildPolicy policy) throws IOException
	{
		requireThat(linkTargets, "linkTargets").isNotNull();
		if (policy == null)
			return List.of();
		List<Path> writable = new ArrayList<>();
		for (Path target : linkTargets)
		{
			if (RealPaths.isInsideAny(target, policy.writeRoots()) && !RealPaths.isInsideAny(target, policy.writeDenials()))
				writable.add(target);
		}
		return writable;
	}

	/**
	 * Returns the files and directories that a session of a nested session must not read: those that the caller denies,
	 * every file and directory under the results folder except the session's project, home and
	 * evidence, the directory where Codex logs the session's events unless the session may request sessions, and every
	 * harness's login and configuration files in the session's home and in the user's home, as {@link
	 * SessionCommandLimits#harnessFiles(Map, Platform)} names them, except the {@code config.toml} of the session's own
	 * Codex home, which holds no login and from which CAT's {@code read-part} command reads the session's tool output
	 * limit. The session therefore cannot read the runner's records of its own nested session or of any other nested
	 * session, the workspace files of any nested session, any login, such as the user's own Codex and Claude logins, or
	 * the user's configuration. The method creates the session log directory, because the sandbox skips a denied path
	 * that does not exist yet; for the same reason, it leaves out a login or configuration file that does not exist.
	 * The session's key file, which its own Codex process reads through the token command, and the folder of the
	 * request server's login service, whose socket the token command reaches, are denied to the session's commands. The
	 * folder is denied also when the runner gets no socket and key for the service.
	 * <p>
	 * A session that may request sessions is not denied the session log directory, because the commands that it
	 * runs include the prompt optimizer's {@code nestedSession}, which reads the session's rollout there to learn that
	 * the user interrupted the session's turn. A session that may request none runs no such command, so it stays denied
	 * the record of its own events. Another Codex home holds each other session's log, so the results folder's denial
	 * keeps those hidden.
	 * <p>
	 * The result names the results folder, each directory that a symbolic link directly in it leads to, as {@link
	 * NestedSessionManager#findSessionRoots(Path)} lists them, and each directory that the caller denies rather than each
	 * path under them, which also denies the nested sessions that start after the session. It omits a path inside another
	 * directory that it names, except the session log directory and the denied files inside the session's home. Every
	 * platform's sandbox still lets the session read and write its project and home inside a denied directory, such as
	 * the project that holds the results folder, but the Linux sandbox would also hide read-only evidence there. The
	 * result therefore omits each directory that {@link #hiddenDirectories(NestedSessionManager, List, List, Platform,
	 * Map)} returns, which the app-server's bubblewrap hides instead, and the paths under it. A Linux session is instead
	 * denied each other file and directory under a denied directory that holds any of {@code readOnlyEvidence} by its own
	 * path. The runner starts no such session without bubblewrap, as {@link #sessionSandbox(Path, NestedSessionManager,
	 * NestedSession, List, List, Platform, Map, SessionRequestAccess, List)} describes. The responses of a session that
	 * may request sessions need no such listing: they lie below its response area, which on Linux the session may write,
	 * so Codex's sandbox shows them although the result names a whole directory that holds them.
	 * <p>
	 * A symbolic link can give one folder two names, such as a home folder that is reached through a link, or
	 * {@code ~/.cat/nested} as a link to another folder. The method therefore compares the denied directories with the
	 * paths that the session reaches by their real paths, and names the denied directories and the entries under them by
	 * those real paths.
	 *
	 * @param manager the nested-session manager
	 * @param nestedSession the session's nested session
	 * @param readOnlyEvidence the completed evidence directories and files that the session reads
	 * @param deniedReads the files and directories that the caller denies the session reading
	 * @param platform the platform that the session runs on
	 * @param environment the caller's environment, which names the user's home and harness directories
	 * @return the paths to deny, each once
	 * @throws NullPointerException if any of the arguments are null
	 * @throws IOException if a denied directory cannot be listed, a symbolic link in a path cannot be read, or the
	 *   session log directory cannot be created
	 */
	public static List<Path> sessionDeniedReads(NestedSessionManager manager, NestedSession nestedSession,
		List<Path> readOnlyEvidence, List<Path> deniedReads, Platform platform, Map<String, String> environment)
		throws IOException
	{
		return sessionDeniedReads(manager, nestedSession, readOnlyEvidence, deniedReads, platform, environment, null);
	}

	/**
	 * Returns the files and directories that a session of a nested session must not read, as
	 * {@link #sessionDeniedReads(NestedSessionManager, NestedSession, List, List, Platform, Map)} does, except that a
	 * session that may request sessions also keeps the nested session's requests directory and response area where the
	 * result names the entries under a directory. The nested session's responses directory is among
	 * {@code readOnlyEvidence}, as {@link #sessionReadOnly(NestedSession, List, SessionRequestAccess)} returns them.
	 *
	 * @param manager the nested-session manager
	 * @param nestedSession the session's nested session
	 * @param readOnlyEvidence the completed evidence directories and files that the session reads
	 * @param deniedReads the files and directories that the caller denies the session reading
	 * @param platform the platform that the session runs on
	 * @param environment the caller's environment, which names the user's home and harness directories
	 * @param requestAccess the session's access to requested sessions, or {@code null} if it may request none
	 * @return the paths to deny, each once
	 * @throws NullPointerException if any of the arguments other than {@code requestAccess} are null
	 * @throws IOException if a denied directory cannot be listed, a symbolic link in a path cannot be read, or the
	 *   session log directory cannot be created
	 */
	public static List<Path> sessionDeniedReads(NestedSessionManager manager, NestedSession nestedSession,
		List<Path> readOnlyEvidence, List<Path> deniedReads, Platform platform, Map<String, String> environment,
		SessionRequestAccess requestAccess) throws IOException
	{
		return sessionDeniedReads(manager, nestedSession, readOnlyEvidence, deniedReads, platform, environment,
			requestAccess, ReadDenials.WHOLE_FOLDERS);
	}

	/**
	 * Returns the files and directories that a session of a nested session must not read, as
	 * {@link #sessionDeniedReads(NestedSessionManager, NestedSession, List, List, Platform, Map, SessionRequestAccess)}
	 * does, except that a session that Codex runs in its {@code elevated} implementation is denied some folders entry by
	 * entry, beside the chain to its working folder: the nested session's results folder when the manager has a fixed
	 * slot, and each folder of all requested sessions, {@code ~/.cat/nested}, that {@code deniedReads} names and the
	 * nested session's folder lies below. Only the entries that are there when the method runs are denied.
	 *
	 * @param manager the nested-session manager
	 * @param nestedSession the session's nested session
	 * @param readOnlyEvidence the completed evidence directories and files that the session reads
	 * @param deniedReads the files and directories that the caller denies the session reading
	 * @param platform the platform that the session runs on
	 * @param environment the caller's environment, which names the user's home and harness directories
	 * @param requestAccess the session's access to requested sessions, or {@code null} if it may request none
	 * @param denials how Codex denies reads in the session, which is not {@link ReadDenials#NONE}
	 * @return the paths to deny, each once
	 * @throws NullPointerException if any of the arguments other than {@code requestAccess} are null
	 * @throws IOException if a denied directory cannot be listed, a symbolic link in a path cannot be read, or the
	 *   session log directory cannot be created
	 */
	public static List<Path> sessionDeniedReads(NestedSessionManager manager, NestedSession nestedSession,
		List<Path> readOnlyEvidence, List<Path> deniedReads, Platform platform, Map<String, String> environment,
		SessionRequestAccess requestAccess, ReadDenials denials) throws IOException
	{
		return sessionDeniedReads(manager, nestedSession, readOnlyEvidence, deniedReads, platform, environment,
			requestAccess, denials, null);
	}

	/**
	 * Returns the files and directories that a session of a nested session must not read, as the overload without
	 * {@code harnessHome} does, for a session whose Codex home is a harness home of the caller's choice when
	 * {@code harnessHome} is not null. The method creates nothing in that folder: it denies the folder's session logs
	 * only if they exist, and denies each of the folder's files that holds a login or configuration that exists,
	 * the {@code config.toml} too, which holds the user's own settings and so is no file that CAT wrote for the session
	 * to read.
	 *
	 * @param manager          the nested-session manager
	 * @param nestedSession    the session's nested session
	 * @param readOnlyEvidence the completed evidence directories and files that the session reads
	 * @param deniedReads      the files and directories that the caller denies the session reading
	 * @param platform         the platform that the session runs on
	 * @param environment      the caller's environment, which names the user's home and harness directories
	 * @param requestAccess    the session's access to requested sessions, or {@code null} if it may request none
	 * @param denials          how Codex denies reads in the session, which is not {@link ReadDenials#NONE}
	 * @param harnessHome      the session's Codex home when it is a harness home, or {@code null}
	 * @return the paths to deny, each once
	 * @throws NullPointerException if any of the arguments other than {@code requestAccess} and {@code harnessHome} are
	 *                              null
	 * @throws IOException          if a denied directory cannot be listed, a symbolic link in a path cannot be read, or
	 *                              the session log directory cannot be created
	 */
	public static List<Path> sessionDeniedReads(NestedSessionManager manager, NestedSession nestedSession,
		List<Path> readOnlyEvidence, List<Path> deniedReads, Platform platform, Map<String, String> environment,
		SessionRequestAccess requestAccess, ReadDenials denials, Path harnessHome) throws IOException
	{
		requireThat(denials, "denials").isNotNull();
		requireThat(manager, "manager").isNotNull();
		requireThat(nestedSession, "nestedSession").isNotNull();
		requireThat(readOnlyEvidence, "readOnlyEvidence").isNotNull();
		requireThat(deniedReads, "deniedReads").isNotNull();
		requireThat(platform, "platform").isNotNull();
		requireThat(environment, "environment").isNotNull();
		Path home = nestedSession.directory().resolve("home");
		List<Path> named = new ArrayList<>(readOnlyEvidence);
		named.add(nestedSession.directory().resolve("project"));
		named.add(home);
		if (requestAccess != null)
		{
			named.add(requestAccess.requests());
			named.add(requestAccess.responseArea());
		}
		List<Path> accessible = realPaths(named);
		List<Path> evidence = evidenceThatDenialsHide(readOnlyEvidence, requestAccess);
		Set<Path> result = new LinkedHashSet<>();
		List<Path> hidden = hiddenDirectories(manager, readOnlyEvidence, deniedReads, platform, environment);
		List<Path> nestedRoots = realPaths(nestedRootsAbove(nestedSession));
		List<Path> sessionRoots = realPaths(NestedSessionManager.findSessionRoots(manager.root()));
		for (Path directory : deniedDirectories(manager, deniedReads))
		{
			boolean isResultsFolderOfOneSlot = manager.hasFixedSlot() && sessionRoots.contains(directory);
			boolean listsBesideTheChain = denials == ReadDenials.BESIDE_THE_CHAIN &&
				(isResultsFolderOfOneSlot || nestedRoots.contains(directory)) &&
				NestedSessionManager.containsAny(directory, accessible);
			boolean hiddenByMounts = hidden.stream().anyMatch(directory::startsWith);
			// The mounts show again what the session reaches, so only the profile can deny a path inside it
			boolean shownByMounts = accessible.stream().anyMatch(directory::startsWith);
			if (hiddenByMounts && !shownByMounts)
				continue;
			if (platform.isLinux() && NestedSessionManager.containsAny(directory, evidence))
				result.addAll(NestedSessionManager.deniedReads(directory, accessible));
			else if (listsBesideTheChain)
			{
				// Windows denies through an entry that already exists, and denying the whole folder makes the working
				// folder's ancestors unreachable to the child that Codex starts. The folder's other entries are denied
				// instead. In the results folder, the control folder holds every file that CAT replaces later; what other
				// sessions add to a folder of requested sessions later stays readable
				result.addAll(NestedSessionManager.deniedReads(directory, accessible));
			}
			else
			{
				// Codex lists every denied path in the model's instructions and omits the rest of a long list, and the
				// omission led trial agents to refuse reading their own project
				result.add(directory);
			}
		}
		// A directory inside another denied one adds nothing, as the outer denial hides it, unless the session reaches a
		// folder between the two
		Set<Path> listed = Set.copyOf(result);
		result.removeIf(path -> listed.stream().anyMatch(other -> !other.equals(path) && path.startsWith(other) &&
			accessible.stream().noneMatch(reached -> !reached.equals(other) && reached.startsWith(other) &&
				path.startsWith(reached))));
		// The runner creates nothing in a harness home, so its logs are denied only once Codex has made them
		if (harnessHome == null)
			Files.createDirectories(sessionCodexFolder(nestedSession, null).resolve("sessions"));
		result.addAll(findPrivatePaths(nestedSession, platform, environment, requestAccess, harnessHome));
		return List.copyOf(result);
	}

	/**
	 * Returns the read-only evidence that a denial of a whole directory that holds it would hide from the session. What
	 * lies below the response area of a session that may request sessions, such as the responses to its requests, is not
	 * such evidence: Codex's Linux sandbox shows it, because on Linux the session may write the response area.
	 *
	 * @param readOnlyEvidence the directories and files that the session reads
	 * @param requestAccess    the session's access to requested sessions, or {@code null} if it may request none
	 * @return the real paths of that evidence
	 * @throws NullPointerException if {@code readOnlyEvidence} or any of its elements are null
	 * @throws IOException          if a symbolic link in a path cannot be read
	 */
	private static List<Path> evidenceThatDenialsHide(List<Path> readOnlyEvidence, SessionRequestAccess requestAccess)
		throws IOException
	{
		requireThat(readOnlyEvidence, "readOnlyEvidence").isNotNull();
		List<Path> evidence = realPaths(readOnlyEvidence);
		if (requestAccess == null)
			return evidence;
		Path responseArea = RealPaths.resolve(requestAccess.responseArea().toAbsolutePath());
		return evidence.stream().filter(path -> !path.startsWith(responseArea)).toList();
	}

	/**
	 * Returns the Codex home that a session runs with.
	 *
	 * @param nestedSession the session's nested session
	 * @param harnessHome   the session's Codex home when it is a harness home, or {@code null}
	 * @return {@code harnessHome}, or else the Codex folder of the session's own home
	 */
	private static Path sessionCodexFolder(NestedSession nestedSession, Path harnessHome)
	{
		if (harnessHome != null)
			return harnessHome;
		return nestedSession.directory().resolve("home").resolve(CodexAuthentication.FOLDER);
	}

	/**
	 * Returns the files and directories that CAT hides from a session because they hold a login, configuration or session
	 * records: the session's own session logs unless it may request sessions, the harness files of the caller's and the
	 * session's homes, the key file of a session that has a Codex home of its own, and the login service's folder.
	 *
	 * @param nestedSession the session's nested session
	 * @param platform      the platform that the session runs on
	 * @param environment   the caller's environment, which names the user's home and harness directories
	 * @param requestAccess the session's access to requested sessions, or {@code null} if it may request none
	 * @param harnessHome   the session's Codex home when it is a harness home, or {@code null}
	 * @return the paths, each once; those of files and directories that do not exist are left out, apart from the login
	 *   service's folder
	 */
	private static List<Path> findPrivatePaths(NestedSession nestedSession, Platform platform,
		Map<String, String> environment, SessionRequestAccess requestAccess, Path harnessHome)
	{
		Set<Path> result = new LinkedHashSet<>();
		Path home = nestedSession.directory().resolve("home");
		Path codexFolder = sessionCodexFolder(nestedSession, harnessHome);
		// The session's events are the same record as the nested session's artifacts, kept by Codex instead of the runner.
		// A session that may request sessions runs the prompt optimizer's commands, whose run command reads the session's
		// rollout here to learn that the user interrupted the session's turn
		Path sessionLogs = codexFolder.resolve("sessions");
		if ((requestAccess == null || !requestAccess.allowsRequests()) && Files.exists(sessionLogs))
			result.add(sessionLogs);
		// The Codex process reads the logins and configuration itself; the sandbox confines only the commands that the
		// session runs
		Map<String, String> commandEnvironment = new HashMap<>(SessionCommandLimits.homeEnvironment(home, platform));
		commandEnvironment.put(CODEX_HOME, codexFolder.toString());
		List<Path> harnessFiles = new ArrayList<>(SessionCommandLimits.harnessFiles(environment, platform));
		harnessFiles.addAll(SessionCommandLimits.harnessFiles(commandEnvironment, platform));
		// CAT's read-part command reads the session's tool output limit from the session's configuration. Any login in
		// the session's Codex folder stays denied: a Codex process that a command starts, such as a prompt optimizer's
		// session, starts through CAT's runner, which takes the credential from the source home itself
		Set<Path> readable = Set.of(configuration(codexFolder));
		if (harnessHome != null)
			readable = Set.of();
		for (Path file : harnessFiles)
		{
			if (readable.contains(file))
				continue;
			if (Files.exists(file, NOFOLLOW_LINKS))
				result.add(file);
		}
		// The session's own Codex process runs the token command that prints its key file; its commands may not read it
		Path keyFile = CodexAuthentication.keyFile(codexFolder);
		if (harnessHome == null && Files.exists(keyFile, NOFOLLOW_LINKS))
			result.add(keyFile);
		// The token command reaches the request server's login service through its socket; the session's commands may
		// not, so that only the token command presents the session's credential. A runner that gets no socket is denied the
		// folder too, because the service listens there for the other sessions
		CodexLoginService.findFolder(environment).ifPresent(result::add);
		return List.copyOf(result);
	}

	/**
	 * Returns the directories that the bubblewrap around a Linux session's app-server hides: each directory that the
	 * caller denies, and the results folder, that holds read-only evidence, except one inside another. The Linux
	 * sandbox of Codex hides read-only paths inside a directory that a permission profile denies, so such a directory
	 * cannot be denied in the profile. Denying each other path under it instead made the profile of an evaluator that ran
	 * beside thousands of nested sessions too long for Codex to pass to its sandbox helper, which then failed to start
	 * the evaluator's thread.
	 *
	 * @param manager          the nested-session manager
	 * @param readOnlyEvidence the completed evidence directories and files that the session reads
	 * @param deniedReads      the files and directories that the caller denies the session reading
	 * @param platform         the platform that the session runs on
	 * @param environment      the caller's environment, whose {@code PATH} names bubblewrap
	 * @return the real paths of the directories, each once, or none if the session does not run on Linux or the
	 *   {@code PATH} has no bubblewrap
	 * @throws NullPointerException if any of the arguments are null
	 * @throws IOException          if a symbolic link in a path cannot be read
	 */
	public static List<Path> hiddenDirectories(NestedSessionManager manager, List<Path> readOnlyEvidence,
		List<Path> deniedReads, Platform platform, Map<String, String> environment) throws IOException
	{
		requireThat(manager, "manager").isNotNull();
		requireThat(readOnlyEvidence, "readOnlyEvidence").isNotNull();
		requireThat(deniedReads, "deniedReads").isNotNull();
		requireThat(platform, "platform").isNotNull();
		requireThat(environment, "environment").isNotNull();
		if (!platform.isLinux() || bubblewrap(environment).isEmpty())
			return List.of();
		List<Path> holding = deniedDirectoriesHolding(manager, readOnlyEvidence, deniedReads);
		// Bubblewrap cannot mount over a directory inside one that it already replaced with an empty one
		return holding.stream().
			filter(path -> holding.stream().noneMatch(other -> !other.equals(path) && path.startsWith(other))).
			toList();
	}

	/**
	 * Returns the directories that a session must not read as a whole, as
	 * {@link #deniedDirectories(NestedSessionManager, List)} lists them, that hold any of its read-only paths.
	 *
	 * @param manager     the nested-session manager
	 * @param readOnly    the files and directories that the session may read but not change
	 * @param deniedReads the files and directories that the caller denies the session reading
	 * @return the real paths of the directories, in the order of
	 *   {@link #deniedDirectories(NestedSessionManager, List)}
	 * @throws IOException if a symbolic link in a path cannot be read
	 */
	private static List<Path> deniedDirectoriesHolding(NestedSessionManager manager, List<Path> readOnly,
		List<Path> deniedReads) throws IOException
	{
		List<Path> reached = realPaths(readOnly);
		List<Path> holding = new ArrayList<>();
		for (Path directory : deniedDirectories(manager, deniedReads))
		{
			if (NestedSessionManager.containsAny(directory, reached))
				holding.add(directory);
		}
		return holding;
	}

	/**
	 * Returns the directories that a session must not read as a whole: those that the caller denies, followed by the
	 * results folder and each directory that a symbolic link directly in it leads to.
	 *
	 * @param manager     the nested-session manager
	 * @param deniedReads the files and directories that the caller denies the session reading
	 * @return the real paths of the directories, each once
	 * @throws IOException if a symbolic link in a path cannot be read
	 */
	private static List<Path> deniedDirectories(NestedSessionManager manager, List<Path> deniedReads)
		throws IOException
	{
		List<Path> directories = new ArrayList<>(deniedReads);
		directories.addAll(NestedSessionManager.findSessionRoots(manager.root()));
		return realPaths(directories);
	}

	/**
	 * Returns the real paths of files and directories, so that two names of one of them compare equal.
	 *
	 * @param paths the paths, which need not exist
	 * @return the real paths, each once, in the order of {@code paths}
	 * @throws IOException if a symbolic link in a path cannot be read
	 */
	private static List<Path> realPaths(List<Path> paths) throws IOException
	{
		return RealPaths.resolveAll(paths.stream().map(Path::toAbsolutePath).toList());
	}

	/**
	 * Returns the paths that are none of the files and directories that a session is denied reading. A path inside a
	 * denied directory is returned.
	 *
	 * @param paths   the paths, which need not exist
	 * @param denials the files and directories that the session must not read
	 * @return the paths of {@code paths} whose real path is the real path of no denial, in their order
	 * @throws IOException if a symbolic link in a path cannot be read
	 */
	private static List<Path> withoutDeniedPaths(List<Path> paths, List<Path> denials) throws IOException
	{
		Set<Path> denied = Set.copyOf(realPaths(denials));
		List<Path> result = new ArrayList<>();
		for (Path path : paths)
		{
			if (!denied.contains(RealPaths.resolve(path.toAbsolutePath())))
				result.add(path);
		}
		return result;
	}

	/**
	 * Adds to the paths that a session's thread is denied reading each denial that lies inside a path that the session is
	 * granted.
	 *
	 * @param denied  the paths that the thread is denied reading
	 * @param denials the denials that may lie inside a granted path
	 * @param granted the files and directories that the session is granted
	 * @return {@code denied} followed by the real paths of those denials that it does not hold
	 * @throws IOException if a symbolic link in a path cannot be read
	 */
	private static List<Path> withDenialsInside(List<Path> denied, List<Path> denials, List<Path> granted)
		throws IOException
	{
		List<Path> grants = realPaths(granted);
		Set<Path> result = new LinkedHashSet<>(denied);
		for (Path denial : realPaths(denials))
		{
			if (RealPaths.isInsideAny(denial, grants))
				result.add(denial);
		}
		return List.copyOf(result);
	}

	/**
	 * Installs CAT, when requested, and each trial plugin into an isolated Codex home, each from a marketplace of its
	 * own. Ordinary trial plugins start without inherited hook approvals. The native binding step verifies their
	 * approvals after installation.
	 * <p>
	 * Installing CAT also writes into the isolated home the entries that CAT's installer writes for the installed
	 * plugin version: the execution-policy rules for its installer and request server, and the hash of each of its
	 * hooks in {@code config.toml}, which replaces a copied approval that the version's hooks no longer match. The
	 * installer's other entries, which cover the user's sandbox mode, read-only files, capacity locks and the other
	 * harness's installation, are left out: the nested session's own sandbox policy covers its files, and the nested
	 * session shares neither locks nor an installation with the user's.
	 * <p>
	 * Each installed copy of a plugin gets its launcher argument file, as {@link LauncherArgumentFile#writeOrReport}
	 * writes it, before anything runs from the copy or reads its files. A copy whose file cannot be written, or that
	 * Codex's install records do not lead to, keeps launchers that pass Java its options on the command line.
	 *
	 * @param executable the Codex executable
	 * @param artifact the complete Codex artifact, which is installed as CAT
	 * @param installCat {@code true} to install CAT
	 * @param trialPlugins the trial plugins, each installed under its manifest's name
	 * @param hostHome the user's Codex home, whose configuration holds the hook approvals
	 * @param isolatedHome the isolated Codex home
	 * @param isolatedEnvironment the isolated environment, which seeding CAT's curated plugin cache runs in
	 * @param executables runs Git while seeding CAT's curated plugin cache
	 * @param replacer replaces the rules file and {@code config.toml}
	 * @param commands runs the commands that add each marketplace and each plugin
	 * @param notices receives one line for each problem that leaves a plugin copy without its launcher argument file
	 * @throws NullPointerException if any of the arguments are null
	 * @throws IllegalArgumentException if {@code executable} is blank
	 * @throws IOException if a plugin's manifest cannot be read, a configuration or marketplace cannot be written, CAT's
	 *   agents cannot be copied, a command fails, or Codex did not install exactly one copy of CAT
	 */
	public static void installPlugins(String executable, Path artifact, boolean installCat, List<Path> trialPlugins,
		Path hostHome, Path isolatedHome, Map<String, String> isolatedEnvironment, ExecutableFiles executables,
		FileReplacer replacer, SetupCommands commands, PrintWriter notices) throws IOException
	{
		requireThat(executable, "executable").isNotBlank();
		requireThat(artifact, "artifact").isNotNull();
		requireThat(trialPlugins, "trialPlugins").isNotNull();
		requireThat(hostHome, "hostHome").isNotNull();
		requireThat(isolatedHome, "isolatedHome").isNotNull();
		requireThat(isolatedEnvironment, "isolatedEnvironment").isNotNull();
		requireThat(executables, "executables").isNotNull();
		requireThat(replacer, "replacer").isNotNull();
		requireThat(commands, "commands").isNotNull();
		requireThat(notices, "notices").isNotNull();
		Path hostConfiguration = configuration(hostHome);
		Path isolatedConfiguration = configuration(isolatedHome);
		List<String> names = new ArrayList<>();
		for (Path trialPlugin : trialPlugins)
		{
			String name = PluginManifest.name(trialPlugin, MANIFEST);
			names.add(name);
		}
		if (installCat)
		{
			CodexConnectionConfiguration.copyTrustedCatHooks(hostConfiguration, isolatedConfiguration);
			CodexCuratedPluginCache.seed(hostHome, isolatedHome, isolatedEnvironment, executables);
			// Codex resolves custom agents from CODEX_HOME/agents, not the installed plugin. Copy the definitions from
			// this nested session's artifact so delegated agents receive the same CAT contract as the primary isolated
			// process, rather than an unrelated version from the host's global Codex home.
			CodexAgents.install(artifact, isolatedHome);
			Path marketplace = CodexMarketplace.create(artifact, new CodexInstallation(isolatedHome.toAbsolutePath()));
			List<List<String>> pluginCommands = pluginSetupCommands(executable, marketplace);
			commands.execute(pluginCommands.get(0), "marketplace-add");
			commands.execute(pluginCommands.get(1), "plugin-add");
			// Before the hooks' hashes are computed below, because each covers every file of the plugin
			writeArgumentFiles(isolatedHome, CAT_PLUGIN_ID, replacer, notices);
			installPermissions(isolatedHome, isolatedEnvironment, replacer);
			// The installation has no installer policy; the marker lets its installer report the installed version
			Path marker = new CodexInstallation(isolatedHome.toAbsolutePath()).runnerMarker();
			Files.createDirectories(marker.getParent());
			Files.writeString(marker, "");
		}
		for (int i = 0; i < trialPlugins.size(); ++i)
		{
			String name = names.get(i);
			Path marketplace = CodexMarketplace.create(trialPlugins.get(i), name, name, isolatedHome);
			List<List<String>> pluginCommands = pluginSetupCommands(executable, marketplace, name);
			// Each plugin's steps are named after it, so that the nested session's log tells the plugins apart
			commands.execute(pluginCommands.get(0), "trial-plugin-" + name + "-marketplace-add");
			commands.execute(pluginCommands.get(1), "trial-plugin-" + name + "-add");
			writeArgumentFiles(isolatedHome, name + "@" + name, replacer, notices);
		}
	}

	/**
	 * Writes the launcher argument file of each copy of a plugin that Codex installed into an isolated home, or reports
	 * why no file was written.
	 *
	 * @param isolatedHome the isolated Codex home
	 * @param pluginId     the plugin, as {@code name@marketplace}
	 * @param replacer     puts each file in place
	 * @param notices      receives one line for each problem that leaves a copy without its file
	 */
	static void writeArgumentFiles(Path isolatedHome, String pluginId, FileReplacer replacer, PrintWriter notices)
	{
		List<Path> copies;
		try
		{
			copies = InstalledPlugins.of(isolatedHome.toAbsolutePath().normalize(), pluginId);
		}
		catch (IOException e)
		{
			notices.println("CAT could not find the copies of " + pluginId + " that Codex installed, so their " +
				"launchers pass Java its options on the command line: " + e.getMessage());
			return;
		}
		if (copies.isEmpty())
		{
			notices.println("CAT found no copy of " + pluginId + " that Codex installed into " + isolatedHome +
				", so no launcher argument file was written for it");
			return;
		}
		for (Path copy : copies)
			LauncherArgumentFile.writeOrReport(copy, replacer, notices);
	}

	/**
	 * Transfers approvals only between original and trial installations observed by native Codex: a copy of an installed
	 * plugin, or CAT built from the project. A copy of the installed CAT and CAT built from the project inherit the
	 * approval of each hook whose declaration equals the approved one; a copy of any other plugin must also hold the
	 * approved installation's files.
	 *
	 * @param inputs the installed trial copies with their original IDs, when known
	 * @param hostHome the host Codex home
	 * @param isolatedHome the trial Codex home
	 * @param project the source project
	 * @param worktree the trial project
	 * @param scratch the trial's writable temporary directory
	 * @param codex the Codex program that the runner starts, which also lists the hooks
	 * @param bound  the policy that bounds the launch
	 * @param environment the launcher environment
	 * @param scope the runner's process services
	 * @param notices receives one line if a trial plugin is CAT's and declares hooks, but none of them gets an approval
	 * @return the transferred keys and full hashes, to verify before creating a thread
	 * @throws NullPointerException if any of the arguments are null
	 * @throws IOException if an approval source or native observation cannot be verified
	 */
	public static Map<String, String> copyBoundTrialHooks(List<TrialPluginInput> inputs, Path hostHome,
		Path isolatedHome, Path project, Path worktree, Path scratch, HarnessExecutable codex, ChildPolicy bound,
		Map<String, String> environment, AbstractHarnessRunnerScope scope, PrintWriter notices) throws IOException
	{
		requireThat(inputs, "inputs").isNotNull();
		requireThat(hostHome, "hostHome").isNotNull();
		requireThat(isolatedHome, "isolatedHome").isNotNull();
		requireThat(project, "project").isNotNull();
		requireThat(worktree, "worktree").isNotNull();
		requireThat(scratch, "scratch").isNotNull();
		requireThat(codex, "codex").isNotNull();
		requireThat(bound, "bound").isNotNull();
		requireThat(environment, "environment").isNotNull();
		requireThat(scope, "scope").isNotNull();
		requireThat(notices, "notices").isNotNull();
		TrialHookEvidence evidence = inspectTrialHooks(inputs, hostHome, isolatedHome, project, worktree, scratch,
			codex, bound.asParentPolicy(), environment, linuxBubblewrap(bound, environment), scope);
		Map<String, String> hashes = new LinkedHashMap<>();
		for (CodexPluginHooks.Binding binding : evidence.bindings())
			hashes.put(binding.trialKey(), binding.hash());
		CodexConnectionConfiguration.copyBoundHooks(configuration(isolatedHome), hashes);
		for (TrialPluginInput input : unboundCatPlugins(inputs, hashes.keySet(), scope.json()))
			reportUnboundCatHooks(evidence.causes().get(approvalId(input)), "", notices);
		return hashes;
	}

	/**
	 * Returns the trial hook approvals that a resumed nested session runs with, which are the ones that its start
	 * copied. When the session has no approval of CAT's hooks, their state in the user's Codex is checked again at the
	 * resume and reported.
	 *
	 * @param inputs       the trial plugins that the start installed
	 * @param hookBindings the start's record of the trial hook approvals
	 * @param hostHome     the host Codex home
	 * @param isolatedHome the nested session's Codex home
	 * @param project      the source project
	 * @param scratch      the session's writable temporary directory
	 * @param codex        the Codex program that the runner starts, which also lists the hooks
	 * @param installCat   {@code true} if CAT is installed in the session
	 * @param bound        the policy that bounds the launch
	 * @param environment  the launcher environment
	 * @param scope        the runner's process services
	 * @param notices      receives one line if a trial plugin is CAT's and declares hooks, but the session has no
	 *                     approval of any of them, or if that cannot be checked
	 * @return the keys and full hashes to verify before resuming the thread
	 * @throws NullPointerException if any of the arguments are null
	 * @throws IOException          if the retained approvals cannot be tied to the start
	 */
	public static Map<String, String> resumeBoundTrialHooks(List<TrialPluginInput> inputs, Path hookBindings,
		Path hostHome, Path isolatedHome, Path project, Path scratch, HarnessExecutable codex, boolean installCat,
		ChildPolicy bound, Map<String, String> environment, AbstractHarnessRunnerScope scope, PrintWriter notices)
		throws IOException
	{
		requireThat(inputs, "inputs").isNotNull();
		requireThat(hookBindings, "hookBindings").isNotNull();
		requireThat(hostHome, "hostHome").isNotNull();
		requireThat(isolatedHome, "isolatedHome").isNotNull();
		requireThat(project, "project").isNotNull();
		requireThat(scratch, "scratch").isNotNull();
		requireThat(codex, "codex").isNotNull();
		requireThat(bound, "bound").isNotNull();
		requireThat(environment, "environment").isNotNull();
		requireThat(scope, "scope").isNotNull();
		requireThat(notices, "notices").isNotNull();
		JsonMapper json = scope.json();
		Map<String, String> approvals = CodexPluginHooks.resumeBindings(json, hookBindings,
			CodexConnectionConfiguration.configuredHookApprovals(configuration(isolatedHome)), installCat);
		// Outside the try, so that a refusal of bubblewrap stops the resume
		Optional<CodexHookConfinement> confinement = linuxBubblewrap(bound, environment);
		try
		{
			List<TrialPluginInput> unbound = unboundCatPlugins(inputs, approvals.keySet(), json);
			Map<String, CodexUnboundHooksCause> causes = resumeCauses(unbound, hostHome, project, scratch, codex,
				bound.asParentPolicy(), environment, confinement, scope);
			for (TrialPluginInput input : unbound)
			{
				reportUnboundCatHooks(causes.get(approvalId(input)),
					" A resumed session keeps the approvals that its start copied, so start a new session afterwards.",
					notices);
			}
		}
		catch (IOException e)
		{
			// The session runs its installed copies, so a source folder that has since changed or gone must not stop it
			notices.println("codex-runner could not check whether CAT's hooks run in the resumed session. " +
				e.getMessage());
		}
		return approvals;
	}

	/**
	 * Returns why a resumed session has no approval of the hooks of some of its trial plugins, as the user's Codex
	 * reports them at the resume.
	 *
	 * @param unbound     the trial plugins whose hooks have no approval, which may be none
	 * @param hostHome    the host Codex home
	 * @param project     the source project
	 * @param scratch     the session's writable temporary directory
	 * @param codex       the Codex program that the runner starts
	 * @param policy      the authenticated parent policy
	 * @param environment the launcher environment
	 * @param confinement the sandbox that confines Codex, or empty if this platform has none
	 * @param scope       the runner's process services
	 * @return each cause by the ID of the owner's installation whose approvals the plugin inherits
	 * @throws IOException if a trial plugin's manifest cannot be read
	 */
	private static Map<String, CodexUnboundHooksCause> resumeCauses(List<TrialPluginInput> unbound, Path hostHome,
		Path project, Path scratch, HarnessExecutable codex, ParentPolicy policy, Map<String, String> environment,
		Optional<CodexHookConfinement> confinement, HarnessRunnerScope scope) throws IOException
	{
		List<ApprovalSource> approvable = approvalSources(unbound);
		try
		{
			return readOwnerHooks(approvable, hostHome, project, scratch, codex, policy, environment, confinement,
				scope).causes();
		}
		catch (IOException _)
		{
			// The session runs without these hooks whether or not Codex answers, so the failure must not stop it. The
			// failure's text may quote the user's configuration, which the notice must not.
			return sameCause(approvable, new CodexUnboundHooksCause.ListingFailed());
		}
	}

	/**
	 * Returns the trial plugins that are CAT's and declare hooks, but none of whose hooks got an approval.
	 *
	 * @param inputs    the installed trial plugins
	 * @param boundKeys the trial hook keys that got an approval
	 * @param json      the JSON mapper
	 * @return the plugins, in the order of {@code inputs}
	 * @throws IOException if a trial plugin's manifest or hooks cannot be read
	 */
	private static List<TrialPluginInput> unboundCatPlugins(List<TrialPluginInput> inputs, Set<String> boundKeys,
		JsonMapper json) throws IOException
	{
		List<TrialPluginInput> unbound = new ArrayList<>();
		for (TrialPluginInput input : inputs)
		{
			String repository = PluginManifest.repository(input.path(), MANIFEST).orElse(null);
			if (!PluginInfo.isCatRepository(repository) || !CodexHookApprovals.declaresHooks(input.path(), json))
				continue;
			String name = PluginManifest.name(input.path(), MANIFEST);
			String trialKeyPrefix = name + "@" + name + ":";
			if (boundKeys.stream().noneMatch(key -> key.startsWith(trialKeyPrefix)))
				unbound.add(input);
		}
		return unbound;
	}

	/**
	 * Writes one line that says that CAT's hooks do not run in the session and why, so that the session does not look
	 * like one that runs them.
	 *
	 * @param cause      why the session has no approval of the hooks
	 * @param afterCause what the line says after the cause, which is empty or starts with a space
	 * @param notices    receives the line
	 */
	private static void reportUnboundCatHooks(CodexUnboundHooksCause cause, String afterCause, PrintWriter notices)
	{
		notices.println("codex-runner copied no approval of CAT's hooks into the session's Codex home, so CAT's " +
			"hooks do not run in this session. " + cause.explanation() + afterCause);
	}

	/**
	 * Resolves the native hook records that an installed trial can inherit from the owner's approved plugins. CAT built
	 * from the project and a copy of the installed CAT inherit the approvals of the owner's installed CAT by hook
	 * declaration hash alone, because their files differ from the installed ones: the project's build differs, and a
	 * copy has its own launcher argument file and no startup cache. The manifest of each names CAT's repository, and the
	 * copy's installed ID is {@code cat@cat}. A copy of any other installed plugin inherits the approval of each hook
	 * whose full hash, including the plugin's artifact hash, equals the original's. A copy whose manifest name differs
	 * from its installed ID inherits none, and neither does any other plugin that the project builds.
	 *
	 * @param inputs the installed trial copies with their original IDs, when known
	 * @param hostHome the host Codex home
	 * @param isolatedHome the trial Codex home with the plugins installed
	 * @param project the original project, as opened by the owner
	 * @param worktree the copied trial project
	 * @param scratch the caller's writable temporary directory
	 * @param codex the Codex program that installed the plugins, which also lists their hooks
	 * @param policy the authenticated parent policy
	 * @param environment the launcher environment
	 * @param confinement the sandbox that confines Codex, or empty if this platform has none
	 * @param scope services for the native process
	 * @return the exact bound pairs, with their native records, and why a plugin may have none
	 * @throws IOException if a protected source or native observation cannot be verified
	 */
	static TrialHookEvidence inspectTrialHooks(List<TrialPluginInput> inputs, Path hostHome,
		Path isolatedHome, Path project, Path worktree, Path scratch, HarnessExecutable codex, ParentPolicy policy,
		Map<String, String> environment, Optional<CodexHookConfinement> confinement, HarnessRunnerScope scope)
		throws IOException
	{
		OwnerHooks owner = readOwnerHooks(approvalSources(inputs), hostHome, project, scratch, codex, policy,
			environment, confinement, scope);
		if (owner.listing().isEmpty())
			return new TrialHookEvidence(List.of(), Map.of(), owner.causes());
		OwnerListing listing = owner.listing().orElseThrow();
		Map<String, JsonNode> trialRecords = CodexHookInspection.readTrial(isolatedHome, worktree.toRealPath(),
			scratch, listing.sandbox(), listing.codex(), policy, featureFlags(true), environment, scope);
		List<CodexPluginHooks.Binding> matched = new ArrayList<>();
		for (ApprovalSource source : listing.sources())
		{
			String declared = source.originalId();
			String name = PluginManifest.name(source.input().path(), MANIFEST);
			if (source.input().installedId().isPresent() && !declared.startsWith(name + "@"))
				continue;
			String trialId = name + "@" + name;
			CodexPluginHooks.Installation original = new CodexPluginHooks.Installation(declared,
				listing.roots().get(declared));
			CodexPluginHooks.Installation isolated = new CodexPluginHooks.Installation(trialId,
				pluginRoots(isolatedHome, trialId));
			if (source.sameArtifact())
				matched.addAll(CodexPluginHooks.bind(listing.records(), trialRecords, original, isolated, listing.approvals()));
			else
			{
				matched.addAll(CodexPluginHooks.bindDeclarations(listing.records(), trialRecords, original, isolated,
					listing.approvals()));
			}
		}
		return new TrialHookEvidence(matched, listing.records(), owner.causes());
	}

	/**
	 * Returns the trial plugins whose hooks can inherit the owner's approvals, and whether a hook of each must have the
	 * original's full hash or only its declaration hash.
	 *
	 * @param inputs the trial plugins
	 * @return the copies of installed plugins and CAT built from the project; a copy of the installed CAT and CAT built
	 *   from the project need only the declaration hash
	 * @throws IOException if a trial plugin's manifest cannot be read
	 */
	private static List<ApprovalSource> approvalSources(List<TrialPluginInput> inputs) throws IOException
	{
		List<ApprovalSource> approvable = new ArrayList<>();
		for (TrialPluginInput input : inputs)
		{
			String originalId = approvalId(input);
			boolean isCat = PluginInfo.isCatRepository(PluginManifest.repository(input.path(), MANIFEST).orElse(null));
			boolean runsInPlaceOfInstalledCat = isCat && originalId.equals(CAT_PLUGIN_ID);
			if (input.installedId().isPresent() || isCat)
				approvable.add(new ApprovalSource(input, originalId, !runsInPlaceOfInstalledCat));
		}
		return approvable;
	}

	/**
	 * Returns the ID of the owner's installation whose approvals a trial plugin inherits.
	 *
	 * @param input a copy of an installed plugin, or CAT's own plugin built from the project
	 * @return the installation's native plugin and marketplace ID
	 */
	private static String approvalId(TrialPluginInput input)
	{
		return input.installedId().orElse(CAT_PLUGIN_ID);
	}

	/**
	 * Asks the owner's Codex about the hooks of the installations whose approvals the trial plugins can inherit, unless
	 * no answer could give them an approval.
	 *
	 * @param approvable  the trial plugins whose hooks can inherit approvals
	 * @param hostHome    the host Codex home
	 * @param project     the original project, as opened by the owner
	 * @param scratch     the caller's writable temporary directory
	 * @param codex       the Codex program to ask
	 * @param policy      the authenticated parent policy
	 * @param environment the launcher environment
	 * @param confinement the sandbox that confines Codex, or empty if this platform has none
	 * @param scope       services for the native process
	 * @return why each installation's approvals may not be copied, and the owner's listing if Codex was asked
	 * @throws IOException if a protected source or native observation cannot be verified
	 */
	private static OwnerHooks readOwnerHooks(List<ApprovalSource> approvable, Path hostHome, Path project,
		Path scratch, HarnessExecutable codex, ParentPolicy policy, Map<String, String> environment,
		Optional<CodexHookConfinement> confinement, HarnessRunnerScope scope) throws IOException
	{
		if (approvable.isEmpty())
			return OwnerHooks.notAsked(Map.of());
		if (confinement.isEmpty())
			return OwnerHooks.notAsked(sameCause(approvable, new CodexUnboundHooksCause.NoBubblewrap()));
		CodexHookConfinement sandbox = confinement.orElseThrow();
		Path configuration = configuration(hostHome);
		if (!policy.mayRead(configuration))
		{
			return OwnerHooks.notAsked(sameCause(approvable,
				new CodexUnboundHooksCause.UnreadableConfiguration(configuration)));
		}
		if (Files.isRegularFile(configuration))
		{
			try
			{
				policy.requireTrusted(configuration);
			}
			catch (PolicyRefusal _)
			{
				// A mutable approval file provides no authority to inherit approvals.
				return OwnerHooks.notAsked(sameCause(approvable,
					new CodexUnboundHooksCause.WritableConfiguration(configuration)));
			}
		}
		Map<String, String> approvals = CodexConnectionConfiguration.configuredHookApprovals(configuration);
		// The caller's program, not another search of PATH, which can find one that has appeared since
		HarnessExecutable nativeExecutable = codex;
		// A listing starts in another working directory than the search that found a program on a relative PATH entry
		if (!codex.program().isAbsolute())
		{
			nativeExecutable = HarnessExecutable.resolve(codex.program().toAbsolutePath(), Platform.current(),
				environment);
		}
		Map<String, CodexUnboundHooksCause> causes = new LinkedHashMap<>();
		List<ApprovalSource> eligible = new ArrayList<>();
		for (ApprovalSource source : approvable)
		{
			String id = source.originalId();
			boolean hasApproval = approvals.keySet().stream().anyMatch(key -> key.startsWith(id + ":"));
			if (hasApproval)
				eligible.add(source);
			else
			{
				causes.put(id, new CodexUnboundHooksCause.NoApproval(configuration, id, nativeExecutable.program(),
					hostHome));
			}
		}
		if (eligible.isEmpty())
			return OwnerHooks.notAsked(causes);
		OwnerListing listing = listOwnerHooks(eligible, approvals, sandbox, nativeExecutable, hostHome, project,
			scratch, policy, environment, scope);
		for (ApprovalSource source : eligible)
		{
			String id = source.originalId();
			List<JsonNode> hooks = listing.records().entrySet().stream().
				filter(record -> record.getKey().startsWith(id + ":")).
				map(Map.Entry::getValue).
				toList();
			causes.put(id, new CodexUnboundHooksCause.ListedHooks(id, hooks, nativeExecutable.program(), hostHome));
		}
		return new OwnerHooks(causes, Optional.of(listing));
	}

	/**
	 * Lists the hooks in the owner's Codex home, after verifying that the sandboxed commands of the owner's session
	 * cannot write what Codex runs or reads for the answer.
	 *
	 * @param sources     the trial plugins whose owner installation has an approval
	 * @param approvals   the owner's approved declaration hashes, by hook key
	 * @param sandbox     the sandbox that confines Codex
	 * @param codex       the Codex program to ask
	 * @param hostHome    the host Codex home
	 * @param project     the original project, as opened by the owner
	 * @param scratch     the caller's writable temporary directory
	 * @param policy      the authenticated parent policy
	 * @param environment the launcher environment
	 * @param scope       services for the native process
	 * @return the listed hooks
	 * @throws IOException if a protected source or native observation cannot be verified
	 */
	private static OwnerListing listOwnerHooks(List<ApprovalSource> sources, Map<String, String> approvals,
		CodexHookConfinement sandbox, HarnessExecutable codex, Path hostHome, Path project, Path scratch,
		ParentPolicy policy, Map<String, String> environment, HarnessRunnerScope scope) throws IOException
	{
		Path launcher = sandbox.launcher();
		CodexHookInspection.requireReadableExecutables(policy, launcher, codex.program());
		try
		{
			policy.requireTrustedProgram(codex);
			policy.requireTrusted(launcher);
			Map<String, List<Path>> sourceRoots = new LinkedHashMap<>();
			List<Path> copied = new ArrayList<>();
			for (ApprovalSource source : sources)
			{
				String id = source.originalId();
				List<Path> roots = new ArrayList<>();
				for (Path installed : InstalledPlugins.of(hostHome, id))
				{
					Path root = installed.toRealPath();
					if (!policy.mayRead(root))
						throw new IOException("The owner cannot read the Codex plugin used for hook approval: " + root);
					// Not the real path, so that the policy sees the folder of each link that leads to the copy
					policy.requireTrustedTree(installed);
					roots.add(root);
				}
				sourceRoots.put(id, roots);
				copied.addAll(roots);
			}
			Map<String, JsonNode> records = CodexHookInspection.read(hostHome, project.toRealPath(), scratch, sandbox,
				codex, policy, List.of(), copied, environment, scope);
			return new OwnerListing(sources, sourceRoots, records, approvals, sandbox, codex);
		}
		catch (PolicyRefusal e)
		{
			throw new IOException("Codex could not verify a protected source for trial hook approval", e);
		}
	}

	/**
	 * Returns one cause for every installation whose approvals the trial plugins can inherit.
	 *
	 * @param approvable the trial plugins whose hooks can inherit approvals
	 * @param cause      why none of them gets an approval
	 * @return the cause by each installation's ID
	 */
	private static Map<String, CodexUnboundHooksCause> sameCause(List<ApprovalSource> approvable,
		CodexUnboundHooksCause cause)
	{
		Map<String, CodexUnboundHooksCause> causes = new LinkedHashMap<>();
		for (ApprovalSource source : approvable)
			causes.put(source.originalId(), cause);
		return causes;
	}

	/**
	 * Returns the bubblewrap that confines Codex's hook listing on Linux.
	 *
	 * @param bound       the policy that bounds the launch
	 * @param environment the launcher environment, whose {@code PATH} names bubblewrap
	 * @return bubblewrap, or empty off Linux or if the {@code PATH} has none
	 * @throws SessionRefusedException if the commands of a session above the launch may have changed bubblewrap
	 * @throws IOException             if a symbolic link in a path cannot be read, or a path follows more than 40 links
	 */
	private static Optional<CodexHookConfinement> linuxBubblewrap(ChildPolicy bound, Map<String, String> environment)
		throws IOException
	{
		if (!Platform.current().isLinux())
			return Optional.empty();
		return trustedBubblewrap(bound, environment).map(CodexHookConfinement.Bubblewrap::new);
	}

	/**
	 * A trial plugin whose hooks can inherit the owner's approvals.
	 *
	 * @param input the trial plugin
	 * @param originalId the native plugin and marketplace ID of the owner's installation whose approvals it inherits
	 * @param sameArtifact {@code true} if a hook inherits an approval only when its full hash equals the original's;
	 *   {@code false} for a copy of the installed CAT and for CAT built from the project, whose hooks inherit approvals
	 *   by declaration hash
	 */
	private record ApprovalSource(TrialPluginInput input, String originalId, boolean sameArtifact)
	{
	}

	/**
	 * The owner's side of an approval inspection.
	 *
	 * @param causes  why each installation's approvals may not be copied, by its ID
	 * @param listing what Codex listed, or empty if Codex was not asked
	 */
	private record OwnerHooks(Map<String, CodexUnboundHooksCause> causes, Optional<OwnerListing> listing)
	{
		/**
		 * Returns the result of an inspection that did not ask Codex.
		 *
		 * @param causes why each installation's approvals are not copied, by its ID
		 * @return the result
		 */
		private static OwnerHooks notAsked(Map<String, CodexUnboundHooksCause> causes)
		{
			return new OwnerHooks(causes, Optional.empty());
		}
	}

	/**
	 * The hooks that the owner's Codex listed, with what is needed to bind the trial hooks to the owner's approvals.
	 *
	 * @param sources   the trial plugins whose owner installation has an approval
	 * @param roots     each such installation's cache roots, by its ID
	 * @param records   the native records from the owner's Codex home
	 * @param approvals the owner's approved declaration hashes, by hook key
	 * @param sandbox   the sandbox that confines Codex
	 * @param codex     the Codex program that was asked
	 */
	private record OwnerListing(List<ApprovalSource> sources, Map<String, List<Path>> roots,
		Map<String, JsonNode> records, Map<String, String> approvals, CodexHookConfinement sandbox,
		HarnessExecutable codex)
	{
	}

	/**
	 * Native observations and the approvals that bind their exact hook keys.
	 *
	 * @param bindings the exact original and isolated bindings
	 * @param original the native records from the original installation
	 * @param causes   why an installation's approvals may be missing from {@code bindings}, by its ID
	 */
	record TrialHookEvidence(List<CodexPluginHooks.Binding> bindings, Map<String, JsonNode> original,
		Map<String, CodexUnboundHooksCause> causes)
	{
		/**
		 * Creates one native observation.
		 *
		 * @param bindings the approved pairs
		 * @param original the original native records
		 * @param causes   why an installation's approvals may be missing, by its ID
		 */
		TrialHookEvidence
		{
			bindings = List.copyOf(bindings);
			original = Map.copyOf(original);
			causes = Map.copyOf(causes);
		}
	}

	/**
	 * Resolves the canonical roots that one exact native plugin registration owns.
	 *
	 * @param home the native home
	 * @param id the exact plugin and marketplace identity
	 * @return the installed cache roots
	 * @throws IOException if an installed cache root cannot be resolved
	 */
	static List<Path> pluginRoots(Path home, String id) throws IOException
	{
		List<Path> result = new ArrayList<>();
		for (Path candidate : InstalledPlugins.of(home, id))
			result.add(candidate.toRealPath());
		return result;
	}

	/**
	 * Writes the entries that CAT's installer writes for the CAT version that Codex installed into the isolated home,
	 * including the trust of every hook, because no user is there to review them.
	 *
	 * @param isolatedHome the isolated Codex home
	 * @param isolatedEnvironment the isolated Codex process's environment, which CAT's installer records as the harness
	 *   environment
	 * @param replacer replaces the rules file and {@code config.toml}
	 * @throws IOException if Codex did not install exactly one copy of CAT, or an entry cannot be written
	 */
	private static void installPermissions(Path isolatedHome, Map<String, String> isolatedEnvironment,
		FileReplacer replacer) throws IOException
	{
		Path home = isolatedHome.toAbsolutePath().normalize();
		new CodexIntegration().installTrialPermissions(isolatedEnvironment, home,
			installedCat(home).resolve(PluginDirectory.INSTALLER), replacer);
	}

	/**
	 * Returns the directory of the CAT version that Codex installed into an isolated home, whose launchers the
	 * session's commands run.
	 *
	 * @param isolatedHome the isolated Codex home
	 * @return the absolute directory of the version
	 * @throws NullPointerException if {@code isolatedHome} is null
	 * @throws IOException          if the home's configuration or plugin cache cannot be read, or Codex did not install
	 *                              exactly one copy of CAT
	 */
	public static Path installedCat(Path isolatedHome) throws IOException
	{
		requireThat(isolatedHome, "isolatedHome").isNotNull();
		Path home = isolatedHome.toAbsolutePath().normalize();
		List<Path> copies = InstalledPlugins.of(home, CAT_PLUGIN_ID);
		if (copies.size() != 1)
		{
			throw new IOException("Codex did not install exactly one copy of " + CAT_PLUGIN_ID + " into " + home +
				": " + copies);
		}
		return copies.getFirst();
	}

	/**
	 * Returns the command that starts the app-server. With a plugin installed, the app-server enables hooks so the
	 * plugin's hooks run; without one, the app-server disables plugins so no installed plugin affects the nested session.
	 *
	 * @param executable the Codex executable
	 * @param pluginsInstalled {@code true} if CAT or a trial plugin is installed into the isolated home
	 * @return the app-server command
	 */
	public static List<String> appServerCommand(String executable, boolean pluginsInstalled)
	{
		requireThat(executable, "executable").isNotBlank();
		List<String> command = new ArrayList<>(List.of(executable, "app-server", "--stdio"));
		command.addAll(featureFlags(pluginsInstalled));
		return List.copyOf(command);
	}

	/**
	 * Returns the options that turn Codex features on or off for a session's app-server.
	 *
	 * @param pluginsInstalled {@code true} if CAT or a trial plugin is installed into the isolated home
	 * @return the options
	 */
	static List<String> featureFlags(boolean pluginsInstalled)
	{
		if (pluginsInstalled)
			return List.of("--enable", "hooks");
		return List.of("--disable", "plugins");
	}

	/**
	 * Refuses a session whose commands may reach some hosts unless {@code codex features list}, run with the session's
	 * Codex home and its app-server's feature options, shows Codex's network proxy on. Only that proxy limits the
	 * commands to the profile's hosts, and Codex silently ignores a feature that it no longer knows, so without the
	 * check a Codex release that renames or removes the feature would let the commands reach every host. A session
	 * whose commands may reach no host needs no proxy: its network is off.
	 *
	 * @param codex        runs the session's Codex
	 * @param featureFlags the app-server's feature options
	 * @param hosts        the hosts that the session's commands may reach
	 * @throws NullPointerException    if any of the arguments are null
	 * @throws SessionRefusedException if Codex's network proxy is not on
	 * @throws IOException             if Codex cannot be run
	 */
	public static void requireNetworkProxy(CodexOutput codex, List<String> featureFlags, Set<String> hosts)
		throws IOException
	{
		requireThat(codex, "codex").isNotNull();
		requireThat(featureFlags, "featureFlags").isNotNull();
		requireThat(hosts, "hosts").isNotNull();
		if (hosts.isEmpty())
			return;
		List<String> arguments = new ArrayList<>(List.of("features", "list"));
		arguments.addAll(featureFlags);
		for (String row : codex.read(arguments).lines().toList())
		{
			List<String> columns = List.of(row.strip().split("\\s+"));
			if (columns.getFirst().equals(CodexConnectionConfiguration.NETWORK_PROXY_FEATURE) &&
				columns.getLast().equals("true"))
			{
				return;
			}
		}
		String version = codex.read(List.of("--version")).lines().findFirst().orElse("").strip();
		if (version.startsWith(CodexReleaseFacts.VERSION_PREFIX))
			version = version.substring(CodexReleaseFacts.VERSION_PREFIX.length());
		throw new SessionRefusedException("Codex " + version + " no longer limits the session's network to " +
			String.join(", ", new TreeSet<>(hosts)) + " (`features.network_proxy` is not available), so CAT does not " +
			"start the trial.");
	}

	/**
	 * Runs the session's Codex and returns what it prints, keeping its output among the nested session's artifacts.
	 *
	 * @param executable    the Codex executable
	 * @param arguments     the arguments
	 * @param worktree      the session's project, which Codex runs in
	 * @param environment   the session's environment
	 * @param executables   runs Codex
	 * @param manager       the nested-session manager
	 * @param nestedSession the session's nested session
	 * @return the stdout
	 * @throws IOException if Codex fails or its output cannot be kept or read
	 */
	private static String commandOutput(String executable, List<String> arguments, Path worktree,
		Map<String, String> environment, ExecutableFiles executables, NestedSessionManager manager,
		NestedSession nestedSession) throws IOException
	{
		List<String> command = new ArrayList<>(List.of(executable));
		command.addAll(arguments);
		String name = outputName(arguments);
		HarnessCommand.execute(command, worktree, environment, executables, manager, nestedSession, name);
		return BoundedInput.readUtf8(nestedSession.directory().resolve("artifacts").resolve(name + ".stdout"),
			MAXIMUM_COMMAND_OUTPUT_BYTES, "Codex output");
	}

	/**
	 * Returns the name of the files that keep a Codex command's output: {@code codex} and the arguments, as lower-case
	 * words joined by hyphens. A name that would be longer than {@value #MAXIMUM_OUTPUT_NAME_LENGTH} characters holds
	 * a digest of the arguments and the end of those words instead, so that commands with different arguments keep
	 * different files.
	 *
	 * @param arguments the command's arguments
	 * @return the name, without a suffix
	 */
	private static String outputName(List<String> arguments)
	{
		String words = String.join("-", arguments).replaceAll("[^a-z0-9]+", "-").replaceAll("^-|-$", "");
		String name = "codex-" + words;
		if (name.length() <= MAXIMUM_OUTPUT_NAME_LENGTH)
			return name;

		byte[] joinedArguments = String.join("\0", arguments).getBytes(StandardCharsets.UTF_8);
		String digest;
		try
		{
			digest = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(joinedArguments)).
				substring(0, OUTPUT_NAME_DIGEST_LENGTH);
		}
		catch (NoSuchAlgorithmException e)
		{
			throw new AssertionError("Every Java platform provides SHA-256", e);
		}
		String prefix = "codex-" + digest + "-";
		// The end of a command line names its subcommand, after the settings that lead it
		String end = words.substring(words.length() - (MAXIMUM_OUTPUT_NAME_LENGTH - prefix.length()));
		return prefix + end.replaceFirst("^-", "");
	}

	/**
	 * Returns the failure to start a session's app-server or thread as a refusal when bubblewrap cannot start on the
	 * system, as on stock Ubuntu 24.04, whose AppArmor keeps unprivileged processes from creating namespaces: either
	 * bubblewrap could not set up the loopback interface of the sandbox's network namespace, or it could not map the
	 * user into a new user namespace. Neither Codex's sandbox nor the bubblewrap around the app-server could then
	 * confine the session, so it must not run.
	 *
	 * @param failure the failure to start the thread
	 * @return the refusal, or {@code failure} itself if the sandbox did not cause it
	 * @throws NullPointerException if {@code failure} is null
	 */
	public static IOException refusalOf(IOException failure)
	{
		requireThat(failure, "failure").isNotNull();
		String message = failure.getMessage();
		if (message == null || !message.contains(SANDBOX_LOOPBACK_FAILURE) &&
			!message.contains(SANDBOX_UID_MAP_FAILURE))
		{
			return failure;
		}
		return new SessionRefusedException("CAT does not start the session: bubblewrap could not start its sandbox (" +
			message + "). On Ubuntu 24.04 and later, AppArmor keeps bubblewrap from creating the namespaces that the " +
			"sandbox needs; let bubblewrap create user namespaces, for example with an AppArmor profile for bwrap, " +
			"then start the session again.", failure);
	}

	/**
	 * Returns a command that runs another command under bubblewrap, which replaces each of several directories with an
	 * empty one and mounts back inside it each path that the command may write or read. The command then sees nothing
	 * else of those directories, however many files they hold.
	 *
	 * @param command    the command to run
	 * @param bubblewrap the bubblewrap executable
	 * @param hidden     the existing directories to replace with empty ones, none inside another
	 * @param writable   the existing paths that the command may read and write; those outside every hidden directory
	 *                   are left as they are
	 * @param readOnly   the existing paths that the command may read but not change; those outside every hidden
	 *                   directory are left as they are
	 * @return the command that runs {@code command}, or {@code command} itself if {@code hidden} is empty
	 * @throws NullPointerException if any of the arguments are null
	 * @throws IOException          if the real path of a hidden directory or of a path inside one cannot be read
	 */
	public static List<String> withHiddenDirectories(List<String> command, Path bubblewrap, List<Path> hidden,
		List<Path> writable, List<Path> readOnly) throws IOException
	{
		return outerSandbox(command, bubblewrap, hidden, writable, readOnly).command();
	}

	/**
	 * Builds the app-server command and records the paths that its mounts use.
	 *
	 * @param command the app-server command
	 * @param bubblewrap the bubblewrap executable
	 * @param hidden the directories to mask
	 * @param writable the directories that may stay writable
	 * @param readOnly the evidence that may stay readable
	 * @return the outer sandbox
	 * @throws IOException if the mount paths cannot be resolved
	 */
	private static OuterSandbox outerSandbox(List<String> command, Path bubblewrap, List<Path> hidden,
		List<Path> writable, List<Path> readOnly) throws IOException
	{
		requireThat(command, "command").isNotEmpty();
		requireThat(bubblewrap, "bubblewrap").isNotNull();
		requireThat(hidden, "hidden").isNotNull();
		requireThat(writable, "writable").isNotNull();
		requireThat(readOnly, "readOnly").isNotNull();
		if (hidden.isEmpty())
			return new OuterSandbox(command, List.of(), List.of());
		List<String> wrapped = new ArrayList<>(List.of(bubblewrap.toString(), "--dev-bind", "/", "/"));
		// The paths are compared in their real form, so that a directory reached through a symbolic link, such as
		// /var/folders/... on macOS, which leads to /private/var/folders/..., still holds the session's real paths
		List<Path> hiddenReal = new ArrayList<>();
		for (Path directory : hidden)
		{
			Path real = directory.toRealPath();
			hiddenReal.add(real);
			wrapped.addAll(List.of("--tmpfs", real.toString()));
		}
		// A path is mounted after the paths that contain it, so that a read-only path inside a writable one stays
		// read-only
		Map<Path, String> reopened = new TreeMap<>(Comparator.comparingInt(Path::getNameCount).
			thenComparing(Comparator.naturalOrder()));
		for (Path path : writable)
			reopened.put(path.toRealPath(), "--bind");
		for (Path path : readOnly)
			reopened.put(path.toRealPath(), "--ro-bind");
		for (Entry<Path, String> path : reopened.entrySet())
		{
			if (hiddenReal.stream().noneMatch(path.getKey()::startsWith))
				continue;
			String name = path.getKey().toString();
			wrapped.addAll(List.of(path.getValue(), name, name));
		}
		// The command would otherwise write files into the empty directories, which vanish when it ends
		for (Path directory : hiddenReal)
			wrapped.addAll(List.of("--remount-ro", directory.toString()));
		// Codex dies when bubblewrap does, so stopping the recorded harness process also stops Codex
		wrapped.addAll(List.of("--die-with-parent", "--"));
		wrapped.addAll(command);
		return new OuterSandbox(wrapped, hiddenReal, List.copyOf(reopened.keySet()));
	}

	/**
	 * The app-server's filesystem wrapper.
	 *
	 * @param command the app-server command with any required mounts
	 * @param masked the real destinations of its empty-directory mounts
	 * @param reopened the real destinations of its writable and read-only paths
	 */
	private record OuterSandbox(List<String> command, List<Path> masked, List<Path> reopened)
	{
	}

	/**
	 * Returns the first executable {@code bwrap} file in the directories of the caller's {@code PATH}.
	 *
	 * @param environment the caller's environment
	 * @return the bubblewrap executable, or empty if the {@code PATH} has none
	 * @throws NullPointerException if {@code environment} is null
	 */
	public static Optional<Path> bubblewrap(Map<String, String> environment)
	{
		requireThat(environment, "environment").isNotNull();
		return HarnessEnvironment.findExecutable("bwrap", environment.getOrDefault("PATH", ""));
	}

	/**
	 * Returns the {@code bwrap} that the runner may run outside the session's sandbox: the one that
	 * {@link #bubblewrap(Map)} finds, after checking that the commands of no session above the launch can have changed
	 * it.
	 *
	 * @param bound       the policy that bounds the launch, or {@code null} if nothing bounds it
	 * @param environment the caller's environment
	 * @return the bubblewrap executable, or empty if the {@code PATH} has none
	 * @throws SessionRefusedException if those commands may have changed it
	 * @throws IOException             if a symbolic link in a path cannot be read, or a path follows more than 40 links
	 */
	private static Optional<Path> trustedBubblewrap(ChildPolicy bound, Map<String, String> environment)
		throws IOException
	{
		Optional<Path> found = bubblewrap(environment);
		if (bound == null || found.isEmpty())
			return found;
		try
		{
			bound.requireParentCannotChange(found.get());
		}
		catch (PolicyRefusal e)
		{
			throw new SessionRefusedException(e.getMessage(), e);
		}
		return found;
	}

	/**
	 * Returns the isolated setup commands that install CAT from this nested session's marketplace artifact.
	 *
	 * @param executable the Codex executable
	 * @param marketplace the session-local marketplace directory
	 * @return the ordered marketplace-add and plugin-add commands
	 */
	public static List<List<String>> pluginSetupCommands(String executable, Path marketplace)
	{
		return pluginSetupCommands(executable, marketplace, CodexMarketplace.CAT);
	}

	/**
	 * Returns the isolated setup commands that install a plugin from its own session-local marketplace, which bears the
	 * plugin's name.
	 *
	 * @param executable the Codex executable
	 * @param marketplace the session-local marketplace directory
	 * @param name the plugin's manifest name
	 * @return the ordered marketplace-add and plugin-add commands
	 */
	public static List<List<String>> pluginSetupCommands(String executable, Path marketplace, String name)
	{
		requireThat(executable, "executable").isNotBlank();
		requireThat(marketplace, "marketplace").isNotNull();
		requireThat(name, "name").isNotBlank();
		return List.of(
			List.of(executable, "plugin", "marketplace", "add", marketplace.toString()),
			List.of(executable, "plugin", "add", name + "@" + name));
	}

	/**
	 * Returns Codex's configuration file.
	 *
	 * @param home a Codex home directory
	 * @return the configuration file in {@code home}
	 */
	private static Path configuration(Path home)
	{
		return new CodexInstallation(home.toAbsolutePath()).configuration();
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
	 * The sandbox of a session: the permission profile that its thread names and the command that starts its
	 * app-server.
	 *
	 * @param profile the profile that the thread names, an empty string if the thread uses the workspace-write
	 *                sandbox, or {@link CodexAppServerProtocol#FULL_ACCESS} if the thread runs without a sandbox
	 * @param command the command that starts the app-server
	 */
	public record SessionSandbox(String profile, List<String> command)
	{
		/**
		 * Creates a session's sandbox.
		 *
		 * @param profile the profile that the thread names, or an empty string if the thread uses the workspace-write
		 *                sandbox
		 * @param command the command that starts the app-server
		 * @throws NullPointerException     if any of the arguments are null
		 * @throws IllegalArgumentException if {@code command} is empty
		 */
		public SessionSandbox
		{
			requireThat(profile, "profile").isNotNull();
			requireThat(command, "command").isNotEmpty();
			command = List.copyOf(command);
		}
	}

	/**
	 * Runs a session's Codex.
	 */
	@FunctionalInterface
	public interface CodexOutput
	{
		/**
		 * Runs the session's Codex.
		 *
		 * @param arguments the arguments, without the executable
		 * @return the stdout
		 * @throws IOException if Codex fails
		 */
		String read(List<String> arguments) throws IOException;
	}
}
