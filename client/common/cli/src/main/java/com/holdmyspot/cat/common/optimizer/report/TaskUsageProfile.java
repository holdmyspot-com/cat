package com.holdmyspot.cat.common.optimizer.report;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.optimizer.campaign.SequenceGroup;
import com.holdmyspot.cat.common.optimizer.campaign.SessionUsageRecord;
import com.holdmyspot.cat.common.optimizer.campaign.TrialKey;
import com.holdmyspot.cat.common.optimizer.port.RequestUsage;
import com.holdmyspot.cat.common.optimizer.port.SessionRole;
import com.holdmyspot.cat.common.optimizer.port.TokenUsage;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.OptionalDouble;
import java.util.OptionalLong;
import java.util.Set;
import java.util.StringJoiner;
import java.util.TreeMap;
import java.util.function.Function;
import java.util.function.Predicate;

/**
 * What each task of a campaign used, and how it ended. A task is one trial with every session that ran it: the
 * session that started it, each session that ran it again after an interruption or a failed attempt, and a session
 * that resumed. A session of any other role, such as an evaluator or an author, belongs to no task, and its usage is
 * not part of any task's.
 * <p>
 * Every number keeps to what was observed. A session counts once for each harness session ID and a model request
 * counts once for each request ID, however many records report it. The counts that a harness reported for a whole
 * session and the counts that it reported for single requests are kept apart and never derived from each other: a
 * task whose requests add up to less than its sessions' counts is counted in
 * {@link Reconciliation#DIFFERENT}, and the difference is not spread over its requests. Such a task is left out of
 * the tokens per task completed correctly, because its sessions' counts can include one request twice. The requests
 * that a harness recorded for a session's subagents apart from its events count only in a task whose requests then add
 * up to its sessions' counts. A task without a usage record, a session without counts and a task without an outcome
 * stay among the tasks and are counted, so that every total shows what it is out of.
 * <p>
 * <b>Thread Safety:</b> This class is immutable and thread-safe.
 *
 * @param tasks               the tasks, ordered by cell, purpose, snapshot, series and sequence number
 * @param sessionsWithoutTask the number of trial sessions whose records name no task, which no task counts
 * @param unreadableTrialRecords why the trial records could not be read, in which case every task has an unknown
 *                            outcome, or {@code null} if they could be read
 */
public record TaskUsageProfile(List<TaskUsage> tasks, int sessionsWithoutTask, String unreadableTrialRecords)
{
	/**
	 * A profile of a campaign that has no task.
	 */
	public static final TaskUsageProfile EMPTY = new TaskUsageProfile(List.of(), 0, null);
	/**
	 * The order of a profile's tasks, which keeps the tasks of one workload together.
	 */
	private static final Comparator<TrialKey> TASK_ORDER = Comparator.comparing(TrialKey::cell).
		thenComparing(TrialKey::purpose).
		thenComparing(key -> key.snapshot().hex()).
		thenComparingInt(TrialKey::series).
		thenComparingLong(TrialKey::sequence);

	/**
	 * Whether the first model request of a task found a cached prompt prefix to reuse.
	 */
	public enum CacheCondition
	{
		/**
		 * The request read no cached input.
		 */
		COLD_START,
		/**
		 * The request read cached input.
		 */
		REUSED_PREFIX,
		/**
		 * The harness reported the counts of no request of the task's first session.
		 */
		UNKNOWN
	}

	/**
	 * How the counts that a task's sessions reported compare with the counts of its requests.
	 */
	public enum Reconciliation
	{
		/**
		 * The requests add up to the sessions' counts.
		 */
		EQUAL,
		/**
		 * The requests add up to other counts than the sessions reported, for example because the harness did not
		 * report every request.
		 */
		DIFFERENT,
		/**
		 * A session reported counts, and the harness reported the counts of no request.
		 */
		NO_REQUESTS,
		/**
		 * No session reported counts.
		 */
		NO_COUNTS
	}

