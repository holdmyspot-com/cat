package com.holdmyspot.cat.common.runner;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static java.nio.charset.StandardCharsets.UTF_8;

import com.holdmyspot.cat.common.HomeProject;
import com.holdmyspot.cat.common.Platform;
import com.holdmyspot.cat.common.StubDirectory;
import com.holdmyspot.cat.common.StubbedPrograms;
import com.holdmyspot.cat.common.runner.launcher.RunnerArguments;
import com.holdmyspot.cat.common.runner.policy.CheckedProgramFile;
import com.holdmyspot.cat.common.runner.policy.ExtraPermissions;
import com.holdmyspot.cat.common.runner.policy.RealPaths;
import com.holdmyspot.cat.common.runner.policy.RunnerInputFile;
import com.holdmyspot.cat.common.runner.policy.SessionRefusedException;
import com.holdmyspot.cat.common.runner.policy.WithheldRequestsReasonFile;
import java.io.IOException;
import java.io.PrintWriter;
import java.io.UncheckedIOException;
import java.nio.file.AccessDeniedException;
import java.nio.file.FileSystemException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.InvalidPathException;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Map.Entry;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Represents command-line settings for a JSONL bridge that serves one or more turns through one harness process.
 *
 * @param artifact                  the complete harness artifact
 * @param project                   the source project
 * @param resultsFolder             the absolute owned-results folder
 * @param model                     the selected model
 * @param effort                    the selected reasoning effort, or {@value #NO_REASONING} for none
 * @param output                    the optional durable bridge-transcript destination. The runner replaces a regular
 *   file that lies there, which keeps its content under its other names, writes to {@code /dev/null} when that entry is
 *   a device, and fails where a link, a folder or another entry that is neither a regular file nor that device lies. A
 *   runner with a {@code slotId}, which a request server started, fails where anything lies.
 * @param receipt                   the optional retained-evidence receipt destination. {@link #parse} refuses a command
 *   line that names one with an {@code --output} of {@code /dev/null}, which discards the transcript that a receipt
 *   retains.
 * @param sessionTranscripts        indicates whether the harness writes its native session transcripts, which the
 *   nested session copies into its artifacts. A nested session leaves no harness transcript on disk otherwise.
 * @param installCat                indicates whether CAT is installed in the isolated harness home
 * @param maximumConcurrency        the shared CAT harness capacity ceiling
 * @param deniedReads               the files and directories that the harness sandbox denies the session reading, each
 *   with everything below it
 * @param readOnlyEvidence          the completed evidence files and directories that the session may read but not
 *   change. Evidence that a path in {@code deniedReads} names or holds is denied, unless {@code catDenials} names that
 *   path and the evidence lies below it.
 * @param workspace                 the optional directory whose files are copied into the project on top of
 *   {@code project}, refusing any path that the project holds already
 * @param sessionRequests           how many sessions the session may request over the nested session; {@code 0} allows
 *   none
 * @param capacityWait              the longest wait for a capacity slot, or {@code null} to wait until one is free
 * @param requestDepth              how many levels of requested sessions below the session may request sessions in
 *   turn, each with the session's own {@code sessionRequests}; {@code 0} lets the session's requested sessions request
 *   none
 * @param input                     the file that holds the nested session's JSON Lines records, or {@code null} to read
 *   them from standard input
 * @param conversation              the folder of a {@link Conversation} whose messages are the nested session's
 *   records, and to which the bridge's records go too, or {@code null} if the nested session holds none
 * @param policyBound               the file of the policy that bounds the session's sandbox policy, which the request
 *   server writes, or {@code null} if the launch names none
 * @param extraPermissions          the file that lists the writes and hosts that the session needs beyond its
 *   harness's, in the format of {@link ExtraPermissions}, or {@code null} if the launch asks for none
 * @param turnCopy                  the directory that receives a copy of the nested session's project and initial
 *   project at the end of each turn that completes, before the turn's {@code turn_completed} record, or {@code null} if
 *   the launch asks for none
 * @param continueAfterFailedTurn   indicates whether the bridge keeps serving after a turn fails while the harness
 *   keeps running, because the records are a conversation's; a conversation named by {@code conversation} always does
 * @param slotId                    the identifier that the nested session takes, which is also its directory's name, or
 *   {@code null} for a newly generated identifier. A nested session with an identifier of its own starts in an empty
 *   directory and fails if the directory exists.
 * @param resumeSlot                the harness session that the runner continues in the slot's nested session, which
 *   records it, or {@code null} for a runner that starts a session
 * @param pluginInputs              the plugin directories to install beside CAT, with their optional source
 *   installation IDs
 * @param resultProjectLinks        the project directory whose link declarations the turn copy includes, or
 *   {@code null}
 * @param authentication            the launch's choice of the source home whose harness folders hold the session's
 *   credential
 * @param readOnlyLinks             indicates whether the session may read and never write the file or directory that
 *   each link of the project leads to outside the project. Without it, a link's target gets the access that the caller
 *   has.
 * @param harnessHome               the existing folder that the session uses as its harness home in place of the
 *   isolated home's harness folder, or {@code null} for a session that uses the isolated home's. The runner writes
 *   nothing into it and never removes it.
 * @param stubDirectory             the directory of {@code workspace}, relative to its root and written with {@code /},
 *   whose programs the session puts first on its agent's command search path, or {@code null} for a session that keeps
 *   the command search path that its runner gives it
 * @param answerSchema              the file that holds the JSON schema that the session's harness holds each answer to,
 *   or {@code null} for a session whose answers are free
 * @param skipGitignored            indicates whether the copy of the project that the session works in leaves out every
 *   file and folder that the project's Git ignore rules ignore. Without it, the copy keeps them, because a project's
 *   trial may need an ignored fixture. A project without a {@code .git} entry at its root has no ignore rules, so the
 *   copy keeps all of it.
 * @param withheldRequestsReason    why the session may request no session although its caller's
 *   {@code --session-requests} allows some, which each refusal of a request states, as the request server that started
 *   the session words it without a final period, or {@code null} if the server withheld no requests
 * @param sandboxedRequesterProject the project folder of the session that requested this one, when that session's
 *   commands run in a sandbox, or {@code null} for a session that no sandboxed session requested
 * @param folderOrigins             the folder that {@code project} or {@code workspace} is a copy of, by the copy, for
 *   each of them that a request carried to this runner; a key file that lies in an original folder has a copy in its
 *   copy
 * @param catDenials                the paths of {@code deniedReads} that only CAT's own options name
 */
public record HarnessRunnerOptions(Path artifact, Path project, Path resultsFolder, String model, String effort,
	Path output, Path receipt, boolean sessionTranscripts, boolean installCat, int maximumConcurrency,
	List<Path> deniedReads, List<Path> readOnlyEvidence, Path workspace, int sessionRequests,
	Duration capacityWait, int requestDepth, Path input, Path conversation, Path policyBound,
	Path extraPermissions, Path turnCopy, boolean continueAfterFailedTurn,
	String slotId, String resumeSlot, List<TrialPluginInput> pluginInputs, Path resultProjectLinks,
	AuthenticationOptions authentication, boolean readOnlyLinks, Path harnessHome, String stubDirectory,
	Path answerSchema, boolean skipGitignored, String withheldRequestsReason, Path sandboxedRequesterProject,
	Map<Path, Path> folderOrigins, CatDenials catDenials)
{
	/**
	 * The reasoning effort that selects no reasoning, for every model. Each runner passes it to its harness as that
	 * harness's explicit setting for no reasoning, so that the harness never applies its default effort.
	 */
	public static final String NO_REASONING = "none";
	/**
	 * The exit status of a runner launcher that refuses its launch before it does anything else.
	 */
	public static final int REFUSED_LAUNCH_STATUS = 2;
	/**
	 * The exit status of a launcher whose launch fails after it starts.
	 */
	public static final int FAILED_LAUNCH_STATUS = 1;
	/**
	 * The exit status of a profile resolution whose agent the artifact does not define.
	 */
	public static final int ABSENT_AGENT_STATUS = 3;
	/**
	 * The option that chooses the CAT artifact that a bridge runs. A runner launcher refuses it, since it runs outside
	 * the sandbox of the agent that starts it.
	 */
	private static final String OVERRIDE_OPTION = "--artifact";
	/**
	 * The option that makes a launcher print an agent definition's model and effort instead of starting a session.
	 */
	private static final String RESOLVE_PROFILE_OPTION = "--resolve-profile";
	/**
	 * The name of a CAT agent, which is also its definition's file name without the extension.
	 */
	private static final Pattern AGENT_NAME = Pattern.compile("[a-z0-9]+(?:-[a-z0-9]+)*");
	/**
	 * The options that take a value.
	 */
	private static final Set<String> VALUE_OPTIONS = Set.of("--artifact", "--project", "--results", "--model",
		"--effort", "--output", "--receipt", "--deny-read", RunnerArguments.CAT_DENY_READ_OPTION,
		RunnerArguments.CAT_FOLDER_DENY_READ_OPTION, RunnerArguments.CAT_LOGIN_DENY_READ_OPTION,
		"--read-only-evidence", "--workspace", "--plugin", "--input",
		"--session-requests", "--request-depth", "--capacity-wait", "--policy-bound",
		ExtraPermissions.OPTION, Conversation.OPTION, "--turn-copy", TrialPluginInput.ID_OPTION,
		RunnerArguments.RESULT_PROJECT_LINKS_OPTION,
		RunnerArguments.SLOT_ID_OPTION, RunnerArguments.RESUME_SLOT_OPTION, RunnerArguments.STARTUP_PERMIT_OPTION,
		RunnerArguments.INHERITED_DENY_READ_OPTION, RunnerArguments.HARNESS_HOME_OPTION,
		RunnerArguments.STUB_DIRECTORY_OPTION, RunnerArguments.ANSWER_SCHEMA_OPTION,
		RunnerArguments.SANDBOXED_REQUESTER_PROJECT_OPTION, RunnerArguments.ORIGINAL_PROJECT_OPTION,
		RunnerArguments.ORIGINAL_WORKSPACE_OPTION);
	/**
	 * The size in bytes of the largest schema file that a runner reads from its starter. The starter takes the schema
	 * from a request's manifest, which holds at most 65,536 bytes, so no schema that it writes comes near this size.
	 */
	private static final int MAXIMUM_ANSWER_SCHEMA_BYTES = 1_048_576;
	/**
	 * The name that a candidate CAT's manifest gives it.
	 */
	private static final String CAT_NAME = "cat";

	/** Creates launch options that carry plugin paths without source installation IDs. */
	public HarnessRunnerOptions(Path artifact, Path project, Path resultsFolder, String model, String effort,
		Path output, Path receipt, boolean sessionTranscripts, boolean installCat, int maximumConcurrency,
		List<Path> deniedReads, List<Path> readOnlyEvidence, Path workspace, List<Path> plugins, int sessionRequests,
		Duration capacityWait, int requestDepth, Path input, Path conversation, Path policyBound,
		Path extraPermissions, Path turnCopy, boolean continueAfterFailedTurn,
		String slotId, String resumeSlot)
	{
		this(artifact, project, resultsFolder, model, effort, output, receipt, sessionTranscripts, installCat,
			maximumConcurrency, deniedReads, readOnlyEvidence, workspace, sessionRequests, capacityWait, requestDepth,
			input, conversation, policyBound, extraPermissions, turnCopy,
			continueAfterFailedTurn, slotId, resumeSlot, TrialPluginInput.unbound(plugins), null,
			AuthenticationOptions.DEFAULT, false, null, null, null);
	}

	/**
	 * Creates launch options whose session's answers are free.
	 *
	 * @param artifact                the CAT artifact that the bridge runs
	 * @param project                 the project that the session works in
	 * @param resultsFolder           the absolute folder that holds the session's results
	 * @param model                   the model
	 * @param effort                  the reasoning effort
	 * @param output                  the output file, or {@code null}
	 * @param receipt                 the receipt file, or {@code null}
	 * @param sessionTranscripts      whether the runner keeps session transcripts
	 * @param installCat              whether the session installs CAT
	 * @param maximumConcurrency      the most sessions that run at once
	 * @param deniedReads             the absolute paths that the session must not read
	 * @param readOnlyEvidence        the absolute paths that the session may read and never write
	 * @param workspace               the workspace, or {@code null}
	 * @param sessionRequests         the most sessions that the session may request
	 * @param capacityWait            how long a launch waits for capacity, or {@code null}
	 * @param requestDepth            how deep requested sessions may nest
	 * @param input                   the input file, or {@code null}
	 * @param conversation            the conversation file, or {@code null}
	 * @param policyBound             the policy bound, or {@code null}
	 * @param extraPermissions        the file of extra permissions, or {@code null}
	 * @param turnCopy                the directory that receives a copy of each completed turn, or {@code null}
	 * @param continueAfterFailedTurn whether the bridge keeps serving after a turn fails
	 * @param slotId                  the nested session's slot identifier, or {@code null}
	 * @param resumeSlot              the harness session that the runner continues, or {@code null}
	 * @param pluginInputs            the trial plugin inputs
	 * @param resultProjectLinks      the project directory whose link declarations the turn copy includes, or
	 *                                {@code null}
	 * @param authentication          the launch's choice of the source home
	 * @param readOnlyLinks           whether every link of the project that leads outside it is read-only
	 * @param harnessHome             the existing folder that the session uses as its harness home, or {@code null}
	 * @param stubDirectory           the workspace directory of stub programs, or {@code null}
	 * @throws NullPointerException     if a required argument is null, as the canonical constructor reports
	 * @throws IllegalArgumentException if the arguments are not valid options, as the canonical constructor reports
	 */
	public HarnessRunnerOptions(Path artifact, Path project, Path resultsFolder, String model, String effort,
		Path output, Path receipt, boolean sessionTranscripts, boolean installCat, int maximumConcurrency,
		List<Path> deniedReads, List<Path> readOnlyEvidence, Path workspace, int sessionRequests,
		Duration capacityWait, int requestDepth, Path input, Path conversation, Path policyBound,
		Path extraPermissions, Path turnCopy, boolean continueAfterFailedTurn,
		String slotId, String resumeSlot, List<TrialPluginInput> pluginInputs, Path resultProjectLinks,
		AuthenticationOptions authentication, boolean readOnlyLinks, Path harnessHome, String stubDirectory)
	{
		this(artifact, project, resultsFolder, model, effort, output, receipt, sessionTranscripts, installCat,
			maximumConcurrency, deniedReads, readOnlyEvidence, workspace, sessionRequests, capacityWait, requestDepth,
			input, conversation, policyBound, extraPermissions, turnCopy, continueAfterFailedTurn, slotId, resumeSlot,
			pluginInputs, resultProjectLinks, authentication, readOnlyLinks, harnessHome, stubDirectory, null);
	}

	/**
	 * Creates launch options whose project copy keeps the files that Git ignores.
	 *
	 * @param artifact                the CAT artifact that the bridge runs
	 * @param project                 the project that the session works in
	 * @param resultsFolder           the absolute folder that holds the session's results
	 * @param model                   the model
	 * @param effort                  the reasoning effort
	 * @param output                  the output file, or {@code null}
	 * @param receipt                 the receipt file, or {@code null}
	 * @param sessionTranscripts      whether the runner keeps session transcripts
	 * @param installCat              whether the session installs CAT
	 * @param maximumConcurrency      the most sessions that run at once
	 * @param deniedReads             the absolute paths that the session must not read
	 * @param readOnlyEvidence        the absolute paths that the session may read and never write
	 * @param workspace               the workspace, or {@code null}
	 * @param sessionRequests         the most sessions that the session may request
	 * @param capacityWait            how long a launch waits for capacity, or {@code null}
	 * @param requestDepth            how deep requested sessions may nest
	 * @param input                   the input file, or {@code null}
	 * @param conversation            the conversation file, or {@code null}
	 * @param policyBound             the policy bound, or {@code null}
	 * @param extraPermissions        the file of extra permissions, or {@code null}
	 * @param turnCopy                the directory that receives a copy of each completed turn, or {@code null}
	 * @param continueAfterFailedTurn whether the bridge keeps serving after a turn fails
	 * @param slotId                  the nested session's slot identifier, or {@code null}
	 * @param resumeSlot              the harness session that the runner continues, or {@code null}
	 * @param pluginInputs            the trial plugin inputs
	 * @param resultProjectLinks      the project directory whose link declarations the turn copy includes, or
	 *                                {@code null}
	 * @param authentication          the launch's choice of the source home
	 * @param readOnlyLinks           whether every link of the project that leads outside it is read-only
	 * @param harnessHome             the existing folder that the session uses as its harness home, or {@code null}
	 * @param stubDirectory           the workspace directory of stub programs, or {@code null}
	 * @param answerSchema            the file of the JSON schema that each answer must satisfy, or {@code null}
	 * @throws NullPointerException     if a required argument is null, as the canonical constructor reports
	 * @throws IllegalArgumentException if the arguments are not valid options, as the canonical constructor reports
	 */
	public HarnessRunnerOptions(Path artifact, Path project, Path resultsFolder, String model, String effort,
		Path output, Path receipt, boolean sessionTranscripts, boolean installCat, int maximumConcurrency,
		List<Path> deniedReads, List<Path> readOnlyEvidence, Path workspace, int sessionRequests,
		Duration capacityWait, int requestDepth, Path input, Path conversation, Path policyBound,
		Path extraPermissions, Path turnCopy, boolean continueAfterFailedTurn,
		String slotId, String resumeSlot, List<TrialPluginInput> pluginInputs, Path resultProjectLinks,
		AuthenticationOptions authentication, boolean readOnlyLinks, Path harnessHome, String stubDirectory,
		Path answerSchema)
	{
		this(artifact, project, resultsFolder, model, effort, output, receipt, sessionTranscripts, installCat,
			maximumConcurrency, deniedReads, readOnlyEvidence, workspace, sessionRequests, capacityWait, requestDepth,
			input, conversation, policyBound, extraPermissions, turnCopy, continueAfterFailedTurn, slotId, resumeSlot,
			pluginInputs, resultProjectLinks, authentication, readOnlyLinks, harnessHome, stubDirectory, answerSchema,
			false, null, null, Map.of(), CatDenials.NONE);
	}

	/**
	 * Parses the legacy {@code serve} bridge command while runners migrate to unprefixed bridge options.
	 *
	 * @param args the legacy command and its options
	 * @param harness the harness that the bridge runs, such as {@code claude} or {@code codex}
	 * @param temporaryRoot where the nested sessions are kept when the command line names no {@code --results}
	 * @return parsed runner options
	 * @throws IllegalArgumentException if the command is not {@code serve}, if its options are invalid, if it names no
	 *   {@code --results} outside a harness session, or if {@link #parse} cannot resolve its results folder
	 * @throws UncheckedIOException if, when the launch names the original of a folder, a symbolic link cannot be
	 *   followed in the path of an original folder or of a denied read
	 */
	public static HarnessRunnerOptions parseServe(String[] args, String harness, HarnessTemporaryRoot temporaryRoot)
	{
		requireThat(args, "args").isNotNull();
		requireThat(harness, "harness").isNotBlank();
		if (args.length == 0 || !args[0].equals("serve"))
			throw new InvalidArgumentsException("Usage: <runner> serve --artifact <path> [options]");
		return parse(Arrays.copyOfRange(args, 1, args.length), harness, temporaryRoot);
	}

	/**
	 * Parses one bridge invocation. Input is always the JSONL turn/complete protocol on standard input, so a one-turn
	 * invocation sends one {@code turn} message followed by {@code complete}.
	 * <p>
	 * A launch can name the folder that its project or workspace is a copy of. Then each denied path that lies below that
	 * original folder also denies the same path of the copy, if the copy holds it.
	 *
	 * @param args command-line arguments
	 * @param harness the harness that the bridge runs, such as {@code claude} or {@code codex}
	 * @param temporaryRoot where the nested sessions are kept when the command line names no {@code --results}
	 * @return parsed runner options
	 * @throws IllegalArgumentException if arguments are unsupported, incomplete or invalid, if they name
	 *   {@code --receipt} with {@code --output /dev/null}, if they name no {@code --model} or no {@code --effort}, if
	 *   they name no {@code --results} outside a harness session, or if a results folder that this command chooses, or
	 *   whose path holds {@code .} or {@code ..}, cannot be resolved
	 * @throws UncheckedIOException if the null device that {@code --output} names cannot be read, or, when the launch
	 *   names the original of a folder, if a symbolic link cannot be followed in the path of an original folder or of a
	 *   denied read
	 */
	public static HarnessRunnerOptions parse(String[] args, String harness, HarnessTemporaryRoot temporaryRoot)
	{
		requireThat(args, "args").isNotNull();
		requireThat(harness, "harness").isNotBlank();
		requireThat(temporaryRoot, "temporaryRoot").isNotNull();
		String startupPermit = startupPermit(args).orElse(null);
		boolean inheritsDeniedReads = false;
		boolean optimizerSession = false;
		Path project = Path.of("").toAbsolutePath().normalize();
		String explicitResultsFolder = null;
		String model = "";
		String effort = "";
		ParsedOptions options = new ParsedOptions();
		int index = 0;
		int pluginIdOption = -1;
		while (index < args.length)
		{
			String option = args[index];
			if (option.equals("--session-transcripts"))
			{
				options.sessionTranscripts = true;
				index += 1;
				continue;
			}
			if (option.equals("--install-cat"))
			{
				options.installCat = true;
				index += 1;
				continue;
			}
			if (option.equals(RunnerArguments.READ_ONLY_LINKS_OPTION))
			{
				options.readOnlyLinks = true;
				index += 1;
				continue;
			}
			if (option.equals(RunnerArguments.SKIP_GITIGNORED_OPTION))
			{
				options.skipGitignored = true;
				index += 1;
				continue;
			}
			if (option.equals(RunnerArguments.OPTIMIZER_SESSION_OPTION))
			{
				// A request server or a nested session's broker uses it to refuse a requester without a sandbox
				optimizerSession = true;
				index += 1;
				continue;
			}
			if (option.equals(RunnerArguments.HELD_OUT_OPTION))
			{
				// Only a request server or a nested session's broker uses the part, to pick the slot that the session runs in
				index += 1;
				continue;
			}
			if (option.equals(RunnerArguments.INHERITED_SOURCE_HOME_OPTION))
			{
				index += 1;
				continue;
			}
			if (option.equals(AuthenticationOptions.HOME_OPTION))
			{
				// AuthenticationOptions.parse reads it
				index += 2;
				continue;
			}
			if (option.equals(CheckedProgramFile.OPTION))
			{
				// CheckedProgramFile.read reads it
				index += 2;
				continue;
			}
			if (option.equals(WithheldRequestsReasonFile.OPTION))
			{
				// withWithheldRequestsReason reads it
				index += 2;
				continue;
			}
			if (RunnerInputFile.DIGEST_OPTIONS.contains(option))
			{
				// RunnerInputFile.digest reads it
				index += 2;
				continue;
			}
			if (option.equals(RunnerArguments.CONTINUE_AFTER_FAILED_TURN_OPTION))
			{
				options.continueAfterFailedTurn = true;
				index += 1;
				continue;
			}
			if (option.equals("--max-concurrency"))
			{
				if (index + 1 >= args.length)
					throw new InvalidArgumentsException("Missing value for --max-concurrency");
				options.maximumConcurrency = parseInteger(option, args[index + 1]);
				if (options.maximumConcurrency < 1 ||
					options.maximumConcurrency > HarnessCapacity.MAXIMUM_CONCURRENCY)
					throw new InvalidArgumentsException("--max-concurrency must be between 1 and " +
						HarnessCapacity.MAXIMUM_CONCURRENCY);
				index += 2;
				continue;
			}
			if (!VALUE_OPTIONS.contains(option))
				throw new InvalidArgumentsException("Unsupported option: " + option);
			if (option.equals("--read-only-evidence") &&
				(index + 1 >= args.length || args[index + 1].startsWith("--")))
				throw new InvalidArgumentsException("Missing path after --read-only-evidence");
			if (index + 1 >= args.length)
				throw new InvalidArgumentsException("Missing value for " + option);
			String value = args[index + 1];
			if (option.equals("--session-requests"))
			{
				options.sessionRequests = parseInteger(option, value);
				if (options.sessionRequests < 0)
					throw new InvalidArgumentsException("--session-requests must not be negative: " + value);
				index += 2;
				continue;
			}
			if (option.equals("--request-depth"))
			{
				options.requestDepth = parseInteger(option, value);
				if (options.requestDepth < 0)
					throw new InvalidArgumentsException("--request-depth must not be negative: " + value);
				index += 2;
				continue;
			}
			if (option.equals("--capacity-wait"))
			{
				long seconds = parseLong(option, value);
				if (seconds < 1)
					throw new InvalidArgumentsException("--capacity-wait must be at least 1 second: " + value);
				options.capacityWait = Duration.ofSeconds(seconds);
				index += 2;
				continue;
			}
			if (option.equals("--artifact"))
				options.artifact = Path.of(value);
			else if (option.equals("--project"))
				project = Path.of(value);
			else if (option.equals("--results"))
				explicitResultsFolder = value;
			else if (option.equals("--model"))
				model = value;
			else if (option.equals("--effort"))
				effort = value;
			else if (option.equals("--output"))
				options.output = Path.of(value);
			else if (option.equals("--receipt"))
				options.receipt = Path.of(value);
			else if (option.equals("--deny-read"))
				options.denyRead(Path.of(value));
			else if (option.equals(RunnerArguments.CAT_DENY_READ_OPTION))
				options.denyReadForCatPath(Path.of(value));
			else if (option.equals(RunnerArguments.CAT_FOLDER_DENY_READ_OPTION))
				options.denyReadForCatFolder(Path.of(value));
			else if (option.equals(RunnerArguments.CAT_LOGIN_DENY_READ_OPTION))
				options.denyReadForCatLogin(Path.of(value));
			else if (option.equals(RunnerArguments.INHERITED_DENY_READ_OPTION))
			{
				inheritsDeniedReads = true;
				options.denyRead(Path.of(value));
			}
			else if (option.equals("--read-only-evidence"))
				options.readOnlyEvidence.add(Path.of(value));
			else if (option.equals("--workspace"))
				options.workspace = Path.of(value);
			else if (option.equals("--plugin"))
			{
				options.plugins.add(new TrialPluginInput(Path.of(value), Optional.empty()));
				pluginIdOption = index + 2;
			}
			else if (option.equals(TrialPluginInput.ID_OPTION))
			{
				if (index != pluginIdOption)
					throw new InvalidArgumentsException(TrialPluginInput.ID_OPTION + " must follow --plugin");
				TrialPluginInput.bindLast(options.plugins, value);
			}
			else if (option.equals("--policy-bound"))
				options.policyBound = Path.of(value);
			else if (option.equals(ExtraPermissions.OPTION))
				options.extraPermissions = Path.of(value);
			else if (option.equals(Conversation.OPTION))
				options.conversation = Path.of(value).toAbsolutePath();
			else if (option.equals("--turn-copy"))
				options.turnCopy = Path.of(value).toAbsolutePath();
			else if (option.equals(RunnerArguments.RESULT_PROJECT_LINKS_OPTION))
			{
				if (!ResultProjectLinks.isDirectoryName(value))
					throw new InvalidArgumentsException(option + " must name one project directory");
				options.resultProjectLinks = Path.of(value);
			}
			else if (option.equals(RunnerArguments.SLOT_ID_OPTION))
			{
				if (!NestedSessionManager.isSlotId(value))
					throw new InvalidArgumentsException("Invalid " + RunnerArguments.SLOT_ID_OPTION + ": " + value);
				options.slotId = value;
			}
			else if (option.equals(RunnerArguments.RESUME_SLOT_OPTION))
			{
				if (!NestedSessionManager.HARNESS_SESSION_ID.matcher(value).matches())
				{
					throw new InvalidArgumentsException("Invalid " + RunnerArguments.RESUME_SLOT_OPTION + ": " + value);
				}
				options.resumeSlot = value;
			}
			else if (option.equals(RunnerArguments.HARNESS_HOME_OPTION))
				options.harnessHome = Path.of(value);
			else if (option.equals(RunnerArguments.ANSWER_SCHEMA_OPTION))
				options.answerSchema = Path.of(value);
			else if (option.equals(RunnerArguments.SANDBOXED_REQUESTER_PROJECT_OPTION))
				options.sandboxedRequesterProject = Path.of(value);
			else if (option.equals(RunnerArguments.ORIGINAL_PROJECT_OPTION))
				options.originalProject = Path.of(value);
			else if (option.equals(RunnerArguments.ORIGINAL_WORKSPACE_OPTION))
				options.originalWorkspace = Path.of(value);
			else if (option.equals(RunnerArguments.STUB_DIRECTORY_OPTION))
			{
				String problem = StubDirectory.problem(value);
				if (problem != null)
				{
					throw new InvalidArgumentsException(option + " must name a directory of the workspace by a " +
						"relative path, but " + problem + ": " + value);
				}
				options.stubDirectory = value;
			}
			else if (option.equals(RunnerArguments.STARTUP_PERMIT_OPTION))
			{
				if (!SlotStartup.isGeneration(value))
					throw new InvalidArgumentsException("Invalid " + RunnerArguments.STARTUP_PERMIT_OPTION + ": " + value);
			}
			else
				options.input = Path.of(value);
			index += 2;
		}
		if (options.artifact == null)
			throw new InvalidArgumentsException("Missing --artifact");
		if (options.receipt != null && options.output == null)
			throw new InvalidArgumentsException("--receipt requires --output");
		OutputTranscript.requireKeptForReceipt(options.output, options.receipt);
		if (options.requestDepth > 0 && options.sessionRequests == 0)
			throw new InvalidArgumentsException("--request-depth requires --session-requests");
		if (options.input != null && options.conversation != null)
			throw new InvalidArgumentsException(Conversation.OPTION + " and --input cannot be used together");
		if (options.resumeSlot != null && options.slotId == null)
		{
			throw new InvalidArgumentsException(RunnerArguments.RESUME_SLOT_OPTION + " requires " +
				RunnerArguments.SLOT_ID_OPTION);
		}
		if (startupPermit != null && options.slotId == null)
			throw new InvalidArgumentsException(RunnerArguments.STARTUP_PERMIT_OPTION + " requires " +
				RunnerArguments.SLOT_ID_OPTION);
		if (inheritsDeniedReads && (options.resumeSlot == null || startupPermit == null))
		{
			throw new InvalidArgumentsException(RunnerArguments.INHERITED_DENY_READ_OPTION + " requires " +
				RunnerArguments.RESUME_SLOT_OPTION + " and " + RunnerArguments.STARTUP_PERMIT_OPTION);
		}
		requireProfile(harness, model, effort);
		AuthenticationOptions authentication = AuthenticationOptions.parse(args);
		Path resultsFolder = temporaryRoot.resultsFolder(explicitResultsFolder);
		// A request server or a broker names the results folder of the runner that it starts, with a startup permit, and
		// the prompt optimizer names that of its session. Each passes a real path, which stays as given, so that the
		// launch is refused if a link has since moved the folder. Any other runner chooses its results folder here.
		boolean choosesResultsFolder = startupPermit == null && !optimizerSession;
		// A path that holds "." or ".." is no real path, and removing ".." from it as text could name another folder
		boolean holdsDotName = !resultsFolder.equals(resultsFolder.normalize());
		if (choosesResultsFolder || holdsDotName)
			resultsFolder = reachedResultsFolder(resultsFolder);
		if (options.stubDirectory != null && options.workspace == null)
		{
			throw new InvalidArgumentsException(RunnerArguments.STUB_DIRECTORY_OPTION + " requires --workspace, " +
				"whose copy holds the stub directory");
		}
		if (options.harnessHome != null)
			requireHarnessHome(options.harnessHome, resultsFolder, options.installCat, options.plugins, authentication);
		return new HarnessRunnerOptions(options.artifact, project, resultsFolder, model, effort, options.output,
			options.receipt, options.sessionTranscripts, options.installCat, options.maximumConcurrency,
			options.deniedReads, options.readOnlyEvidence, options.workspace, options.sessionRequests,
			options.capacityWait, options.requestDepth, options.input, options.conversation, options.policyBound,
			options.extraPermissions,
			options.turnCopy, options.continueAfterFailedTurn, options.slotId, options.resumeSlot, options.plugins,
			options.resultProjectLinks, authentication, options.readOnlyLinks, options.harnessHome,
			options.stubDirectory, options.answerSchema, options.skipGitignored, null,
			options.sandboxedRequesterProject, folderOrigins(project, options), options.catDenials()).
			withDeniedCopies();
	}

	/**
	 * Returns the path that an absolute path's links lead to.
	 *
	 * @param path the absolute path, which need not exist
	 * @return the path that the path's links lead to
	 * @throws UncheckedIOException if a symbolic link in the path cannot be read
	 */
	private static Path realPath(Path path)
	{
		try
		{
			return RealPaths.resolve(path);
		}
		catch (IOException e)
		{
			throw new UncheckedIOException(e);
		}
	}

	/**
	 * Returns the folder that the operating system reaches for the path of a results folder.
	 *
	 * @param path the absolute path, which need not exist
	 * @return the path that the path's links lead to, with each link followed before a later {@code ..} applies
	 * @throws InvalidArgumentsException if the path cannot be resolved, such as when the operating system cannot follow
	 *                                   it up to a {@code ..}, or a symbolic link leads back to itself
	 */
	private static Path reachedResultsFolder(Path path)
	{
		try
		{
			// RealPaths removes ".." as text after a missing name, so the operating system must first follow each ".."
			for (int index = 0; index < path.getNameCount(); ++index)
			{
				if (path.getName(index).toString().equals(".."))
					path.getRoot().resolve(path.subpath(0, index + 1)).toRealPath();
			}
			return RealPaths.resolve(path);
		}
		catch (IOException e)
		{
			throw new InvalidArgumentsException("The results folder " + path + " cannot be resolved: " + e);
		}
	}

	/**
	 * Pairs each folder that the launch names with the folder that the launch says it is a copy of.
	 *
	 * @param project the launch's project folder
	 * @param options the parsed options
	 * @return the original folder of each copy, by the copy
	 * @throws InvalidArgumentsException if the launch names the original of a workspace and no workspace
	 */
	private static Map<Path, Path> folderOrigins(Path project, ParsedOptions options)
	{
		Map<Path, Path> origins = new HashMap<>();
		if (options.originalProject != null)
			origins.put(project, options.originalProject);
		if (options.originalWorkspace != null)
		{
			if (options.workspace == null)
			{
				throw new InvalidArgumentsException(RunnerArguments.ORIGINAL_WORKSPACE_OPTION +
					" requires --workspace");
			}
			origins.put(options.workspace, options.originalWorkspace);
		}
		return origins;
	}

	/**
	 * Requires that a launch's harness home is an existing folder that the runner can leave alone, and that the launch
	 * asks for nothing that would write into it or replace its login.
	 *
	 * @param harnessHome    the folder that follows {@value RunnerArguments#HARNESS_HOME_OPTION}
	 * @param resultsFolder  the launch's results folder
	 * @param installCat     whether the launch installs CAT
	 * @param plugins        the launch's trial plugins
	 * @param authentication the launch's choice of the source home
	 * @throws InvalidArgumentsException if {@code harnessHome} is relative, does not exist, is not a folder, lies inside
	 *                                   the results folder or holds it, or the launch also installs plugins or chooses a
	 *                                   source home
	 */
	private static void requireHarnessHome(Path harnessHome, Path resultsFolder, boolean installCat,
		List<TrialPluginInput> plugins, AuthenticationOptions authentication)
	{
		String option = RunnerArguments.HARNESS_HOME_OPTION;
		if (!harnessHome.isAbsolute())
			throw new InvalidArgumentsException(option + " must be an absolute path: " + harnessHome);
		if (!Files.isDirectory(harnessHome))
			throw new InvalidArgumentsException(option + " must name an existing folder: " + harnessHome);
		if (installCat)
		{
			throw new InvalidArgumentsException(option + " cannot be used with --install-cat, which installs CAT into the " +
				"session's harness home, and the runner writes nothing into " + harnessHome);
		}
		if (!plugins.isEmpty())
		{
			throw new InvalidArgumentsException(option + " cannot be used with --plugin, which installs a plugin into the " +
				"session's harness home, and the runner writes nothing into " + harnessHome);
		}
		if (authentication.home().isPresent())
		{
			throw new InvalidArgumentsException(option + " cannot be used with " + AuthenticationOptions.HOME_OPTION +
				": the session runs on the login of " + harnessHome);
		}
		try
		{
			Path home = RealPaths.resolve(harnessHome.toAbsolutePath());
			Path results = RealPaths.resolve(resultsFolder.toAbsolutePath());
			if (home.startsWith(results) || results.startsWith(home))
			{
				throw new InvalidArgumentsException(option + " must lie outside the results folder and not hold it, because " +
					"the runner removes the content of the results folder: " + harnessHome + " and " + resultsFolder);
			}
		}
		catch (IOException e)
		{
			throw new InvalidArgumentsException(option + " " + harnessHome + " cannot be resolved: " + e.getMessage());
		}
	}

	/**
	 * Returns the broker-only startup generation from a validated runner command.
	 *
	 * @param args the runner's options
	 * @return the generation, or empty if the command is not a broker-managed spawn
	 * @throws NullPointerException if {@code args} is null
	 * @throws InvalidArgumentsException if the option is duplicated, incomplete or malformed
	 */
	public static Optional<String> startupPermit(String[] args)
	{
		requireThat(args, "args").isNotNull();
		String result = null;
		for (int index = 0; index < args.length; ++index)
		{
			if (!args[index].equals(RunnerArguments.STARTUP_PERMIT_OPTION))
				continue;
			if (result != null)
				throw new InvalidArgumentsException("Duplicate " + RunnerArguments.STARTUP_PERMIT_OPTION);
			if (index + 1 >= args.length)
				throw new InvalidArgumentsException("Missing value for " + RunnerArguments.STARTUP_PERMIT_OPTION);
			++index;
			result = args[index];
			if (!SlotStartup.isGeneration(result))
				throw new InvalidArgumentsException("Invalid " + RunnerArguments.STARTUP_PERMIT_OPTION + ": " + result);
		}
		return Optional.ofNullable(result);
	}

	/**
	 * Reads the file of extra permissions that a launch names.
	 *
	 * @param json the document mapper
	 * @param file the file that follows {@value ExtraPermissions#OPTION}, or {@code null} if the launch names none
	 * @return the permissions that the file lists, or none if {@code file} is {@code null}
	 * @throws NullPointerException      if {@code json} is null
	 * @throws InvalidArgumentsException if the file does not exist, cannot be read, or is not valid, such as when it
	 *                                   names an unknown field, a relative path or a host pattern
	 */
	public static ExtraPermissions readExtraPermissions(JsonMapper json, Path file)
	{
		requireThat(json, "json").isNotNull();
		if (file == null)
			return ExtraPermissions.NONE;
		try
		{
			return ExtraPermissions.read(json, file.toAbsolutePath());
		}
		catch (IOException e)
		{
			throw new InvalidArgumentsException(e.getMessage());
		}
	}

	/**
	 * Reads the file of extra permissions that a runner's starter wrote for the runner.
	 *
	 * @param json   the document mapper
	 * @param file   the file that follows {@value ExtraPermissions#OPTION}, or {@code null} if the launch names none
	 * @param sha256 the SHA-256 digest of the bytes that the starter wrote, as {@link RunnerInputFile#digest} returns
	 *               it, or {@code null} if the launch names none
	 * @return the permissions that the file lists, or none if {@code file} is {@code null}
	 * @throws NullPointerException      if {@code json} is null
	 * @throws InvalidArgumentsException if the file is not valid, such as when it names an unknown field, a relative path
	 *                                   or a host pattern
	 * @throws SessionRefusedException   if {@code file} is not null and {@code sha256} is null, the file does not exist,
	 *                                   or its digest differs from {@code sha256}
	 * @throws IOException               if the file cannot be read or exceeds {@value ExtraPermissions#MAXIMUM_BYTES}
	 *                                   bytes
	 */
	public static ExtraPermissions readExtraPermissions(JsonMapper json, Path file, String sha256) throws IOException
	{
		requireThat(json, "json").isNotNull();
		if (file == null)
			return ExtraPermissions.NONE;
		Path source = file.toAbsolutePath();
		String content = RunnerInputFile.readUtf8(source, sha256, ExtraPermissions.MAXIMUM_BYTES, "extra permissions");
		try
		{
			return ExtraPermissions.fromDocument(json.readTree(content), "The extra permissions file " + source);
		}
		catch (IOException | JacksonException e)
		{
			throw new InvalidArgumentsException(e.getMessage());
		}
	}

	/**
	 * Reads the JSON schema that a launch's schema file holds.
	 *
	 * @param json the document mapper
	 * @param file the file that follows {@value RunnerArguments#ANSWER_SCHEMA_OPTION}, or {@code null} if the launch
	 *             names none
	 * @return the schema as compact JSON text, or {@code null} if {@code file} is {@code null}
	 * @throws NullPointerException      if {@code json} is null
	 * @throws InvalidArgumentsException if the file cannot be read or does not hold one JSON object
	 */
	public static String readAnswerSchema(JsonMapper json, Path file)
	{
		requireThat(json, "json").isNotNull();
		if (file == null)
			return null;
		String content;
		try
		{
			content = Files.readString(file, UTF_8);
		}
		catch (IOException e)
		{
			throw new InvalidArgumentsException(RunnerArguments.ANSWER_SCHEMA_OPTION + " " + file +
				" cannot be read as JSON: " + e.getMessage());
		}
		return compactSchema(json, file, content);
	}

	/**
	 * Reads the schema file that a runner's starter wrote for the runner.
	 *
	 * @param json   the document mapper
	 * @param file   the file that follows {@value RunnerArguments#ANSWER_SCHEMA_OPTION}, or {@code null} if the launch
	 *               names none
	 * @param sha256 the SHA-256 digest of the bytes that the starter wrote, as {@link RunnerInputFile#digest} returns
	 *               it, or {@code null} if the launch names none
	 * @return the schema as compact JSON text, or {@code null} if {@code file} is {@code null}
	 * @throws NullPointerException      if {@code json} is null
	 * @throws InvalidArgumentsException if the file does not hold one JSON object
	 * @throws SessionRefusedException   if {@code file} is not null and {@code sha256} is null, the file does not exist,
	 *                                   or its digest differs from {@code sha256}
	 * @throws IOException               if the file cannot be read or exceeds {@value #MAXIMUM_ANSWER_SCHEMA_BYTES}
	 *                                   bytes
	 */
	public static String readAnswerSchema(JsonMapper json, Path file, String sha256) throws IOException
	{
		requireThat(json, "json").isNotNull();
		if (file == null)
			return null;
		return compactSchema(json, file,
			RunnerInputFile.readUtf8(file, sha256, MAXIMUM_ANSWER_SCHEMA_BYTES, "answer schema"));
	}

	/**
	 * Returns the schema that a schema file's text holds.
	 *
	 * @param json    the document mapper
	 * @param file    the schema file
	 * @param content the file's text
	 * @return the schema as compact JSON text
	 * @throws InvalidArgumentsException if {@code content} does not hold one JSON object
	 */
	private static String compactSchema(JsonMapper json, Path file, String content)
	{
		JsonNode schema;
		try
		{
			schema = json.readTree(content);
		}
		catch (JacksonException e)
		{
			throw new InvalidArgumentsException(RunnerArguments.ANSWER_SCHEMA_OPTION + " " + file +
				" cannot be read as JSON: " + e.getMessage());
		}
		if (!schema.isObject())
		{
			throw new InvalidArgumentsException(RunnerArguments.ANSWER_SCHEMA_OPTION + " " + file +
				" must hold a JSON object, but holds: " + schema.getNodeType());
		}
		return json.writeValueAsString(schema);
	}

	/**
	 * Parses the whole-number value of an option.
	 *
	 * @param option the option
	 * @param value  the option's value
	 * @return the number
	 * @throws InvalidArgumentsException if {@code value} is not a whole number
	 */
	public static int parseInteger(String option, String value)
	{
		try
		{
			return Integer.parseInt(value);
		}
		catch (NumberFormatException _)
		{
			throw new InvalidArgumentsException(option + " requires a whole number: " + value);
		}
	}

	/**
	 * Parses the whole-number value of an option.
	 *
	 * @param option the option
	 * @param value  the option's value
	 * @return the number
	 * @throws InvalidArgumentsException if {@code value} is not a whole number
	 */
	public static long parseLong(String option, String value)
	{
		try
		{
			return Long.parseLong(value);
		}
		catch (NumberFormatException _)
		{
			throw new InvalidArgumentsException(option + " requires a whole number: " + value);
		}
	}

	/**
	 * A runner launcher's launch, which ends with an exit status.
	 */
	@FunctionalInterface
	public interface Launch
	{
		/**
		 * Runs the launch.
		 *
		 * @return the launch's exit status
		 * @throws InvalidArgumentsException if the launch's options are invalid
		 * @throws IOException                if the launch fails
		 */
		int run() throws IOException;
	}

	/**
	 * Runs a runner launcher's launch. A launch whose options are invalid is refused: only the reason is printed, as
	 * one line without a stack trace, and the launch ends with status {@value #REFUSED_LAUNCH_STATUS}, as every other
	 * refused launch does. Any other failure, including an {@link IllegalArgumentException} that the running launch
	 * raises, propagates.
	 *
	 * @param launch the launch
	 * @param errors receives the reason for a refusal
	 * @return the launch's exit status, or {@value #REFUSED_LAUNCH_STATUS} if its options are invalid
	 * @throws NullPointerException if any of the arguments are null
	 * @throws IOException          if the launch fails
	 */
	public static int refusingInvalidArguments(Launch launch, PrintWriter errors) throws IOException
	{
		requireThat(launch, "launch").isNotNull();
		requireThat(errors, "errors").isNotNull();
		try
		{
			return launch.run();
		}
		catch (InvalidArgumentsException e)
		{
			errors.println(e.getMessage());
			return REFUSED_LAUNCH_STATUS;
		}
	}

	/**
	 * Runs a launcher's launch as the outermost step of the launcher's program, so that its user reads why it stopped
	 * rather than a stack trace. A launch whose options are invalid is refused as
	 * {@link #refusingInvalidArguments(Launch, PrintWriter)} refuses it. A launch that fails with an
	 * {@link IOException}, such as when the harness refuses to start a session or a file may not be read, prints what
	 * failed without a stack trace and ends with status {@value #FAILED_LAUNCH_STATUS}. Any other failure propagates.
	 *
	 * @param launch the launch
	 * @param errors receives the reason for a refusal or a failure
	 * @return the launch's exit status, {@value #REFUSED_LAUNCH_STATUS} if its options are invalid, or
	 *         {@value #FAILED_LAUNCH_STATUS} if it fails with an {@link IOException}
	 * @throws NullPointerException if any of the arguments are null
	 */
	public static int reportingFailures(Launch launch, PrintWriter errors)
	{
		requireThat(launch, "launch").isNotNull();
		requireThat(errors, "errors").isNotNull();
		try
		{
			return refusingInvalidArguments(launch, errors);
		}
		catch (IOException e)
		{
			errors.println(describe(e));
			return FAILED_LAUNCH_STATUS;
		}
	}

	/**
	 * Describes a failed launch. The message of a file-system failure that names only its file, such as
	 * an {@link AccessDeniedException}, does not say what went wrong, so the reason follows the file.
	 *
	 * @param failure the failure
	 * @return the description
	 */
	static String describe(IOException failure)
	{
		if (failure instanceof FileSystemException fileSystem && fileSystem.getFile() != null &&
			fileSystem.getReason() == null)
		{
			String reason = switch (failure)
			{
				case AccessDeniedException _ -> "permission denied";
				case NoSuchFileException _ -> "no such file or folder";
				default -> failure.getClass().getSimpleName();
			};
			return fileSystem.getMessage() + ": " + reason;
		}
		String message = failure.getMessage();
		if (message == null || message.isBlank())
			return failure.getClass().getSimpleName();
		return message;
	}

	/**
	 * A request to print the model and effort of one CAT agent definition.
	 *
	 * @param artifact the artifact whose {@code agents} folder holds the definition
	 * @param agent    the agent's name
	 */
	public record ProfileRequest(Path artifact, String agent)
	{
		/**
		 * Creates a request.
		 *
		 * @param artifact the artifact whose {@code agents} folder holds the definition
		 * @param agent    the agent's name
		 * @throws NullPointerException     if any of the arguments are null
		 * @throws IllegalArgumentException if {@code agent} is blank
		 */
		public ProfileRequest
		{
			requireThat(artifact, "artifact").isNotNull();
			requireThat(agent, "agent").isNotBlank();
		}
	}

	/**
	 * The model and effort that a CAT agent definition names.
	 *
	 * @param model  the model
	 * @param effort the reasoning effort
	 */
	public record AgentProfile(String model, String effort)
	{
		/**
		 * Creates a profile.
		 *
		 * @param model  the model
		 * @param effort the reasoning effort
		 * @throws NullPointerException     if any of the arguments are null
		 * @throws IllegalArgumentException if any of the arguments are blank
		 */
		public AgentProfile
		{
			requireThat(model, "model").isNotBlank();
			requireThat(effort, "effort").isNotBlank();
		}
	}

	/**
	 * Reads one agent definition of a harness.
	 */
	@FunctionalInterface
	public interface ProfileReader
	{
		/**
		 * Reads the model and effort that an agent definition names.
		 *
		 * @param artifact the artifact that holds the definition
		 * @param agent    the agent's name
		 * @return the definition's model and effort
		 * @throws IOException if the definition is malformed or cannot be read
		 */
		AgentProfile read(Path artifact, String agent) throws IOException;
	}

	/**
	 * Returns the request that a launch makes when it is exactly {@code --resolve-profile --artifact <path> --agent
	 * <name>}, with the two options in either order. A launch that names anything else is not a profile request.
	 *
	 * @param args the launch's arguments
	 * @return the request, or empty if the launch is not exactly that
	 * @throws NullPointerException if {@code args} is null
	 */
	public static Optional<ProfileRequest> profileRequest(String[] args)
	{
		requireThat(args, "args").isNotNull();
		if (args.length != 5 || !args[0].equals(RESOLVE_PROFILE_OPTION))
			return Optional.empty();
		String artifact = null;
		String agent = null;
		for (int index = 1; index < args.length; index += 2)
		{
			switch (args[index])
			{
				case OVERRIDE_OPTION -> artifact = args[index + 1];
				case "--agent" -> agent = args[index + 1];
				default ->
				{
					return Optional.empty();
				}
			}
		}
		if (artifact == null || agent == null || agent.isBlank())
			return Optional.empty();
		return Optional.of(new ProfileRequest(Path.of(artifact), agent));
	}

	/**
	 * Prints the model and effort of a CAT agent definition, as a runner launcher's {@code --resolve-profile} does,
	 * without starting a harness. The launch must be exactly {@code --resolve-profile --artifact <path> --agent
	 * <name>}: the option reads one definition of the artifact that the launch names and runs none of its code, so it is
	 * not the override that {@link #refusesOverride} refuses.
	 * <p>
	 * The output is four lines, {@code harness=<harness>}, {@code owner=agent:<name>}, {@code model=<model>} and
	 * {@code effort=<effort>}.
	 *
	 * @param harness   the harness whose runner runs the launch, such as {@code claude} or {@code codex}
	 * @param extension the file name extension of the harness's agent definitions, with its dot
	 * @param args      the launch's arguments
	 * @param reader    reads a definition
	 * @param output    receives the profile
	 * @param errors    receives the reason for a refusal or a failure
	 * @return {@code 0} after the profile is printed, {@value #ABSENT_AGENT_STATUS} if the artifact defines no such
	 *         agent, {@value #REFUSED_LAUNCH_STATUS} if the launch is not exactly that, or
	 *         {@value #FAILED_LAUNCH_STATUS} if the definition is malformed or cannot be read
	 * @throws NullPointerException if any of the arguments are null
	 */
	public static int resolveProfile(String harness, String extension, String[] args, ProfileReader reader,
		PrintWriter output, PrintWriter errors)
	{
		requireThat(harness, "harness").isNotBlank();
		requireThat(extension, "extension").isNotBlank();
		requireThat(args, "args").isNotNull();
		requireThat(reader, "reader").isNotNull();
		requireThat(output, "output").isNotNull();
		requireThat(errors, "errors").isNotNull();
		return reportingFailures(() ->
		{
			ProfileRequest request = profileRequest(args).orElseThrow(() -> new InvalidArgumentsException(
				"Usage: " + harness + "-runner " + RESOLVE_PROFILE_OPTION + " --artifact <path> --agent <name>"));
			String agent = request.agent();
			if (!AGENT_NAME.matcher(agent).matches())
				throw new InvalidArgumentsException("Invalid CAT " + harness + " agent name: " + agent);
			Path definition = request.artifact().resolve("agents").resolve(agent + extension);
			if (!Files.isRegularFile(definition, LinkOption.NOFOLLOW_LINKS))
			{
				errors.println("CAT " + harness + " agent does not exist: " + agent);
				return ABSENT_AGENT_STATUS;
			}
			AgentProfile profile = reader.read(request.artifact(), agent);
			output.print("harness=" + harness + "\nowner=agent:" + agent + "\nmodel=" + profile.model() +
				"\neffort=" + profile.effort() + "\n");
			output.flush();
			return 0;
		}, errors);
	}

	/**
	 * Refuses a runner launcher's launch that names {@code --artifact}. A runner launcher runs outside the sandbox of
	 * the agent that starts it, so it always runs its own CAT artifact: the option would let the agent run code of its
	 * choice outside its sandbox.
	 *
	 * A profile resolution that names the option, as {@link #profileRequest} defines it, starts nothing and is not
	 * refused.
	 *
	 * @param harness the harness whose runner the launcher runs, such as {@code claude} or {@code codex}
	 * @param args    the launch's arguments
	 * @param errors  receives the reason for a refusal
	 * @return {@code true} if the launch names the option, after the reason is written to {@code errors}
	 * @throws NullPointerException     if any of the arguments are null
	 * @throws IllegalArgumentException if {@code harness} is blank
	 */
	public static boolean refusesOverride(String harness, String[] args, PrintWriter errors)
	{
		requireThat(harness, "harness").isNotBlank();
		requireThat(args, "args").isNotNull();
		requireThat(errors, "errors").isNotNull();
		if (profileRequest(args).isPresent())
			return false;
		for (String arg : args)
		{
			if (arg.equals(OVERRIDE_OPTION))
			{
				errors.println(harness + "-runner refuses " + arg + ": it always runs its own CAT artifact and the " +
					harness + " command that the PATH finds. Remove " + arg + ".");
				return true;
			}
		}
		return false;
	}

	/**
	 * Refuses a runner launcher's launch whose project is the user's home folder or contains it, which
	 * {@link HomeProject} refuses as a CAT project. The project is the folder that the launch's {@code --project}
	 * names, resolved against {@code workingDirectory}, or {@code workingDirectory} if the launch names none. A launch
	 * whose environment names no home folder is not refused.
	 *
	 * @param args             the launch's arguments
	 * @param workingDirectory the directory from which the launcher was started
	 * @param environment      the launcher's environment
	 * @param platform         the platform that the launcher runs on, whose home variable names the home folder
	 * @param errors           receives the reason for a refusal
	 * @return {@code true} if the launch is refused, after the reason is written to {@code errors}
	 * @throws NullPointerException if any of the arguments are null
	 */
	public static boolean refusesHomeProject(String[] args, Path workingDirectory, Map<String, String> environment,
		Platform platform, PrintWriter errors)
	{
		requireThat(args, "args").isNotNull();
		requireThat(workingDirectory, "workingDirectory").isNotNull();
		requireThat(environment, "environment").isNotNull();
		requireThat(platform, "platform").isNotNull();
		requireThat(errors, "errors").isNotNull();
		Optional<String> refusal = homeProjectRefusal(args, workingDirectory, environment, platform);
		if (refusal.isEmpty())
			return false;
		errors.println(refusal.get());
		return true;
	}

	/**
	 * Returns why a runner launcher refuses a launch whose project is the user's home folder or contains it, as
	 * {@link #refusesHomeProject} decides.
	 *
	 * @param args             the launch's arguments
	 * @param workingDirectory the folder against which the launch's {@code --project} resolves, and the project if
	 *                         the launch names none
	 * @param environment      the launcher's environment
	 * @param platform         the platform that the launcher runs on, whose home variable names the home folder
	 * @return the reason, or empty if the launch is not refused
	 * @throws NullPointerException if any of the arguments are null
	 */
	public static Optional<String> homeProjectRefusal(String[] args, Path workingDirectory,
		Map<String, String> environment, Platform platform)
	{
		requireThat(args, "args").isNotNull();
		requireThat(workingDirectory, "workingDirectory").isNotNull();
		requireThat(environment, "environment").isNotNull();
		requireThat(platform, "platform").isNotNull();
		String home = environment.get(platform.homeVariable());
		if (home == null || home.isBlank())
			return Optional.empty();
		Path project = workingDirectory;
		for (int index = 0; index + 1 < args.length; ++index)
		{
			if (args[index].equals("--project"))
				project = workingDirectory.resolve(args[index + 1]);
		}
		return HomeProject.refusal(project, Path.of(home));
	}

	/**
	 * Returns a runner command that names an artifact.
	 *
	 * @param args     the runner command, optionally starting with {@code serve}
	 * @param artifact the artifact to name when the command names none
	 * @return {@code args} if it names {@code --artifact}; otherwise {@code args} with {@code --artifact <artifact>}
	 *   after its command
	 * @throws NullPointerException if any argument is null
	 */
	public static String[] withArtifact(String[] args, Path artifact)
	{
		requireThat(args, "args").isNotNull();
		requireThat(artifact, "artifact").isNotNull();
		if (Arrays.asList(args).contains("--artifact"))
			return args;
		List<String> result = new ArrayList<>(Arrays.asList(args));
		int position = 0;
		if (!result.isEmpty() && result.getFirst().equals("serve"))
			position = 1;
		result.addAll(position, List.of("--artifact", artifact.toString()));
		return result.toArray(String[]::new);
	}

	/**
	 * Refuses a launch that selects a CAT agent definition with {@code --agent} and also names {@code --model} or
	 * {@code --effort}, because the agent definition supplies the model and the effort.
	 *
	 * @param args the launch's options
	 * @throws NullPointerException     if {@code args} is null
	 * @throws IllegalArgumentException if {@code args} names {@code --model} or {@code --effort}
	 */
	public static void requireNoProfileBesideAgent(String[] args)
	{
		requireThat(args, "args").isNotNull();
		for (String arg : args)
		{
			if (arg.equals("--model") || arg.equals("--effort"))
			{
				throw new InvalidArgumentsException("--agent cannot be combined with --model or --effort: the CAT agent " +
					"definition supplies the model and the effort.");
			}
		}
	}

	/**
	 * Returns the artifact that a launch names.
	 *
	 * @param args the launch's options
	 * @return the path after {@code --artifact}, or {@code null} if the launch names none
	 * @throws NullPointerException if {@code args} is null
	 */
	public static Path artifactOption(String[] args)
	{
		requireThat(args, "args").isNotNull();
		for (int index = 0; index + 1 < args.length; ++index)
		{
			if (args[index].equals("--artifact"))
				return Path.of(args[index + 1]);
		}
		return null;
	}

	/**
	 * Returns the harness home that a launch names, before the launch's other options are parsed, so that a launcher
	 * can choose its authentication from it.
	 *
	 * @param args the launch's options
	 * @return the path after {@value RunnerArguments#HARNESS_HOME_OPTION}, or {@code null} if the launch names none
	 * @throws NullPointerException     if {@code args} is null
	 * @throws InvalidArgumentsException if the path is not absolute or is not a path
	 */
	public static Path harnessHomeOption(String[] args)
	{
		requireThat(args, "args").isNotNull();
		for (int index = 0; index + 1 < args.length; ++index)
		{
			if (args[index].equals(RunnerArguments.HARNESS_HOME_OPTION))
			{
				Path home;
				try
				{
					home = Path.of(args[index + 1]);
				}
				catch (InvalidPathException _)
				{
					throw new InvalidArgumentsException(RunnerArguments.HARNESS_HOME_OPTION + " is not a path: " +
						args[index + 1]);
				}
				if (!home.isAbsolute())
				{
					throw new InvalidArgumentsException(RunnerArguments.HARNESS_HOME_OPTION +
						" must be an absolute path: " + home);
				}
				return home;
			}
		}
		return null;
	}

	/**
	 * Returns a launch's options without {@value RunnerArguments#HARNESS_HOME_OPTION} and its value, for a command that
	 * reads the options that it knows and refuses the rest.
	 *
	 * @param args the launch's options
	 * @return the options in order, without the harness home option
	 * @throws NullPointerException if {@code args} is null
	 */
	public static String[] withoutHarnessHome(String[] args)
	{
		requireThat(args, "args").isNotNull();
		List<String> kept = new ArrayList<>(args.length);
		for (int index = 0; index < args.length; ++index)
		{
			if (args[index].equals(RunnerArguments.HARNESS_HOME_OPTION) && index + 1 < args.length)
				++index;
			else
				kept.add(args[index]);
		}
		return kept.toArray(String[]::new);
	}

	/**
	 * Returns a launch's options with the model and effort that its CAT agent definition names.
	 *
	 * @param args   the launch's options, without {@code --agent}, {@code --model} and {@code --effort}
	 * @param model  the agent definition's model
	 * @param effort the agent definition's reasoning effort
	 * @return {@code args} followed by {@code --model <model> --effort <effort>}
	 * @throws NullPointerException     if any of the arguments are null
	 * @throws IllegalArgumentException if {@code args} names {@code --model} or {@code --effort}, or {@code model}
	 *                                  or {@code effort} are blank
	 */
	public static String[] withAgentProfile(String[] args, String model, String effort)
	{
		requireNoProfileBesideAgent(args);
		requireThat(model, "model").isNotBlank();
		requireThat(effort, "effort").isNotBlank();
		List<String> result = new ArrayList<>(Arrays.asList(args));
		result.addAll(List.of("--model", model, "--effort", effort));
		return result.toArray(String[]::new);
	}

	/**
	 * Refuses a launch that names no model or no reasoning effort, before it takes a capacity slot or starts a harness.
	 * Neither CAT nor the runner chooses either one for the caller.
	 *
	 * @param harness the harness that the launch starts, such as {@code claude} or {@code codex}
	 * @param model   the model that the launch names, or an empty string if it names none
	 * @param effort  the reasoning effort that the launch names, or an empty string if it names none
	 * @throws NullPointerException     if any of the arguments are null
	 * @throws IllegalArgumentException if {@code model} or {@code effort} are blank. The message names each missing
	 *                                  option and where to list the values that the harness supports.
	 */
	public static void requireProfile(String harness, String model, String effort)
	{
		requireThat(harness, "harness").isNotNull();
		requireThat(model, "model").isNotNull();
		requireThat(effort, "effort").isNotNull();
		String missing;
		if (model.isBlank() && effort.isBlank())
			missing = "--model and --effort";
		else if (model.isBlank())
			missing = "--model";
		else if (effort.isBlank())
			missing = "--effort";
		else
			return;
		String values = switch (harness)
		{
			case "claude" -> " `claude --help` lists the models under --model and the efforts under --effort.";
			case "codex" -> " `codex debug models` lists the models and the reasoning efforts that each accepts.";
			default -> "";
		};
		throw new InvalidArgumentsException("Missing " + missing +
			". A nested session requires both --model and --effort." + values);
	}

	/**
	 * Returns bridge command usage for one concrete launcher.
	 *
	 * @param launcherName the executable users invoke
	 * @return the complete usage text
	 */
	public static String usage(String launcherName)
	{
		requireThat(launcherName, "launcherName").isNotBlank();
		return "Usage: " + launcherName + " [--project <path>] [--results <path>] " +
			"(--model <name> --effort <level> | --agent <name>) [--output <path>] [--receipt <path>] " +
			"[--session-transcripts] [--install-cat] [--read-only-links] [--skip-gitignored] [--held-out] " +
			"[--max-concurrency <1..16>] " +
			"[--deny-read <path>]... [--cat-deny-read <path>]... [--read-only-evidence <path>]... " +
			"[--workspace <path>] [--plugin <path>]... " +
			"[--session-requests <count>] [--request-depth <levels>] [--input <file> | --conversation <folder>] " +
			"[--capacity-wait <seconds>] [--extra-permissions <file>] [--slot-id <id>] [--harness-home <dir>] " +
			"[--stub-directory <path>] [--answer-schema <file>] [--home <dir>]\n       " + launcherName + " " +
			RESOLVE_PROFILE_OPTION + " --artifact <path> --agent <name>" +
			"\n\n--deny-read <path>: a file or directory that the session, and every session that it requests, must not " +
			"read, with everything below it. No --read-only-evidence or project link gives the session anything below it." +
			" CAT refuses a launch whose --deny-read names all of the project or of the workspace, a folder that holds " +
			"one of them, or the folder that one of them is a copy of. The session's copies of its project and of its " +
			"workspace leave out such a path inside them, also where a link leads to it, and also a login or key file. " +
			"Git data can hold the content of a denied file, so the copies of a launch with --deny-read, wherever its path " +
			"is, or of one that denies a path inside them that they would otherwise take, or of one in which CAT denies " +
			"a login or key file inside them, leave out every .git below them, the Git folder that it names, and every " +
			"bare repository. A repository in a folder of them therefore reaches the session as its files, without its " +
			"history. A hard link to a denied file is still copied, and the history of the original repository outside " +
			"the session stays readable where the sandbox allows it. A resumed session keeps the copies that its start " +
			"made, so a resume is refused that denies a path that they may hold. A resume in which CAT denies a login or " +
			"key file inside the project or workspace is also refused if the start left no Git data out and the copies " +
			"hold some. Start a new session instead of such a resume." +
			"\n--cat-deny-read <path>: a path that CAT hides for its own purposes, which the session does not read either " +
			"and its copies leave out. It takes nothing from what a --deny-read path denies, and the session still reads " +
			"the evidence that the launch names below it." +
			"\n\n--input <file>: a JSON Lines file with one record per line, one " +
			"{\"type\":\"turn\",\"prompt\":\"<text>\"} record for each prompt, then {\"type\":\"complete\"}. " +
			"A plain-text file is refused." +
			"\n--workspace <path>: a directory whose files are copied into the project on top of --project; a path that " +
			"the project already holds is refused, so it cannot name the project itself. It does not make a folder " +
			"writable." +
			"\n--stub-directory <path>: a directory of the --workspace copy, written relative to the workspace with /, " +
			"whose programs the session puts first on its agent's command search path, so that a command of the agent " +
			"runs a stub of that name, and whose real programs a sandboxed session's commands cannot " +
			"run. A stub with a line that contains " + StubbedPrograms.ALLOW_REAL_PROGRAM_MARKER +
			" leaves its real program runnable. The baseline commit of the session's project leaves the directory out. " +
			"It requires --workspace." +
			"\n--answer-schema <file>: a file that holds a JSON schema, which the harness holds each of the session's " +
			"final answers to." +
			"\n--skip-gitignored: leaves out of the session's copy of the project every file and folder that the " +
			"project's Git ignore rules ignore. Without it, the copy keeps them. A project with no .git entry at its " +
			"root has no ignore rules, so the option has no effect on it. A launch that continues a session with " +
			"--resume-slot cannot name it, since the project is not copied again.";
	}

	/**
	 * Validates parsed runner options.
	 *
	 * @param artifact                  the complete harness artifact
	 * @param project                   the source project
	 * @param resultsFolder             the absolute owned-results folder
	 * @param model                     the selected model
	 * @param effort                    the selected reasoning effort
	 * @param output                    the optional durable bridge-transcript destination
	 * @param receipt                   the optional retained-evidence receipt destination
	 * @param sessionTranscripts        whether the harness writes its native session transcripts for the nested session
	 *   to copy
	 * @param installCat                whether CAT is installed in the isolated harness home
	 * @param maximumConcurrency        the shared CAT harness capacity ceiling
	 * @param deniedReads               the files and directories that the harness sandbox denies the session reading
	 * @param readOnlyEvidence          the completed evidence files and directories that the session may read but not
	 *   change
	 * @param workspace                 the optional directory whose files are copied into the project on top of
	 *   {@code project}
	 * @param sessionRequests           how many sessions the session may request over the nested session
	 * @param capacityWait              the longest wait for a capacity slot, or {@code null} to wait until one is free
	 * @param requestDepth              how many levels of requested sessions below the session may request sessions in
	 *   turn
	 * @param input                     the file that holds the nested session's JSON Lines records, or {@code null} to
	 *   read standard input
	 * @param conversation              the folder of a conversation whose messages are the nested session's records, or
	 *   {@code null} if the nested session holds none
	 * @param policyBound               the file of the policy that bounds the session's sandbox policy, or {@code null}
	 *   if the launch names none
	 * @param extraPermissions          the file that lists the writes and hosts that the session needs beyond its
	 *   harness's, or {@code null} if the launch asks for none
	 * @param turnCopy                  the directory that receives a copy of the nested session's project and initial
	 *   project at the end of each turn that completes, or {@code null} if the launch asks for none
	 * @param continueAfterFailedTurn   whether the bridge keeps serving after a turn fails while the harness keeps
	 *   running, because the records are a conversation's
	 * @param slotId                    the identifier that the nested session takes, or {@code null} for a newly
	 *   generated identifier
	 * @param resumeSlot                the harness session that the runner continues in the slot's nested session, or
	 *   {@code null} for a runner that starts a session
	 * @param pluginInputs              the trial plugin inputs, which the isolated harness home installs under their
	 *   manifest names
	 * @param resultProjectLinks        the project directory whose link declarations the turn copy includes, or
	 *   {@code null}
	 * @param authentication            the launch's choice of the source home
	 * @param readOnlyLinks             whether every link of the project that leads outside it is read-only for the
	 *   session
	 * @param harnessHome               the existing folder that the session uses as its harness home, or {@code null}
	 * @param stubDirectory             the directory of the workspace whose programs the session puts first on its
	 *   agent's command search path, or {@code null}
	 * @param answerSchema              the file of the JSON schema that the session's harness holds each answer to, or
	 *   {@code null}
	 * @param skipGitignored            whether the copy of the project leaves out the files and folders that the
	 *   project's Git ignore rules ignore
	 * @param withheldRequestsReason    why the request server withheld the session requests that the session's caller
	 *   allows, without a final period, or {@code null} if it withheld none
	 * @param sandboxedRequesterProject the absolute project folder of the sandboxed session that requested this one, or
	 *   {@code null} if none did
	 * @param folderOrigins             the absolute folder that {@code project} or {@code workspace} is a copy of, by
	 *   that copy
	 * @param catDenials                the paths of {@code deniedReads} that only CAT's own options name
	 * @throws NullPointerException     if any of the arguments are null, other than {@code output}, {@code receipt},
	 *   {@code workspace}, {@code capacityWait}, {@code input}, {@code conversation}, {@code policyBound},
	 *   {@code extraPermissions}, {@code turnCopy}, {@code slotId},
	 *   {@code resumeSlot}, {@code resultProjectLinks}, {@code withheldRequestsReason} and
	 *   {@code sandboxedRequesterProject}
	 * @throws IllegalArgumentException if {@code model} or {@code effort} are blank, {@code resultsFolder} or an element
	 *   of {@code deniedReads} or {@code readOnlyEvidence} is not absolute, {@code sessionRequests} or {@code
	 *   requestDepth} is negative, {@code requestDepth} is positive while {@code sessionRequests} is zero, or {@code
	 *   capacityWait} is not positive, {@code slotId} is not a slot ID, or {@code resumeSlot} is not a harness
	 *   session identifier or is named without {@code slotId}, or {@code withheldRequestsReason} is blank or
	 *   {@code sessionRequests} is positive beside it, or {@code sandboxedRequesterProject} or an original folder of
	 *   {@code folderOrigins} is not absolute, or {@code catDenials} holds a path that {@code deniedReads} does not
	 */
	public HarnessRunnerOptions
	{
		requireThat(artifact, "artifact").isNotNull();
		requireThat(project, "project").isNotNull();
		requireThat(resultsFolder, "resultsFolder").isNotNull();
		requireThat(model, "model").isNotBlank();
		requireThat(effort, "effort").isNotBlank();
		if (!resultsFolder.isAbsolute())
			throw new IllegalArgumentException("resultsFolder must be absolute");
		requireThat(deniedReads, "deniedReads").isNotNull();
		for (Path deniedRead : deniedReads)
		{
			if (!deniedRead.isAbsolute())
				throw new IllegalArgumentException("Each denied read must be absolute: " + deniedRead);
		}
		deniedReads = List.copyOf(deniedReads);
		requireThat(catDenials, "catDenials").isNotNull();
		if (!deniedReads.containsAll(catDenials.paths()))
		{
			throw new IllegalArgumentException("Each of CAT's denied reads must be one of the denied reads: " +
				catDenials.paths());
		}
		requireThat(readOnlyEvidence, "readOnlyEvidence").isNotNull();
		for (Path evidence : readOnlyEvidence)
		{
			if (!evidence.isAbsolute())
				throw new IllegalArgumentException("Each read-only evidence path must be absolute: " + evidence);
		}
		readOnlyEvidence = List.copyOf(readOnlyEvidence);
		pluginInputs = List.copyOf(pluginInputs);
		if (harnessHome != null && !harnessHome.isAbsolute())
			throw new IllegalArgumentException("harnessHome must be absolute: " + harnessHome);
		if (sandboxedRequesterProject != null && !sandboxedRequesterProject.isAbsolute())
		{
			throw new IllegalArgumentException("sandboxedRequesterProject must be absolute: " +
				sandboxedRequesterProject);
		}
		requireThat(folderOrigins, "folderOrigins").isNotNull();
		for (Path original : folderOrigins.values())
		{
			if (!original.isAbsolute())
				throw new IllegalArgumentException("Each original folder must be absolute: " + original);
		}
		folderOrigins = Map.copyOf(folderOrigins);
		if (stubDirectory != null)
		{
			String problem = StubDirectory.problem(stubDirectory);
			if (problem != null)
				throw new IllegalArgumentException("stubDirectory is invalid: " + problem + ": " + stubDirectory);
			if (workspace == null)
				throw new IllegalArgumentException("stubDirectory requires workspace");
		}
		requireThat(authentication, "authentication").isNotNull();
		requireThat(sessionRequests, "sessionRequests").isNotNegative();
		if (capacityWait != null)
			requireThat(capacityWait, "capacityWait").isGreaterThan(Duration.ZERO);
		requireThat(requestDepth, "requestDepth").isNotNegative();
		if (requestDepth > 0 && sessionRequests == 0)
			throw new IllegalArgumentException("--request-depth requires --session-requests");
		if (slotId != null && !NestedSessionManager.isSlotId(slotId))
			throw new IllegalArgumentException("slotId is not a slot ID: " + slotId);
		if (resumeSlot != null)
		{
			if (!NestedSessionManager.HARNESS_SESSION_ID.matcher(resumeSlot).matches())
				throw new IllegalArgumentException("resumeSlot is not a harness session identifier: " + resumeSlot);
			if (slotId == null)
				throw new IllegalArgumentException("resumeSlot requires slotId");
		}
		if (withheldRequestsReason != null)
		{
			requireThat(withheldRequestsReason, "withheldRequestsReason").isNotBlank();
			requireThat(sessionRequests, "sessionRequests").isZero();
		}
	}

	/**
	 * Returns these options with the files of the session's login, which the session, and every session that it requests,
	 * must not read, each as {@code --deny-read} denies it. The session's copies of its project may still hold the ones
	 * that no {@code --deny-read} names, as {@link CatDenials#loginFiles()} describes.
	 *
	 * @param denied the absolute files and directories to deny, after the ones that the options already deny
	 * @return the options, each path denied once
	 * @throws NullPointerException     if {@code denied} is null or contains null
	 * @throws IllegalArgumentException if a path in {@code denied} is not absolute
	 */
	public HarnessRunnerOptions withDeniedReads(List<Path> denied)
	{
		requireThat(denied, "denied").isNotNull();
		Set<Path> all = new LinkedHashSet<>(deniedReads);
		all.addAll(denied);
		return withDenials(List.copyOf(all), catDenials.withLoginFiles(denied, deniedReads));
	}

	/**
	 * Returns these options denying also the copy of each denied path. A requested session's project and workspace are
	 * copies of folders of the session that requested it, so a path that the launch denies in an original folder has a
	 * copy that holds the same content. The copy of a path that only CAT's own options deny is one of CAT's denials too.
	 *
	 * @return the options, which also deny each existing path of a folder of {@link #folderOrigins()} whose original,
	 *   below the folder that it is a copy of, leads to a denied path
	 * @throws UncheckedIOException if a symbolic link in a denied path or an original folder cannot be followed
	 */
	private HarnessRunnerOptions withDeniedCopies()
	{
		Set<Path> all = new LinkedHashSet<>(deniedReads);
		List<Path> catPaths = new ArrayList<>(catDenials.paths());
		List<Path> loginFiles = new ArrayList<>(catDenials.loginFiles());
		List<Path> requesterLoginFiles = new ArrayList<>(catDenials.requesterLoginFiles());
		for (Entry<Path, Path> origin : folderOrigins.entrySet())
		{
			Path copy = origin.getKey();
			Path original = realPath(origin.getValue());
			for (Path denied : deniedReads)
			{
				Path real = realPath(denied);
				// A denial of the whole original folder, or of a folder that holds it, names no path inside the copy
				boolean isBelowOriginal = real.startsWith(original) && !real.equals(original);
				if (!isBelowOriginal)
					continue;
				Path deniedCopy = copy.resolve(original.relativize(real));
				if (!Files.exists(deniedCopy, LinkOption.NOFOLLOW_LINKS))
					continue;
				boolean isNewDenial = all.add(deniedCopy);
				if (isNewDenial && catDenials.paths().contains(denied))
					catPaths.add(deniedCopy);
				if (isNewDenial && catDenials.loginFiles().contains(denied))
					loginFiles.add(deniedCopy);
				if (isNewDenial && catDenials.requesterLoginFiles().contains(denied))
					requesterLoginFiles.add(deniedCopy);
			}
		}
		return withDenials(List.copyOf(all), new CatDenials(catPaths, catDenials.folders(), catDenials.soleFolders(),
			loginFiles, requesterLoginFiles, catDenials.requestInputs()));
	}

	/**
	 * Returns these options with other denied reads.
	 *
	 * @param denied the denied reads
	 * @param named  the denials of {@code denied} that only CAT's own options name
	 * @return the options
	 */
	private HarnessRunnerOptions withDenials(List<Path> denied, CatDenials named)
	{
		return new HarnessRunnerOptions(artifact, project, resultsFolder, model, effort, output, receipt,
			sessionTranscripts, installCat, maximumConcurrency, denied, readOnlyEvidence, workspace,
			sessionRequests, capacityWait, requestDepth, input, conversation, policyBound,
			extraPermissions, turnCopy, continueAfterFailedTurn, slotId, resumeSlot, pluginInputs, resultProjectLinks,
			authentication, readOnlyLinks, harnessHome, stubDirectory, answerSchema, skipGitignored,
			withheldRequestsReason, sandboxedRequesterProject, folderOrigins, named);
	}

	/**
	 * Returns these options with the reason for which the request server withheld the session's requests, which the
	 * file that the launch names with {@value WithheldRequestsReasonFile#OPTION} states.
	 *
	 * @param args the runner's options
	 * @return the options with that reason, or these options if {@code args} names no file
	 * @throws NullPointerException      if {@code args} is null
	 * @throws IllegalArgumentException  if the file states a reason and these options let the session request sessions
	 * @throws InvalidArgumentsException if the file's option or its digest's option is duplicated or has no value
	 * @throws SessionRefusedException   if the file that {@code args} names does not exist or does not have the digest
	 *                                   that {@code args} gives for it, or {@code args} gives none
	 * @throws IOException               if the file cannot be read
	 */
	public HarnessRunnerOptions withWithheldRequestsReason(String[] args) throws IOException
	{
		Optional<String> reason = WithheldRequestsReasonFile.read(args);
		if (reason.isEmpty())
			return this;
		return new HarnessRunnerOptions(artifact, project, resultsFolder, model, effort, output, receipt,
			sessionTranscripts, installCat, maximumConcurrency, deniedReads, readOnlyEvidence, workspace,
			sessionRequests, capacityWait, requestDepth, input, conversation, policyBound,
			extraPermissions, turnCopy, continueAfterFailedTurn, slotId, resumeSlot, pluginInputs, resultProjectLinks,
			authentication, readOnlyLinks, harnessHome, stubDirectory, answerSchema, skipGitignored, reason.get(),
			sandboxedRequesterProject, folderOrigins, catDenials);
	}

	/**
	 * Returns the artifact that the session installs as CAT. A launch that installs CAT and whose first plugin's
	 * manifest names it {@value #CAT_NAME} trials that plugin as a candidate CAT, which the session installs in place
	 * of {@link #artifact()}, and whose agent definitions it runs. The runner itself always runs {@link #artifact()}.
	 *
	 * @param manifest the path of a plugin's manifest, relative to the plugin directory
	 * @return the first plugin if it is a candidate CAT; otherwise {@link #artifact()}
	 * @throws NullPointerException if {@code manifest} is null
	 * @throws IOException          if the first plugin's manifest cannot be read or names no valid plugin
	 */
	public Path catArtifact(Path manifest) throws IOException
	{
		List<Path> plugins = plugins();
		if (isCandidateCat(installCat, plugins, manifest))
			return plugins.getFirst();
		return artifact;
	}

	/**
	 * Returns the artifact that a launch's session installs as CAT, as {@link #catArtifact(Path)} does, before the
	 * launch's options are parsed.
	 *
	 * @param args     the launch's options
	 * @param manifest the path of a plugin's manifest, relative to the plugin directory
	 * @return the launch's first plugin if it is a candidate CAT; otherwise the path after {@code --artifact}, or
	 *         {@code null} if the launch names none
	 * @throws NullPointerException if any of the arguments are null
	 * @throws IOException          if the first plugin's manifest cannot be read or names no valid plugin
	 */
	public static Path catArtifact(String[] args, Path manifest) throws IOException
	{
		requireThat(args, "args").isNotNull();
		List<String> arguments = Arrays.asList(args);
		List<Path> plugins = new ArrayList<>();
		int plugin = arguments.indexOf("--plugin");
		if (plugin >= 0 && plugin + 1 < args.length)
			plugins.add(Path.of(args[plugin + 1]));
		if (isCandidateCat(arguments.contains("--install-cat"), plugins, manifest))
			return plugins.getFirst();
		return artifactOption(args);
	}

	/**
	 * Returns the trial plugins that the session installs beside CAT: the plugins other than a candidate CAT, in
	 * order.
	 *
	 * @param manifest the path of a plugin's manifest, relative to the plugin directory
	 * @return the plugins after the first if it is a candidate CAT; otherwise every plugin
	 * @throws NullPointerException if {@code manifest} is null
	 * @throws IOException          if the first plugin's manifest cannot be read or names no valid plugin
	 * @see #catArtifact(Path)
	 */
	public List<Path> trialPlugins(Path manifest) throws IOException
	{
		return trialPluginInputs(manifest).stream().map(TrialPluginInput::path).toList();
	}

	/**
	 * Returns the plugins beside CAT with their original installation IDs where known.
	 *
	 * @param manifest the path of a plugin's manifest, relative to the plugin directory
	 * @return the ordered inputs after excluding a candidate CAT
	 * @throws IOException if the first plugin's manifest cannot be read
	 */
	public List<TrialPluginInput> trialPluginInputs(Path manifest) throws IOException
	{
		if (isCandidateCat(installCat, plugins(), manifest))
			return pluginInputs.subList(1, pluginInputs.size());
		return pluginInputs;
	}

	/**
	 * Returns all plugin paths, including a candidate CAT if present.
	 *
	 * @return the paths in launch order
	 */
	public List<Path> plugins()
	{
		return pluginInputs.stream().map(TrialPluginInput::path).toList();
	}

	/**
	 * Indicates whether a launch trials its first plugin as a candidate CAT.
	 *
	 * @param installCat {@code true} if the launch installs CAT
	 * @param plugins    the launch's plugins, in order
	 * @param manifest   the path of a plugin's manifest, relative to the plugin directory
	 * @return {@code true} if the launch installs CAT and its first plugin's manifest names it {@value #CAT_NAME}
	 * @throws NullPointerException if {@code manifest} is null
	 * @throws IOException          if the first plugin's manifest cannot be read or names no valid plugin
	 */
	private static boolean isCandidateCat(boolean installCat, List<Path> plugins, Path manifest) throws IOException
	{
		requireThat(manifest, "manifest").isNotNull();
		return installCat && !plugins.isEmpty() && PluginManifest.name(plugins.getFirst(), manifest).equals(CAT_NAME);
	}

	/**
	 * Holds the mutable values accumulated while parsing one bridge command.
	 */
	private static final class ParsedOptions
	{
		private Path artifact;
		private Path output;
		private Path receipt;
		private int maximumConcurrency = HarnessCapacity.MAXIMUM_CONCURRENCY;
		private boolean sessionTranscripts;
		private boolean installCat;
		private boolean readOnlyLinks;
		private boolean skipGitignored;
		private Path harnessHome;
		private String stubDirectory;
		private Path answerSchema;

		private Path sandboxedRequesterProject;
		private Path originalProject;
		private Path originalWorkspace;
		private final List<Path> deniedReads = new ArrayList<>();
		/**
		 * The denied reads that an option other than CAT's own names, which are launch denials.
		 */
		private final Set<Path> namedDeniedReads = new HashSet<>();
		/**
		 * The denied reads that {@code --cat-deny-read} or {@code --cat-folder-deny-read} names.
		 */
		private final Set<Path> catReads = new LinkedHashSet<>();
		/**
		 * The denied reads that {@code --cat-deny-read} names.
		 */
		private final Set<Path> catPathReads = new HashSet<>();
		/**
		 * The denied reads that {@code --cat-folder-deny-read} names.
		 */
		private final Set<Path> catFolderReads = new LinkedHashSet<>();
		/**
		 * The denied reads that {@code --cat-login-deny-read} names.
		 */
		private final Set<Path> catLoginReads = new LinkedHashSet<>();
		private final List<Path> readOnlyEvidence = new ArrayList<>();
		private Path workspace;
		private final List<TrialPluginInput> plugins = new ArrayList<>();
		private int sessionRequests;
		private Duration capacityWait;
		private int requestDepth;
		private Path input;
		private Path conversation;
		private Path policyBound;
		private Path extraPermissions;
		private Path turnCopy;
		private Path resultProjectLinks;
		private boolean continueAfterFailedTurn;
		private String slotId;
		private String resumeSlot;

		/**
		 * Records a path that the caller, or the session that requested this one, denies reading.
		 *
		 * @param path the denied path
		 */
		private void denyRead(Path path)
		{
			deniedReads.add(path);
			namedDeniedReads.add(path);
		}

		/**
		 * Records a path that CAT denies reading for its own purposes.
		 *
		 * @param path the denied path
		 */
		private void denyReadForCat(Path path)
		{
			deniedReads.add(path);
			catReads.add(path);
		}

		/**
		 * Records a path that {@code --cat-deny-read} names, which a session request can choose.
		 *
		 * @param path the denied path
		 */
		private void denyReadForCatPath(Path path)
		{
			denyReadForCat(path);
			catPathReads.add(path);
		}

		/**
		 * Records a folder that CAT's request server or broker chose and denies reading.
		 *
		 * @param path the denied folder
		 */
		private void denyReadForCatFolder(Path path)
		{
			denyReadForCat(path);
			catFolderReads.add(path);
		}

		/**
		 * Records a login or key file that CAT denied the session that requested this one.
		 *
		 * @param path the denied file
		 */
		private void denyReadForCatLogin(Path path)
		{
			deniedReads.add(path);
			catLoginReads.add(path);
		}

		/**
		 * Returns the denied reads that only CAT's options name, and where the request keeps its inputs.
		 *
		 * @return the denials
		 */
		private CatDenials catDenials()
		{
			List<Path> requesterLoginFiles = new ArrayList<>(catLoginReads);
			requesterLoginFiles.removeAll(namedDeniedReads);
			List<Path> paths = new ArrayList<>(catReads);
			paths.removeAll(namedDeniedReads);
			// A session request can name a login file with --cat-deny-read, which must not stop it being a launch denial
			paths.removeAll(requesterLoginFiles);
			List<Path> folders = new ArrayList<>(catFolderReads);
			folders.removeAll(namedDeniedReads);
			folders.removeAll(requesterLoginFiles);
			List<Path> soleFolders = new ArrayList<>(folders);
			soleFolders.removeAll(catPathReads);
			Optional<Path> requestInputs = Optional.ofNullable(output).
				map(transcript -> transcript.resolveSibling(SessionRequestBroker.INPUTS));
			return new CatDenials(paths, folders, soleFolders, List.of(), requesterLoginFiles, requestInputs);
		}
	}
}
