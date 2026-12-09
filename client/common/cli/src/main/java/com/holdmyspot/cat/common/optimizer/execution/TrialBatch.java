package com.holdmyspot.cat.common.optimizer.execution;

import com.holdmyspot.cat.common.optimizer.contract.Cell;
import com.holdmyspot.cat.common.optimizer.contract.Contract;
import com.holdmyspot.cat.common.optimizer.contract.DrawnTestCase;
import com.holdmyspot.cat.common.optimizer.contract.EvaluatedAssertion;
import com.holdmyspot.cat.common.optimizer.contract.Part;
import com.holdmyspot.cat.common.optimizer.contract.PromptTest;
import com.holdmyspot.cat.common.optimizer.execution.PilotTrialRecovery.Discard;
import com.holdmyspot.cat.common.optimizer.port.SessionPort;
import com.holdmyspot.cat.common.optimizer.port.SessionResult;
import com.holdmyspot.cat.common.optimizer.port.TurnObserver;

import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * The trials of one prompt test in one cell that a {@link TrialRun} runs and decides outside a campaign's counts: the
 * recovery state of each undecided trial, the number of trials that ended and why the trials stopped. A subclass keeps
 * the trials' decisions and supplies what its trials run on.
 * <p>
 * <b>Thread Safety:</b> This class is thread-safe. The run's thread and its trial sessions' turn observers share it.
 */
public abstract class TrialBatch
{
	private static final TurnObserver.Progress NO_PROGRESS = new TurnObserver.Progress(0, Map.of(), false);
	private static final PilotTrialRecovery NO_RECOVERY =
		new PilotTrialRecovery(Optional.empty(), NO_PROGRESS, List.of(), Optional.empty());
	/**
	 * Guards the trials' state, which the subclass's decisions are part of.
	 */
	protected final Object stateLock = new Object();
	private final PromptTest test;
	private final Cell cell;
	private final SessionPort trialSessions;
	private final int trialCount;
	private final String noun;
	/**
	 * Recovery and earlier infrastructure attempts of each undecided trial, by position.
	 */
	private final Map<Integer, PilotTrialRecovery> recovery = new LinkedHashMap<>();
	private int finished;
	private String stopReason;
	private boolean paused;

	/**
	 * Creates a batch.
	 *
	 * @param test          the prompt test
	 * @param cell          the cell that the trials run in
	 * @param trialSessions the port that starts the trials
	 * @param trialCount    the number of trials
	 * @param noun          what the trials belong to in messages, such as {@code pilot}
	 * @param kept          the number of trials that an earlier run decided, which this batch keeps
	 * @param undecided     the earlier run's undecided trials, by position
	 */
	protected TrialBatch(PromptTest test, Cell cell, SessionPort trialSessions, int trialCount, String noun, int kept,
		Map<Integer, PilotTrialRecovery> undecided)
	{
		this.test = test;
		this.cell = cell;
		this.trialSessions = trialSessions;
		this.trialCount = trialCount;
		this.noun = noun;
		this.finished = kept;
		recovery.putAll(undecided);
	}

	/**
	 * Returns the prompt test.
	 *
	 * @return the test
	 */
	public PromptTest test()
	{
		return test;
	}

	/**
	 * Returns the cell that the trials run in.
	 *
	 * @return the cell
	 */
	public Cell cell()
	{
		return cell;
	}

	/**
	 * Returns the port that starts the trials.
	 *
	 * @return the port
	 */
	public SessionPort trialSessions()
	{
		return trialSessions;
	}

	/**
	 * Returns the number of trials.
	 *
	 * @return the number of trials
	 */
	public int trialCount()
	{
		return trialCount;
	}

	/**
	 * Returns the key that names the batch in checkpoints and pause reasons.
	 *
	 * @return the key
	 */
	public abstract String key();

	/**
	 * Returns the test case of each trial, by position. A trial that was decided keeps its place, so that every other
	 * trial keeps its test case.
	 *
	 * @param contract the proposed contract
	 * @return the test cases
	 */
	public abstract List<DrawnTestCase> testCases(Contract contract);

	/**
	 * Returns the source that a trial runs on.
	 *
	 * @param position the trial's position
	 * @return the source
	 */
	public abstract TrialSource source(int position);

	/**
	 * Returns the part whose results folder holds the results of the trials' nested sessions.
	 *
	 * @return the part
	 */
	public abstract Part part();

	/**
	 * Returns the description of a trial that its stored verdicts name.
	 *
	 * @param position the trial's position
	 * @return the description
	 */
	public abstract String trialName(int position);