	/**
	 * One task and what was observed of it.
	 * <p>
	 * <b>Thread Safety:</b> This class is immutable and thread-safe.
	 *
	 * @param task          the trial
	 * @param outcome       how the trial ended
	 * @param endedSessions the number of trial sessions that the trial's record says ended, or {@code null} if no trial
	 *                      record describes the task
	 * @param sessions      the trial sessions whose usage records name the task, each once, in the order in which they
	 *                      were first recorded
	 * @param requests      the model requests of those sessions whose counts the harness reported, each once, including
	 *                      those that it recorded for subagents apart from its events only if the requests then add up to
	 *                      the sessions' counts
	 */
	public record TaskUsage(TrialKey task, TaskOutcome outcome, Integer endedSessions,
		List<SessionUsageRecord> sessions, List<RequestUsage> requests)
	{
		/**
		 * Creates a task.
		 *
		 * @param task          the trial
		 * @param outcome       how the trial ended
		 * @param endedSessions the number of trial sessions that the trial's record says ended, or {@code null} if no trial
		 *                      record describes the task
		 * @param sessions      the trial sessions whose usage records name the task
		 * @param requests      the model requests of those sessions whose counts the harness reported
		 * @throws NullPointerException     if {@code task}, {@code outcome}, {@code sessions} or {@code requests} are null,
		 *                                  or a list contains null
		 * @throws IllegalArgumentException if {@code endedSessions} is negative
		 */
		public TaskUsage
		{
			requireThat(task, "task").isNotNull();
			requireThat(outcome, "outcome").isNotNull();
			if (endedSessions != null)
				requireThat(endedSessions, "endedSessions").isNotNegative();
			requireThat(sessions, "sessions").isNotNull();
			requireThat(requests, "requests").isNotNull();
			sessions = List.copyOf(sessions);
			requests = List.copyOf(requests);
		}

		/**
		 * Returns the number of the task's sessions that have no token counts.
		 *
		 * @return the number of sessions that had not ended or whose harness reported no counts
		 */
		public int sessionsWithoutCounts()
		{
			int count = 0;
			for (SessionUsageRecord session : sessions)
			{
				if (session.usage() == null)
					++count;
			}
			return count;
		}

		/**
		 * Returns the number of sessions of the task whose records do not show how many tool calls the session made.
		 *
		 * @return the number of sessions that had not ended or whose result does not show what they did
		 */
		public int sessionsWithoutToolCalls()
		{
			int count = 0;
			for (SessionUsageRecord session : sessions)
			{
				if (session.toolCalls() == null)
					++count;
			}
			return count;
		}

		/**
		 * Returns the tool calls that the task's sessions made, added up over the sessions whose records show how many.
		 * A session that two records describe counts once, and a session that no record counts adds none, which
		 * {@link #sessionsWithoutToolCalls()} makes visible.
		 *
		 * @return the number of tool calls
		 */
		public int toolCalls()
		{
			int count = 0;
			for (SessionUsageRecord session : sessions)
			{
				if (session.toolCalls() != null)
					count += session.toolCalls();
			}
			return count;
		}

		/**
		 * Returns the number of model requests of the task whose counts the harness reported.
		 *
		 * @return the number of requests, each once
		 */
		public int modelRequests()
		{
			return requests.size();
		}

		/**
		 * Returns the counts that the task's sessions reported, added up over the sessions that have counts.
		 *
		 * @return the sum, or {@code null} if no session of the task has counts
		 */
		public TokenUsage reported()
		{
			List<TokenUsage> counts = new ArrayList<>();
			for (SessionUsageRecord session : sessions)
			{
				if (session.usage() != null)
					counts.add(session.usage());
			}
			return sum(counts);
		}

		/**
		 * Returns the counts of the task's requests, added up.
		 *
		 * @return the sum, or {@code null} if the harness reported the counts of no request of the task
		 */
		public TokenUsage observed()
		{
			List<TokenUsage> counts = new ArrayList<>();
			for (RequestUsage request : requests)
				counts.add(request.usage());
			return sum(counts);
		}

		/**
		 * Compares the counts that the task's sessions reported with the counts of its requests.
		 *
		 * @return how they compare
		 */
		public Reconciliation reconciliation()
		{
			TokenUsage reported = reported();
			if (reported == null)
				return Reconciliation.NO_COUNTS;
			if (requests.isEmpty())
				return Reconciliation.NO_REQUESTS;
			if (reported.equals(observed()))
				return Reconciliation.EQUAL;
			return Reconciliation.DIFFERENT;
		}

		/**
		 * Returns whether the first request of the task's first session reused a cached prompt prefix.
		 *
		 * @return the cache condition, which is unknown if the harness reported the counts of no request of that
		 *   session
		 */
		public CacheCondition cache()
		{
			if (sessions.isEmpty() || sessions.getFirst().requests().isEmpty())
				return CacheCondition.UNKNOWN;
			if (sessions.getFirst().requests().getFirst().usage().cachedInput() == 0)
				return CacheCondition.COLD_START;
			return CacheCondition.REUSED_PREFIX;
		}

		/**
		 * Returns the first thing that the task's first session did.
		 *
		 * @return the name of the tool that the session's first root tool call ran,
		 *   {@link SessionUsageRecord#ANSWER} if it answered without calling a tool, or {@code null} if no record shows
		 *   it
		 */
		public String firstAction()
		{
			if (sessions.isEmpty())
				return null;
			return sessions.getFirst().firstAction();
		}

		/**
		 * Indicates whether every session that is known to have run the task has token counts.
		 *
		 * @return {@code true} if the task has a session, each of its sessions has counts, and its trial record, if
		 *   it has one, names no more ended sessions than have a usage record
		 */
		public boolean hasCompleteCounts()
		{
			if (sessions.isEmpty() || sessionsWithoutCounts() > 0)
				return false;
			return endedSessions == null || endedSessions <= sessions.size();
		}
	}

