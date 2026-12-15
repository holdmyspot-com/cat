package com.holdmyspot.cat.common.optimizer.execution;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.optimizer.campaign.Campaign;
import com.holdmyspot.cat.common.optimizer.campaign.EvaluatorVerdict;
import com.holdmyspot.cat.common.optimizer.campaign.FailedAssertion;
import com.holdmyspot.cat.common.optimizer.campaign.Harness;
import com.holdmyspot.cat.common.optimizer.contract.AssertionEvaluatorProfile;
import com.holdmyspot.cat.common.optimizer.contract.AssertionEvaluatorTierResolution;
import com.holdmyspot.cat.common.optimizer.contract.BuiltInToolResult;
import com.holdmyspot.cat.common.optimizer.contract.Contract;
import com.holdmyspot.cat.common.optimizer.contract.DrawnTestCase;
import com.holdmyspot.cat.common.optimizer.contract.EvidenceScope;
import com.holdmyspot.cat.common.optimizer.contract.EvaluatedAssertion;
import com.holdmyspot.cat.common.optimizer.contract.TestWorkspace;
import com.holdmyspot.cat.common.optimizer.contract.TrialProfile;
import com.holdmyspot.cat.common.optimizer.contract.UndecidableToolException;
import com.holdmyspot.cat.common.optimizer.execution.PilotTrialRecovery.Discard;
import com.holdmyspot.cat.common.optimizer.port.AssertionEvaluatorTiers;
import com.holdmyspot.cat.common.optimizer.port.SessionHandle;
import com.holdmyspot.cat.common.optimizer.port.SessionPort;
import com.holdmyspot.cat.common.optimizer.port.SessionRequest;
import com.holdmyspot.cat.common.optimizer.port.SessionResult;
import com.holdmyspot.cat.common.optimizer.port.SessionRole;
import com.holdmyspot.cat.common.optimizer.port.TurnObserver;
import com.holdmyspot.cat.common.runner.RetainedTrialClaim;
import com.holdmyspot.cat.common.runner.RetainedTrialRequest;
import com.holdmyspot.cat.common.runner.RetainedTrialResponse;
import com.holdmyspot.cat.common.runner.RetainedTrialResponse.Status;

import java.io.IOException;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

/**
 * Runs the trials and evaluators of {@link TrialBatch}es that stay outside a campaign's counts, such as the guard
 * pilot's control trials, at most a ceiling of sessions at a time, and decides the trials with the proposed built-in
 * tools and evaluator.
 * <p>
 * A session that ends without an outcome is an infrastructure attempt, and its logical trial runs again with the same
 * test case. After {@value Campaign#INFRASTRUCTURE_FAILURE_LIMIT} infrastructure failures of one logical trial, the run
 * pauses: it starts no further session, and each unfinished batch says that the user must choose to retry or to stop.
 * A session that CAT interrupts is not an infrastructure attempt: its trial runs again as the same logical trial. A
 * trial interrupted by a host crash resumes in its original session when the broker can continue its completed prefix.
 * <p>
 * <b>Thread Safety:</b> This class is not thread-safe. One thread runs it; its trial sessions' turn observers only
 * checkpoint.
 */
public final class TrialRun
{
	/**
	 * Why a run stopped when its slice ended before every trial did.
	 */
	public static final String SLICE_ENDED = "The slice ended before every trial did";

	/**
	 * Keeps the batches as they stand.
	 */
	@FunctionalInterface
	public interface Checkpoint
	{
		/**
		 * Keeps the batches as they stand: before a new trial launches, after each observer decision and when a trial
		 * is decided.
		 *
		 * @throws IOException if the batches cannot be kept
		 */
		void save() throws IOException;
	}

	/**
	 * Gets the state of an original launch while keeping its request ID until the broker settles it.
	 *
	 * @param trials    the session port of the original launch
	 * @param requestId the original launch
	 * @param noun      what the trial belongs to in messages, such as {@code pilot}
	 * @return the broker's state
	 * @throws IOException if the lookup fails or the launch is still live
	 */
	public static RetainedTrialResponse observe(SessionPort trials, UUID requestId, String noun) throws IOException
	{
		RetainedTrialResponse response = trials.retainedTrial(RetainedTrialRequest.status(requestId));
		if (!requestId.equals(response.requestId()))
			throw new IOException("The broker answered for a different " + noun + " launch: " + response.requestId());
		if (response.status() == Status.BUSY)
			throw new IOException("The " + noun + " launch " + requestId + " is still settling. Run the command again.");
		if (response.status() == Status.DISCARDED)
			throw new IOException("The broker reported a discard while inspecting " + noun + " launch " + requestId);
		return response;
	}

	/**
	 * Requires a broker acknowledgement that the observed original launch cannot run again.
	 *
	 * @param trials   the session port of the original launch
	 * @param observed the broker's last observation of the original launch
	 * @param noun     what the trial belongs to in messages, such as {@code pilot}
	 * @throws IOException if the broker does not confirm that the launch is gone
	 */
	public static void discard(SessionPort trials, RetainedTrialResponse observed, String noun) throws IOException
	{
		// A stuck slot stays as it is for the user to remove, and its launch cannot start again
		if (observed.status() == Status.ABSENT || observed.status() == Status.STUCK)
			return;
		UUID requestId = observed.requestId();
		RetainedTrialResponse answer = trials.retainedTrial(RetainedTrialRequest.discard(requestId, observed.identity()));
		if (!requestId.equals(answer.requestId()) || (answer.status() != Status.DISCARDED &&
			answer.status() != Status.ABSENT))
		{
			throw new IOException("The broker has not confirmed discard of " + noun + " launch " + requestId +
				". Run the command again.");
		}
	}

	/**
	 * Describes a trial that spent its infrastructure allowance and every failure in that allowance.
	 *
	 * @param trial    names the trial, such as {@code Pilot trial 1 of `safety`}
	 * @param attempts why the attempts ended
	 * @return why the run paused
	 * @throws NullPointerException if any of the arguments are null
	 */
	public static String exhaustionReason(String trial, List<String> attempts)
	{
		requireThat(trial, "trial").isNotNull();
		requireThat(attempts, "attempts").isNotNull();
		StringBuilder reason = new StringBuilder(128).append(trial).append(" ended without an outcome ").
			append(attempts.size()).append(" times:");
		for (int i = 0; i < attempts.size(); ++i)
		{
			if (i > 0)
				reason.append(';');
			reason.append(" (").append(i + 1).append(") ").append(attempts.get(i));
		}
		return reason.toString();
	}

	/**
	 * How many fresh sessions of its certified evaluator check each evaluated assertion of a trial.
	 */
	private static final int CHECKS_PER_ASSERTION = 2;
	private final Object checkpointLock = new Object();
	private final SessionPort sessions;
	/**
	 * The model and effort that the owner's xhigh-tier evaluator resolves to now. It is the reference evaluator that
	 * decides every trial whose harness has no evaluator of its own, which are the trials that no campaign verdict
	 * rests on.
	 */
	private final AssertionEvaluatorTierResolution ownerEvaluator;
	/**
	 * The evaluator of each harness whose trials are not evaluated by the owner's evaluator.
	 */
	private final Map<Harness, PilotEvaluator> harnessEvaluators;
	private final Path target;
	private final EvaluatorProtocol evaluator;
	private final VerdictRecords verdicts;
	private final GuardPilot.DirectoryRemoval directoryRemoval;
	private final int ceiling;
	private final String noun;
	private final Contract contract;
	private final List<TrialBatch> batches;
	private final Checkpoint checkpoint;
	/**
	 * The slice's time bound, or {@code null} if the run lasts until every trial ends or the run stops.
	 */
	private final PilotSlice slice;
	private final Deque<Job> queue = new ArrayDeque<>();
	private final BlockingQueue<Ended> events = new LinkedBlockingQueue<>();
	private final Map<Job, SessionHandle> inFlight = new HashMap<>();
	/**
	 * When each trial session that runs started, in a slice.
	 */
	private final Map<Job, Instant> startedAt = new HashMap<>();
	/**
	 * The durations of the trials that completed in the slice, which its admission rule uses.
	 */
	private final SliceEvidence evidence = new SliceEvidence();
	private Instant cancellationEnd;
	private String stopReason;
	/**
	 * {@code true} if {@link #stopReason} is a pause for the user's choice to retry or to stop.
	 */
	private boolean paused;
	/**
	 * The failure to delete a passing trial's project copies, which ends the run once its running sessions end;
	 * {@code null} if every deletion succeeded.
	 */
	private IOException deletionFailure;
	/**
	 * The failure to record the audit of a checked trial, which ends the run once its running sessions end and leaves
	 * the trial's project copies in place; {@code null} if every audit was recorded.
	 */
	private IOException auditFailure;
	/**
	 * The first checkpoint failure on a session's turn observer, reported to the run's thread.
	 */
	private volatile IOException observerCheckpointFailure;

