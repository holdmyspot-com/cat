package com.holdmyspot.cat.common.optimizer.execution.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.optimizer.campaign.Campaign;
import com.holdmyspot.cat.common.optimizer.campaign.Harness;
import com.holdmyspot.cat.common.optimizer.campaign.OptimizationStage;
import com.holdmyspot.cat.common.optimizer.campaign.SessionUsageLog;
import com.holdmyspot.cat.common.optimizer.campaign.SessionUsageRecord;
import com.holdmyspot.cat.common.optimizer.campaign.TrialKey;
import com.holdmyspot.cat.common.optimizer.campaign.Verdict;
import com.holdmyspot.cat.common.optimizer.campaign.test.Builder;
import com.holdmyspot.cat.common.optimizer.execution.Driver;
import com.holdmyspot.cat.common.optimizer.execution.DriverContext;
import com.holdmyspot.cat.common.optimizer.execution.Step;
import com.holdmyspot.cat.common.optimizer.contract.AssertionEvaluatorTierResolution;
import com.holdmyspot.cat.common.optimizer.contract.RoleAgentResolution;
import com.holdmyspot.cat.common.optimizer.port.AssertionEvaluatorTiers;
import com.holdmyspot.cat.common.optimizer.port.ExtraPermissionSessions;
import com.holdmyspot.cat.common.optimizer.port.RequestUsage;
import com.holdmyspot.cat.common.optimizer.port.SessionResult;
import com.holdmyspot.cat.common.optimizer.port.SessionRole;
import com.holdmyspot.cat.common.optimizer.port.TokenUsage;
import com.holdmyspot.cat.common.optimizer.port.test.FakeRoleAgents;
import com.holdmyspot.cat.common.optimizer.port.test.FakeSessionPort.FakeSession;
import com.holdmyspot.cat.common.optimizer.report.TaskOutcome;
import com.holdmyspot.cat.common.optimizer.report.TaskUsageProfile;
import com.holdmyspot.cat.common.optimizer.report.TaskUsageProfile.Reconciliation;
import com.holdmyspot.cat.common.optimizer.report.TaskUsageProfile.TaskGroup;
import com.holdmyspot.cat.common.optimizer.report.TaskUsageProfile.TaskUsage;
import com.holdmyspot.cat.common.optimizer.store.CampaignStore;
import com.holdmyspot.cat.common.optimizer.store.TrialRecord;
import com.holdmyspot.cat.common.runner.policy.ExtraPermissions;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.time.Duration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.testng.annotations.Test;

/**
 * Tests that the driver writes a session usage record for each nested session that it starts, when the session starts,
 * and completes the record with the session's token counts when the session ends or is interrupted.
 */
public final class SessionUsageDriverTest
{
	private static final TokenUsage TRIAL_USAGE = new TokenUsage(100, 40, 20, 5);

	/**
	 * Creates the test.
	 */
	public SessionUsageDriverTest()
	{
	}

	/**
	 * Returns a campaign that develops its working candidate, with a few development trials short of its commit gate.
	 *
	 * @return the builder
	 */
	private static Builder developing()
	{
		return new Builder().confirmed().working(1).readyBaseline().readyDevelopment().
			development("formatting", 49, 0).development("safety", 49, 0).ceiling(1);
	}

	/**
	 * Returns the sessions that a campaign's usage records describe, a session once.
	 *
	 * @param harness the harness that holds the campaign's store
	 * @return the sessions
	 * @throws IOException if the store cannot be read
	 */
	static List<SessionUsageRecord> recorded(DriverHarness harness) throws IOException
	{
		SessionUsageLog log = SessionUsageLog.EMPTY;
		for (SessionUsageRecord record : harness.store().readSessionUsage(DriverHarness.CAMPAIGN))
			log = log.with(record);
		return log.records();
	}

