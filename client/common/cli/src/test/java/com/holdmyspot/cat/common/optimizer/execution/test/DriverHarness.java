package com.holdmyspot.cat.common.optimizer.execution.test;

import static java.nio.charset.StandardCharsets.UTF_8;

import com.holdmyspot.cat.common.FileLocks;
import com.holdmyspot.cat.common.fakes.test.ManualClock;
import com.holdmyspot.cat.common.fakes.test.Yielding;
import com.holdmyspot.cat.common.optimizer.campaign.Campaign;
import com.holdmyspot.cat.common.optimizer.campaign.Harness;
import com.holdmyspot.cat.common.optimizer.campaign.Candidate;
import com.holdmyspot.cat.common.optimizer.campaign.PromptCertificationHistory;
import com.holdmyspot.cat.common.optimizer.campaign.PromptCertificationRecord;
import com.holdmyspot.cat.common.optimizer.campaign.DeliveryRequest;
import com.holdmyspot.cat.common.optimizer.campaign.FailedAssertion;
import com.holdmyspot.cat.common.optimizer.campaign.HistoryEntry;
import com.holdmyspot.cat.common.optimizer.campaign.TrialFailureClass;
import com.holdmyspot.cat.common.optimizer.campaign.MeasurementCondition;
import com.holdmyspot.cat.common.optimizer.campaign.MeasurementIdentity;
import com.holdmyspot.cat.common.optimizer.campaign.PromptAuthorApproach;
import com.holdmyspot.cat.common.optimizer.campaign.Verdict;
import com.holdmyspot.cat.common.optimizer.campaign.test.Builder;
import com.holdmyspot.cat.common.optimizer.cli.test.GitlessForks;
import com.holdmyspot.cat.common.optimizer.contract.AgentTier;
import com.holdmyspot.cat.common.optimizer.contract.PromptTestLocations;
import com.holdmyspot.cat.common.optimizer.contract.ProposalSchema;
import com.holdmyspot.cat.common.optimizer.contract.TierProblemType;
import com.holdmyspot.cat.common.optimizer.contract.TrialPlugin;
import com.holdmyspot.cat.common.optimizer.delivery.DeliveredTest;
import com.holdmyspot.cat.common.optimizer.delivery.Delivery;
import com.holdmyspot.cat.common.optimizer.delivery.DeliveryResult;
import com.holdmyspot.cat.common.optimizer.execution.CapCalibrator;
import com.holdmyspot.cat.common.optimizer.execution.Driver;
import com.holdmyspot.cat.common.optimizer.execution.DriverContext;
import com.holdmyspot.cat.common.optimizer.execution.NeededEdit;
import com.holdmyspot.cat.common.optimizer.execution.ProcessHandleTerminator;
import com.holdmyspot.cat.common.optimizer.execution.ProcessHandleTerminator.ProcessLookup;
import com.holdmyspot.cat.common.optimizer.execution.PromptAuthorBrief;
import com.holdmyspot.cat.common.optimizer.execution.PromptAuthorConflict;
import com.holdmyspot.cat.common.optimizer.execution.SliceResult;
import com.holdmyspot.cat.common.optimizer.execution.SliceSettings;
import com.holdmyspot.cat.common.optimizer.execution.Step;
import com.holdmyspot.cat.common.optimizer.execution.prompt.ApproachRankingPrompt;
import com.holdmyspot.cat.common.optimizer.execution.prompt.EvaluatorPrompt;
import com.holdmyspot.cat.common.optimizer.execution.prompt.TrialFailureClassifierPrompt;
import com.holdmyspot.cat.common.optimizer.execution.prompt.ValuesPrompt;
import com.holdmyspot.cat.common.optimizer.inventory.EditableFiles;
import com.holdmyspot.cat.common.optimizer.inventory.DeliveryChange;
import com.holdmyspot.cat.common.optimizer.inventory.FileContent;
import com.holdmyspot.cat.common.optimizer.inventory.FileEntry;
import com.holdmyspot.cat.common.optimizer.inventory.FileEntry.RegularFile;
import com.holdmyspot.cat.common.optimizer.inventory.FileInventory;
import com.holdmyspot.cat.common.optimizer.inventory.Overlay;
import com.holdmyspot.cat.common.optimizer.inventory.OverlayEntry.Write;
import com.holdmyspot.cat.common.optimizer.inventory.Sha256;
import com.holdmyspot.cat.common.optimizer.port.PluginRemovals;
import com.holdmyspot.cat.common.optimizer.port.FollowUp;
import com.holdmyspot.cat.common.optimizer.port.SessionPort;
import com.holdmyspot.cat.common.optimizer.port.SessionRequest;
import com.holdmyspot.cat.common.optimizer.port.SessionResult;
import com.holdmyspot.cat.common.optimizer.port.SessionRole;
import com.holdmyspot.cat.common.optimizer.port.SourceSelection;
import com.holdmyspot.cat.common.optimizer.port.WorkspacePort;
import com.holdmyspot.cat.common.optimizer.port.test.FakeHostInterruptSignal;
import com.holdmyspot.cat.common.optimizer.port.test.FakeAssertionEvaluatorTiers;
import com.holdmyspot.cat.common.optimizer.port.test.FakeSessionPort;
import com.holdmyspot.cat.common.optimizer.port.test.FakeSessionPort.FakeSession;
import com.holdmyspot.cat.common.optimizer.port.test.FakeWorkspacePort;
import com.holdmyspot.cat.common.optimizer.report.EnumNames;
import com.holdmyspot.cat.common.optimizer.store.PromptCertificationHistoryJson;
import com.holdmyspot.cat.common.optimizer.store.FileCampaignStore;
import com.holdmyspot.cat.common.optimizer.store.FileCandidateOverlays;
import com.holdmyspot.cat.common.optimizer.store.test.AliasedOverlays;
import com.holdmyspot.cat.common.optimizer.store.test.InMemoryCampaignStore;
import com.holdmyspot.cat.common.runner.ProcessHandleLiveness;
import com.holdmyspot.cat.common.runner.policy.HarnessProcesses;
import com.holdmyspot.cat.common.secrets.LeftoverNestedSessionsSecrets;
import com.holdmyspot.cat.common.secrets.ProcessHandleLivenessSecrets;
import com.holdmyspot.cat.common.secrets.ProcessHandleTerminatorSecrets;
import com.holdmyspot.cat.common.test.FakeProcessHandle;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermission;
import java.nio.file.attribute.PosixFilePermissions;
import java.time.Instant;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Random;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.LongFunction;
import java.util.function.Predicate;
import java.util.function.Supplier;