	/**
	 * Creates a run.
	 *
	 * @param sessions         the port that starts evaluators
	 * @param ownerEvaluator   the owner's xhigh-tier evaluator, the reference evaluator that decides every trial
	 * @param target           the project-relative path of the target prompt file, which every staged source holds
	 * @param evaluator            builds evaluator requests and reads their verdicts
	 * @param verdicts         the campaign's verdict records
	 * @param directoryRemoval deletes a passing trial's project copies
	 * @param ceiling          the most sessions that run at a time
	 * @param noun             what the trials belong to in messages, such as {@code pilot}
	 * @param contract         the proposed contract
	 * @param batches          the batches to run, in contract order
	 * @param checkpoint       keeps the batches' in-progress launches, observer decisions and trial results
	 * @param slice            the slice's time bound, or {@code null} if the run lasts until every trial ends or the
	 *                         run stops
	 */
	public TrialRun(SessionPort sessions, AssertionEvaluatorTierResolution ownerEvaluator, Path target,
		EvaluatorProtocol evaluator, VerdictRecords verdicts, GuardPilot.DirectoryRemoval directoryRemoval, int ceiling,
		String noun, Contract contract, List<? extends TrialBatch> batches, Checkpoint checkpoint, PilotSlice slice)
	{
		this(sessions, ownerEvaluator, Map.of(), target, evaluator, verdicts, directoryRemoval, ceiling, noun, contract,
			batches, checkpoint, slice);
	}

	/**
	 * Creates a run in which the trials of some harnesses are evaluated by that harness's own evaluator.
	 *
	 * @param sessions          the port that starts the evaluators of every other trial
	 * @param ownerEvaluator    the owner's xhigh-tier evaluator, the reference evaluator that decides the trials of every
	 *                          other harness
	 * @param harnessEvaluators the evaluator that decides each harness's trials, which takes the place of
	 *                          {@code sessions} and the contract's evaluator for them
	 * @param target            the project-relative path of the target prompt file, which every staged source holds
	 * @param evaluator         builds evaluator requests and reads their verdicts
	 * @param verdicts          the campaign's verdict records
	 * @param directoryRemoval  deletes a passing trial's project copies
	 * @param ceiling           the most sessions that run at a time
	 * @param noun              what the trials belong to in messages, such as {@code pilot}
	 * @param contract          the proposed contract
	 * @param batches           the batches to run, in contract order
	 * @param checkpoint        keeps the batches' in-progress launches, observer decisions and trial results
	 * @param slice             the slice's time bound, or {@code null} if the run lasts until every trial ends or the
	 *                          run stops
	 */
	public TrialRun(SessionPort sessions, AssertionEvaluatorTierResolution ownerEvaluator,
		Map<Harness, PilotEvaluator> harnessEvaluators, Path target, EvaluatorProtocol evaluator,
		VerdictRecords verdicts, GuardPilot.DirectoryRemoval directoryRemoval, int ceiling, String noun,
		Contract contract, List<? extends TrialBatch> batches, Checkpoint checkpoint, PilotSlice slice)
	{
		requireThat(ownerEvaluator, "ownerEvaluator").isNotNull();
		this.sessions = sessions;
		this.ownerEvaluator = ownerEvaluator;
		this.harnessEvaluators = Map.copyOf(harnessEvaluators);
		this.target = target;
		this.evaluator = evaluator;
		this.verdicts = verdicts;
		this.directoryRemoval = directoryRemoval;
		this.ceiling = ceiling;
		this.noun = noun;
		this.contract = contract;
		this.batches = List.copyOf(batches);
		this.checkpoint = checkpoint;
		this.slice = slice;
	}

	/**
	 * Returns the port that starts the evaluator sessions of a batch's trials.
	 *
	 * @param batch the batch
	 * @return its harness's port, or the owner's if the harness has no evaluator of its own
	 */
	private SessionPort evaluatorPort(TrialBatch batch)
	{
		PilotEvaluator own = harnessEvaluator(batch);
		if (own != null)
			return own.port();
		return sessions;
	}

	/**
	 * Returns the evaluator profile that decides a batch's trials.
	 *
	 * @param batch the batch
	 * @return the evaluator under its harness's xhigh-tier model and effort, or under the owner's xhigh-tier model and
	 *   effort if the harness has no evaluator of its own
	 */
	private AssertionEvaluatorProfile evaluatorProfile(TrialBatch batch)
	{
		PilotEvaluator own = harnessEvaluator(batch);
		if (own != null)
			return contract.evaluator().withResolution(own.resolution());
		return contract.evaluator().withResolution(ownerEvaluator);
	}

	/**
	 * Returns the evaluator of a batch's harness.
	 *
	 * @param batch the batch
	 * @return the evaluator, or {@code null} if the harness has none of its own
	 */
	private PilotEvaluator harnessEvaluator(TrialBatch batch)
	{
		Optional<Harness> harness = batch.cell().harness();
		if (harness.isEmpty())
			return null;
		return harnessEvaluators.get(harness.get());
	}

	/**
	 * Runs the batches' sessions until every trial ends or the run stops. A trial whose batch supplies the record of an
	 * earlier session is decided on that record again and starts no trial session.
	 *
	 * @throws IOException if a passing trial's project copies cannot be deleted. No further session starts, and the
	 *   failure is thrown once the running sessions end. If the checkpoint fails, the running sessions are
	 *   interrupted and its failure is thrown. In a slice, a running session that cannot be interrupted when the
	 *   host interrupts the command or the grace period ends, or the host's interrupt record that cannot be read,
	 *   also fails the run.
	 * @throws InterruptedException if the thread is interrupted while it waits for a session. Every running session
	 *   is interrupted too.
	 */
	public void run() throws IOException, InterruptedException
	{
		List<TrialJob> trials = new ArrayList<>();
		for (TrialBatch batch : batches)
		{
			List<DrawnTestCase> testCases = batch.testCases(contract);
			for (int position = 0; position < testCases.size(); ++position)
			{
				if (!batch.isDecided(position))
					trials.add(new TrialJob(batch, position, testCases.get(position), Optional.empty()));
			}
		}
		try
		{
			for (TrialJob trial : trials)
			{
				Optional<SessionResult.Completed> reused = trial.batch().reusable(trial.position());
				if (reused.isPresent())
					decideTools(trial, reused.get());
				else
					queue.add(trial);
			}
			while (true)
			{
				int decidedBefore = endedTrials();
				startSessions();
				if (endedTrials() > decidedBefore)
					save();
				if (inFlight.isEmpty())
					break;
				Ended ended = awaitEnd();
				// The slice ended, and the sessions that still ran were cancelled
				if (ended == null)
					break;
				inFlight.remove(ended.job());
				checkObserverFailure();
				recordDuration(ended);
				int endedBefore = endedTrials();
				switch (ended.job())
				{
					case TrialJob trial -> trialEnded(trial, ended.result(), ended.failure());
					case EvaluatorJob evaluator -> evaluatorEnded(evaluator, ended.result(), ended.failure());
					case CheckJob check -> checkEnded(check, ended.result());
				}
				if (endedTrials() > endedBefore)
					save();
			}
		}
		catch (InterruptedException e)
		{
			try
			{
				checkpointCancellation(hostInterrupted());
			}
			catch (IOException suppressed)
			{
				e.addSuppressed(suppressed);
			}
			interruptSessions(e);
			throw e;
		}
		catch (IOException e)
		{
			interruptSessions(e);
			throw e;
		}
		if (deletionFailure != null)
			throw deletionFailure;
		if (auditFailure != null)
			throw auditFailure;
		// Trials that the slice's admission rule left in the queue run in a later command
		if (stopReason == null && !queue.isEmpty())
			stop(SLICE_ENDED);
		if (stopReason == null)
			return;
		for (TrialBatch batch : batches)
		{
			if (!batch.isFinished())
				batch.stop(stopReason, paused);
		}
	}

	/**
	 * Interrupts every running session while preserving the cause of the run's failure.
	 *
	 * @param failure the run's failure, which receives any failures to interrupt a session
	 */
	private void interruptSessions(Exception failure)
	{
		for (SessionHandle handle : inFlight.values())
		{
			try
			{
				handle.interrupt();
			}
			catch (IOException e)
			{
				failure.addSuppressed(e);
			}
		}
	}