	/**
	 * Requires every session that the driver started to have exactly one record that holds the session's harness,
	 * stage, role, model and effort, and, for an evaluator session, the xhigh assertion evaluator agent that the
	 * harness resolves, and for any other session, no agent.
	 *
	 * @param harness the harness whose driver started the sessions
	 * @param trialStages the stages that the trial sessions and the evaluator sessions that evaluate them may belong to
	 * @return the records by harness session ID
	 * @throws IOException if the store cannot be read
	 */
	static Map<String, SessionUsageRecord> requireRecorded(DriverHarness harness,
		Set<OptimizationStage> trialStages)
		throws IOException
	{
		Harness owner = harness.campaign().header().harness();
		List<SessionUsageRecord> records = recorded(harness);
		List<FakeSession> sessions = harness.sessions().sessions();
		requireThat(sessions, "sessions").isNotEmpty();
		requireThat(records.size(), "records").isEqualTo(sessions.size());
		Map<String, SessionUsageRecord> byId = new HashMap<>();
		for (SessionUsageRecord record : records)
			byId.put(record.sessionId(), record);
		for (FakeSession session : sessions)
		{
			String id = session.sessionId().toCompletableFuture().join().orElseThrow();
			SessionUsageRecord record = byId.get(id);
			requireThat(record, "record(" + id + ")").isNotNull();
			SessionRole role = session.request().role();
			requireThat(record.harness(), "harness").isEqualTo(owner);
			requireThat(record.role(), "role").isEqualTo(role.label());
			if (role == SessionRole.EVALUATOR)
				requireThat(record.agent(), "agent").isEqualTo(AssertionEvaluatorTiers.XHIGH_AGENT);
			else
				requireThat(record.agent(), "agent").isNull();
			requireThat(record.model(), "model").isEqualTo(session.request().profile().model());
			requireThat(record.effort(), "effort").isEqualTo(session.request().profile().effort());
			switch (role)
			{
				case TRIAL, EVALUATOR -> requireThat(trialStages, "trialStages").contains(record.stage());
				case TRIAL_FAILURE_CLASSIFIER, PROMPT_APPROACH_RANKER, PROMPT_AUTHOR ->
					requireThat(record.stage(), "stage(" + role + ")").isEqualTo(OptimizationStage.DEVELOPMENT);
				case CONTRACT_AUTHOR, EVALUATOR_TRIALS_AUTHOR, ASSERTION_REWRITER, ALTERED_TEXT_AUTHOR,
					EVALUATOR_REFUSAL_ANALYST ->
					throw new AssertionError("The driver started a " + role.label() + " session");
			}
		}
		return byId;
	}