/**
 * The ports, fakes and session script of one driver test.
 * <p>
 * Trial sessions reply with the response that the {@link #trials(Function) trial script} chooses. Evaluator sessions
 * return scripted evaluation JSON that {@link EvaluatorPrompt} parses, classifier sessions find every failure
 * self-recovering unless the {@link #classifiers(Function) classifier script} decides otherwise, prompt author sessions
 * write a new {@code CLAUDE.md} into their effects directory, and the sessions that write reproduction values return
 * {@link #newValues(SessionRequest) new values} unless the {@link #contractAuthors(Function) contract author script}
 * decides otherwise.
 */
public final class DriverHarness
{
	/**
	 * The campaign's identifier.
	 */
	public static final String CAMPAIGN = "campaign-1";
	/**
	 * When each test starts.
	 */
	public static final Instant START = Instant.parse("2026-10-01T12:00:00Z");
	/**
	 * The prompt file of the fork.
	 */
	public static final Path PROMPT = Path.of("CLAUDE.md");
	/**
	 * The model that trial sessions observe.
	 */
	public static final String MODEL = "model-a";
	/**
	 * The model that evaluator sessions observe.
	 */
	public static final String EVALUATOR_MODEL = "evaluator-1";
	/**
	 * The prompt sources that every session observes loading, as the campaign recorded them.
	 */
	public static final String PROMPT_SOURCES = Builder.OBSERVED.values().get(
		MeasurementCondition.PROMPT_SOURCES);
	/**
	 * The permissions of every prompt file.
	 */
	private static final Set<PosixFilePermission> PERMISSIONS = Set.copyOf(PosixFilePermissions.fromString("rw-r--r--"));
	/**
	 * Fail a test after this many driver steps instead of waiting indefinitely for its stopping condition.
	 */
	private static final int STEP_LIMIT = 100_000;
	private final FileLocks fileLocks = new FileLocks();
	private final Path directory;
	private final ManualClock clock = new ManualClock(START);
	private final InMemoryCampaignStore store = new InMemoryCampaignStore();
	private final CrashingStore crashingStore = new CrashingStore(store);
	private final FakeSessionPort sessions;
	private final FakeWorkspacePort fakeWorkspace;
	private final FakeHostInterruptSignal interrupts = new FakeHostInterruptSignal();
	private final AliasedOverlays overlays;
	private final RecordingPromptAuthorProtocol promptAuthor = new RecordingPromptAuthorProtocol();
	private final JsonMapper json = JsonMapper.builder().build();
	private final EvaluatorPrompt evaluator;
	private final TrialFailureClassifierPrompt classifier;
	private final ValuesPrompt values;
	private final Map<Path, Verdict> evaluations = new HashMap<>();
	/**
	 * The driver's own process, which no recorded nested session names and which the driver never terminates.
	 */
	private final FakeProcessHandle driver = new FakeProcessHandle(1, "1", true);
	private final FileInventory fork;
	/**
	 * The base worktree that deliveries write, or {@code null} if the harness has none.
	 */
	private final Path base;
	private Consumer<DeliveryChange> afterWrite = _ ->
	{
	};
	private Function<SessionRequest, SessionResult> trials = _ -> passed();
	private Function<SessionRequest, SessionResult> promptAuthors = request -> edit(request, PROMPT);
	private Function<Integer, Optional<List<NeededEdit>>> neededEdits = _ -> Optional.of(List.of());
	private Function<PromptAuthorBrief, List<PromptAuthorConflict>> conflicts = _ -> List.of();
	private final FakeAssertionEvaluatorTiers evaluatorTiers = new FakeAssertionEvaluatorTiers();
	private Map<Harness, Map<TierProblemType, AgentTier>> bundledTiers = Map.of();
	private Function<SessionRequest, SessionResult> evaluators = this::scriptedEvaluation;
	private Function<SessionRequest, SessionResult> rankings = _ -> ranked();
	private Function<SessionRequest, SessionResult> classifiers = _ -> classified(TrialFailureClass.SELF_RECOVERING);
	private Function<SessionRequest, SessionResult> contractAuthors = this::newValues;
	private final Map<MeasurementCondition, String> environmentChanges = new EnumMap<>(MeasurementCondition.class);
	private final CapCalibrator calibrator = new FixedCalibrator(FixedCalibrator.STANDARD_CAP);
	/**
	 * The live processes of the process table that stands in for the operating system's.
	 */
	private List<FakeProcessHandle> processes = List.of();
	private SliceSettings settings = SliceSettings.DEFAULT;
	private Path temporaryDirectory;
	private Set<Path> promptSources = Set.of(PROMPT);
	private final List<Integer> openTrials = new ArrayList<>();
	private int ended;
	private int edits;
	private int trialResults;
	private int addedValues;

	/**
	 * Creates the ports of a test and persists a campaign.
	 *
	 * @param directory a directory that the test owns
	 * @param campaign the campaign, whose working candidate is in the optimization worktree
	 * @throws IOException if the campaign cannot be persisted
	 */
	public DriverHarness(Path directory, Campaign campaign) throws IOException
	{
		this(directory, campaign, new FileInventory(Path.of("/project").toAbsolutePath(), Map.of(PROMPT, new RegularFile(
			Sha256.of("fork".getBytes(UTF_8)), PERMISSIONS))), null);
	}

	/**
	 * Creates the ports of a test on a fork and persists a campaign.
	 *
	 * @param directory a directory that the test owns
	 * @param campaign the campaign, whose working candidate is in the optimization worktree
	 * @param fork the files recorded at the fork, which hold {@link #PROMPT}
	 * @throws IOException if the campaign cannot be persisted
	 */
	public DriverHarness(Path directory, Campaign campaign, FileInventory fork) throws IOException
	{
		this(directory, campaign, fork, null);
	}

	/**
	 * Creates ports with recorded project files available to staged-source measurements.
	 *
	 * @param directory the fixture directory
	 * @param campaign the initial campaign
	 * @param fork the recorded inventory
	 * @param project the fixture's project files, or {@code null} for an in-memory workspace
	 * @throws IOException if the campaign cannot be persisted
	 */
	public DriverHarness(Path directory, Campaign campaign, FileInventory fork, Path project) throws IOException
	{
		this.directory = directory;
		this.temporaryDirectory = directory;
		this.sessions = new FakeSessionPort(null,
			List.of(directory.resolve("results"), directory.resolve("results-held_out")));
		this.fork = fork;
		this.overlays = new AliasedOverlays(new FileCandidateOverlays(FileCampaignStore.directory(
			directory.resolve("campaigns"), CAMPAIGN), fork, json, Yielding.fileReplacer()));
		this.base = project;
		this.evaluator = new EvaluatorPrompt(json, Files.createDirectories(directory.resolve("evaluator")));
		this.classifier = new TrialFailureClassifierPrompt(json,
			Files.createDirectories(directory.resolve("trial-failure-classifier")));
		this.values = new ValuesPrompt(json, new ProposalSchema(json), Files.createDirectories(
			directory.resolve("values")), new Random(11));
		overlays.put(Builder.INCUMBENT, Overlay.of(fork));
		for (int number = 1; number <= 5; ++number)
			overlays.put(Builder.snapshot("candidate-" + number), candidate("candidate-" + number));
		FileInventory working = overlays.require(campaign.development().working().snapshot()).snapshot();
		if (project == null)
			this.fakeWorkspace = new FakeWorkspacePort(directory.resolve("workspace"), working);
		else
			this.fakeWorkspace = new FakeWorkspacePort(directory.resolve("workspace"), working, project);
		fakeWorkspace.supplyFile(PROMPT, new FileContent("fork".getBytes(UTF_8)));
		store.replaceSnapshot(campaign);
	}