	/**
	 * Tasks that are reported together, such as every task of a campaign or the tasks of one workload.
	 * <p>
	 * <b>Thread Safety:</b> This class is immutable and thread-safe.
	 *
	 * @param tasks the tasks
	 */
	public record TaskGroup(List<TaskUsage> tasks)
	{
		/**
		 * Creates a group.
		 *
		 * @param tasks the tasks
		 * @throws NullPointerException if {@code tasks} is null or contains null
		 */
		public TaskGroup
		{
			requireThat(tasks, "tasks").isNotNull();
			tasks = List.copyOf(tasks);
		}

		/**
		 * Returns the number of tasks that ended a given way.
		 *
		 * @param outcome the outcome
		 * @return the number of tasks
		 * @throws NullPointerException if {@code outcome} is null
		 */
		public int count(TaskOutcome outcome)
		{
			requireThat(outcome, "outcome").isNotNull();
			return count(task -> task.outcome() == outcome);
		}

		/**
		 * Returns the number of tasks whose sessions' counts compare a given way with the counts of their requests.
		 *
		 * @param reconciliation the comparison
		 * @return the number of tasks
		 * @throws NullPointerException if {@code reconciliation} is null
		 */
		public int count(Reconciliation reconciliation)
		{
			requireThat(reconciliation, "reconciliation").isNotNull();
			return count(task -> task.reconciliation() == reconciliation);
		}

		/**
		 * Returns the number of tasks whose first request met a given cache condition.
		 *
		 * @param cache the cache condition
		 * @return the number of tasks
		 * @throws NullPointerException if {@code cache} is null
		 */
		public int count(CacheCondition cache)
		{
			requireThat(cache, "cache").isNotNull();
			return count(task -> task.cache() == cache);
		}

		/**
		 * Returns the number of tasks that no usage record names.
		 *
		 * @return the number of tasks without a session
		 */
		public int withoutUsageRecord()
		{
			return count(task -> task.sessions().isEmpty());
		}

		/**
		 * Returns the number of tasks that no usage record names although their trial record says that a session of
		 * theirs ended, so that the usage of that session is missing.
		 *
		 * @return the number of tasks
		 */
		public int endedWithoutUsageRecord()
		{
			return count(task -> task.sessions().isEmpty() && task.endedSessions() != null &&
				task.endedSessions() > 0);
		}

		/**
		 * Returns the number of tasks that have a session without token counts.
		 *
		 * @return the number of tasks
		 */
		public int withSessionWithoutCounts()
		{
			return count(task -> task.sessionsWithoutCounts() > 0);
		}

		/**
		 * Returns the number of sessions of the tasks.
		 *
		 * @return the number of sessions, each once
		 */
		public int sessions()
		{
			int count = 0;
			for (TaskUsage task : tasks)
				count += task.sessions().size();
			return count;
		}

		/**
		 * Returns the number of sessions of the tasks that have no token counts.
		 *
		 * @return the number of sessions
		 */
		public int sessionsWithoutCounts()
		{
			int count = 0;
			for (TaskUsage task : tasks)
				count += task.sessionsWithoutCounts();
			return count;
		}