	/**
	 * Verifies that a session has its record as soon as it starts, before it ends and before it has token counts.
	 *
	 * @throws IOException if the fixture cannot be used
	 */
	@Test
	public void sessionHasItsRecordWhenItStarts() throws IOException
	{
		// Requirement: R-E17
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			DriverHarness harness = new DriverHarness(cleanup.add(Files.createTempDirectory("usage-start")),
				developing().build());
			harness.trials(_ -> harness.passed());
			try (Driver driver = harness.open())
			{
				driver.step();
				requireThat(harness.running(), "running").isNotEmpty();
				Map<String, SessionUsageRecord> records = requireRecorded(harness, Set.of(OptimizationStage.DEVELOPMENT));
				for (SessionUsageRecord record : records.values())
					requireThat(record.usage(), "usage").isNull();
			}
		}
	}

	/**
	 * Verifies that a session that ends completes its record with the token counts that it reported, and that a
	 * session whose harness reported none keeps its record without counts.
	 *
	 * @throws IOException if the fixture cannot be used
	 */
	@Test
	public void endedSessionCompletesItsRecord() throws IOException
	{
		// Requirement: R-E17
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			DriverHarness harness = new DriverHarness(cleanup.add(Files.createTempDirectory("usage-end")),
				developing().build());
			harness.trials(_ ->
			{
				SessionResult.Completed passed = harness.passed();
				return new SessionResult.Completed(passed.transcript(), passed.responses(), passed.effects(),
					passed.initialProject(), passed.model(), passed.reasoning(), TRIAL_USAGE, passed.windows(),
					passed.promptSources(), passed.toolCalls());
			});
			try (Driver driver = harness.open())
			{
				Campaign campaign = harness.runUntil(driver, state ->
					state.development().count("formatting").outcomes() >= 50 &&
						state.development().count("safety").outcomes() >= 50);
				requireThat(campaign.development().count("formatting").outcomes(), "outcomes").
					isGreaterThanOrEqualTo(50);
				Map<String, SessionUsageRecord> records = requireRecorded(harness, Set.of(OptimizationStage.DEVELOPMENT));
				Map<String, FakeSession> sessions = new HashMap<>();
				for (FakeSession session : harness.sessions().sessions())
					sessions.put(session.sessionId().toCompletableFuture().join().orElseThrow(), session);
				int trials = 0;
				int evaluators = 0;
				for (SessionUsageRecord record : records.values())
				{
					if (record.role().equals(SessionRole.TRIAL.label()))
					{
						// A session that is still running has no counts yet
						if (sessions.get(record.sessionId()).hasEnded())
						{
							++trials;
							requireThat(record.usage(), "trialUsage").isEqualTo(TRIAL_USAGE);
						}
						else
							requireThat(record.usage(), "runningUsage").isNull();
					}
					else if (record.role().equals(SessionRole.EVALUATOR.label()))
					{
						++evaluators;
						requireThat(record.usage(), "evaluatorUsage").isNull();
					}
				}
				requireThat(trials, "trials").isPositive();
				requireThat(evaluators, "evaluators").isPositive();
			}
		}
	}

	/**
	 * Verifies that a session that is interrupted keeps the token counts that its harness had reported, although the
	 * interrupted result carries none.
	 *
	 * @throws IOException if the fixture cannot be used
	 */
	@Test
	public void interruptedSessionKeepsItsCounts() throws IOException
	{
		// Requirement: R-E17
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			DriverHarness harness = new DriverHarness(cleanup.add(Files.createTempDirectory("usage-interrupt")),
				developing().build());
			harness.trials(_ -> harness.passed());
			try (Driver driver = harness.open())
			{
				driver.step();
				FakeSession trial = harness.runningTrials().getFirst();
				trial.reportUsage(TRIAL_USAGE);
				trial.end(new SessionResult.Interrupted(List.of()));
				driver.step();

				String id = trial.sessionId().toCompletableFuture().join().orElseThrow();
				Optional<SessionUsageRecord> record = recorded(harness).stream().
					filter(candidate -> id.equals(candidate.sessionId())).findFirst();
				requireThat(record.isPresent(), "recorded").isTrue();
				requireThat(record.get().usage(), "usage").isEqualTo(TRIAL_USAGE);
			}
		}
	}

	/**
	 * Verifies that a session whose harness gives it no ID of its own gets one record, when it ends, and that the
	 * record counts once.
	 *
	 * @throws IOException if the fixture cannot be used
	 */
	@Test
	public void sessionWithoutIdIsRecordedAtItsEnd() throws IOException
	{
		// Requirement: R-E17
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			DriverHarness harness = new DriverHarness(cleanup.add(Files.createTempDirectory("usage-no-id")),
				developing().build());
			harness.trials(_ -> harness.passed());
			harness.sessions().reportsSessionIds(false);
			try (Driver driver = harness.open())
			{
				driver.step();
				List<FakeSession> started = harness.sessions().sessions();
				requireThat(started, "started").isNotEmpty();
				requireThat(harness.store().readSessionUsage(DriverHarness.CAMPAIGN), "beforeEnd").isEmpty();
				List<FakeSession> trials = harness.runningTrials();
				for (FakeSession trial : trials)
				{
					trial.reportUsage(TRIAL_USAGE);
					trial.end(new SessionResult.Interrupted(List.of()));
				}
				driver.step();

				List<SessionUsageRecord> records = recorded(harness);
				requireThat(records.size(), "records").isEqualTo(trials.size());
				for (SessionUsageRecord record : records)
				{
					requireThat(record.sessionId(), "sessionId").isNull();
					requireThat(record.usage(), "usage").isEqualTo(TRIAL_USAGE);
				}
			}
		}
	}

	/**
	 * Returns the sessions that ran a trial.
	 *
	 * @param harness the harness that holds the campaign's store
	 * @param task    the trial
	 * @return the sessions whose records name the trial, a session once
	 */
	private static List<SessionUsageRecord> sessionsOf(DriverHarness harness, TrialKey task)
	{
		try
		{
			return recorded(harness).stream().
				filter(record -> task.equals(record.task())).
				toList();
		}
		catch (IOException e)
		{
			throw new UncheckedIOException(e);
		}
	}

	/**
	 * Verifies that a trial session's record names the trial that the session ran, so that its usage belongs to one
	 * task, and that the record of an evaluator session names no task.
	 *
	 * @throws IOException if the fixture cannot be used
	 */
	@Test
	public void trialSessionRecordNamesItsTrial() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			DriverHarness harness = new DriverHarness(cleanup.add(Files.createTempDirectory("usage-task")),
				developing().build());
			harness.trials(_ -> harness.passed());
			try (Driver driver = harness.open())
			{
				harness.runUntil(driver, state -> state.development().count("formatting").outcomes() >= 50 &&
					state.development().count("safety").outcomes() >= 50);
				Map<String, SessionUsageRecord> records = requireRecorded(harness, Set.of(OptimizationStage.DEVELOPMENT));
				int trials = 0;
				int evaluators = 0;
				for (FakeSession session : harness.sessions().sessions())
				{
					String id = session.sessionId().toCompletableFuture().join().orElseThrow();
					TrialKey task = records.get(id).task();
					if (session.request().role() != SessionRole.TRIAL)
					{
						++evaluators;
						requireThat(task, "task(" + session.request().role() + ")").isNull();
						continue;
					}
					++trials;
					requireThat(task, "task").isNotNull();
					requireThat(task.cell(), "cell").isEqualTo(DriverHarness.cell(session.request()));
					requireThat(OptimizationStage.of(task.purpose()), "stage").isEqualTo(records.get(id).stage());
					requireThat(harness.store().readRecord(DriverHarness.CAMPAIGN, task).isPresent(), "trialRecorded").
						isTrue();
				}
				requireThat(trials, "trials").isPositive();
				requireThat(evaluators, "evaluators").isPositive();
			}
		}
	}

	/**
	 * Verifies that a trial whose session was interrupted and that then ran again is one task with two sessions: both
	 * records name the same trial, and the interrupted session keeps the requests that its harness had reported.
	 *
	 * @throws IOException if the fixture cannot be used
	 */
	@Test
	public void retriedTrialIsOneTask() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			DriverHarness harness = new DriverHarness(cleanup.add(Files.createTempDirectory("usage-retry")),
				developing().build());
			harness.trials(_ -> harness.passed());
			try (Driver driver = harness.open())
			{
				driver.step();
				FakeSession trial = harness.runningTrials().getFirst();
				List<RequestUsage> requests = List.of(new RequestUsage("request-1", new TokenUsage(60, 0, 12, 3)),
					new RequestUsage("request-2", new TokenUsage(40, 40, 8, 2)));
				trial.reportRequests(requests);
				trial.reportUsage(TRIAL_USAGE);
				trial.end(new SessionResult.Interrupted(List.of()));
				driver.step();

				String id = trial.sessionId().toCompletableFuture().join().orElseThrow();
				SessionUsageRecord interrupted = recorded(harness).stream().
					filter(candidate -> id.equals(candidate.sessionId())).
					findFirst().
					orElseThrow();
				TrialKey task = interrupted.task();
				requireThat(task, "task").isNotNull();
				requireThat(interrupted.requests(), "requests").isEqualTo(requests);
				requireThat(interrupted.usage(), "usage").isEqualTo(TRIAL_USAGE);

				harness.runUntil(driver, () -> sessionsOf(harness, task).size() >= 2);
				List<SessionUsageRecord> sessions = sessionsOf(harness, task);
				requireThat(sessions.size(), "sessions").isEqualTo(2);
				requireThat(sessions.getFirst(), "first").isEqualTo(interrupted);
				requireThat(sessions.getLast().sessionId(), "retry").isNotEqualTo(id);
			}
		}
	}

	/**
	 * Returns whether a trial has an outcome.
	 *
	 * @param harness the harness that holds the campaign's store
	 * @param task    the trial
	 * @return {@code true} if the trial's record holds an outcome
	 */
	private static boolean hasOutcome(DriverHarness harness, TrialKey task)
	{
		return harness.store().readRecord(DriverHarness.CAMPAIGN, task).orElseThrow().outcome() != null;
	}

	/**
	 * Verifies that the status of a slice reports the usage of each trial as one task, from the records that the
	 * driver wrote: a task for every trial record, with the outcome of that record; the trial sessions and their
	 * token counts once, as the usage records hold them, with no evaluator session among them; and a trial that ran
	 * again after an interruption as one task with both of its sessions and the requests of the interrupted one.
	 *
	 * @throws IOException if the fixture cannot be used
	 */
	@Test
	public void statusReportsUsageByTask() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			DriverHarness harness = new DriverHarness(cleanup.add(Files.createTempDirectory("usage-by-task")),
				developing().build());
			harness.trials(_ ->
			{
				SessionResult.Completed passed = harness.passed();
				return new SessionResult.Completed(passed.transcript(), passed.responses(), passed.effects(),
					passed.initialProject(), passed.model(), passed.reasoning(), TRIAL_USAGE, passed.windows(),
					passed.promptSources(), passed.toolCalls());
			});
			try (Driver driver = harness.open())
			{
				driver.step();
				FakeSession interruptedTrial = harness.runningTrials().getFirst();
				List<RequestUsage> requests = List.of(new RequestUsage("request-1", new TokenUsage(60, 0, 12, 3)),
					new RequestUsage("request-2", new TokenUsage(40, 40, 8, 2)));
				interruptedTrial.reportRequests(requests);
				interruptedTrial.reportUsage(TRIAL_USAGE);
				interruptedTrial.end(new SessionResult.Interrupted(List.of()));
				driver.step();
				String id = interruptedTrial.sessionId().toCompletableFuture().join().orElseThrow();
				TrialKey retried = recorded(harness).stream().
					filter(candidate -> id.equals(candidate.sessionId())).
					findFirst().
					orElseThrow().
					task();
				harness.runUntil(driver, () -> hasOutcome(harness, retried));

				harness.clock().advance(Duration.ofSeconds(10));
				harness.interrupts().interrupt(harness.clock().instant());
				Step step = driver.step();
				requireThat(step, "step").isInstanceOf(Step.Stopped.class);
				TaskUsageProfile tasks = ((Step.Stopped) step).result().status().tokenUsage().tasks();

				Map<TrialKey, TrialRecord> trialRecords = new HashMap<>();
				for (TrialRecord record : harness.store().listTrialRecords(DriverHarness.CAMPAIGN))
					trialRecords.put(record.key(), record);
				requireThat(trialRecords.size(), "trialRecords").isGreaterThanOrEqualTo(2);
				requireThat(tasks.tasks().stream().map(TaskUsage::task).toList(), "tasks").
					containsExactly(trialRecords.keySet());
				int completedCorrectly = 0;
				for (TaskUsage task : tasks.tasks())
				{
					TrialRecord trialRecord = trialRecords.get(task.task());
					String name = task.task().cell() + "#" + task.task().sequence();
					TaskOutcome expected = TaskOutcome.INCOMPLETE;
					if (trialRecord.outcome() != null)
					{
						requireThat(trialRecord.outcome().verdict(), "verdict(" + name + ")").isEqualTo(Verdict.PASS);
						expected = TaskOutcome.COMPLETED_CORRECTLY;
						++completedCorrectly;
					}
					requireThat(task.outcome(), "outcome(" + name + ")").isEqualTo(expected);
				}
				requireThat(completedCorrectly, "completedCorrectly").isEqualTo(1);

				List<SessionUsageRecord> records = recorded(harness);
				List<SessionUsageRecord> trialSessions = records.stream().
					filter(record -> record.task() != null).
					toList();
				requireThat(trialSessions.size(), "trialSessions").isLessThan(records.size());
				TokenUsage counts = countsOf(trialSessions);
				TaskGroup total = tasks.total();
				requireThat(tasks.sessionsWithoutTask(), "sessionsWithoutTask").isEqualTo(0);
				requireThat(total.sessions(), "sessions").isEqualTo(trialSessions.size());
				requireThat(total.reported(), "reported").isEqualTo(counts);
				requireThat(total.count(TaskOutcome.COMPLETED_CORRECTLY), "tasksCompletedCorrectly").
					isEqualTo(completedCorrectly);
				// The retried task's first session reported requests and its second reported none, so the requests do not add
				// up to the sessions' counts. It is the only task completed correctly, and the cost of a task completed
				// correctly leaves it out, so that no task remains to divide by
				requireThat(total.excludedFromCost(), "excludedFromCost").isEqualTo(1);
				requireThat(total.tokensPerSuccess().isPresent(), "hasTokensPerSuccess").isFalse();

				TaskUsage retriedTask = tasks.tasks().stream().
					filter(task -> task.task().equals(retried)).
					findFirst().
					orElseThrow();
				requireThat(retriedTask.outcome(), "retriedOutcome").isEqualTo(TaskOutcome.COMPLETED_CORRECTLY);
				requireThat(retriedTask.sessions().size(), "retriedSessions").isEqualTo(2);
				requireThat(retriedTask.sessions().getFirst().sessionId(), "interruptedSession").isEqualTo(id);
				requireThat(retriedTask.requests(), "retriedRequests").isEqualTo(requests);
				requireThat(retriedTask.observed(), "retriedObserved").isEqualTo(TRIAL_USAGE);
				requireThat(retriedTask.reported(), "retriedReported").isEqualTo(new TokenUsage(200, 80, 40, 10));
				// The interrupted session's result shows no tool calls, which stays unknown instead of counting as none
				requireThat(retriedTask.sessionsWithoutToolCalls(), "retriedSessionsWithoutToolCalls").isEqualTo(1);
				requireThat(retriedTask.modelRequests(), "retriedModelRequests").isEqualTo(2);
			}
		}
	}

	/**
	 * Runs one trial from its start to its outcome through the driver, with the requests that its harness reports, and
	 * returns the usage by task that the status of that slice holds.
	 *
	 * @param directoryName the prefix of the fixture's directory
	 * @param requests      the model requests that the trial's session reports, whose session counts are
	 *                      {@link #TRIAL_USAGE}
	 * @return the usage by task, in which the trial is the only task that completed correctly
	 * @throws IOException if the fixture cannot be used
	 */
	private static TaskUsageProfile completedTrialWith(String directoryName, List<RequestUsage> requests)
		throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			DriverHarness harness = new DriverHarness(cleanup.add(Files.createTempDirectory(directoryName)),
				developing().build());
			harness.trials(_ ->
			{
				SessionResult.Completed passed = harness.passed();
				return new SessionResult.Completed(passed.transcript(), passed.responses(), passed.effects(),
					passed.initialProject(), passed.model(), passed.reasoning(), TRIAL_USAGE, passed.windows(),
					passed.promptSources(), passed.toolCalls());
			});
			try (Driver driver = harness.open())
			{
				driver.step();
				FakeSession trial = harness.runningTrials().getFirst();
				trial.reportRequests(requests);
				trial.reportUsage(TRIAL_USAGE);
				harness.end(trial);
				String id = trial.sessionId().toCompletableFuture().join().orElseThrow();
				TrialKey task = recorded(harness).stream().
					filter(candidate -> id.equals(candidate.sessionId())).
					findFirst().
					orElseThrow().
					task();
				harness.runUntil(driver, () -> hasOutcome(harness, task));

				harness.clock().advance(Duration.ofSeconds(10));
				harness.interrupts().interrupt(harness.clock().instant());
				Step step = driver.step();
				requireThat(step, "step").isInstanceOf(Step.Stopped.class);
				TaskUsageProfile tasks = ((Step.Stopped) step).result().status().tokenUsage().tasks();
				requireThat(tasks.total().count(TaskOutcome.COMPLETED_CORRECTLY), "completedCorrectly").isEqualTo(1);
				return tasks;
			}
		}
	}

	/**
	 * Verifies that a trial that completed correctly and whose requests add up to its session's counts gives the
	 * status a tokens per task completed correctly: the session's 100 input and 20 output tokens for the one task, and
	 * no task left out of the ratio.
	 *
	 * @throws IOException if the fixture cannot be used
	 */
	@Test
	public void reconciledTaskGivesTokensPerSuccess() throws IOException
	{
		List<RequestUsage> requests = List.of(new RequestUsage("request-1", new TokenUsage(60, 0, 12, 3)),
			new RequestUsage("request-2", new TokenUsage(40, 40, 8, 2)));
		TaskUsageProfile tasks = completedTrialWith("usage-reconciled", requests);

		TaskUsage completed = tasks.tasks().stream().
			filter(task -> task.outcome() == TaskOutcome.COMPLETED_CORRECTLY).
			findFirst().
			orElseThrow();
		requireThat(completed.reconciliation(), "reconciliation").isEqualTo(Reconciliation.EQUAL);
		requireThat(completed.requests(), "requests").isEqualTo(requests);
		TaskGroup total = tasks.total();
		requireThat(total.excludedFromCost(), "excludedFromCost").isEqualTo(0);
		requireThat(total.tokensPerSuccess().orElseThrow(), "tokensPerSuccess").isEqualTo(120.0);
	}

	/**
	 * Verifies that a trial that completed correctly but whose requests add up to other counts than its session
	 * reported is left out of the cost, so that the status has no tokens per task completed correctly and says that it
	 * left one task out.
	 *
	 * @throws IOException if the fixture cannot be used
	 */
	@Test
	public void unreconciledTaskGivesNoTokensPerSuccess() throws IOException
	{
		List<RequestUsage> requests = List.of(new RequestUsage("request-1", new TokenUsage(60, 0, 12, 3)));
		TaskUsageProfile tasks = completedTrialWith("usage-unreconciled", requests);

		TaskUsage completed = tasks.tasks().stream().
			filter(task -> task.outcome() == TaskOutcome.COMPLETED_CORRECTLY).
			findFirst().
			orElseThrow();
		requireThat(completed.reconciliation(), "reconciliation").isEqualTo(Reconciliation.DIFFERENT);
		TaskGroup total = tasks.total();
		requireThat(total.excludedFromCost(), "excludedFromCost").isEqualTo(1);
		requireThat(total.tokensPerSuccess().isPresent(), "hasTokensPerSuccess").isFalse();
	}

	/**
	 * Adds up the token counts of sessions.
	 *
	 * @param sessions the sessions' records
	 * @return the sum of the counts of the sessions that have counts
	 */
	private static TokenUsage countsOf(List<SessionUsageRecord> sessions)
	{
		long input = 0;
		long cachedInput = 0;
		long output = 0;
		long reasoningOutput = 0;
		for (SessionUsageRecord session : sessions)
		{
			if (session.usage() == null)
				continue;
			input += session.usage().input();
			cachedInput += session.usage().cachedInput();
			output += session.usage().output();
			reasoningOutput += session.usage().reasoningOutput();
		}
		return new TokenUsage(input, cachedInput, output, reasoningOutput);
	}

	/**
	 * Verifies that a trial that a host interrupt stopped and that the next slice ran again is one task in the status
	 * of that slice: the task holds the session of each slice once, its tokens are the counts of those two sessions,
	 * and the tokens of all tasks are the counts of the recorded trial sessions, each once.
	 *
	 * @throws IOException if the fixture cannot be used
	 */
	@Test
	public void trialRunAgainNextSliceIsOneTask() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			DriverHarness harness = new DriverHarness(cleanup.add(Files.createTempDirectory("usage-next-slice")),
				developing().build());
			harness.trials(_ ->
			{
				SessionResult.Completed passed = harness.passed();
				return new SessionResult.Completed(passed.transcript(), passed.responses(), passed.effects(),
					passed.initialProject(), passed.model(), passed.reasoning(), TRIAL_USAGE, passed.windows(),
					passed.promptSources(), passed.toolCalls());
			});
			String stoppedSession;
			TrialKey runAgain;
			try (Driver driver = harness.open())
			{
				driver.step();
				FakeSession stopped = harness.runningTrials().getFirst();
				stopped.reportUsage(TRIAL_USAGE);
				harness.clock().advance(Duration.ofSeconds(10));
				harness.interrupts().interrupt(harness.clock().instant());
				requireThat(driver.step(), "firstSlice").isInstanceOf(Step.Stopped.class);

				stoppedSession = stopped.sessionId().toCompletableFuture().join().orElseThrow();
				runAgain = recorded(harness).stream().
					filter(candidate -> stoppedSession.equals(candidate.sessionId())).
					findFirst().
					orElseThrow().
					task();
				requireThat(hasOutcome(harness, runAgain), "endedInFirstSlice").isFalse();
			}

			harness.clock().advance(Duration.ofSeconds(1));
			try (Driver driver = harness.open())
			{
				harness.runUntil(driver, () -> hasOutcome(harness, runAgain));
				harness.clock().advance(Duration.ofSeconds(10));
				harness.interrupts().interrupt(harness.clock().instant());
				Step step = driver.step();
				requireThat(step, "secondSlice").isInstanceOf(Step.Stopped.class);
				TaskUsageProfile tasks = ((Step.Stopped) step).result().status().tokenUsage().tasks();

				List<TaskUsage> sameTrial = tasks.tasks().stream().
					filter(candidate -> candidate.task().equals(runAgain)).
					toList();
				requireThat(sameTrial.size(), "tasksOfTheTrial").isEqualTo(1);
				TaskUsage usage = sameTrial.getFirst();
				requireThat(usage.outcome(), "outcome").isEqualTo(TaskOutcome.COMPLETED_CORRECTLY);
				requireThat(usage.sessions().size(), "sessions").isEqualTo(2);
				requireThat(usage.sessions().getFirst().sessionId(), "firstSession").isEqualTo(stoppedSession);
				requireThat(usage.sessions().getLast().sessionId(), "secondSession").isNotEqualTo(stoppedSession);
				requireThat(usage.reported(), "reported").isEqualTo(new TokenUsage(200, 80, 40, 10));

				List<SessionUsageRecord> trialSessions = recorded(harness).stream().
					filter(record -> record.task() != null).
					toList();
				requireThat(tasks.total().sessions(), "allSessions").isEqualTo(trialSessions.size());
				requireThat(tasks.total().reported(), "allReported").isEqualTo(countsOf(trialSessions));
			}
		}
	}

	/**
	 * Verifies that a store that cannot hold the session usage records stops the driver's step instead of losing the
	 * records silently.
	 *
	 * @throws IOException if the fixture cannot be used
	 */
	@Test
	public void unwritableRecordsStopTheDriver() throws IOException
	{
		// Requirement: R-E17
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			DriverHarness harness = new DriverHarness(cleanup.add(Files.createTempDirectory("usage-store")),
				developing().build());
			harness.trials(_ -> harness.passed());
			DriverContext original = harness.context();
			CampaignStore refusing = (CampaignStore) Proxy.newProxyInstance(CampaignStore.class.getClassLoader(),
				new Class<?>[]{CampaignStore.class}, (_, method, arguments) ->
				{
					if (method.getName().equals("appendSessionUsage"))
						throw new IOException("The usage records cannot be stored");
					try
					{
						return method.invoke(harness.store(), arguments);
					}
					catch (InvocationTargetException e)
					{
						throw e.getCause();
					}
				});
			DriverContext context = new DriverContext(original.fileLocks(), refusing, original.sessions(),
				original.workspace(), original.interrupts(), original.clock(), original.overlays(), original.evaluator(),
				original.classifier(), original.ranking(), original.promptAuthor(), original.values(), original.deliverer(),
				original.calibrator(), original.terminator(), original.leftoverSessions(), original.editableFiles(),
				original.promptSources(), original.environment(), original.lockFile(), original.random(),
				original.settings(), original.json(), original.temporaryDirectory(),
				original.evaluatorTiers());
			try (Driver driver = Driver.open(context, DriverHarness.CAMPAIGN).orElseThrow())
			{
				boolean stopped = false;
				try
				{
					driver.step();
					driver.step();
				}
				catch (IOException e)
				{
					stopped = true;
					requireThat(e.getMessage(), "message").contains("cannot be stored");
				}
				requireThat(stopped, "stopped").isTrue();
			}
		}
	}

	/**
	 * Verifies that a role's record names the role agent that the role ran under and the model and effort that the agent
	 * resolved to, not the ones that the request carried.
	 *
	 * @throws IOException if the fixture cannot be used
	 */
	@Test
	public void roleRecordNamesAgentAndProfile() throws IOException
	{
		// Requirement: R-E27
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			DriverHarness harness = new DriverHarness(cleanup.add(Files.createTempDirectory("usage-profile")),
				developing().build());
			harness.trials(_ -> harness.failed());
			FakeRoleAgents agents = new FakeRoleAgents().
				define(new RoleAgentResolution("trial-failure-classifier-low", "support-model", "support-effort"));
			DriverContext context = harness.context(new ExtraPermissionSessions(harness.sessions(),
				ExtraPermissions.NONE, agents));
			try (Driver driver = Driver.open(context, DriverHarness.CAMPAIGN).orElseThrow())
			{
				harness.runUntil(driver, () -> harness.sessions().sessions().stream().
					anyMatch(session -> session.request().role() == SessionRole.TRIAL_FAILURE_CLASSIFIER));
				List<SessionUsageRecord> classifiers = recorded(harness).stream().
					filter(record -> record.role().equals(SessionRole.TRIAL_FAILURE_CLASSIFIER.label())).toList();
				requireThat(classifiers, "classifiers").isNotEmpty();
				for (SessionUsageRecord record : classifiers)
				{
					requireThat(record.agent(), "agent").isEqualTo("trial-failure-classifier-low");
					requireThat(record.model(), "model").isEqualTo("support-model");
					requireThat(record.effort(), "effort").isEqualTo("support-effort");
				}
			}
		}
	}

	/**
	 * Verifies that a trial failure classifier that runs under no role agent runs under the model and effort that the
	 * xhigh-tier assertion evaluator resolves to now, not under the model and effort that the contract froze.
	 *
	 * @throws IOException if the fixture cannot be used
	 */
	@Test
	public void classifierUsesTheCurrentXhighProfile() throws IOException
	{
		// Requirement: R-L25
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			AssertionEvaluatorTierResolution current = new AssertionEvaluatorTierResolution(
				AssertionEvaluatorTiers.XHIGH_AGENT, "current-xhigh-model", "max");
			DriverHarness harness = new DriverHarness(cleanup.add(Files.createTempDirectory("usage-classifier")),
				developing().xhighEvaluator(current).build());
			harness.trials(_ -> harness.failed());
			harness.evaluatorTiers().define(current);
			try (Driver driver = Driver.open(harness.context(), DriverHarness.CAMPAIGN).orElseThrow())
			{
				harness.runUntil(driver, () -> harness.sessions().sessions().stream().
					anyMatch(session -> session.request().role() == SessionRole.TRIAL_FAILURE_CLASSIFIER));

				List<FakeSession> classifiers = harness.sessions().sessions().stream().
					filter(session -> session.request().role() == SessionRole.TRIAL_FAILURE_CLASSIFIER).toList();
				requireThat(classifiers, "classifiers").isNotEmpty();
				for (FakeSession classifier : classifiers)
					requireThat(classifier.request().profile(), "profile").isEqualTo(current.profile());
			}
		}
	}
}