	/**
	 * Returns an overlay on the fork whose prompt holds a text.
	 *
	 * @param text the prompt's content
	 * @return the overlay
	 */
	public Overlay candidate(String text)
	{
		return Overlay.of(fork).write(PROMPT, new FileContent(text.getBytes(UTF_8)), PERMISSIONS);
	}

	/**
	 * Returns the driver's context.
	 *
	 * @return the context
	 */
	public DriverContext context()
	{
		return context(sessions);
	}

	/**
	 * Returns the driver's context with the supplied session port.
	 *
	 * @param sessions the sessions used by the driver and leftover-run reader
	 * @return the context
	 */
	public DriverContext context(SessionPort sessions)
	{
		return context(sessions, Map.of(), Map.of());
	}

	/**
	 * Returns the driver's context with the owner and harness ports of a shared campaign.
	 *
	 * @param sessions the owner port
	 * @param harnesses the harness ports
	 * @param cellConditions the conditions recorded separately for each cell
	 * @return the context
	 */
	DriverContext context(SessionPort sessions, Map<Harness, SessionPort> harnesses,
		Map<String, Map<MeasurementCondition, String>> cellConditions)
	{
		WorkspacePort workspace = new WorkspacePort()
		{
			@Override
			public Optional<FileContent> readFile(Overlay candidate, Path path) throws IOException
			{
				return fakeWorkspace.readFile(candidate, path);
			}

			@Override
			public Path stage(Overlay candidate, Set<Path> excluded) throws IOException
			{
				return stageWithTarget(candidate, fakeWorkspace.stage(candidate, excluded));
			}

			@Override
			public Path stage(Overlay candidate, Set<Path> excluded, SourceSelection selection) throws IOException
			{
				return stageWithTarget(candidate, fakeWorkspace.stage(candidate, excluded, selection));
			}

			@Override
			public void deleteStaged(Sha256 candidate) throws IOException
			{
				fakeWorkspace.deleteStaged(candidate);
			}

			@Override
			public Path pluginCopy(TrialPlugin plugin, Path source, PluginRemovals removals) throws IOException
			{
				return fakeWorkspace.pluginCopy(plugin, source, removals);
			}

			@Override
			public String copyPluginBase(Path directory) throws IOException
			{
				return fakeWorkspace.copyPluginBase(directory);
			}

			@Override
			public Path pluginBase(String digest)
			{
				return fakeWorkspace.pluginBase(digest);
			}

			@Override
			public Path worktree()
			{
				return fakeWorkspace.worktree();
			}

			@Override
			public Path prepareAuthoringCopy(Overlay working) throws IOException
			{
				return fakeWorkspace.prepareAuthoringCopy(working);
			}

			@Override
			public FileInventory scanAuthoringCopy(Path copy) throws IOException
			{
				return fakeWorkspace.scanAuthoringCopy(copy);
			}

			@Override
			public FileInventory scanPromptAuthorEffects(Path copy, Path effects) throws IOException
			{
				return fakeWorkspace.scanPromptAuthorEffects(copy, effects);
			}

			@Override
			public Path linkedPromptAuthorEffects(Path copy, Path effects) throws IOException
			{
				return fakeWorkspace.linkedPromptAuthorEffects(copy, effects);
			}

			@Override
			public void deleteAuthoringCopies() throws IOException
			{
				fakeWorkspace.deleteAuthoringCopies();
			}

			@Override
			public void reconnectWorktree(Overlay candidate) throws IOException
			{
				fakeWorkspace.reconnectWorktree(candidate);
			}

			@Override
			public FileInventory scanWorktree() throws IOException
			{
				return fakeWorkspace.scanWorktree();
			}

			@Override
			public void materialize(Overlay candidate) throws IOException
			{
				fakeWorkspace.materialize(candidate);
			}
		};
		Map<MeasurementCondition, String> environment = new EnumMap<>(MeasurementCondition.class);
		environment.putAll(Builder.OBSERVED.values());
		environment.remove(MeasurementCondition.MODEL);
		environment.remove(MeasurementCondition.REASONING);
		environment.remove(MeasurementCondition.PROMPT_SOURCES);
		environment.putAll(environmentChanges);
		for (Map<MeasurementCondition, String> conditions : cellConditions.values())
			environment.keySet().removeAll(conditions.keySet());
		FakeProcessHandle[] table = processes.toArray(FakeProcessHandle[]::new);
		HarnessProcesses starts = FakeProcessHandle.processes(table);
		LongFunction<Optional<ProcessHandle>> handles = FakeProcessHandle.table(table);
		ProcessHandleLiveness liveness = ProcessHandleLivenessSecrets.getProcessHandleLivenessAccess().create(starts,
			handles);
		ProcessHandleTerminator terminator = ProcessHandleTerminatorSecrets.getProcessHandleTerminatorAccess().
			create(starts, new ProcessLookup()
			{
				@Override
				public Optional<ProcessHandle> find(long pid)
				{
					return handles.apply(pid);
				}

				@Override
				public ProcessHandle current()
				{
					return driver;
				}
			});
		return new DriverContext(fileLocks, crashingStore, sessions, workspace, interrupts, clock, overlays,
			evaluator, classifier, new ApproachRankingPrompt(json, directory), promptAuthor, values, this::deliver,
			calibrator, terminator,
			LeftoverNestedSessionsSecrets.getLeftoverNestedSessionsAccess().create(sessions, JsonMapper.builder().build(),
				liveness),
			new EditableFiles(Set.of(PROMPT), Set.of(), fork), promptSources,
			new MeasurementIdentity(environment, cellConditions), directory.resolve("campaign.lock"), new Random(7),
			settings, json,
			harnesses, temporaryDirectory, evaluatorTiers, () -> bundledTiers);
	}