		/**
		 * Returns the number of sessions of the tasks whose records do not show how many tool calls they made.
		 *
		 * @return the number of sessions
		 */
		public int sessionsWithoutToolCalls()
		{
			int count = 0;
			for (TaskUsage task : tasks)
				count += task.sessionsWithoutToolCalls();
			return count;
		}

		/**
		 * Returns the tool calls that the tasks' sessions made, over the sessions whose records show how many.
		 *
		 * @return the number of tool calls
		 */
		public int toolCalls()
		{
			int count = 0;
			for (TaskUsage task : tasks)
				count += task.toolCalls();
			return count;
		}

		/**
		 * Returns the counts that the tasks' sessions reported, added up over the sessions that have counts. The sum
		 * includes the sessions of failed tasks and of tasks without an outcome.
		 *
		 * @return the sum, or {@code null} if no session of the tasks has counts
		 */
		public TokenUsage reported()
		{
			List<TokenUsage> counts = new ArrayList<>();
			for (TaskUsage task : tasks)
			{
				TokenUsage reported = task.reported();
				if (reported != null)
					counts.add(reported);
			}
			return sum(counts);
		}

		/**
		 * Returns the number of requests of the tasks whose counts the harness reported.
		 *
		 * @return the number of requests, each once
		 */
		public int requests()
		{
			int count = 0;
			for (TaskUsage task : tasks)
				count += task.requests().size();
			return count;
		}

		/**
		 * Returns the counts of the tasks' requests, added up.
		 *
		 * @return the sum, or {@code null} if the harness reported the counts of no request of the tasks
		 */
		public TokenUsage observed()
		{
			List<TokenUsage> counts = new ArrayList<>();
			for (TaskUsage task : tasks)
			{
				TokenUsage observed = task.observed();
				if (observed != null)
					counts.add(observed);
			}
			return sum(counts);
		}

		/**
		 * Returns the number of tasks that {@link #tokensPerSuccess()} leaves out: the tasks whose requests add up to
		 * other counts than their sessions reported. A request that two sessions of a task both report counts once among
		 * the task's requests but twice in the sessions' counts, so the sessions' counts of such a task cannot be told
		 * from a charge that includes the request twice.
		 *
		 * @return the number of tasks
		 */
		public int excludedFromCost()
		{
			return count(Reconciliation.DIFFERENT);
		}

		/**
		 * Returns the tasks whose counts {@link #tokensPerSuccess()} uses.
		 *
		 * @return the tasks, which are all tasks except those that {@link #excludedFromCost()} counts
		 */
		private TaskGroup costTasks()
		{
			List<TaskUsage> remaining = new ArrayList<>();
			for (TaskUsage task : tasks)
			{
				if (task.reconciliation() != Reconciliation.DIFFERENT)
					remaining.add(task);
			}
			return new TaskGroup(remaining);
		}

		/**
		 * Returns the cost of one task completed correctly: the input and output tokens that the sessions of the tasks
		 * reported, including those of failed tasks and of tasks without an outcome, over the number of tasks
		 * completed correctly. A session without counts and a task without a usage record add no tokens. A task that
		 * {@link #excludedFromCost()} counts adds neither tokens nor a success.
		 *
		 * @return the tokens for each task completed correctly, or empty if no remaining task completed correctly or no
		 *   session of a remaining task has counts
		 */
		public OptionalDouble tokensPerSuccess()
		{
			TaskGroup remaining = costTasks();
			int successes = remaining.count(TaskOutcome.COMPLETED_CORRECTLY);
			TokenUsage reported = remaining.reported();
			if (successes == 0 || reported == null)
				return OptionalDouble.empty();
			return OptionalDouble.of((double) tokens(reported) / successes);
		}

		/**
		 * Returns how many tasks began with each first action.
		 *
		 * @return the number of tasks by the first action of their first session, ordered by action, without the tasks
		 *   whose first action no record shows
		 */
		public Map<String, Integer> firstActions()
		{
			Map<String, Integer> actions = new TreeMap<>();
			for (TaskUsage task : tasks)
			{
				String action = task.firstAction();
				if (action != null)
					actions.merge(action, 1, Integer::sum);
			}
			return actions;
		}

		/**
		 * Returns the number of tasks whose first action no record shows.
		 *
		 * @return the number of tasks
		 */
		public int withoutFirstAction()
		{
			return count(task -> task.firstAction() == null);
		}

