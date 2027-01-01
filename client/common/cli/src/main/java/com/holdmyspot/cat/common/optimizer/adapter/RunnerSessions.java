package com.holdmyspot.cat.common.optimizer.adapter;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.FileReplacer;
import com.holdmyspot.cat.common.BoundedInput;
import com.holdmyspot.cat.common.JvmScope;
import com.holdmyspot.cat.common.Pause;
import com.holdmyspot.cat.common.PluginInfo;
import com.holdmyspot.cat.common.PortablePaths;
import com.holdmyspot.cat.common.SandboxPlaceholderFiles;
import com.holdmyspot.cat.common.ProjectRuleLoader;
import com.holdmyspot.cat.common.RuleSource;
import com.holdmyspot.cat.common.RuleVariableResolver;
import com.holdmyspot.cat.common.InstalledCopies;
import com.holdmyspot.cat.common.SessionHarness;
import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.ToolScope;
import com.holdmyspot.cat.common.optimizer.contract.DerivedSource;
import com.holdmyspot.cat.common.optimizer.contract.Part;
import com.holdmyspot.cat.common.optimizer.contract.TrialPlugin;
import com.holdmyspot.cat.common.optimizer.port.HookInvocation;
import com.holdmyspot.cat.common.optimizer.port.HookRegistration;
import com.holdmyspot.cat.common.optimizer.port.LoadedSources;
import com.holdmyspot.cat.common.optimizer.port.PluginBase;
import com.holdmyspot.cat.common.optimizer.port.RequestUsage;
import com.holdmyspot.cat.common.optimizer.port.SessionHandle;
import com.holdmyspot.cat.common.optimizer.port.SessionPort;
import com.holdmyspot.cat.common.optimizer.port.SessionRequest;
import com.holdmyspot.cat.common.optimizer.port.SessionResult;
import com.holdmyspot.cat.common.optimizer.port.SessionRole;
import com.holdmyspot.cat.common.optimizer.port.UnreachableReference;
import com.holdmyspot.cat.common.optimizer.evidence.SessionEvidence;
import com.holdmyspot.cat.common.optimizer.execution.story.IdentifiedStory;
import com.holdmyspot.cat.common.optimizer.execution.story.StoryExpansion;
import com.holdmyspot.cat.common.optimizer.execution.story.StoryRefusalException;
import com.holdmyspot.cat.common.optimizer.execution.story.TrialStory;
import com.holdmyspot.cat.common.runner.AuthenticationOptions;
import com.holdmyspot.cat.common.runner.HarnessCapacity;
import com.holdmyspot.cat.common.runner.HarnessEnvironment;
import com.holdmyspot.cat.common.runner.NestedSessionManager;
import com.holdmyspot.cat.common.runner.PluginManifest;
import com.holdmyspot.cat.common.runner.RequestServer;
import com.holdmyspot.cat.common.runner.RetainedNestedSessionClient;
import com.holdmyspot.cat.common.runner.RetainedTrialClaim;
import com.holdmyspot.cat.common.runner.RetainedTrialRequest;
import com.holdmyspot.cat.common.runner.RetainedTrialResponse;
import com.holdmyspot.cat.common.runner.SessionRequestForwarder;
import com.holdmyspot.cat.common.runner.LaunchRoute;
import com.holdmyspot.cat.common.runner.LaunchRefusedException;
import com.holdmyspot.cat.common.runner.policy.RealPaths;
import com.holdmyspot.cat.common.secrets.RunnerSessionsSecrets;
import io.github.cowwoc.pouch10.core.WrappedCheckedException;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.UnaryOperator;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;
import java.util.stream.Stream;

import tools.jackson.core.JacksonException;
import tools.jackson.core.JsonParser;
import tools.jackson.core.TokenStreamLocation;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;
import tools.jackson.dataformat.yaml.YAMLMapper;

/**
 * Runs nested sessions through a harness runner.
 * <p>
 * Each session runs in a fresh, isolated session folder and holds one {@link HarnessCapacity} permit for its lifetime.
 * A session of the held-out part runs under the held-out results folder and is denied nothing; a session of the
 * development part runs under the results folder and its harness sandbox denies it reading every held-out location. A
 * session of the development part whose prompt or answer holds content that no session that shapes a candidate may read
 * runs under the held-out results folder too, and is denied the results folder as well. A
 * session sends the request's turns one at a time through the runner's JSONL bridge. It parses the harness's events for
 * the observed model, the token usage and the rate-limit windows, and keeps the events as the transcript. The runner
 * selects the request's profile: {@code --model} and {@code --effort} for each bound dimension, and nothing for an
 * unbound one, so the harness applies its default.
 * <p>
 * The completed result's transcript is {@code <session folder>/artifacts/transcript.jsonl}, its effects directory is
 * the nested session's {@code project} copy of the request's source, and its prompt sources are the ones that the
 * session was observed loading. When a session ends, the nested session's isolated home, which holds a copy of the
 * login, is deleted.
 * <p>
 * A subclass supplies its harness's event parsers and its read-only evidence options. A
 * harness that can shorten a tool's output before its model receives it also supplies the results that its agents
 * received.
 * <p>
 * <b>Thread Safety:</b> This class is thread-safe.
 */
public abstract class RunnerSessions implements SessionPort
{
	static
	{
		RunnerSessionsSecrets.setRunnerSessionsAccess(RunnerSessions::start);
	}

	/**
	 * Names the prompt optimizer in the messages with which it refuses to start a session.
	 */
	public static final String COMMAND = "The prompt optimizer";
	/**
	 * How often a session's driver wakes to check the clock and the interrupt request.
	 */
	private static final Duration POLL = Duration.ofMillis(250);
	/**
	 * The directory of a CAT installation that holds its rules.
	 */
	private static final String RULES = "rules";
	/**
	 * Separates the words of a hook's shell command.
	 */
	private static final Pattern COMMAND_SEPARATOR = Pattern.compile("[\\s;&|()<>]+");
	/**
	 * Matches a quote in a word of a hook's shell command.
	 */
	private static final Pattern QUOTE = Pattern.compile("[\"']");
	/**
	 * The event that runs a hook when a session starts.
	 */
	private static final String SESSION_START = "SessionStart";
	/**
	 * The event that runs a hook when the user submits a prompt.
	 */
	private static final String PROMPT_SUBMIT = "UserPromptSubmit";
	/**
	 * The source of a session start that a new session reports to its hooks.
	 */
	private static final String STARTUP = "startup";
	/**
	 * How long the harness lets a hook run when the hook declares no timeout.
	 */
	private static final Duration HOOK_TIMEOUT = Duration.ofSeconds(60);
	/**
	 * The session identifier in a hook's input, the same in every nested session so that only the session's directory
	 * differs.
	 */
	private static final String HOOK_SESSION_ID = "00000000-0000-0000-0000-000000000000";
	private final String harness;
	private final Settings settings;
	private final Bridge bridge;
	private final Optional<RetainedNestedSessionClient> retainedTrials;

	/**
	 * Creates a bridge that uses the current harness's request-server or nested-session route for every launch.
	 *
	 * @param settings how the runner is configured
	 * @param harness the runner's harness
	 * @param harnesses the harnesses running the optimizer command
	 * @param installed finds the installed copies of CAT, which name the request server that a copy of CAT refused for
	 *   lacking one points to
	 * @param linkNotices receives what opening the session directory says about the links that it removed there
	 * @return the bridge
	 * @throws NullPointerException if any argument is null
	 */
	protected static Bridge productionBridge(Settings settings, String harness, Set<String> harnesses,
		InstalledCopies installed, Consumer<String> linkNotices)
	{
		requireThat(settings, "settings").isNotNull();
		requireThat(harness, "harness").isNotNull();
		requireThat(installed, "installed").isNotNull();
		requireThat(linkNotices, "linkNotices").isNotNull();
		Set<String> running = Set.copyOf(harnesses);
		return requestBridge(settings, harness, arguments ->
		{
			return switch (LaunchRoute.decide(harness, harness, running, arguments.toArray(String[]::new),
				settings.environment()))
			{
				case LaunchRoute.Served _ -> new OwnerRequestRoute(SessionRequestForwarder.Route.SERVER,
					servedRequests(settings, installed, linkNotices));
				case LaunchRoute.Forward(Path requests) -> new OwnerRequestRoute(SessionRequestForwarder.Route.RUN,
					requests);
				case LaunchRoute.Refused(String reason) -> throw new LaunchRefusedException(reason);
				case LaunchRoute.Bounded _ -> throw new LaunchRefusedException(
					"CAT cannot start the session: no Claude Code or Codex session runs this command, so no request " +
						"server serves it. Run the prompt optimizer from a Claude Code or Codex session.");
			};
		});
	}

	/**
	 * Creates a bridge for an installed harness to submit sessions to the campaign owner's existing broker.
	 *
	 * @param settings      the harness's settings, including the harness's installed CAT artifact
	 * @param harness       the harness's command name
	 * @param ownerRoute    the owner's already resolved request route
	 * @param ownerRequests the trusted request directory for that route, resolved by the owner
	 * @return the bridge
	 * @throws NullPointerException     if any argument is null
	 * @throws IllegalArgumentException if the harness identifier is blank or the request directory is relative
	 */
	public static Bridge harnessBridge(Settings settings, String harness, SessionRequestForwarder.Route ownerRoute,
		Path ownerRequests)
	{
		requireThat(settings, "settings").isNotNull();
		requireThat(harness, "harness").isNotBlank();
		requireThat(ownerRoute, "ownerRoute").isNotNull();
		requireThat(ownerRequests, "ownerRequests").isNotNull();
		requireThat(ownerRequests.isAbsolute(), "ownerRequests.isAbsolute").isTrue();
		OwnerRequestRoute route = new OwnerRequestRoute(ownerRoute, ownerRequests);
		return requestBridge(settings, harness, _ -> route);
	}