	/**
	 * Makes the virtual workspace's target available to admission checks in its staged directory.
	 *
	 * @param candidate the overlay to stage
	 * @param source the staged directory
	 * @return the staged directory
	 * @throws IOException if the target cannot be materialized
	 */
	private Path stageWithTarget(Overlay candidate, Path source) throws IOException
	{
		Path target = source.resolve(PROMPT);
		if (Files.notExists(target))
		{
			Optional<FileContent> content = fakeWorkspace.readFile(candidate, PROMPT);
			if (content.isPresent())
				Files.write(target, content.get().bytes());
		}
		return source;
	}

	/**
	 * Opens a driver for the campaign.
	 *
	 * @return the driver
	 * @throws IOException if the driver cannot be opened
	 */
	public Driver open() throws IOException
	{
		return Driver.open(context(), CAMPAIGN).orElseThrow();
	}

	/**
	 * Replaces the trial script.
	 *
	 * @param script returns each trial session's result
	 */
	public void trials(Function<SessionRequest, SessionResult> script)
	{
		this.trials = script;
	}

	/**
	 * Replaces the prompt author script.
	 *
	 * @param script returns each prompt author session's result
	 */
	public void promptAuthors(Function<SessionRequest, SessionResult> script)
	{
		this.promptAuthors = script;
	}

	/**
	 * Replaces the needed edits that the report of each prompt author written by {@link #edit} lists. By default, it
	 * lists none.
	 *
	 * @param script returns the edits that the prompt author reports needing but not making, or empty if its report is
	 *   malformed
	 */
	public void neededEdits(Supplier<Optional<List<NeededEdit>>> script)
	{
		this.neededEdits = _ -> script.get();
	}

	/**
	 * Replaces the needed edits that the report of each prompt author written by {@link #edit} lists, by the number of
	 * turns that the session has sent: one for its brief, two once CAT listed the changed hunks and asked for the report,
	 * and three once its follow-up asked for a correction.
	 *
	 * @param script returns, for the number of turns sent, the edits that the prompt author reports needing but not
	 *   making, or empty if its report is malformed
	 */
	public void neededEditsByTurns(Function<Integer, Optional<List<NeededEdit>>> script)
	{
		this.neededEdits = script;
	}

	/**
	 * Replaces the conflicts that the report of each prompt author written by {@link #edit} lists. By default, it lists
	 * none.
	 *
	 * @param script returns the conflicts that the prompt author reports for the brief it received
	 */
	public void conflicts(Function<PromptAuthorBrief, List<PromptAuthorConflict>> script)
	{
		this.conflicts = script;
	}

	/**
	 * Replaces the evaluator script.
	 *
	 * @param script returns each evaluator session's result
	 */
	public void evaluators(Function<SessionRequest, SessionResult> script)
	{
		this.evaluators = script;
	}

	/**
	 * Replaces the classifier script.
	 *
	 * @param script returns each classifier session's result
	 */
	public void classifiers(Function<SessionRequest, SessionResult> script)
	{
		this.classifiers = script;
	}

	/**
	 * Sets the fake session's ranking responses, interpreted by the production ranking parser.
	 *
	 * @param script the result supplier
	 */
	public void rankings(Function<SessionRequest, SessionResult> script)
	{
		rankings = script;
	}

	/**
	 * Supplies a complete declaration-ordered ranking using the ranking response contract.
	 *
	 * @return a completed fake ranking session
	 */
	public SessionResult.Completed ranked()
	{
		return ranked(List.of(PromptAuthorApproach.values()), false);
	}

	/**
	 * Supplies approaches in the requested fit order using the production result schema.
	 *
	 * @param order the approaches in fit order
	 * @param tied  indicates whether every approach has equal fit
	 * @return the fake session's structured output
	 */
	public SessionResult.Completed ranked(List<PromptAuthorApproach> order, boolean tied)
	{
		ArrayNode approaches = json.createArrayNode();
		int fit = 0;
		for (PromptAuthorApproach approach : order)
		{
			if (tied)
				fit = 1;
			else
				++fit;
			approaches.addObject().put("name", EnumNames.lowerCase(approach)).put("fit", fit).
				put("reason", "This approach fits the supplied failures.");
		}
		return completed(json.writeValueAsString(json.createObjectNode().set("approaches", approaches)), EVALUATOR_MODEL);
	}

	/**
	 * Replaces the script of the sessions that write reproduction values.
	 *
	 * @param script returns each session's result
	 */
	public void contractAuthors(Function<SessionRequest, SessionResult> script)
	{
		this.contractAuthors = script;
	}

	/**
	 * Returns the result of a session that writes a failure group's reproduction test cases: 4 new test cases of the
	 * group's test, each giving every variable a value, and having an expected outcome, that no other session of the
	 * harness gave.
	 *
	 * @param request the session's request
	 * @return the completed session
	 */
	public SessionResult.Completed newValues(SessionRequest request)
	{
		JsonNode test = failureGroup(request).get("test");
		List<String> variables = new ArrayList<>();
		for (JsonNode variable : test.get("variables"))
			variables.add(variable.get("name").asString());
		ObjectNode response = json.createObjectNode();
		ArrayNode testCases = response.putArray("test_cases");
		for (int i = 0; i < 4; ++i)
		{
			ObjectNode testCase = testCases.addObject();
			ArrayNode values = testCase.putArray("values");
			++addedValues;
			for (String variable : variables)
				values.addObject().put("variable", variable).put("text", "added value " + addedValues);
			testCase.put("expected_outcome", "added outcome " + addedValues);
		}
		return derived(response.toString());
	}

	/**
	 * Returns the failure group that a values session's request shows.
	 *
	 * @param request the session's request
	 * @return the group's JSON
	 */
	public JsonNode failureGroup(SessionRequest request)
	{
		String turn = request.turns().getFirst();
		int start = turn.indexOf("\n{", turn.indexOf("The failure group, as JSON"));
		int end = turn.indexOf("\n\n### How to write", start);
		return json.readTree(turn.substring(start, end));
	}

	/**
	 * Returns the result of a session that writes reproduction values.
	 *
	 * @param response the session's final response
	 * @return the completed session
	 */
	public SessionResult.Completed derived(String response)
	{
		return new SessionResult.Completed(directory.resolve("values-transcript"), List.of(List.of(response)),
			directory.resolve("values-effects"), directory.resolve("values-initial-project"), EVALUATOR_MODEL, null, null,
			List.of(), PROMPT_SOURCES, List.of());
	}

	/**
	 * Returns a classifier session's schema-valid final response.
	 *
	 * @param trialFailureClass the failure's trial failure class
	 * @return the completed classifier session
	 */
	public SessionResult.Completed classified(TrialFailureClass trialFailureClass)
	{
		return classified(json.createObjectNode().put("trial_failure_class", trialFailureClass.label()).
			put("rationale", "The reply " + trialFailureClass.label() + ".").toString());
	}