		/**
		 * Returns the number of tasks whose every known session has token counts.
		 *
		 * @return the number of tasks
		 */
		public int withCompleteCounts()
		{
			return count(TaskUsage::hasCompleteCounts);
		}

		/**
		 * Returns the number of tasks that {@link #leastTokens()} and {@link #mostTokens()} compare: the tasks that
		 * completed correctly and whose every known session has token counts. A task that failed or has no outcome is
		 * not compared, however many tokens it used.
		 *
		 * @return the number of tasks
		 */
		public int variationTasks()
		{
			return count(TaskGroup::inVariation);
		}

		/**
		 * Returns the fewest input and output tokens that one task completed correctly used, among the tasks that
		 * {@link #variationTasks()} counts.
		 *
		 * @return the tokens, or empty if there is no such task
		 */
		public OptionalLong leastTokens()
		{
			return tasks.stream().
				filter(TaskGroup::inVariation).
				mapToLong(task -> tokens(task.reported())).
				min();
		}

		/**
		 * Returns the most input and output tokens that one task completed correctly used, among the tasks that
		 * {@link #variationTasks()} counts.
		 *
		 * @return the tokens, or empty if there is no such task
		 */
		public OptionalLong mostTokens()
		{
			return tasks.stream().
				filter(TaskGroup::inVariation).
				mapToLong(task -> tokens(task.reported())).
				max();
		}

		/**
		 * Indicates whether a task takes part in the variation between tasks.
		 *
		 * @param task the task
		 * @return {@code true} if the task completed correctly and every known session of it has token counts
		 */
		private static boolean inVariation(TaskUsage task)
		{
			return task.outcome() == TaskOutcome.COMPLETED_CORRECTLY && task.hasCompleteCounts();
		}

		/**
		 * Counts the tasks that meet a condition.
		 *
		 * @param condition the condition
		 * @return the number of tasks
		 */
		private int count(Predicate<TaskUsage> condition)
		{
			int count = 0;
			for (TaskUsage task : tasks)
			{
				if (condition.test(task))
					++count;
			}
			return count;
		}
	}

	/**
	 * Creates a profile.
	 *
	 * @param tasks               the tasks
	 * @param sessionsWithoutTask the number of trial sessions whose records name no task
	 * @param unreadableTrialRecords why the trial records could not be read, or {@code null} if they could be read
	 * @throws NullPointerException     if {@code tasks} is null or contains null
	 * @throws IllegalArgumentException if {@code sessionsWithoutTask} is negative or {@code unreadableTrialRecords} is
	 *                                  blank
	 */
	public TaskUsageProfile
	{
		requireThat(tasks, "tasks").isNotNull();
		requireThat(sessionsWithoutTask, "sessionsWithoutTask").isNotNegative();
		if (unreadableTrialRecords != null)
			requireThat(unreadableTrialRecords, "unreadableTrialRecords").isNotBlank();
		tasks = List.copyOf(tasks);
	}

	/**
	 * Builds the profile of a campaign's tasks.
	 *
	 * @param sessions the campaign's sessions, each once, in the order in which they were first recorded
	 * @param trials   what the campaign's trial records say about each trial that has one, or why they could not be
	 *                 read. A task that only a session's usage record names has an unknown outcome.
	 * @return the profile
	 * @throws NullPointerException if an argument is null, or {@code sessions} contains null
	 */
	public static TaskUsageProfile of(List<SessionUsageRecord> sessions, TrialProgress trials)
	{
		requireThat(sessions, "sessions").isNotNull();
		requireThat(trials, "trials").isNotNull();
		Map<TrialKey, TaskProgress> progress = trials.tasks();

		Map<TrialKey, List<SessionUsageRecord>> sessionsByTask = new HashMap<>();
		int sessionsWithoutTask = 0;
		for (SessionUsageRecord session : sessions)
		{
			if (session.task() != null)
				sessionsByTask.computeIfAbsent(session.task(), _ -> new ArrayList<>()).add(session);
			else if (Objects.equals(session.role(), SessionRole.TRIAL.label()))
				++sessionsWithoutTask;
		}
		Set<TrialKey> named = new HashSet<>(progress.keySet());
		named.addAll(sessionsByTask.keySet());
		List<TrialKey> ordered = new ArrayList<>(named);
		ordered.sort(TASK_ORDER);

		List<TaskUsage> tasks = new ArrayList<>();
		for (TrialKey task : ordered)
		{
			List<SessionUsageRecord> taskSessions = sessionsByTask.getOrDefault(task, List.of());
			TaskOutcome outcome = TaskOutcome.UNKNOWN;
			Integer endedSessions = null;
			TaskProgress recorded = progress.get(task);
			if (recorded != null)
			{
				outcome = recorded.outcome();
				endedSessions = recorded.endedSessions();
			}
			tasks.add(taskUsage(task, outcome, endedSessions, taskSessions));
		}
		return new TaskUsageProfile(tasks, sessionsWithoutTask, trials.unreadable());
	}