	/**
	 * Creates the streamed broker bridge for the given harness and route selection.
	 *
	 * @param settings the harness's runner settings
	 * @param harness  the harness to launch
	 * @param resolver finds the request route for a launch
	 * @return the bridge
	 */
	private static Bridge requestBridge(Settings settings, String harness, RequestRouteResolver resolver)
	{
		return new Bridge()
		{
			@Override
			public void serve(List<String> arguments, Reader input, Writer output) throws IOException
			{
				serveRoute(UUID.randomUUID(), Optional.empty(), Optional.empty(), arguments, input, output, _ -> {});
			}

			@Override
			public void serveWithEvidence(List<String> arguments, List<Path> evidence,
				Consumer<UnaryOperator<Path>> bindPaths, Reader input, Writer output) throws IOException
			{
				UUID requestId = UUID.randomUUID();
				serveRoute(requestId, Optional.empty(), Optional.empty(), arguments, input, output, requests ->
					bindPaths.accept(offeredPaths(evidence, requests, requestId)));
			}

			@Override
			public void serveAtOnce(List<String> arguments, List<Path> evidence,
				Consumer<UnaryOperator<Path>> bindPaths, Reader input, Writer output) throws IOException
			{
				UUID requestId = UUID.randomUUID();
				OwnerRequestRoute route = resolver.resolve(arguments);
				Pause pause = settings.scope().waiting().every(SessionRequestForwarder.RESPONSE_POLL);
				// The paths that the request offers are known before it is published, so its turns travel with it
				bindPaths.accept(offeredPaths(evidence, route.requests(), requestId));
				SessionRequestForwarder.serveAtOnce(route.kind(), requestId, COMMAND, harness, settings.artifact(),
					arguments, input, output, route.requests(), pause);
			}

			/**
			 * Maps each path that reaches a file or folder of the read-only evidence to the path at which the request
			 * offers that file or folder to the session, and keeps any other path. Both the mapped path and the evidence
			 * paths name what the operating system reaches for them, so a symbolic link is followed before a later
			 * {@code ..} applies. The mapping throws {@link WrappedCheckedException}, caused by an {@link IOException}, if
			 * a symbolic link on one of these paths cannot be followed.
			 *
			 * @param evidence  the ordered read-only evidence paths
			 * @param requests  the broker's request directory
			 * @param requestId the request identifier
			 * @return the mapping
			 */
			private UnaryOperator<Path> offeredPaths(List<Path> evidence, Path requests, UUID requestId)
			{
				return path ->
				{
					Path reached = reachedPath(path);
					int selectedIndex = -1;
					Path selectedRoot = null;
					for (int index = 0; index < evidence.size(); ++index)
					{
						Path root = reachedPath(evidence.get(index));
						if (reached.startsWith(root) &&
							(selectedRoot == null || root.getNameCount() > selectedRoot.getNameCount()))
						{
							selectedIndex = index;
							selectedRoot = root;
						}
					}
					if (selectedRoot == null)
						return path;
					return SessionRequestForwarder.offeredEvidence(requests, requestId, selectedIndex).
						resolve(selectedRoot.relativize(reached));
				};
			}

			/**
			 * Finds the file or folder that the operating system reaches for a path.
			 *
			 * @param path the path, which need not name an existing file
			 * @return the absolute path without symbolic links of what {@code path} reaches
			 * @throws WrappedCheckedException if a symbolic link on {@code path} cannot be followed
			 */
			private Path reachedPath(Path path)
			{
				try
				{
					return RealPaths.resolve(path.toAbsolutePath());
				}
				catch (IOException e)
				{
					throw WrappedCheckedException.wrap(e);
				}
			}

			@Override
			public void serveTrial(UUID requestId, Optional<RetainedTrialClaim> claim, Path source,
				List<String> arguments, Reader input, Writer output) throws IOException
			{
				serveRoute(requestId, claim, Optional.of(source), arguments, input, output, _ -> {});
			}

			/**
			 * Resolves the broker that owns the caller's launches.
			 *
			 * @param requestId the request identifier
			 * @param claim the checkpoint that a continuation must claim
			 * @param source the requesting trial's project, or empty if the launch is untracked
			 * @param arguments the runner options
			 * @param input the streamed requests
			 * @param output the streamed replies
			 * @param onRoute receives the broker's request directory before any reply is forwarded
			 * @throws IOException if no broker serves the launch or forwarding fails
			 */
			private void serveRoute(UUID requestId, Optional<RetainedTrialClaim> claim, Optional<Path> source,
				List<String> arguments, Reader input, Writer output, Consumer<Path> onRoute) throws IOException
			{
				OwnerRequestRoute route = resolver.resolve(arguments);
				forward(route.kind(), route.requests(), requestId, claim, source, arguments, input, output, onRoute);
			}

			/**
			 * Serves a launch through its resolved route.
			 *
			 * @param route which kind of broker serves the launch
			 * @param requests the broker's request directory
			 * @param requestId the request identifier
			 * @param claim the checkpoint that a continuation must claim
			 * @param source the requesting trial's project, or empty if the launch is untracked
			 * @param arguments the runner options
			 * @param input the streamed requests
			 * @param output the streamed replies
			 * @param onRoute receives the broker's request directory before any reply is forwarded
			 * @throws IOException if the launch fails
			 */
			private void forward(SessionRequestForwarder.Route route, Path requests, UUID requestId,
				Optional<RetainedTrialClaim> claim, Optional<Path> source, List<String> arguments, Reader input,
				Writer output, Consumer<Path> onRoute) throws IOException
			{
				Pause pause = settings.scope().waiting().every(SessionRequestForwarder.RESPONSE_POLL);
				onRoute.accept(requests);
				if (claim.isPresent())
				{
					SessionRequestForwarder.serveRetainedTrial(route, claim.get(), COMMAND, harness, settings.artifact(),
						source.orElseThrow(), arguments, input, output, requests, pause);
				}
				else
					SessionRequestForwarder.serve(route, requestId, COMMAND, harness, settings.artifact(), arguments,
						input, output, requests, pause);
			}
		};
	}

	/**
	 * A route through the campaign owner's broker.
	 *
	 * @param kind     the broker's forwarding mode
	 * @param requests the broker's request directory
	 */
	private record OwnerRequestRoute(SessionRequestForwarder.Route kind, Path requests)
	{
	}

	/**
	 * Resolves the request route that serves a launch.
	 */
	@FunctionalInterface
	private interface RequestRouteResolver
	{
		/**
		 * Resolves the route.
		 *
		 * @param arguments the runner options
		 * @return the owner route
		 * @throws IOException if the route cannot be used
		 */
		OwnerRequestRoute resolve(List<String> arguments) throws IOException;
	}

	/**
	 * Creates a port.
	 *
	 * @param harness the harness's identifier, which names its directory below the results folder
	 * @param settings how the runner is configured
	 * @param bridge runs the runner's bridge
	 * @throws NullPointerException if any argument is null
	 * @throws IllegalArgumentException if {@code harness} is blank
	 */
	protected RunnerSessions(String harness, Settings settings, Bridge bridge)
	{
		this(harness, settings, bridge, Optional.empty());
	}

	/**
	 * Creates a port that can use the same broker for trial launches and retained operations.
	 *
	 * @param harness the harness's identifier
	 * @param settings how the runner is configured
	 * @param bridge runs the harness bridge
	 * @param retainedTrials the authenticated broker client, or empty when no broker is configured
	 * @throws NullPointerException if an argument is null
	 * @throws IllegalArgumentException if the harness identifier is blank
	 */
	protected RunnerSessions(String harness, Settings settings, Bridge bridge,
		Optional<RetainedNestedSessionClient> retainedTrials)
	{
		requireThat(harness, "harness").isNotBlank();
		requireThat(settings, "settings").isNotNull();
		requireThat(bridge, "bridge").isNotNull();
		requireThat(retainedTrials, "retainedTrials").isNotNull();
		this.harness = harness;
		this.settings = settings;
		this.bridge = bridge;
		this.retainedTrials = retainedTrials;
	}

	@Override
	public final SessionHandle start(SessionRequest request)
	{
		return start(request, POLL);
	}

	@Override
	public final boolean recoversTrials()
	{
		return retainedTrials.isPresent();
	}

	@Override
	public final RetainedTrialResponse retainedTrial(RetainedTrialRequest request) throws IOException
	{
		return retainedTrials.orElseThrow(() -> new IOException("No broker serves retained trial requests")).
			request(request);
	}

	@Override
	public final SessionHandle startTrial(SessionRequest request, UUID requestId, Optional<RetainedTrialClaim> claim)
	{
		requireThat(request, "request").isNotNull();
		requireThat(requestId, "requestId").isNotNull();
		requireThat(claim, "claim").isNotNull();
		if (request.role() != SessionRole.TRIAL)
			throw new IllegalArgumentException("Only trials can be tracked for recovery");
		if (claim.isPresent())
		{
			RetainedTrialClaim retained = claim.get();
			if (!retained.requestId().equals(requestId) || retained.completedTurns() > request.turns().size() ||
				!retained.identity().session().orElseThrow().harness().equals(harness))
			{
				throw new IllegalArgumentException("The retained checkpoint does not match the trial");
			}
		}
		return startTracked(request, requestId, claim);
	}

	@Override
	public final SessionHandle startContractAuthor(SessionRequest request, UUID requestId,
		Optional<RetainedTrialClaim> claim) throws IOException
	{
		requireThat(request, "request").isNotNull();
		requireThat(requestId, "requestId").isNotNull();
		requireThat(claim, "claim").isNotNull();
		if (request.role() != SessionRole.CONTRACT_AUTHOR || request.followUp().isPresent() ||
			request.evidencePrompt().isPresent())
		{
			throw new IllegalArgumentException("A tracked contract author requires author turns without follow-up or " +
				"staged evidence");
		}
		if (claim.isPresent())
		{
			RetainedTrialClaim retained = claim.get();
			if (!retained.requestId().equals(requestId) || retained.completedTurns() == 0 ||
				!retained.identity().session().orElseThrow().harness().equals(harness))
			{
				throw new IllegalArgumentException("The retained checkpoint does not match the contract author");
			}
			if (request.turns().size() != 1)
				throw new IllegalArgumentException("A resumed contract author requires one correction turn");
		}
		if (!recoversContractAuthor())
			throw new IOException("No broker serves contract-author recovery");
		return startTracked(request, requestId, claim);
	}

