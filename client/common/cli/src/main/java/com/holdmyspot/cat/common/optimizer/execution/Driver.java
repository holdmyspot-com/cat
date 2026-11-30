package com.holdmyspot.cat.common.optimizer.execution;

import java.nio.file.NoSuchFileException;
import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static java.nio.charset.StandardCharsets.UTF_8;

import com.holdmyspot.cat.common.PortablePaths;
import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.optimizer.campaign.Admission;
import com.holdmyspot.cat.common.optimizer.campaign.ApproachOrder;
import com.holdmyspot.cat.common.optimizer.campaign.PromptAuthorApproach;
import com.holdmyspot.cat.common.optimizer.campaign.Applicability;
import com.holdmyspot.cat.common.optimizer.campaign.AssumptionCheck;
import com.holdmyspot.cat.common.optimizer.campaign.Campaign;
import com.holdmyspot.cat.common.optimizer.campaign.PromptAuthorDiagnosis;
import com.holdmyspot.cat.common.optimizer.campaign.PromptSize;
import com.holdmyspot.cat.common.optimizer.campaign.Purpose;
import com.holdmyspot.cat.common.optimizer.campaign.CampaignEvent;
import com.holdmyspot.cat.common.optimizer.campaign.Transitions;
import com.holdmyspot.cat.common.optimizer.campaign.Candidate;
import com.holdmyspot.cat.common.optimizer.campaign.CertificationAttempt;
import com.holdmyspot.cat.common.optimizer.campaign.CertificationRecord;
import com.holdmyspot.cat.common.optimizer.campaign.DeliveryEntry;
import com.holdmyspot.cat.common.optimizer.campaign.CertificationParameters;
import com.holdmyspot.cat.common.optimizer.campaign.Choice;
import com.holdmyspot.cat.common.optimizer.campaign.DeliveryRequest;
import com.holdmyspot.cat.common.optimizer.campaign.Development;
import com.holdmyspot.cat.common.optimizer.campaign.CarriedJudge;
import com.holdmyspot.cat.common.optimizer.campaign.CellTier;
import com.holdmyspot.cat.common.optimizer.campaign.DevelopmentJudge;
import com.holdmyspot.cat.common.optimizer.campaign.ExaminedJudge;
import com.holdmyspot.cat.common.optimizer.campaign.Header;
import com.holdmyspot.cat.common.optimizer.campaign.JudgeBasis;
import com.holdmyspot.cat.common.optimizer.campaign.ShadowResult;
import com.holdmyspot.cat.common.optimizer.campaign.FailedAssertion;
import com.holdmyspot.cat.common.optimizer.campaign.Failure;
import com.holdmyspot.cat.common.optimizer.campaign.FailureKind;
import com.holdmyspot.cat.common.optimizer.campaign.PromptAuthorKind;
import com.holdmyspot.cat.common.optimizer.campaign.TestRevisionRequest;
import com.holdmyspot.cat.common.optimizer.campaign.FailureGroup;
import com.holdmyspot.cat.common.optimizer.campaign.Harness;
import com.holdmyspot.cat.common.optimizer.campaign.HistoryEntry;
import com.holdmyspot.cat.common.optimizer.campaign.Impact;
import com.holdmyspot.cat.common.optimizer.campaign.Lifecycle;
import com.holdmyspot.cat.common.optimizer.campaign.LogicalTrial;
import com.holdmyspot.cat.common.optimizer.campaign.MeasurementCondition;
import com.holdmyspot.cat.common.optimizer.campaign.MeasurementIdentity;
import com.holdmyspot.cat.common.optimizer.campaign.Outcome;
import com.holdmyspot.cat.common.optimizer.campaign.PendingDecision;
import com.holdmyspot.cat.common.optimizer.campaign.CommitGate;
import com.holdmyspot.cat.common.optimizer.campaign.Round;
import com.holdmyspot.cat.common.optimizer.campaign.Scheduler;
import com.holdmyspot.cat.common.optimizer.campaign.TrialAttemptFailure;
import com.holdmyspot.cat.common.optimizer.campaign.TrialFiles;
import com.holdmyspot.cat.common.optimizer.campaign.TrialKey;
import com.holdmyspot.cat.common.optimizer.campaign.TrialState;
import com.holdmyspot.cat.common.optimizer.campaign.Triage;
import com.holdmyspot.cat.common.optimizer.campaign.Verdict;
import com.holdmyspot.cat.common.optimizer.contract.BuiltInToolResult;
import com.holdmyspot.cat.common.optimizer.contract.Cell;
import com.holdmyspot.cat.common.optimizer.contract.DerivedSource;
import com.holdmyspot.cat.common.optimizer.contract.EvidenceScope;
import com.holdmyspot.cat.common.optimizer.contract.TrialPlugin;
import com.holdmyspot.cat.common.optimizer.contract.JudgeProfile;
import com.holdmyspot.cat.common.optimizer.contract.JudgedAssertion;
import com.holdmyspot.cat.common.optimizer.contract.NearMisses;
import com.holdmyspot.cat.common.optimizer.contract.Generator;
import com.holdmyspot.cat.common.optimizer.contract.InvalidProposalException;
import com.holdmyspot.cat.common.optimizer.contract.Requirement;
import com.holdmyspot.cat.common.optimizer.contract.PromptTest;
import com.holdmyspot.cat.common.optimizer.contract.ProposalSchema;
import com.holdmyspot.cat.common.optimizer.contract.PromptTestLocations;
import com.holdmyspot.cat.common.optimizer.contract.DrawnTestCase;
import com.holdmyspot.cat.common.optimizer.contract.TestWorkspace;
import com.holdmyspot.cat.common.optimizer.contract.TrialProfile;
import com.holdmyspot.cat.common.optimizer.contract.UndecidableToolException;
import com.holdmyspot.cat.common.optimizer.contract.WorkspaceFile;
import com.holdmyspot.cat.common.optimizer.evidence.CommandSummary;
import com.holdmyspot.cat.common.optimizer.evidence.EvidenceSection;
import com.holdmyspot.cat.common.optimizer.evidence.SessionEvidence;
import com.holdmyspot.cat.common.optimizer.delivery.DeliveredTest;
import com.holdmyspot.cat.common.optimizer.delivery.DeliveryResult;
import com.holdmyspot.cat.common.optimizer.execution.InFlight.Judging;
import com.holdmyspot.cat.common.optimizer.execution.InFlight.Pending;
import com.holdmyspot.cat.common.optimizer.execution.InFlight.Triaging;
import com.holdmyspot.cat.common.optimizer.execution.SessionEvents.ChecksEnded;
import com.holdmyspot.cat.common.optimizer.execution.SessionEvents.Event;
import com.holdmyspot.cat.common.optimizer.execution.SessionEvents.SessionEnded;
import com.holdmyspot.cat.common.optimizer.execution.prompt.ValuesPrompt;
import com.holdmyspot.cat.common.optimizer.inventory.AttemptReview;
import com.holdmyspot.cat.common.optimizer.inventory.EditableFiles;
import com.holdmyspot.cat.common.optimizer.inventory.BlockedEdit;
import com.holdmyspot.cat.common.optimizer.inventory.FileInventory;
import com.holdmyspot.cat.common.optimizer.inventory.FileContent;
import com.holdmyspot.cat.common.optimizer.inventory.FileDelta;
import com.holdmyspot.cat.common.optimizer.inventory.Hunk;
import com.holdmyspot.cat.common.optimizer.inventory.Hunks;
import com.holdmyspot.cat.common.optimizer.inventory.InventoryDiff;
import com.holdmyspot.cat.common.optimizer.inventory.Overlay;
import com.holdmyspot.cat.common.optimizer.inventory.Sha256;
import com.holdmyspot.cat.common.optimizer.port.HostLogin;
import com.holdmyspot.cat.common.optimizer.port.LoadedSources;
import com.holdmyspot.cat.common.optimizer.port.RateLimitWindow;
import com.holdmyspot.cat.common.optimizer.port.SessionHandle;
import com.holdmyspot.cat.common.optimizer.port.SessionPort;
import com.holdmyspot.cat.common.optimizer.port.SessionRequest;
import com.holdmyspot.cat.common.optimizer.port.SessionResult;
import com.holdmyspot.cat.common.optimizer.port.SessionRole;
import com.holdmyspot.cat.common.optimizer.port.SourceSelection;
import com.holdmyspot.cat.common.optimizer.port.TokenUsage;
import com.holdmyspot.cat.common.optimizer.port.TurnObserver.Progress;
import com.holdmyspot.cat.common.optimizer.port.UnreachableReference;
import com.holdmyspot.cat.common.optimizer.report.CertifiedEnvironment;
import com.holdmyspot.cat.common.optimizer.report.EnumNames;
import com.holdmyspot.cat.common.optimizer.report.ReportEvidence;
import com.holdmyspot.cat.common.optimizer.report.ReportStatus;
import com.holdmyspot.cat.common.optimizer.report.Status;
import com.holdmyspot.cat.common.optimizer.report.StatusReport;
import com.holdmyspot.cat.common.optimizer.statistics.CapCalibrationException;
import com.holdmyspot.cat.common.optimizer.statistics.ErrorBudget;
import com.holdmyspot.cat.common.optimizer.store.TrialRecovery;
import com.holdmyspot.cat.common.optimizer.store.TrialSession;
import com.holdmyspot.cat.common.optimizer.workspace.ControlSource;
import com.holdmyspot.cat.common.optimizer.workspace.LinkReport;
import com.holdmyspot.cat.common.runner.AuthenticationEvidence;
import com.holdmyspot.cat.common.runner.RetainedTrialClaim;
import com.holdmyspot.cat.common.runner.RetainedTrialRequest;
import com.holdmyspot.cat.common.runner.RetainedTrialResponse;
import com.holdmyspot.cat.common.runner.RetainedTrialUnresumableException;
import com.holdmyspot.cat.common.runner.TrialPluginInput;