	/**
	 * Creates a task from the records of its sessions. The task takes the requests that the sessions' harnesses recorded
	 * for subagents apart from their events only if its requests then add up to its sessions' counts, so that a record
	 * that is incomplete or misread leaves the task as it is without one. A request that is in both kinds has the counts
	 * that the harness reported in its events.
	 *
	 * @param task          the trial
	 * @param outcome       how the trial ended
	 * @param endedSessions the number of ended sessions that the trial's record states, or {@code null}
	 * @param sessions      the task's sessions, in the order in which they were first recorded
	 * @return the task
	 */
	private static TaskUsage taskUsage(TrialKey task, TaskOutcome outcome, Integer endedSessions,
		List<SessionUsageRecord> sessions)
	{
		Map<String, RequestUsage> requests = requestsById(sessions, SessionUsageRecord::requests);
		TaskUsage withoutSubagents = new TaskUsage(task, outcome, endedSessions, sessions,
			List.copyOf(requests.values()));
		requestsById(sessions, SessionUsageRecord::subagentRequests).forEach(requests::putIfAbsent);
		TaskUsage withSubagents = new TaskUsage(task, outcome, endedSessions, sessions, List.copyOf(requests.values()));
		if (withSubagents.reconciliation() == Reconciliation.EQUAL)
			return withSubagents;
		return withoutSubagents;
	}

	/**
	 * Returns model requests of a task's sessions by request ID. A request that two sessions report, as when a session
	 * resumes a conversation that an earlier session began, is one request with the counts that the later session
	 * reported.
	 *
	 * @param sessions the task's sessions, in the order in which they were first recorded
	 * @param recorded returns the requests of one session
	 * @return the requests, in the order in which the sessions first reported them
	 */
	private static Map<String, RequestUsage> requestsById(List<SessionUsageRecord> sessions,
		Function<SessionUsageRecord, List<RequestUsage>> recorded)
	{
		Map<String, RequestUsage> requests = new LinkedHashMap<>();
		for (SessionUsageRecord session : sessions)
		{
			for (RequestUsage request : recorded.apply(session))
				requests.put(request.id(), request);
		}
		return requests;
	}

	/**
	 * Returns every task of the campaign as one group.
	 *
	 * @return the group
	 */
	public TaskGroup total()
	{
		return new TaskGroup(tasks);
	}

	/**
	 * Returns the tasks of each workload. A workload is the trials that share a cell (prompt test and trial profile), a
	 * purpose and a snapshot, which are the tasks that can be compared with each other.
	 *
	 * @return the tasks by workload, in the order of {@link #tasks()}
	 */
	public Map<SequenceGroup, TaskGroup> workloads()
	{
		Map<SequenceGroup, List<TaskUsage>> byWorkload = new LinkedHashMap<>();
		for (TaskUsage task : tasks)
			byWorkload.computeIfAbsent(task.task().sequenceGroup(), _ -> new ArrayList<>()).add(task);
		Map<SequenceGroup, TaskGroup> workloads = new LinkedHashMap<>();
		for (Map.Entry<SequenceGroup, List<TaskUsage>> entry : byWorkload.entrySet())
			workloads.put(entry.getKey(), new TaskGroup(entry.getValue()));
		return workloads;
	}