	/**
	 * Selects the retained prefix for an admitted trial, or settles the original launch before a replacement.
	 *
	 * @param trial the trial about to run
	 * @return the broker's resumable prefix, or empty when a fresh launch is allowed
	 * @throws IOException if the broker cannot settle an earlier launch, or the checkpoint fails
	 */
	private Optional<RetainedTrialClaim> reconcile(TrialJob trial) throws IOException
	{
		TrialBatch batch = trial.batch();
		int position = trial.position();
		PilotTrialRecovery state = batch.recovery(position);
		if (state.requestId().isEmpty())
		{
			pauseIfExhausted(batch, position, state.infrastructureAttempts());
			return Optional.empty();
		}
		UUID requestId = state.requestId().orElseThrow();
		SessionPort trials = batch.trialSessions();
		RetainedTrialResponse observed = observe(trials, requestId, noun);
		if (observed.status() == Status.READY && state.discard().isEmpty())
		{
			int completed = observed.completedTurns().orElseThrow();
			int remembered = state.progress().completedTurn();
			if (completed <= trial.testCase().turns().size() && (completed == remembered ||
				(completed == remembered + 1 && !state.progress().endedEarly())))
			{
				return Optional.of(new RetainedTrialClaim(requestId, observed.identity().orElseThrow(), completed));
			}
		}
		discard(trials, observed, noun);
		Discard intent = state.discard().orElse(new Discard(
			"The previous " + noun + " launch " + requestId + " did not have a resumable checkpoint", true));
		finishRetirement(trial, intent);
		return Optional.empty();
	}

	/**
	 * Waits for the next session to end. In a slice, the wait also ends when the host interrupts the command or the
	 * grace period ends: the sessions that still run are then interrupted and the run stops.
	 *
	 * @return the end of a session, or {@code null} if the run cancelled the sessions that still ran
	 * @throws IOException if the host's interrupt record cannot be read, or a session cannot be interrupted
	 * @throws InterruptedException if the thread is interrupted while it waits for a session
	 */
	private Ended awaitEnd() throws IOException, InterruptedException
	{
		if (slice == null)
			return events.take();
		while (true)
		{
			if (slice.settings().background() && cancellationEnd == null &&
				slice.interrupts().isInterruptedAfter(slice.start()))
				cancellationEnd = slice.clock().instant().plus(slice.settings().grace());
			Instant graceEnd = slice.graceEnd();
			if (cancellationEnd != null)
				graceEnd = cancellationEnd;
			Duration untilGraceEnd = Duration.between(slice.clock().instant(), graceEnd);
			Duration wait = slice.settings().pollInterval();
			if (untilGraceEnd.compareTo(wait) < 0)
				wait = untilGraceEnd;
			if (wait.isNegative())
				wait = Duration.ZERO;
			Ended ended = events.poll(wait.toNanos(), TimeUnit.NANOSECONDS);
			if (ended != null)
				return ended;
			if (!slice.settings().background() && slice.interrupts().isInterruptedAfter(slice.start()))
			{
				cancel(hostInterrupted());
				return null;
			}
			if (!slice.clock().instant().isBefore(graceEnd))
			{
				String reason = SLICE_ENDED;
				if (slice.settings().background())
					reason = "The user cancelled the background driver";
				cancel(reason);
				return null;
			}
		}
	}

	/**
	 * Interrupts the sessions that still run and stops the run. Their trials are not infrastructure attempts,
	 * and they run again as the same logical trials. Every session is interrupted even if interrupting one fails.
	 *
	 * @param reason why the run stopped
	 * @throws IOException if a session cannot be interrupted
	 */
	private void cancel(String reason) throws IOException
	{
		stop(reason);
		checkpointCancellation(reason);
		IOException failure = null;
		for (SessionHandle handle : inFlight.values())
		{
			try
			{
				handle.interrupt();
			}
			catch (IOException e)
			{
				if (failure == null)
					failure = e;
				else
					failure.addSuppressed(e);
			}
		}
		inFlight.clear();
		if (failure != null)
			throw failure;
	}

	/**
	 * Records noncharging cancellation intents before the run interrupts handles or drops queued evaluators.
	 *
	 * @param reason why the run cancelled the sessions
	 * @throws IOException if those intents cannot be recorded
	 */
	private void checkpointCancellation(String reason) throws IOException
	{
		Discard intent = new Discard(reason, false);
		boolean changed = false;
		for (Job job : inFlight.keySet())
			changed |= job.batch().markDiscard(job.position(), intent);
		for (Job job : queue)
		{
			if (job instanceof EvaluatorJob || job instanceof CheckJob)
				changed |= job.batch().markDiscard(job.position(), intent);
		}
		if (changed)
			save();
	}

	/**
	 * Records how long a trial session took if it completed, for the slice's admission rule.
	 *
	 * @param ended the end of a session
	 */
	private void recordDuration(Ended ended)
	{
		Instant started = startedAt.remove(ended.job());
		if (started != null && ended.job() instanceof TrialJob && ended.result() instanceof SessionResult.Completed)
			evidence.recordDuration(Duration.between(started, slice.clock().instant()));
	}

	/**
	 * Returns the number of trials that ended, with a decision or without one that the proposal's tools could give.
	 *
	 * @return the number of trials
	 */
	private int endedTrials()
	{
		int ended = 0;
		for (TrialBatch batch : batches)
			ended += batch.finished();
		return ended;
	}

	/**
	 * Serializes snapshots from scheduling and turn-observer threads.
	 *
	 * @throws IOException if the checkpoint cannot be written
	 */
	private void save() throws IOException
	{
		synchronized (checkpointLock)
		{
			checkObserverFailure();
			checkpoint.save();
		}
	}

	/**
	 * Transfers a checkpoint failure from a turn observer to the run's thread.
	 *
	 * @throws IOException if an observer could not write its checkpoint
	 */
	private void checkObserverFailure() throws IOException
	{
		IOException failure = observerCheckpointFailure;
		if (failure != null)
			throw failure;
	}

	/**
	 * Records a completed turn before its session can send another turn.
	 *
	 * @param trial the trial that finished the turn
	 * @param requestId the original launch
	 * @param progress the observer's decision
	 * @throws IOException if the launch no longer accepts turns or the checkpoint fails
	 */
	private void saveReceipt(TrialJob trial, UUID requestId, TurnObserver.Progress progress)
		throws IOException
	{
		synchronized (checkpointLock)
		{
			trial.batch().receipt(trial.position(), requestId, progress);
			checkObserverFailure();
			try
			{
				checkpoint.save();
			}
			catch (IOException e)
			{
				observerCheckpointFailure = e;
				throw e;
			}
		}
	}

	/**
	 * Starts queued sessions while capacity is free and the run has not stopped. In a slice, a trial starts only if
	 * the slice's admission rule admits it, and an evaluator starts until the grace period ends.
	 *
	 * @throws IOException if a trial's source, the checkpoint or an earlier launch cannot be used
	 */
	private void startSessions() throws IOException
	{
		if (slice != null && slice.settings().background() && cancellationEnd == null &&
			slice.interrupts().isInterruptedAfter(slice.start()))
			cancellationEnd = slice.clock().instant().plus(slice.settings().grace());
		while (stopReason == null && inFlight.size() < ceiling)
		{
			checkObserverFailure();
			Job job = nextAdmitted();
			if (job == null)
				return;
			if (job instanceof TrialJob trial)
			{
				TrialSource source = trial.batch().source(trial.position());
				StagedTarget.read(source.directory(), source.inventory(), target);
				Optional<RetainedTrialClaim> claim = reconcile(trial);
				if (stopReason != null)
					return;
				job = new TrialJob(trial.batch(), trial.position(), trial.testCase(), claim);
			}
			else if (job instanceof EvaluatorJob evaluating)
			{
				// The trial runs again after another scope's evaluator failed, so its verdicts are not needed
				if (evaluating.scopes().isAbandoned())
					continue;
				// A session that ran since the evaluator was queued may have stored the verdicts that it needs
				Optional<EvaluatorJob> rest = withStoredVerdicts(evaluating);
				if (rest.isEmpty())
					continue;
				job = rest.get();
			}
			else if (job instanceof CheckJob check && check.held().isDropped(check.assertionId()))
			{
				// The other session of the assertion's check ended without a verdict, so this one decides nothing
				checkEnds(check.held());
				continue;
			}
			SessionRequest request = switch (job)
			{
				case TrialJob trial -> trialRequest(trial);
				case EvaluatorJob evaluating -> evaluator.request(evaluatorProfile(evaluating.batch()),
					evaluating.testCase(),
					evaluating.trial(),
					evaluating.evaluated(), evaluating.results(), evaluating.section());
				case CheckJob check -> evaluator.request(contract.evaluator().withResolution(
					check.check().resolution()), check.testCase(), check.trial(), List.of(check.assertion()),
					check.results(), check.held().section());
			};
			if (slice != null)
				startedAt.put(job, slice.clock().instant());
			checkObserverFailure();
			SessionPort port = sessions;
			if (job instanceof TrialJob trial)
				port = trial.batch().trialSessions();
			else if (job instanceof EvaluatorJob evaluating)
				port = evaluatorPort(evaluating.batch());
			else if (job instanceof CheckJob check)
				port = evaluatorPort(check.batch());
			SessionHandle handle;
			try
			{
				if (job instanceof TrialJob trial && port.recoversTrials())
				{
					UUID requestId = trial.batch().recovery(trial.position()).requestId().orElseThrow();
					handle = port.startTrial(request, requestId, trial.claim());
				}
				else if (job instanceof EvaluatorJob evaluating)
					handle = port.startEvaluator(request, evaluatorProfile(evaluating.batch()).agent());
				else if (job instanceof CheckJob check)
					handle = port.startEvaluator(request, check.check().resolution().agent());
				else
					handle = port.start(request);
			}
			catch (IOException e)
			{
				startedAt.remove(job);
				sessionFailed(job, "The " + roleName(job) + " session could not start: " + Driver.describe(e));
				continue;
			}
			inFlight.put(job, handle);
			Job started = job;
			handle.completion().whenComplete((result, failure) -> events.add(new Ended(started, result, failure)));
		}
	}

