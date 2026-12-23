package com.holdmyspot.cat.common.optimizer.execution;

import java.nio.file.NoSuchFileException;
import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.PortablePaths;
import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.optimizer.campaign.Admission;
import com.holdmyspot.cat.common.optimizer.campaign.ApproachOrder;
import com.holdmyspot.cat.common.optimizer.campaign.PromptAuthorApproach;
import com.holdmyspot.cat.common.optimizer.campaign.Applicability;
import com.holdmyspot.cat.common.optimizer.campaign.AuditEntry;
import com.holdmyspot.cat.common.optimizer.campaign.AuditLog;
import com.holdmyspot.cat.common.optimizer.campaign.AuditSampling;
import com.holdmyspot.cat.common.optimizer.campaign.AssumptionCheck;
import com.holdmyspot.cat.common.optimizer.campaign.Campaign;
import com.holdmyspot.cat.common.optimizer.campaign.PromptAuthorDiagnosis;
import com.holdmyspot.cat.common.optimizer.campaign.PromptSize;
import com.holdmyspot.cat.common.optimizer.campaign.OptimizationStage;
import com.holdmyspot.cat.common.optimizer.campaign.Purpose;
import com.holdmyspot.cat.common.optimizer.campaign.CampaignEvent;
import com.holdmyspot.cat.common.optimizer.campaign.Transitions;
import com.holdmyspot.cat.common.optimizer.campaign.Candidate;
import com.holdmyspot.cat.common.optimizer.campaign.PromptCertificationAttempt;
import com.holdmyspot.cat.common.optimizer.campaign.PromptCertificationRecord;
import com.holdmyspot.cat.common.optimizer.campaign.DeliveryEntry;
import com.holdmyspot.cat.common.optimizer.campaign.PromptCertificationParameters;
import com.holdmyspot.cat.common.optimizer.campaign.Choice;
import com.holdmyspot.cat.common.optimizer.campaign.DeliveryRequest;
import com.holdmyspot.cat.common.optimizer.campaign.Development;
import com.holdmyspot.cat.common.optimizer.campaign.Header;
import com.holdmyspot.cat.common.optimizer.campaign.FailedAssertion;
import com.holdmyspot.cat.common.optimizer.campaign.EvaluatorVerdict;
import com.holdmyspot.cat.common.optimizer.campaign.Failure;
import com.holdmyspot.cat.common.optimizer.campaign.FailureKind;
import com.holdmyspot.cat.common.optimizer.campaign.PromptAuthorKind;
import com.holdmyspot.cat.common.optimizer.campaign.TestRevisionRequest;
import com.holdmyspot.cat.common.optimizer.campaign.FailureGroup;
import com.holdmyspot.cat.common.optimizer.campaign.Harness;
import com.holdmyspot.cat.common.optimizer.campaign.HistoryEntry;
import com.holdmyspot.cat.common.optimizer.campaign.TrialFailureClass;
import com.holdmyspot.cat.common.optimizer.campaign.Lifecycle;
import com.holdmyspot.cat.common.optimizer.campaign.LogicalTrial;
import com.holdmyspot.cat.common.optimizer.campaign.MeasurementCondition;
import com.holdmyspot.cat.common.optimizer.campaign.MeasurementIdentity;
import com.holdmyspot.cat.common.optimizer.campaign.Outcome;
import com.holdmyspot.cat.common.optimizer.campaign.PendingDecision;
import com.holdmyspot.cat.common.optimizer.campaign.CommitGate;
import com.holdmyspot.cat.common.optimizer.campaign.Round;
import com.holdmyspot.cat.common.optimizer.campaign.Scheduler;
import com.holdmyspot.cat.common.optimizer.campaign.SessionUsageRecord;
import com.holdmyspot.cat.common.optimizer.campaign.TrialAttemptFailure;
import com.holdmyspot.cat.common.optimizer.campaign.TrialFiles;
import com.holdmyspot.cat.common.optimizer.campaign.TrialKey;
import com.holdmyspot.cat.common.optimizer.campaign.TrialState;
import com.holdmyspot.cat.common.optimizer.campaign.TrialFailureClassification;
import com.holdmyspot.cat.common.optimizer.campaign.Verdict;
import com.holdmyspot.cat.common.optimizer.contract.BuiltInToolResult;
import com.holdmyspot.cat.common.optimizer.contract.Cell;
import com.holdmyspot.cat.common.optimizer.contract.DerivedSource;
import com.holdmyspot.cat.common.optimizer.contract.EvidenceScope;
import com.holdmyspot.cat.common.optimizer.contract.TrialPlugin;
import com.holdmyspot.cat.common.optimizer.contract.AssertionEvaluatorTierResolution;
import com.holdmyspot.cat.common.optimizer.contract.Contract;
import com.holdmyspot.cat.common.optimizer.contract.Assertion;
import com.holdmyspot.cat.common.optimizer.contract.AssertionEvaluatorProfile;
import com.holdmyspot.cat.common.optimizer.contract.EvaluatedAssertion;
import com.holdmyspot.cat.common.optimizer.contract.Generator;
import com.holdmyspot.cat.common.optimizer.contract.InvalidProposalException;
import com.holdmyspot.cat.common.optimizer.contract.Requirement;
import com.holdmyspot.cat.common.optimizer.contract.RoleAgentResolution;
import com.holdmyspot.cat.common.optimizer.contract.PromptTest;
import com.holdmyspot.cat.common.optimizer.contract.PromptTestLocations;
import com.holdmyspot.cat.common.optimizer.contract.DrawnTestCase;
import com.holdmyspot.cat.common.optimizer.contract.RecordedTrial;
import com.holdmyspot.cat.common.optimizer.contract.TestWorkspace;
import com.holdmyspot.cat.common.optimizer.contract.TrialProfile;
import com.holdmyspot.cat.common.optimizer.contract.UndecidableToolException;
import com.holdmyspot.cat.common.optimizer.contract.WorkspaceFile;
import com.holdmyspot.cat.common.optimizer.evidence.CommandSummary;
import com.holdmyspot.cat.common.optimizer.evidence.EvidenceSection;
import com.holdmyspot.cat.common.optimizer.evidence.SessionEvidence;
import com.holdmyspot.cat.common.optimizer.delivery.DeliveredTest;
import com.holdmyspot.cat.common.optimizer.delivery.DeliveryResult;
import com.holdmyspot.cat.common.optimizer.execution.InFlight.Auditing;
import com.holdmyspot.cat.common.optimizer.execution.InFlight.Evaluating;
import com.holdmyspot.cat.common.optimizer.execution.InFlight.Pending;
import com.holdmyspot.cat.common.optimizer.execution.InFlight.Classifying;
import com.holdmyspot.cat.common.optimizer.execution.SessionEvents.Event;
import com.holdmyspot.cat.common.optimizer.execution.prompt.ValuesPrompt;
import com.holdmyspot.cat.common.optimizer.inventory.AttemptReview;
import com.holdmyspot.cat.common.optimizer.inventory.EditableFiles;
import com.holdmyspot.cat.common.optimizer.inventory.BlockedEdit;
import com.holdmyspot.cat.common.optimizer.inventory.FileInventory;
import com.holdmyspot.cat.common.optimizer.inventory.FileContent;
import com.holdmyspot.cat.common.optimizer.inventory.FileDelta;
import com.holdmyspot.cat.common.optimizer.inventory.Hunk;
import com.holdmyspot.cat.common.optimizer.inventory.Hunks;
import com.holdmyspot.cat.common.optimizer.inventory.UnifiedDiff;
import com.holdmyspot.cat.common.optimizer.inventory.InventoryDiff;
import com.holdmyspot.cat.common.optimizer.inventory.Overlay;
import com.holdmyspot.cat.common.optimizer.inventory.Sha256;
import com.holdmyspot.cat.common.optimizer.lint.LintRecord;
import com.holdmyspot.cat.common.optimizer.port.AssertionEvaluatorTiers;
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
import com.holdmyspot.cat.common.optimizer.report.PromptCertifiedEnvironment;
import com.holdmyspot.cat.common.optimizer.report.EnumNames;
import com.holdmyspot.cat.common.optimizer.report.ReportEvidence;
import com.holdmyspot.cat.common.optimizer.report.ReportStatus;
import com.holdmyspot.cat.common.optimizer.report.Status;
import com.holdmyspot.cat.common.optimizer.report.StatusReport;
import com.holdmyspot.cat.common.optimizer.report.TokenUsageProfile;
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