	/**
	 * Renders the totals of every task as text. The report's JSON form also holds the numbers of each workload.
	 *
	 * @return the lines, which are empty if the campaign has no task, no trial session without one and trial records that
	 *   could be read
	 */
	public List<String> render()
	{
		if (tasks.isEmpty() && sessionsWithoutTask == 0 && unreadableTrialRecords == null)
			return List.of();
		TaskGroup total = total();
		List<String> lines = new ArrayList<>();
		lines.add("Usage by task. A task is one trial with every session that ran it; an evaluator or author session " +
			"belongs to no task. Tasks: " + total.tasks().size() + ". Completed correctly: " +
			total.count(TaskOutcome.COMPLETED_CORRECTLY) + ". Failed: " + total.count(TaskOutcome.FAILED) +
			". Without an outcome: " + total.count(TaskOutcome.INCOMPLETE) + ". Without a trial record: " +
			total.count(TaskOutcome.UNKNOWN) + ".");
		if (unreadableTrialRecords != null)
		{
			lines.add("  The trial records could not be read, so no task has an outcome and the counts of tasks by " +
				"outcome above say nothing about how the tasks ended: " + unreadableTrialRecords);
		}
		if (sessionsWithoutTask > 0)
			lines.add("  Trial sessions whose records name no task, which no task counts: " + sessionsWithoutTask + ".");
		if (tasks.isEmpty())
			return lines;
		lines.add("  Trial sessions of those tasks: " + total.sessions() + ". Sessions without token counts: " +
			total.sessionsWithoutCounts() + ". Tasks without a usage record: " + total.withoutUsageRecord() +
			", of which the trial record of " + total.endedWithoutUsageRecord() + " says that a session ended.");
		TokenUsage reported = total.reported();
		if (reported == null)
			lines.add("  No session of those tasks reported token counts.");
		else
			lines.add("  Tokens that those sessions reported: " + describe(reported) + ".");
		TokenUsage observed = total.observed();
		if (observed == null)
			lines.add("  The harnesses reported the counts of no single request of those sessions.");
		else
		{
			lines.add("  Requests whose own counts the harnesses reported: " + total.requests() + ", with " +
				describe(observed) + ".");
		}
		lines.add("  Tool calls of those sessions: " + total.toolCalls() + ", from the " +
			(total.sessions() - total.sessionsWithoutToolCalls()) + " sessions whose records show how many. Sessions " +
			"whose records show no tool call count, which add none: " + total.sessionsWithoutToolCalls() + ".");
		lines.add("  Tasks whose requests add up to their sessions' counts: " + total.count(Reconciliation.EQUAL) +
			". Whose requests add up to other counts: " + total.count(Reconciliation.DIFFERENT) +
			". With session counts and no request counts: " + total.count(Reconciliation.NO_REQUESTS) +
			". Without session counts: " + total.count(Reconciliation.NO_COUNTS) + ".");
		for (Map.Entry<SequenceGroup, TaskGroup> workload : workloads().entrySet())
		{
			lines.add(describeCost(workload.getKey(), workload.getValue()));
			lines.add(describeWork(workload.getKey(), workload.getValue()));
		}
		lines.add("  Cache at the first request of each task's first session: cold start " +
			total.count(CacheCondition.COLD_START) + ", reused cached prefix " +
			total.count(CacheCondition.REUSED_PREFIX) + ", unknown " + total.count(CacheCondition.UNKNOWN) + ".");
		StringJoiner actions = new StringJoiner(", ");
		for (Map.Entry<String, Integer> action : total.firstActions().entrySet())
			actions.add(action.getKey() + " " + action.getValue());
		actions.add("unknown " + total.withoutFirstAction());
		lines.add("  First action of each task's first session, by number of tasks: " + actions + ".");
		lines.add("  Workloads: " + workloads().size() + ". A workload is the tasks that share a cell (prompt test and " +
			"trial profile), a purpose and a snapshot. The JSON status holds these numbers for each workload.");
		return lines;
	}

	/**
	 * Describes what the tasks of a workload did and how far the tokens of one task completed correctly vary.
	 *
	 * @param workload the workload
	 * @param group    the workload's tasks
	 * @return the number of tool calls and of model requests, the sessions whose tool calls are not known, and the
	 *   least and most tokens among the tasks completed correctly, which leaves out the tasks that failed or have no
	 *   outcome
	 */
	private static String describeWork(SequenceGroup workload, TaskGroup group)
	{
		String name = "  Workload " + workload.cell() + " (" + EnumNames.lowerCase(workload.purpose()) + ", snapshot " +
			workload.snapshot().hex() + "): ";
		String compared;
		if (group.variationTasks() == 0)
			compared = "No task qualifies, so no variation is computed.";
		else
		{
			compared = "Tasks compared: " + group.variationTasks() + ", least " + group.leastTokens().orElseThrow() +
				", most " + group.mostTokens().orElseThrow() + ".";
		}
		String variation = "Variation is the least and most input and output tokens of one task completed " +
			"correctly whose every session has counts; a task that failed or has no outcome is left out. " + compared;
		return name + "tool calls " + group.toolCalls() + ", from the " +
			(group.sessions() - group.sessionsWithoutToolCalls()) + " sessions whose records show how many; sessions " +
			"that show none: " + group.sessionsWithoutToolCalls() + ". Model requests whose counts the harness " +
			"reported: " + group.requests() + ". " + variation;
	}