	/**
	 * Builds a trial request and checkpoints its original launch before it can be published.
	 *
	 * @param trial the assigned control trial
	 * @return the session request with its observer
	 * @throws IOException if a fresh launch cannot be checkpointed
	 */
	private SessionRequest trialRequest(TrialJob trial) throws IOException
	{
		TrialBatch batch = trial.batch();
		TrialSource source = batch.source(trial.position());
		return new SessionRequest(SessionRole.TRIAL, batch.part(), source.directory(), trial.testCase().turns(), List.of(),
			batch.test().timeLimit(), batch.cell().profile(), TestWorkspace.of(batch.test(), trial.testCase().testCase()),
			Optional.empty(), source.control(), source.plugins()).
			withTurnObserver(trialObserver(trial));
	}

	/**
	 * Creates the observer with the durable state for the trial's exact launch.
	 *
	 * @param trial the admitted trial
	 * @return the observer
	 * @throws IOException if a fresh launch cannot be checkpointed
	 */
	private TurnObserver trialObserver(TrialJob trial) throws IOException
	{
		TrialBatch batch = trial.batch();
		SessionPort trials = batch.trialSessions();
		if (!trials.recoversTrials())
			return EarlyTrialEnd.forTest(batch.test(), trial.testCase().testCase(), trials);
		if (trial.claim().isEmpty())
		{
			batch.begin(trial.position(), UUID.randomUUID());
			save();
		}
		PilotTrialRecovery state = batch.recovery(trial.position());
		UUID requestId = state.requestId().orElseThrow();
		return EarlyTrialEnd.forTest(batch.test(), trial.testCase().testCase(), trials, state.progress(),
			progress -> saveReceipt(trial, requestId, progress));
	}

	/**
	 * Removes the first queued session that may start now from the queue.
	 *
	 * @return the session, or {@code null} if the queue holds none: it is empty, or its trials are not admitted
	 */
	private Job nextAdmitted()
	{
		Iterator<Job> candidates = queue.iterator();
		while (candidates.hasNext())
		{
			Job job = candidates.next();
			boolean startable = switch (job)
			{
				// An abandoned evaluator is dropped at once instead of waiting for a running session
				case EvaluatorJob evaluating -> evaluating.scopes().isAbandoned() || !waitsForRunningEvaluator(evaluating);
				case TrialJob trial -> slice == null || isAdmitted(trial);
				// A check runs while its trial's evidence exists, so it starts before another trial does
				case CheckJob _ -> true;
			};
			if (startable)
			{
				candidates.remove();
				return job;
			}
		}
		return null;
	}

	/**
	 * Indicates whether the slice admits a trial: it is expected to end by the slice's deadline.
	 *
	 * @param trial the trial
	 * @return {@code true} if the slice admits it
	 */
	private boolean isAdmitted(TrialJob trial)
	{
		if (slice.settings().background())
			return cancellationEnd == null;
		return evidence.admits(slice.clock().instant(), slice.deadline(), trial.batch().test().timeLimit());
	}

	/**
	 * Returns the name of a session's role.
	 *
	 * @param job the session's work
	 * @return {@code trial} or {@code evaluator}
	 */
	private static String roleName(Job job)
	{
		return switch (job)
		{
			case TrialJob _ -> "trial";
			case EvaluatorJob _ -> "evaluator";
			case CheckJob _ -> "consistency check";
		};
	}

	/**
	 * Consumes the end of a trial session. A completed trial's built-in tools decide it or send it to its evaluator.
	 *
	 * @param trial the trial
	 * @param result the session's result, or {@code null} if the session failed with an exception
	 * @param failure the exception, or {@code null}
	 * @throws IOException if the checkpoint fails or the original launch has not settled
	 */
	private void trialEnded(TrialJob trial, SessionResult result, Throwable failure) throws IOException
	{
		switch (result)
		{
			case null -> infrastructureFailed(trial, "The trial session failed: " + Driver.describe(failure));
			case SessionResult.Completed completed -> decideTools(trial, completed);
			case SessionResult.RateLimited _ ->
			{
				retire(trial, new Discard("The provider rate-limited the " + noun + " trial", false));
				queue.addFirst(fresh(trial));
			}
			case SessionResult.Refused refused ->
			{
				retire(trial, new Discard("The provider refused the " + noun + " trial", false));
				refused(fresh(trial), refused);
			}
			case SessionResult.Interrupted _ -> stopCancelled(trial, "The trial session was interrupted");
			case SessionResult.Failed failed -> infrastructureFailed(trial, failed.reason());
			case SessionResult.LaunchRefused refused when trial.claim().isPresent() ->
				infrastructureFailed(trial, refused.reason());
			case SessionResult.LaunchRefused refused -> stopCancelled(trial, refused.reason());
		}
	}