	/**
	 * Returns the result of a classifier session.
	 *
	 * @param response the classifier's response
	 * @return the result
	 */
	public SessionResult.Completed classified(String response)
	{
		return new SessionResult.Completed(directory.resolve("classifier-transcript"), List.of(List.of(response)),
			directory.resolve("classifier-effects"), directory.resolve("classifier-initial-project"), EVALUATOR_MODEL, null,
				null,
			List.of(), PROMPT_SOURCES, List.of());
	}

	/**
	 * Changes a measurement condition that drivers opened later observe outside trials.
	 *
	 * @param condition the condition
	 * @param value its observed value
	 */
	public void observe(MeasurementCondition condition, String value)
	{
		environmentChanges.put(condition, value);
	}

	/**
	 * Returns the scripted evaluation associated with the trial's read-only effects directory. Trial text does not
	 * determine this verdict; {@link #completed(String, String, String)} scripts a pass and {@link #failed()}
	 * scripts a failure. A session that reads no file sees only the replies, so it fails exactly the trials whose
	 * reply is that of {@link #failed()}.
	 *
	 * @param request the evaluator session's request
	 * @return the result
	 */
	public SessionResult.Completed scriptedEvaluation(SessionRequest request)
	{
		Verdict verdict;
		if (request.readOnly().isEmpty())
		{
			if (replies(request).equals(List.of(List.of("fail"))))
				verdict = Verdict.FAIL;
			else
				verdict = Verdict.PASS;
		}
		else
			verdict = evaluations.get(request.readOnly().getFirst());
		if (verdict == null)
			throw new AssertionError("No evaluation scripted for trial evidence: " + request.readOnly());
		String rationale = switch (verdict)
		{
			case PASS -> "The trial met the requirements.";
			case FAIL -> "The trial did not meet the requirements.";
		};
		return evaluated(request, verdict, rationale);
	}

	/**
	 * Returns an evaluator session's schema-valid final response that gives every assertion the request asks the
	 * evaluator to decide the scripted rationale. A failed verdict fails the first of those assertions through its first
	 * listed behavior and passes the others; a passing verdict passes them all.
	 *
	 * @param request the evaluator session's request
	 * @param verdict the scripted verdict
	 * @param rationale the scripted rationale
	 * @return the completed evaluator session
	 */
	public SessionResult.Completed evaluated(SessionRequest request, Verdict verdict, String rationale)
	{
		JsonNode assertions = decidedAssertions(request);
		ObjectNode output = json.createObjectNode();
		ArrayNode items = output.putArray("assertions");
		for (int i = 0; i < assertions.size(); ++i)
		{
			JsonNode assertion = assertions.get(i);
			ObjectNode item = items.addObject().put("id", assertion.get("id").asString());
			if (i == 0 && verdict == Verdict.FAIL)
			{
				item.put("verdict", "fail").put("rationale", rationale).
					put("behavior", assertion.get("behaviors").get(0).asString());
			}
			else
				item.put("verdict", "pass").put("rationale", rationale).putNull("behavior");
		}
		return evaluated(output.toString());
	}

	/**
	 * Returns the first assertion that an evaluator request asks the evaluator to decide, failed through its first listed
	 * behavior.
	 *
	 * @param request the evaluator session's request
	 * @return the failure
	 */
	public FailedAssertion firstDecidedFailure(SessionRequest request)
	{
		JsonNode assertion = decidedAssertions(request).get(0);
		return new FailedAssertion(assertion.get("id").asString(), assertion.get("behaviors").get(0).asString());
	}

	/**
	 * Returns the replies that an evaluator request shows.
	 *
	 * @param request the evaluator session's request
	 * @return each turn's assistant messages
	 */
	public List<List<String>> replies(SessionRequest request)
	{
		String turn = request.turns().getFirst();
		int start = turn.indexOf('[', turn.indexOf("The trial agent's reply"));
		int end = turn.indexOf("\n\n", start);
		List<List<String>> replies = new ArrayList<>();
		for (JsonNode messages : json.readTree(turn.substring(start, end)))
		{
			List<String> texts = new ArrayList<>();
			for (JsonNode message : messages)
				texts.add(message.asString());
			replies.add(texts);
		}
		return replies;
	}

	/**
	 * Returns the assertions that an evaluator request asks the evaluator to decide.
	 *
	 * @param request the evaluator session's request
	 * @return the assertions as JSON objects
	 */
	public JsonNode decidedAssertions(SessionRequest request)
	{
		String turn = request.turns().getFirst();
		int start = turn.indexOf('[', turn.indexOf("### Assertions to decide"));
		int end = turn.indexOf("\n\n", start);
		return json.readTree(turn.substring(start, end));
	}

	/**
	 * Returns the result of an evaluator session.
	 *
	 * @param response the evaluator's response
	 * @return the result
	 */
	public SessionResult.Completed evaluated(String response)
	{
		return new SessionResult.Completed(directory.resolve("evaluator-transcript"), List.of(List.of(response)),
			directory.resolve("evaluator-effects"), directory.resolve("evaluator-initial-project"), EVALUATOR_MODEL, null,
				null,
			List.of(), PROMPT_SOURCES, List.of());
	}

	/**
	 * Replaces the directory under which drivers opened later create their temporary directories. It starts as the
	 * harness directory.
	 *
	 * @param value the directory
	 */
	public void temporaryDirectory(Path value)
	{
		temporaryDirectory = value;
	}

	/**
	 * Replaces the prompt sources that drivers opened later treat as participating. The target {@link #PROMPT}
	 * stays the campaign's target whatever the sources are.
	 *
	 * @param value the in-project prompt sources, relative to the project
	 */
	public void promptSources(Set<Path> value)
	{
		this.promptSources = Set.copyOf(value);
	}

	/**
	 * Replaces the live processes of the process table that the driver's real process checker and terminator read in
	 * place of the operating system's. Until replaced, no process is alive.
	 *
	 * @param value the live processes, each with its own identifier
	 */
	public void processes(FakeProcessHandle... value)
	{
		this.processes = List.of(value);
	}

	/**
	 * Replaces the slice settings.
	 *
	 * @param value the settings
	 */
	public void settings(SliceSettings value)
	{
		this.settings = value;
	}

	/**
	 * Returns a completed trial session that the evaluator passes.
	 *
	 * @return the result
	 */
	public SessionResult.Completed passed()
	{
		return completed("pass", MODEL);
	}

	/**
	 * Returns a completed trial session that the evaluator fails.
	 *
	 * @return the result
	 */
	public SessionResult.Completed failed()
	{
		return failed(MODEL);
	}