	/**
	 * Describes what one task of a workload completed correctly cost. Each workload has a line of its own, because
	 * the tokens of tasks that run different prompt tests, trial profiles or snapshots do not answer the same question.
	 *
	 * @param workload the workload
	 * @param group    the workload's tasks
	 * @return the ratio with its numerator and denominator, or the totals and counts without a ratio if no task
	 *   completed correctly or no session has counts, and the number of tasks that the ratio leaves out. If the ratio
	 *   leaves out every task, it says that no task remains and how many were left out.
	 */
	private static String describeCost(SequenceGroup workload, TaskGroup group)
	{
		String name = "  Workload " + workload.cell() + " (" + EnumNames.lowerCase(workload.purpose()) + ", snapshot " +
			workload.snapshot().hex() + "): ";
		TaskGroup remaining = group.costTasks();
		if (remaining.tasks().isEmpty())
		{
			return name + "every task was left out because its requests add up to other counts than its sessions " +
				"reported, so no task remains and no tokens per task completed correctly are computed. Tasks left out: " +
				group.excludedFromCost() + ".";
		}
		int successes = remaining.count(TaskOutcome.COMPLETED_CORRECTLY);
		TokenUsage reported = remaining.reported();
		String excluded = " Tasks left out of that ratio because their requests add up to other counts than their " +
			"sessions reported: " + group.excludedFromCost() + ".";
		if (reported == null)
		{
			return name + "no session reported token counts, so no tokens per task completed correctly are computed. " +
				"Tasks completed correctly: " + successes + " of " + remaining.tasks().size() + "." + excluded;
		}
		long tokens = tokens(reported);
		if (successes == 0)
		{
			return name + "no task completed correctly, so no tokens per task completed correctly are computed. Tasks " +
				"counted: " + remaining.tasks().size() + ", whose sessions reported " + tokens +
				" input and output tokens." + excluded;
		}
		return name + "tokens per task completed correctly " +
			String.format(Locale.ROOT, "%.1f", group.tokensPerSuccess().orElseThrow()) + ". That is the " + tokens +
			" input and output tokens that the sessions of the tasks counted reported, failed and unfinished tasks " +
			"included, divided by the " + successes + " completed correctly. Tasks counted: " +
			remaining.tasks().size() + ". A session without counts and a task without a usage record add no tokens." +
			excluded;
	}

	/**
	 * Describes token counts.
	 *
	 * @param counts the counts
	 * @return the input tokens with their cached and uncached parts, and the output tokens with their reasoning part
	 */
	private static String describe(TokenUsage counts)
	{
		return "input " + counts.input() + " (cached " + counts.cachedInput() + ", uncached " +
			(counts.input() - counts.cachedInput()) + "), output " + counts.output() + " (reasoning " +
			counts.reasoningOutput() + ")";
	}

	/**
	 * Returns the input and output tokens of counts. Cached input is part of the input and reasoning output is part
	 * of the output, so neither is added again.
	 *
	 * @param counts the counts
	 * @return the tokens
	 */
	private static long tokens(TokenUsage counts)
	{
		return counts.input() + counts.output();
	}

	/**
	 * Adds up token counts.
	 *
	 * @param counts the counts to add
	 * @return the sum of each count, or {@code null} if there is nothing to add
	 */
	private static TokenUsage sum(List<TokenUsage> counts)
	{
		if (counts.isEmpty())
			return null;
		long input = 0;
		long cachedInput = 0;
		long output = 0;
		long reasoningOutput = 0;
		for (TokenUsage usage : counts)
		{
			input += usage.input();
			cachedInput += usage.cachedInput();
			output += usage.output();
			reasoningOutput += usage.reasoningOutput();
		}
		return new TokenUsage(input, cachedInput, output, reasoningOutput);
	}
}