	/**
	 * Runs a completed trial's built-in tools, as {@link Driver} does for a campaign's trial: a tool that failed under
	 * {@code on_tool_failure: fail} fails its own assertion and no other, so the trial still waits for an evaluator of
	 * the assertions without a {@code tool} and the assertions whose failed tool leaves them to the evaluator. A trial
	 * whose tools decide every assertion starts no evaluator. A tool that the trial's record cannot decide makes the
	 * trial a failed trial with a recorded reason. Unreadable or unrenderable evidence makes it an infrastructure
	 * attempt.
	 *
	 * @param trial the trial
	 * @param completed the trial session's result
	 * @throws IOException if the checkpoint fails or the original launch has not settled
	 */
	private void decideTools(TrialJob trial, SessionResult.Completed completed) throws IOException
	{
		TrialBatch batch = trial.batch();
		DrawnTestCase testCase = trial.testCase();
		if (completed.timedOut())
		{
			batch.failed(trial.position(), completed, TrialLimits.timeLimitRecord(batch.test().timeLimit(), completed));
			return;
		}
		List<BuiltInToolResult> results;
		String section = "";
		try
		{
			TrialEvidence evidence = TrialEvidence.read(batch.trialSessions(), completed);
			results = batch.test().decide(testCase.testCase(), evidence);
			if (contract.evaluator().prompt().contains("{{evidence}}"))
				section = evidence.render();
		}
		catch (UndecidableToolException e)
		{
			batch.failed(trial.position(), completed, "The built-in tools could not be decided: " +
				Driver.describe(e));
			return;
		}
		catch (IOException e)
		{
			infrastructureFailed(trial, "The built-in tools could not be decided: " + Driver.describe(e));
			return;
		}
		List<EvaluatedAssertion> evaluated = EvaluatedAssertion.of(batch.test(), contract.requirements(), results);
		if (evaluated.isEmpty())
		{
			// Every assertion has a tool that decided it, so no evaluator has anything to decide
			boolean failed = results.stream().anyMatch(BuiltInToolResult::failsTrial);
			Map<String, Boolean> assertions = new LinkedHashMap<>();
			for (BuiltInToolResult result : results)
				assertions.put(result.assertion().id(), result.passed());
			String record;
			if (failed)
				record = Driver.toolRecord("Failed built-in tools:", Driver.failedTools(results));
			else
				record = Driver.toolRecord("Passed built-in tools:", results);
			batch.decided(new TrialDecision(trial.position(), testCase, completed, results, List.of(), Map.of(),
				assertions, record));
			if (!failed && batch.deletesPassingProjects())
				deleteProjects(completed);
			return;
		}
		// Each evidence scope is evaluated in its own session, the response scope first
		TrialScopes scopes = new TrialScopes(evaluated);
		Map<EvidenceScope, List<EvaluatedAssertion>> byScope = new EnumMap<>(EvidenceScope.class);
		for (EvaluatedAssertion assertion : evaluated)
			byScope.computeIfAbsent(assertion.scope(), _ -> new ArrayList<>()).add(assertion);
		List<EvaluatorJob> jobs = new ArrayList<>();
		for (Map.Entry<EvidenceScope, List<EvaluatedAssertion>> entry : byScope.entrySet())
		{
			List<EvaluatedAssertion> assertions = List.copyOf(entry.getValue());
			Map<String, VerdictKey> byId = new LinkedHashMap<>();
			if (entry.getKey() == EvidenceScope.RESPONSE)
			{
				List<VerdictKey> keys = verdicts.keys(evaluatorProfile(batch), testCase, assertions, completed);
				for (int i = 0; i < assertions.size(); ++i)
					byId.put(assertions.get(i).assertion().id(), keys.get(i));
			}
			Map<String, VerdictRecord> kept = batch.keptVerdicts(trial.position(), testCase, completed,
				assertions);
			List<EvaluatedAssertion> unkept = new ArrayList<>();
			for (EvaluatedAssertion assertion : assertions)
			{
				if (!kept.containsKey(assertion.assertion().id()))
					unkept.add(assertion);
			}
			EvaluatorJob evaluating = new EvaluatorJob(batch, trial.position(), testCase, completed, List.copyOf(unkept),
				results,
				section, 1, assertions, Collections.unmodifiableMap(byId), Map.copyOf(kept), scopes);
			Optional<EvaluatorJob> rest = withStoredVerdicts(evaluating);
			if (rest.isPresent())
				jobs.add(rest.get());
		}
		for (EvaluatorJob job : jobs.reversed())
			queue.addFirst(job);
	}

	/**
	 * Takes the stored verdicts of an evaluated trial. A trial whose assertions all have one is decided by them and
	 * starts no evaluator session; otherwise the session decides only the assertions without one.
	 *
	 * @param evaluating the evaluated trial
	 * @return the evaluator session that decides the rest, or empty if the stored verdicts decided the trial
	 * @throws IOException if the stored verdicts cannot be read
	 */
	private Optional<EvaluatorJob> withStoredVerdicts(EvaluatorJob evaluating) throws IOException
	{
		if (evaluating.keys().isEmpty())
		{
			if (!evaluating.evaluated().isEmpty())
				return Optional.of(evaluating);
			// The trial kept the verdict of every assertion of the scope
			decided(evaluating, new ScopeDecision(VerdictRecords.evaluation(evaluating.assertions(), evaluating.stored(),
				evaluating.trialName()), evaluating.stored(), Set.of()));
			return Optional.empty();
		}
		Map<String, VerdictRecord> stored = new HashMap<>(evaluating.stored());
		List<EvaluatedAssertion> missing = new ArrayList<>();
		for (EvaluatedAssertion assertion : evaluating.evaluated())
		{
			String id = assertion.assertion().id();
			Optional<VerdictRecord> found = verdicts.find(evaluating.keys().get(id));
			if (found.isPresent())
				stored.put(id, found.get());
			else
				missing.add(assertion);
		}
		if (missing.isEmpty())
		{
			decided(evaluating, new ScopeDecision(VerdictRecords.evaluation(evaluating.assertions(), stored,
				evaluating.trialName()), stored, Set.of()));
			return Optional.empty();
		}
		return Optional.of(new EvaluatorJob(evaluating.batch(), evaluating.position(), evaluating.testCase(),
			evaluating.trial(),
			List.copyOf(missing), evaluating.results(), evaluating.section(), evaluating.attempt(), evaluating.assertions(),
			evaluating.keys(), Map.copyOf(stored), evaluating.scopes()));
	}

	/**
	 * Indicates whether an evaluator session waits for a running one that decides one of its assertions' keys, so that
	 * it takes that session's verdict instead of deciding the same evidence again.
	 *
	 * @param evaluating the evaluated trial
	 * @return {@code true} if a running evaluator session decides one of the keys of {@code evaluating}
	 */
	private boolean waitsForRunningEvaluator(EvaluatorJob evaluating)
	{
		if (evaluating.keys().isEmpty())
			return false;
		Set<VerdictKey> needed = new HashSet<>();
		for (EvaluatedAssertion assertion : evaluating.evaluated())
			needed.add(evaluating.keys().get(assertion.assertion().id()));
		for (Job running : inFlight.keySet())
		{
			if (running instanceof EvaluatorJob other && !other.keys().isEmpty())
			{
				for (EvaluatedAssertion assertion : other.evaluated())
				{
					if (needed.contains(other.keys().get(assertion.assertion().id())))
						return true;
				}
			}
		}
		return false;
	}

	/**
	 * Consumes the end of an evaluator session. A valid evaluation decides the trial; any other result reruns the
	 * evaluator until it has failed {@value Driver#EVALUATOR_ATTEMPTS} times.
	 *
	 * @param evaluating the evaluated trial
	 * @param result the session's result, or {@code null} if the session failed with an exception
	 * @param failure the exception, or {@code null}
	 * @throws IOException if the checkpoint fails or the original launch has not settled
	 */
	private void evaluatorEnded(EvaluatorJob evaluating, SessionResult result, Throwable failure) throws IOException
	{
		// The trial runs again after another scope's evaluator failed, so this session's verdicts are not needed
		if (evaluating.scopes().isAbandoned())
			return;
		switch (result)
		{
			case null -> sessionFailed(evaluating, "The evaluator session failed: " + Driver.describe(failure));
			case SessionResult.Completed completed ->
			{
				Optional<List<AssertionVerdict>> decided = evaluator.verdicts(completed, evaluating.evaluated());
				if (decided.isEmpty())
				{
					sessionFailed(evaluating, "The evaluator's output does not match its result schema");
					return;
				}
				decided(evaluating, recorded(evaluating, decided.get()));
			}
			// A rate limit is not a failure of the evaluator, which reruns once the shared hold ends
			case SessionResult.RateLimited _ -> queue.addFirst(evaluating);
			case SessionResult.Refused refused -> refused(evaluating, refused);
			// Like an interrupted trial, an interrupted evaluator is not an attempt of the evaluator or of its trial
			case SessionResult.Interrupted _ -> stopCancelled(evaluating, "The evaluator session was interrupted");
			case SessionResult.Failed failed -> sessionFailed(evaluating, failed.reason());
			case SessionResult.LaunchRefused refused -> stopCancelled(evaluating, refused.reason());
		}
	}

	/**
	 * Stores the verdicts of an evaluator session under their keys and returns the trial's evaluation. The first verdict
	 * stored under a key counts, so a verdict that another trial's session stored first replaces this session's.
	 *
	 * @param evaluating the evaluated trial
	 * @param decided the session's verdict of each assertion that it decides
	 * @return the scope's evaluation and the verdict that counts for each of its assertions
	 * @throws IOException if the verdicts cannot be stored
	 */
	private ScopeDecision recorded(EvaluatorJob evaluating, List<AssertionVerdict> decided) throws IOException
	{
		TrialProfile profile = evaluatorProfile(evaluating.batch()).profile();
		String trial = evaluating.trialName();
		Map<String, VerdictRecord> counted = new HashMap<>(evaluating.stored());
		Set<String> fresh = new HashSet<>();
		for (AssertionVerdict verdict : decided)
			fresh.add(verdict.assertion());
		if (evaluating.keys().isEmpty())
		{
			for (AssertionVerdict verdict : decided)
				counted.put(verdict.assertion(), new VerdictRecord(verdict, profile.model(), profile.effort(), trial));
			if (evaluating.stored().isEmpty())
				return new ScopeDecision(AssertionVerdict.evaluation(decided), counted, fresh);
			return new ScopeDecision(VerdictRecords.evaluation(evaluating.assertions(), counted, trial), counted,
				fresh);
		}
		for (AssertionVerdict verdict : decided)
		{
			VerdictKey key = evaluating.keys().get(verdict.assertion());
			counted.put(verdict.assertion(), verdicts.write(key, new VerdictRecord(verdict, profile.model(),
				profile.effort(), trial)));
		}
		return new ScopeDecision(VerdictRecords.evaluation(evaluating.assertions(), counted, trial), counted, fresh);
	}