import java.io.Closeable;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Map.Entry;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletionException;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Advances one campaign during one bounded run, called a slice.
 * <p>
 * {@link #open(DriverContext, String) Opening} a driver takes the campaign's write lock and reconciles what an earlier
 * driver left behind. Each {@link #step()} then consumes the sessions that ended, judges and adopts their outcomes,
 * and starts the work that the campaign admits, in write-ahead order: an assignment is persisted
 * before its session starts, and an outcome before it is adopted. A step never blocks; {@link SliceRunner} waits
 * between steps.
 */
public final class Driver implements AutoCloseable
{
	/**
	 * Count the trial's session as an infrastructure failure after this many failed judge attempts.
	 */
	public static final int JUDGE_ATTEMPTS = 3;
	/**
	 * Count a development failure as blocking after this many failed triage attempts.
	 */
	public static final int TRIAGE_ATTEMPTS = 3;
	/**
	 * Spot-check one in this many development trials of a qualified candidate judge.
	 */
	public static final int SPOT_CHECK_ONE_IN = 10;
	/**
	 * Stop the slice with an infrastructure failure after this many prompt author sessions fail.
	 */
	public static final int PROMPT_AUTHOR_FAILURE_LIMIT = 3;
	/**
	 * Tells the user how to give trials a loaded file that they do not receive.
	 */
	private static final String UNRECEIVED_FILE_ROUTE = "To give trials such a file, run `request-changes` with " +
		"feedback that names it, so that the contract declares it as a referenced file.";
	private static final Duration RETAINED_STATUS_RECHECK = Duration.ofSeconds(1);
	/** The time allowed for an interrupted check to release its process and scratch files. */
	private static final Duration CHECK_CLEANUP_LIMIT = Duration.ofSeconds(10);
	private final DriverContext context;
	private final CampaignLock lock;
	private final String campaignId;
	private final Instant sliceStart;
	private final Instant deadline;
	private final Instant graceEnd;
	/**
	 * How each evaluation harness authenticates, classified when the driver opened.
	 */
	private final Map<Harness, HostLogin> evaluatorLogins;
	/**
	 * The authentication that each evaluation harness's sessions take from the command's source home, read when the
	 * driver opened, for each harness whose port reports one. A resumed campaign may name another source home, so each
	 * trial session's record holds the authentication of the driver that ended it.
	 */
	private final Map<Harness, AuthenticationEvidence> evaluatorAuthentications;
	private final SessionEvents events = new SessionEvents();
	private final Map<Long, InFlight> inFlight = new LinkedHashMap<>();
	private final Map<TrialKey, TrialRecovery> trialRequests;
	private final Map<TrialKey, FailedContinuation> failedContinuations = new HashMap<>();
	private final Map<Harness, Instant> evaluatorHolds = new EnumMap<>(Harness.class);
	private final Set<Harness> refusedHarnesses = EnumSet.noneOf(Harness.class);
	private final Set<TrialKey> heldContinuations = new HashSet<>();
	private final Object trialProgressLock = new Object();
	private final List<Judging> judgingQueue = new ArrayList<>();
	private final List<Triaging> triageQueue = new ArrayList<>();
	private final List<NearMissJob> nearMissQueue = new ArrayList<>();
	/**
	 * The near-miss judging that runs for each prompt test and judge.
	 */
	private final Map<NearMissBatch.Key, NearMissBatch> nearMissBatches = new HashMap<>();
	/**
	 * The prompt tests whose near-miss replies the frozen judge could not label, which this driver does not label
	 * again.
	 */
	private final Set<String> labelingFailed = new HashSet<>();
	/**
	 * Owns the directories that hold the evidence of near-miss replies.
	 */
	private final TemporaryDirectories nearMissDirectories = new TemporaryDirectories();
	private final SliceEvidence evidence = new SliceEvidence();
	/**
	 * The overlay identity of each snapshot that this slice staged.
	 */
	private final Map<Sha256, Sha256> staged = new HashMap<>();
	private Campaign campaign;
	private long nextToken;
	private int promptAuthorFailures;
	private final Map<String, SessionRequest> rankingRequests = new HashMap<>();
	private final Map<String, Integer> rankingFailures = new HashMap<>();
	private boolean interrupted;
	private Instant cancellationEnd;
	private String infrastructureFailure;
	private DeliveryReport delivery;
	private boolean stopped;
	private boolean closed;

	/**
	 * Creates a driver that holds the campaign's lock.
	 *
	 * @param context the driver's context
	 * @param lock the campaign's write lock
	 * @param recovery the reconciled campaign and the launches that the broker still owns
	 * @param sliceStart when the slice started
	 * @param evaluatorLogins how each trial evaluator authenticates
	 * @param evaluatorAuthentications the authentication of each trial evaluator whose port reports one
	 */
	private Driver(DriverContext context, CampaignLock lock, Reconciler.Recovery recovery, Instant sliceStart,
		Map<Harness, HostLogin> evaluatorLogins, Map<Harness, AuthenticationEvidence> evaluatorAuthentications)
	{
		this.context = context;
		this.lock = lock;
		this.campaign = recovery.campaign();
		this.campaignId = campaign.header().id();
		this.trialRequests = new LinkedHashMap<>(recovery.requests());
		this.sliceStart = sliceStart;
		this.deadline = context.settings().deadline(sliceStart);
		this.graceEnd = context.settings().graceEnd(sliceStart);
		this.evaluatorLogins = Map.copyOf(evaluatorLogins);
		this.evaluatorAuthentications = Map.copyOf(evaluatorAuthentications);
	}

	/**
	 * Takes a campaign's write lock and reconciles the campaign.
	 *
	 * @param context the driver's context
	 * @param campaignId the campaign's identifier
	 * @return the driver, or empty if another driver holds the campaign's lock
	 * @throws NullPointerException if any of the arguments are null
	 * @throws IllegalArgumentException if {@code campaignId} is blank or the store holds no campaign with that
	 *   identifier
	 * @throws IOException if the store, the lock file, the worktree or the nested session records cannot be read or
	 *   written, or the harness's credential file exists but cannot be read
	 */
	public static Optional<Driver> open(DriverContext context, String campaignId) throws IOException
	{
		requireThat(context, "context").isNotNull();
		requireThat(campaignId, "campaignId").isNotBlank();
		Optional<CampaignLock> lock = CampaignLock.tryAcquire(context.fileLocks(), context.lockFile());
		if (lock.isEmpty())
			return Optional.empty();
		return Optional.of(open(context, campaignId, lock.get()));
	}

	/**
	 * Reconciles a campaign under a write lock that the caller has taken.
	 * <p>
	 * Takes ownership of the lock, releasing it if the driver cannot be created.
	 *
	 * @param context the driver's context
	 * @param campaignId the campaign's identifier
	 * @param lock the campaign's write lock
	 * @return the driver
	 * @throws IllegalArgumentException if the store holds no campaign with that identifier
	 * @throws IOException if the store, the worktree or the nested session records cannot be read or written, or the
	 *   harness's credential file exists but cannot be read
	 */
	public static Driver open(DriverContext context, String campaignId, CampaignLock lock) throws IOException
	{
		return open(context, campaignId, lock, null);
	}

	/**
	 * Reconciles a campaign under a write lock that the caller has taken, in a slice that began earlier than the
	 * driver: the caller's command spent part of the slice's budget before it opened the driver.
	 * <p>
	 * Takes ownership of the lock, releasing it if the driver cannot be created.
	 *
	 * @param context the driver's context
	 * @param campaignId the campaign's identifier
	 * @param lock the campaign's write lock
	 * @param sliceStart when the slice began, or {@code null} if it begins now
	 * @return the driver
	 * @throws IllegalArgumentException if the store holds no campaign with that identifier
	 * @throws IOException if the store, the worktree or the nested session records cannot be read or written, or the
	 *   harness's credential file exists but cannot be read
	 */
	public static Driver open(DriverContext context, String campaignId, CampaignLock lock, Instant sliceStart)
		throws IOException
	{
		return open(context, campaignId, lock, sliceStart, true);
	}

	/**
	 * Reconciles the campaign and applies user events without starting a slice or resolving evaluator logins.
	 * Takes ownership of the lock and releases it when done or on failure.
	 *
	 * @param context the driver's context with the campaign's stored measurement conditions
	 * @param campaignId the campaign's identifier
	 * @param lock the campaign's write lock
	 * @param events the events to apply in order
	 * @throws IllegalArgumentException if the campaign does not exist or an event is not accepted
	 * @throws IllegalStateException if the campaign's state does not permit an event
	 * @throws IOException if the store, worktree or nested session records cannot be read or written
	 */
	public static void applyEvents(DriverContext context, String campaignId, CampaignLock lock,
		List<CampaignEvent> events) throws IOException
	{
		try (Driver driver = open(context, campaignId, lock, null, false))
		{
			for (CampaignEvent event : events)
				driver.apply(event);
		}
	}

	/**
	 * Reconciles the campaign under the lock and prepares the driver for the requested operation.
	 *
	 * @param context the driver's context
	 * @param campaignId the campaign's identifier
	 * @param lock the campaign's write lock, released if opening fails
	 * @param sliceStart when the slice began, or {@code null} if it begins now
	 * @param runningSlice whether to resolve the selected evaluator logins for trial launches
	 * @return the reconciled driver
	 * @throws IOException if the campaign cannot be reconciled or a required evaluator login cannot be read
	 */
	private static Driver open(DriverContext context, String campaignId, CampaignLock lock, Instant sliceStart,
		boolean runningSlice) throws IOException
	{
		try
		{
			Instant now = context.clock().instant();
			Campaign campaign = load(context, campaignId);
			Map<Harness, HostLogin> logins = Map.of();
			Map<Harness, AuthenticationEvidence> authentications = Map.of();
			if (runningSlice)
			{
				Map<Harness, SessionPort> ports = evaluatorPorts(context, campaign.header());
				logins = evaluatorLogins(ports);
				authentications = evaluatorAuthentications(ports);
			}
			Reconciler.Recovery recovery = Reconciler.reconcile(context, campaign, now);
			Instant began = now;
			if (sliceStart != null)
				began = sliceStart;
			return new Driver(context, lock, recovery, began, logins, authentications);
		}
		catch (IOException | RuntimeException e)
		{
			try (lock)
			{
				throw e;
			}
		}
	}

	/**
	 * Returns the ports of the trial evaluators that the campaign selected.
	 *
	 * @param context the driver's context with the evaluator ports
	 * @param header the campaign's header with the selected evaluators
	 * @return the port of each selected evaluator
	 * @throws IOException if the ports do not match the selection
	 */
	private static Map<Harness, SessionPort> evaluatorPorts(DriverContext context, Header header) throws IOException
	{
		Map<Harness, SessionPort> ports = context.evaluationSessions();
		if (ports.isEmpty())
			ports = Map.of(header.harness(), context.sessions());
		if (!header.evaluationHarnesses().equals(ports.keySet()))
			throw new IOException("Evaluator session ports do not match the campaign's evaluation harnesses");
		return ports;
	}

	/**
	 * Looks up the login types of trial evaluators.
	 *
	 * @param ports the port of each evaluator
	 * @return the login type for each evaluator
	 * @throws IOException if a required login file cannot be read
	 */
	private static Map<Harness, HostLogin> evaluatorLogins(Map<Harness, SessionPort> ports) throws IOException
	{
		Map<Harness, HostLogin> logins = new EnumMap<>(Harness.class);
		for (Map.Entry<Harness, SessionPort> port : ports.entrySet())
			logins.put(port.getKey(), port.getValue().hostLogin());
		return logins;
	}

	/**
	 * Looks up the authentication that the sessions of trial evaluators take from the command's source home.
	 *
	 * @param ports the port of each evaluator
	 * @return the authentication of each evaluator whose port reports one
	 * @throws IOException if a source home refuses the sessions' launches or cannot be read
	 */
	private static Map<Harness, AuthenticationEvidence> evaluatorAuthentications(Map<Harness, SessionPort> ports)
		throws IOException
	{
		Map<Harness, AuthenticationEvidence> authentications = new EnumMap<>(Harness.class);
		for (Map.Entry<Harness, SessionPort> port : ports.entrySet())
			port.getValue().authentication().ifPresent(evidence -> authentications.put(port.getKey(), evidence));
		return authentications;
	}

	/**
	 * Returns the result of a slice that could not take the campaign's lock: the persisted campaign, reported as
	 * {@link Status#BUSY busy}. Nothing is written.
	 *
	 * @param context the driver's context
	 * @param campaignId the campaign's identifier
	 * @return the result
	 * @throws NullPointerException if any of the arguments are null
	 * @throws IllegalArgumentException if {@code campaignId} is blank or the store holds no campaign with that
	 *   identifier
	 * @throws IOException if the store cannot be read
	 */
	public static SliceResult busy(DriverContext context, String campaignId) throws IOException
	{
		requireThat(context, "context").isNotNull();
		requireThat(campaignId, "campaignId").isNotBlank();
		Instant sharedHoldUntil = context.sessions().sharedHoldUntil(context.clock().instant()).orElse(null);
		StatusReport report = StatusReport.of(load(context, campaignId),
			ReportEvidence.NONE.withSharedHoldUntil(sharedHoldUntil));
		return new SliceResult(SliceReports.awaiting(report, new ReportStatus.Active(Status.BUSY), report.pending()),
			null);
	}

	/**
	 * Loads a campaign.
	 *
	 * @param context the driver's context
	 * @param campaignId the campaign's identifier
	 * @return the campaign
	 * @throws IllegalArgumentException if the store holds no campaign with the identifier
	 * @throws IOException if the store cannot be read
	 */
	private static Campaign load(DriverContext context, String campaignId) throws IOException
	{
		Optional<Campaign> campaign = context.store().load(campaignId);
		if (campaign.isEmpty())
			throw new IllegalArgumentException("No campaign has the identifier " + campaignId);
		return campaign.get();
	}

	/**
	 * Applies a user's command or a test revision event and persists the result.
	 * Resuming after an unowned change restores the working candidate in the optimization worktree, so the change is
	 * never incorporated.
	 *
	 * @param event a {@link CampaignEvent.Confirm}, {@link CampaignEvent.ExtendFork}, {@link CampaignEvent.Revise},
	 *   {@link CampaignEvent.AwaitRevision}, {@link CampaignEvent.Choose},
	 *   {@link CampaignEvent.ResolveConflict}, {@link CampaignEvent.Cancel}, {@link CampaignEvent.Close},
	 *   {@link CampaignEvent.ReportUnavailable}, {@link CampaignEvent.RequestTestRevision},
	 *   {@link CampaignEvent.ReviseTests}, {@link CampaignEvent.ReportTestSound} or
	 *   {@link CampaignEvent.BlockTestRevision}
	 * @throws NullPointerException if {@code event} is null
	 * @throws IllegalArgumentException if the event is neither a user's command nor a test revision event, or
	 *   names a choice, trial or attempt that the campaign does not offer
	 * @throws IllegalStateException if the driver is closed, or the campaign's state does not permit the event
	 * @throws IOException if the store or the worktree cannot be written
	 */
	public void apply(CampaignEvent event) throws IOException
	{
		requireThat(event, "event").isNotNull();
		requireOpen();
		switch (event)
		{
			// A user's command
			case CampaignEvent.Confirm _, CampaignEvent.ExtendFork _, CampaignEvent.Revise _,
				CampaignEvent.AwaitRevision _, CampaignEvent.Choose _,
				CampaignEvent.ResolveConflict _, CampaignEvent.Cancel _, CampaignEvent.Close _,
				CampaignEvent.ReportUnavailable _, CampaignEvent.PilotFailed _,
				// The run command records test revision requests and results before the slice starts
				CampaignEvent.RequestTestRevision _, CampaignEvent.ReviseTests _, CampaignEvent.ReportTestSound _,
				CampaignEvent.BlockTestRevision _ ->
			{
			}
			default -> throw new IllegalArgumentException("Only the driver applies " + event);
		}
		Campaign before = campaign;
		Campaign after = Transitions.apply(before, event);
		if (event instanceof CampaignEvent.Choose choose && choose.choice() == Choice.RESUME &&
			before.pending() instanceof PendingDecision.UnownedChange && after.lifecycle() == Lifecycle.ACTIVE)
		{
			context.workspace().materialize(context.overlays().require(after.development().working().snapshot()));
		}
		campaign = after;
		context.store().replaceSnapshot(campaign);
	}

	/**
	 * Advances the campaign without blocking. A step consumes the sessions that ended, stops the slice on a host
	 * interrupt or at the end of the grace period, starts pending triages and judges, and before the slice's deadline
	 * starts the session that writes reproduction values after a failed certification attempt, commits, starts a prompt
	 * author session and admits trials. Work whose logical trial the campaign discarded ends without an outcome.
	 *
	 * @return what follows
	 * @throws IllegalStateException if the driver is closed
	 * @throws IOException if the store, the workspace or a session cannot be read or written
	 */
	public Step step() throws IOException
	{
		requireOpen();
		if (stopped)
			return new Step.Stopped(result());
		Instant now = context.clock().instant();
		for (Event event : events.drain())
			handle(event, now);
		discardRemovedTrials(now);
		if (!context.settings().background() && context.interrupts().isInterruptedAfter(sliceStart))
		{
			interrupted = true;
			cancel("The host interrupted the run", now);
			return stop();
		}
		if (context.settings().background())
		{
			if (cancellationEnd == null && BackgroundDriver.stopRequested(context.lockFile(), context.json()))
				cancellationEnd = now.plus(context.settings().grace());
			if (cancellationEnd != null && (isDrained() || !now.isBefore(cancellationEnd)))
			{
				cancel("The user cancelled the background driver", now);
				if (campaign.lifecycle() == Lifecycle.ACTIVE)
					apply(new CampaignEvent.Cancel());
				return stop();
			}
		}
		if (!now.isBefore(graceEnd))
		{
			cancel("The slice's grace period ended before the session did", now);
			return stop();
		}
		if (infrastructureFailure != null)
		{
			cancel(infrastructureFailure, now);
			return stop();
		}
		if (!isDrained() && isPending(PendingDecision.MeasurementChanged.class))
			cancel("The measurement conditions changed", now);

		refreshEvaluatorHolds(now);
		boolean started = startTriages(now);
		started |= startJudges(now);
		discardRemovedTrials(now);
		boolean canResume = cancellationEnd == null && now.isBefore(deadline) && isAdmissible() &&
			campaign.throttle().allowsAdmission(now);
		started |= recoverTrials(now, canResume);
		if (infrastructureFailure != null)
		{
			cancel(infrastructureFailure, now);
			return stop();
		}
		if (cancellationEnd == null && now.isBefore(deadline))
		{
			started |= advanceMinimality();
			started |= startValues(now);
			started |= commitIfDue();
			started |= startPromptAuthor(now);
			started |= startNearMisses(now);
			started |= admit(now);
		}
		Instant holdUntil = nextHoldEnd(now);
		boolean canWaitForHold = holdUntil.isAfter(now) && holdUntil.isBefore(deadline);
		if (!refusedHarnesses.isEmpty() && cancellationEnd == null && !started && inFlight.isEmpty() &&
			failedContinuations.isEmpty() && !canWaitForHold && (isAdmissible() || !isDrained()))
		{
			String harnesses = refusedHarnesses.stream().map(Harness::commandName).collect(Collectors.joining(", "));
			infrastructureFailure = "The provider refused " + harnesses + " requests after a 30-minute hold";
			cancel(infrastructureFailure, now);
			return stop();
		}
		if (!isDrained() || !failedContinuations.isEmpty())
			return new Step.Continue(nextWake(now));
		if (deliver())
			return stop();
		if (started)
			return new Step.Continue(now);
		if (isAdmissible() && canWaitForHold)
			return new Step.Continue(holdUntil);
		return stop();
	}

	/**
	 * Indicates whether a session completion is waiting before the timeout elapses. Waits for a completion if none
	 * is available.
	 *
	 * @param timeout the longest time to wait
	 * @return {@code true} if a session ended
	 * @throws NullPointerException if {@code timeout} is null
	 * @throws InterruptedException if the thread is interrupted while waiting
	 */
	public boolean awaitEvent(Duration timeout) throws InterruptedException
	{
		requireThat(timeout, "timeout").isNotNull();
		return events.await(timeout);
	}

	/**
	 * Cancels the sessions that still run, so that their trials rerun later as the same logical trials, persists the
	 * campaign and releases its lock.
	 *
	 * @throws IOException if a session cannot be interrupted, or the store or the lock cannot be written
	 */
	@Override
	public void close() throws IOException
	{
		synchronized (trialProgressLock)
		{
			if (closed)
				return;
			closed = true;
		}
		try (lock; nearMissDirectories)
		{
			if (!isDrained())
				cancel("The driver closed before the session ended", context.clock().instant());
		}
	}

	/**
	 * Requires the driver to be open.
	 *
	 * @throws IllegalStateException if the driver is closed
	 */
	private void requireOpen()
	{
		if (closed)
			throw new IllegalStateException("The driver is closed");
	}

	/**
	 * Indicates whether no session runs and no completed trial waits for its judge or triage.
	 *
	 * @return {@code true} if nothing is in flight
	 */
	private boolean isDrained()
	{
		return inFlight.isEmpty() && judgingQueue.isEmpty() && triageQueue.isEmpty();
	}

	/**
	 * Indicates whether the campaign waits for a decision of a kind.
	 *
	 * @param type the kind of decision
	 * @return {@code true} if a decision of that kind is pending
	 */
	private boolean isPending(Class<? extends PendingDecision> type)
	{
		for (PendingDecision decision : campaign.pendingDecisions())
		{
			if (type.isInstance(decision))
				return true;
		}
		return false;
	}

	/**
	 * Indicates whether the campaign may start new work: it is active, confirmed, and waits for no decision, contract
	 * revision or test revision.
	 *
	 * @return {@code true} if new work may start
	 */
	private boolean isAdmissible()
	{
		return campaign.lifecycle() == Lifecycle.ACTIVE && campaign.isConfirmed() && campaign.pending() == null &&
			!campaign.revisionRequested() && !campaign.awaitsTestRevision();
	}

	/**
	 * Returns the time by which the driver must step again while sessions run: the slice's deadline, then the end of
	 * its grace period, an earlier end of a throttle hold, or the next check for a failed continuation's slot.
	 *
	 * @param now the current time
	 * @return the time
	 */
	private Instant nextWake(Instant now)
	{
		Instant wake = graceEnd;
		if (now.isBefore(deadline))
			wake = deadline;
		Instant holdUntil = nextHoldEnd(now);
		if (holdUntil.isAfter(now) && holdUntil.isBefore(wake))
			wake = holdUntil;
		if (!failedContinuations.isEmpty())
		{
			Instant recheck = now.plus(RETAINED_STATUS_RECHECK);
			if (recheck.isBefore(wake))
				wake = recheck;
		}
		return wake;
	}

	/**
	 * Returns when the driver should next recheck admissions currently held.
	 *
	 * @param now the time of this step
	 * @return the earliest active hold's end, or now if no hold is active
	 */
	private Instant nextHoldEnd(Instant now)
	{
		Instant global = campaign.throttle().holdUntil();
		if (global.isAfter(now))
			return global;
		return evaluatorHolds.values().stream().filter(end -> end.isAfter(now)).min(Instant::compareTo).orElse(now);
	}

	/**
	 * Reads active holds from the evaluator capacity ledgers and the owner's ledger for campaign support sessions.
	 *
	 * @param now the time of this step
	 * @throws IOException if a capacity ledger cannot be read
	 */
	private void refreshEvaluatorHolds(Instant now) throws IOException
	{
		Map<Harness, SessionPort> evaluators = context.evaluationSessions();
		if (evaluators.isEmpty())
			return;
		evaluatorHolds.clear();
		for (Map.Entry<Harness, SessionPort> evaluator : evaluators.entrySet())
		{
			if (!refusedHarnesses.contains(evaluator.getKey()))
			{
				evaluator.getValue().sharedHoldUntil(now).
					ifPresent(until -> evaluatorHolds.put(evaluator.getKey(), until));
			}
		}
		Harness owner = campaign.header().harness();
		if (!evaluators.containsKey(owner) && !refusedHarnesses.contains(owner))
			context.sessions().sharedHoldUntil(now).ifPresent(until -> evaluatorHolds.put(owner, until));
	}

	/**
	 * Returns whether the campaign can start a support session through the owner.
	 *
	 * @param now the time of this step
	 * @return whether the campaign throttle and owner ledger permit a start
	 */
	private boolean ownerAllowsAdmission(Instant now)
	{
		return campaign.throttle().allowsAdmission(now) && harnessAllowsAdmission(campaign.header().harness());
	}

	/**
	 * Returns whether the assigned evaluator can start a trial of a cell.
	 *
	 * @param cellId the cell identifier
	 * @return whether the assigned evaluator admits sessions
	 */
	private boolean evaluatorAllowsAdmission(String cellId)
	{
		return harnessAllowsAdmission(evaluatorOf(cellId));
	}

	/**
	 * Returns whether the harness is available to start a session in this slice.
	 *
	 * @param harness the harness that would start the session
	 * @return whether it has no active hold and has not refused requests after its longest hold
	 */
	private boolean harnessAllowsAdmission(Harness harness)
	{
		return !evaluatorHolds.containsKey(harness) && !refusedHarnesses.contains(harness);
	}

	/**
	 * Returns the number of nested sessions that may start now.
	 *
	 * @return the free capacity under the campaign's ceiling
	 */
	private int freeCapacity()
	{
		return campaign.ceiling() - inFlight.size();
	}

	/**
	 * Applies an event that the driver observed and persists the result.
	 *
	 * @param event the event
	 * @throws IOException if the store cannot be written
	 */
	private void record(CampaignEvent event) throws IOException
	{
		campaign = Transitions.apply(campaign, event);
		context.store().replaceSnapshot(campaign);
	}

	/**
	 * Finds a trial with the given key in the campaign's persisted queue if its state is running.
	 *
	 * @param key the trial's key
	 * @return the trial, or empty if no running trial has the key
	 */
	private Optional<LogicalTrial> findRunningTrial(TrialKey key)
	{
		return Reconciler.find(campaign, key).filter(trial -> trial.state() == TrialState.RUNNING);
	}

	/**
	 * Records that a running trial's session ended without an outcome. The trial returns to the queue.
	 *
	 * @param key the trial's key
	 * @param failure the kind of failure
	 * @param detail what happened
	 * @param now the current time
	 * @throws IOException if the store cannot be written
	 */
	private void fail(TrialKey key, TrialAttemptFailure failure, String detail, Instant now) throws IOException
	{
		if (findRunningTrial(key).isPresent())
			record(new CampaignEvent.Fail(key, failure, detail, now));
	}

	/**
	 * Consumes the end of a session or check evaluation.
	 *
	 * @param event the event
	 * @param now the current time
	 * @throws IOException if the store, the workspace or a session cannot be read or written
	 */
	private void handle(Event event, Instant now) throws IOException
	{
		InFlight work = inFlight.remove(event.token());
		// A cancelled operation's late result is ignored.
		if (work == null)
			return;
		switch (event)
		{
			case ChecksEnded ended -> checksEnded((InFlight.Checks) work, ended, now);
			case SessionEnded ended -> sessionEnded((InFlight.Session) work, ended, now);
		}
	}

	/**
	 * Records a nested session's usage and dispatches its result to the corresponding campaign operation.
	 *
	 * @param session the completed session
	 * @param event the session's result or failure
	 * @param now the current time
	 * @throws IOException if campaign state or session evidence cannot be read or written
	 */
	private void sessionEnded(InFlight.Session session, SessionEnded event, Instant now) throws IOException
	{
		SessionResult result = event.result();
		observeUsage(session, result);

		if (context.evaluationSessions().isEmpty())
		{
			if (result != null && !result.windows().isEmpty())
				record(new CampaignEvent.ObserveRateLimit(result.windows(), now));
			holdAdmissions(result);
		}
		else if (result instanceof SessionResult.Refused refused && refused.afterLongestHold())
		{
			Harness harness = campaign.header().harness();
			if (session instanceof InFlight.Trial trial)
				harness = evaluatorOf(trial.key().cell());
			refusedHarnesses.add(harness);
		}
		// Every later session is refused the same way until the user acts, so the slice stops with the refusal
		if (result instanceof SessionResult.LaunchRefused refused && infrastructureFailure == null)
			infrastructureFailure = refused.reason();
		switch (session)
		{
			case InFlight.Trial trial -> trialEnded(trial, result, event.failure(), now);
			case InFlight.Judge judge -> judgeEnded(judge.judging(), result, event.failure(), now);
			case InFlight.Triage triage -> triageEnded(triage.triaging(), result, event.failure());
			case InFlight.NearMiss nearMiss -> nearMissEnded(nearMiss.job(), result);
			case InFlight.Ranking ranking -> rankingEnded(ranking, result, event.failure());
			case InFlight.PromptAuthor promptAuthor -> promptAuthorEnded(promptAuthor, result, event.failure());
			case InFlight.Values values -> valuesEnded(values, result, event.failure());
		}
	}

	/**
	 * Holds admissions until the harness's shared hold ends after the provider rejected or refused a session. A refusal
	 * that followed a 30-minute hold stops the slice.
	 *
	 * @param result the session's result, or {@code null} if it failed with an exception
	 * @throws IOException if the store cannot be written
	 */
	private void holdAdmissions(SessionResult result) throws IOException
	{
		switch (result)
		{
			case null ->
			{
			}
			case SessionResult.Completed _, SessionResult.Interrupted _, SessionResult.LaunchRefused _,
				SessionResult.Failed _ ->
			{
			}
			case SessionResult.RateLimited limited ->
				record(new CampaignEvent.HoldAdmissions(limited.hold().endsAt(), limited.hold().backoffs()));
			case SessionResult.Refused refused ->
			{
				record(new CampaignEvent.HoldAdmissions(refused.hold().endsAt(), refused.hold().backoffs()));
				if (refused.afterLongestHold() && infrastructureFailure == null)
				{
					infrastructureFailure = "The provider refused " + campaign.header().harness().commandName() +
						" requests after a 30-minute hold";
				}
			}
		}
	}

	/**
	 * Persists reported counts in the campaign's evidence before a finished session's output is validated or adopted.
	 *
	 * @param session the finished session
	 * @param result the session's result, or {@code null} if it failed with an exception
	 * @throws IOException if campaign evidence cannot be written
	 */
	private void observeUsage(InFlight.Session session, SessionResult result) throws IOException
	{
		if (!(result instanceof SessionResult.Completed completed) || completed.usage() == null)
			return;
		SessionRole role = switch (session)
		{
			case InFlight.Trial _ -> SessionRole.TRIAL;
			case InFlight.Judge _, InFlight.NearMiss _ -> SessionRole.JUDGE;
			case InFlight.Triage _ -> SessionRole.TRIAGE;
			case InFlight.Ranking _ -> SessionRole.APPROACH_RANKER;
			case InFlight.PromptAuthor _ -> SessionRole.PROMPT_AUTHOR;
			case InFlight.Values _ -> SessionRole.CONTRACT_AUTHOR;
		};

		record(new CampaignEvent.ObserveTokenUsage(role, completed.usage()));
	}

	/**
	 * Appends the record of an ended trial session to its trial's record before the session's output is validated or
	 * adopted. The record holds the throttle state after the session's reported rate-limit windows were applied, and
	 * how the shell commands of a completed session ran, which the campaign also counts by purpose.
	 *
	 * @param trial the session
	 * @param result the session's result, or {@code null} if the session failed with an exception
	 * @param now the current time
	 * @throws IOException if the trial record or the campaign cannot be written
	 */
	private void recordTrialSession(InFlight.Trial trial, SessionResult result, Instant now) throws IOException
	{
		List<RateLimitWindow> windows = List.of();
		if (result != null)
			windows = result.windows();
		TokenUsage usage = null;
		CommandSummary commands = CommandSummary.UNKNOWN;
		if (result instanceof SessionResult.Completed completed)
		{
			usage = completed.usage();
			commands = trialPort(trial.key().cell()).readEvidence(completed.transcript()).commands();
		}
		Harness evaluator = evaluatorOf(trial.key().cell());
		HostLogin login = evaluatorLogins.get(evaluator);
		AuthenticationEvidence authentication = evaluatorAuthentications.get(evaluator);
		context.store().writeTrialSession(campaignId, trial.key(), new TrialSession(trial.startedAt(), now,
			trial.concurrency(), campaign.throttle(), windows, login, usage, commands, authentication));
		if (result instanceof SessionResult.Completed)
			record(new CampaignEvent.ObserveCommands(trial.key(), commands));
	}

	/**
	 * Consumes the end of a trial session. A completed session's built-in tools decide it or send it to its
	 * judge; any other result returns the trial to the queue.
	 *
	 * @param trial the session
	 * @param result the session's result, or {@code null} if the session failed with an exception
	 * @param failure the exception, or {@code null}
	 * @param now the current time
	 * @throws IOException if the store cannot be written
	 */
	private void trialEnded(InFlight.Trial trial, SessionResult result, Throwable failure, Instant now)
		throws IOException
	{
		TrialKey key = trial.key();
		TrialRecovery recovery = trialRequests.get(key);
		if (recovery != null && trial.claim() != null &&
			sessionFailure(failure) instanceof RetainedTrialUnresumableException unresumable)
		{
			failedContinuations.put(key, new FailedContinuation(trial, unresumable));
			return;
		}
		if (recovery != null && !(result instanceof SessionResult.Completed))
		{
			RetainedTrialResponse retained = retainedStatus(recovery);
			if (!settleTrial(retained, false))
				return;
		}
		trialRequests.remove(key);
		recordTrialSession(trial, result, now);
		switch (result)
		{
			case null -> fail(key, TrialAttemptFailure.INFRASTRUCTURE, "The trial session failed: " + describe(failure), now);
			case SessionResult.Completed completed ->
			{
				evidence.recordDuration(Duration.between(trial.startedAt(), now));
				if (findRunningTrial(key).isPresent())
					decideTools(trial, completed, now);
			}
			case SessionResult.Interrupted _ ->
				fail(key, TrialAttemptFailure.INTERRUPTED, "The trial session was interrupted", now);
			// The trial reruns once the harness's shared hold ends
			case SessionResult.RateLimited _ -> fail(key, TrialAttemptFailure.RATE_LIMITED,
				"The provider rejected the trial session because of a rate limit", now);
			case SessionResult.Refused _ -> fail(key, TrialAttemptFailure.RATE_LIMITED,
				"The provider refused the trial session", now);
			case SessionResult.Failed failed -> fail(key, TrialAttemptFailure.INFRASTRUCTURE, failed.reason(), now);
			// The trial waits in the queue, without counting the refusal, until the user runs the command again
			case SessionResult.LaunchRefused refused -> fail(key, TrialAttemptFailure.INTERRUPTED, refused.reason(), now);
		}
	}

	/**
	 * Runs a completed trial's built-in tools first. A failed tool whose {@code on_tool_failure} is {@code fail}
	 * fails its own assertion and no other, so the trial waits for a judge of every assertion that no passing or
	 * failing tool decided: the assertions without a {@code tool}, the assertions whose failed tool leaves them to the
	 * judge. The judge receives the tool results as evidence. A trial whose tools decide every assertion starts no
	 * judge: it passes with the record of its tools, or fails with the record of each failed tool, and a failed
	 * development trial waits for its triage before the failure is recorded. A tool that the record cannot decide, or
	 * evidence that cannot be rendered, makes the attempt an infrastructure failure. A failure to read required
	 * trial evidence escapes.
	 *
	 * @param trial the trial session
	 * @param completed the trial session's result
	 * @param now the current time
	 * @throws IOException if retained trial evidence, the store or the worktree cannot be read or written
	 */
	private void decideTools(InFlight.Trial trial, SessionResult.Completed completed, Instant now)
		throws IOException
	{
		DrawnTestCase testCase = trial.testCase();
		PromptTest test = campaign.contract().findTest(testCase.testId()).orElseThrow();
		new Generator(campaign.contract(), campaign.developmentTestCases()).validate(testCase);
		TrialEvidence evidence = TrialEvidence.read(trialPort(trial.key().cell()), completed);
		if (test.hasCheckProgram())
		{
			startChecks(trial, completed, test, evidence);
			return;
		}
		List<BuiltInToolResult> results;
		try
		{
			results = test.decide(testCase.testCase(), evidence);
		}
		catch (IOException | UndecidableToolException e)
		{
			fail(trial.key(), TrialAttemptFailure.INFRASTRUCTURE, "The built-in tools could not be decided: " +
				describe(e), now);
			return;
		}
		useToolResults(trial, completed, test, results, now);
	}

	/**
	 * Runs the check programs and other built-in tools for a finished trial beside the in-flight judge sessions.
	 *
	 * @param trial the ended trial
	 * @param completed the final trial result
	 * @param test the confirmed prompt test
	 * @param evidence the completed trial's normalized record
	 */
	private void startChecks(InFlight.Trial trial, SessionResult.Completed completed, PromptTest test,
		TrialEvidence evidence)
	{
		long token = nextToken;
		++nextToken;
		Thread worker = Thread.ofVirtual().
			uncaughtExceptionHandler((_, failure) -> events.post(new ChecksEnded(token, null, failure))).unstarted(() ->
		{
			try
			{
				List<BuiltInToolResult> results = context.checkPrograms().decide(test, trial.testCase().testCase(), evidence);
				events.post(new ChecksEnded(token, results, null));
			}
			catch (IOException | UndecidableToolException | InterruptedException e)
			{
				events.post(new ChecksEnded(token, null, e));
			}
		});
		inFlight.put(token, new InFlight.Checks(trial, completed, worker));
		worker.start();
	}

	/**
	 * Continues trial scoring when its check-program evaluation ends.
	 *
	 * @param work the ended evaluation
	 * @param event its results or host failure
	 * @param now the current time
	 * @throws IOException if campaign state or trial evidence cannot be read or written
	 */
	private void checksEnded(InFlight.Checks work, ChecksEnded event, Instant now) throws IOException
	{
		InFlight.Trial trial = work.trial();
		if (findRunningTrial(trial.key()).isEmpty())
			return;
		if (event.failure() != null)
		{
			fail(trial.key(), TrialAttemptFailure.INFRASTRUCTURE, "The built-in tools could not be decided: " +
				describe(event.failure()), now);
			return;
		}
		PromptTest test = campaign.contract().findTest(trial.testCase().testId()).orElseThrow();
		useToolResults(trial, work.completed(), test, event.results(), now);
	}

	/**
	 * Sends unsettled assertions to a judge, or scores a trial whose built-in tools settled every assertion.
	 *
	 * @param trial the ended trial
	 * @param completed the final trial result
	 * @param test the confirmed prompt test
	 * @param results the trial's built-in results
	 * @param now the current time
	 * @throws IOException if campaign state or trial evidence cannot be read or written
	 */
	private void useToolResults(InFlight.Trial trial, SessionResult.Completed completed, PromptTest test,
		List<BuiltInToolResult> results, Instant now) throws IOException
	{
		List<JudgedAssertion> judged = JudgedAssertion.of(test, campaign.contract().requirements(), results);
		if (judged.isEmpty())
		{
			decideWithoutJudge(trial, completed, results, now);
			return;
		}
		String section = "";
		if (judgeRendersEvidence())
		{
			Optional<String> rendered = renderEvidence(trial.key(), completed, now);
			if (rendered.isEmpty())
				return;
			section = rendered.get();
		}
		queueJudging(new Pending(trial.key(), trial.testCase(), completed, section, judged, results, trial.concurrency()),
			now);
	}

	/**
	 * Records a trial whose built-in tools decided every assertion. A failed development or race trial waits for its
	 * triage before the failure is recorded.
	 *
	 * @param trial the trial session
	 * @param completed the trial session's result
	 * @param results the results of the test's built-in tools
	 * @param now the current time
	 * @throws IOException if retained trial evidence, the store or the worktree cannot be read or written
	 */
	private void decideWithoutJudge(InFlight.Trial trial, SessionResult.Completed completed,
		List<BuiltInToolResult> results, Instant now) throws IOException
	{
		DrawnTestCase testCase = trial.testCase();
		List<BuiltInToolResult> failed = failedTools(results);
		if (failed.isEmpty())
		{
			complete(trial.key(), testCase, trial.concurrency(), completed, Verdict.PASS,
				turnEndNote(toolRecord("Passed built-in tools:", results), completed), List.of(), null);
			return;
		}
		String record = turnEndNote(toolRecord("Failed built-in tools:", failed), completed);
		List<FailedAssertion> failures = failedAssertions(failed);
		if (trial.key().purpose() != Purpose.DEVELOPMENT && trial.key().purpose() != Purpose.RACE)
		{
			complete(trial.key(), testCase, trial.concurrency(), completed, Verdict.FAIL, record, failures, null);
			return;
		}
		Optional<String> section = renderEvidence(trial.key(), completed, now);
		if (section.isPresent())
		{
			triageQueue.add(new Triaging(trial.key(), testCase, completed, section.get(), results, record, failures,
				1, trial.concurrency(), Optional.empty(), List.of()));
		}
	}

	/**
	 * Returns the results of the tools that failed their assertion under {@code on_tool_failure: fail}.
	 *
	 * @param results the results of a trial's built-in tools
	 * @return the results that fail their trial, in order
	 */
	static List<BuiltInToolResult> failedTools(List<BuiltInToolResult> results)
	{
		return results.stream().filter(BuiltInToolResult::failsTrial).toList();
	}

	/**
	 * Returns the assertions that failed built-in tools failed.
	 *
	 * @param failed the results of the tools that failed their trial
	 * @return each tool's assertion with the behavior that the tool detected
	 */
	private static List<FailedAssertion> failedAssertions(List<BuiltInToolResult> failed)
	{
		return failed.stream().map(result -> new FailedAssertion(result.assertion().id(), result.behavior())).toList();
	}

	/**
	 * Queues the judge sessions of a completed trial. The frozen judge decides every trial except a development trial
	 * of a prompt test whose candidate judge qualified, which the candidate decides, except for a random
	 * {@value #SPOT_CHECK_ONE_IN}th of the trials, which both judge and the frozen judge decides.
	 * <p>
	 * Each shadowed candidate of the test judges the trial next to the frozen judge if the trial is not a development
	 * trial, or if it is one and the development trials that the test is expected to run before the next
	 * certification attempt can bring the candidate to qualification.
	 * <p>
	 * The trial's judged assertions are grouped by evidence scope, and each scope is judged on its own by the judges
	 * chosen for the trial, the {@code response} scope first.
	 *
	 * @param pending the completed trial
	 * @param now the current time
	 * @throws IOException if the evidence, the store or the worktree cannot be read or written
	 */
	private void queueJudging(Pending pending, Instant now) throws IOException
	{
		JudgeProfile frozen = campaign.contract().judge();
		String test = pending.testCase().testId();
		DevelopmentJudge state = campaign.judges().get(test);
		boolean development = pending.key().purpose() == Purpose.DEVELOPMENT ||
			pending.key().purpose() == Purpose.RACE;
		JudgeProfile decider = frozen;
		Judging.Seat seat = Judging.Seat.FROZEN_ALONE;
		List<TrialProfile> candidates = List.of();
		boolean spotCheck = false;
		if (state != null)
		{
			Optional<ExaminedJudge> qualified = state.qualified();
			if (qualified.isPresent())
			{
				if (development)
				{
					if (context.random().nextInt(SPOT_CHECK_ONE_IN) == 0)
					{
						candidates = List.of(qualified.get().profile());
						spotCheck = true;
						seat = Judging.Seat.FROZEN_OF_GROUP;
					}
					else
					{
						decider = withProfile(frozen, qualified.get().profile());
						seat = Judging.Seat.CANDIDATE_ALONE;
					}
				}
			}
			else
			{
				List<TrialProfile> shadowing = new ArrayList<>();
				int expected = state.expectedDevelopmentTrials(commitGateTrials(test));
				for (ExaminedJudge candidate : state.shadowing())
				{
					if (!development || DevelopmentJudge.paysOff(candidate, expected))
						shadowing.add(candidate.profile());
				}
				if (!shadowing.isEmpty())
				{
					candidates = shadowing;
					seat = Judging.Seat.FROZEN_OF_GROUP;
				}
			}
		}
		TrialJudgments trial = new TrialJudgments(pending, decider, seat, candidates, spotCheck, !development);
		for (Map.Entry<EvidenceScope, List<JudgedAssertion>> scope : trial.byScope().entrySet())
		{
			if (trial.isAbandoned())
				return;
			queueScope(trial, scope.getKey(), scope.getValue(), now);
		}
	}

	/**
	 * Queues the judge sessions of one evidence scope of a completed trial.
	 * <p>
	 * An {@code actions} scope's verdicts are never looked up or recorded, so its judges always run. For a
	 * {@code response} scope, the deciding judge's stored verdicts of the trial's replies replace its session: a scope
	 * whose assertions all have one is decided with them, and no candidate judges it. A scope whose missing verdicts a
	 * queued or running session of another trial decides waits for that session and then looks again. Otherwise the
	 * deciding judge decides the missing assertions, alone if any assertion has a stored verdict.
	 *
	 * @param trial the judging of the trial
	 * @param scope the scope
	 * @param assertions the trial's assertions of the scope, in the order of its test
	 * @param now the current time
	 * @throws IOException if the evidence, the store or the worktree cannot be read or written
	 */
	private void queueScope(TrialJudgments trial, EvidenceScope scope, List<JudgedAssertion> assertions,
		Instant now) throws IOException
	{
		Pending pending = trial.pending();
		JudgeProfile decider = trial.decider();
		Judging.Seat seat = trial.seat();
		ShadowGroup group = trial.newGroup(campaign.contract().judge().profile());
		if (scope == EvidenceScope.ACTIONS)
		{
			queueSessions(trial, assertions, decider, seat, group, null);
			return;
		}
		Map<String, VerdictKey> keys = keys(decider, pending, assertions);
		VerdictRecords verdicts = verdicts();
		Map<String, VerdictRecord> stored = new HashMap<>();
		Map<String, VerdictKey> missingKeys = new LinkedHashMap<>();
		List<JudgedAssertion> missing = new ArrayList<>();
		for (JudgedAssertion assertion : assertions)
		{
			String id = assertion.assertion().id();
			VerdictKey key = keys.get(id);
			Optional<VerdictRecord> found = verdicts.find(key);
			if (found.isPresent())
				stored.put(id, found.get());
			else
			{
				missing.add(assertion);
				missingKeys.put(id, key);
			}
		}
		Judging.Seat alone;
		if (seat == Judging.Seat.CANDIDATE_ALONE)
			alone = seat;
		else
			alone = Judging.Seat.FROZEN_ALONE;
		if (missing.isEmpty())
		{
			// Every assertion has a stored verdict, so no judge session runs and no candidate is compared
			Judging hit = new Judging(pending.key(), pending.testCase(), pending.evidence(), pending.evidenceSection(),
				assertions, pending.results(), 1, pending.concurrency(), decider, alone, null,
				new Judging.Recording(assertions, Map.of(), stored, new ArrayList<>()), trial);
			judged(hit, merged(hit, stored), decider.profile(), List.of(), now);
			return;
		}
		Optional<Judging> running = judgingOf(missingKeys.values());
		if (running.isPresent())
		{
			running.get().recording().waiters().add(new Judging.Waiter(trial, assertions));
			return;
		}
		if (!stored.isEmpty())
		{
			// A candidate is compared only with a frozen verdict of the whole scope
			group = null;
			seat = alone;
		}
		queueSessions(trial, missing, decider, seat, group, new Judging.Recording(assertions, missingKeys, stored,
			new ArrayList<>()));
	}

	/**
	 * Queues the judge sessions of one evidence scope of a trial: the deciding judge's, and those of the group's
	 * candidates.
	 *
	 * @param trial the judging of the trial
	 * @param assertions the assertions that the sessions decide, all of one scope
	 * @param decider the judge whose verdict counts
	 * @param seat the deciding judge's part in the trial's verdict
	 * @param group the frozen judge and the candidates that all judge the scope, or {@code null} if one judge decides
	 * @param recording the deciding judge's stored verdicts, or {@code null} if the assertions are of the
	 *   {@code actions} scope
	 */
	private void queueSessions(TrialJudgments trial, List<JudgedAssertion> assertions, JudgeProfile decider,
		Judging.Seat seat, ShadowGroup group, Judging.Recording recording)
	{
		Pending pending = trial.pending();
		judgingQueue.add(new Judging(pending.key(), pending.testCase(), pending.evidence(), pending.evidenceSection(),
			assertions, pending.results(), 1, pending.concurrency(), decider, seat, group, recording, trial));
		if (group == null)
			return;
		JudgeProfile frozen = campaign.contract().judge();
		for (TrialProfile candidate : group.candidates())
		{
			JudgeProfile judge = withProfile(frozen, candidate);
			judgingQueue.add(new Judging(pending.key(), pending.testCase(), pending.evidence(),
				pending.evidenceSection(), assertions, pending.results(), 1, pending.concurrency(), judge,
				Judging.Seat.CANDIDATE_OF_GROUP, group, newRecording(judge, pending, assertions), trial));
		}
	}

	/**
	 * Returns the record of the verdicts that a judge's session writes, without looking up stored verdicts.
	 *
	 * @param judge the judge
	 * @param pending the completed trial
	 * @param assertions the assertions that the session decides, all of one scope
	 * @return the record, or {@code null} if the assertions are of the {@code actions} scope
	 */
	private Judging.Recording newRecording(JudgeProfile judge, Pending pending, List<JudgedAssertion> assertions)
	{
		if (assertions.getFirst().scope() != EvidenceScope.RESPONSE)
			return null;
		return new Judging.Recording(assertions, keys(judge, pending, assertions), Map.of(), new ArrayList<>());
	}

	/**
	 * Returns the keys of a trial's {@code response} assertions under a judge.
	 *
	 * @param judge the judge
	 * @param pending the completed trial
	 * @param assertions the assertions, all of the {@code response} scope
	 * @return the key of each assertion by its identifier
	 */
	private Map<String, VerdictKey> keys(JudgeProfile judge, Pending pending, List<JudgedAssertion> assertions)
	{
		List<VerdictKey> keys = verdicts().keys(judge, pending.testCase(), assertions, pending.evidence());
		Map<String, VerdictKey> byId = new LinkedHashMap<>();
		for (int i = 0; i < assertions.size(); ++i)
			byId.put(assertions.get(i).assertion().id(), keys.get(i));
		return byId;
	}

	/**
	 * Returns the campaign's stored verdicts.
	 *
	 * @return the verdicts
	 */
	private VerdictRecords verdicts()
	{
		return new VerdictRecords(context.store(), campaign.header().id(), campaign.header().harness(),
			context.sessions().judgeVersion());
	}

	/**
	 * Returns the queued or running judge session that decides any of the keys, for a trial whose verdicts it would
	 * store.
	 *
	 * @param keys the keys
	 * @return the session's judged trial, or empty if none decides them
	 */
	private Optional<Judging> judgingOf(Collection<VerdictKey> keys)
	{
		List<Judging> candidates = new ArrayList<>(judgingQueue);
		for (InFlight session : inFlight.values())
		{
			if (session instanceof InFlight.Judge judge)
				candidates.add(judge.judging());
		}
		for (Judging judging : candidates)
		{
			if (judging.recording() != null && !isAbandoned(judging) &&
				findRunningTrial(judging.key()).isPresent() &&
				!Collections.disjoint(judging.recording().keys().values(), keys))
			{
				return Optional.of(judging);
			}
		}
		return Optional.empty();
	}

	/**
	 * Stores the verdicts of a judge session, unless verdicts are stored under their keys already, and returns the
	 * trial's judgment from the verdicts that count: for each assertion, the first verdict stored under its key.
	 *
	 * @param judging the judged trial
	 * @param decided the session's verdicts
	 * @return the judgment
	 * @throws IOException if the store cannot be read or written
	 */
	private Judgment recorded(Judging judging, List<AssertionVerdict> decided) throws IOException
	{
		Judging.Recording recording = judging.recording();
		if (recording == null)
			return AssertionVerdict.judgment(decided);
		VerdictRecords verdicts = verdicts();
		TrialProfile profile = judging.judge().profile();
		String trial = trialName(judging.key());
		Map<String, VerdictRecord> counted = new HashMap<>(recording.stored());
		for (AssertionVerdict verdict : decided)
		{
			VerdictKey key = recording.keys().get(verdict.assertion());
			counted.put(verdict.assertion(), verdicts.write(key, new VerdictRecord(verdict, profile.model(),
				profile.effort(), trial)));
		}
		return merged(judging, counted);
	}

	/**
	 * Returns a trial's judgment from the verdict of each of its assertions. A verdict that another trial's session
	 * made names that trial.
	 *
	 * @param judging the judged trial
	 * @param counted the verdict that counts for each assertion, by assertion identifier
	 * @return the judgment
	 */
	private static Judgment merged(Judging judging, Map<String, VerdictRecord> counted)
	{
		return VerdictRecords.judgment(judging.recording().judged(), counted, trialName(judging.key()));
	}

	/**
	 * Returns the description of a trial that its stored verdicts name.
	 *
	 * @param key the logical trial
	 * @return the description
	 */
	private static String trialName(TrialKey key)
	{
		return EnumNames.lowerCase(key.purpose()) + " trial " + key.sequence() + " of cell " + key.cell() +
			", series " + key.series();
	}

	/**
	 * Lets the trials that wait for a judge session look for their verdicts again, once the session has stored its
	 * verdicts or can store none.
	 *
	 * @param judging the judged trial
	 * @param now the current time
	 * @throws IOException if the evidence, the store or the worktree cannot be read or written
	 */
	private void release(Judging judging, Instant now) throws IOException
	{
		Judging.Recording recording = judging.recording();
		if (recording == null || recording.waiters().isEmpty())
			return;
		List<Judging.Waiter> waiters = List.copyOf(recording.waiters());
		recording.waiters().clear();
		for (Judging.Waiter waiter : waiters)
		{
			if (findRunningTrial(waiter.trial().pending().key()).isPresent() && !waiter.trial().isAbandoned())
				queueScope(waiter.trial(), EvidenceScope.RESPONSE, waiter.assertions(), now);
		}
	}

	/**
	 * Returns the development trials that a prompt test's cells still need before each holds the commit gate's
	 * minimum number of trials.
	 *
	 * @param test the prompt test's identifier
	 * @return the number of trials
	 */
	private int commitGateTrials(String test)
	{
		int trials = 0;
		for (Cell cell : CellTier.developmentCells(campaign))
		{
			if (cell.testId().equals(test))
			{
				trials += Math.max(0, CommitGate.MINIMUM_TRIALS - campaign.development().count(cell.id()).
					outcomes());
			}
		}
		return trials;
	}

	/**
	 * Returns the frozen judge's instructions under another profile.
	 *
	 * @param frozen the frozen judge
	 * @param profile the profile that the judge session runs under
	 * @return the judge
	 */
	private static JudgeProfile withProfile(JudgeProfile frozen, TrialProfile profile)
	{
		return frozen.withProfile(profile);
	}

	/**
	 * Indicates whether the frozen judge template names the rendered trial evidence.
	 *
	 * @return {@code true} if judges receive the evidence section
	 */
	private boolean judgeRendersEvidence()
	{
		return campaign.contract().judge().prompt().contains("{{evidence}}");
	}

	/**
	 * Renders a completed trial's activity and file changes. A failure to render returns the trial to the queue as an
	 * infrastructure failure; a failure to read its required transcript escapes.
	 *
	 * @param key the logical trial
	 * @param completed the trial session's result
	 * @param now the current time
	 * @return the rendered evidence, or empty if it could not be rendered
	 * @throws IOException if the transcript cannot be read or the store cannot be written
	 */
	private Optional<String> renderEvidence(TrialKey key, SessionResult.Completed completed, Instant now)
		throws IOException
	{
		TrialEvidence evidence = TrialEvidence.read(trialPort(key.cell()), completed);
		try
		{
			return Optional.of(evidence.render());
		}
		catch (IOException e)
		{
			fail(key, TrialAttemptFailure.INFRASTRUCTURE, "The trial evidence could not be rendered: " + describe(e), now);
			return Optional.empty();
		}
	}

	/**
	 * Returns the record of built-in tools that labels a trial in place of a judge's rationale.
	 *
	 * @param heading the record's first line
	 * @param results the tools' results
	 * @return the record: the heading, then one line per tool naming its assertion, its {@code tool}, its
	 *   behavior and its observed value
	 */
	static String toolRecord(String heading, List<BuiltInToolResult> results)
	{
		StringBuilder record = new StringBuilder(heading);
		for (BuiltInToolResult result : results)
			record.append("\n- ").append(result.describe());
		return record.toString();
	}

	/**
	 * Adds early-end details to a trial's record when the session ended before its requested turns.
	 *
	 * @param record the existing trial record
	 * @param completed the completed trial session
	 * @return the record with early-end details, or the original record when the session used every turn
	 */
	private static String turnEndNote(String record, SessionResult.Completed completed)
	{
		if (!completed.endedEarly())
			return record;
		StringBuilder note = new StringBuilder(record).append("\n- Trial ended after turn ").
			append(completed.responses().size()).append(" of ").append(completed.requestedTurns()).
			append("; turns not run: ").
			append(String.join(", ", completed.turnsNotRun().stream().map(String::valueOf).toList())).
			append("; assertion settlement turns:");
		completed.settledAssertions().forEach((id, turn) -> note.append(' ').append(id).append("=turn ").append(turn));
		return note.toString();
	}

	/**
	 * Indicates whether a judge session was started or failed to start. Starts judges of completed trials while
	 * capacity is free and no throttle holds admissions. The grace
	 * period does not stop judges, since a trial without a verdict reruns.
	 *
	 * @param now the current time
	 * @return {@code true} if a judge session was started or failed to start
	 * @throws IOException if the store cannot be written
	 */
	private boolean startJudges(Instant now) throws IOException
	{
		boolean started = false;
		while (!judgingQueue.isEmpty() && freeCapacity() > 0 && ownerAllowsAdmission(now))
		{
			Judging judging = judgingQueue.removeFirst();
			if (findRunningTrial(judging.key()).isEmpty() || isAbandoned(judging))
			{
				release(judging, now);
				continue;
			}
			started = true;
			SessionRequest request = context.judge().request(judging.judge(), judging.testCase(),
				judging.evidence(), judging.assertions(), judging.results(), judging.evidenceSection());
			SessionHandle handle;
			try
			{
				handle = context.sessions().start(request);
			}
			catch (IOException e)
			{
				judgeFailed(judging, "The judge session could not start: " + describe(e), now);
				continue;
			}
			register(new InFlight.Judge(judging, handle));
		}
		return started;
	}

	/**
	 * Consumes the end of a judge session. A valid verdict completes the trial, after the triage of a failed
	 * development trial; anything else reruns the judge with the same evidence.
	 *
	 * @param judging the judged trial
	 * @param result the session's result, or {@code null} if the session failed with an exception
	 * @param failure the exception, or {@code null}
	 * @param now the current time
	 * @throws IOException if the store or the worktree cannot be read or written
	 */
	private void judgeEnded(Judging judging, SessionResult result, Throwable failure, Instant now)
		throws IOException
	{
		if (findRunningTrial(judging.key()).isEmpty() || isAbandoned(judging))
		{
			release(judging, now);
			return;
		}
		String reason;
		switch (result)
		{
			case null -> reason = "The judge session failed: " + describe(failure);
			case SessionResult.Completed completed ->
			{
				Optional<List<AssertionVerdict>> verdicts = context.judge().verdicts(completed, judging.assertions());
				if (verdicts.isPresent())
				{
					// Only a result that matches the result schema stores verdicts
					decided(judging, recorded(judging, verdicts.get()), now);
					release(judging, now);
					return;
				}
				reason = "The judge's output does not match its result schema";
			}
			case SessionResult.RateLimited _, SessionResult.Refused _, SessionResult.LaunchRefused _ ->
			{
				// A rate limit or a refusal is not a failure of the judge, which reruns once the shared hold ends or the
				// user runs the command again
				judgingQueue.add(judging);
				return;
			}
			case SessionResult.Interrupted _ -> reason = "The judge session was interrupted";
			case SessionResult.Failed failed -> reason = failed.reason();
		}
		judgeFailed(judging, reason, now);
	}

	/**
	 * Indicates whether the frozen judge failed to judge the trial that a judge session belongs to, in the session's
	 * scope or another, so that the trial reruns and the session's result is ignored.
	 *
	 * @param judging the judged trial
	 * @return {@code true} if the session's group or the trial's judging was abandoned
	 */
	private static boolean isAbandoned(Judging judging)
	{
		return (judging.group() != null && judging.group().isAbandoned()) || judging.trial().isAbandoned();
	}

	/**
	 * Consumes a judge's valid verdict. A judge that decides alone completes the trial. In a group, the trial
	 * completes once every judge is done, with the frozen judge's verdict and the comparison of each candidate's.
	 *
	 * @param judging the judged trial
	 * @param judgment the judge's verdict and rationale
	 * @param now the current time
	 * @throws IOException if the store or the worktree cannot be read or written
	 */
	private void decided(Judging judging, Judgment judgment, Instant now) throws IOException
	{
		ShadowGroup group = judging.group();
		switch (judging.seat())
		{
			case FROZEN_ALONE, CANDIDATE_ALONE ->
				judged(judging, judgment, judging.judge().profile(), List.of(), now);
			case FROZEN_OF_GROUP ->
			{
				group.recordFrozen(judgment);
				finishGroup(judging, now);
			}
			case CANDIDATE_OF_GROUP ->
			{
				group.recordCandidate(judging.judge().profile(), judgment);
				finishGroup(judging, now);
			}
		}
	}

	/**
	 * Completes a trial that a group of judges judged, if every judge is done.
	 *
	 * @param judging one of the group's judge sessions
	 * @param now the current time
	 * @throws IOException if the store or the worktree cannot be read or written
	 */
	private void finishGroup(Judging judging, Instant now) throws IOException
	{
		ShadowGroup group = judging.group();
		if (!group.isComplete())
			return;
		judged(judging, group.frozen(), group.frozenProfile(), group.results(), now);
	}

	/**
	 * Consumes the verdict of one evidence scope of a trial, and completes the trial once every scope is decided.
	 *
	 * @param judging the judged trial
	 * @param judgment the verdict of the scope's assertions
	 * @param judge the profile of the judge whose verdict counts
	 * @param shadows the comparisons of candidate judges with the frozen judge on the scope, empty if none judged it
	 * @param now the current time
	 * @throws IOException if the store or the worktree cannot be read or written
	 */
	private void judged(Judging judging, Judgment judgment, TrialProfile judge, List<ShadowResult> shadows,
		Instant now) throws IOException
	{
		TrialJudgments trial = judging.trial();
		if (!trial.decide(judging.assertions().getFirst().scope(), judgment, judge, shadows))
			return;
		judgedTrial(judging, trial.judgment(), trial.judge(campaign.contract().judge().profile()), trial.shadows(),
			now);
	}

	/**
	 * Completes a judged trial, or queues the triage of a failed development trial. A trial whose built-in tool failed
	 * under {@code on_tool_failure: fail} fails whatever the judge decided, with the tool's assertion among its
	 * failures and the judge's own failures after it.
	 *
	 * @param judging one of the trial's judged scopes
	 * @param judgment the verdict and rationale of every scope
	 * @param judge the profile of the judge whose verdict counts
	 * @param shadows the comparisons of candidate judges with the frozen judge, empty if none judged the trial
	 * @param now the current time
	 * @throws IOException if the store or the worktree cannot be read or written
	 */
	private void judgedTrial(Judging judging, Judgment judgment, TrialProfile judge, List<ShadowResult> shadows,
		Instant now) throws IOException
	{
		List<BuiltInToolResult> failedTools = failedTools(judging.results());
		Verdict verdict = judgment.verdict();
		List<FailedAssertion> failures = judgment.failures();
		StringBuilder records = new StringBuilder();
		if (!failedTools.isEmpty())
		{
			// A failed tool fails its own assertion, and the judge's verdicts on the others stand as they are
			verdict = Verdict.FAIL;
			records.append(turnEndNote(toolRecord("Failed built-in tools:", failedTools), judging.evidence())).
				append("\n\n");
			failures = Stream.concat(failedAssertions(failedTools).stream(), failures.stream()).toList();
		}
		List<BuiltInToolResult> unrunPrograms = judging.results().stream().
			filter(result -> result.outcome() == BuiltInToolResult.Outcome.PROGRAM_ERROR && result.leftToJudge()).
			toList();
		if (!unrunPrograms.isEmpty())
		{
			// The judge was told only that these programs could not run, so the record keeps their output and cause
			records.append(toolRecord("Check programs that could not run, decided by the judge:", unrunPrograms)).
				append("\n\n");
		}
		String rationale = records.append(judgment.rationale()).toString();
		if (verdict != Verdict.FAIL || (judging.key().purpose() != Purpose.DEVELOPMENT &&
			judging.key().purpose() != Purpose.RACE))
		{
			complete(judging.key(), judging.testCase(), judging.concurrency(), judging.evidence(), verdict, rationale,
				failures, null, Optional.of(judge), shadows);
			return;
		}
		String section = judging.evidenceSection();
		if (!judgeRendersEvidence())
		{
			Optional<String> rendered = renderEvidence(judging.key(), judging.evidence(), now);
			if (rendered.isEmpty())
				return;
			section = rendered.get();
		}
		triageQueue.add(new Triaging(judging.key(), judging.testCase(), judging.evidence(), section, judging.results(),
			rationale, failures, 1, judging.concurrency(), Optional.of(judge), shadows));
	}

	/**
	 * Reruns a judge with the same evidence. Once the judge has failed {@value #JUDGE_ATTEMPTS} times, the outcome
	 * depends on the judge:
	 * <ul>
	 *   <li>A frozen judge returns the trial to the queue as an infrastructure failure, and drops the candidate's
	 *     session.</li>
	 *   <li>A candidate that was shadowed counts as strict, because it produced no usable verdict.</li>
	 *   <li>A qualified candidate that decided alone is replaced by the frozen judge, with the candidate counted as
	 *     strict in a spot check.</li>
	 * </ul>
	 *
	 * @param judging the judged trial
	 * @param reason why the judge failed
	 * @param now the current time
	 * @throws IOException if the store cannot be written
	 */
	private void judgeFailed(Judging judging, String reason, Instant now) throws IOException
	{
		if (judging.attempt() < JUDGE_ATTEMPTS)
		{
			judgingQueue.add(judging.retry());
			return;
		}
		switch (judging.seat())
		{
			case FROZEN_ALONE ->
			{
				judging.trial().abandon();
				fail(judging.key(), TrialAttemptFailure.INFRASTRUCTURE, "The judge failed " + JUDGE_ATTEMPTS + " times. Last " +
					"failure: " + reason, now);
			}
			case FROZEN_OF_GROUP ->
			{
				judging.group().abandon();
				judging.trial().abandon();
				fail(judging.key(), TrialAttemptFailure.INFRASTRUCTURE, "The judge failed " + JUDGE_ATTEMPTS + " times. Last " +
					"failure: " + reason, now);
			}
			case CANDIDATE_OF_GROUP ->
			{
				judging.group().recordUnusable(judging.judge().profile());
				finishGroup(judging, now);
			}
			case CANDIDATE_ALONE ->
			{
				JudgeProfile frozen = campaign.contract().judge();
				ShadowGroup group = new ShadowGroup(frozen.profile(), List.of(judging.judge().profile()), true,
					false);
				group.recordUnusable(judging.judge().profile());
				// The frozen judge decides the whole scope, including the assertions whose candidate verdicts were stored
				List<JudgedAssertion> judged;
				if (judging.recording() == null)
					judged = judging.assertions();
				else
					judged = judging.recording().judged();
				judgingQueue.add(new Judging(judging.key(), judging.testCase(), judging.evidence(),
					judging.evidenceSection(), judged, judging.results(), 1, judging.concurrency(), frozen,
					Judging.Seat.FROZEN_OF_GROUP, group, newRecording(frozen, judging.trial().pending(), judged),
					judging.trial()));
			}
		}
		// The trials that waited for the failed session look again, and run their own
		release(judging, now);
	}

	/**
	 * Indicates whether a near-miss judge session was started or failed to start. Plans the near-miss judging that
	 * candidate development judges need, then starts the judges of near-miss replies while capacity is free and no
	 * throttle holds admissions.
	 *
	 * @param now the current time
	 * @return {@code true} if a judge session was started or failed to start
	 * @throws IOException if the store cannot be written or the evidence of a reply cannot be created
	 */
	private boolean startNearMisses(Instant now) throws IOException
	{
		planNearMisses();
		boolean started = false;
		while (!nearMissQueue.isEmpty() && freeCapacity() > 0 && ownerAllowsAdmission(now))
		{
			NearMissJob job = nearMissQueue.removeFirst();
			if (job.batch().isDone())
				continue;
			started = true;
			SessionRequest request = context.judge().request(job.batch().judge(), job.testCase(), job.evidence(),
				job.assertions(), List.of(), job.evidenceSection());
			SessionHandle handle;
			try
			{
				handle = context.sessions().start(request);
			}
			catch (IOException _)
			{
				nearMissFailed(job);
				continue;
			}
			register(new InFlight.NearMiss(job, handle));
		}
		return started;
	}

	/**
	 * Queues the judging of near-miss replies that the campaign needs and that no judge is deciding yet. The frozen
	 * judge labels the replies of a prompt test that has a complete set and no judge state; each candidate of a test
	 * that is at its near misses is checked against the labels. A campaign that waits for a decision queues nothing.
	 *
	 * @throws IOException if the evidence of a reply cannot be created
	 */
	private void planNearMisses() throws IOException
	{
		if (context.candidateJudges().isEmpty() || !isAdmissible())
			return;
		JudgeProfile frozen = campaign.contract().judge();
		for (PromptTest test : campaign.contract().tests())
		{
			DevelopmentJudge state = campaign.judges().get(test.id());
			if (state == null)
			{
				if (!nearMissBatches.containsKey(new NearMissBatch.Key(test.id(), Optional.empty())) &&
					!labelingFailed.contains(test.id()) && test.hasCompleteNearMisses())
				{
					queueNearMisses(test, frozen, true);
				}
				continue;
			}
			for (TrialProfile candidate : state.atNearMisses())
			{
				if (!nearMissBatches.containsKey(new NearMissBatch.Key(test.id(), Optional.of(candidate))))
					queueNearMisses(test, withProfile(frozen, candidate), false);
			}
		}
	}

	/**
	 * Queues a judge session for each near-miss reply of a prompt test.
	 *
	 * @param test the prompt test
	 * @param judge the judge that decides the replies
	 * @param labeling {@code true} if the frozen judge labels the replies
	 * @throws IOException if the evidence of a reply cannot be created
	 */
	private void queueNearMisses(PromptTest test, JudgeProfile judge, boolean labeling) throws IOException
	{
		Optional<DrawnTestCase> testCase = campaign.contract().nearMissContext(test);
		if (testCase.isEmpty())
			return;
		List<NearMisses.Reply> replies = test.nearMissReplies(testCase.get().testCase());
		List<JudgedAssertion> judged = JudgedAssertion.ofJudgeable(test, campaign.contract().requirements());
		NearMissBatch batch = new NearMissBatch(test.id(), judge, labeling, replies.size());
		List<NearMissJob> jobs = new ArrayList<>();
		for (NearMisses.Reply reply : replies)
		{
			List<JudgedAssertion> assertions = judged.stream().
				filter(candidate -> candidate.assertion().id().equals(reply.assertionId())).toList();
			SessionResult.Completed evidence = nearMissEvidence(reply.text());
			String section = "";
			if (judgeRendersEvidence())
			{
				section = EvidenceSection.render(new SessionEvidence(List.of()), evidence.transcript(),
					evidence.effects(), evidence.initialProject());
			}
			jobs.add(new NearMissJob(batch, reply, testCase.get(), evidence, section, assertions, 1));
		}
		nearMissBatches.put(batch.key(), batch);
		nearMissQueue.addAll(jobs);
	}

	/**
	 * Returns a near-miss reply as the result of a trial whose only response is the reply and whose project is empty.
	 *
	 * @param reply the reply
	 * @return the result
	 * @throws IOException if the evidence directories cannot be created
	 */
	private SessionResult.Completed nearMissEvidence(String reply) throws IOException
	{
		Path directory = nearMissDirectories.add(Files.createTempDirectory(context.temporaryDirectory(),
			"near-miss-"));
		Path transcript = Files.createFile(directory.resolve("transcript.jsonl"));
		Path effects = Files.createDirectory(directory.resolve("effects"));
		Path initialProject = Files.createDirectory(directory.resolve("initial-project"));
		return new SessionResult.Completed(transcript, List.of(List.of(reply)), effects, initialProject, null, null,
			null, List.of(), "none", List.of());
	}

	/**
	 * Consumes the end of a near-miss judge session. A valid verdict records the reply's label; anything else reruns
	 * the judge with the same evidence.
	 *
	 * @param job the reply
	 * @param result the session's result, or {@code null} if the session failed with an exception
	 * @throws IOException if the store cannot be written
	 */
	private void nearMissEnded(NearMissJob job, SessionResult result) throws IOException
	{
		NearMissBatch batch = job.batch();
		if (batch.isDone() || nearMissBatches.get(batch.key()) != batch)
			return;
		switch (result)
		{
			case null -> nearMissFailed(job);
			case SessionResult.Completed completed ->
			{
				Optional<Judgment> judgment = context.judge().judgment(completed, job.assertions());
				if (judgment.isPresent())
				{
					batch.record(job.reply().key(), judgment.get().verdict() == Verdict.PASS);
					finishNearMisses(batch);
				}
				else
					nearMissFailed(job);
			}
			// The reply is judged again once the shared hold ends or the user runs the command again
			case SessionResult.RateLimited _, SessionResult.Refused _, SessionResult.LaunchRefused _ ->
				nearMissQueue.add(job);
			case SessionResult.Interrupted _, SessionResult.Failed _ -> nearMissFailed(job);
		}
	}

	/**
	 * Reruns the judge of a near-miss reply, or ends its batch once the judge has failed {@value #JUDGE_ATTEMPTS}
	 * times.
	 *
	 * @param job the reply
	 * @throws IOException if the store cannot be written
	 */
	private void nearMissFailed(NearMissJob job) throws IOException
	{
		if (job.attempt() < JUDGE_ATTEMPTS)
		{
			nearMissQueue.add(job.retry());
			return;
		}
		job.batch().fail();
		finishNearMisses(job.batch());
	}

	/**
	 * Records what the judging of a prompt test's near-miss replies showed, once it ended. The frozen judge's labels
	 * are recorded with the candidates to examine; a frozen judge that could not label a reply is not asked again by
	 * this driver. A candidate agrees if it labels every reply as the frozen judge did; one that could not judge a
	 * reply disagrees.
	 *
	 * @param batch the judging
	 * @throws IOException if the store cannot be written
	 */
	private void finishNearMisses(NearMissBatch batch) throws IOException
	{
		if (!batch.isDone())
			return;
		nearMissBatches.remove(batch.key());
		if (batch.isLabeling())
		{
			if (batch.hasFailed())
				labelingFailed.add(batch.test());
			else
			{
				Optional<JudgeBasis> basis = judgeBasis(batch.test());
				Optional<CarriedJudge> carried = Optional.empty();
				if (basis.isPresent())
				{
					carried = context.judgeRecords().find(campaign.header().root(), campaign.header().target(),
						batch.test());
				}
				record(new CampaignEvent.LabelNearMisses(batch.test(), batch.verdicts(), context.candidateJudges(),
					basis, carried));
			}
			return;
		}
		DevelopmentJudge state = campaign.judges().get(batch.test());
		boolean agreed = !batch.hasFailed() && state != null && state.labels().equals(batch.verdicts());
		record(new CampaignEvent.CheckNearMisses(batch.test(), batch.judge().profile(), agreed));
	}

	/**
	 * Returns what a prompt test's choice of development judge rests on besides its near-miss labels.
	 *
	 * @param test the prompt test's identifier
	 * @return the test's definition and the judge version, or empty if the contract has no such test
	 */
	private Optional<JudgeBasis> judgeBasis(String test)
	{
		for (PromptTest candidate : campaign.contract().tests())
		{
			if (candidate.id().equals(test))
			{
				Sha256 definition = Sha256.of(new ProposalSchema(context.json()).toJson(campaign.contract(),
					candidate).getBytes(UTF_8));
				return Optional.of(new JudgeBasis(definition, context.sessions().judgeVersion()));
			}
		}
		return Optional.empty();
	}

	/**
	 * Indicates whether a triage session was started or failed to start. Starts triages of failed development trials
	 * while capacity is free and no throttle holds admissions. The grace period does not stop triages, since a trial
	 * without a recorded outcome reruns.
	 *
	 * @param now the current time
	 * @return {@code true} if a triage session was started or failed to start
	 * @throws IOException if the store or the worktree cannot be read or written
	 */
	private boolean startTriages(Instant now) throws IOException
	{
		boolean started = false;
		while (!triageQueue.isEmpty() && freeCapacity() > 0 && ownerAllowsAdmission(now))
		{
			Triaging triaging = triageQueue.removeFirst();
			if (findRunningTrial(triaging.key()).isEmpty())
				continue;
			started = true;
			SessionRequest request = context.triage().request(campaign.contract().judge().profile(),
				triaging.testCase(), triaging.evidence(), triaging.results(), triaging.evidenceSection(),
				triaging.rationale());
			SessionHandle handle;
			try
			{
				handle = context.sessions().start(request);
			}
			catch (IOException e)
			{
				triageFailed(triaging, "The triage session could not start: " + describe(e));
				continue;
			}
			register(new InFlight.Triage(triaging, handle));
		}
		return started;
	}

	/**
	 * Consumes the end of a triage session. A valid impact records the trial's failure; anything else reruns the
	 * triage with the same evidence.
	 *
	 * @param triaging the failed trial
	 * @param result the session's result, or {@code null} if the session failed with an exception
	 * @param failure the exception, or {@code null}
	 * @throws IOException if the store or the worktree cannot be read or written
	 */
	private void triageEnded(Triaging triaging, SessionResult result, Throwable failure)
		throws IOException
	{
		if (findRunningTrial(triaging.key()).isEmpty())
			return;
		String reason;
		switch (result)
		{
			case null -> reason = "The triage session failed: " + describe(failure);
			case SessionResult.Completed completed ->
			{
				Optional<Triage> triage = context.triage().triage(completed);
				if (triage.isPresent())
				{
					completeTriaged(triaging, triage.get());
					return;
				}
				reason = "The triage's output does not match its result schema";
			}
			case SessionResult.RateLimited _, SessionResult.Refused _, SessionResult.LaunchRefused _ ->
			{
				// A rate limit or a refusal is not a failure of the triage, which reruns once the shared hold ends or
				// the user runs the command again
				triageQueue.add(triaging);
				return;
			}
			case SessionResult.Interrupted _ -> reason = "The triage session was interrupted";
			case SessionResult.Failed failed -> reason = failed.reason();
		}
		triageFailed(triaging, reason);
	}

	/**
	 * Reruns a triage with the same evidence, or records the failure as blocking once the triage has failed
	 * {@value #TRIAGE_ATTEMPTS} times.
	 *
	 * @param triaging the failed trial
	 * @param reason why the triage failed
	 * @throws IOException if the store or the worktree cannot be read or written
	 */
	private void triageFailed(Triaging triaging, String reason) throws IOException
	{
		if (triaging.attempt() < TRIAGE_ATTEMPTS)
		{
			triageQueue.add(triaging.retry());
			return;
		}
		completeTriaged(triaging, new Triage(Impact.BLOCKING, "The triage failed " + TRIAGE_ATTEMPTS + " times, " +
			"so the failure counts as blocking. Last failure: " + reason));
	}

	/**
	 * Records a triaged trial's failure with its impact.
	 *
	 * @param triaging the failed trial
	 * @param triage the failure's impact and its rationale
	 * @throws IOException if the store or the worktree cannot be read or written
	 */
	private void completeTriaged(Triaging triaging, Triage triage) throws IOException
	{
		complete(triaging.key(), triaging.testCase(), triaging.concurrency(), triaging.evidence(), Verdict.FAIL,
			triaging.rationale(), triaging.failures(), triage, triaging.judge(), triaging.shadows());
	}

	/**
	 * Records a trial's verdict when its observed measurement conditions match the campaign's, persisting it before
	 * adoption. Different conditions pause the campaign without recording the verdict. A
	 * promotion replaces the working candidate in the optimization worktree once the worktree is verified. Once a
	 * passing verdict is recorded, the trial's effects and its copy of the initial project are deleted; a failed trial
	 * keeps them as the evidence of its failure.
	 *
	 * @param key the logical trial
	 * @param testCase the trial's test case
	 * @param concurrency the number of trial sessions that ran once the trial's session started
	 * @param trial the trial session's result
	 * @param verdict the trial's label
	 * @param rationale the judge's rationale, preceded by the record of the failed tools when a built-in tool failed,
	 *   or that record alone when no judge ran
	 * @param failures the assertions that a failed trial failed, each with its behavior; empty for a pass
	 * @param triage the impact of a failed development trial, or {@code null} for any other trial
	 * @throws IOException if the store or the worktree cannot be read or written, or a passing trial's project copies
	 *   cannot be deleted
	 */
	private void complete(TrialKey key, DrawnTestCase testCase, int concurrency, SessionResult.Completed trial,
		Verdict verdict, String rationale, List<FailedAssertion> failures, Triage triage)
		throws IOException
	{
		complete(key, testCase, concurrency, trial, verdict, rationale, failures, triage, Optional.empty(),
			List.of());
	}

	/**
	 * Records a trial's verdict, naming the judge whose verdict counts and the comparison of a candidate judge with
	 * the frozen judge. Otherwise as the overload without them.
	 *
	 * @param key the logical trial
	 * @param testCase the trial's test case
	 * @param concurrency the number of trial sessions that ran once the trial's session started
	 * @param trial the trial session's result
	 * @param verdict the trial's label
	 * @param rationale the judge's rationale, preceded by the record of the failed tools when a built-in tool failed,
	 *   or that record alone when no judge ran
	 * @param failures the assertions that a failed trial failed, each with its behavior; empty for a pass
	 * @param triage the impact of a failed development trial, or {@code null} for any other trial
	 * @param judge the profile of the judge whose verdict decided the trial, or empty if built-in tools did
	 * @param shadows the comparisons of candidate judges with the frozen judge, empty if none judged the trial
	 * @throws IOException if the store or the worktree cannot be read or written, or a passing trial's project copies
	 *   cannot be deleted
	 */
	private void complete(TrialKey key, DrawnTestCase testCase, int concurrency, SessionResult.Completed trial,
		Verdict verdict, String rationale, List<FailedAssertion> failures, Triage triage, Optional<TrialProfile> judge,
		List<ShadowResult> shadows) throws IOException
	{
		MeasurementIdentity observed = observedIdentity(testCase, trial);
		TrialFiles files = new TrialFiles(trial.transcript(), trial.effects(), trial.initialProject());
		CampaignEvent.Complete complete = new CampaignEvent.Complete(key, verdict, rationale, failures,
			triage, observed, trialInputTokens(trial), trial.responses(), files, judge, shadows, trial.endedEarly());
		boolean recorded = campaign.identity().differences(observed).isEmpty();
		if (recorded)
		{
			context.store().writeOutcome(campaignId, complete);
			evidence.observe(new AssumptionCheck.Observation(concurrency, verdict));
		}
		campaign = WorktreeCheck.adopt(context, campaign, complete);
		context.store().replaceSnapshot(campaign);
		if (recorded && verdict == Verdict.PASS)
			deleteProjects(trial);
	}

	/**
	 * Deletes a trial's effects and its copy of the initial project. Nothing reads a passing trial's project copies,
	 * and each holds a full copy of the trial's project.
	 *
	 * @param trial the trial session's result
	 * @throws IOException if either directory cannot be deleted
	 */
	static void deleteProjects(SessionResult.Completed trial) throws IOException
	{
		TemporaryDirectories.deleteRecursively(trial.effects());
		TemporaryDirectories.deleteRecursively(trial.initialProject());
	}

	/**
	 * Returns the trial's observed conditions. Shared campaigns record the trial's loaded sources alongside the
	 * assigned evaluator's other conditions in that cell. A campaign with an implicit evaluator records its loaded
	 * sources campaign-wide. Model, reasoning, and a configured tool-output limit belong to the trial's cell.
	 *
	 * @param testCase the trial's test case
	 * @param trial the trial session's result
	 * @return the conditions
	 */
	private MeasurementIdentity observedIdentity(DrawnTestCase testCase, SessionResult.Completed trial)
	{
		String cellId = testCase.cellId();
		MeasurementIdentity environment = context.environment();
		Map<MeasurementCondition, String> values = new EnumMap<>(MeasurementCondition.class);
		values.putAll(environment.values());
		Map<MeasurementCondition, String> cell = new EnumMap<>(MeasurementCondition.class);
		cell.putAll(environment.cells().getOrDefault(cellId, Map.of()));
		if (context.evaluationSessions().isEmpty())
			values.put(MeasurementCondition.PROMPT_SOURCES, trial.promptSources());
		else
			cell.put(MeasurementCondition.PROMPT_SOURCES, trial.promptSources());
		if (trial.model() != null)
			cell.put(MeasurementCondition.MODEL, trial.model());
		if (trial.reasoning() != null)
			cell.put(MeasurementCondition.REASONING, trial.reasoning());
		int toolOutputTokenLimit = campaign.contract().findCell(cellId).orElseThrow().profile().toolOutputTokenLimit();
		if (toolOutputTokenLimit > 0)
			cell.put(MeasurementCondition.TOOL_OUTPUT_LIMIT, String.valueOf(toolOutputTokenLimit));
		return new MeasurementIdentity(values, Map.of(cellId, cell));
	}

	/**
	 * Indicates whether a candidate commitment or calibration failure was recorded. Commits the working candidate if the
	 * campaign meets the commit gate, calibrating the attempt's trial cap first and saving the control source that the
	 * attempt's control trials run on.
	 *
	 * @return {@code true} if a commit or a calibration failure was recorded
	 * @throws IOException if the store or the control source cannot be written
	 */
	private boolean commitIfDue() throws IOException
	{
		if (!CommitGate.isCommitDue(campaign))
			return false;
		CampaignEvent event;
		try
		{
			FileInventory fork = context.overlays().require(campaign.incumbent().snapshot()).fork();
			Overlay control = ControlSource.of(context.workspace(), fork,
				campaign.header().root().relativize(campaign.header().target()), campaign.contract().projectRemovals(),
				context.json());
			context.overlays().save(control);
			event = new CampaignEvent.Commit(context.calibrator().calibrate(
				ErrorBudget.certificationLevel(campaign.nextCertificationIndex()),
				campaign.contract().minimumPassRate()), context.random().nextLong(), control.identity());
		}
		catch (CapCalibrationException e)
		{
			event = new CampaignEvent.CalibrationFailed(e.getMessage());
		}
		record(event);
		return true;
	}

	/**
	 * Starts the session that writes the test cases of the first failure group whose reproduction round awaits
	 * values. One such session runs at a time, so each one knows every test case written before it.
	 *
	 * @param now the current time
	 * @return whether the session was started or failed to start
	 */
	private boolean startValues(Instant now)
	{
		if (!isAdmissible() || hasValuesSession() || freeCapacity() <= 0 || !ownerAllowsAdmission(now))
			return false;
		Optional<CertificationAttempt> reproducing = campaign.reproducing();
		if (reproducing.isEmpty())
			return false;
		CertificationAttempt attempt = reproducing.get();
		List<FailureGroup> groups = attempt.groups();
		int number = 0;
		for (int i = 0; i < groups.size() && number == 0; ++i)
		{
			if (groups.get(i).awaitsValues())
				number = i + 1;
		}
		if (number == 0)
			return false;
		SessionRequest request = context.values().request(campaign.contract(), campaign.developmentTestCases(),
			attempt.index(), attempt.group(number));
		SessionHandle handle;
		try
		{
			handle = context.sessions().start(request);
		}
		catch (IOException e)
		{
			infrastructureFailure = "The session that writes reproduction values could not start: " + describe(e);
			return true;
		}
		register(new InFlight.Values(attempt.index(), number, handle));
		return true;
	}

	/**
	 * Indicates whether a session that writes reproduction values is running.
	 *
	 * @return {@code true} if the session is running
	 */
	private boolean hasValuesSession()
	{
		for (InFlight session : inFlight.values())
		{
			if (session instanceof InFlight.Values)
				return true;
		}
		return false;
	}

	/**
	 * Consumes the end of a session that writes reproduction values. Valid test cases become the failure group's
	 * current round, whose reproduction trials then run; exhaustion marks the group not reproduced, as after its
	 * round limit. A response that is still rejected after the session's correction turn, or a failed session, is an
	 * infrastructure failure. The result is ignored if its group's round does not await values when the session ends.
	 *
	 * @param values the session
	 * @param result the session's result, or {@code null} if the session failed with an exception
	 * @param failure the exception, or {@code null}
	 * @throws IOException if the store cannot be written
	 */
	private void valuesEnded(InFlight.Values values, SessionResult result, Throwable failure)
		throws IOException
	{
		Optional<CertificationAttempt> reproducing = campaign.reproducing();
		if (reproducing.isEmpty() || reproducing.get().index() != values.attempt() ||
			!reproducing.get().group(values.group()).awaitsValues())
		{
			return;
		}
		FailureGroup group = reproducing.get().group(values.group());
		switch (result)
		{
			case null -> infrastructureFailure = "The session that writes reproduction values failed: " +
				describe(failure);
			case SessionResult.Completed completed ->
			{
				ValuesPrompt.Result response;
				try
				{
					response = context.values().testCases(completed, campaign.contract(),
						campaign.developmentTestCases(), values.attempt(), group);
				}
				catch (InvalidProposalException e)
				{
					infrastructureFailure = "The reproduction values were rejected: " + String.join(" ", e.problems());
					return;
				}
				switch (response)
				{
					case ValuesPrompt.Cases cases ->
						record(new CampaignEvent.ReproductionValues(values.attempt(), values.group(), cases.testCases()));
					case ValuesPrompt.Exhausted _ ->
						record(new CampaignEvent.ExhaustReproductionValues(values.attempt(), values.group()));
				}
			}
			// The session starts again once the harness's shared hold ends, or once the user runs the command again
			case SessionResult.RateLimited _, SessionResult.Refused _, SessionResult.LaunchRefused _ ->
			{
			}
			case SessionResult.Interrupted _ -> infrastructureFailure =
				"The session that writes reproduction values was interrupted";
			case SessionResult.Failed failed -> infrastructureFailure =
				"The session that writes reproduction values failed: " + failed.reason();
		}
	}

	/**
	 * Starts the round's prompt authors within the available session capacity, concurrently when the frozen policy is
	 * weak. Weak prompt authors wait for already assigned development trials to settle so every attempt receives the
	 * same brief.
	 *
	 * @param now the current time
	 * @return whether a prompt author session was started or failed to start
	 * @throws IOException if the workspace or reservation cannot be read or written
	 */
	private boolean startPromptAuthor(Instant now) throws IOException
	{
		boolean started = false;
		while (isAdmissible() && campaign.development().round() != null && campaign.development().
			promptAuthor() == null && promptAuthorFailures < PROMPT_AUTHOR_FAILURE_LIMIT && freeCapacity() > 0 &&
			ownerAllowsAdmission(now))
		{
			Round round = campaign.development().round();
			if (round.weak() && campaign.trials().stream().anyMatch(trial -> trial.key().purpose() == Purpose.DEVELOPMENT))
				break;
			if (!round.weak() && hasPromptAuthorSession())
				break;
			Optional<String> cell = round.nextCell();
			if (round.rankApproaches() && cell.isPresent() && !round.approachOrders().containsKey(cell.get()))
			{
				started = startRanking(cell.get()) || started;
				break;
			}
			Optional<Entry<Integer, String>> reservation = reservePromptAuthor();
			if (reservation.isEmpty())
				break;

			startPromptAuthorSession(reservation.get().getKey(), reservation.get().getValue());
			started = true;
			if (!round.weak())
				break;
		}
		return started;
	}


	/**
	 * Starts or retries one cell's ranking while leaving all its prompt author slots unreserved.
	 *
	 * @param cell the addressed cell
	 * @return whether a ranking launch was attempted
	 * @throws IOException if campaign state or its working overlay cannot be read or written
	 */
	private boolean startRanking(String cell) throws IOException
	{
		boolean running = inFlight.values().stream().anyMatch(session -> session instanceof InFlight.Ranking ranking &&
			ranking.cell().equals(cell));
		if (running)
			return false;
		SessionRequest request = rankingRequests.get(cell);
		if (request == null)
		{
			Overlay overlay = context.overlays().require(campaign.development().working().snapshot());
			PromptAuthorBrief brief = PromptAuthorBrief.of(campaign, cell, PromptAuthorApproach.CORRECT_INSTRUCTION,
				overlay.fork(), "", Map.of());
			request = context.ranking().request(brief, campaign.optimization());
			rankingRequests.put(cell, request);
		}
		int attempt = rankingFailures.getOrDefault(cell, 0) + 1;
		try
		{
			SessionHandle handle = context.sessions().start(request);
			register(new InFlight.Ranking(cell, request, attempt, handle));
		}
		catch (IOException e)
		{
			rankingFailed(cell, attempt, "The ranking session could not start: " + describe(e));
		}
		return true;
	}

	/**
	 * Adopts a valid ranking, retries an invalid result, or freezes a fallback after three failures.
	 *
	 * @param ranking the session
	 * @param result  its result, or null if it failed with an exception
	 * @param failure its exception, or null
	 * @throws IOException if the decision cannot be persisted
	 */
	private void rankingEnded(InFlight.Ranking ranking, SessionResult result, Throwable failure) throws IOException
	{
		Round round = campaign.development().round();
		if (round == null || round.approachOrders().containsKey(ranking.cell()))
			return;
		String reason;
		switch (result)
		{
			case SessionResult.Completed completed ->
			{
				Optional<ApproachOrder> order = context.ranking().order(completed, ranking.cell(), campaign.optimization());
				if (order.isPresent())
				{
					record(new CampaignEvent.RankApproaches(ranking.cell(), order.get()));
					rankingRequests.remove(ranking.cell());
					rankingFailures.remove(ranking.cell());
					return;
				}
				reason = "The ranking output does not match its result schema";
			}
			case SessionResult.RateLimited _, SessionResult.Refused _, SessionResult.LaunchRefused _ ->
			{
				return;
			}
			case SessionResult.Interrupted _ -> reason = "The ranking session was interrupted";
			case SessionResult.Failed failed -> reason = failed.reason();
			case null -> reason = "The ranking session failed: " + describe(failure);
		}
		rankingFailed(ranking.cell(), ranking.attempt(), reason);
	}

	/**
	 * Counts a failed ranking without affecting the campaign's prompt author failure allowance.
	 *
	 * @param cell    the addressed cell
	 * @param attempt the failed attempt, from one
	 * @param reason  the last failure
	 * @throws IOException if the fallback cannot be persisted
	 */
	private void rankingFailed(String cell, int attempt, String reason) throws IOException
	{
		rankingFailures.put(cell, attempt);
		if (attempt < TRIAGE_ATTEMPTS)
			return;
		int before = campaign.development().round().number();
		if (before == 0)
			before = Integer.MAX_VALUE;
		int earlier = campaign.optimization().promptAuthorAttempts(cell, before);
		record(new CampaignEvent.RankApproaches(cell, ApproachOrder.fallback(earlier,
			"Ranking failed three times; using declaration-order rotation. Last failure: " + reason)));
		rankingRequests.remove(cell);
		rankingFailures.remove(cell);
	}

	/**
	 * Finds an unfinished prompt author reservation whose session is absent, or reserves the next unstarted attempt.
	 *
	 * @return the reservation in launch order, or empty when every slot has a session or has been submitted
	 * @throws IOException if a new reservation cannot be persisted
	 */
	private Optional<Entry<Integer, String>> reservePromptAuthor() throws IOException
	{
		Round round = campaign.development().round();
		for (Entry<Integer, String> entry : round.pendingPromptAuthorAttempts().entrySet())
		{
			if (!isPromptAuthorRunning(entry.getKey()))
				return Optional.of(entry);
		}
		Optional<String> cell = round.nextCell();
		if (cell.isEmpty())
			return Optional.empty();

		record(new CampaignEvent.StartPromptAuthorAttempt(cell.get()));
		return campaign.development().round().pendingPromptAuthorAttempts().entrySet().stream().
			filter(entry -> !isPromptAuthorRunning(entry.getKey())).findFirst();
	}

	/**
	 * Indicates whether a prompt author reservation has a running session in this slice.
	 *
	 * @param number the reserved attempt number
	 * @return whether that session is running
	 */
	private boolean isPromptAuthorRunning(int number)
	{
		return inFlight.values().stream().anyMatch(session -> session instanceof InFlight.PromptAuthor promptAuthor &&
			promptAuthor.number() == number);
	}

	/**
	 * Launches an already persisted prompt author reservation from the unchanged working candidate and its frozen
	 * evidence.
	 *
	 * @param number the reserved attempt number
	 * @param cell the addressed cell
	 * @throws IOException if the workspace or overlay cannot be read or written
	 */
	private void startPromptAuthorSession(int number, String cell) throws IOException
	{
		Candidate working = campaign.development().working();
		Overlay overlay = context.overlays().require(working.snapshot());
		Set<Path> readOnly = Set.of();
		if (campaign.isConfirmed())
			readOnly = Set.copyOf(campaign.contract().referencedFiles());
		Path copy = context.workspace().prepareAuthoringCopy(overlay, readOnly);
		try
		{
			FileInventory before = context.workspace().scanAuthoringCopy(copy);
			Overlay incumbent = context.overlays().require(campaign.incumbent().snapshot());
			String edits = CampaignEdits.of(context.workspace(), incumbent, overlay, context.promptSources());
			Map<Integer, String> sections = renderFailureSections();
			PromptAuthorBrief brief = PromptAuthorBrief.of(campaign, number, overlay.fork(), edits, sections);
			SessionRequest request = context.promptAuthor().request(brief, copy);
			SessionHandle handle = context.sessions().start(request);
			register(new InFlight.PromptAuthor(number, campaign.lineage().number(), cell, working, overlay, copy,
				before, brief, handle));
		}
		catch (IOException e)
		{
			context.workspace().deleteAuthoringCopy(copy);
			promptAuthorFailed("The prompt author session could not start: " + describe(e));
		}
	}

	/**
	 * Returns the paths that a staged source leaves out so that a trial cannot read the prompt tests.
	 *
	 * @return the confirmed contract's prompt test directories, cited regression scenarios and the shared workspace file
	 *   directories that the cited scenarios name, relative to the project
	 * @throws IOException if a cited scenario cannot be read
	 */
	private Set<Path> excludedTests() throws IOException
	{
		if (!campaign.isConfirmed())
			return Set.of();
		Path root = campaign.header().root();
		Path target = root.relativize(campaign.header().target());
		return PromptTestLocations.excluded(campaign.contract(), target, root);
	}

	/**
	 * Returns the files of a candidate that a staged source holds, so that a trial's project holds only the files that
	 * load the prompt system.
	 *
	 * @return the campaign's base selection, which holds the contract's in-project dependents once a contract is
	 *   confirmed
	 */
	private SourceSelection trialSelection()
	{
		Harness harness = campaign.header().harness();
		Set<Path> loaderConfiguration = context.editableFiles().loaderConfiguration();
		if (!campaign.isConfirmed())
		{
			return TrialSelection.base(harness, context.promptSources(), loaderConfiguration,
				campaign.pluginsFor(harness).orElse(List.of()));
		}
		Set<Harness> evaluators = campaign.header().evaluationHarnesses();
		List<TrialPlugin> plugins = evaluators.stream().
			flatMap(evaluator -> campaign.pluginsFor(evaluator).orElse(List.of()).stream()).distinct().toList();
		return TrialSelection.base(evaluators, context.promptSources(), loaderConfiguration, campaign.contract(), plugins);
	}

	/**
	 * Renders the evidence section of each of the working candidate's development failures, as a judge receives it,
	 * against the project as the failure's trial started. A failure whose trial's transcript, effects or initial
	 * project are no longer retained has no section.
	 *
	 * @return each rendered section, keyed by the failure's index in the working candidate's development failures
	 * @throws IOException if a retained trial's evidence cannot be read
	 */
	private Map<Integer, String> renderFailureSections() throws IOException
	{
		List<Failure> failures = campaign.development().failures();
		Map<Integer, String> sections = new HashMap<>();
		for (int index = 0; index < failures.size(); ++index)
		{
			Failure failure = failures.get(index);
			TrialFiles files = failure.files();
			if (Files.isRegularFile(files.transcript()) && Files.isDirectory(files.effects()) &&
				Files.isDirectory(files.initialProject()))
			{
				SessionEvidence activity = trialPort(failure.testCase().cellId()).readEvidence(files.transcript());
				sections.put(index, EvidenceSection.render(activity, files.transcript(), files.effects(),
					files.initialProject()));
			}
		}
		return sections;
	}

	/**
	 * Saves and starts the next reduction, or promotes the last passing reduction after all groups fail.
	 *
	 * @return whether the search advanced
	 * @throws IOException if an overlay, snapshot or worktree cannot be read or written
	 */
	private boolean advanceMinimality() throws IOException
	{
		if (!isDrained())
			return false;
		Campaign updated = MinimalityAdvancement.advance(context, campaign);
		if (updated == campaign)
			return false;
		Candidate previous = campaign.development().working();
		if (!updated.development().working().equals(previous))
			updated = WorktreeCheck.verify(context, updated, previous);
		campaign = updated;
		context.store().replaceSnapshot(campaign);
		return true;
	}

	/**
	 * Indicates whether a prompt author session runs.
	 *
	 * @return {@code true} if one runs
	 */
	private boolean hasPromptAuthorSession()
	{
		for (InFlight session : inFlight.values())
		{
			if (session instanceof InFlight.PromptAuthor)
				return true;
		}
		return false;
	}

	/**
	 * Consumes the end of a prompt author session and deletes the prompt author's copy.
	 *
	 * @param promptAuthor the session
	 * @param result the session's result, or {@code null} if the session failed with an exception
	 * @param failure the exception, or {@code null}
	 * @throws IOException if the store or the workspace cannot be read or written
	 */
	private void promptAuthorEnded(InFlight.PromptAuthor promptAuthor, SessionResult result, Throwable failure)
		throws IOException
	{
		try
		{
			switch (result)
			{
				case null -> promptAuthorFailed("The prompt author session failed: " + describe(failure));
				case SessionResult.Completed completed ->
				{
					submit(promptAuthor, completed);
				}
				// The prompt author starts again with the same brief once the harness's shared hold ends, or once the user
				// runs the command again
				case SessionResult.RateLimited _, SessionResult.Refused _, SessionResult.LaunchRefused _ ->
				{
				}
				case SessionResult.Interrupted _ -> promptAuthorFailed("The prompt author session was interrupted");
				case SessionResult.Failed failed -> promptAuthorFailed(failed.reason());
			}
		}
		finally
		{
			context.workspace().deleteAuthoringCopy(promptAuthor.copy());
		}
	}

	/**
	 * Validates a completed prompt author attempt against its starting snapshot and submits its candidate, then checks
	 * the edits that the prompt author reported needing against the editable files. An attempt with a forbidden
	 * operation or a malformed report contributes no candidate and counts as an infrastructure failure. A rejected
	 * manifest is retained and contributes no candidate. An attempt that classifies no kind routing or guidance offers
	 * its working snapshot, which is no candidate. A needed
	 * edit outside the editable files raises an {@code awaiting_user} decision that holds the warnings. A valid conflict
	 * report discards the candidate and pauses for the user's resolution.
	 *
	 * @param promptAuthor the session
	 * @param completed the session's result
	 * @throws IOException if the store, the overlays or the session's effects cannot be read or written
	 */
	private void submit(InFlight.PromptAuthor promptAuthor, SessionResult.Completed completed) throws IOException
	{
		Optional<PromptAuthorReport> report = context.promptAuthor().report(completed);
		if (report.isEmpty() || !namesContractRequirements(report.get().neededEdits()))
		{
			promptAuthorFailed("The prompt author's report of needed edits is malformed");
			return;
		}
		EditableFiles editableFiles = context.editableFiles();
		FileInventory fork = promptAuthor.overlay().fork();
		List<BlockedEdit> warnings = new ArrayList<>();
		for (NeededEdit edit : report.get().neededEdits())
			editableFiles.diagnose(edit.requirement(), edit.path(), edit.operation(), fork).ifPresent(warnings::add);

		// The session edits the runner's copy of the authoring copy, so its edits are in the effects directory
		FileInventory after = context.workspace().scanPromptAuthorEffects(promptAuthor.copy(), completed.effects());
		AttemptReview review = InventoryDiff.between(promptAuthor.before(), after).review(fork, editableFiles);
		if (!review.isPermitted())
		{
			promptAuthorFailed("The prompt author attempt made forbidden changes: " + review.forbidden());
			return;
		}
		List<String> unreceived = unreceivedFiles(completed.effects());
		if (!unreceived.isEmpty())
		{
			promptAuthorFailed("The prompt author attempt loads files that its trials do not receive: " +
				String.join(" ", unreceived));
			return;
		}
		Optional<Overlay> candidate = PromptAuthorDelta.apply(promptAuthor.overlay(), completed.effects(),
			review.changes());
		if (candidate.isEmpty())
		{
			promptAuthorFailed("A file in the prompt author's copy changed while CAT read it");
			return;
		}
		Optional<List<FileDelta>> changes = PromptAuthorDelta.changes(promptAuthor.overlay(), promptAuthor.copy(),
			completed.effects(), review.changes());
		if (changes.isEmpty())
		{
			promptAuthorFailed("A file in the prompt author's effects changed while CAT read it");
			return;
		}
		List<Hunk> hunks = changes.get().stream().flatMap(change -> Hunks.between(change).stream()).toList();
		Set<String> received = promptAuthor.brief().failureIds();
		Overlay incumbent = context.overlays().require(campaign.incumbent().snapshot());
		List<String> violations = report.get().manifest().violations(received, hunks, campaign.contract(),
			incumbent.snapshot(), confirmedContents(incumbent, report.get().conflicts()), report.get().conflicts(),
			promptAuthor.brief().soundFailures());
		PromptAuthorManifest manifest = report.get().manifest();
		record(new CampaignEvent.RetainPromptAuthorDiagnosis(new PromptAuthorDiagnosis(promptAuthor.number(),
			promptAuthor.lineage(), promptAuthor.cell(), promptAuthor.working().snapshot(), manifest.kinds(),
			manifest.hunks(), violations, completed.transcript(), completed.effects())));
		if (!violations.isEmpty())
		{
			promptAuthorFailed("The prompt author manifest is invalid: " + violations);
			return;
		}
		if (!report.get().conflicts().isEmpty())
		{
			if (campaign.lifecycle() == Lifecycle.ACTIVE && campaign.isConfirmed() && !campaign.revisionRequested())
				record(new CampaignEvent.FindConflict(report.get().conflicts()));
			return;
		}
		if (offersPromptAuthorAttempt(promptAuthor))
		{
			// An attempt that classified no kind routing or guidance offers its working snapshot, which is no candidate
			Sha256 snapshot = promptAuthor.working().snapshot();
			List<FileDelta> submitted = List.of();
			if (manifest.producesCandidate(hunks) &&
				!candidate.get().identity().equals(promptAuthor.overlay().identity()))
			{
				context.overlays().save(candidate.get());
				snapshot = candidate.get().identity();
				submitted = changes.get();
			}
			record(new CampaignEvent.SubmitPromptAuthorAttempt(promptAuthor.number(), promptAuthor.cell(), snapshot,
				submitted));
		}
		if (campaign.lifecycle() == Lifecycle.ACTIVE && campaign.isConfirmed() && !campaign.revisionRequested())
		{
			for (TestRevisionRequest request : testDefects(manifest, promptAuthor.brief()))
				record(new CampaignEvent.RequestTestRevision(request));
		}
		if (!warnings.isEmpty() && campaign.lifecycle() == Lifecycle.ACTIVE && campaign.isConfirmed() &&
			!campaign.revisionRequested())
		{
			record(new CampaignEvent.WarnBlockedEdits(warnings));
		}
	}

	/**
	 * Returns the files that load or run in a prompt author attempt's trials but that its trials do not receive: each
	 * project file that lies outside the campaign's trial selection and that not every prompt test places in its
	 * workspace, and each reference to a file that trials cannot receive.
	 *
	 * @param project the project as the prompt author session left it
	 * @return one description of each file, followed by how to give trials a project file that they do not receive, or
	 *   empty if trials receive every file that loads
	 * @throws IOException if the project cannot be read
	 */
	private List<String> unreceivedFiles(Path project) throws IOException
	{
		LoadedSources loaded = context.sessions().loadedSources(project, List.of());
		SourceSelection selection = trialSelection();
		Set<String> workspaceFiles = workspaceFilesOfEveryTest();
		List<String> unreceived = new ArrayList<>();
		boolean projectFile = false;
		for (DerivedSource source : loaded.trials())
		{
			Path path = Path.of(source.path());
			if (!PortablePaths.isRooted(path) && !selection.selects(path) && !workspaceFiles.contains(source.path()))
			{
				unreceived.add(source.path() + " is not among the files that trials receive.");
				projectFile = true;
			}
		}
		for (UnreachableReference reference : loaded.unreachable())
			unreceived.add(reference.describe());
		if (projectFile)
			unreceived.add(UNRECEIVED_FILE_ROUTE);
		return unreceived;
	}

	/**
	 * Returns the paths that every prompt test of the confirmed contract places in its trials' workspace, which every
	 * trial therefore receives whichever test it runs.
	 *
	 * @return the paths relative to the project, with {@code /} separators, or an empty set if no contract is
	 *   confirmed
	 */
	private Set<String> workspaceFilesOfEveryTest()
	{
		if (!campaign.isConfirmed())
			return Set.of();
		Set<String> common = new HashSet<>();
		boolean first = true;
		for (PromptTest test : campaign.contract().tests())
		{
			Set<String> paths = new HashSet<>();
			for (WorkspaceFile file : test.workspaceFiles())
				paths.add(file.path());
			if (first)
				common.addAll(paths);
			else
				common.retainAll(paths);
			first = false;
		}
		return common;
	}

	/**
	 * Returns a test revision request for each test that a test defect kind of a valid manifest names.
	 *
	 * @param manifest the manifest
	 * @param brief the prompt author's brief
	 * @return the requests, in the order that their tests first appear among the test defect kinds
	 */
	private static List<TestRevisionRequest> testDefects(PromptAuthorManifest manifest, PromptAuthorBrief brief)
	{
		Map<String, Failure> failures = brief.failuresById();
		Map<String, List<PromptAuthorKind>> kindsByTest = new LinkedHashMap<>();
		Map<String, Map<String, Failure>> failuresByTest = new LinkedHashMap<>();
		for (PromptAuthorKind kind : manifest.kinds())
		{
			if (kind.classification() != FailureKind.TEST_DEFECT)
				continue;
			for (String id : kind.failures())
			{
				Failure failure = failures.get(id);
				String test = failure.testCase().testId();
				List<PromptAuthorKind> kinds = kindsByTest.computeIfAbsent(test, _ -> new ArrayList<>());
				if (!kinds.contains(kind))
					kinds.add(kind);
				failuresByTest.computeIfAbsent(test, _ -> new LinkedHashMap<>()).put(id, failure);
			}
		}
		List<TestRevisionRequest> requests = new ArrayList<>();
		for (Map.Entry<String, List<PromptAuthorKind>> entry : kindsByTest.entrySet())
		{
			requests.add(new TestRevisionRequest(entry.getKey(), TestRevisionRequest.Trigger.TEST_DEFECT,
				entry.getValue(), failuresByTest.get(entry.getKey())));
		}
		return requests;
	}

	/**
	 * Reads quotation sources from the saved confirmed prompt system rather than the working candidate.
	 *
	 * @param incumbent the confirmed overlay
	 * @param conflicts the reports whose quotations need validation
	 * @return recorded file bytes keyed by resolved path; absent files remain absent for manifest validation
	 * @throws IOException if recorded content cannot be read
	 */
	private Map<Path, FileContent> confirmedContents(Overlay incumbent, List<PromptAuthorConflict> conflicts)
		throws IOException
	{
		Map<Path, FileContent> contents = new HashMap<>();
		for (PromptAuthorConflict conflict : conflicts)
		{
			for (PromptAuthorConflict.Quotation quotation : conflict.quotations())
			{
				Path target = incumbent.snapshot().resolve(quotation.path()).orElse(quotation.path());
				if (!contents.containsKey(target))
					context.workspace().readFile(incumbent, target).ifPresent(content -> contents.put(target, content));
			}
		}
		return Map.copyOf(contents);
	}

	/**
	 * Indicates whether each needed edit names a requirement of the confirmed contract.
	 *
	 * @param neededEdits the needed edits
	 * @return {@code true} if every requirement exists
	 */
	private boolean namesContractRequirements(List<NeededEdit> neededEdits)
	{
		Set<String> requirements = new HashSet<>();
		for (Requirement requirement : campaign.contract().requirements())
			requirements.add(requirement.id());
		for (NeededEdit edit : neededEdits)
		{
			if (!requirements.contains(edit.requirement()))
				return false;
		}
		return true;
	}

	/**
	 * Indicates whether the campaign still offers the prompt author attempt that a session made.
	 *
	 * @param promptAuthor the session
	 * @return {@code true} if the attempt may be submitted
	 */
	private boolean offersPromptAuthorAttempt(InFlight.PromptAuthor promptAuthor)
	{
		if (campaign.lifecycle() != Lifecycle.ACTIVE || !campaign.isConfirmed() || campaign.revisionRequested())
			return false;
		Development development = campaign.development();
		Round round = development.round();
		return round != null && development.promptAuthor() == null && development.working().
			equals(promptAuthor.working()) && promptAuthor.cell().equals(round.pendingPromptAuthorAttempts().
			get(promptAuthor.number()));
	}

	/**
	 * Records a failed prompt author session. The slice stops with an infrastructure failure once
	 * {@value #PROMPT_AUTHOR_FAILURE_LIMIT} prompt author sessions failed.
	 *
	 * @param reason why the session failed
	 */
	private void promptAuthorFailed(String reason)
	{
		++promptAuthorFailures;
		if (promptAuthorFailures >= PROMPT_AUTHOR_FAILURE_LIMIT)
		{
			infrastructureFailure = "The prompt author session failed " + PROMPT_AUTHOR_FAILURE_LIMIT +
				" times. Last failure: " + reason;
		}
	}

	/**
	 * Indicates whether a trial was admitted. Admits the trials that the scheduler plans, stopping before the first
	 * whose estimated duration would extend beyond the slice's deadline. Persists each assignment and the campaign
	 * snapshot recording the trials' starts before starting their sessions.
	 *
	 * @param now the current time
	 * @return {@code true} if a trial was admitted
	 * @throws IOException if the store, the overlays or the workspace cannot be read or written
	 */
	private boolean admit(Instant now) throws IOException
	{
		int free = freeCapacity();
		for (TrialKey key : trialRequests.keySet())
		{
			if (!hasLocalTrial(key) && !heldContinuations.contains(key) && findRunningTrial(key).isPresent())
				--free;
		}
		if (free <= 0)
			return false;
		List<LogicalTrial> admitted = new ArrayList<>();
		for (Admission admission : Scheduler.plan(campaign, now, free, this::evaluatorAllowsAdmission, heldContinuations))
		{
			Campaign next = campaign;
			LogicalTrial trial = switch (admission)
			{
				case Admission.Rerun rerun -> Reconciler.find(campaign, rerun.key()).orElseThrow();
				case Admission.Assign assign ->
				{
					next = Transitions.apply(campaign, new CampaignEvent.Assign(assign));
					yield next.trials().getLast();
				}
			};
			if (!context.settings().background() && !evidence.admits(now, deadline, findTimeLimit(trial.testCase())))
				break;
			context.store().writeAssignment(campaignId, trial);
			campaign = Transitions.apply(next, new CampaignEvent.Start(trial.key()));
			admitted.add(trial);
		}
		if (admitted.isEmpty())
			return false;
		context.store().replaceSnapshot(campaign);
		for (LogicalTrial trial : admitted)
			startTrial(trial, now, null);
		return true;
	}

	/**
	 * Finds a trial's time limit in the confirmed contract.
	 *
	 * @param testCase the trial's test case
	 * @return the time limit of the test case's prompt test
	 */
	private Duration findTimeLimit(DrawnTestCase testCase)
	{
		return campaign.contract().findTest(testCase.testId()).orElseThrow(() ->
			new AssertionError("The contract has no test " + testCase.testId())).timeLimit();
	}

	/**
	 * Reconciles requests without a local trial handle. The broker decides whether their slot can be reclaimed or
	 * must be left alone, and confirms the old launch is settled before the driver queues its replacement.
	 *
	 * @param now the time of this step
	 * @param canResume whether the slice can start a continuation
	 * @return whether a trial was started or queued again
	 * @throws IOException if the broker or campaign store cannot be read or written
	 */
	private boolean recoverTrials(Instant now, boolean canResume) throws IOException
	{
		heldContinuations.clear();
		boolean advanced = false;
		for (TrialRecovery original : List.copyOf(trialRequests.values()))
		{
			TrialKey key = original.key();
			if (hasLocalTrial(key))
				continue;
			LogicalTrial trial = findRunningTrial(key).orElse(null);
			RetainedTrialResponse response = retainedStatus(original);
			FailedContinuation failed = failedContinuations.get(key);
			if (failed != null)
			{
				advanced |= settleFailedContinuation(failed, response, now);
				continue;
			}
			if (trial != null && response.status() == RetainedTrialResponse.Status.READY)
			{
				TrialRecovery saved = context.store().readTrialRecovery(campaignId, key, original.attemptOrdinal()).
					orElseThrow(() -> new IOException("The recovery record disappeared for trial " + key));
				int completed = response.completedTurns().orElseThrow();
				if (saved.canResumePrefix(trial, completed))
				{
					if (!evaluatorAllowsAdmission(key.cell()))
					{
						heldContinuations.add(key);
						continue;
					}
					if (canResume && freeCapacity() > 0 && infrastructureFailure == null)
					{
						RetainedTrialClaim claim = new RetainedTrialClaim(original.requestId(),
							response.identity().orElseThrow(), completed);
						startTrial(trial, now, claim);
						advanced = true;
					}
					continue;
				}
			}
			if (settleTrial(response, true))
			{
				trialRequests.remove(key);
				if (trial != null)
				{
					fail(key, TrialAttemptFailure.INTERRUPTED, Reconciler.ABANDONED, now);
					advanced = true;
				}
			}
		}
		return advanced;
	}

	/**
	 * Discards a slot the native harness could not continue. The original launch and native session must still
	 * match. A successful claim can rotate the spawn generation, so the discard uses the newly observed identity.
	 *
	 * @param failed the guarded continuation and its reported failure
	 * @param response the broker's status for the original launch
	 * @param now the time of this step
	 * @return whether the original launch has been settled
	 * @throws IOException if the broker or the trial record cannot be read or written
	 */
	private boolean settleFailedContinuation(FailedContinuation failed, RetainedTrialResponse response, Instant now)
		throws IOException
	{
		InFlight.Trial trial = failed.trial();
		RetainedTrialClaim claim = trial.claim();
		if (!claim.requestId().equals(response.requestId()))
			throw new IOException("The broker's status does not match the failed continuation");
		if (response.identity().isPresent() &&
			!response.identity().orElseThrow().session().equals(claim.identity().session()))
		{
			return false;
		}
		if (!settleTrial(response, true))
			return false;
		TrialKey key = trial.key();
		if (findRunningTrial(key).isPresent())
		{
			recordTrialSession(trial, null, now);
			fail(key, TrialAttemptFailure.INFRASTRUCTURE, describe(failed.cause()), now);
		}
		trialRequests.remove(key);
		failedContinuations.remove(key);
		return true;
	}

	/**
	 * Determines whether this driver already owns the trial's session handle.
	 *
	 * @param key the trial's key
	 * @return whether the driver awaits that session's result
	 */
	private boolean hasLocalTrial(TrialKey key)
	{
		for (InFlight session : inFlight.values())
		{
			if (session instanceof InFlight.Trial trial && trial.key().equals(key))
				return true;
		}
		return false;
	}

	/**
	 * Asks the broker what currently owns the exact original request.
	 *
	 * @param original the original launch
	 * @return the broker's current status
	 * @throws IOException if the broker cannot confirm status for that request
	 */
	private RetainedTrialResponse retainedStatus(TrialRecovery original) throws IOException
	{
		return retainedTrial(RetainedTrialRequest.status(original.requestId()));
	}

	/**
	 * Checks for confirmed absence or asks the broker to discard the observed slot. An unsafe binding can have
	 * no startup generation if the broker died before issuing one. Discard still checks the original request
	 * and that no generation has appeared.
	 *
	 * @param status the broker's answer to a status request
	 * @param discardReady whether the caller cannot use the ready slot
	 * @return whether the broker confirms the original request no longer has a retained slot and cannot start, or has
	 *   left its slot untouched for the user to remove
	 * @throws IOException if the broker cannot answer a discard request or the stuck slot cannot be recorded
	 */
	private boolean settleTrial(RetainedTrialResponse status, boolean discardReady) throws IOException
	{
		if (status.status() == RetainedTrialResponse.Status.ABSENT ||
			status.status() == RetainedTrialResponse.Status.DISCARDED)
		{
			return true;
		}
		if (status.status() == RetainedTrialResponse.Status.STUCK)
		{
			// The slot stays as it is for the user to remove. The attempt that it held is discarded and runs again in
			// another slot.
			StuckSlots.record(context.lockFile(), status.stuckSlot().orElseThrow());
			return true;
		}
		if (status.status() == RetainedTrialResponse.Status.BUSY ||
			(status.status() == RetainedTrialResponse.Status.READY && !discardReady))
		{
			return false;
		}
		RetainedTrialResponse discarded = retainedTrial(RetainedTrialRequest.discard(status.requestId(),
			status.identity()));
		return discarded.status() == RetainedTrialResponse.Status.DISCARDED ||
			discarded.status() == RetainedTrialResponse.Status.ABSENT;
	}

	/**
	 * Reads the broker's answer and verifies it responds to the exact launch requested.
	 *
	 * @param request the status or discard request
	 * @return the broker's answer
	 * @throws IOException if the answer is unavailable or addresses another launch
	 */
	private RetainedTrialResponse retainedTrial(RetainedTrialRequest request) throws IOException
	{
		RetainedTrialResponse response = context.sessions().retainedTrial(request);
		if (!response.requestId().equals(request.requestId()))
			throw new IOException("The broker returned recovery status for another trial request");
		return response;
	}

	/**
	 * Stages a started trial's candidate and its copies of the trial plugins, then starts its session. A failure to
	 * start is an infrastructure failure after the broker settles any published request.
	 *
	 * @param trial the trial, whose start is persisted
	 * @param now the current time
	 * @param claim the claim for the same session, or null for a fresh launch
	 * @throws IOException if the store cannot be written
	 */
	private void startTrial(LogicalTrial trial, Instant now, RetainedTrialClaim claim) throws IOException
	{
		TrialKey key = trial.key();
		Path source;
		Overlay candidate;
		try
		{
			candidate = context.overlays().require(key.snapshot());
			source = context.workspace().stage(candidate, excludedTests(), trialSelection());
			staged.put(key.snapshot(), candidate.identity());
		}
		catch (IOException e)
		{
			trialStartFailed(trial, e, now);
			return;
		}
		Path target = campaign.header().root().relativize(campaign.header().target());
		StagedTarget.read(source, candidate.snapshot(), target);
		TrialProfile profile = campaign.contract().findCell(trial.testCase().cellId()).orElseThrow().profile();
		PromptTest test = campaign.contract().findTest(trial.testCase().testId()).orElseThrow();
		boolean control = key.purpose() == Purpose.CONTROL;
		SessionRequest request;
		try
		{
			Harness evaluator = evaluatorOf(key.cell());
			List<TrialPlugin> selected = campaign.pluginsFor(evaluator).orElse(List.of());
			List<TrialPluginInput> plugins = TrialPlugins.of(evaluator, selected, campaign.contract(), context.workspace(),
				source, control, context.json());
			request = new SessionRequest(SessionRole.TRIAL, key.purpose().part(), source,
				trial.testCase().turns(), List.of(), test.timeLimit(), profile,
				TestWorkspace.of(test, trial.testCase().testCase()), Optional.empty(), control, plugins);
		}
		catch (IOException e)
		{
			trialStartFailed(trial, e, now);
			return;
		}
		SessionHandle handle;
		try
		{
			handle = launchTrial(trial, test, request, claim);
		}
		catch (IOException e)
		{
			trialStartFailed(trial, e, now);
			return;
		}
		int concurrency = 1;
		for (InFlight session : inFlight.values())
		{
			if (session instanceof InFlight.Trial)
				++concurrency;
		}
		register(new InFlight.Trial(key, trial.testCase(), now, concurrency, handle, claim));
	}

	/**
	 * Starts the trial through its port, recording a fresh request before publication or restoring the observer for
	 * the broker's claimed session.
	 *
	 * @param trial the persisted trial assignment
	 * @param test the prompt test
	 * @param request the trial session's input
	 * @param claim the claim for the same session, or null for a fresh launch
	 * @return the session handle
	 * @throws IOException if the launch or its recovery state cannot be recorded
	 */
	private SessionHandle launchTrial(LogicalTrial trial, PromptTest test, SessionRequest request,
		RetainedTrialClaim claim) throws IOException
	{
		SessionPort sessions = trialPort(trial.key().cell());
		if (!sessions.recoversTrials())
		{
			return sessions.start(request.withTurnObserver(EarlyTrialEnd.forTest(test, trial.testCase().testCase(),
				sessions)));
		}
		int ordinal = TrialRecovery.attemptOrdinal(trial);
		TrialRecovery recovery;
		if (claim == null)
		{
			recovery = new TrialRecovery(trial.key(), ordinal, UUID.randomUUID(), 0, Map.of(), false);
			context.store().writeTrialRecovery(campaignId, recovery);
			trialRequests.put(trial.key(), recovery);
		}
		else
		{
			recovery = context.store().readTrialRecovery(campaignId, trial.key(), ordinal).orElseThrow(() ->
				new IOException("The recovery record disappeared for trial " + trial.key()));
		}
		Progress saved = new Progress(recovery.observerTurn(), recovery.settledAssertions(), recovery.endedEarly());
		EarlyTrialEnd observer = EarlyTrialEnd.forTest(test, trial.testCase().testCase(), sessions, saved,
			progress -> recordTrialProgress(recovery, progress));
		return sessions.startTrial(request.withTurnObserver(observer), recovery.requestId(), Optional.ofNullable(claim));
	}

	/**
	 * Returns the port that starts and reads trials in a contract cell.
	 *
	 * @param cellId the identifier of the cell, including its stress setting if present
	 * @return the assigned evaluator's port
	 */
	private SessionPort trialPort(String cellId)
	{
		Map<Harness, SessionPort> evaluators = context.evaluationSessions();
		if (evaluators.isEmpty())
			return context.sessions();
		return evaluators.get(evaluatorOf(cellId));
	}

	/**
	 * Returns the harness assigned to a trial, using the owner for an implicit evaluator.
	 *
	 * @param cellId the identifier of the trial's cell, including its stress setting if present
	 * @return the assigned evaluator
	 */
	private Harness evaluatorOf(String cellId)
	{
		if (context.evaluationSessions().isEmpty())
			return campaign.header().harness();
		Cell cell = campaign.contract().findCell(cellId).orElseThrow();
		return cell.evaluator().orElse(campaign.header().harness());
	}

	/**
	 * Persists an observer decision while this driver still owns the campaign lock. Session tasks can outlive
	 * their driver, so a callback after close must refuse the next turn.
	 *
	 * @param recovery the trial launch whose observer advanced
	 * @param progress the observer's decision
	 * @throws IOException if the trial's progress cannot be recorded
	 */
	private void recordTrialProgress(TrialRecovery recovery, Progress progress) throws IOException
	{
		synchronized (trialProgressLock)
		{
			if (closed)
				throw new IOException("The campaign driver closed before recording trial " + recovery.key());
			context.store().writeTrialRecovery(campaignId, new TrialRecovery(recovery.key(), recovery.attemptOrdinal(),
				recovery.requestId(), progress.completedTurn(), progress.settledAssertions(), progress.endedEarly()));
		}
	}

	/**
	 * Handles a failed start attempt. A published request may have started even when the client received no handle.
	 *
	 * @param trial the persisted trial assignment
	 * @param failure the start failure
	 * @param now the time of the failure
	 * @throws IOException if the broker or the campaign cannot be reconciled
	 */
	private void trialStartFailed(LogicalTrial trial, IOException failure, Instant now) throws IOException
	{
		TrialKey key = trial.key();
		String detail = "The trial session could not start: " + describe(failure);
		TrialRecovery recovery = trialRequests.get(key);
		if (recovery == null)
		{
			fail(key, TrialAttemptFailure.INFRASTRUCTURE, detail, now);
			return;
		}
		if (settleTrial(retainedStatus(recovery), false))
		{
			trialRequests.remove(key);
			fail(key, TrialAttemptFailure.INTERRUPTED, detail, now);
			return;
		}
		infrastructureFailure = detail;
	}

	/**
	 * Tracks a started session and posts its end to the event queue.
	 *
	 * @param session the session
	 */
	private void register(InFlight.Session session)
	{
		long token = nextToken;
		++nextToken;
		inFlight.put(token, session);
		session.handle().completion().whenComplete((result, failure) ->
			events.post(new SessionEnded(token, result, failure)));
	}

	/**
	 * Indicates whether delivery was attempted. Delivers the candidate that a finished campaign selected, or the prompt
	 * tests of an incumbent that the user kept, once per slice. Every delivery appends its labelled entry to the
	 * target's certification history and writes the confirmed prompt tests, whatever its label.
	 *
	 * @return {@code true} if a delivery was attempted
	 * @throws IOException if the store, the overlays or a file cannot be read or written
	 */
	private boolean deliver() throws IOException
	{
		DeliveryRequest request = campaign.delivery();
		boolean incumbentKept = campaign.isIncumbentKept();
		if (campaign.lifecycle() != Lifecycle.FINISHED || (request == null && !incumbentKept) || delivery != null)
			return false;
		Overlay selected;
		if (incumbentKept)
			selected = context.overlays().require(campaign.incumbent().snapshot());
		else
			selected = context.overlays().require(request.candidate().snapshot());
		Overlay working = context.overlays().require(campaign.development().working().snapshot());
		// A read-only external participant that changed after the fork makes the delivered system a different snapshot
		Set<Path> promptSources = new HashSet<>(context.promptSources());
		for (Path path : selected.fork().entries().keySet())
		{
			if (path.isAbsolute())
				promptSources.add(path);
		}
		CertificationRecord record = null;
		HistoryEntry entry;
		Path target = campaign.header().root().relativize(campaign.header().target());
		List<DeliveredTest> tests = DeliveredTest.of(campaign.contract(), campaign.developmentTestCases(), target);
		if (!incumbentKept && request.label() == Outcome.CERTIFIED)
		{
			record = CertificationRecord.of(campaign, campaign.attempt(request.attempt()), selected.snapshot(),
				context.promptSources());
			entry = record;
		}
		else
			entry = DeliveryEntry.of(campaign, request, selected.snapshot(), context.promptSources());
		DeliveryResult result = context.deliverer().deliver(campaignId, request, selected, working,
			promptSources, entry, tests);
		Applicability applicability = null;
		if (result instanceof DeliveryResult.Delivered delivered && incumbentKept)
			applicability = delivered.applicability();
		else if (result instanceof DeliveryResult.Delivered delivered)
		{
			Sha256 snapshot = request.candidate().snapshot();
			MeasurementIdentity current = campaign.identity().replaceWith(context.environment());
			Applicability measurement;
			if (request.attempt() > 0)
			{
				CertificationAttempt attempt = campaign.attempt(request.attempt());
				measurement = Applicability.of(attempt, snapshot, current,
					CertificationParameters.current(attempt.index(), campaign.contract().minimumPassRate()));
			}
			else
				measurement = Applicability.of(snapshot, campaign.identity(), snapshot, current);
			applicability = SliceReports.combine(delivered.applicability(), measurement);
		}
		CertifiedEnvironment environment = null;
		if (record != null && result instanceof DeliveryResult.Delivered)
			environment = CertifiedEnvironment.of(record, applicability.unchecked());
		delivery = new DeliveryReport(result, applicability, environment);
		return true;
	}

	/**
	 * Interrupts every session that still runs and returns its trial to the queue, to rerun later as the same
	 * logical trial. Prompt author copies are deleted. Every session is interrupted even if interrupting one fails.
	 *
	 * @param reason why the sessions are cancelled
	 * @param now the current time
	 * @throws IOException if a session cannot be interrupted, or the store or the workspace cannot be written
	 */
	private void cancel(String reason, Instant now) throws IOException
	{
		IOException failure = null;
		List<TrialKey> abandoned = new ArrayList<>();
		for (InFlight session : inFlight.values())
		{
			switch (session)
			{
				case InFlight.Trial trial ->
				{
					if (!trialRequests.containsKey(trial.key()))
						abandoned.add(trial.key());
				}
				case InFlight.Checks checks -> abandoned.add(checks.trial().key());
				case InFlight.Judge judge ->
				{
					abandoned.add(judge.judging().key());
					abandoned.addAll(waiters(judge.judging()));
				}
				case InFlight.Triage triage -> abandoned.add(triage.triaging().key());
				// The prompt author copy is cleaned up by interrupt(); prompt authors have no logical trial to queue.
				case InFlight.PromptAuthor _, InFlight.Values _, InFlight.Ranking _, InFlight.NearMiss _ ->
				{
				}
			}

			try
			{
				interrupt(session);
			}
			catch (IOException e)
			{
				if (failure == null)
					failure = e;
				else
					failure.addSuppressed(e);
			}
		}
		for (Judging judging : judgingQueue)
		{
			abandoned.add(judging.key());
			abandoned.addAll(waiters(judging));
		}
		for (Triaging triaging : triageQueue)
			abandoned.add(triaging.key());
		inFlight.clear();
		judgingQueue.clear();
		triageQueue.clear();
		nearMissQueue.clear();
		nearMissBatches.clear();
		Campaign before = campaign;
		for (TrialKey key : abandoned)
		{
			if (findRunningTrial(key).isPresent())
				campaign = Transitions.apply(campaign, new CampaignEvent.Fail(key, TrialAttemptFailure.INTERRUPTED, reason,
					now));
		}
		if (campaign != before)
			context.store().replaceSnapshot(campaign);
		if (failure != null)
			throw failure;
	}

	/**
	 * Interrupts the trial, judge and triage sessions whose logical trial the campaign discarded, and drops the
	 * judges and triages that wait for such a trial. Their trials have no outcome to record, so no failure is
	 * recorded either. The trials that waited for a dropped judge session look for their verdicts again. Every session
	 * is interrupted even if interrupting one fails.
	 *
	 * @param now the current time
	 * @throws IOException if a session cannot be interrupted, or the evidence, the store or the worktree cannot be read
	 *   or written
	 */
	private void discardRemovedTrials(Instant now) throws IOException
	{
		List<Judging> discarded = new ArrayList<>(judgingQueue.stream().filter(judging -> isRemoved(judging.key())).
			toList());
		judgingQueue.removeAll(discarded);
		triageQueue.removeIf(triaging -> isRemoved(triaging.key()));
		IOException failure = null;
		for (Iterator<InFlight> sessions = inFlight.values().iterator(); sessions.hasNext();)
		{
			InFlight session = sessions.next();
			TrialKey key = switch (session)
			{
				case InFlight.Trial trial -> trial.key();
				case InFlight.Checks checks -> checks.trial().key();
				case InFlight.Judge judge -> judge.judging().key();
				case InFlight.Triage triage -> triage.triaging().key();
				case InFlight.PromptAuthor _, InFlight.Values _, InFlight.Ranking _, InFlight.NearMiss _ -> null;
			};
			if (key == null || !isRemoved(key))
				continue;
			if (session instanceof InFlight.Judge judge)
				discarded.add(judge.judging());
			// The session's late result is ignored
			sessions.remove();
			try
			{
				interrupt(session);
			}
			catch (IOException e)
			{
				if (failure == null)
					failure = e;
				else
					failure.addSuppressed(e);
			}
		}
		// The trials that waited for a discarded trial's judge session look again, and run their own
		for (Judging judging : discarded)
			release(judging, now);
		if (failure != null)
			throw failure;
	}

	/**
	 * Returns the trials that wait for a judge session.
	 *
	 * @param judging the judged trial
	 * @return the waiting trials
	 */
	private static List<TrialKey> waiters(Judging judging)
	{
		if (judging.recording() == null)
			return List.of();
		return judging.recording().waiters().stream().map(waiter -> waiter.trial().pending().key()).toList();
	}

	/**
	 * Indicates whether the campaign no longer holds a logical trial.
	 *
	 * @param key the trial's key
	 * @return {@code true} if the campaign discarded the trial
	 */
	private boolean isRemoved(TrialKey key)
	{
		return Reconciler.find(campaign, key).isEmpty();
	}

	/**
	 * Interrupts a session and deletes its prompt author copy even if the interrupt fails. If both operations fail, the
	 * cleanup failure is suppressed on the interrupt failure.
	 *
	 * @param session the running session
	 * @throws IOException if the interrupt cannot be delivered or the prompt author copy cannot be deleted
	 */
	private void interrupt(InFlight session) throws IOException
	{
		if (session instanceof InFlight.Checks checks)
		{
			interruptChecks(checks.worker());
			return;
		}
		if (session instanceof InFlight.PromptAuthor promptAuthor)
		{
			Closeable cleanup = () -> context.workspace().deleteAuthoringCopy(promptAuthor.copy());
			try (cleanup)
			{
				promptAuthor.handle().interrupt();
			}
			return;
		}
		((InFlight.Session) session).handle().interrupt();
	}

	/**
	 * Interrupts a check evaluation and lets its worker remove the sandbox and its temporary files.
	 *
	 * @param worker the evaluation thread
	 * @throws IOException if the worker cannot be joined
	 */
	private static void interruptChecks(Thread worker) throws IOException
	{
		worker.interrupt();
		try
		{
			if (!worker.join(CHECK_CLEANUP_LIMIT))
				throw new IOException("The interrupted check program evaluation did not stop");
		}
		catch (InterruptedException e)
		{
			Thread.currentThread().interrupt();
			throw new IOException("Interrupted while stopping a check program evaluation", e);
		}
	}

	/**
	 * Ends the slice: deletes the staged sources that no remaining work uses and reports the campaign.
	 *
	 * @return the step
	 * @throws IOException if the workspace or the overlays cannot be read or written
	 */
	private Step stop() throws IOException
	{
		stopped = true;
		Set<Sha256> used = new HashSet<>();
		used.add(campaign.incumbent().snapshot());
		used.add(campaign.development().working().snapshot());
		if (campaign.development().promptAuthor() != null)
			used.add(campaign.development().promptAuthor().snapshot());
		campaign.runningAttempt().ifPresent(attempt ->
		{
			used.add(attempt.candidate().snapshot());
			used.add(attempt.control());
		});
		for (LogicalTrial trial : campaign.trials())
			used.add(trial.key().snapshot());
		for (Entry<Sha256, Sha256> entry : staged.entrySet())
		{
			if (!used.contains(entry.getKey()))
				context.workspace().deleteStaged(entry.getValue());
		}
		staged.keySet().retainAll(used);
		return new Step.Stopped(result());
	}

	/**
	 * Records the working and incumbent snapshots' observed sizes of the target prompt file.
	 *
	 * @param snapshot the snapshot
	 * @throws IOException if the descriptive evidence cannot be persisted
	 */
	private void measurePrompt(Sha256 snapshot) throws IOException
	{
		PromptSize previous = campaign.optimization().promptSizes().get(snapshot);
		if (previous != null && previous.unavailable() == null)
			return;
		PromptSize size;
		try
		{
			Overlay overlay = context.overlays().require(snapshot);
			Path source = context.workspace().stage(overlay, excludedTests(), trialSelection());
			staged.put(snapshot, overlay.identity());
			Path target = campaign.header().root().relativize(campaign.header().target());
			size = PromptMeasurements.measure(source, overlay.snapshot(), target);
		}
		catch (SnapshotMismatchException e)
		{
			throw e;
		}
		catch (IOException e)
		{
			size = PromptSize.unavailable("The target prompt file could not be staged for measurement: " +
				e.getMessage());
		}
		record(new CampaignEvent.MeasurePrompt(snapshot, size));
	}

	/**
	 * Returns the trial session's reported input tokens, preserving absent usage.
	 *
	 * @param trial the completed trial session
	 * @return input tokens including cached input, or {@code null}
	 */
	private static Long trialInputTokens(SessionResult.Completed trial)
	{
		if (trial.usage() == null)
			return null;
		return trial.usage().input();
	}

	/**
	 * Returns the slice's result.
	 *
	 * @return the result
	 * @throws IOException if the working candidate's overlay cannot be read
	 */
	private SliceResult result() throws IOException
	{
		measurePrompt(campaign.development().working().snapshot());
		measurePrompt(campaign.incumbent().snapshot());
		Overlay working = context.overlays().require(campaign.development().working().snapshot());
		boolean symbolicLinks = !LinkReport.of(working.fork(), context.editableFiles()).entries().isEmpty();
		Instant sharedHoldUntil = context.sessions().sharedHoldUntil(context.clock().instant()).orElse(null);
		CertifiedEnvironment environment = null;
		if (delivery != null)
			environment = delivery.environment();
		StatusReport report = StatusReport.of(campaign,
			evidence.toReportEvidence(symbolicLinks, interrupted, infrastructureFailure).
				withSharedHoldUntil(sharedHoldUntil).withCertifiedEnvironment(environment));
		DeliveryResult delivered = null;
		if (delivery != null)
			delivered = delivery.result();
		boolean revisionWaits = campaign.lifecycle() == Lifecycle.ACTIVE && campaign.revisionRequested() &&
			campaign.pending() == null;
		report = SliceReports.ofSlice(report, delivered, revisionWaits && isDrained());
		if (revisionWaits && !isDrained() && StatusReport.REVISION_PENDING.equals(report.pending()))
		{
			// Trials that are still ending finish before the revision waits for the user, so the host calls again
			report = SliceReports.awaiting(report, new ReportStatus.Active(Status.RUNNING), null);
		}
		if (infrastructureFailure != null && report.status().label().equals("running"))
		{
			// A running status sends the host agent to run the campaign again at once, which meets the same failure
			report = SliceReports.awaiting(report, new ReportStatus.Active(Status.AWAITING_USER),
				infrastructureFailure + " Run the campaign again with `continue` to retry, or end it with `stop`.");
		}
		else if (context.settings().background() && report.status().label().equals("running"))
		{
			report = SliceReports.awaiting(report, new ReportStatus.Active(Status.AWAITING_USER),
				"The background driver paused because no work could be admitted. Use `status` or `stop`.");
		}
		if (!context.settings().background() && report.status().label().equals("running"))
		{
			List<String> longTests = campaign.contract().tests().stream().
				filter(test -> test.timeLimit().compareTo(context.settings().budget()) > 0).map(PromptTest::id).toList();
			if (!longTests.isEmpty())
				report = SliceReports.awaiting(report, report.status(),
					"These tests need the background driver because their time limits exceed the foreground slice: " + longTests);
		}
		return new SliceResult(report, delivery);
	}

	/**
	 * Describes an exception. A message that CAT wrote, which an {@link IOException} of CAT's or an exception of
	 * CAT's own types carries, says what went wrong and stands alone. The message of any other exception, such as a
	 * {@link NoSuchFileException}, which carries only the name of the file, does not, so its type's name
	 * comes first.
	 *
	 * @param failure the exception
	 * @return its message if CAT wrote it, its type's name and its message for any other exception, or its type's
	 *   name if it has no message
	 */
	static String describe(Throwable failure)
	{
		Throwable cause = sessionFailure(failure);
		String type = cause.getClass().getName();
		String message = cause.getMessage();
		if (message == null || message.isBlank())
			return type;
		if (cause.getClass() == IOException.class || type.startsWith("com.holdmyspot.cat."))
			return message;
		return type + ": " + message;
	}

	/**
	 * Unwraps an asynchronous completion failure.
	 *
	 * @param failure the completion failure, or null for a normal result
	 * @return its cause, or the supplied value when it has no completion wrapper
	 */
	private static Throwable sessionFailure(Throwable failure)
	{
		if (failure instanceof CompletionException && failure.getCause() != null)
			return failure.getCause();
		return failure;
	}

	/**
	 * A guarded continuation whose failure must be settled with the broker before the trial can run again.
	 *
	 * @param trial the continued trial and its claim
	 * @param cause the broker's failure from continuing the native session
	 */
	private record FailedContinuation(InFlight.Trial trial, RetainedTrialUnresumableException cause)
	{
	}
}