	@Override
	public final SessionResult.Completed recoverContractAuthor(SessionRequest request, RetainedTrialClaim predecessor,
		RetainedTrialClaim successor) throws IOException
	{
		requireThat(request, "request").isNotNull();
		requireThat(predecessor, "predecessor").isNotNull();
		requireThat(successor, "successor").isNotNull();
		if (request.role() != SessionRole.CONTRACT_AUTHOR ||
			!successor.identity().session().orElseThrow().harness().equals(harness))
			throw new IllegalArgumentException("The retained correction does not match the contract author");

		RetainedNestedSessionClient client = retainedTrials.orElseThrow(() ->
			new IOException("No broker serves contract-author recovery"));
		return new Session(this, request, POLL).recoverAuthor(client, predecessor, successor);
	}

	@Override
	public final boolean recoversContractAuthor()
	{
		return recoversTrials();
	}

	/**
	 * Starts a session with a durable broker request identifier.
	 *
	 * @param request what the session does
	 * @param requestId the original request identifier
	 * @param claim the checkpoint to resume, or empty for a fresh session
	 * @return the running session's handle
	 */
	private SessionHandle startTracked(SessionRequest request, UUID requestId, Optional<RetainedTrialClaim> claim)
	{
		Session session = new Session(this, request, POLL, Optional.of(requestId), claim);
		session.begin();
		return session;
	}

	/**
	 * Starts a session whose driver wakes at an interval to check the clock and the interrupt request.
	 *
	 * @param request what the session does
	 * @param poll    the longest time that the driver waits for the runner before it checks the clock again
	 * @return the session
	 * @throws NullPointerException if any argument is null
	 */
	private SessionHandle start(SessionRequest request, Duration poll)
	{
		requireThat(request, "request").isNotNull();
		requireThat(poll, "poll").isNotNull();
		Session session = new Session(this, request, poll);
		session.begin();
		return session;
	}

	@Override
	public final Optional<Instant> sharedHoldUntil(Instant now) throws IOException
	{
		requireThat(now, "now").isNotNull();
		Instant endsAt = settings.capacity().hold().endsAt();
		if (endsAt.isAfter(now))
			return Optional.of(endsAt);
		return Optional.empty();
	}

	@Override
	public final SessionEvidence readEvidence(Path transcript) throws IOException
	{
		requireThat(transcript, "transcript").isNotNull();
		JsonMapper json = JsonMapper.builder().build();
		HarnessEvents events = newTranscriptEvents(transcript, json);
		try (BufferedReader reader = Files.newBufferedReader(transcript))
		{
			String line = reader.readLine();
			while (line != null)
			{
				events.accept(line);
				line = reader.readLine();
			}
		}
		return readReceived(events.evidence(), transcript, json);
	}

	@Override
	public final StoryExpansion expandStories(List<IdentifiedStory> stories)
	{
		requireThat(stories, "stories").isNotNull();
		Map<String, SessionEvidence> activities = new LinkedHashMap<>();
		List<StoryExpansion.Refusal> refusals = new ArrayList<>();
		for (IdentifiedStory identified : stories)
		{
			try
			{
				activities.put(identified.trialId(), expand(identified.story(), identified.trialId()));
			}
			catch (StoryRefusalException e)
			{
				refusals.add(new StoryExpansion.Refusal(identified.trialId(), e.turn(), e.step(), e.getMessage()));
			}
		}
		return new StoryExpansion(storyForm(), activities, refusals);
	}

	/**
	 * Expands one trial story into the activity that this harness records for it.
	 *
	 * @param story   the story
	 * @param trialId the trial's identifier, from which the harness derives the identities that it records
	 * @return the activity
	 * @throws StoryRefusalException if the harness cannot record a step of the story
	 */
	protected abstract SessionEvidence expand(TrialStory story, String trialId) throws StoryRefusalException;

	/**
	 * Creates the parser of a finished session's harness events, which can draw on the other records that the runner
	 * kept beside the transcript.
	 * <p>
	 * This implementation returns {@link #newEvents(JsonMapper)}. A harness whose events omit activity that those
	 * records hold overrides this method.
	 *
	 * @param transcript the file that holds the harness events
	 * @param json       the JSON mapper
	 * @return a parser that has seen no events
	 * @throws IOException if a record that the parser needs cannot be read
	 */
	protected HarnessEvents newTranscriptEvents(Path transcript, JsonMapper json) throws IOException
	{
		return newEvents(json);
	}

	/**
	 * Reads the model requests that the harness records for a finished session's subagents apart from its events. A
	 * record that is missing or that this method cannot read gives no request and no failure.
	 * <p>
	 * This implementation returns none. A harness whose records hold those requests overrides this method.
	 *
	 * @param transcript the file that holds the harness events
	 * @param json       the JSON mapper
	 * @return each request that could be read, once
	 */
	protected List<RequestUsage> readSubagentRequests(Path transcript, JsonMapper json)
	{
		return List.of();
	}

	/**
	 * Adds the tool results as the session's agents received them to the activity read from its harness events.
	 * <p>
	 * This implementation returns the activity unchanged, which holds each recorded tool output as received. A harness
	 * that can shorten a tool's output before its model receives it overrides this method.
	 *
	 * @param activity   the activity read from the harness events
	 * @param transcript the file that holds the harness events
	 * @param json       the JSON mapper
	 * @return the activity with the received tool results
	 * @throws IOException if the harness's record of what its agents received cannot be read
	 */
	protected SessionEvidence readReceived(SessionEvidence activity, Path transcript, JsonMapper json)
		throws IOException
	{
		return activity;
	}

	/**
	 * {@inheritDoc}
	 * <p>
	 * The runner receives each held-out location through its {@code --deny-read} option. This implementation finds no
	 * setting; a harness whose host settings can outrank the runner's denial overrides it.
	 */
	@Override
	public Optional<String> findHeldOutExposure(Path project) throws IOException
	{
		requireThat(project, "project").isNotNull();
		return Optional.empty();
	}

	/**
	 * {@inheritDoc}
	 * <p>
	 * Each list holds the harness's instruction files at the project root and the project files that the project's
	 * hooks and MCP servers run, followed, when CAT is installed, by every
	 * file that CAT's rules give the primary agent from CAT's installation, the user's rules that the settings name and
	 * the project's rules. In production, CAT is installed when the settings say so, from the CAT artifact; in trials,
	 * CAT is the first trial plugin whose manifest states CAT's repository, and its rules are read from its base with
	 * each mapped project file written over its mapped path, as trials install them. A file of CAT's installation is
	 * compared across the two lists by its path relative to the installation.
	 * <p>
	 * Trials run with a new, empty harness home, so every hook of the user's harness configuration, every plugin that
	 * it enables and no trial plugin holds, and every MCP server that it declares runs in production only. An enabled
	 * plugin is held by a trial plugin of the same name, or, for a plugin that the project builds, of the same name
	 * without its marketplace.
	 *
	 * @throws IOException if a source cannot be read or an absolute trial source's containing directory overlaps a
	 *   held-out location
	 */
	@Override
	public final LoadedSources loadedSources(Path project, List<PluginBase> plugins) throws IOException
	{
		requireThat(project, "project").isNotNull();
		requireThat(plugins, "plugins").isNotNull();
		Path root = project.toAbsolutePath().normalize();
		List<DerivedSource> projectFiles = new ArrayList<>(instructionFiles(root));
		projectFiles.addAll(commandFiles(root, projectFiles));

		List<DerivedSource> production = new ArrayList<>(projectFiles);
		// The name of each production file, by the key that matches it in trials
		Map<String, String> productionNames = new LinkedHashMap<>();
		for (DerivedSource source : projectFiles)
			productionNames.putIfAbsent(source.path(), source.path());
		if (settings.installCat())
		{
			Path artifact = settings.artifact().toAbsolutePath().normalize();
			for (Loaded loaded : ruleSources(artifact, root, file -> name(root, file), file -> key(root, artifact, file)))
			{
				production.add(loaded.source());
				productionNames.putIfAbsent(loaded.key(), loaded.source().path());
			}
		}

		List<DerivedSource> trials = new ArrayList<>(projectFiles);
		Set<String> trialKeys = new LinkedHashSet<>();
		for (DerivedSource source : projectFiles)
			trialKeys.add(source.path());
		// The harness loads one copy of CAT's rules
		PluginBase cat = null;
		for (PluginBase base : plugins)
		{
			if (isCat(base.directory().toAbsolutePath().normalize()))
			{
				cat = base;
				break;
			}
		}
		if (cat != null)
		{
			PluginBase base = cat;
			try (TemporaryDirectories cleanup = new TemporaryDirectories())
			{
				Path overlay = cleanup.add(Files.createTempDirectory(settings.scope().temporaryDirectory(),
					"cat-plugin-rules-"));
				overlayRules(root, base, overlay);
				for (Loaded loaded : ruleSources(overlay, root,
					file -> pluginName(root, base, overlay, file), file -> key(root, overlay, file)))
				{
					trials.add(loaded.source());
					trialKeys.add(loaded.key());
				}
			}
		}

		List<String> productionOnly = new ArrayList<>();
		for (Map.Entry<String, String> entry : productionNames.entrySet())
		{
			if (!trialKeys.contains(entry.getKey()))
				productionOnly.add(entry.getValue());
		}
		validateSourceGrants(trials);
		return new LoadedSources(production, trials, productionOnly, homeOnly(plugins), unreachableReferences(root));
	}

	/**
	 * Refuses absolute source files whose containing directories overlap held-out locations. The contract author
	 * receives these directories as read-only evidence, which must never expose held-out content.
	 *
	 * @param sources the trial files that the contract author's brief lists
	 * @throws IOException if a containing directory cannot be resolved or overlaps a held-out location
	 */
	private void validateSourceGrants(List<DerivedSource> sources) throws IOException
	{
		List<Path> heldOut = heldOutLocations();
		for (DerivedSource source : sources)
		{
			Path file = Path.of(source.path());
			if (!PortablePaths.isRooted(file))
				continue;
			Path directory = file.normalize().getParent().toRealPath();
			for (Path location : heldOut)
			{
				if (location.startsWith(directory) || directory.startsWith(location))
				{
					throw new IOException("The read-only directory " + directory + " for listed file " + file +
						" overlaps held-out location " + location);
				}
			}
		}
	}