import java.io.IOException;
import java.io.UncheckedIOException;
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
import java.util.OptionalLong;
import java.util.Queue;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Advances one campaign during one bounded run, called a slice.
 * <p>
 * {@link #open(DriverContext, String) Opening} a driver takes the campaign's write lock and reconciles what an earlier
 * driver left behind. Each {@link #step()} then consumes the sessions that ended, evaluates and adopts their outcomes,
 * and starts the work that the campaign admits, in write-ahead order: an assignment is persisted
 * before its session starts, and an outcome before it is adopted. A step never blocks; {@link SliceRunner} waits
 * between steps.
 */
public final class Driver implements AutoCloseable
{
	/**
	 * Count the trial's session as an infrastructure failure after this many failed evaluator attempts.
	 */
	public static final int EVALUATOR_ATTEMPTS = 3;
	/**
	 * The number of trials per evaluated assertion that the campaign's audit seed draws at random for the xhigh-tier
	 * evaluator to audit, and the number that it audits whenever the assertion has no more candidate trials.
	 */
	public static final int AUDIT_SAMPLE = 59;
	/**
	 * Count a development failure as blocking after this many failed classifier attempts.
	 */
	public static final int CLASSIFIER_ATTEMPTS = 3;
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
	private final DriverContext context;
	private final CampaignLock lock;
	private final String campaignId;
	/**
	 * Writes the usage record of each nested session that this driver starts.
	 */
	private final SessionUsageRecorder usageRecorder;
	private final Instant sliceStart;
	private final Instant deadline;
	private final Instant graceEnd;
	/**
	 * The authentication that each evaluation harness's sessions take from the command's source home, read when the
	 * driver opened, for each harness whose port reports one. A resumed campaign may name another source home, so each
	 * trial session's record holds the authentication of the driver that ended it.
	 */
	private final Map<Harness, AuthenticationEvidence> harnessAuthentications;
	private final SessionEvents events = new SessionEvents();
	/**
	 * One future per session that the driver started, which completes when the session ends, whatever its outcome.
	 */
	private final Queue<CompletableFuture<Void>> sessionEnds = new ConcurrentLinkedQueue<>();
	private final Map<Long, InFlight> inFlight = new LinkedHashMap<>();
	private final Map<TrialKey, TrialRecovery> trialRequests;
	private final Map<TrialKey, FailedContinuation> failedContinuations = new HashMap<>();
	private final CertifiedEvaluators evaluators;
	private final Map<Harness, Instant> harnessHolds = new EnumMap<>(Harness.class);
	private final Set<Harness> refusedHarnesses = EnumSet.noneOf(Harness.class);
	private final Set<TrialKey> heldContinuations = new HashSet<>();
	private final Object trialProgressLock = new Object();
	private final List<Evaluating> evaluatingQueue = new ArrayList<>();
	private final List<Classifying> classifierQueue = new ArrayList<>();
	private final List<Auditing> auditQueue = new ArrayList<>();
	private AuditLog auditLog;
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
	 * @param harnessAuthentications the authentication of each trial harness whose port reports one
	 */
	private Driver(DriverContext context, CampaignLock lock, Reconciler.Recovery recovery, Instant sliceStart,
		Map<Harness, AuthenticationEvidence> harnessAuthentications) throws IOException
	{
		this.context = context;
		this.lock = lock;
		this.campaign = recovery.campaign();
		this.campaignId = campaign.header().id();
		this.usageRecorder = new SessionUsageRecorder(context.store(), campaignId);
		this.auditLog = context.store().readAuditLog(campaignId);
		this.evaluators = new CertifiedEvaluators(campaign.header().harness(), context.evaluatorTiers());
		this.trialRequests = new LinkedHashMap<>(recovery.requests());
		this.sliceStart = sliceStart;
		this.deadline = context.settings().deadline(sliceStart);
		this.graceEnd = context.settings().graceEnd(sliceStart);
		this.harnessAuthentications = Map.copyOf(harnessAuthentications);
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
	 * Reconciles the campaign and applies user events without starting a slice or resolving harness authentications.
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
	 * Rules against the certified evaluator on queued audit disagreements with one ruling text, which requests a revision
	 * of each ruled assertion's test. Takes ownership of the lock and releases it when done or on failure.
	 *
	 * @param context the driver's context with the campaign's stored measurement conditions
	 * @param campaignId the campaign's identifier
	 * @param lock the campaign's write lock
	 * @param entries the identifiers of the queue entries to rule on
	 * @param ruling the user's ruling text
	 * @throws NullPointerException if an argument is null
	 * @throws IllegalArgumentException if the queue holds no such entry or {@code ruling} is blank
	 * @throws IllegalStateException if the user already ruled on an entry, or the campaign's state does not permit a
	 *   test revision request
	 * @throws IOException if the store, worktree or nested session records cannot be read or written
	 */
	public static void ruleOnAudits(DriverContext context, String campaignId, CampaignLock lock, List<Integer> entries,
		String ruling) throws IOException
	{
		requireThat(entries, "entries").isNotNull();
		requireThat(ruling, "ruling").isNotBlank();
		try (Driver driver = open(context, campaignId, lock, null, false))
		{
			for (int entry : entries)
				driver.ruleOnAudit(entry, true, ruling);
		}
	}

	/**
	 * Reconciles the campaign under the lock and prepares the driver for the requested operation.
	 *
	 * @param context the driver's context
	 * @param campaignId the campaign's identifier
	 * @param lock the campaign's write lock, released if opening fails
	 * @param sliceStart when the slice began, or {@code null} if it begins now
	 * @param runningSlice whether to resolve the selected harnesses' authentication for trial launches
	 * @return the reconciled driver
	 * @throws IOException if the campaign cannot be reconciled or a required harness's source home cannot be read
	 */
	private static Driver open(DriverContext context, String campaignId, CampaignLock lock, Instant sliceStart,
		boolean runningSlice) throws IOException
	{
		try
		{
			Instant now = context.clock().instant();
			Campaign campaign = load(context, campaignId);
			Map<Harness, AuthenticationEvidence> authentications = Map.of();
			if (runningSlice)
			{
				Map<Harness, SessionPort> ports = harnessPorts(context, campaign.header());
				authentications = harnessAuthentications(ports);
			}
			Reconciler.Recovery recovery = Reconciler.reconcile(context, campaign, now);
			if (runningSlice)
			{
				// No session of this campaign runs yet, so the copies that an earlier slice left, for example when its
				// process ended abruptly, are no session's
				context.workspace().deleteAuthoringCopies();
			}
			Instant began = now;
			if (sliceStart != null)
				began = sliceStart;
			return new Driver(context, lock, recovery, began, authentications);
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
	 * Returns the ports of the trial harnesses that the campaign selected.
	 *
	 * @param context the driver's context with the harness ports
	 * @param header the campaign's header with the selected harnesses
	 * @return the port of each selected harness
	 * @throws IOException if the ports do not match the selection
	 */
	private static Map<Harness, SessionPort> harnessPorts(DriverContext context, Header header) throws IOException
	{
		Map<Harness, SessionPort> ports = context.evaluationSessions();
		if (ports.isEmpty())
			ports = Map.of(header.harness(), context.sessions());
		if (!header.evaluationHarnesses().equals(ports.keySet()))
			throw new IOException("Harness session ports do not match the campaign's evaluation harnesses");
		return ports;
	}

	/**
	 * Looks up the authentication that the sessions of trial harnesses take from the command's source home.
	 *
	 * @param ports the port of each harness
	 * @return the authentication of each harness whose port reports one
	 * @throws IOException if a source home refuses the sessions' launches or cannot be read
	 */
	private static Map<Harness, AuthenticationEvidence> harnessAuthentications(Map<Harness, SessionPort> ports)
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
	 * interrupt or at the end of the grace period, starts pending classifiers and evaluators, and before the slice's
	 * deadline starts the session that writes reproduction values after a failed prompt certification attempt, commits,
	 * starts a prompt author session and admits trials. Work whose logical trial the campaign discarded ends without an
	 * outcome.
	 *
	 * @return what follows
	 * @throws IllegalStateException if the driver is closed
	 * @throws IOException if the store, the workspace or a session cannot be read or written
	 */
	public Step step() throws IOException
	{
		requireOpen();
		usageRecorder.check();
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

		refreshHarnessHolds(now);
		boolean started = startClassifiers(now);
		started |= startEvaluators(now);
		started |= startAudits(now);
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
	 * campaign, deletes the slice's authoring copies together once every session that the driver started has ended, and
	 * releases its lock. A cancelled session only has been asked to stop, and may still use a copy, so the driver waits
	 * for the sessions to end for at most {@link SliceSettings#interruptWait()}, which is short because the slice has
	 * already spent its grace period, or a cancellation's, before it closes. The copies stay if a session has not ended
	 * by then, or if a session could not be interrupted; the next slice's open deletes them after it has ended the
	 * sessions that the earlier slice left.
	 *
	 * @throws IOException if a session cannot be interrupted, the authoring copies cannot be deleted, or the store or the
	 *   lock cannot be written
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
		try (lock)
		{
			if (!isDrained())
				cancel("The driver closed before the session ended", context.clock().instant());
			if (sessionsEnded())
				context.workspace().deleteAuthoringCopies();
		}
	}

	/**
	 * Waits, for at most the settings' interrupt wait, until every session that the driver started has ended.
	 *
	 * @return {@code true} if no session of the driver runs
	 */
	private boolean sessionsEnded()
	{
		sessionEnds.removeIf(CompletableFuture::isDone);
		if (sessionEnds.isEmpty())
			return true;
		CompletableFuture<Void> all = CompletableFuture.allOf(sessionEnds.toArray(CompletableFuture[]::new));
		try
		{
			all.get(context.settings().interruptWait().toNanos(), TimeUnit.NANOSECONDS);
			return true;
		}
		catch (TimeoutException | ExecutionException _)
		{
			return false;
		}
		catch (InterruptedException _)
		{
			Thread.currentThread().interrupt();
			return false;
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
	 * Indicates whether no session runs and no completed trial waits for its evaluator or classifier.
	 *
	 * @return {@code true} if nothing is in flight
	 */
	private boolean isDrained()
	{
		return inFlight.isEmpty() && evaluatingQueue.isEmpty() && classifierQueue.isEmpty() && auditQueue.isEmpty();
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
		return harnessHolds.values().stream().filter(end -> end.isAfter(now)).min(Instant::compareTo).orElse(now);
	}

	/**
	 * Reads active holds from the harness capacity ledgers and the owner's ledger for campaign support sessions.
	 *
	 * @param now the time of this step
	 * @throws IOException if a capacity ledger cannot be read
	 */
	private void refreshHarnessHolds(Instant now) throws IOException
	{
		Map<Harness, SessionPort> harnesses = context.evaluationSessions();
		if (harnesses.isEmpty())
			return;
		harnessHolds.clear();
		for (Map.Entry<Harness, SessionPort> harness : harnesses.entrySet())
		{
			if (!refusedHarnesses.contains(harness.getKey()))
			{
				harness.getValue().sharedHoldUntil(now).
					ifPresent(until -> harnessHolds.put(harness.getKey(), until));
			}
		}
		Harness owner = campaign.header().harness();
		if (!harnesses.containsKey(owner) && !refusedHarnesses.contains(owner))
			context.sessions().sharedHoldUntil(now).ifPresent(until -> harnessHolds.put(owner, until));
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
	 * Returns whether the assigned harness can start a trial of a cell.
	 *
	 * @param cellId the cell identifier
	 * @return whether the assigned harness admits sessions
	 */
	private boolean cellHarnessAllowsAdmission(String cellId)
	{
		return harnessAllowsAdmission(harnessOf(cellId));
	}

	/**
	 * Returns whether the harness is available to start a session in this slice.
	 *
	 * @param harness the harness that would start the session
	 * @return whether it has no active hold and has not refused requests after its longest hold
	 */
	private boolean harnessAllowsAdmission(Harness harness)
	{
		return !harnessHolds.containsKey(harness) && !refusedHarnesses.contains(harness);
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
	 * Consumes the end of a session.
	 *
	 * @param event the event
	 * @param now the current time
	 * @throws IOException if the store, the workspace or a session cannot be read or written
	 */
	private void handle(Event event, Instant now) throws IOException
	{
		InFlight session = inFlight.remove(event.token());
		// A cancelled session's late result is ignored
		if (session == null)
			return;
		SessionResult result = event.result();
		observeUsage(session, result);

		if (context.evaluationSessions().isEmpty())
		{
			if (result != null && (!result.windows().isEmpty() || liftsHoldCap(result, now)))
				record(new CampaignEvent.ObserveRateLimit(result.windows(), now));
			holdAdmissions(result);
		}
		else if (result instanceof SessionResult.Refused refused && refused.afterLongestHold())
		{
			Harness harness = campaign.header().harness();
			if (session instanceof InFlight.Trial trial)
				harness = harnessOf(trial.key().cell());
			refusedHarnesses.add(harness);
		}
		// Every later session is refused the same way until the user acts, so the slice stops with the refusal
		if (result instanceof SessionResult.LaunchRefused refused && infrastructureFailure == null)
			infrastructureFailure = refused.reason();
		switch (session)
		{
			case InFlight.Trial trial -> trialEnded(trial, result, event.failure(), now);
			case InFlight.Evaluator evaluator -> evaluatorEnded(evaluator.evaluating(), result, event.failure(), now);
			case InFlight.Auditor auditor -> auditEnded(auditor.auditing(), result, now);
			case InFlight.Classifier classifier -> classifierEnded(classifier.classifying(), result, event.failure());
			case InFlight.Ranking ranking -> rankingEnded(ranking, result, event.failure());
			case InFlight.PromptAuthor promptAuthor -> promptAuthorEnded(promptAuthor, result, event.failure());
			case InFlight.Values values -> valuesEnded(values, result, event.failure());
		}
	}

	/**
	 * Indicates whether a session that ended without reporting a rate-limit window shows that the harness serves
	 * sessions again, so that the window cap that a rejection set may lift one step.
	 *
	 * @param result the session's result
	 * @param now the current time
	 * @return {@code true} if the session completed and the campaign's throttle lifts its cap for a session that
	 *   completes now
	 */
	private boolean liftsHoldCap(SessionResult result, Instant now)
	{
		return result instanceof SessionResult.Completed && campaign.throttle().rampsAt(now);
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
	private void observeUsage(InFlight session, SessionResult result) throws IOException
	{
		if (!(result instanceof SessionResult.Completed completed) || completed.usage() == null)
			return;
		SessionRole role = switch (session)
		{
			case InFlight.Trial _ -> SessionRole.TRIAL;
			case InFlight.Evaluator _, InFlight.Auditor _ -> SessionRole.EVALUATOR;
			case InFlight.Classifier _ -> SessionRole.TRIAL_FAILURE_CLASSIFIER;
			case InFlight.Ranking _ -> SessionRole.PROMPT_APPROACH_RANKER;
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
		Harness harness = harnessOf(trial.key().cell());
		AuthenticationEvidence authentication = harnessAuthentications.get(harness);
		context.store().writeTrialSession(campaignId, trial.key(), new TrialSession(trial.startedAt(), now,
			trial.concurrency(), campaign.throttle(), windows, usage, commands, authentication));
		if (result instanceof SessionResult.Completed)
			record(new CampaignEvent.ObserveCommands(trial.key(), commands));
	}

	/**
	 * Consumes the end of a trial session. A completed session's built-in tools decide it or send it to its
	 * evaluator; any other result returns the trial to the queue.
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
	 * Runs a completed trial's built-in tools first. A failed tool whose {@code on_tool_failure} is {@code fail} fails
	 * its own assertion and no other, so the trial waits for an evaluator of every assertion that no passing or failing
	 * tool decided: the assertions without a {@code tool}, the assertions whose failed tool leaves them to the evaluator.
	 * The evaluator receives the tool results as evidence. A trial whose tools decide every assertion starts no
	 * evaluator: it passes with the record of its tools, or fails with the record of each failed tool, and a failed
	 * development trial waits for its classifier before the failure is recorded. A tool that the record cannot decide, or
	 * evidence that cannot be rendered, makes the attempt an infrastructure failure. A failure to read required trial
	 * evidence escapes.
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
		if (completed.timedOut())
		{
			failTimedOut(trial, test, completed, now);
			return;
		}
		new Generator(campaign.contract(), campaign.developmentTestCases()).validate(testCase);
		TrialEvidence evidence = TrialEvidence.read(trialPort(trial.key().cell()), completed);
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
		List<EvaluatedAssertion> evaluated = EvaluatedAssertion.of(test, campaign.contract().requirements(), results);
		if (evaluated.isEmpty())
		{
			decideWithoutEvaluator(trial, completed, results, now);
			return;
		}
		String section = "";
		if (evaluatorRendersEvidence())
		{
			Optional<String> rendered = renderEvidence(trial.key(), completed, now);
			if (rendered.isEmpty())
				return;
			section = rendered.get();
		}
		queueEvaluating(new Pending(trial.key(), testCase, completed, section, evaluated, results, trial.concurrency()),
			now);
	}

	/**
	 * Records a trial that CAT stopped at its time limit as a failed trial that names the time limit, without running
	 * its built-in tools or an evaluator on the partial evidence. The trial is an outcome, so it does not rerun. A failed
	 * development or race trial waits for its classifier before the failure is recorded.
	 *
	 * @param trial the trial session
	 * @param test the trial's prompt test
	 * @param completed the trial session's result, which the time limit ended
	 * @param now the current time
	 * @throws IOException if retained trial evidence, the store or the worktree cannot be read or written
	 */
	private void failTimedOut(InFlight.Trial trial, PromptTest test, SessionResult.Completed completed, Instant now)
		throws IOException
	{
		String record = TrialLimits.timeLimitRecord(test.timeLimit(), completed);
		if (trial.key().purpose() != Purpose.DEVELOPMENT && trial.key().purpose() != Purpose.RACE)
		{
			complete(trial.key(), trial.testCase(), trial.concurrency(), completed, Verdict.FAIL, record, List.of(), null);
			return;
		}
		Optional<String> section = renderEvidence(trial.key(), completed, now);
		if (section.isPresent())
		{
			classifierQueue.add(new Classifying(trial.key(), trial.testCase(), completed, section.get(), List.of(), record,
				List.of(), 1, trial.concurrency(), Optional.empty()));
		}
	}

	/**
	 * Records a trial whose built-in tools decided every assertion. A failed development or race trial waits for its
	 * classifier before the failure is recorded.
	 *
	 * @param trial the trial session
	 * @param completed the trial session's result
	 * @param results the results of the test's built-in tools
	 * @param now the current time
	 * @throws IOException if retained trial evidence, the store or the worktree cannot be read or written
	 */
	private void decideWithoutEvaluator(InFlight.Trial trial, SessionResult.Completed completed,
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
			classifierQueue.add(new Classifying(trial.key(), testCase, completed, section.get(), results, record, failures,
				1, trial.concurrency(), Optional.empty()));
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
	 * Queues the evaluator sessions of a completed trial. Each assertion is decided by the assertion evaluator that the
	 * contract records for it while the evaluator setting holds. When the contract records none, or the recorded
	 * evaluator no longer resolves to the model and effort that it was recorded with, the driver stops with a failure
	 * that names the test, the assertion and the harness.
	 * <p>
	 * The trial's evaluated assertions are grouped by evidence scope and certified evaluator, and each group is evaluated
	 * on its own, the {@code response} scope first.
	 *
	 * @param pending the completed trial
	 * @param now the current time
	 * @throws IOException if the evidence, the store or the worktree cannot be read or written, or an assertion
	 *   evaluator agent cannot be resolved
	 */
	private void queueEvaluating(Pending pending, Instant now) throws IOException
	{
		TrialEvaluations trial = new TrialEvaluations(pending, unitsOf(pending));
		for (TrialEvaluations.Unit unit : trial.units())
		{
			if (trial.isAbandoned())
				return;
			queueScope(trial, unit, now);
		}
	}

	/**
	 * Groups a trial's evaluated assertions by evidence scope and by the assertion evaluator that decides them.
	 *
	 * @param pending the completed trial
	 * @return the units, the {@code response} scope's first
	 * @throws IOException if an assertion evaluator agent cannot be resolved
	 */
	private List<TrialEvaluations.Unit> unitsOf(Pending pending) throws IOException
	{
		Contract contract = campaign.contract();
		String testId = pending.testCase().testId();
		List<TrialEvaluations.Unit> units = new ArrayList<>();
		for (EvidenceScope scope : EvidenceScope.values())
		{
			Map<AssertionEvaluatorProfile, List<EvaluatedAssertion>> byEvaluator = new LinkedHashMap<>();
			for (EvaluatedAssertion assertion : pending.assertions())
			{
				if (assertion.scope() != scope)
					continue;
				AssertionEvaluatorTierResolution resolution = evaluators.of(contract, testId, assertion.assertion().id());
				AssertionEvaluatorProfile evaluator = contract.evaluator().withResolution(resolution);
				EvaluatedAssertion decided = withTunedText(contract, testId, assertion);
				byEvaluator.computeIfAbsent(evaluator, _ -> new ArrayList<>()).add(decided);
			}
			for (Map.Entry<AssertionEvaluatorProfile, List<EvaluatedAssertion>> group : byEvaluator.entrySet())
				units.add(new TrialEvaluations.Unit(scope, group.getKey(), group.getValue()));
		}
		return units;
	}

	/**
	 * Returns an assertion with the text that its certified evaluator was tuned to, if the contract records one that is
	 * still certified.
	 *
	 * @param contract the campaign's contract
	 * @param testId the identifier of the assertion's test
	 * @param assertion the assertion with the text that the user wrote
	 * @return the assertion that the evaluator decides
	 * @throws IOException if an assertion evaluator agent cannot be resolved
	 */
	private EvaluatedAssertion withTunedText(Contract contract, String testId, EvaluatedAssertion assertion)
		throws IOException
	{
		Optional<String> tuned = evaluators.tunedText(contract, testId, assertion.assertion().id());
		if (tuned.isEmpty())
			return assertion;
		return new EvaluatedAssertion(assertion.assertion().withStatement(tuned.get()), assertion.requirement());
	}

	/**
	 * Queues the evaluator session of one unit of a completed trial.
	 * <p>
	 * An {@code actions} unit's verdicts are never looked up or recorded, so its evaluator always runs. For a
	 * {@code response} unit, the evaluator's stored verdicts of the trial's replies replace its session: a unit whose
	 * assertions all have one is decided with them. A unit whose missing verdicts a queued or running session of
	 * another trial decides waits for that session and then looks again. Otherwise the evaluator decides the missing
	 * assertions.
	 *
	 * @param trial the evaluating of the trial
	 * @param unit the unit
	 * @param now the current time
	 * @throws IOException if the evidence, the store or the worktree cannot be read or written
	 */
	private void queueScope(TrialEvaluations trial, TrialEvaluations.Unit unit, Instant now) throws IOException
	{
		EvidenceScope scope = unit.scope();
		List<EvaluatedAssertion> assertions = unit.assertions();
		Pending pending = trial.pending();
		AssertionEvaluatorProfile evaluator = unit.evaluator();
		if (scope == EvidenceScope.ACTIONS)
		{
			queueSession(trial, assertions, evaluator, null);
			return;
		}
		Map<String, VerdictKey> keys = keys(evaluator, pending, assertions);
		VerdictRecords verdicts = verdicts();
		Map<String, VerdictRecord> stored = new HashMap<>();
		Map<String, VerdictKey> missingKeys = new LinkedHashMap<>();
		List<EvaluatedAssertion> missing = new ArrayList<>();
		for (EvaluatedAssertion assertion : assertions)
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
		if (missing.isEmpty())
		{
			// Every assertion has a stored verdict, so no evaluator session runs
			Evaluating hit = new Evaluating(pending.key(), pending.testCase(), pending.evidence(), pending.evidenceSection(),
				assertions, pending.results(), 1, pending.concurrency(), evaluator,
				new Evaluating.Recording(assertions, Map.of(), stored, new ArrayList<>()), trial);
			evaluated(hit, merged(hit, stored), now);
			return;
		}
		Optional<Evaluating> running = evaluatingOf(missingKeys.values());
		if (running.isPresent())
		{
			running.get().recording().waiters().add(new Evaluating.Waiter(trial, unit));
			return;
		}
		queueSession(trial, missing, evaluator, new Evaluating.Recording(assertions, missingKeys, stored,
			new ArrayList<>()));
	}

	/**
	 * Queues the evaluator session of one evidence scope of a trial.
	 *
	 * @param trial the evaluating of the trial
	 * @param assertions the assertions that the session decides, all of one scope
	 * @param evaluator the evaluator
	 * @param recording the evaluator's stored verdicts, or {@code null} if the assertions are of the {@code actions}
	 *   scope
	 */
	private void queueSession(TrialEvaluations trial, List<EvaluatedAssertion> assertions,
		AssertionEvaluatorProfile evaluator,
		Evaluating.Recording recording)
	{
		Pending pending = trial.pending();
		evaluatingQueue.add(new Evaluating(pending.key(), pending.testCase(), pending.evidence(), pending.evidenceSection(),
			assertions, pending.results(), 1, pending.concurrency(), evaluator, recording, trial));
	}

	/**
	 * Returns the keys of a trial's {@code response} assertions under an evaluator.
	 *
	 * @param evaluator the evaluator
	 * @param pending the completed trial
	 * @param assertions the assertions, all of the {@code response} scope
	 * @return the key of each assertion by its identifier
	 */
	private Map<String, VerdictKey> keys(AssertionEvaluatorProfile evaluator, Pending pending,
		List<EvaluatedAssertion> assertions)
	{
		List<VerdictKey> keys = verdicts().keys(evaluator, pending.testCase(), assertions, pending.evidence());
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
			context.sessions().evaluatorVersion());
	}

	/**
	 * Returns the queued or running evaluator session that decides any of the keys, for a trial whose verdicts it would
	 * store.
	 *
	 * @param keys the keys
	 * @return the session's evaluated trial, or empty if none decides them
	 */
	private Optional<Evaluating> evaluatingOf(Collection<VerdictKey> keys)
	{
		List<Evaluating> candidates = new ArrayList<>(evaluatingQueue);
		for (InFlight session : inFlight.values())
		{
			if (session instanceof InFlight.Evaluator evaluator)
				candidates.add(evaluator.evaluating());
		}
		for (Evaluating evaluating : candidates)
		{
			if (evaluating.recording() != null && !isAbandoned(evaluating) &&
				findRunningTrial(evaluating.key()).isPresent() &&
				!Collections.disjoint(evaluating.recording().keys().values(), keys))
			{
				return Optional.of(evaluating);
			}
		}
		return Optional.empty();
	}

	/**
	 * Stores the verdicts of an evaluator session, unless verdicts are stored under their keys already, and returns the
	 * trial's evaluation from the verdicts that count: for each assertion, the first verdict stored under its key.
	 *
	 * @param evaluating the evaluated trial
	 * @param decided the session's verdicts
	 * @return the evaluation
	 * @throws IOException if the store cannot be read or written
	 */
	private Evaluation recorded(Evaluating evaluating, List<AssertionVerdict> decided) throws IOException
	{
		Evaluating.Recording recording = evaluating.recording();
		if (recording == null)
			return AssertionVerdict.evaluation(decided);
		VerdictRecords verdicts = verdicts();
		TrialProfile profile = evaluating.evaluator().profile();
		String trial = trialName(evaluating.key());
		Map<String, VerdictRecord> counted = new HashMap<>(recording.stored());
		for (AssertionVerdict verdict : decided)
		{
			VerdictKey key = recording.keys().get(verdict.assertion());
			counted.put(verdict.assertion(), verdicts.write(key, new VerdictRecord(verdict, profile.model(),
				profile.effort(), trial)));
		}
		return merged(evaluating, counted);
	}

	/**
	 * Returns a trial's evaluation from the verdict of each of its assertions. A verdict that another trial's session
	 * made names that trial.
	 *
	 * @param evaluating the evaluated trial
	 * @param counted the verdict that counts for each assertion, by assertion identifier
	 * @return the evaluation
	 */
	private static Evaluation merged(Evaluating evaluating, Map<String, VerdictRecord> counted)
	{
		return VerdictRecords.evaluation(evaluating.recording().evaluated(), counted, trialName(evaluating.key()));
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
	 * Lets the trials that wait for an evaluator session look for their verdicts again, once the session has stored its
	 * verdicts or can store none.
	 *
	 * @param evaluating the evaluated trial
	 * @param now the current time
	 * @throws IOException if the evidence, the store or the worktree cannot be read or written
	 */
	private void release(Evaluating evaluating, Instant now) throws IOException
	{
		Evaluating.Recording recording = evaluating.recording();
		if (recording == null || recording.waiters().isEmpty())
			return;
		List<Evaluating.Waiter> waiters = List.copyOf(recording.waiters());
		recording.waiters().clear();
		for (Evaluating.Waiter waiter : waiters)
		{
			if (findRunningTrial(waiter.trial().pending().key()).isPresent() && !waiter.trial().isAbandoned())
				queueScope(waiter.trial(), waiter.unit(), now);
		}
	}

	/**
	 * Indicates whether the frozen evaluator template names the rendered trial evidence.
	 *
	 * @return {@code true} if evaluators receive the evidence section
	 */
	private boolean evaluatorRendersEvidence()
	{
		return campaign.contract().evaluator().prompt().contains("{{evidence}}");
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
	 * Returns the record of built-in tools that labels a trial in place of an evaluator's rationale.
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
	 * Indicates whether an evaluator session was started or failed to start. Starts evaluators of completed trials while
	 * capacity is free and no throttle holds admissions. The grace
	 * period does not stop evaluators, since a trial without a verdict reruns.
	 *
	 * @param now the current time
	 * @return {@code true} if an evaluator session was started or failed to start
	 * @throws IOException if the store cannot be written
	 */
	private boolean startEvaluators(Instant now) throws IOException
	{
		boolean started = false;
		while (!evaluatingQueue.isEmpty() && freeCapacity() > 0 && ownerAllowsAdmission(now))
		{
			Evaluating evaluating = evaluatingQueue.removeFirst();
			if (findRunningTrial(evaluating.key()).isEmpty() || isAbandoned(evaluating))
			{
				release(evaluating, now);
				continue;
			}
			started = true;
			SessionRequest request = context.evaluator().request(evaluating.evaluator(), evaluating.testCase(),
				evaluating.evidence(), evaluating.assertions(), evaluating.results(), evaluating.evidenceSection());
			SessionHandle handle;
			try
			{
				handle = context.sessions().start(request);
			}
			catch (IOException e)
			{
				evaluatorFailed(evaluating, "The evaluator session could not start: " + describe(e), now);
				continue;
			}
			OptimizationStage stage = OptimizationStage.of(evaluating.key().purpose());
			trackUsage(handle, request, stage, campaign.header().harness(), evaluating.evaluator().agent());
			register(new InFlight.Evaluator(evaluating, handle));
		}
		return started;
	}

	/**
	 * Consumes the end of an evaluator session. A valid verdict completes the trial, after the classifier of a failed
	 * development trial; anything else reruns the evaluator with the same evidence.
	 *
	 * @param evaluating the evaluated trial
	 * @param result the session's result, or {@code null} if the session failed with an exception
	 * @param failure the exception, or {@code null}
	 * @param now the current time
	 * @throws IOException if the store or the worktree cannot be read or written
	 */
	private void evaluatorEnded(Evaluating evaluating, SessionResult result, Throwable failure, Instant now)
		throws IOException
	{
		if (findRunningTrial(evaluating.key()).isEmpty() || isAbandoned(evaluating))
		{
			release(evaluating, now);
			return;
		}
		String reason;
		switch (result)
		{
			case null -> reason = "The evaluator session failed: " + describe(failure);
			case SessionResult.Completed completed ->
			{
				Optional<List<AssertionVerdict>> verdicts = context.evaluator().verdicts(completed, evaluating.assertions());
				if (verdicts.isPresent())
				{
					// Only a result that matches the result schema stores verdicts
					Evaluation evaluation = recorded(evaluating, verdicts.get());
					Optional<AuditHold> hold = queueAudits(evaluating, evaluation, verdicts.get());
					// The trial's evidence stays until its audits end, and the audits never change the verdict
					if (hold.isEmpty())
						evaluated(evaluating, evaluation, now);
					release(evaluating, now);
					return;
				}
				reason = "The evaluator's output does not match its result schema";
			}
			case SessionResult.RateLimited _, SessionResult.Refused _, SessionResult.LaunchRefused _ ->
			{
				// A rate limit or a refusal is not a failure of the evaluator, which reruns once the shared hold ends or the
				// user runs the command again
				evaluatingQueue.add(evaluating);
				return;
			}
			case SessionResult.Interrupted _ -> reason = "The evaluator session was interrupted";
			case SessionResult.Failed failed -> reason = failed.reason();
		}
		evaluatorFailed(evaluating, reason, now);
	}

	/**
	 * Queues the audits of the assertions that an evaluator session decided, when the assertion's certified evaluator is
	 * below the xhigh tier and the campaign's audit seed draws the trial. Each decided assertion counts one more
	 * candidate trial, and the seed draws it by the number of candidates that the assertion has had, so the assertion's
	 * first {@value #AUDIT_SAMPLE} trials are all audited. Only the assertions that the session decided are audited, so
	 * a trial that a stored verdict decided is never audited.
	 *
	 * @param evaluating the evaluated unit
	 * @param evaluation the verdict that the unit's certified evaluator gave
	 * @param decided the verdict that the session gave on each assertion
	 * @return the hold that keeps the unit's verdict until its audits end, or empty if no assertion is audited
	 * @throws IOException if the store cannot be written
	 */
	private Optional<AuditHold> queueAudits(Evaluating evaluating, Evaluation evaluation,
		List<AssertionVerdict> decided) throws IOException
	{
		AssertionEvaluatorProfile certified = evaluating.evaluator();
		if (certified.agent() == null || certified.agent().equals(AssertionEvaluatorTiers.XHIGH_AGENT))
			return Optional.empty();
		String test = evaluating.testCase().testId();
		long seed = auditSeed();
		AuditHold hold = new AuditHold(evaluating, evaluation);
		List<Auditing> audits = new ArrayList<>();
		for (AssertionVerdict verdict : decided)
		{
			int ordinal = auditLog.candidates(test, verdict.assertion(), evaluatorHarness()) + 1;
			auditLog = auditLog.withCandidate(test, verdict.assertion(), evaluatorHarness());
			if (!AuditSampling.covers(seed, test, verdict.assertion(), evaluatorHarness(), ordinal, AUDIT_SAMPLE))
				continue;
			EvaluatedAssertion assertion = userText(test, evaluating.assertions().stream().
				filter(candidate -> candidate.assertion().id().equals(verdict.assertion())).findFirst().orElseThrow());
			hold.add();
			audits.add(new Auditing(hold, assertion, evaluatorVerdict(certified, verdict), 1));
		}
		context.store().writeAuditLog(campaignId, auditLog);
		if (audits.isEmpty())
			return Optional.empty();
		auditQueue.addAll(audits);
		return Optional.of(hold);
	}

	/**
	 * Returns the seed that draws the campaign's audited trials. A campaign that has none draws and records one.
	 *
	 * @return the seed
	 * @throws IOException if the store cannot be written
	 */
	private long auditSeed() throws IOException
	{
		OptionalLong recorded = campaign.header().auditSeed();
		if (recorded.isPresent())
			return recorded.getAsLong();
		long drawn = context.random().nextLong();
		record(new CampaignEvent.DrawAuditSeed(drawn));
		return drawn;
	}

	/**
	 * Returns the harness whose evaluators decide the campaign's trials and audit them, which is the owner of the
	 * campaign.
	 *
	 * @return the harness
	 */
	private Harness evaluatorHarness()
	{
		return campaign.header().harness();
	}

	/**
	 * Returns an assertion with the text that the user wrote, which the xhigh-tier evaluator reads when it audits a trial
	 * that a tier decided on a tuned text.
	 *
	 * @param testId the identifier of the assertion's test
	 * @param assertion the assertion, with the text that the certified evaluator read
	 * @return the assertion with the contract's text
	 */
	private EvaluatedAssertion userText(String testId, EvaluatedAssertion assertion)
	{
		PromptTest test = campaign.contract().findTest(testId).orElseThrow();
		Assertion written = test.allAssertions().stream().
			filter(candidate -> candidate.id().equals(assertion.assertion().id())).findFirst().orElseThrow();
		return new EvaluatedAssertion(written, assertion.requirement());
	}

	/**
	 * Returns an evaluator's verdict on an assertion.
	 *
	 * @param evaluator the evaluator
	 * @param verdict the evaluator's decision
	 * @return the verdict, with the evaluator's agent, model and effort
	 */
	private static EvaluatorVerdict evaluatorVerdict(AssertionEvaluatorProfile evaluator, AssertionVerdict verdict)
	{
		return new EvaluatorVerdict(evaluator.agent(), evaluator.profile().model(), evaluator.profile().effort(),
			verdict.verdict(), verdict.rationale());
	}

	/**
	 * Indicates whether an audit session was started or failed to start. Starts the queued audits of passing and failing
	 * trials while capacity is free and no throttle holds admissions.
	 *
	 * @param now the current time
	 * @return {@code true} if an audit session was started or failed to start
	 * @throws IOException if the store cannot be written, or the harness defines no xhigh-tier evaluator
	 */
	private boolean startAudits(Instant now) throws IOException
	{
		boolean started = false;
		while (!auditQueue.isEmpty() && freeCapacity() > 0 && ownerAllowsAdmission(now))
		{
			Auditing auditing = auditQueue.removeFirst();
			Evaluating evaluating = auditing.hold().evaluating();
			if (findRunningTrial(evaluating.key()).isEmpty() || isAbandoned(evaluating))
				continue;
			started = true;
			AssertionEvaluatorProfile auditor = auditor();
			SessionRequest request = context.evaluator().request(auditor, evaluating.testCase(),
				evaluating.evidence(), List.of(auditing.assertion()), evaluating.results(),
				evaluating.evidenceSection());
			SessionHandle handle;
			try
			{
				handle = context.sessions().start(request);
			}
			catch (IOException _)
			{
				auditFailed(auditing, now);
				continue;
			}
			trackUsage(handle, request, OptimizationStage.AUDIT, campaign.header().harness(), auditor.agent());
			register(new InFlight.Auditor(auditing, handle));
		}
		return started;
	}

	/**
	 * Returns the evaluator that audits: the xhigh-tier evaluator.
	 *
	 * @return the evaluator
	 * @throws IOException if the harness defines no xhigh-tier evaluator or its agent cannot be resolved
	 */
	private AssertionEvaluatorProfile auditor() throws IOException
	{
		return campaign.contract().evaluator().withResolution(evaluators.xhigh());
	}

	/**
	 * Consumes the end of an audit session. A valid verdict counts the audit and queues a disagreement; an audit that
	 * does not end with one reruns, and is dropped after {@value #EVALUATOR_ATTEMPTS} attempts. An audit never changes
	 * the trial's verdict, and never fails the trial.
	 *
	 * @param auditing the audit
	 * @param result the session's result, or {@code null} if the session failed with an exception
	 * @param now the current time
	 * @throws IOException if the store or the worktree cannot be read or written
	 */
	private void auditEnded(Auditing auditing, SessionResult result, Instant now)
		throws IOException
	{
		Evaluating evaluating = auditing.hold().evaluating();
		if (findRunningTrial(evaluating.key()).isEmpty() || isAbandoned(evaluating))
			return;
		switch (result)
		{
			case SessionResult.Completed completed ->
			{
				Optional<List<AssertionVerdict>> verdicts = context.evaluator().verdicts(completed,
					List.of(auditing.assertion()));
				if (verdicts.isPresent())
				{
					recordAudit(auditing, verdicts.get().getFirst(), now);
					return;
				}
			}
			case SessionResult.RateLimited _, SessionResult.Refused _, SessionResult.LaunchRefused _ ->
			{
				// A rate limit or a refusal is not a failure of the audit, which reruns once the shared hold ends or the
				// user runs the command again
				auditQueue.add(auditing);
				return;
			}
			case null, default ->
			{
			}
		}
		auditFailed(auditing, now);
	}

	/**
	 * Reruns an audit with the same evidence. Once the audit has failed {@value #EVALUATOR_ATTEMPTS} times, it is dropped
	 * and the trial goes on without it.
	 *
	 * @param auditing the audit
	 * @param now the current time
	 * @throws IOException if the store or the worktree cannot be read or written
	 */
	private void auditFailed(Auditing auditing, Instant now) throws IOException
	{
		if (auditing.attempt() < EVALUATOR_ATTEMPTS)
		{
			auditQueue.add(auditing.retry());
			return;
		}
		endAudit(auditing, now);
	}

	/**
	 * Counts a valid audit, queues its disagreement with the certified evaluator's verdict, and completes the trial's
	 * unit once its audits ended.
	 *
	 * @param auditing the audit
	 * @param decision the xhigh-tier evaluator's decision
	 * @param now the current time
	 * @throws IOException if the audit log cannot be written, or the store or the worktree cannot be read or written
	 */
	private void recordAudit(Auditing auditing, AssertionVerdict decision, Instant now) throws IOException
	{
		Evaluating evaluating = auditing.hold().evaluating();
		EvaluatorVerdict audit = evaluatorVerdict(auditor(), decision);
		AuditLog updated = auditLog.withAudit(evaluating.testCase().testId(), decision.assertion(),
			evaluatorHarness(), trialName(evaluating.key()), finalResponse(evaluating.evidence()), auditing.certified(),
			audit);
		context.store().writeAuditLog(campaignId, updated);
		auditLog = updated;
		endAudit(auditing, now);
	}

	/**
	 * Records that an audit ended, and completes the audited unit once every audit of the unit ended.
	 *
	 * @param auditing the audit
	 * @param now the current time
	 * @throws IOException if the store or the worktree cannot be read or written
	 */
	private void endAudit(Auditing auditing, Instant now) throws IOException
	{
		AuditHold hold = auditing.hold();
		if (hold.finishOne())
			evaluated(hold.evaluating(), hold.evaluation(), now);
	}

	/**
	 * Returns a trial's final response.
	 *
	 * @param trial the trial session's result
	 * @return the response's messages, or a note if the trial gave none
	 * @throws NullPointerException if {@code trial} is null
	 */
	public static String finalResponse(SessionResult.Completed trial)
	{
		requireThat(trial, "trial").isNotNull();
		if (trial.responses().isEmpty())
			return "(no response)";
		List<String> last = trial.responses().getLast();
		if (last.isEmpty())
			return "(no response)";
		return String.join("\n\n", last);
	}

	/**
	 * Rules on a queued audit disagreement. A ruling against the certified evaluator's verdict also requests a revision
	 * of the assertion's test, which the revision brief describes with the ruling's text and never with the audited
	 * trial's response.
	 *
	 * @param entry the identifier of the disagreement's queue entry
	 * @param againstCertified {@code true} if the user ruled against the certified evaluator's verdict
	 * @param ruling the user's ruling text
	 * @throws NullPointerException if {@code ruling} is null
	 * @throws IllegalArgumentException if the queue holds no such entry or {@code ruling} is blank
	 * @throws IllegalStateException if the user already ruled on the entry, or the campaign's state does not permit a
	 *   test revision request
	 * @throws IOException if the store cannot be read or written
	 */
	public void ruleOnAudit(int entry, boolean againstCertified, String ruling) throws IOException
	{
		requireThat(ruling, "ruling").isNotBlank();
		requireOpen();
		AuditLog ruled = auditLog.ruled(entry, againstCertified, ruling);
		AuditEntry disputed = ruled.find(entry).orElseThrow();
		if (againstCertified)
		{
			apply(new CampaignEvent.RequestTestRevision(new TestRevisionRequest(disputed.test(),
				TestRevisionRequest.Trigger.AUDIT_RULING, List.of(), Map.of(),
				List.of("Assertion " + disputed.assertion() + ": " + ruling))));
		}
		context.store().writeAuditLog(campaignId, ruled);
		auditLog = ruled;
	}

	/**
	 * Returns the audit queue.
	 *
	 * @return the disagreements, in the order the audits found them
	 */
	public List<AuditEntry> auditQueue()
	{
		return auditLog.entries();
	}

	/**
	 * Indicates whether the evaluator failed to evaluate the trial that an evaluator session belongs to, in the session's
	 * scope or another, so that the trial reruns and the session's result is ignored.
	 *
	 * @param evaluating the evaluated trial
	 * @return {@code true} if the trial's evaluating was abandoned
	 */
	private static boolean isAbandoned(Evaluating evaluating)
	{
		return evaluating.trial().isAbandoned();
	}

	/**
	 * Consumes the verdict of one evidence scope of a trial, and completes the trial once every scope is decided.
	 *
	 * @param evaluating the evaluated trial
	 * @param evaluation the verdict of the scope's assertions
	 * @param now the current time
	 * @throws IOException if the store or the worktree cannot be read or written
	 */
	private void evaluated(Evaluating evaluating, Evaluation evaluation, Instant now) throws IOException
	{
		TrialEvaluations trial = evaluating.trial();
		if (!trial.decide(evaluating.assertions().getFirst().scope(), evaluating.evaluator(), evaluation))
			return;
		evaluatedTrial(evaluating, trial.evaluation(), now);
	}

	/**
	 * Completes an evaluated trial, or queues the classifier of a failed development trial. A trial whose built-in tool
	 * failed under {@code on_tool_failure: fail} fails whatever the evaluator decided, with the tool's assertion among
	 * its failures and the evaluator's own failures after it.
	 *
	 * @param evaluating one of the trial's evaluated scopes
	 * @param evaluation the verdict and rationale of every scope
	 * @param now the current time
	 * @throws IOException if the store or the worktree cannot be read or written
	 */
	private void evaluatedTrial(Evaluating evaluating, Evaluation evaluation, Instant now) throws IOException
	{
		List<BuiltInToolResult> failedTools = failedTools(evaluating.results());
		Verdict verdict = evaluation.verdict();
		String rationale = evaluation.rationale();
		List<FailedAssertion> failures = evaluation.failures();
		if (!failedTools.isEmpty())
		{
			// A failed tool fails its own assertion, and the evaluator's verdicts on the others stand as they are
			verdict = Verdict.FAIL;
			rationale = turnEndNote(toolRecord("Failed built-in tools:", failedTools), evaluating.evidence()) + "\n\n" +
				rationale;
			failures = Stream.concat(failedAssertions(failedTools).stream(), failures.stream()).toList();
		}
		if (verdict != Verdict.FAIL || (evaluating.key().purpose() != Purpose.DEVELOPMENT &&
			evaluating.key().purpose() != Purpose.RACE))
		{
			complete(evaluating.key(), evaluating.testCase(), evaluating.concurrency(), evaluating.evidence(), verdict,
				rationale,
				failures, null, Optional.of(evaluating.trial().evaluator()));
			return;
		}
		String section = evaluating.evidenceSection();
		if (!evaluatorRendersEvidence())
		{
			Optional<String> rendered = renderEvidence(evaluating.key(), evaluating.evidence(), now);
			if (rendered.isEmpty())
				return;
			section = rendered.get();
		}
		classifierQueue.add(new Classifying(evaluating.key(), evaluating.testCase(), evaluating.evidence(), section,
			evaluating.results(), rationale, failures, 1, evaluating.concurrency(), Optional.of(evaluating.trial().
				evaluator())));
	}

	/**
	 * Reruns an evaluator with the same evidence. Once the evaluator has failed {@value #EVALUATOR_ATTEMPTS} times, the
	 * trial returns to the queue as an infrastructure failure.
	 *
	 * @param evaluating the evaluated trial
	 * @param reason why the evaluator failed
	 * @param now the current time
	 * @throws IOException if the store cannot be written
	 */
	private void evaluatorFailed(Evaluating evaluating, String reason, Instant now) throws IOException
	{
		if (evaluating.attempt() < EVALUATOR_ATTEMPTS)
		{
			evaluatingQueue.add(evaluating.retry());
			return;
		}
		evaluating.trial().abandon();
		fail(evaluating.key(), TrialAttemptFailure.INFRASTRUCTURE, "The evaluator failed " + EVALUATOR_ATTEMPTS +
			" times. Last " +
			"failure: " + reason, now);
		// The trials that waited for the failed session look again, and run their own
		release(evaluating, now);
	}

	/**
	 * Indicates whether a classifier session was started or failed to start. Starts classifiers of failed development
	 * trials while capacity is free and no throttle holds admissions. The grace period does not stop classifiers, since a
	 * trial without a recorded outcome reruns.
	 *
	 * @param now the current time
	 * @return {@code true} if a classifier session was started or failed to start
	 * @throws IOException if the store or the worktree cannot be read or written
	 */
	private boolean startClassifiers(Instant now) throws IOException
	{
		boolean started = false;
		while (!classifierQueue.isEmpty() && freeCapacity() > 0 && ownerAllowsAdmission(now))
		{
			Classifying classifying = classifierQueue.removeFirst();
			if (findRunningTrial(classifying.key()).isEmpty())
				continue;
			started = true;
			SessionRequest request = context.classifier().request(evaluators.xhigh().profile(),
				classifying.testCase(), classifying.evidence(), classifying.results(), classifying.evidenceSection(),
				classifying.rationale());
			SessionHandle handle;
			try
			{
				handle = context.sessions().start(request);
			}
			catch (IOException e)
			{
				classifierFailed(classifying, "The trial failure classifier session could not start: " + describe(e));
				continue;
			}
			trackUsage(handle, request, OptimizationStage.of(classifying.key().purpose()), campaign.header().harness());
			register(new InFlight.Classifier(classifying, handle));
		}
		return started;
	}

	/**
	 * Consumes the end of a classifier session. A valid trial failure class records the trial's failure; anything else
	 * reruns the classifier with the same evidence.
	 *
	 * @param classifying the failed trial
	 * @param result the session's result, or {@code null} if the session failed with an exception
	 * @param failure the exception, or {@code null}
	 * @throws IOException if the store or the worktree cannot be read or written
	 */
	private void classifierEnded(Classifying classifying, SessionResult result, Throwable failure)
		throws IOException
	{
		if (findRunningTrial(classifying.key()).isEmpty())
			return;
		String reason;
		switch (result)
		{
			case null -> reason = "The trial failure classifier session failed: " + describe(failure);
			case SessionResult.Completed completed ->
			{
				Optional<TrialFailureClassification> classification = context.classifier().classification(completed);
				if (classification.isPresent())
				{
					completeClassified(classifying, classification.get());
					return;
				}
				reason = "The trial failure classifier's output does not match its result schema";
			}
			case SessionResult.RateLimited _, SessionResult.Refused _, SessionResult.LaunchRefused _ ->
			{
				// A rate limit or a refusal is not a failure of the classifier, which reruns once the shared hold ends or
				// the user runs the command again
				classifierQueue.add(classifying);
				return;
			}
			case SessionResult.Interrupted _ -> reason = "The trial failure classifier session was interrupted";
			case SessionResult.Failed failed -> reason = failed.reason();
		}
		classifierFailed(classifying, reason);
	}

	/**
	 * Reruns a classifier with the same evidence, or records the failure as blocking once the classifier has failed
	 * {@value #CLASSIFIER_ATTEMPTS} times.
	 *
	 * @param classifying the failed trial
	 * @param reason why the classifier failed
	 * @throws IOException if the store or the worktree cannot be read or written
	 */
	private void classifierFailed(Classifying classifying, String reason) throws IOException
	{
		if (classifying.attempt() < CLASSIFIER_ATTEMPTS)
		{
			classifierQueue.add(classifying.retry());
			return;
		}
		completeClassified(classifying, new TrialFailureClassification(TrialFailureClass.BLOCKING,
			"The trial failure classifier failed " + CLASSIFIER_ATTEMPTS + " times, " +
			"so the failure counts as blocking. Last failure: " + reason));
	}

	/**
	 * Records a classified trial's failure with its trial failure class.
	 *
	 * @param classifying the failed trial
	 * @param classification the failure's trial failure class and its rationale
	 * @throws IOException if the store or the worktree cannot be read or written
	 */
	private void completeClassified(Classifying classifying, TrialFailureClassification classification) throws IOException
	{
		complete(classifying.key(), classifying.testCase(), classifying.concurrency(), classifying.evidence(), Verdict.FAIL,
			classifying.rationale(), classifying.failures(), classification, classifying.evaluator());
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
	 * @param rationale the evaluator's rationale, preceded by the record of the failed tools when a built-in tool failed,
	 *   or that record alone when no evaluator ran
	 * @param failures the assertions that a failed trial failed, each with its behavior; empty for a pass
	 * @param classification the trial failure class of a failed development trial, or {@code null} for any other trial
	 * @throws IOException if the store or the worktree cannot be read or written, or a passing trial's project copies
	 *   cannot be deleted
	 */
	private void complete(TrialKey key, DrawnTestCase testCase, int concurrency, SessionResult.Completed trial,
		Verdict verdict, String rationale, List<FailedAssertion> failures, TrialFailureClassification classification)
		throws IOException
	{
		complete(key, testCase, concurrency, trial, verdict, rationale, failures, classification, Optional.empty());
	}

	/**
	 * Records a trial's verdict, naming the evaluator whose verdict counts. Otherwise as the overload without it.
	 *
	 * @param key the logical trial
	 * @param testCase the trial's test case
	 * @param concurrency the number of trial sessions that ran once the trial's session started
	 * @param trial the trial session's result
	 * @param verdict the trial's label
	 * @param rationale the evaluator's rationale, preceded by the record of the failed tools when a built-in tool failed,
	 *   or that record alone when no evaluator ran
	 * @param failures the assertions that a failed trial failed, each with its behavior; empty for a pass
	 * @param classification the trial failure class of a failed development trial, or {@code null} for any other trial
	 * @param evaluator the profile of the evaluator whose verdict decided the trial, or empty if built-in tools did
	 * @throws IOException if the store or the worktree cannot be read or written, or a passing trial's project copies
	 *   cannot be deleted
	 */
	private void complete(TrialKey key, DrawnTestCase testCase, int concurrency, SessionResult.Completed trial,
		Verdict verdict, String rationale, List<FailedAssertion> failures, TrialFailureClassification classification,
			Optional<TrialProfile> evaluator)
		throws IOException
	{
		MeasurementIdentity observed = observedIdentity(testCase, trial);
		TrialFiles files = new TrialFiles(trial.transcript(), trial.effects(), trial.initialProject());
		CampaignEvent.Complete complete = new CampaignEvent.Complete(key, verdict, rationale, failures,
			classification, observed, trialInputTokens(trial), trial.responses(), files, evaluator, trial.endedEarly());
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
	 * assigned harness's other conditions in that cell. A campaign with an implicit harness records its loaded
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
				ErrorBudget.promptCertificationLevel(campaign.nextPromptCertificationIndex()),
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
		Optional<PromptCertificationAttempt> reproducing = campaign.reproducing();
		if (reproducing.isEmpty())
			return false;
		PromptCertificationAttempt attempt = reproducing.get();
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
		trackUsage(handle, request, OptimizationStage.PROMPT_CERTIFICATION, campaign.header().harness());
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
		Optional<PromptCertificationAttempt> reproducing = campaign.reproducing();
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
			trackUsage(handle, request, OptimizationStage.DEVELOPMENT, campaign.header().harness());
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
		if (attempt < CLASSIFIER_ATTEMPTS)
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
			Map<Integer, RecordedTrial> trials = readRetainedFailureTrials();
			PromptAuthorBrief brief = PromptAuthorBrief.of(campaign, number, overlay.fork(), edits,
				renderFailureSections(trials)).withFirstDepartures(trials);
			ChangedHunks changed = completed -> changedHunks(overlay, copy, before, completed);
			SessionRequest request = context.promptAuthor().request(brief, copy, changed);
			SessionHandle handle = context.sessions().start(request);
			trackUsage(handle, request, OptimizationStage.DEVELOPMENT, campaign.header().harness());
			register(new InFlight.PromptAuthor(number, campaign.lineage().number(), cell, working, overlay, copy,
				before, brief, handle));
		}
		catch (IOException e)
		{
			promptAuthorFailed("The prompt author session could not start: " + describe(e));
		}
	}

	/**
	 * Finds the hunks that a running prompt author session's edits make so far, as {@link #submit} counts them once the
	 * session ends.
	 *
	 * @param overlay the working candidate's overlay, which the session started from
	 * @param copy the authoring copy that the session edits
	 * @param before the authoring copy's inventory when the session started
	 * @param completed the session's result after the turns so far
	 * @return the hunks, or empty if the edits include a change that the prompt author may not make or a file changed
	 *   while CAT read it
	 * @throws UncheckedIOException if the session's effects cannot be read
	 */
	private Optional<List<ChangedHunk>> changedHunks(Overlay overlay, Path copy, FileInventory before,
		SessionResult.Completed completed)
	{
		try
		{
			FileInventory after = context.workspace().scanPromptAuthorEffects(copy, completed.effects());
			AttemptReview review = InventoryDiff.between(before, after).review(overlay.fork(), context.editableFiles());
			if (!review.isPermitted())
				return Optional.empty();
			Optional<List<FileDelta>> changes = PromptAuthorDelta.changes(overlay, copy, completed.effects(),
				review.changes());
			return changes.map(files -> files.stream().flatMap(change -> Hunks.between(change).stream().
				map(hunk -> new ChangedHunk(hunk, UnifiedDiff.hunk(change, hunk)))).toList());
		}
		catch (IOException e)
		{
			throw new UncheckedIOException(e);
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
		Set<Harness> harnesses = campaign.header().evaluationHarnesses();
		List<TrialPlugin> plugins = harnesses.stream().
			flatMap(evaluationHarness -> campaign.pluginsFor(evaluationHarness).orElse(List.of()).stream()).
			distinct().toList();
		return TrialSelection.base(harnesses, context.promptSources(), loaderConfiguration, campaign.contract(), plugins);
	}

	/**
	 * Reads back the record of each of the working candidate's development failures' trials. A failure whose trial's
	 * transcript, effects or initial project are no longer retained has no record.
	 *
	 * @return each record, keyed by the failure's index in the working candidate's development failures
	 * @throws IOException if a retained trial's evidence cannot be read
	 */
	private Map<Integer, RecordedTrial> readRetainedFailureTrials() throws IOException
	{
		List<Failure> failures = campaign.development().failures();
		Map<Integer, RecordedTrial> trials = new HashMap<>();
		for (int index = 0; index < failures.size(); ++index)
		{
			Failure failure = failures.get(index);
			TrialFiles files = failure.files();
			if (Files.isRegularFile(files.transcript()) && Files.isDirectory(files.effects()) &&
				Files.isDirectory(files.initialProject()))
			{
				SessionEvidence activity = trialPort(failure.testCase().cellId()).readEvidence(files.transcript());
				trials.put(index, RecordedTrial.of(failure.responses(), activity, files.initialProject(),
					files.effects()));
			}
		}
		return trials;
	}

	/**
	 * Renders the evidence section of each development failure's trial, as an evaluator receives it, against the
	 * project as that trial started.
	 *
	 * @param trials the record of each failure's trial, keyed by the failure's index in the working candidate's
	 *               development failures
	 * @return each rendered section, keyed like {@code trials}
	 * @throws IOException if a trial's evidence cannot be read
	 */
	private Map<Integer, String> renderFailureSections(Map<Integer, RecordedTrial> trials) throws IOException
	{
		List<Failure> failures = campaign.development().failures();
		Map<Integer, String> sections = new HashMap<>();
		for (Map.Entry<Integer, RecordedTrial> entry : trials.entrySet())
		{
			RecordedTrial trial = entry.getValue();
			sections.put(entry.getKey(), EvidenceSection.render(trial.activity(),
				failures.get(entry.getKey()).files().transcript(), trial.effects(), trial.initialProject()));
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
	 * Consumes the end of a prompt author session. The prompt author's copy stays until the driver closes, because the
	 * settings of a session that still runs may deny it.
	 *
	 * @param promptAuthor the session
	 * @param result the session's result, or {@code null} if the session failed with an exception
	 * @param failure the exception, or {@code null}
	 * @throws IOException if the store or the workspace cannot be read or written
	 */
	private void promptAuthorEnded(InFlight.PromptAuthor promptAuthor, SessionResult result, Throwable failure)
		throws IOException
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
		EditableFiles editableFiles = context.editableFiles();
		FileInventory fork = promptAuthor.overlay().fork();
		// The session edits the runner's copy of the authoring copy, so its edits are in the effects directory
		FileInventory after = context.workspace().scanPromptAuthorEffects(promptAuthor.copy(), completed.effects());
		AttemptReview review = InventoryDiff.between(promptAuthor.before(), after).review(fork, editableFiles);
		if (!review.isPermitted())
		{
			promptAuthorFailed("The prompt author attempt made forbidden changes: " + review.forbidden());
			return;
		}
		// The runner's copy of the session's project leaves out every symbolic link, but trials receive the links that
		// the session started with, so the files that load are read where the session left them with those links
		List<String> unreceived = unreceivedFiles(context.workspace().linkedPromptAuthorEffects(promptAuthor.copy(),
			completed.effects()));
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
		// The report is read after the edits: a session whose edits CAT cannot compare gets no turn that asks for a
		// report, so its failure is its edits and not the missing report
		List<String> problems = context.promptAuthor().problems(completed, requirementIds());
		Optional<PromptAuthorReport> report = context.promptAuthor().report(completed);
		if (!problems.isEmpty() || report.isEmpty())
		{
			if (problems.isEmpty())
				problems = List.of("The final response is not a well-formed report");
			promptAuthorFailed("The prompt author's report is malformed: " + String.join("; ", problems));
			return;
		}
		List<BlockedEdit> warnings = new ArrayList<>();
		for (NeededEdit edit : report.get().neededEdits())
			editableFiles.diagnose(edit.requirement(), edit.path(), edit.operation(), fork).ifPresent(warnings::add);

		List<Hunk> hunks = changes.get().stream().flatMap(change -> Hunks.between(change).stream()).toList();
		Set<String> received = promptAuthor.brief().failureIds();
		Overlay incumbent = context.overlays().require(campaign.incumbent().snapshot());
		List<String> violations = report.get().manifest().violations(received, hunks, campaign.contract(),
			incumbent.snapshot(), confirmedContents(incumbent, report.get().conflicts()), report.get().conflicts(),
			promptAuthor.brief().soundFailures());
		PromptAuthorManifest manifest = report.get().manifest();
		record(new CampaignEvent.RetainPromptAuthorDiagnosis(new PromptAuthorDiagnosis(promptAuthor.number(),
			promptAuthor.lineage(), promptAuthor.cell(), promptAuthor.working().snapshot(), manifest.kinds(),
			manifest.evidence(hunks), violations, completed.transcript(), completed.effects())));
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
	 * @param project the project as the prompt author session left it, with the symbolic links that it started with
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
	 * Returns the identifiers of the confirmed contract's requirements.
	 *
	 * @return the identifiers
	 */
	private Set<String> requirementIds()
	{
		Set<String> requirements = new HashSet<>();
		for (Requirement requirement : campaign.contract().requirements())
			requirements.add(requirement.id());
		return requirements;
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
		for (Admission admission : Scheduler.plan(campaign, now, free, this::cellHarnessAllowsAdmission, heldContinuations))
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
					if (!cellHarnessAllowsAdmission(key.cell()))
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
			Harness harness = harnessOf(key.cell());
			List<TrialPlugin> selected = campaign.pluginsFor(harness).orElse(List.of());
			List<TrialPluginInput> plugins = TrialPlugins.of(harness, selected, campaign.contract(), context.workspace(),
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
		// A retry of the trial and a session that resumes it name the same trial, so the trial's usage is one task's
		usageRecorder.track(handle, usageRecord(request, OptimizationStage.of(key.purpose()), harnessOf(key.cell()),
			null).withTask(key));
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
	 * @return the assigned harness's port
	 */
	private SessionPort trialPort(String cellId)
	{
		Map<Harness, SessionPort> harnesses = context.evaluationSessions();
		if (harnesses.isEmpty())
			return context.sessions();
		return harnesses.get(harnessOf(cellId));
	}

	/**
	 * Returns the harness assigned to a trial, using the owner for an implicit harness.
	 *
	 * @param cellId the identifier of the trial's cell, including its stress setting if present
	 * @return the assigned harness
	 */
	private Harness harnessOf(String cellId)
	{
		if (context.evaluationSessions().isEmpty())
			return campaign.header().harness();
		Cell cell = campaign.contract().findCell(cellId).orElseThrow();
		return cell.harness().orElse(campaign.header().harness());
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
	 * Starts the usage record of a session that started: the record is written when the harness names the session
	 * and completed with the session's token counts when it ends or is interrupted. A role session is recorded
	 * under its agent and the profile that agent resolves to. If the agent cannot be resolved again after the
	 * session started, the record names the request's profile and no agent, because the session is already running
	 * and the record is bookkeeping.
	 *
	 * @param handle the session
	 * @param request the request that started the session
	 * @param stage the stage that was running when the session started
	 * @param harness the harness that runs the session
	 */
	private void trackUsage(SessionHandle handle, SessionRequest request, OptimizationStage stage, Harness harness)
	{
		trackUsage(handle, request, stage, harness, null);
	}

	/**
	 * Starts the usage record of an assertion evaluator session that started, under the assertion evaluator agent that
	 * the session's profile resolved from, so that the record names the agent and, through it, the tier. A session that
	 * no agent resolved to is recorded without one.
	 *
	 * @param handle the session
	 * @param request the request that started the session
	 * @param stage the stage that was running when the session started
	 * @param harness the harness that runs the session
	 * @param evaluatorAgent the assertion evaluator agent that the session's profile came from, or {@code null} if none
	 */
	private void trackUsage(SessionHandle handle, SessionRequest request, OptimizationStage stage, Harness harness,
		String evaluatorAgent)
	{
		usageRecorder.track(handle, usageRecord(request, stage, harness, evaluatorAgent));
	}

	/**
	 * Returns the usage record of a session that started, without its harness session ID and token counts. A role
	 * session is recorded under its agent and the profile that agent resolves to. If the agent cannot be resolved again
	 * after the session started, the record names the request's profile and no agent, because the session is already
	 * running and the record is bookkeeping.
	 *
	 * @param request        the request that started the session
	 * @param stage          the stage that was running when the session started
	 * @param harness        the harness that runs the session
	 * @param evaluatorAgent the assertion evaluator agent that the session's profile came from, or {@code null} if none
	 * @return the record, which names no task
	 */
	private SessionUsageRecord usageRecord(SessionRequest request, OptimizationStage stage, Harness harness,
		String evaluatorAgent)
	{
		TrialProfile profile = request.profile();
		String agent = evaluatorAgent;
		if (request.role() != SessionRole.TRIAL)
		{
			try
			{
				Optional<RoleAgentResolution> roleAgent = context.sessions().roleAgent(request);
				if (roleAgent.isPresent())
				{
					profile = roleAgent.get().profile();
					agent = roleAgent.get().agent();
				}
			}
			catch (IOException _)
			{
				// The session already started, so only its record falls back to the request's profile.
			}
		}
		return new SessionUsageRecord(harness, stage, request.role().label(), agent, null, profile.model(),
			profile.effort(), null);
	}

	/**
	 * Tracks a started session and posts its end to the event queue.
	 *
	 * @param session the session
	 */
	private void register(InFlight session)
	{
		long token = nextToken;
		++nextToken;
		inFlight.put(token, session);
		CompletableFuture<Void> ended = new CompletableFuture<>();
		sessionEnds.add(ended);
		session.handle().completion().whenComplete((result, failure) ->
		{
			events.post(new Event(token, result, failure));
			ended.complete(null);
		});
	}

	/**
	 * Indicates whether delivery was attempted. Delivers the candidate that a finished campaign selected, or the prompt
	 * tests of an incumbent that the user kept, once per slice. Every delivery appends its labelled entry to the
	 * target's prompt certification history and writes the confirmed prompt tests, whatever its label.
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
			if (PortablePaths.isRooted(path))
				promptSources.add(path);
		}
		PromptCertificationRecord record = null;
		HistoryEntry entry;
		Path target = campaign.header().root().relativize(campaign.header().target());
		List<DeliveredTest> tests = new ArrayList<>();
		for (DeliveredTest test : DeliveredTest.of(campaign.contract(), campaign.developmentTestCases(), target))
		{
			LintRecord lint = context.store().readLintRecord(campaignId, test.id()).orElse(null);
			DeliveredTest withLint = test.withLintRecord(lint);
			Map<String, TunedAssertionCache> caches = context.store().readTunedAssertionCaches(campaignId, test.id());
			if (caches.isEmpty())
				tests.add(withLint);
			else
				tests.add(withLint.withCalibration(caches));
		}
		if (!incumbentKept && request.label() == Outcome.PROMPT_CERTIFIED)
		{
			record = PromptCertificationRecord.of(campaign, campaign.attempt(request.attempt()), selected.snapshot(),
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
				PromptCertificationAttempt attempt = campaign.attempt(request.attempt());
				measurement = Applicability.of(attempt, snapshot, current,
					PromptCertificationParameters.current(attempt.index(), campaign.contract().minimumPassRate()));
			}
			else
				measurement = Applicability.of(snapshot, campaign.identity(), snapshot, current);
			applicability = SliceReports.combine(delivered.applicability(), measurement);
		}
		PromptCertifiedEnvironment environment = null;
		if (record != null && result instanceof DeliveryResult.Delivered)
			environment = PromptCertifiedEnvironment.of(record, applicability.unchecked());
		delivery = new DeliveryReport(result, applicability, environment);
		return true;
	}

	/**
	 * Interrupts every session that still runs and returns its trial to the queue, to rerun later as the same
	 * logical trial. Prompt author copies stay until the driver closes. Every session is interrupted even if
	 * interrupting one fails.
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
				case InFlight.Evaluator evaluator ->
				{
					abandoned.add(evaluator.evaluating().key());
					abandoned.addAll(waiters(evaluator.evaluating()));
				}
				case InFlight.Classifier classifier -> abandoned.add(classifier.classifying().key());
				case InFlight.Auditor auditor -> abandoned.add(auditor.auditing().hold().evaluating().key());
				// Prompt authors have no logical trial to queue
				case InFlight.PromptAuthor _, InFlight.Values _, InFlight.Ranking _ ->
				{
				}
			}

			try
			{
				session.handle().interrupt();
			}
			catch (IOException e)
			{
				if (failure == null)
					failure = e;
				else
					failure.addSuppressed(e);
			}
		}
		for (Evaluating evaluating : evaluatingQueue)
		{
			abandoned.add(evaluating.key());
			abandoned.addAll(waiters(evaluating));
		}
		for (Classifying classifying : classifierQueue)
			abandoned.add(classifying.key());
		for (Auditing auditing : auditQueue)
			abandoned.add(auditing.hold().evaluating().key());
		inFlight.clear();
		evaluatingQueue.clear();
		classifierQueue.clear();
		auditQueue.clear();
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
	 * Interrupts the trial, evaluator and classifier sessions whose logical trial the campaign discarded, and drops the
	 * evaluators and classifiers that wait for such a trial. Their trials have no outcome to record, so no failure is
	 * recorded either. The trials that waited for a dropped evaluator session look for their verdicts again. Every
	 * session is interrupted even if interrupting one fails.
	 *
	 * @param now the current time
	 * @throws IOException if a session cannot be interrupted, or the evidence, the store or the worktree cannot be read
	 *   or written
	 */
	private void discardRemovedTrials(Instant now) throws IOException
	{
		List<Evaluating> discarded = new ArrayList<>(evaluatingQueue.stream().
			filter(evaluating -> isRemoved(evaluating.key())).
			toList());
		evaluatingQueue.removeAll(discarded);
		classifierQueue.removeIf(classifying -> isRemoved(classifying.key()));
		for (Iterator<Auditing> audits = auditQueue.iterator(); audits.hasNext();)
		{
			Auditing auditing = audits.next();
			if (isRemoved(auditing.hold().evaluating().key()))
				audits.remove();
		}
		IOException failure = null;
		for (Iterator<InFlight> sessions = inFlight.values().iterator(); sessions.hasNext();)
		{
			InFlight session = sessions.next();
			TrialKey key = switch (session)
			{
				case InFlight.Trial trial -> trial.key();
				case InFlight.Evaluator evaluator -> evaluator.evaluating().key();
				case InFlight.Classifier classifier -> classifier.classifying().key();
				case InFlight.Auditor auditor -> auditor.auditing().hold().evaluating().key();
				case InFlight.PromptAuthor _, InFlight.Values _, InFlight.Ranking _ -> null;
			};
			if (key == null || !isRemoved(key))
				continue;
			if (session instanceof InFlight.Evaluator evaluator)
				discarded.add(evaluator.evaluating());
			// The session's late result is ignored
			sessions.remove();
			try
			{
				session.handle().interrupt();
			}
			catch (IOException e)
			{
				if (failure == null)
					failure = e;
				else
					failure.addSuppressed(e);
			}
		}
		// The trials that waited for a discarded trial's evaluator session look again, and run their own
		for (Evaluating evaluating : discarded)
			release(evaluating, now);
		if (failure != null)
			throw failure;
	}

	/**
	 * Returns the trials that wait for an evaluator session.
	 *
	 * @param evaluating the evaluated trial
	 * @return the waiting trials
	 */
	private static List<TrialKey> waiters(Evaluating evaluating)
	{
		if (evaluating.recording() == null)
			return List.of();
		return evaluating.recording().waiters().stream().map(waiter -> waiter.trial().pending().key()).toList();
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
	 * Returns the tokens that the campaign's nested sessions used, by stage, role and tier.
	 * <p>
	 * The campaign's xhigh binding is the model and effort of the xhigh-tier assertion evaluator agent, for the
	 * harness that owns the campaign, whether or not the campaign has a confirmed contract.
	 *
	 * @return the profile
	 * @throws IOException if the session usage records or the bundled tier mapping cannot be read
	 */
	private TokenUsageProfile tokenUsage() throws IOException
	{
		Map<Harness, TrialProfile> bindings = TokenUsageBindings.of(campaign.header().harness(),
			context.evaluatorTiers());
		return TokenUsageProfile.of(bindings, context.store().readSessionUsage(campaignId),
			context.bundledTiers().read(), TrialTasks.read(context.store(), campaignId));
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
		PromptCertifiedEnvironment environment = null;
		if (delivery != null)
			environment = delivery.environment();
		StatusReport report = StatusReport.of(campaign,
			evidence.toReportEvidence(symbolicLinks, interrupted, infrastructureFailure).
				withSharedHoldUntil(sharedHoldUntil).withCertifiedEnvironment(environment).
				withTokenUsage(tokenUsage()).withAuditLog(auditLog));
		DeliveryResult delivered = null;
		if (delivery != null)
			delivered = delivery.result();
		boolean revisionWaits = campaign.lifecycle() == Lifecycle.ACTIVE && campaign.revisionRequested() &&
			campaign.pending() == null;
		report = SliceReports.ofSlice(report, delivered, revisionWaits && isDrained());
		if (revisionWaits && !isDrained() && StatusReport.REVISION_PENDING.equals(report.pending()))
		{
			// Trials that are still ending finish before the revision waits for the user, so the host calls again
			report = SliceReports.draining(report);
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