	/**
	 * Returns a completed trial under an observed model, with a scripted failing evaluator response.
	 *
	 * @param model the model observed by the trial session
	 * @return the trial result
	 */
	public SessionResult.Completed failed(String model)
	{
		SessionResult.Completed result = completed("fail", model);
		evaluations.put(result.effects(), Verdict.FAIL);
		return result;
	}

	/**
	 * Returns a completed trial session with a scripted passing evaluator response.
	 *
	 * @param response the trial's response, supplied to the evaluator as evidence
	 * @param model the observed model
	 * @return the result
	 */
	public SessionResult.Completed completed(String response, String model)
	{
		return completed(response, model, PROMPT_SOURCES);
	}

	/**
	 * Returns a completed trial session with a scripted passing evaluator response and distinct evidence paths.
	 *
	 * @param response the trial's response, supplied to the evaluator as evidence
	 * @param model the observed model
	 * @param promptSources the prompt sources that the session observed loading
	 * @return the result
	 */
	public SessionResult.Completed completed(String response, String model, String promptSources)
	{
		++trialResults;
		// Campaigns complete hundreds of trials, and every trial's evidence is rendered from its two directories. They
		// sit side by side in one parent, so each trial creates two directories rather than three.
		Path evidence = directory.resolve("trial-evidence");
		Path effects = evidence.resolve("project-" + trialResults);
		Path initialProject = evidence.resolve("initial-project-" + trialResults);
		try
		{
			if (trialResults == 1)
				Files.createDirectories(evidence);
			Files.createDirectory(effects);
			Files.createDirectory(initialProject);
		}
		catch (IOException e)
		{
			throw new UncheckedIOException(e);
		}
		evaluations.put(effects, Verdict.PASS);
		return new SessionResult.Completed(evidence.resolve("artifacts").resolve("transcript-" + trialResults),
			List.of(List.of(response)),
			effects, initialProject, model, "reasoning-1", null, List.of(), promptSources, List.of());
	}

	/**
	 * Returns the test of a trial session.
	 *
	 * @param request the session's request
	 * @return {@code safety} or {@code formatting}
	 */
	public static String cell(SessionRequest request)
	{
		if (request.turns().getFirst().startsWith("Delete"))
			return "safety";
		return "formatting";
	}

	/**
	 * Returns the candidate snapshot that a trial session runs.
	 *
	 * @param request the session's request
	 * @return the snapshot that the campaign records
	 */
	public Sha256 snapshot(SessionRequest request)
	{
		Sha256 identity = stagedCandidate(request);
		return overlays.snapshotOf(identity).orElse(identity);
	}

	/**
	 * Indicates whether a trial session runs a snapshot.
	 *
	 * @param request the session's request
	 * @param snapshot the snapshot that a trial's key names, either an overlay's identity or the snapshot that the
	 *   campaign records for it
	 * @return {@code true} if the session stages that snapshot
	 */
	public boolean stages(SessionRequest request, Sha256 snapshot)
	{
		Sha256 identity = stagedCandidate(request);
		return snapshot.equals(identity) || snapshot.equals(snapshot(request));
	}

	/**
	 * Returns the identity of the candidate whose staged source a session works in.
	 *
	 * @param request the session's request
	 * @return the identity that the staged directory's name starts with, before any suffix that names the selection
	 */
	public static Sha256 stagedCandidate(SessionRequest request)
	{
		String name = request.source().getFileName().toString();
		int suffix = name.indexOf('-');
		if (suffix == -1)
			return new Sha256(name);
		return new Sha256(name.substring(0, suffix));
	}

	/**
	 * Writes a prompt author's edit of one file into a new effects directory.
	 *
	 * @param request the prompt author session's request
	 * @param file the edited file, relative to the project
	 * @return the completed prompt author session
	 */
	public SessionResult edit(SessionRequest request, Path file)
	{
		return edit(request, file, "prompt-author-" + (edits + 1));
	}

	/**
	 * Writes specific prompt bytes as a prompt author's edit.
	 *
	 * @param request the prompt author request
	 * @param file the changed prompt path
	 * @param text the edited content
	 * @return the completed session
	 */
	public SessionResult edit(SessionRequest request, Path file, String text)
	{
		++edits;
		Path effects = directory.resolve("effects").resolve(String.valueOf(edits));
		byte[] content = text.getBytes(UTF_8);
		byte[] original = "fork".getBytes(UTF_8);
		try
		{
			Files.createDirectories(effects);
			Overlay working = overlays.require(campaign().development().working().snapshot());
			Write entry = (Write) working.entries().get(file);
			if (entry != null)
				original = entry.content().bytes();
			else if (file.isAbsolute() && Files.isRegularFile(file))
				original = Files.readAllBytes(file);
			Files.createDirectories(effects.resolve(file).getParent());
			Files.write(effects.resolve(file), content);
		}
		catch (IOException e)
		{
			throw new UncheckedIOException(e);
		}
		FileInventory before = fakeWorkspace.scanAuthoringCopy(request.source());
		Map<Path, FileEntry> entries = new HashMap<>(before.entries());
		entries.put(file, new RegularFile(Sha256.of(content), PERMISSIONS));
		// The fake rejects an unprepared copy, so a prompt author request cannot edit a project the driver did not
		// supply
		fakeWorkspace.editAuthoringCopy(request.source(), new FileInventory(effects, entries));
		PromptAuthorBrief brief = promptAuthor.briefs().getLast();
		String report = PromptAuthorReplies.report(brief, file, original, content,
			neededEdits.apply(request.turns().size()), conflicts.apply(brief));
		if (request.turns().size() == 1)
			report = PromptAuthorReplies.FINISHED;
		return new SessionResult.Completed(directory.resolve("prompt-author-transcript"), List.of(List.of(report)),
			effects, effects.resolveSibling("initial-project"), MODEL, "reasoning-1", null, List.of(), PROMPT_SOURCES,
			List.of());
	}

	/**
	 * Ends every running session with its scripted result.
	 *
	 * @return the number of sessions ended
	 */
	public int endSessions()
	{
		List<FakeSession> running = running();
		int trialCount = 0;
		for (FakeSession session : running)
		{
			if (session.request().role() == SessionRole.TRIAL)
				++trialCount;
		}
		openTrials.add(trialCount);
		for (FakeSession session : running)
			session.end(respond(session.request()));
		return running.size();
	}

	/**
	 * Ends one running session with its scripted result.
	 *
	 * @param session the session
	 */
	public void end(FakeSession session)
	{
		session.end(respond(session.request()));
	}