	/**
	 * Lists what the user's harness configuration adds to the user's sessions but not to trials.
	 *
	 * @param plugins the campaign's trial plugins with their base copies
	 * @return each hook of the user's hooks file, each plugin that the configuration enables and no trial plugin
	 *   holds, and each MCP server of the configuration, in that order, as a sentence fragment that names it and,
	 *   for a hook or an MCP server, the file that declares it
	 * @throws IOException if a configuration file exists but cannot be read
	 */
	private List<String> homeOnly(List<PluginBase> plugins) throws IOException
	{
		UserConfiguration user = userConfiguration();
		Set<String> entries = new LinkedHashSet<>();
		Optional<JsonNode> content = readConfigurationFile(user.hooksFile(), JsonMapper.builder().build());
		if (content.isPresent())
			entries.addAll(describeHooks(content.get().path("hooks"), user.hooksFile()));

		Set<String> installed = new HashSet<>();
		Set<String> built = new HashSet<>();
		for (PluginBase base : plugins)
		{
			TrialPlugin plugin = base.plugin();
			if (plugin.isProjectBuilt())
				built.add(plugin.name());
			else
				installed.add(plugin.name());
		}
		for (String plugin : user.plugins())
		{
			int separator = plugin.indexOf('@');
			String withoutMarketplace;
			if (separator < 0)
				withoutMarketplace = plugin;
			else
				withoutMarketplace = plugin.substring(0, separator);
			if (!installed.contains(plugin) && !built.contains(withoutMarketplace))
				entries.add("the plugin `" + plugin + "`");
		}

		entries.addAll(describeServers(user.servers(), user.serversFile()));
		return List.copyOf(entries);
	}

	/**
	 * Describes each hook that one hooks file declares.
	 *
	 * @param hooks the object that maps each event to its matcher groups; any other value declares no hook
	 * @param file  the hooks file, as the descriptions name it
	 * @return for each hook, in declaration order, a sentence fragment that names its event, its command if it has one,
	 *   and {@code file}
	 * @throws NullPointerException if any argument is null
	 */
	protected static List<String> describeHooks(JsonNode hooks, Path file)
	{
		requireThat(hooks, "hooks").isNotNull();
		requireThat(file, "file").isNotNull();
		String name = PortablePaths.text(file);
		List<String> descriptions = new ArrayList<>();
		for (DeclaredHook hook : declaredHooks(hooks))
		{
			String command = hook.command().map(text -> " `" + text + "`").orElse("");
			descriptions.add("the " + hook.event() + " hook" + command + " of `" + name + "`");
		}
		return descriptions;
	}

	/**
	 * Describes each MCP server that one configuration file declares.
	 *
	 * @param servers the names of the servers
	 * @param file    the configuration file, as the descriptions name it
	 * @return for each server, in the order of {@code servers}, a sentence fragment that names it and {@code file}
	 * @throws NullPointerException if any argument is null
	 */
	protected static List<String> describeServers(List<String> servers, Path file)
	{
		requireThat(servers, "servers").isNotNull();
		requireThat(file, "file").isNotNull();
		String name = PortablePaths.text(file);
		List<String> descriptions = new ArrayList<>();
		for (String server : servers)
			descriptions.add("the MCP server `" + server + "` of `" + name + "`");
		return descriptions;
	}

	/**
	 * Reads what the user's harness configuration adds to each of the user's sessions. A file that does not exist or
	 * cannot be parsed adds nothing.
	 *
	 * @return the configuration
	 * @throws IOException if a configuration file exists but cannot be read
	 */
	protected abstract UserConfiguration userConfiguration() throws IOException;

	/**
	 * What the user's harness configuration adds to each of the user's sessions.
	 *
	 * @param hooksFile   the file that declares the user's hooks
	 * @param plugins     the plugins that the configuration enables, each as {@code <plugin>@<marketplace>}, in
	 *                    declaration order
	 * @param serversFile the file that declares the user's MCP servers
	 * @param servers     the names of the MCP servers that the configuration declares and does not disable, in
	 *                    declaration order
	 */
	public record UserConfiguration(Path hooksFile, List<String> plugins, Path serversFile, List<String> servers)
	{
		/**
		 * Creates a configuration.
		 *
		 * @param hooksFile   the file that declares the user's hooks
		 * @param plugins     the plugins that the configuration enables, each as {@code <plugin>@<marketplace>}, in
		 *                    declaration order
		 * @param serversFile the file that declares the user's MCP servers
		 * @param servers     the names of the MCP servers that the configuration declares and does not disable, in
		 *                    declaration order
		 * @throws NullPointerException if any of the arguments are null
		 */
		public UserConfiguration
		{
			requireThat(hooksFile, "hooksFile").isNotNull();
			requireThat(plugins, "plugins").isNotNull();
			requireThat(serversFile, "serversFile").isNotNull();
			requireThat(servers, "servers").isNotNull();
			plugins = List.copyOf(plugins);
			servers = List.copyOf(servers);
		}
	}

	/**
	 * Lists the project files that the project's hooks and MCP servers run.
	 * <p>
	 * A hook's command is split into words at whitespace and shell operators, and an MCP server's program and
	 * arguments are its words. Quotes are removed from each word, and each variable that
	 * {@link #projectDirectoryVariables()} names is replaced by the project directory. A word that then names a
	 * regular file inside the project, relative to the project directory, names a file that the command runs. A word
	 * that holds another variable or starts with {@code ~} names no file, because its value is not known.
	 *
	 * @param project the absolute, normalized project directory
	 * @param listed  the files that are already listed, which are left out
	 * @return the files, in the order that the project's hook files and MCP servers name them, each with the hook's
	 *   event or the server's name
	 * @throws IOException if a hooks file or the MCP configuration exists but cannot be read
	 */
	private List<DerivedSource> commandFiles(Path project, List<DerivedSource> listed) throws IOException
	{
		Set<String> paths = new HashSet<>();
		for (DerivedSource source : listed)
			paths.add(source.path());
		JsonMapper json = JsonMapper.builder().build();
		List<DerivedSource> files = new ArrayList<>();
		for (Path file : projectHookFiles())
		{
			Optional<JsonNode> content = readConfigurationFile(project.resolve(file), json);
			if (content.isEmpty())
				continue;
			String fileText = PortablePaths.text(file.normalize());
			for (DeclaredHook hook : declaredHooks(content.get().path("hooks")))
			{
				if (hook.command().isEmpty())
					continue;
				String rule = "The " + hook.event() + " hook of `" + fileText + "` runs this file";
				for (String word : COMMAND_SEPARATOR.split(hook.command().get()))
					addCommandFile(project, word, rule, paths, files);
			}
		}
		for (McpServer server : projectMcpServers(project))
		{
			String rule = "The MCP server `" + server.name() + "` of `" + PortablePaths.text(server.file()) +
				"` runs this file";
			for (String word : server.words())
				addCommandFile(project, word, rule, paths, files);
		}
		return files;
	}

	/**
	 * Lists the file that one word of a command names, if it names a project file that is not yet listed.
	 *
	 * @param project the absolute, normalized project directory
	 * @param word    the word, as the command writes it
	 * @param rule    the rule that the derived source records
	 * @param paths   the paths that are already listed, which receives the file's path
	 * @param files   receives the file
	 */
	private void addCommandFile(Path project, String word, String rule, Set<String> paths, List<DerivedSource> files)
	{
		String text = QUOTE.matcher(word).replaceAll("");
		for (String variable : projectDirectoryVariables())
		{
			text = Pattern.compile("\\$(?:\\{" + Pattern.quote(variable) + "\\}|" + Pattern.quote(variable) +
				"(?![A-Za-z0-9_]))").matcher(text).replaceAll(Matcher.quoteReplacement(project.toString()));
		}
		if (text.isEmpty() || text.contains("$") || text.startsWith("~"))
			return;
		Path file;
		try
		{
			file = project.resolve(text).normalize();
		}
		catch (InvalidPathException _)
		{
			// A word that is not a valid path names no file
			return;
		}
		if (!file.startsWith(project) || !Files.isRegularFile(file))
			return;
		String path = PortablePaths.text(project.relativize(file));
		if (paths.add(path))
			files.add(new DerivedSource(path, rule));
	}

	/**
	 * A file that CAT's rules give the primary agent, with the key that matches it across installations.
	 *
	 * @param source the file and the rule that loads it
	 * @param key the file's path relative to the project if it is inside it, or else its path relative to CAT's
	 *   installation
	 */
	private record Loaded(DerivedSource source, String key)
	{
	}

	/**
	 * Lists the files that CAT's rules give the primary agent.
	 *
	 * @param catRoot the absolute CAT installation directory
	 * @param project the absolute, normalized project directory
	 * @param naming names each file as the derived sources list it
	 * @param keying returns the key that matches each file across installations
	 * @return the files, in the order that the rules load them
	 * @throws IOException if a rule cannot be read
	 */
	private List<Loaded> ruleSources(Path catRoot, Path project, Function<Path, String> naming,
		Function<Path, String> keying) throws IOException
	{
		Path userRules = settings.userRules().map(path -> path.toAbsolutePath().normalize()).orElse(null);
		ProjectRuleLoader loader = new ProjectRuleLoader(YAMLMapper.builder().build());
		List<Loaded> sources = new ArrayList<>();
		for (RuleSource source : loader.sourcesForMainAgent(catRoot, userRules, project, harness))
		{
			String referrer = "";
			if (source.referrer().isPresent())
				referrer = naming.apply(source.referrer().get());
			sources.add(new Loaded(new DerivedSource(naming.apply(source.file()), describe(source.kind(), referrer)),
				keying.apply(source.file())));
		}
		return sources;
	}

	/**
	 * Returns the key that matches a loaded file across CAT installations.
	 *
	 * @param project the absolute, normalized project directory
	 * @param installation the absolute, normalized directory of the CAT installation that loads the file
	 * @param file the absolute, normalized file
	 * @return the file's path relative to the project if it is inside it, its path relative to the installation if it
	 *   is inside that, and its absolute path otherwise
	 */
	private static String key(Path project, Path installation, Path file)
	{
		if (file.startsWith(project))
			return PortablePaths.text(project.relativize(file));
		if (file.startsWith(installation))
			return "<cat>/" + PortablePaths.text(installation.relativize(file));
		return file.toString();
	}