	/**
	 * Records the verdict of one evidence scope of a trial, and records the trial once every scope is decided. A
	 * trial that passes every assertion has its effects and its copy of the initial project deleted if its batch
	 * deletes them; a trial that fails one keeps them as the evidence of its failure.
	 *
	 * @param evaluating the evaluated trial
	 * @param scope   the evaluator's verdict of the scope's assertions
	 */
	private void decided(EvaluatorJob evaluating, ScopeDecision scope)
	{
		Optional<Evaluation> trialEvaluation = evaluating.scopes().decide(evaluating.scope(), scope);
		if (trialEvaluation.isEmpty())
			return;
		Evaluation evaluation = trialEvaluation.get();
		Set<String> failed = new HashSet<>();
		for (FailedAssertion failure : evaluation.failures())
			failed.add(failure.assertionId());
		Map<String, Boolean> assertions = new LinkedHashMap<>();
		for (BuiltInToolResult result : evaluating.results())
			assertions.put(result.assertion().id(), result.passed());
		for (EvaluatedAssertion assertion : evaluating.scopes().assertions())
		{
			String id = assertion.assertion().id();
			assertions.put(id, !failed.contains(id));
		}
		List<BuiltInToolResult> failedTools = Driver.failedTools(evaluating.results());
		String record = evaluation.rationale();
		if (!failedTools.isEmpty())
			record = Driver.toolRecord("Failed built-in tools:", failedTools) + "\n\n" + record;
		TrialBatch batch = evaluating.batch();
		TrialDecision decision = new TrialDecision(evaluating.position(), evaluating.testCase(), evaluating.trial(),
			evaluating.results(), evaluating.scopes().assertions(), evaluating.scopes().verdicts(), assertions,
			record);
		// The checks read the trial's evidence, which a passing trial's deletion removes
		List<CheckJob> checks = new ArrayList<>();
		CheckedTrial held = new CheckedTrial(batch, decision, evaluating.section());
		for (EvaluatedAssertion assertion : evaluating.scopes().assertions())
		{
			String id = assertion.assertion().id();
			PilotCheck check = batch.checks().get(id);
			// An assertion whose verdict a stored record gave was not evaluated in this trial's session
			if (check == null || !evaluating.scopes().fresh().contains(id))
				continue;
			EvaluatedAssertion frozen = assertion.withStatement(check.text());
			held.expect(id);
			for (int repeat = 0; repeat < CHECKS_PER_ASSERTION; ++repeat)
			{
				checks.add(new CheckJob(batch, evaluating.position(), evaluating.testCase(), evaluating.trial(),
					frozen, check, evaluating.results(), held, repeat, 1));
			}
		}
		if (checks.isEmpty())
		{
			settle(decision, batch);
			return;
		}
		for (CheckJob job : checks.reversed())
			queue.addFirst(job);
	}

	/**
	 * Records a trial's decision and, if the trial passed every assertion, deletes its project copies when its batch
	 * deletes them.
	 *
	 * @param decision the trial's decision
	 * @param batch    the trial's batch
	 */
	private void settle(TrialDecision decision, TrialBatch batch)
	{
		batch.decided(decision);
		if (decision.assertions().containsValue(false) || !batch.deletesPassingProjects())
			return;
		deleteProjects(decision.trial());
	}

	/**
	 * Consumes the end of a consistency check session. The check decides nothing and never fails its trial: a session
	 * that cannot give a verdict leaves its assertion without one.
	 *
	 * @param check   the check
	 * @param result  the session's result, or {@code null} if the session failed with an exception
	 * @throws IOException if the checkpoint fails
	 */
	private void checkEnded(CheckJob check, SessionResult result) throws IOException
	{
		switch (result)
		{
			case null -> checkFailed(check);
			case SessionResult.Completed completed ->
			{
				Optional<List<AssertionVerdict>> decided = evaluator.verdicts(completed, List.of(check.assertion()));
				if (decided.isEmpty() || decided.get().size() != 1)
				{
					checkFailed(check);
					return;
				}
				check.held().record(check.assertionId(), check.repeat(), decided.get().getFirst());
				checkEnds(check.held());
			}
			// A rate limit is not a failure of the check, which reruns once the shared hold ends
			case SessionResult.RateLimited _ -> queue.addFirst(check);
			case SessionResult.Refused refused -> refused(check, refused);
			case SessionResult.Interrupted _ ->
				stopCancelled(check, "The consistency check session was interrupted");
			case SessionResult.Failed _ -> checkFailed(check);
			case SessionResult.LaunchRefused refused -> stopCancelled(check, refused.reason());
		}
	}

	/**
	 * Reruns a check that ended without a verdict until it has failed {@value Driver#EVALUATOR_ATTEMPTS} times, and
	 * then leaves its assertion without a consistency verdict.
	 *
	 * @param check the check
	 */
	private void checkFailed(CheckJob check)
	{
		if (check.attempt() < Driver.EVALUATOR_ATTEMPTS)
		{
			queue.addFirst(check.retry());
			return;
		}
		check.held().drop(check.assertionId());
		checkEnds(check.held());
	}

	/**
	 * Counts a check that ended, and records the trial once every check has.
	 *
	 * @param held the trial that waits for its checks
	 */
	private void checkEnds(CheckedTrial held)
	{
		if (!held.ends())
			return;
		TrialDecision decision = held.decision().withConsistency(held.consistency());
		try
		{
			audit(held);
		}
		catch (IOException e)
		{
			// The trial stays undecided with its project copies, so that a later run checks and audits it again
			if (auditFailure == null)
				auditFailure = e;
			else
				auditFailure.addSuppressed(e);
			stop("The audit of a checked trial could not be recorded: " + Driver.describe(e));
			return;
		}
		settle(decision, held.batch());
	}

	/**
	 * Hands a checked trial to its batch's audit while the trial's project copies exist. A trial with no assertion that
	 * both of its checks decided has nothing to audit.
	 *
	 * @param held the trial whose checks ended
	 * @throws IOException if the audit cannot be recorded
	 */
	private void audit(CheckedTrial held) throws IOException
	{
		TrialBatch batch = held.batch();
		TrialDecision decision = held.decision();
		String xhighAgent = evaluatorProfile(batch).agent();
		if (xhighAgent == null)
			xhighAgent = AssertionEvaluatorTiers.XHIGH_AGENT;
		List<PilotAudit.Assertion> assertions = new ArrayList<>();
		for (Map.Entry<String, AssertionVerdict[]> entry : held.given().entrySet())
		{
			String id = entry.getKey();
			AssertionEvaluatorTierResolution tier = batch.checks().get(id).resolution();
			VerdictRecord xhigh = decision.verdicts().get(id);
			assertions.add(new PilotAudit.Assertion(id, certifiedVerdict(tier, entry.getValue()[0]),
				certifiedVerdict(tier, entry.getValue()[1]), new EvaluatorVerdict(xhighAgent, xhigh.evaluatorModel(),
				xhigh.evaluatorEffort(), xhigh.verdict().verdict(), xhigh.verdict().rationale())));
		}
		if (assertions.isEmpty())
			return;
		batch.audits().audit(new PilotAudit(batch.cell().harness().orElse(null), decision.testCase().testId(),
			batch.trialName(decision.position()), decision.trial(), assertions));
	}

	/**
	 * Returns the verdict of one of a check's sessions.
	 *
	 * @param tier    the tier of the certified evaluator that the session ran under
	 * @param decided the session's decision
	 * @return the verdict, with the tier's agent, model and effort
	 */
	private static EvaluatorVerdict certifiedVerdict(AssertionEvaluatorTierResolution tier, AssertionVerdict decided)
	{
		return new EvaluatorVerdict(tier.agent(), tier.model(), tier.effort(), decided.verdict(), decided.rationale());
	}

	/**
	 * Deletes the effects and the copy of the initial project of a trial that passed every assertion. A failure to
	 * delete them is kept for the run's report and stops the run.
	 *
	 * @param trial the passing trial's session result
	 */
	private void deleteProjects(SessionResult.Completed trial)
	{
		try
		{
			directoryRemoval.remove(trial.effects());
			directoryRemoval.remove(trial.initialProject());
		}
		catch (IOException e)
		{
			if (deletionFailure == null)
				deletionFailure = e;
			else
				deletionFailure.addSuppressed(e);
			stop("The project copies of a passing trial could not be deleted: " + Driver.describe(e));
		}
	}