	/**
	 * Returns why the trials paused after a trial spent its infrastructure allowance.
	 *
	 * @param position the trial's position
	 * @param attempts why its attempts ended
	 * @return the reason
	 */
	public abstract String exhaustionReason(int position, List<String> attempts);

	/**
	 * Indicates whether a trial that passes every assertion has its effects and its copy of the initial project
	 * deleted.
	 *
	 * @return {@code true} to delete them, {@code false} to keep every trial's project copies
	 */
	public abstract boolean deletesPassingProjects();

	/**
	 * Returns the record of an earlier session of a trial, which the trial is decided on again instead of starting a
	 * session.
	 *
	 * @param position the trial's position
	 * @return the record, or empty if the trial runs a session
	 */
	public abstract Optional<SessionResult.Completed> reusable(int position);

	/**
	 * Returns the verdicts that a trial keeps from an earlier decision of its record, so that no evaluator decides those
	 * assertions again.
	 *
	 * @param position   the trial's position
	 * @param testCase   the trial's test case
	 * @param trial      the record of the session that is decided
	 * @param assertions the trial's evaluated assertions of one evidence scope
	 * @return the kept verdict of each of {@code assertions} that has one, by assertion identifier
	 */
	public abstract Map<String, VerdictRecord> keptVerdicts(int position, DrawnTestCase testCase,
		SessionResult.Completed trial, List<EvaluatedAssertion> assertions);

	/**
	 * Indicates whether a trial was decided.
	 *
	 * @param position the trial's position
	 * @return {@code true} if the trial has a decision
	 */
	public abstract boolean isDecided(int position);

	/**
	 * Returns the consistency checks of the batch's evaluated assertions. In each trial, the cheaper tier that the
	 * check names evaluates its assertion twice while the trial's evidence still exists, and the two verdicts are part
	 * of the trial's decision. A check decides nothing and never fails a trial.
	 *
	 * @return the check of each assertion that has one, by assertion identifier. The default batch checks none.
	 */
	public Map<String, PilotCheck> checks()
	{
		return Map.of();
	}

	/**
	 * Returns the audits of the batch's trials. A trial whose assertions a certified non-xhigh tier checked is audited
	 * after its checks end and before its project copies are deleted.
	 *
	 * @return the audits. The default batch audits nothing.
	 */
	public PilotAudits audits()
	{
		return PilotAudits.none();
	}

	/**
	 * Records a decided trial.
	 *
	 * @param decision the trial's decision
	 */
	public final void decided(TrialDecision decision)
	{
		synchronized (stateLock)
		{
			record(decision, recovery(decision.position()).infrastructureAttempts());
			recovery.remove(decision.position());
			++finished;
		}
	}

	/**
	 * Keeps a trial's decision. The caller holds {@link #stateLock}.
	 *
	 * @param decision               the trial's decision
	 * @param infrastructureAttempts why the trial's earlier attempts ended without an outcome
	 */
	protected abstract void record(TrialDecision decision, List<String> infrastructureAttempts);

	/**
	 * Records a trial that ended without a decision because its record cannot decide a built-in tool.
	 *
	 * @param position the trial's position
	 * @param trial    the record of the trial's session
	 * @param reason   why the trial ended without a decision
	 */
	public final void failed(int position, SessionResult.Completed trial, String reason)
	{
		synchronized (stateLock)
		{
			List<String> attempts = recovery(position).infrastructureAttempts();
			recovery.remove(position);
			recordFailure(position, trial, reason, attempts);
			++finished;
		}
	}

	/**
	 * Keeps a trial that ended without a decision. The caller holds {@link #stateLock}.
	 *
	 * @param position               the trial's position
	 * @param trial                  the record of the trial's session
	 * @param reason                 why the trial ended without a decision
	 * @param infrastructureAttempts why the trial's earlier attempts ended without an outcome
	 */
	protected abstract void recordFailure(int position, SessionResult.Completed trial, String reason,
		List<String> infrastructureAttempts);

	/**
	 * Records a trial attempt that ended without an outcome.
	 *
	 * @param position the trial's position
	 * @param reason   why the attempt ended without an outcome
	 * @return the attempts that ended without an outcome so far, including this one
	 */
	public List<String> infrastructureAttempt(int position, String reason)
	{
		synchronized (stateLock)
		{
			List<String> attempts = new ArrayList<>(recovery(position).infrastructureAttempts());
			attempts.add(reason);
			recovery.put(position, new PilotTrialRecovery(Optional.empty(), NO_PROGRESS, attempts, Optional.empty()));
			return attempts;
		}
	}