	/**
	 * Describes how a file reaches a trial's agent.
	 *
	 * @param kind how the file reaches the agent
	 * @param referrer the name of the file that includes, refers to or needs the file, or empty if there is none
	 * @return the rule that the derived source records
	 */
	private static String describe(RuleSource.Kind kind, String referrer)
	{
		return switch (kind)
		{
			case INJECTED -> "CAT injects this rule into every session";
			case ROUTED -> "CAT tells the agent to load this rule when it reads or edits a file that the rule's paths " +
				"match";
			case INCLUDED -> "`" + referrer + "` includes this file, which CAT injects with it";
			case REFERENCED -> "`" + referrer + "` tells the agent to load this file";
			case PREREQUISITE -> "CAT tells the agent to load this file before `" + referrer + "`";
		};
	}

	/**
	 * Names a file: relative to the project if it is inside it, and by its absolute path otherwise.
	 *
	 * @param project the absolute, normalized project directory
	 * @param file the absolute, normalized file
	 * @return the name
	 */
	private static String name(Path project, Path file)
	{
		if (file.startsWith(project))
			return PortablePaths.text(project.relativize(file));
		return file.toString();
	}

	/**
	 * Names a file of a trial plugin's rule overlay: as the project file that a mapping copies to it, or else by its
	 * absolute path in the plugin's base copy.
	 *
	 * @param project the absolute, normalized project directory
	 * @param base the trial plugin and its base copy
	 * @param overlay the directory that holds the overlaid rules
	 * @param file the absolute, normalized file below {@code overlay}, or a file outside it
	 * @return the name
	 */
	private static String pluginName(Path project, PluginBase base, Path overlay, Path file)
	{
		if (!file.startsWith(overlay))
			return name(project, file);
		Path relative = overlay.relativize(file);
		List<TrialPlugin.Mapping> mappings = base.plugin().mappings();
		for (int i = mappings.size() - 1; i >= 0; --i)
		{
			TrialPlugin.Mapping mapping = mappings.get(i);
			if (!relative.startsWith(mapping.target()) && !mapping.target().toString().isEmpty())
				continue;
			Path source = mapping.source().resolve(mapping.target().relativize(relative));
			if (Files.isRegularFile(project.resolve(source)))
				return PortablePaths.text(source);
		}
		return base.directory().toAbsolutePath().normalize().resolve(relative).toString();
	}

	/**
	 * Copies a trial plugin's rules as trials install them: the base's {@code rules} directory with each mapped
	 * project directory or file written over its mapped path.
	 *
	 * @param project the absolute, normalized project directory
	 * @param base the trial plugin and its base copy
	 * @param overlay the empty directory that receives the rules
	 * @throws IOException if the rules cannot be copied
	 */
	private static void overlayRules(Path project, PluginBase base, Path overlay) throws IOException
	{
		Path rules = Path.of(RULES);
		copyTree(base.directory().resolve(rules), overlay.resolve(rules));
		for (TrialPlugin.Mapping mapping : base.plugin().mappings())
		{
			Path source = project.resolve(mapping.source());
			Path target = mapping.target();
			if (target.startsWith(rules))
			{
				if (Files.isRegularFile(source, LinkOption.NOFOLLOW_LINKS))
				{
					Path copy = overlay.resolve(target);
					Files.createDirectories(copy.getParent());
					Files.copy(source, copy, StandardCopyOption.REPLACE_EXISTING);
				}
				else
					copyTree(source, overlay.resolve(target));
			}
			else if (target.toString().isEmpty() || rules.startsWith(target))
				copyTree(source.resolve(target.relativize(rules)), overlay.resolve(rules));
		}
	}