	/**
	 * Consumes a session that failed to start or ended without a usable result. An evaluator reruns until it has
	 * failed {@value Driver#EVALUATOR_ATTEMPTS} times; then, like a failed trial, its trial is an infrastructure
	 * attempt.
	 *
	 * @param job the session's work
	 * @param reason why the session failed
	 * @throws IOException if the checkpoint fails or the original launch has not settled
	 */
	private void sessionFailed(Job job, String reason) throws IOException
	{
		switch (job)
		{
			case CheckJob check -> checkFailed(check);
			case TrialJob trial -> infrastructureFailed(trial, reason);
			case EvaluatorJob evaluating when evaluating.attempt() < Driver.EVALUATOR_ATTEMPTS ->
				queue.addFirst(evaluating.retry());
			case EvaluatorJob evaluating ->
			{
				evaluating.scopes().abandon();
				infrastructureFailed(evaluating, "The evaluator failed " + Driver.EVALUATOR_ATTEMPTS + " times. Last " +
					"failure: " + reason);
			}
		}
	}

	/**
	 * Records a trial attempt that ended without an outcome. The logical trial runs again with the same
	 * test case, unless it has now ended without an outcome {@value Campaign#INFRASTRUCTURE_FAILURE_LIMIT} times:
	 * then the run pauses.
	 *
	 * @param job    the session's work, which belongs to the logical trial
	 * @param reason why the attempt ended without an outcome
	 * @throws IOException if the checkpoint fails or the original launch has not settled
	 */
	private void infrastructureFailed(Job job, String reason) throws IOException
	{
		retire(job, new Discard(reason, true));
		if (job.batch().recovery(job.position()).infrastructureAttempts().size() < Campaign.INFRASTRUCTURE_FAILURE_LIMIT)
			queue.addFirst(fresh(job));
	}

	/**
	 * Pauses once the trial has spent its infrastructure allowance.
	 *
	 * @param batch    the trial's batch
	 * @param position the trial's draw position
	 * @param attempts why its earlier attempts ended
	 */
	private void pauseIfExhausted(TrialBatch batch, int position, List<String> attempts)
	{
		if (stopReason == null && attempts.size() >= Campaign.INFRASTRUCTURE_FAILURE_LIMIT)
		{
			stopReason = batch.exhaustionReason(position, attempts);
			paused = true;
		}
	}

	/**
	 * Records and settles a current launch before permitting a replacement.
	 *
	 * @param job the job associated with the original trial
	 * @param intent why the launch will be retired
	 * @throws IOException if the checkpoint fails or the broker has not settled the launch
	 */
	private void retire(Job job, Discard intent) throws IOException
	{
		TrialBatch batch = job.batch();
		if (batch.markDiscard(job.position(), intent))
		{
			save();
			SessionPort trials = batch.trialSessions();
			discard(trials, observe(trials, batch.recovery(job.position()).requestId().orElseThrow(), noun), noun);
		}
		finishRetirement(job, intent);
	}

	/**
	 * Records a settled launch's disposition and checkpoints it before the position can launch again.
	 *
	 * @param job the job associated with the original trial
	 * @param intent why the launch was retired
	 * @throws IOException if the checkpoint fails
	 */
	private void finishRetirement(Job job, Discard intent) throws IOException
	{
		TrialBatch batch = job.batch();
		int position = job.position();
		if (intent.charged())
			pauseIfExhausted(batch, position, batch.infrastructureAttempt(position, intent.reason()));
		else
			batch.clearLaunch(position);
		if (batch.trialSessions().recoversTrials())
			save();
	}

	/**
	 * Stops after a CAT interruption or launch refusal and preserves its noncharging disposition.
	 *
	 * @param job the job that was interrupted or refused
	 * @param reason why the run stopped
	 * @throws IOException if the checkpoint fails
	 */
	private void stopCancelled(Job job, String reason) throws IOException
	{
		if (job.batch().markDiscard(job.position(), new Discard(reason, false)))
			save();
		stop(reason);
	}

	/**
	 * Returns the same logical trial ready for a fresh launch.
	 *
	 * @param job the job that ran or evaluated the trial
	 * @return the original assignment without an earlier launch to resume
	 */
	private static TrialJob fresh(Job job)
	{
		return new TrialJob(job.batch(), job.position(), job.testCase(), Optional.empty());
	}

	/**
	 * Consumes a session that the provider refused. The session runs again once the harness's shared hold ends,
	 * unless the refusal followed a hold of the longest length.
	 *
	 * @param job     the session's work
	 * @param refused the session's result
	 */
	private void refused(Job job, SessionResult.Refused refused)
	{
		if (refused.afterLongestHold())
			stop("The provider refused a " + noun + " session after a 30-minute hold.");
		else
			queue.addFirst(job);
	}

	/**
	 * Stops the run from starting further sessions.
	 *
	 * @param reason why the run stopped
	 */
	private void stop(String reason)
	{
		if (stopReason == null)
			stopReason = reason;
	}


	/**
	 * Returns why the run stopped when the host interrupted its command.
	 *
	 * @return the reason
	 */
	private String hostInterrupted()
	{
		return "The host interrupted the command that ran the " + noun;
	}

	/**
	 * A session that the run starts.
	 */
	private sealed interface Job
	{
		/**
		 * Returns the batch that the session belongs to.
		 *
		 * @return the batch
		 */
		TrialBatch batch();

		/**
		 * Returns the position of the trial that the session runs or evaluates.
		 *
		 * @return the position
		 */
		int position();

		/**
		 * Returns the test case of the trial that the session runs or evaluates.
		 *
		 * @return the test case
		 */
		DrawnTestCase testCase();
	}

	/**
	 * A trial.
	 *
	 * @param batch the batch that the trial belongs to
	 * @param position the trial's position
	 * @param testCase the trial's test case
	 * @param claim the prior launch's prefix to resume, or empty for a fresh launch
	 */
	private record TrialJob(TrialBatch batch, int position, DrawnTestCase testCase, Optional<RetainedTrialClaim> claim)
		implements Job
	{
	}

	/**
	 * An evaluator of a completed trial.
	 *
	 * @param batch the batch that the trial belongs to
	 * @param position the trial's position
	 * @param testCase the trial's test case
	 * @param trial the trial session's result
	 * @param evaluated the assertions that the evaluator session decides: those of {@code assertions} without a stored
	 *   verdict
	 * @param results the results of the trial's built-in tools
	 * @param section the rendered trial evidence, or empty if the evaluator template does not name it
	 * @param attempt the number of this evaluator attempt, starting at 1
	 * @param assertions every evaluated assertion of the trial of the session's evidence scope, in order
	 * @param keys the key of each of {@code assertions} by its identifier, or empty for assertions of the
	 *   {@code actions} scope, whose verdicts are never recorded
	 * @param stored the stored verdicts of the other assertions, by assertion identifier
	 * @param scopes the verdicts of the trial's evidence scopes, which every scope's session shares
	 */
	private record EvaluatorJob(TrialBatch batch, int position, DrawnTestCase testCase, SessionResult.Completed trial,
		List<EvaluatedAssertion> evaluated, List<BuiltInToolResult> results, String section, int attempt,
		List<EvaluatedAssertion> assertions, Map<String, VerdictKey> keys, Map<String, VerdictRecord> stored,
		TrialScopes scopes)
		implements Job
	{
		/**
		 * Returns the next attempt of the evaluator.
		 *
		 * @return the attempt
		 */
		EvaluatorJob retry()
		{
			return new EvaluatorJob(batch, position, testCase, trial, evaluated, results, section, attempt + 1, assertions,
				keys, stored, scopes);
		}

		/**
		 * Returns the evidence scope of the assertions that the session decides.
		 *
		 * @return the scope
		 */
		EvidenceScope scope()
		{
			return assertions.getFirst().scope();
		}

		/**
		 * Returns the description of the trial that its stored verdicts name.
		 *
		 * @return the description
		 */
		String trialName()
		{
			return batch.trialName(position);
		}
	}