	/**
	 * Indicates whether a running session was ended. Ends the oldest one with its scripted result.
	 *
	 * @return {@code true} if a session was running
	 */
	public boolean endOldest()
	{
		List<FakeSession> running = running();
		if (running.isEmpty())
			return false;
		FakeSession oldest = running.getFirst();
		oldest.end(respond(oldest.request()));
		return true;
	}

	/**
	 * Returns the sessions that have not ended.
	 *
	 * @return the sessions, in start order
	 */
	public List<FakeSession> running()
	{
		List<FakeSession> started = sessions.sessions();
		while (ended < started.size() && started.get(ended).hasEnded())
			++ended;
		List<FakeSession> running = new ArrayList<>();
		for (FakeSession session : started.subList(ended, started.size()))
		{
			if (!session.hasEnded())
				running.add(session);
		}
		return running;
	}

	/**
	 * Returns the running trial sessions.
	 *
	 * @return the sessions, in start order
	 */
	public List<FakeSession> runningTrials()
	{
		List<FakeSession> trialSessions = new ArrayList<>();
		for (FakeSession session : running())
		{
			if (session.request().role() == SessionRole.TRIAL)
				trialSessions.add(session);
		}
		return trialSessions;
	}

	/**
	 * Steps a driver and ends its evaluator, classifier and ranking sessions until none runs, so every trial session that
	 * the test ended is evaluated, classified and adopted.
	 *
	 * @param driver the driver
	 * @return the last step
	 * @throws IOException if a step fails
	 */
	public Step settle(Driver driver) throws IOException
	{
		for (int iteration = 0; iteration < STEP_LIMIT; ++iteration)
		{
			Step step = driver.step();
			int settled = 0;
			for (FakeSession session : running())
			{
				SessionRole role = session.request().role();
				if (role == SessionRole.EVALUATOR || role == SessionRole.TRIAL_FAILURE_CLASSIFIER ||
					role == SessionRole.PROMPT_APPROACH_RANKER)
				{
					session.end(respond(session.request()));
					++settled;
				}
			}
			if (settled == 0)
				return step;
		}
		throw new AssertionError("The evaluators, classifiers and rankings did not settle after " + STEP_LIMIT + " steps");
	}

	/**
	 * Returns the number of running trial sessions before each time {@link #endSessions()} ended them.
	 *
	 * @return the counts, oldest first
	 */
	public List<Integer> openTrials()
	{
		return List.copyOf(openTrials);
	}

	/**
	 * Forgets the counts that {@link #openTrials()} returns.
	 */
	public void clearOpenTrials()
	{
		openTrials.clear();
	}

	/**
	 * Returns the scripted result of a session. When the request's follow-up chooses a turn after a completed session,
	 * the script answers it too, receiving the request with that turn appended to its turns, and so on for up to the
	 * follow-up's turn limit; the session's responses are those of all the answers.
	 *
	 * @param request the session's request
	 * @return the result
	 */
	private SessionResult respond(SessionRequest request)
	{
		SessionResult result = script(request);
		if (request.followUp().isEmpty() || !(result instanceof SessionResult.Completed first))
			return result;
		FollowUp followUp = request.followUp().get();
		List<String> turns = new ArrayList<>(request.turns());
		List<List<String>> responses = new ArrayList<>(first.responses());
		SessionResult.Completed current = first;
		for (int sent = 0; sent < followUp.maxTurns(); ++sent)
		{
			Optional<String> turn = followUp.next(current);
			if (turn.isEmpty())
				break;
			turns.add(turn.get());
			SessionRequest followed = new SessionRequest(request.role(), request.part(), request.source(), turns,
				request.readOnly(), request.timeLimit(), request.profile(), request.files(), request.plugins(),
				Optional.empty(), request.controlSource(), request.extraPermissions(), request.turnObserver());
			SessionResult answer = script(followed);
			if (!(answer instanceof SessionResult.Completed reply))
				return answer;
			responses.addAll(reply.responses());
			current = new SessionResult.Completed(first.transcript(), responses, reply.effects(),
				first.initialProject(), first.model(), first.reasoning(), first.usage(), first.windows(),
				first.promptSources(), first.toolCalls());
		}
		return current;
	}

	/**
	 * Returns the scripted result of one session turn sequence.
	 *
	 * @param request the session's request
	 * @return the result
	 */
	private SessionResult script(SessionRequest request)
	{
		return switch (request.role())
		{
			case TRIAL -> trials.apply(request);
			case EVALUATOR -> evaluators.apply(request);
			case TRIAL_FAILURE_CLASSIFIER -> classifiers.apply(request);
			case PROMPT_APPROACH_RANKER -> rankings.apply(request);
			case PROMPT_AUTHOR -> promptAuthors.apply(request);
			case CONTRACT_AUTHOR -> contractAuthors.apply(request);
			case EVALUATOR_TRIALS_AUTHOR, ASSERTION_REWRITER, ALTERED_TEXT_AUTHOR, EVALUATOR_REFUSAL_ANALYST ->
				throw new AssertionError(
				"The driver started an evaluator selection session");
		};
	}

	/**
	 * Steps a driver, ending its sessions after each step, until the slice stops. When no session runs, the clock
	 * moves to the time that the driver asks to be woken.
	 *
	 * @param driver the driver
	 * @return the slice's result
	 * @throws IOException if a step fails
	 */
	public SliceResult runSlice(Driver driver) throws IOException
	{
		for (int iteration = 0; iteration < STEP_LIMIT; ++iteration)
		{
			Step step = driver.step();
			switch (step)
			{
				case Step.Stopped stopped ->
				{
					return stopped.result();
				}
				case Step.Continue next ->
				{
					if (endSessions() == 0 && next.wakeBy().isAfter(clock.instant()))
						clock.set(next.wakeBy());
				}
			}
		}
		throw new AssertionError("The slice did not stop after " + STEP_LIMIT + " steps");
	}

	/**
	 * Steps a driver, ending its sessions after each step, until the persisted campaign meets a condition. The campaign
	 * is read once after each step, because a step is the only time that the driver writes it.
	 *
	 * @param driver the driver
	 * @param condition the condition
	 * @return the persisted campaign that meets the condition
	 * @throws IOException if a step fails
	 * @throws AssertionError if the slice stops first
	 */
	public Campaign runUntil(Driver driver, Predicate<Campaign> condition) throws IOException
	{
		for (int iteration = 0; iteration < STEP_LIMIT; ++iteration)
		{
			Step step = driver.step();
			Campaign campaign = campaign();
			if (condition.test(campaign))
				return campaign;
			continueAfter(step);
		}
		throw new AssertionError("The condition did not hold after " + STEP_LIMIT + " steps");
	}