	/**
	 * Copies the regular files below a directory, replacing files that exist. A missing directory copies nothing.
	 *
	 * @param source the directory to copy
	 * @param target the directory that receives the files
	 * @throws IOException if a file cannot be copied
	 */
	private static void copyTree(Path source, Path target) throws IOException
	{
		if (!Files.isDirectory(source, LinkOption.NOFOLLOW_LINKS))
			return;
		try (Stream<Path> files = Files.walk(source))
		{
			for (Path file : (Iterable<Path>) files::iterator)
			{
				if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS))
					continue;
				Path copy = target.resolve(source.relativize(file).toString());
				Files.createDirectories(copy.getParent());
				Files.copy(file, copy, StandardCopyOption.REPLACE_EXISTING);
			}
		}
	}

	/**
	 * Indicates whether a plugin copy is CAT: whether its manifest states CAT's repository, whatever name the plugin
	 * has.
	 *
	 * @param copy the plugin copy
	 * @return {@code true} if the copy is CAT
	 * @throws IOException if a manifest cannot be read
	 * @see PluginInfo#isCatRepository(String)
	 */
	final boolean isCat(Path copy) throws IOException
	{
		for (Path manifest : PluginManifest.MANIFESTS)
		{
			if (Files.isRegularFile(copy.resolve(manifest)))
				return PluginInfo.isCatRepository(PluginManifest.repository(copy, manifest).orElse(null));
		}
		return false;
	}

	@Override
	public final List<Path> resultsFolders()
	{
		return List.of(settings.resultsFolder(), settings.heldOutResultsFolder());
	}

	@Override
	public final Path heldOutResultsFolder()
	{
		return settings.heldOutResultsFolder();
	}

	/**
	 * {@inheritDoc}
	 * <p>
	 * The held-out locations are created for every part, so that they can be denied before any session of the
	 * development part runs.
	 */
	@Override
	public final List<Path> deniedReads(Part part) throws IOException
	{
		requireThat(part, "part").isNotNull();
		List<Path> heldOut = heldOutLocations();
		if (part == Part.DEVELOPMENT)
			return heldOut;
		return List.of();
	}

	/**
	 * Returns the locations that the launch of a session denies reading: those that {@link #deniedReads(Part)} names
	 * for its part, and also the results folder for a session of the development part that runs under the held-out
	 * results folder. Every session is denied its own results folder, so without this such a session could read the
	 * results of the other sessions of the development part. The results folder is named by its real path, followed by
	 * each directory that a link inside it leads to outside it.
	 *
	 * @param request the session's request
	 * @return the real paths of the locations
	 * @throws IOException if a location cannot be created or listed
	 */
	final List<Path> launchDeniedReads(SessionRequest request) throws IOException
	{
		List<Path> denied = deniedReads(request.part());
		if (request.part() != Part.DEVELOPMENT || !request.heldOutResults())
			return denied;
		List<Path> locations = new ArrayList<>(denied);
		Path resultsFolder = Files.createDirectories(settings.resultsFolder()).toRealPath();
		locations.addAll(NestedSessionManager.findSessionRoots(resultsFolder));
		return locations;
	}

	/**
	 * Returns every location that holds held-out content: the directories that {@link Settings#heldOut()} lists and the
	 * held-out results folder, which is created first so that it can be denied before any session of the held-out part
	 * runs under it. A directory outside the held-out results folder that a link inside that folder leads to holds
	 * held-out content too. Sessions of the development part are denied reading each of them.
	 *
	 * @return the real paths of the locations
	 * @throws IOException if the held-out results folder cannot be created or the directories cannot be listed
	 */
	final List<Path> heldOutLocations() throws IOException
	{
		Path heldOutResultsFolder = Files.createDirectories(settings.heldOutResultsFolder()).toRealPath();
		List<Path> locations = new ArrayList<>(settings.heldOut().list());
		locations.addAll(NestedSessionManager.findSessionRoots(heldOutResultsFolder));
		return locations;
	}

	/**
	 * Returns the harness's identifier.
	 *
	 * @return the identifier
	 */
	final String harness()
	{
		return harness;
	}

	/**
	 * Returns how the runner is configured.
	 *
	 * @return the settings
	 */
	protected final Settings settings()
	{
		return settings;
	}

	/**
	 * Returns the portable rule variables that the harness's session-start hook supplies, so that the rules a role's
	 * first brief carries render with the values that the hook gives them.
	 *
	 * @param artifact the complete harness artifact that holds the rules
	 * @return the variables, by name without the {@code CAT_RULE_} prefix; each resolver runs only when a rendered
	 *   rule names its variable
	 */
	protected abstract Map<String, RuleVariableResolver> ruleVariables(Path artifact);

	/**
	 * Returns the runner's bridge.
	 *
	 * @return the bridge
	 */
	final Bridge bridge()
	{
		return bridge;
	}

	/**
	 * Creates the parser of one session's harness events.
	 *
	 * @param json the JSON mapper
	 * @return a parser that has seen no events
	 */
	protected abstract HarnessEvents newEvents(JsonMapper json);

	/**
	 * Creates the prompt-source observation of one nested session.
	 *
	 * @param json the JSON mapper
	 * @param directories maps each placeholder to a directory whose staged location must not appear in the value
	 * @return an observation that has seen no events
	 */
	protected abstract PromptSources newPromptSources(JsonMapper json, Map<String, Path> directories);

	/**
	 * Lists the instruction files that the harness reads at a project's root by convention in every session.
	 *
	 * @param project the project's root directory
	 * @return the files that exist, relative to the project, with the rule that loads each one
	 * @throws IOException if the project cannot be read
	 */
	protected abstract List<DerivedSource> instructionFiles(Path project) throws IOException;

	/**
	 * Returns the references in the harness's instruction files to files that trials cannot receive, such as an import
	 * of a missing file.
	 *
	 * @param project the absolute, normalized project root
	 * @return the references, in loading order; this implementation returns none, for a harness whose instruction
	 *   files cannot refer to other files
	 * @throws IOException if an instruction file exists but cannot be read
	 */
	protected List<UnreachableReference> unreachableReferences(Path project) throws IOException
	{
		return List.of();
	}

	/**
	 * Returns the environment variables through which the harness gives a hook or an MCP server the project
	 * directory.
	 *
	 * @return the variables' names; this implementation returns none
	 */
	protected List<String> projectDirectoryVariables()
	{
		return List.of();
	}

	/**
	 * Lists the MCP servers that the project's configuration declares.
	 *
	 * @param project the absolute, normalized project directory
	 * @return the servers that run a program, in declaration order; none if the configuration does not exist or
	 *   cannot be parsed
	 * @throws IOException if the configuration exists but cannot be read
	 */
	protected abstract List<McpServer> projectMcpServers(Path project) throws IOException;

	/**
	 * Returns the requests directory of the request server that serves the host session that starts the sessions,
	 * outside a nested session. The host session's CAT session directory is the one that the settings' host project and
	 * environment name.
	 *
	 * @param settings how the runner is configured
	 * @param installed finds the installed copies of CAT
	 * @param linkNotices receives what opening the session directory says about the links that it removed there
	 * @return the server's requests directory
	 * @throws NullPointerException    if any argument is null
	 * @throws LaunchRefusedException  if the environment names no host session, or no request server serves it; the
	 *                                 message names the command of the settings' CAT artifact that starts the server
	 * @throws IOException             if the host session's CAT session directory or the server's lock file cannot
	 *                                 be opened
	 */
	protected static Path servedRequests(Settings settings, InstalledCopies installed, Consumer<String> linkNotices)
		throws IOException
	{
		requireThat(settings, "settings").isNotNull();
		requireThat(installed, "installed").isNotNull();
		requireThat(linkNotices, "linkNotices").isNotNull();
		try (ToolScope tools = ToolScope.forSession(settings.environment(), SessionHarness.installed(),
			settings.scope().waiting(), linkNotices))
		{
			Optional<Path> requests = RequestServer.servedRequests(tools);
			if (requests.isEmpty())
				throw new LaunchRefusedException(RequestServer.missingServer(settings.artifact(), installed.find()));
			return requests.get();
		}
	}

	/**
	 * Lists the MCP servers that one configuration object declares.
	 *
	 * @param file    the configuration file, relative to the project
	 * @param servers the object that maps each server's name to its {@code command} and {@code args}; any other value
	 *                declares no server
	 * @return the servers that name a program, in declaration order, each with the arguments that are strings
	 * @throws NullPointerException if any of the arguments are null
	 */
	protected static List<McpServer> mcpServers(Path file, JsonNode servers)
	{
		requireThat(file, "file").isNotNull();
		requireThat(servers, "servers").isNotNull();
		List<McpServer> declared = new ArrayList<>();
		if (!servers.isObject())
			return declared;
		for (String name : servers.propertyNames())
		{
			JsonNode server = servers.get(name);
			JsonNode command = server.path("command");
			if (name.isBlank() || !command.isString())
				continue;
			List<String> words = new ArrayList<>();
			words.add(command.asString());
			for (JsonNode argument : server.path("args"))
			{
				if (argument.isString())
					words.add(argument.asString());
			}
			declared.add(new McpServer(file, name, words));
		}
		return declared;
	}

	/**
	 * Returns the runner options that pass a request's read-only evidence.
	 *
	 * @param evidence the paths that the session may read but not change
	 * @return the options, empty if the runner has no option for read-only evidence
	 */
	protected abstract List<String> readOnlyArguments(List<Path> evidence);

	/**
	 * Returns the runner options of a trial that runs on the control source, where the target prompt file is empty.
	 *
	 * @return the options that keep the harness from loading another instruction file in place of the emptied one,
	 *   empty if the harness loads none
	 */
	protected abstract List<String> controlSourceArguments();

	/**
	 * Returns the runner options that launch a session of a role with the settings that suit the role, such as the
	 * tools that the role needs.
	 *
	 * @param role the session's role
	 * @return the options, empty if the harness launches every role alike
	 */
	protected List<String> roleArguments(SessionRole role)
	{
		return List.of();
	}

	/**
	 * {@inheritDoc}
	 * <p>
	 * The registrations are those of the project's hook files, in the order that {@link #projectHookFiles()} lists
	 * them, followed by those of each trial plugin in turn, in the order that
	 * {@link #pluginHooks(PluginFiles, JsonMapper)} lists them. A plugin's hooks file that a mapping copies from the
	 * project is named as the project's file. A file that does not exist or is not valid JSON registers no hook.
	 */
	@Override
	public final List<HookRegistration> hookRegistrations(Path project, List<PluginBase> plugins) throws IOException
	{
		requireThat(project, "project").isNotNull();
		requireThat(plugins, "plugins").isNotNull();
		JsonMapper json = JsonMapper.builder().build();
		List<HookRegistration> registrations = new ArrayList<>();
		for (Path file : projectHookFiles())
		{
			Optional<JsonNode> content = readConfigurationFile(project.resolve(file), json);
			if (content.isPresent())
				addRegistrations("", file, content.get().path("hooks"), registrations);
		}
		for (PluginBase base : plugins)
		{
			PluginFiles files = new PluginFiles(project, base);
			for (HookDeclaration declaration : pluginHooks(files, json))
			{
				Optional<Path> projectFile = files.projectFile(declaration.file());
				if (projectFile.isPresent())
					addRegistrations("", projectFile.get(), declaration.hooks(), registrations);
				else
					addRegistrations(base.plugin().name(), declaration.file(), declaration.hooks(), registrations);
			}
		}
		return registrations;
	}

	/**
	 * {@inheritDoc}
	 * <p>
	 * This implementation lists none. A harness whose trials do not load a project settings file overrides this method
	 * and {@link #unloadedSettings(Path)}.
	 */
	@Override
	public List<Path> unloadedSettingsFiles()
	{
		return List.of();
	}

	@Override
	public List<String> unloadedSettings(Path project) throws IOException
	{
		requireThat(project, "project").isNotNull();
		return List.of();
	}

	/**
	 * Adds the hooks that one file declares.
	 *
	 * @param plugin        the name of the trial plugin whose file declares the hooks, or an empty string for a file
	 *                      of the project
	 * @param file          the file, relative to the plugin directory or to the project
	 * @param hooks         the object that maps each event to its matcher groups; any other value declares no hook
	 * @param registrations receives each hook in declaration order
	 */
	private static void addRegistrations(String plugin, Path file, JsonNode hooks,
		List<HookRegistration> registrations)
	{
		String fileText = PortablePaths.text(file.normalize());
		for (DeclaredHook hook : declaredHooks(hooks))
		{
			registrations.add(new HookRegistration(plugin, fileText, hook.event(), hook.matcher(),
				hook.command().orElse(hook.type())));
		}
	}

	/**
	 * {@inheritDoc}
	 * <p>
	 * The hooks are the command hooks of the project's hook files, in the order that {@link #projectHookFiles()} lists
	 * them, followed by those of each trial plugin in turn, that run when a new session starts or when the user
	 * submits a prompt. A hook's input holds no transcript, since none exists before the model acts.
	 */
	@Override
	public final List<HookInvocation> earlyHooks(Path project, List<PluginBase> plugins, Optional<Path> home,
		String prompt) throws IOException
	{
		requireThat(project, "project").isNotNull();
		requireThat(plugins, "plugins").isNotNull();
		requireThat(home, "home").isNotNull();
		requireThat(prompt, "prompt").isNotNull();
		JsonMapper json = JsonMapper.builder().build();
		Map<String, String> environment = new LinkedHashMap<>();
		for (String variable : projectDirectoryVariables())
			environment.put(variable, project.toString());
		if (home.isPresent())
		{
			HarnessEnvironment.setHomeDirectory(environment, home.get());
			environment.putAll(harnessHome(home.get()));
		}
		List<HookInvocation> invocations = new ArrayList<>();
		for (Path file : projectHookFiles())
		{
			Optional<JsonNode> content = readConfigurationFile(project.resolve(file), json);
			if (content.isPresent())
			{
				addEarlyHooks("`" + PortablePaths.text(file.normalize()) + "`", content.get().path("hooks"),
					environment, project, prompt, json, invocations);
			}
		}
		for (PluginBase base : plugins)
		{
			Map<String, String> pluginEnvironment = new LinkedHashMap<>(environment);
			pluginEnvironment.put(pluginRootVariable(), base.directory().toString());
			for (HookDeclaration declaration : pluginHooks(new PluginFiles(project, base), json))
			{
				addEarlyHooks("`" + PortablePaths.text(declaration.file().normalize()) + "` in the plugin `" +
					base.plugin().name() + "`", declaration.hooks(), pluginEnvironment, project, prompt, json,
					invocations);
			}
		}
		return invocations;
	}

	/**
	 * Adds the command hooks of one file that run before the model acts.
	 *
	 * @param file        names the file that declares the hooks
	 * @param hooks       the object that maps each event to its matcher groups
	 * @param environment the variables that the harness sets for the hooks
	 * @param project     the directory that the session runs in
	 * @param prompt      the prompt that the session submits
	 * @param json        the JSON mapper
	 * @param invocations receives each hook in declaration order
	 */
	private void addEarlyHooks(String file, JsonNode hooks, Map<String, String> environment, Path project,
		String prompt, JsonMapper json, List<HookInvocation> invocations)
	{
		for (DeclaredHook hook : declaredHooks(hooks))
		{
			if (!hook.type().equals("command") || hook.command().isEmpty() || !runsBeforeModel(hook))
				continue;
			Optional<List<String>> process = hookProcess(hook.declaration());
			if (process.isEmpty())
				continue;
			ObjectNode input = json.createObjectNode();
			input.put("session_id", HOOK_SESSION_ID);
			input.put("cwd", project.toString());
			input.put("hook_event_name", hook.event());
			input.put("permission_mode", "default");
			if (hook.event().equals(SESSION_START))
				input.put("source", STARTUP);
			else
				input.put("prompt", prompt);
			Duration timeout = HOOK_TIMEOUT;
			JsonNode seconds = hook.declaration().path("timeout");
			if (seconds.isIntegralNumber() && seconds.asLong() > 0)
				timeout = Duration.ofSeconds(seconds.asLong());
			invocations.add(new HookInvocation("the " + hook.event() + " hook `" + hook.command().get() + "` of " +
				file, process.get(), environment, json.writeValueAsString(input), timeout));
		}
	}

	/**
	 * Returns whether a hook runs before the model acts in a new session: at its start, or when the user submits a
	 * prompt.
	 *
	 * @param hook the hook
	 * @return {@code true} if it runs
	 */
	private static boolean runsBeforeModel(DeclaredHook hook)
	{
		return switch (hook.event())
		{
			case PROMPT_SUBMIT -> true;
			case SESSION_START ->
			{
				String matcher = hook.matcher();
				if (matcher.isEmpty() || matcher.equals("*"))
					yield true;
				try
				{
					yield Pattern.compile(matcher).matcher(STARTUP).matches();
				}
				catch (PatternSyntaxException _)
				{
					yield matcher.equals(STARTUP);
				}
			}
			default -> false;
		};
	}

	/**
	 * Returns how the harness runs a command hook.
	 *
	 * @param hook the hook as its file declares it, with its {@code command} and any key of the harness
	 * @return the program and its arguments, or empty if the harness does not run the hook on this platform
	 */
	protected abstract Optional<List<String>> hookProcess(JsonNode hook);

	/**
	 * Returns the environment variable through which the harness gives a plugin's hook the plugin's directory.
	 *
	 * @return the variable's name
	 */
	protected abstract String pluginRootVariable();

	/**
	 * Returns the variables that make the harness use the empty harness home in a process home.
	 *
	 * @param home the process home
	 * @return the variables
	 */
	protected abstract Map<String, String> harnessHome(Path home);

	/**
	 * Lists the hooks that one file declares.
	 *
	 * @param hooks the object that maps each event to its matcher groups; any other value declares no hook
	 * @return the hooks, in declaration order
	 */
	private static List<DeclaredHook> declaredHooks(JsonNode hooks)
	{
		List<DeclaredHook> declared = new ArrayList<>();
		if (!hooks.isObject())
			return declared;
		for (String event : hooks.propertyNames())
		{
			JsonNode groups = hooks.get(event);
			if (!groups.isArray())
				continue;
			for (JsonNode group : groups)
			{
				JsonNode matcherNode = group.path("matcher");
				String matcher;
				if (matcherNode.isString())
					matcher = matcherNode.asString();
				else
					matcher = "";
				for (JsonNode hook : group.path("hooks"))
				{
					JsonNode command = hook.path("command");
					Optional<String> text;
					if (command.isString())
						text = Optional.of(command.asString());
					else
						text = Optional.empty();
					declared.add(new DeclaredHook(event, matcher, hook.path("type").asString(""), text, hook));
				}
			}
		}
		return declared;
	}

	/**
	 * A hook as a hooks file declares it.
	 *
	 * @param event       the event that runs the hook
	 * @param matcher     the matcher that selects the event's occurrences, or an empty string if the hook has none
	 * @param type        the hook's type, or an empty string if it declares none
	 * @param command     the command that the hook runs, or empty if it runs none
	 * @param declaration the hook's object in the file
	 */
	private record DeclaredHook(String event, String matcher, String type, Optional<String> command,
		JsonNode declaration)
	{
	}

	/**
	 * Returns the project files whose hooks the harness registers.
	 *
	 * @return the files, relative to the project
	 */
	protected abstract List<Path> projectHookFiles();

	/**
	 * Returns the hook declarations of a trial plugin.
	 *
	 * @param plugin the plugin's files as trials install them
	 * @param json   the JSON mapper
	 * @return the declarations, in the order that the harness registers them
	 * @throws NullPointerException if any of the arguments are null
	 * @throws IOException          if a file exists but cannot be read
	 */
	protected abstract List<HookDeclaration> pluginHooks(PluginFiles plugin, JsonMapper json) throws IOException;

	/**
	 * Reads an optional configuration object, following symbolic links.
	 *
	 * @param file   the configuration file
	 * @param mapper the format's mapper
	 * @return the configuration object, or empty when the path is absent, the null device, or a sandbox placeholder
	 *         file (see {@link SandboxPlaceholderFiles})
	 * @throws NullPointerException       if any of the arguments are null
	 * @throws ConfigurationFileException if a present file is not regular, cannot be read, or is not one object
	 */
	public static Optional<JsonNode> readConfigurationFile(Path file, ObjectMapper mapper) throws IOException
	{
		return readConfigurationFile(file, mapper, Files::readString);
	}

	/**
	 * Reads an optional configuration object within a caller-owned input limit, following symbolic links.
	 *
	 * @param file         the configuration file
	 * @param mapper       the format's mapper
	 * @param maximumBytes the largest supported UTF-8 input, in bytes
	 * @return the configuration object, or empty when the path is absent, the null device, or a sandbox placeholder
	 *         file (see {@link SandboxPlaceholderFiles})
	 * @throws NullPointerException       if any required argument is null
	 * @throws IllegalArgumentException   if {@code maximumBytes} is not between 1 and 2,147,483,646
	 * @throws ConfigurationFileException if a present file is not regular, cannot be read, exceeds the limit,
	 *                                    or is not one object
	 */
	public static Optional<JsonNode> readConfigurationFile(Path file, ObjectMapper mapper, int maximumBytes)
		throws IOException
	{
		requireThat(maximumBytes, "maximumBytes").isPositive().isLessThan(Integer.MAX_VALUE);
		return readConfigurationFile(file, mapper,
			path -> BoundedInput.readUtf8(path, maximumBytes, "Configuration file"));
	}

	/**
	 * Reads and parses one optional configuration with its caller's text reader.
	 *
	 * @param file   the configuration file
	 * @param mapper the format's mapper
	 * @param read   reads the complete configuration text
	 * @return the configuration object, or empty when the path is absent, the null device, or a sandbox placeholder
	 *         file (see {@link SandboxPlaceholderFiles})
	 * @throws NullPointerException       if any of the arguments are null
	 * @throws ConfigurationFileException if the present file cannot supply one readable configuration object
	 */
	private static Optional<JsonNode> readConfigurationFile(Path file, ObjectMapper mapper, ConfigurationText read)
		throws IOException
	{
		requireThat(file, "file").isNotNull();
		requireThat(mapper, "mapper").isNotNull();
		requireThat(read, "read").isNotNull();
		Path source = file.toAbsolutePath().normalize();
		if (Files.notExists(source, LinkOption.NOFOLLOW_LINKS))
			return Optional.empty();
		String text;
		try
		{
			if (!Files.readAttributes(source, BasicFileAttributes.class).isRegularFile())
			{
				// A sandbox lays the null device over protected paths that do not exist
				if (isNullDevice(source))
					return Optional.empty();
				throw new IOException("Configuration path is not a regular file: " + source);
			}
			// The sandbox leaves an empty file that nobody may write at each such path on the host
			if (SandboxPlaceholderFiles.isPlaceholder(source))
				return Optional.empty();
			text = read.read(source);
		}
		catch (IOException failure)
		{
			throw new ConfigurationFileException("Cannot read configuration file " + source + ": " + failure.getMessage() +
				". Fix the file and retry.", source, "it cannot be read", failure);
		}
		try (JsonParser parser = mapper.createParser(text))
		{
			parser.nextToken();
			TokenStreamLocation location = parser.currentTokenLocation();
			JsonNode root = mapper.reader().with(DeserializationFeature.FAIL_ON_TRAILING_TOKENS).readTree(parser);
			if (root == null || !root.isObject())
			{
				String position = "(line " + Math.max(1, location.getLineNr()) + ", column " +
					Math.max(1, location.getColumnNr()) + ")";
				throw new ConfigurationFileException("Configuration must contain one object at " + source + " " +
					position + ". Fix the file and retry.", source, "it does not contain one object " + position, null);
			}
			return Optional.of(root);
		}
		catch (JacksonException failure)
		{
			TokenStreamLocation location = failure.getLocation();
			String position = "(line " + location.getLineNr() + ", column " + location.getColumnNr() + ")";
			throw new ConfigurationFileException("Invalid configuration at " + source + " " + position + ": " +
				failure.getOriginalMessage() + ". Fix the file and retry.", source, "it does not parse " + position,
				failure);
		}
	}

	/**
	 * Indicates whether a path is the platform's null device. A platform without a null device at {@code /dev/null},
	 * such as Windows, has none.
	 *
	 * @param source the path to test
	 * @return {@code true} if {@code source} is the null device
	 * @throws IOException if the file system cannot compare the paths
	 */
	private static boolean isNullDevice(Path source) throws IOException
	{
		Path nullDevice = Path.of("/dev/null");
		return Files.exists(nullDevice) && Files.isSameFile(source, nullDevice);
	}

	/**
	 * Reads complete configuration text for a selected input-size policy.
	 */
	@FunctionalInterface
	private interface ConfigurationText
	{
		/**
		 * Reads a configuration file's complete text.
		 *
		 * @param file the regular configuration file
		 * @return the configuration text
		 * @throws IOException if the file cannot be read
		 */
		String read(Path file) throws IOException;
	}

	/**
	 * The hooks that one file declares.
	 *
	 * @param file  the file that declares the hooks, relative to the project or to the plugin directory
	 * @param hooks the object that maps each event to its matcher groups
	 */
	public record HookDeclaration(Path file, JsonNode hooks)
	{
		/**
		 * Creates a hook declaration.
		 *
		 * @param file  the file that declares the hooks, relative to the project or to the plugin directory
		 * @param hooks the object that maps each event to its matcher groups
		 * @throws NullPointerException if any of the arguments are null
		 */
		public HookDeclaration
		{
			requireThat(file, "file").isNotNull();
			requireThat(hooks, "hooks").isNotNull();
		}
	}

	/**
	 * An MCP server that the project's configuration declares.
	 *
	 * @param file  the configuration file, relative to the project
	 * @param name  the server's name
	 * @param words the program that the server runs, followed by its arguments
	 */
	public record McpServer(Path file, String name, List<String> words)
	{
		/**
		 * Creates an MCP server.
		 *
		 * @param file  the configuration file, relative to the project
		 * @param name  the server's name
		 * @param words the program that the server runs, followed by its arguments
		 * @throws NullPointerException     if any of the arguments are null
		 * @throws IllegalArgumentException if {@code name} is blank
		 */
		public McpServer
		{
			requireThat(file, "file").isNotNull();
			requireThat(name, "name").isNotBlank();
			requireThat(words, "words").isNotNull();
			words = List.copyOf(words);
		}
	}

	/**
	 * How a harness runner is configured. Every session of a port shares these settings; the model and reasoning
	 * effort come from each request's profile.
	 *
	 * @param scope the process scope borrowed for this adapter
	 * @param artifact the complete harness artifact that the runner validates and installs
	 * @param resultsFolder the absolute directory that holds the session folders of sessions of the development part
	 * @param heldOut lists, when each session starts, the campaigns' held-out directories
	 * @param installCat indicates whether the user's sessions of the harness load CAT from the artifact, so that the
	 *   files that load in production include CAT's rules; trials install CAT only when a trial plugin is CAT
	 * @param environment the host environment that the runner scrubs for the session
	 * @param configurationDirectory the host's harness configuration directory, which holds the login
	 * @param capacity the shared capacity from which every session takes one permit
	 * @param clock the clock for time limits
	 * @param replacer replaces files in the nested session directories
	 * @param userRules the directory of the user's CAT rules, which trials that install CAT load, or empty if they load
	 *   none
	 * @param hostProject the project of the host session that starts the sessions, whose files no session may read
	 *   except those of its own nested session and the evidence that it reads, or {@code null} to deny no project's files
	 * @param authentication the command's choice of the source home whose harness folders hold every session's
	 *   credential, which every session's runner receives
	 */
	public record Settings(JvmScope scope, Path artifact, Path resultsFolder, HeldOutPaths heldOut, boolean installCat,
		Map<String, String> environment, Path configurationDirectory, HarnessCapacity capacity, Clock clock,
		FileReplacer replacer, Optional<Path> userRules, Path hostProject, AuthenticationOptions authentication)
	{
		/**
		 * Creates settings.
		 *
		 * @param scope the process scope borrowed for this adapter
		 * @param artifact the complete harness artifact that the runner validates and installs
		 * @param resultsFolder the absolute directory that holds the session folders of sessions of the development part
		 * @param heldOut lists, when each session starts, the campaigns' held-out directories
			 * @param installCat whether the user's sessions of the harness load CAT from the artifact, so that the files
		 *   that load in production include CAT's rules; trials install CAT only when a trial plugin is CAT
		 * @param environment the host environment that the runner scrubs for the session
		 * @param configurationDirectory the host's harness configuration directory, which holds the login
		 * @param capacity the shared capacity from which every session takes one permit
		 * @param clock the clock for time limits
		 * @param replacer replaces files in the nested session directories
		 * @param userRules the directory of the user's CAT rules, which trials that install CAT load, or empty if they
		 *   load none
		 * @param hostProject the project of the host session that starts the sessions, whose files no session may
		 *   read except those of its own nested session and the evidence that it reads, or {@code null} to deny no
		 *   project's files
		 * @param authentication the command's choice of source home
		 * @throws NullPointerException if any argument other than {@code hostProject} is null
		 * @throws IllegalArgumentException if {@code resultsFolder} or {@code hostProject} are not absolute, or
		 *   {@code resultsFolder} is a file system root
		 */
		public Settings
		{
			requireThat(scope, "scope").isNotNull();
			requireThat(artifact, "artifact").isNotNull();
			requireThat(resultsFolder, "resultsFolder").isNotNull();
			requireThat(resultsFolder.isAbsolute(), "resultsFolder.isAbsolute").isTrue();
			requireThat(heldOut, "heldOut").isNotNull();
			requireThat(environment, "environment").isNotNull();
			requireThat(configurationDirectory, "configurationDirectory").isNotNull();
			requireThat(capacity, "capacity").isNotNull();
			requireThat(clock, "clock").isNotNull();
			requireThat(replacer, "replacer").isNotNull();
			requireThat(userRules, "userRules").isNotNull();
			resultsFolder = resultsFolder.normalize();
			requireThat(resultsFolder.getFileName(), "resultsFolder.getFileName()").isNotNull();
			if (hostProject != null)
			{
				requireThat(hostProject.isAbsolute(), "hostProject.isAbsolute").isTrue();
				hostProject = hostProject.normalize();
			}
			environment = Map.copyOf(environment);
			requireThat(authentication, "authentication").isNotNull();
		}

		/**
		 * Creates settings for a command that names no source home, so that every
		 * session takes its credential from the runner's own home folder.
		 *
		 * @param scope the process scope borrowed for this adapter
		 * @param artifact the complete harness artifact that the runner validates and installs
		 * @param resultsFolder the absolute directory that holds the session folders of sessions of the development part
		 * @param heldOut lists, when each session starts, the campaigns' held-out directories
		 * @param installCat whether the user's sessions of the harness load CAT from the artifact, so that the files
		 *   that load in production include CAT's rules; trials install CAT only when a trial plugin is CAT
		 * @param environment the host environment that the runner scrubs for the session
		 * @param configurationDirectory the host's harness configuration directory, which holds the login
		 * @param capacity the shared capacity from which every session takes one permit
		 * @param clock the clock for time limits
		 * @param replacer replaces files in the nested session directories
		 * @param userRules the directory of the user's CAT rules, which trials that install CAT load, or empty if they
		 *   load none
		 * @param hostProject the project of the host session that starts the sessions, whose files no session may
		 *   read except those of its own nested session and the evidence that it reads, or {@code null} to deny no
		 *   project's files
		 * @throws NullPointerException if any argument other than {@code hostProject} is null
		 * @throws IllegalArgumentException if {@code resultsFolder} or {@code hostProject} are not absolute, or
		 *   {@code resultsFolder} is a file system root
		 */
		public Settings(JvmScope scope, Path artifact, Path resultsFolder, HeldOutPaths heldOut, boolean installCat,
			Map<String, String> environment, Path configurationDirectory, HarnessCapacity capacity, Clock clock,
			FileReplacer replacer, Optional<Path> userRules, Path hostProject)
		{
			this(scope, artifact, resultsFolder, heldOut, installCat, environment, configurationDirectory, capacity,
				clock, replacer, userRules, hostProject, AuthenticationOptions.DEFAULT);
		}

		/**
		 * Creates settings that deny no project's files.
		 *
		 * @param scope the process scope borrowed for this adapter
		 * @param artifact the complete harness artifact that the runner validates and installs
		 * @param resultsFolder the absolute directory that holds the session folders of sessions of the development part
		 * @param heldOut lists, when each session starts, the campaigns' held-out directories
			 * @param installCat whether the user's sessions of the harness load CAT from the artifact, so that the files
		 *   that load in production include CAT's rules; trials install CAT only when a trial plugin is CAT
		 * @param environment the host environment that the runner scrubs for the session
		 * @param configurationDirectory the host's harness configuration directory, which holds the login
		 * @param capacity the shared capacity from which every session takes one permit
		 * @param clock the clock for time limits
		 * @param replacer replaces files in the nested session directories
		 * @param userRules the directory of the user's CAT rules, which trials that install CAT load, or empty if they
		 *   load none
		 * @throws NullPointerException if any argument is null
		 * @throws IllegalArgumentException if {@code resultsFolder} is not absolute or is a file system root
		 */
		public Settings(JvmScope scope, Path artifact, Path resultsFolder, HeldOutPaths heldOut, boolean installCat,
			Map<String, String> environment, Path configurationDirectory, HarnessCapacity capacity, Clock clock,
			FileReplacer replacer, Optional<Path> userRules)
		{
			this(scope, artifact, resultsFolder, heldOut, installCat, environment, configurationDirectory, capacity,
				clock, replacer, userRules, null, AuthenticationOptions.DEFAULT);
		}

		/**
		 * Creates settings whose trials load no user rules and that deny no project's files.
		 *
		 * @param scope the process scope borrowed for this adapter
		 * @param artifact the complete harness artifact that the runner validates and installs
		 * @param resultsFolder the absolute directory that holds the session folders of sessions of the development part
		 * @param heldOut lists, when each session starts, the campaigns' held-out directories
			 * @param installCat indicates whether the user's sessions of the harness load CAT from the artifact, so that
		 *   the files that load in production include CAT's rules; trials install CAT only when a trial plugin is CAT
		 * @param environment the host environment that the runner scrubs for the session
		 * @param configurationDirectory the host's harness configuration directory, which holds the login
		 * @param capacity the shared capacity from which every session takes one permit
		 * @param clock the clock for time limits
		 * @param replacer replaces files in the nested session directories
		 * @throws NullPointerException if any argument is null
		 * @throws IllegalArgumentException if {@code resultsFolder} is not absolute or is a file system root
		 */
		public Settings(JvmScope scope, Path artifact, Path resultsFolder, HeldOutPaths heldOut, boolean installCat,
			Map<String, String> environment, Path configurationDirectory, HarnessCapacity capacity, Clock clock,
			FileReplacer replacer)
		{
			this(scope, artifact, resultsFolder, heldOut, installCat, environment, configurationDirectory, capacity,
				clock, replacer, Optional.empty());
		}

		/**
		 * Returns the held-out results folder: the directory beside the results folder that holds the session folders
		 * of sessions of the held-out part. Its name is the results folder's name followed by {@code -held_out}.
		 *
		 * @return the absolute directory
		 */
		public Path heldOutResultsFolder()
		{
			return heldOutResultsFolder(resultsFolder);
		}

		/**
		 * Returns the held-out counterpart of a nested results directory.
		 *
		 * @param resultsFolder the development results directory
		 * @return the sibling that holds held-out results
		 * @throws NullPointerException if {@code resultsFolder} is null
		 */
		public static Path heldOutResultsFolder(Path resultsFolder)
		{
			requireThat(resultsFolder, "resultsFolder").isNotNull();
			return resultsFolder.resolveSibling(resultsFolder.getFileName() + "-held_out");
		}
	}

	/**
	 * Lists the campaigns' held-out directories. Every session of the development part runs with its harness sandbox
	 * denying reads of them.
	 */
	@FunctionalInterface
	public interface HeldOutPaths
	{
		/**
		 * Lists the directories.
		 *
		 * @return the real paths of those that exist when the method is called
		 * @throws IOException if the paths cannot be listed
		 */
		List<Path> list() throws IOException;
	}
}