	/**
	 * One of the two sessions in which an assertion's certified evaluator evaluates a trial, as a consistency check.
	 *
	 * @param batch the batch that the trial belongs to
	 * @param position the trial's position
	 * @param testCase the trial's test case
	 * @param trial the trial session's result, whose evidence the check reads
	 * @param assertion the assertion with its frozen text
	 * @param check the tier that evaluates it
	 * @param results the results of the trial's built-in tools
	 * @param held the trial that waits for its checks
	 * @param repeat which of the assertion's sessions this is, from 0
	 * @param attempt the number of this attempt of the session, starting at 1
	 */
	private record CheckJob(TrialBatch batch, int position, DrawnTestCase testCase, SessionResult.Completed trial,
		EvaluatedAssertion assertion, PilotCheck check, List<BuiltInToolResult> results, CheckedTrial held,
		int repeat, int attempt) implements Job
	{
		/**
		 * Returns the next attempt of the session.
		 *
		 * @return the attempt
		 */
		CheckJob retry()
		{
			return new CheckJob(batch, position, testCase, trial, assertion, check, results, held, repeat,
				attempt + 1);
		}

		/**
		 * Returns the identifier of the assertion that the session evaluates.
		 *
		 * @return the identifier
		 */
		String assertionId()
		{
			return assertion.assertion().id();
		}
	}

	/**
	 * A decided trial that waits for the consistency checks of its assertions before its batch records it and its
	 * project copies are deleted.
	 * <p>
	 * <b>Thread Safety:</b> This class is not thread-safe. The run's thread is its only user.
	 */
	private static final class CheckedTrial
	{
		private final TrialBatch batch;
		private final TrialDecision decision;
		private final String section;
		private final Map<String, AssertionVerdict[]> verdicts = new LinkedHashMap<>();
		private final Set<String> dropped = new HashSet<>();
		private int outstanding;

		/**
		 * Creates a trial that waits for its checks.
		 *
		 * @param batch the trial's batch
		 * @param decision the trial's decision, without consistency verdicts
		 * @param section the rendered trial evidence, or empty if the evaluator template does not name it
		 */
		CheckedTrial(TrialBatch batch, TrialDecision decision, String section)
		{
			this.batch = batch;
			this.decision = decision;
			this.section = section;
		}

		/**
		 * Expects the sessions of an assertion's check.
		 *
		 * @param assertionId the assertion
		 */
		void expect(String assertionId)
		{
			verdicts.put(assertionId, new AssertionVerdict[CHECKS_PER_ASSERTION]);
			outstanding += CHECKS_PER_ASSERTION;
		}

		/**
		 * Returns the trial's batch.
		 *
		 * @return the batch
		 */
		TrialBatch batch()
		{
			return batch;
		}

		/**
		 * Returns the trial's decision.
		 *
		 * @return the decision
		 */
		TrialDecision decision()
		{
			return decision;
		}

		/**
		 * Returns the rendered trial evidence.
		 *
		 * @return the evidence, or empty if the evaluator template does not name it
		 */
		String section()
		{
			return section;
		}

		/**
		 * Records the verdict of one session.
		 *
		 * @param assertionId the assertion
		 * @param repeat which of the assertion's sessions gave it
		 * @param verdict the session's decision
		 */
		void record(String assertionId, int repeat, AssertionVerdict verdict)
		{
			verdicts.get(assertionId)[repeat] = verdict;
		}

		/**
		 * Leaves an assertion without consistency verdicts, because one of its sessions could not give a verdict.
		 *
		 * @param assertionId the assertion
		 */
		void drop(String assertionId)
		{
			dropped.add(assertionId);
		}

		/**
		 * Indicates whether an assertion has no consistency verdicts.
		 *
		 * @param assertionId the assertion
		 * @return {@code true} if one of its sessions could not give a verdict
		 */
		boolean isDropped(String assertionId)
		{
			return dropped.contains(assertionId);
		}

		/**
		 * Counts a session that ended.
		 *
		 * @return {@code true} if every session of the trial has ended
		 */
		boolean ends()
		{
			--outstanding;
			return outstanding == 0;
		}

		/**
		 * Returns the decisions of the assertions whose sessions both gave one.
		 *
		 * @return the decisions of each assertion's sessions, by assertion identifier, in the order of the trial's
		 *   assertions
		 */
		Map<String, AssertionVerdict[]> given()
		{
			Map<String, AssertionVerdict[]> given = new LinkedHashMap<>();
			for (Map.Entry<String, AssertionVerdict[]> entry : verdicts.entrySet())
			{
				AssertionVerdict[] decided = entry.getValue();
				if (!dropped.contains(entry.getKey()) && decided[0] != null && decided[1] != null)
					given.put(entry.getKey(), decided);
			}
			return given;
		}

		/**
		 * Returns the verdicts of the assertions whose sessions both gave one.
		 *
		 * @return the verdicts by assertion identifier, in the order of the trial's assertions
		 */
		Map<String, PilotConsistency> consistency()
		{
			Map<String, PilotConsistency> consistency = new LinkedHashMap<>();
			for (Map.Entry<String, AssertionVerdict[]> entry : given().entrySet())
			{
				consistency.put(entry.getKey(), new PilotConsistency(entry.getValue()[0].verdict(),
					entry.getValue()[1].verdict()));
			}
			return consistency;
		}
	}

	/**
	 * The verdicts of a control trial's evidence scopes, each of which its own evaluator session decides. The trial is
	 * decided once every scope is.
	 * <p>
	 * <b>Thread Safety:</b> This class is not thread-safe. The run's thread is its only user.
	 */
	private static final class TrialScopes
	{
		private final List<EvaluatedAssertion> assertions;
		private final Set<EvidenceScope> scopes = EnumSet.noneOf(EvidenceScope.class);
		private final Map<EvidenceScope, Evaluation> decided = new EnumMap<>(EvidenceScope.class);
		private final Map<String, VerdictRecord> verdicts = new HashMap<>();
		private final Set<String> fresh = new HashSet<>();
		private boolean abandoned;

		/**
		 * Creates the verdicts of a trial whose scopes are not decided yet.
		 *
		 * @param assertions every evaluated assertion of the trial, in order
		 */
		TrialScopes(List<EvaluatedAssertion> assertions)
		{
			this.assertions = List.copyOf(assertions);
			for (EvaluatedAssertion assertion : assertions)
				scopes.add(assertion.scope());
		}

		/**
		 * Returns every evaluated assertion of the trial.
		 *
		 * @return the assertions, in order
		 */
		List<EvaluatedAssertion> assertions()
		{
			return assertions;
		}

		/**
		 * Returns the verdict that counts for each evaluated assertion of the decided scopes.
		 *
		 * @return the verdicts by assertion identifier
		 */
		Map<String, VerdictRecord> verdicts()
		{
			return verdicts;
		}

		/**
		 * Returns the assertions whose verdict an evaluator session of this trial gave, which excludes those whose
		 * verdict a stored record gave.
		 *
		 * @return the identifiers of the assertions
		 */
		Set<String> fresh()
		{
			return fresh;
		}

		/**
		 * Records the verdict of one scope.
		 *
		 * @param scope    the scope
		 * @param decision the verdict of the scope's assertions
		 * @return the trial's verdict once every scope is decided, the {@code response} scope's first, or empty
		 */
		Optional<Evaluation> decide(EvidenceScope scope, ScopeDecision decision)
		{
			decided.put(scope, decision.evaluation());
			verdicts.putAll(decision.verdicts());
			fresh.addAll(decision.fresh());
			if (!decided.keySet().equals(scopes))
				return Optional.empty();
			return Optional.of(TrialEvaluations.merged(List.copyOf(decided.values())));
		}

		/**
		 * Drops the trial's verdicts because a scope's evaluator could not decide it, so that the trial runs again and the
		 * other scopes' sessions are ignored.
		 */
		void abandon()
		{
			abandoned = true;
		}

		/**
		 * Indicates whether a scope's evaluator failure dropped the trial's verdicts.
		 *
		 * @return {@code true} if they are abandoned
		 */
		boolean isAbandoned()
		{
			return abandoned;
		}
	}

	/**
	 * The verdict of one evidence scope of a trial.
	 *
	 * @param evaluation the verdict of the scope's assertions
	 * @param verdicts the verdict that counts for each of the scope's assertions, by assertion identifier
	 * @param fresh the assertions that an evaluator session of this trial decided, rather than a stored record
	 */
	private record ScopeDecision(Evaluation evaluation, Map<String, VerdictRecord> verdicts, Set<String> fresh)
	{
	}

	/**
	 * The end of a session.
	 *
	 * @param job the session's work
	 * @param result the session's result, or {@code null} if the session failed with an exception
	 * @param failure the exception, or {@code null}
	 */
	private record Ended(Job job, SessionResult result, Throwable failure)
	{
	}
}