	/**
	 * Returns the recovery state of a trial.
	 *
	 * @param position the trial's position
	 * @return the stored state, or empty recovery if no launch or attempt has been recorded
	 */
	public PilotTrialRecovery recovery(int position)
	{
		synchronized (stateLock)
		{
			return recovery.getOrDefault(position, NO_RECOVERY);
		}
	}

	/**
	 * Returns the recovery state of every undecided trial that has one.
	 *
	 * @return the states by position, in the order that they were first recorded
	 */
	public Map<Integer, PilotTrialRecovery> pendingTrials()
	{
		synchronized (stateLock)
		{
			return new LinkedHashMap<>(recovery);
		}
	}

	/**
	 * Records a fresh launch without changing the trial's earlier infrastructure attempts.
	 *
	 * @param position  the trial's position
	 * @param requestId the fresh launch's original request identifier
	 */
	public void begin(int position, UUID requestId)
	{
		synchronized (stateLock)
		{
			recovery.put(position, new PilotTrialRecovery(Optional.of(requestId), NO_PROGRESS,
				recovery(position).infrastructureAttempts(), Optional.empty()));
		}
	}

	/**
	 * Records an observer decision for the current launch.
	 *
	 * @param position  the trial's position
	 * @param requestId the original request identifier
	 * @param progress  the completed-turn observer decision
	 * @throws IOException if the launch has been retired, has been cancelled or the progress is out of order
	 */
	public void receipt(int position, UUID requestId, TurnObserver.Progress progress) throws IOException
	{
		synchronized (stateLock)
		{
			PilotTrialRecovery current = recovery(position);
			if (!current.requestId().equals(Optional.of(requestId)) || current.discard().isPresent())
				throw new IOException("The " + noun + " launch " + requestId + " is no longer accepting turns");
			if (progress.completedTurn() != current.progress().completedTurn() + 1)
				throw new IOException("Observer progress for " + noun + " launch " + requestId + " is out of order");
			recovery.put(position, new PilotTrialRecovery(current.requestId(), progress,
				current.infrastructureAttempts(), current.discard()));
		}
	}

	/**
	 * Records an intention to retire the original launch before requesting cancellation or discard.
	 *
	 * @param position the trial's position
	 * @param discard  why this launch will be retired
	 * @return whether an unresolved original launch was recorded
	 */
	public boolean markDiscard(int position, Discard discard)
	{
		synchronized (stateLock)
		{
			PilotTrialRecovery current = recovery(position);
			if (current.requestId().isEmpty())
				return false;
			recovery.put(position, new PilotTrialRecovery(current.requestId(), current.progress(),
				current.infrastructureAttempts(), Optional.of(discard)));
			return true;
		}
	}

	/**
	 * Clears a settled launch without charging an infrastructure attempt.
	 *
	 * @param position the trial's position
	 */
	public void clearLaunch(int position)
	{
		synchronized (stateLock)
		{
			List<String> attempts = recovery(position).infrastructureAttempts();
			if (attempts.isEmpty())
				recovery.remove(position);
			else
				recovery.put(position, new PilotTrialRecovery(Optional.empty(), NO_PROGRESS, attempts, Optional.empty()));
		}
	}

	/**
	 * Returns the number of trials that ended, with a decision or without one.
	 *
	 * @return the number of trials
	 */
	public int finished()
	{
		synchronized (stateLock)
		{
			return finished;
		}
	}

	/**
	 * Indicates whether every trial ended.
	 *
	 * @return {@code true} if no trial is left to run
	 */
	public boolean isFinished()
	{
		return finished() >= trialCount;
	}

	/**
	 * Returns why the trials stopped before every trial ended.
	 *
	 * @return the reason, or {@code null} if they did not stop
	 */
	public String stopReason()
	{
		synchronized (stateLock)
		{
			return stopReason;
		}
	}

	/**
	 * Indicates whether the trials paused for the user's choice to retry or to stop.
	 *
	 * @return {@code true} if they paused
	 */
	public boolean isPaused()
	{
		synchronized (stateLock)
		{
			return paused;
		}
	}

	/**
	 * Records why the trials stopped before every trial ended.
	 *
	 * @param reason why they stopped, or {@code null} if they did not
	 * @param pause  {@code true} if they paused for the user's choice to retry or to stop
	 */
	public void stop(String reason, boolean pause)
	{
		synchronized (stateLock)
		{
			this.stopReason = reason;
			this.paused = pause;
		}
	}
}