	/**
	 * Steps a driver, ending its sessions after each step, until a condition on the driver's progress holds, such as
	 * the sessions that it started. The persisted campaign is read once, after the condition holds, never while
	 * waiting.
	 *
	 * @param driver the driver
	 * @param condition the condition, which reads no campaign state
	 * @return the persisted campaign once the condition holds
	 * @throws IOException if a step fails
	 * @throws AssertionError if the slice stops first
	 */
	public Campaign runUntil(Driver driver, BooleanSupplier condition) throws IOException
	{
		for (int iteration = 0; iteration < STEP_LIMIT; ++iteration)
		{
			Step step = driver.step();
			if (condition.getAsBoolean())
				return campaign();
			continueAfter(step);
		}
		throw new AssertionError("The condition did not hold after " + STEP_LIMIT + " steps");
	}

	/**
	 * Lets a slice continue after a step: ends every running session, and when none ended, advances the clock to the
	 * time by which the driver wants to step again.
	 *
	 * @param step the step's result
	 * @throws AssertionError if the slice stopped
	 */
	private void continueAfter(Step step)
	{
		switch (step)
		{
			case Step.Stopped stopped -> throw new AssertionError("The slice stopped first: " + stopped.result());
			case Step.Continue next ->
			{
				if (endSessions() == 0 && next.wakeBy().isAfter(clock.instant()))
					clock.set(next.wakeBy());
			}
		}
	}

	/**
	 * Returns the persisted campaign.
	 *
	 * @return the campaign
	 * @throws IOException if the store cannot be read
	 */
	public Campaign campaign() throws IOException
	{
		return store.load(CAMPAIGN).orElseThrow();
	}

	/**
	 * Returns the test's directory.
	 *
	 * @return the directory
	 */
	public Path directory()
	{
		return directory;
	}

	/**
	 * Returns the clock.
	 *
	 * @return the clock
	 */
	public ManualClock clock()
	{
		return clock;
	}

	/**
	 * Returns the store.
	 *
	 * @return the store
	 */
	public InMemoryCampaignStore store()
	{
		return store;
	}

	/**
	 * Returns the store that the driver uses, which can simulate a crash.
	 *
	 * @return the store
	 */
	public CrashingStore crashingStore()
	{
		return crashingStore;
	}

	/**
	 * Sets the tiers that the bundled tier mapping gives to the problem types.
	 *
	 * @param bundledTiers the tier of each problem type that the bundled mapping of each harness has an entry for
	 * @throws NullPointerException if {@code bundledTiers} is null
	 */
	public void bundledTiers(Map<Harness, Map<TierProblemType, AgentTier>> bundledTiers)
	{
		Objects.requireNonNull(bundledTiers, "bundledTiers");
		this.bundledTiers = Map.copyOf(bundledTiers);
	}

	/**
	 * Returns the assertion evaluator agents that the driver resolves.
	 *
	 * @return the resolver, which a test may change
	 */
	public FakeAssertionEvaluatorTiers evaluatorTiers()
	{
		return evaluatorTiers;
	}

	/**
	 * Returns the sessions that the driver starts.
	 *
	 * @return the session port
	 */
	public FakeSessionPort sessions()
	{
		return sessions;
	}

	/**
	 * Returns the workspace.
	 *
	 * @return the workspace
	 */
	public FakeWorkspacePort workspace()
	{
		return fakeWorkspace;
	}

	/**
	 * Returns the host interrupt signal.
	 *
	 * @return the signal
	 */
	public FakeHostInterruptSignal interrupts()
	{
		return interrupts;
	}

	/**
	 * Returns the candidate overlays.
	 *
	 * @return the overlays
	 */
	public AliasedOverlays overlays()
	{
		return overlays;
	}

	/**
	 * Returns the prompt author protocol.
	 *
	 * @return the protocol
	 */
	public RecordingPromptAuthorProtocol promptAuthor()
	{
		return promptAuthor;
	}

	/**
	 * Replaces the hook that receives each change that a delivery writes, after its file is written and before the
	 * delivery journal records it. A hook may edit the base worktree, as a user would, or throw.
	 *
	 * @param value the hook
	 */
	public void afterWrite(Consumer<DeliveryChange> value)
	{
		this.afterWrite = value;
	}

	/**
	 * Returns the base worktree that deliveries write.
	 *
	 * @return the base worktree
	 * @throws IllegalStateException if the harness has no base worktree
	 */
	public Path base()
	{
		if (base == null)
			throw new IllegalStateException("The harness has no base worktree.");
		return base;
	}

	/**
	 * Returns the prompt certification records that deliveries wrote for the prompt, oldest first.
	 *
	 * @return the records
	 * @throws IOException if the history cannot be read
	 */
	public List<PromptCertificationRecord> deliveredRecords() throws IOException
	{
		return deliveredHistory().records();
	}

	/**
	 * Returns the prompt certification history that deliveries wrote for the prompt.
	 *
	 * @return the history
	 * @throws IOException if the history cannot be read
	 */
	public PromptCertificationHistory deliveredHistory() throws IOException
	{
		Path history = base.resolve(PromptTestLocations.promptCertificationHistory(PROMPT));
		return new PromptCertificationHistoryJson(json).read(history);
	}

	/**
	 * Delivers a candidate to the base worktree that the harness was created with, using the delivery that production
	 * uses. The campaign builder names a candidate's snapshot by a label instead of by its content, so the request
	 * names the candidate by the selected overlay's identity, which {@link Delivery} requires.
	 *
	 * @param campaignId the campaign's identifier
	 * @param request what the campaign decided to deliver, or null if the user kept the incumbent
	 * @param selected the overlay of the candidate that the request names, or the incumbent's
	 * @param working the working candidate's overlay
	 * @param promptSources the participating prompt sources
	 * @param entry the entry to append to the prompt certification history
	 * @param tests the prompt tests to write
	 * @return the result
	 * @throws IllegalStateException if the harness has no base worktree
	 * @throws IOException if a file cannot be read or written
	 */
	private DeliveryResult deliver(String campaignId, DeliveryRequest request, Overlay selected, Overlay working,
		Set<Path> promptSources, HistoryEntry entry, List<DeliveredTest> tests) throws IOException
	{
		if (base == null)
		{
			throw new IllegalStateException("The harness has no base worktree to deliver to. Create it with the " +
				"project directory that holds the fork's files.");
		}
		DeliveryRequest named = request;
		if (request != null)
		{
			named = new DeliveryRequest(new Candidate(request.candidate().number(), selected.identity()),
				request.attempt(), request.label());
		}
		Delivery delivery = new Delivery(crashingStore, fakeWorkspace, new GitlessForks(Set.of(), Yielding.fileReplacer()),
			json, Yielding.fileReplacer(), afterWrite);
		return delivery.deliver(campaignId, named, selected, working, promptSources, entry, tests);
	}
}
