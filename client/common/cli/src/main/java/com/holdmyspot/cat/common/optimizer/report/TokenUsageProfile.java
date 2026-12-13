package com.holdmyspot.cat.common.optimizer.report;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.optimizer.campaign.Harness;
import com.holdmyspot.cat.common.optimizer.campaign.OptimizationStage;
import com.holdmyspot.cat.common.optimizer.campaign.SessionUsageLog;
import com.holdmyspot.cat.common.optimizer.campaign.SessionUsageRecord;
import com.holdmyspot.cat.common.optimizer.campaign.TrialKey;
import com.holdmyspot.cat.common.optimizer.contract.AgentTier;
import com.holdmyspot.cat.common.optimizer.contract.TierProblemType;
import com.holdmyspot.cat.common.optimizer.contract.TrialProfile;
import com.holdmyspot.cat.common.optimizer.port.SessionRole;
import com.holdmyspot.cat.common.optimizer.port.TokenUsage;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;

/**
 * Where a campaign spent its tokens: the tokens and sessions of each stage, of each agent or role within each stage,
 * and of each agent or role across all stages, each with its share of the campaign's total.
 * <p>
 * The profile describes sessions that already ran. It forecasts nothing, holds no reference to the campaign, and
 * nothing in it changes which sessions CAT admits or schedules.
 * <p>
 * A session counts once for each harness session ID, however many records name it. A record without a session ID
 * counts as a session of its own, and {@link #withoutSessionId()} says how many there are. A session whose record has
 * no token counts counts among the sessions, which are the denominator of each session share, and adds no tokens. The
 * counted sessions, which are the sessions with token counts, are the denominator of each token share. Both
 * denominators are in {@link #total()}.
 * <p>
 * Only the evaluator has agents. The profile breaks every other role down by role and by model and effort instead of by
 * tier, and an evaluator session without an agent the same way.
 * <p>
 * The share of sessions that ran on a harness's xhigh binding is one more view of the same records: {@link #xhigh()}
 * counts a harness's sessions by role label against the binding that {@link #bindings()} holds.
 * <p>
 * {@link #tasks()} is a further view of the same records: what each trial used over every session that ran it, and how
 * the trial ended. It changes none of the rows above.
 * <p>
 * <b>Thread Safety:</b> This class is immutable and thread-safe.
 *
 * @param total             the usage of every session
 * @param stages            the usage of each stage that had a session, in the order of the stages
 * @param stageSubjects     the usage of each agent or role within each stage, in the order of the stages and then by
 *                          falling tokens
 * @param subjects          the usage of each agent or role across all stages, by falling tokens
 * @param withoutCounts     the sessions that have no token counts, which is every session that has not ended and every
 *                          session whose harness reported none
 * @param withoutSessionId  the number of sessions that have no harness session ID
 * @param bindings          each harness's xhigh binding
 * @param xhigh             the sessions of each harness by role label, classified against the harness's xhigh binding,
 *                          where {@link #UNLABELLED} stands for the sessions whose records carry no role label
 * @param evaluatorSessions the evaluator sessions of each harness by stage and agent, in the order of the stages
 * @param tierMerge         the tiers of the multi-tier roles that no problem type maps to, which could merge into the
 *                          tier below
 * @param tasks             what each trial used over every session that ran it, and how the trial ended
 */
public record TokenUsageProfile(Usage total, List<StageUsage> stages, List<StageSubjectUsage> stageSubjects,
	List<SubjectUsage> subjects, List<SessionUsageRecord> withoutCounts, int withoutSessionId,
	Map<Harness, TrialProfile> bindings, Map<Harness, Map<String, XhighCounts>> xhigh,
	List<EvaluatorSessions> evaluatorSessions, TierMergeReport tierMerge, TaskUsageProfile tasks)
{
	/**
	 * The role label under which the sessions whose records carry no role label are counted.
	 */
	public static final String UNLABELLED = "unlabelled";
	private static final String NO_AGENT_NOTE =
		"Roles without an agent are broken down by role and by model and effort instead of by agent.";

	/**
	 * The sessions of one row and their tokens.
	 * <p>
	 * <b>Thread Safety:</b> This class is immutable and thread-safe.
	 *
	 * @param sessions the sessions
	 * @param counted the sessions that have token counts
	 * @param input the input tokens, including cached ones, of the counted sessions
	 * @param cachedInput the cached input tokens of the counted sessions
	 * @param output the output tokens, including reasoning ones, of the counted sessions
	 */
	public record Usage(int sessions, int counted, long input, long cachedInput, long output)
	{
		/**
		 * Creates usage.
		 *
		 * @param sessions the sessions
		 * @param counted the sessions that have token counts
		 * @param input the input tokens of the counted sessions
		 * @param cachedInput the cached input tokens of the counted sessions
		 * @param output the output tokens of the counted sessions
		 * @throws IllegalArgumentException if a value is negative, or {@code counted} exceeds {@code sessions}
		 */
		public Usage
		{
			requireThat(sessions, "sessions").isNotNegative();
			requireThat(counted, "counted").isNotNegative().isLessThanOrEqualTo(sessions, "sessions");
			requireThat(input, "input").isNotNegative();
			requireThat(cachedInput, "cachedInput").isNotNegative();
			requireThat(output, "output").isNotNegative();
		}

		/**
		 * Returns the input and output tokens of the counted sessions.
		 *
		 * @return the tokens
		 */
		public long tokens()
		{
			return input + output;
		}

		/**
		 * Returns this usage with another session's added.
		 *
		 * @param record the session's record
		 * @return the usage including the session
		 */
		private Usage plus(SessionUsageRecord record)
		{
			TokenUsage counts = record.usage();
			if (counts == null)
				return new Usage(sessions + 1, counted, input, cachedInput, output);
			return new Usage(sessions + 1, counted + 1, input + counts.input(), cachedInput + counts.cachedInput(),
				output + counts.output());
		}
	}

	/**
	 * What a row of the profile is about: an agent, or a role with a model and effort.
	 * <p>
	 * <b>Thread Safety:</b> This class is immutable and thread-safe.
	 *
	 * @param role the role label, or {@code null} if the records carry none
	 * @param agent the agent, or {@code null} if the role has none
	 * @param model the model of a subject without an agent, or {@code null} if it has an agent or its records show no
	 *   model
	 * @param effort the effort of a subject without an agent, or {@code null} if it has an agent or its records show
	 *   no effort
	 */
	public record Subject(String role, String agent, String model, String effort)
	{
		/**
		 * Returns the subject as the report names it.
		 *
		 * @return the agent after its role, or the role with its model and effort
		 */
		public String label()
		{
			String roleName = role;
			if (roleName == null)
				roleName = UNLABELLED;
			if (agent != null)
				return roleName + " " + agent;
			String modelName = model;
			if (modelName == null)
				modelName = "unknown model";
			String effortName = effort;
			if (effortName == null)
				effortName = "unknown effort";
			return roleName + " on " + modelName + " at " + effortName;
		}

		/**
		 * Indicates whether the subject is an agent.
		 *
		 * @return {@code true} if the subject is an agent, {@code false} if it is a role with a model and effort
		 */
		public boolean byAgent()
		{
			return agent != null;
		}

		/**
		 * Returns the subject that a session belongs to.
		 *
		 * @param record the session's record
		 * @return the agent if the session has one, otherwise the role with the session's model and effort
		 */
		private static Subject of(SessionUsageRecord record)
		{
			if (record.agent() != null)
				return new Subject(record.role(), record.agent(), null, null);
			return new Subject(record.role(), null, record.model(), record.effort());
		}
	}

	/**
	 * The usage of one stage.
	 * <p>
	 * <b>Thread Safety:</b> This class is immutable and thread-safe.
	 *
	 * @param stage the stage
	 * @param usage the usage of the stage's sessions
	 */
	public record StageUsage(OptimizationStage stage, Usage usage)
	{
		/**
		 * Creates a row.
		 *
		 * @param stage the stage
		 * @param usage the usage of the stage's sessions
		 * @throws NullPointerException if any argument is null
		 */
		public StageUsage
		{
			requireThat(stage, "stage").isNotNull();
			requireThat(usage, "usage").isNotNull();
		}
	}

	/**
	 * The usage of one agent or role within one stage.
	 * <p>
	 * <b>Thread Safety:</b> This class is immutable and thread-safe.
	 *
	 * @param stage the stage
	 * @param subject the agent, or the role with its model and effort
	 * @param usage the usage of the subject's sessions in the stage
	 */
	public record StageSubjectUsage(OptimizationStage stage, Subject subject, Usage usage)
	{
		/**
		 * Creates a row.
		 *
		 * @param stage the stage
		 * @param subject the agent, or the role with its model and effort
		 * @param usage the usage of the subject's sessions in the stage
		 * @throws NullPointerException if any argument is null
		 */
		public StageSubjectUsage
		{
			requireThat(stage, "stage").isNotNull();
			requireThat(subject, "subject").isNotNull();
			requireThat(usage, "usage").isNotNull();
		}
	}

	/**
	 * The usage of one agent or role across all stages.
	 * <p>
	 * <b>Thread Safety:</b> This class is immutable and thread-safe.
	 *
	 * @param subject the agent, or the role with its model and effort
	 * @param usage the usage of the subject's sessions
	 */
	public record SubjectUsage(Subject subject, Usage usage)
	{
		/**
		 * Creates a row.
		 *
		 * @param subject the agent, or the role with its model and effort
		 * @param usage the usage of the subject's sessions
		 * @throws NullPointerException if any argument is null
		 */
		public SubjectUsage
		{
			requireThat(subject, "subject").isNotNull();
			requireThat(usage, "usage").isNotNull();
		}
	}

	/**
	 * The sessions of one harness and role, or of one harness, by whether they ran on the harness's xhigh binding.
	 * <p>
	 * A session ran on the binding when its model and effort both equal the binding's. A session whose model or effort
	 * is known and differs from the binding did not, whatever its other dimension is. Every other session lacks the
	 * model or the effort that it needs for classification and is counted in {@code unclassified}. It still counts
	 * among the started sessions, which are the denominator of the share.
	 * <p>
	 * <b>Thread Safety:</b> This class is immutable and thread-safe.
	 *
	 * @param started the sessions
	 * @param xhigh the sessions that ran on the binding
	 * @param unclassified the sessions that lack the model or the effort needed to say whether they ran on the binding
	 */
	public record XhighCounts(int started, int xhigh, int unclassified)
	{
		/**
		 * Creates counts.
		 *
		 * @param started the sessions
		 * @param xhigh the sessions that ran on the binding
		 * @param unclassified the sessions that lack the model or the effort needed to classify them
		 * @throws IllegalArgumentException if a count is negative, or {@code xhigh} and {@code unclassified} together
		 *   exceed {@code started}
		 */
		public XhighCounts
		{
			requireThat(started, "started").isNotNegative();
			requireThat(xhigh, "xhigh").isNotNegative();
			requireThat(unclassified, "unclassified").isNotNegative();
			requireThat(xhigh + unclassified, "xhighAndUnclassified").isLessThanOrEqualTo(started, "started");
		}

		/**
		 * Returns the share of the started sessions that ran on the binding.
		 *
		 * @return {@code xhigh} over {@code started}, or {@link Double#NaN} if no session started
		 */
		public double share()
		{
			return (double) xhigh / started;
		}

		/**
		 * Returns these counts with another's added.
		 *
		 * @param other the counts to add
		 * @return the sum of each count
		 */
		private XhighCounts plus(XhighCounts other)
		{
			return new XhighCounts(started + other.started, xhigh + other.xhigh, unclassified + other.unclassified);
		}
	}

	/**
	 * The evaluator sessions that one harness started in one stage under one agent.
	 * <p>
	 * <b>Thread Safety:</b> This class is immutable and thread-safe.
	 *
	 * @param harness the harness that ran the sessions
	 * @param stage the stage that was running when the sessions started
	 * @param agent the agent of the sessions, or {@code null} if they have none
	 * @param sessions the number of sessions
	 */
	public record EvaluatorSessions(Harness harness, OptimizationStage stage, String agent, int sessions)
	{
		/**
		 * Creates a row.
		 *
		 * @param harness the harness that ran the sessions
		 * @param stage the stage that was running when the sessions started
		 * @param agent the agent of the sessions, or {@code null} if they have none
		 * @param sessions the number of sessions
		 * @throws NullPointerException if {@code harness} or {@code stage} are null
		 * @throws IllegalArgumentException if {@code agent} is blank or {@code sessions} is not positive
		 */
		public EvaluatorSessions
		{
			requireThat(harness, "harness").isNotNull();
			requireThat(stage, "stage").isNotNull();
			if (agent != null)
				requireThat(agent, "agent").isNotBlank();
			requireThat(sessions, "sessions").isPositive();
		}
	}

	/**
	 * Creates a profile.
	 *
	 * @param total             the usage of every session
	 * @param stages            the usage of each stage that had a session
	 * @param stageSubjects     the usage of each agent or role within each stage
	 * @param subjects          the usage of each agent or role across all stages
	 * @param withoutCounts     the sessions that have no token counts
	 * @param withoutSessionId  the number of sessions that have no harness session ID
	 * @param bindings          each harness's xhigh binding
	 * @param xhigh             the sessions of each harness by role label, classified against the harness's xhigh binding
	 * @param evaluatorSessions the evaluator sessions of each harness by stage and agent
	 * @param tierMerge         the tiers of the multi-tier roles that no problem type maps to
	 * @param tasks             what each trial used over every session that ran it, and how the trial ended
	 * @throws NullPointerException     if any argument is null
	 * @throws IllegalArgumentException if {@code withoutSessionId} is negative
	 */
	public TokenUsageProfile
	{
		requireThat(total, "total").isNotNull();
		requireThat(stages, "stages").isNotNull();
		requireThat(stageSubjects, "stageSubjects").isNotNull();
		requireThat(subjects, "subjects").isNotNull();
		requireThat(withoutCounts, "withoutCounts").isNotNull();
		requireThat(withoutSessionId, "withoutSessionId").isNotNegative();
		requireThat(bindings, "bindings").isNotNull();
		requireThat(xhigh, "xhigh").isNotNull();
		requireThat(evaluatorSessions, "evaluatorSessions").isNotNull();
		requireThat(tierMerge, "tierMerge").isNotNull();
		requireThat(tasks, "tasks").isNotNull();
		stages = List.copyOf(stages);
		stageSubjects = List.copyOf(stageSubjects);
		subjects = List.copyOf(subjects);
		withoutCounts = List.copyOf(withoutCounts);
		evaluatorSessions = List.copyOf(evaluatorSessions);
		bindings = Map.copyOf(bindings);
		Map<Harness, Map<String, XhighCounts>> copy = new EnumMap<>(Harness.class);
		for (Map.Entry<Harness, Map<String, XhighCounts>> entry : xhigh.entrySet())
			copy.put(entry.getKey(), Map.copyOf(entry.getValue()));
		xhigh = copy;
	}

	/**
	 * Builds the profile of a campaign.
	 *
	 * @param bindings each harness's xhigh binding, which names both a model and an effort. A harness without a binding
	 *   has no xhigh row.
	 * @param records every session usage record of the campaign, in the order in which they were written, which decides
	 *   which record's value a session keeps when its records differ
	 * @return the profile
	 * @throws NullPointerException if {@code bindings} or {@code records} are null, or {@code records} contains null
	 * @throws IllegalArgumentException if a binding leaves its model or effort open
	 */
	public static TokenUsageProfile of(Map<Harness, TrialProfile> bindings, List<SessionUsageRecord> records)
	{
		return of(bindings, records, Map.of());
	}

	/**
	 * Builds the profile of a campaign, with its tier merge report.
	 *
	 * @param bindings each harness's xhigh binding, which names both a model and an effort. A harness without a binding
	 *   has no xhigh row.
	 * @param records every session usage record of the campaign, in the order in which they were written, which decides
	 *   which record's value a session keeps when its records differ
	 * @param bundled the tier that the bundled tier mapping of each harness gives to the problem types that it has an
	 *   entry for, which decides which tiers the tier merge report calls mapped
	 * @return the profile
	 * @throws NullPointerException if an argument is null, or {@code records} contains null
	 * @throws IllegalArgumentException if a binding leaves its model or effort open
	 */
	public static TokenUsageProfile of(Map<Harness, TrialProfile> bindings, List<SessionUsageRecord> records,
		Map<Harness, Map<TierProblemType, AgentTier>> bundled)
	{
		return of(bindings, records, bundled, Map.of());
	}

	/**
	 * Builds the profile of a campaign, with its tier merge report and the outcome of its tasks.
	 *
	 * @param bindings each harness's xhigh binding, which names both a model and an effort. A harness without a binding
	 *                 has no xhigh row.
	 * @param records  every session usage record of the campaign, in the order in which they were written, which decides
	 *                 which record's value a session keeps when its records differ
	 * @param bundled  the tier that the bundled tier mapping of each harness gives to the problem types that it has an
	 *                 entry for, which decides which tiers the tier merge report calls mapped
	 * @param progress what the campaign's trial record says about each trial that has one, which decides how each task
	 *                 ended. A task that only a session's usage record names has an unknown outcome.
	 * @return the profile
	 * @throws NullPointerException     if an argument is null, or {@code records} contains null
	 * @throws IllegalArgumentException if a binding leaves its model or effort open
	 */
	public static TokenUsageProfile of(Map<Harness, TrialProfile> bindings, List<SessionUsageRecord> records,
		Map<Harness, Map<TierProblemType, AgentTier>> bundled, Map<TrialKey, TaskProgress> progress)
	{
		requireThat(progress, "progress").isNotNull();
		return of(bindings, records, bundled, TrialProgress.read(progress));
	}

	/**
	 * Builds the profile of a campaign, with its tier merge report and the outcome of its tasks, or the reason why the
	 * outcome of its tasks is not known.
	 *
	 * @param bindings each harness's xhigh binding, which names both a model and an effort. A harness without a binding
	 *                 has no xhigh row.
	 * @param records  every session usage record of the campaign, in the order in which they were written, which decides
	 *                 which record's value a session keeps when its records differ
	 * @param bundled  the tier that the bundled tier mapping of each harness gives to the problem types that it has an
	 *                 entry for, which decides which tiers the tier merge report calls mapped
	 * @param progress what the campaign's trial records say about each trial that has one, which decides how each task
	 *                 ended, or why they could not be read, in which case every task has an unknown outcome and the
	 *                 report says so
	 * @return the profile
	 * @throws NullPointerException     if an argument is null, or {@code records} contains null
	 * @throws IllegalArgumentException if a binding leaves its model or effort open
	 */
	public static TokenUsageProfile of(Map<Harness, TrialProfile> bindings, List<SessionUsageRecord> records,
		Map<Harness, Map<TierProblemType, AgentTier>> bundled, TrialProgress progress)
	{
		requireThat(bindings, "bindings").isNotNull();
		requireThat(records, "records").isNotNull();
		requireThat(bundled, "bundled").isNotNull();
		requireThat(progress, "progress").isNotNull();
		for (Map.Entry<Harness, TrialProfile> binding : bindings.entrySet())
		{
			TrialProfile profile = binding.getValue();
			String name = binding.getKey().commandName();
			requireThat(profile.model(), name + "BindingModel").isNotEmpty();
			requireThat(profile.effort(), name + "BindingEffort").isNotEmpty();
		}
		SessionUsageLog log = SessionUsageLog.EMPTY;
		for (SessionUsageRecord record : records)
			log = log.with(record);

		Usage total = new Usage(0, 0, 0, 0, 0);
		Map<OptimizationStage, Usage> byStage = new EnumMap<>(OptimizationStage.class);
		Map<OptimizationStage, Map<Subject, Usage>> byStageSubject = new EnumMap<>(OptimizationStage.class);
		Map<Subject, Usage> bySubject = new LinkedHashMap<>();
		List<SessionUsageRecord> withoutCounts = new ArrayList<>();
		Map<Harness, Map<String, XhighCounts>> xhigh = new EnumMap<>(Harness.class);
		Map<EvaluatorKey, Integer> evaluators = new LinkedHashMap<>();
		int withoutSessionId = 0;
		for (SessionUsageRecord record : log.records())
		{
			Subject subject = Subject.of(record);
			total = total.plus(record);
			byStage.merge(record.stage(), new Usage(0, 0, 0, 0, 0).plus(record), TokenUsageProfile::add);
			byStageSubject.computeIfAbsent(record.stage(), _ -> new LinkedHashMap<>()).
				merge(subject, new Usage(0, 0, 0, 0, 0).plus(record), TokenUsageProfile::add);
			bySubject.merge(subject, new Usage(0, 0, 0, 0, 0).plus(record), TokenUsageProfile::add);
			if (record.usage() == null)
				withoutCounts.add(record);
			if (record.sessionId() == null)
				++withoutSessionId;
			if (SessionRole.EVALUATOR.label().equals(record.role()))
				evaluators.merge(new EvaluatorKey(record.harness(), record.stage(), record.agent()), 1, Integer::sum);
			TrialProfile binding = bindings.get(record.harness());
			if (binding != null)
			{
				String label = record.role();
				if (label == null)
					label = UNLABELLED;
				xhigh.computeIfAbsent(record.harness(), _ -> new TreeMap<>()).
					merge(label, classify(binding, record), XhighCounts::plus);
			}
		}

		List<StageUsage> stages = new ArrayList<>();
		List<StageSubjectUsage> stageSubjects = new ArrayList<>();
		for (OptimizationStage stage : OptimizationStage.values())
		{
			Usage usage = byStage.get(stage);
			if (usage == null)
				continue;
			stages.add(new StageUsage(stage, usage));
			List<StageSubjectUsage> rows = new ArrayList<>();
			for (Map.Entry<Subject, Usage> entry : byStageSubject.get(stage).entrySet())
				rows.add(new StageSubjectUsage(stage, entry.getKey(), entry.getValue()));
			rows.sort(Comparator.comparing((StageSubjectUsage row) -> row.usage().tokens()).reversed().
				thenComparing(Comparator.comparing((StageSubjectUsage row) -> row.usage().sessions()).reversed()).
				thenComparing(row -> row.subject().label()));
			stageSubjects.addAll(rows);
		}
		List<SubjectUsage> subjects = new ArrayList<>();
		for (Map.Entry<Subject, Usage> entry : bySubject.entrySet())
			subjects.add(new SubjectUsage(entry.getKey(), entry.getValue()));
		subjects.sort(Comparator.comparing((SubjectUsage row) -> row.usage().tokens()).reversed().
			thenComparing(Comparator.comparing((SubjectUsage row) -> row.usage().sessions()).reversed()).
			thenComparing(row -> row.subject().label()));
		List<EvaluatorSessions> evaluatorSessions = new ArrayList<>();
		for (Map.Entry<EvaluatorKey, Integer> entry : evaluators.entrySet())
		{
			EvaluatorKey key = entry.getKey();
			evaluatorSessions.add(new EvaluatorSessions(key.harness(), key.stage(), key.agent(), entry.getValue()));
		}
		evaluatorSessions.sort(Comparator.comparing(EvaluatorSessions::harness).
			thenComparing(EvaluatorSessions::stage));
		return new TokenUsageProfile(total, stages, stageSubjects, subjects, withoutCounts, withoutSessionId,
			bindings, xhigh, evaluatorSessions, TierMergeReport.of(bundled, records),
			TaskUsageProfile.of(log.records(), progress));
	}

	/**
	 * Groups the evaluator sessions that one row counts.
	 *
	 * @param harness the harness that ran the sessions
	 * @param stage the stage that was running when the sessions started
	 * @param agent the agent of the sessions, or {@code null} if they have none
	 */
	private record EvaluatorKey(Harness harness, OptimizationStage stage, String agent)
	{
	}

	/**
	 * Adds two usages.
	 *
	 * @param first the first usage
	 * @param second the second usage
	 * @return the sum of each value
	 */
	private static Usage add(Usage first, Usage second)
	{
		return new Usage(first.sessions + second.sessions, first.counted + second.counted,
			first.input + second.input, first.cachedInput + second.cachedInput, first.output + second.output);
	}

	/**
	 * Classifies one session against its harness's binding.
	 *
	 * @param binding the harness's xhigh binding
	 * @param record the session's record
	 * @return the session as one started session, counted as an xhigh session, an unclassified session or neither
	 */
	private static XhighCounts classify(TrialProfile binding, SessionUsageRecord record)
	{
		boolean modelDiffers = record.model() != null && !record.model().equals(binding.model());
		boolean effortDiffers = record.effort() != null && !record.effort().equals(binding.effort());
		if (modelDiffers || effortDiffers)
			return new XhighCounts(1, 0, 0);
		if (record.model() == null || record.effort() == null)
			return new XhighCounts(1, 0, 1);
		return new XhighCounts(1, 1, 0);
	}

	/**
	 * Returns the share of the campaign's tokens that a row used.
	 *
	 * @param row the row's usage
	 * @return the row's tokens over the tokens of the counted sessions, or {@link Double#NaN} if no session has counts
	 * @throws NullPointerException if {@code row} is null
	 */
	public double tokenShare(Usage row)
	{
		requireThat(row, "row").isNotNull();
		return (double) row.tokens() / total.tokens();
	}

	/**
	 * Returns the share of the campaign's sessions that a row holds.
	 *
	 * @param row the row's usage
	 * @return the row's sessions over all sessions, or {@link Double#NaN} if there are no sessions
	 * @throws NullPointerException if {@code row} is null
	 */
	public double sessionShare(Usage row)
	{
		requireThat(row, "row").isNotNull();
		return (double) row.sessions() / total.sessions();
	}

	/**
	 * Returns the counts of every role of one harness.
	 *
	 * @param harness the harness
	 * @return the counts, which are all zero if the harness started no session
	 * @throws NullPointerException if {@code harness} is null
	 */
	public XhighCounts xhigh(Harness harness)
	{
		requireThat(harness, "harness").isNotNull();
		XhighCounts sum = new XhighCounts(0, 0, 0);
		for (XhighCounts counts : xhigh.getOrDefault(harness, Map.of()).values())
			sum = sum.plus(counts);
		return sum;
	}

	/**
	 * Renders the profile as text.
	 *
	 * @return the lines, which are only those of the tasks and of the tier merge report if no session started
	 */
	public List<String> render()
	{
		List<String> lines = new ArrayList<>();
		if (total.sessions() == 0)
		{
			lines.addAll(tasks.render());
			lines.addAll(tierMerge.render());
			return lines;
		}
		lines.add("Token usage profile: " + total.counted() + " of " + total.sessions() +
			" sessions reported token counts. A token share is out of the " + total.tokens() +
			" input and output tokens of those " + total.counted() + " sessions, and a session share is out of all " +
			total.sessions() + " sessions.");
		lines.add("Tokens and sessions by stage:");
		for (StageUsage stage : stages)
			lines.add("  " + stage.stage().label() + ": " + describe(stage.usage()));
		lines.add("Tokens and sessions by agent or role within each stage. " + NO_AGENT_NOTE);
		for (StageSubjectUsage row : stageSubjects)
			lines.add("  " + row.stage().label() + ", " + row.subject().label() + ": " + describe(row.usage()));
		lines.add("Tokens and sessions by agent or role across all stages. " + NO_AGENT_NOTE);
		for (SubjectUsage row : subjects)
			lines.add("  " + row.subject().label() + ": " + describe(row.usage()));
		if (!withoutCounts.isEmpty())
		{
			lines.add("Sessions without token counts, which the harness did not report or which had not ended (" +
				withoutCounts.size() + " of " + total.sessions() + "):");
			for (SessionUsageRecord record : withoutCounts)
			{
				String id = record.sessionId();
				if (id == null)
					id = "no session ID";
				lines.add("  " + id + ": " + record.harness().commandName() + ", " + record.stage().label() + ", " +
					Subject.of(record).label());
			}
		}
		if (withoutSessionId > 0)
			lines.add("Sessions without a harness session ID, each counted once: " + withoutSessionId);
		for (Harness harness : new TreeMap<>(bindings).keySet())
		{
			String name = harness.commandName();
			TrialProfile binding = bindings.get(harness);
			lines.add("Sessions on the " + name + " xhigh binding, " + binding.model() + " at " + binding.effort() + ":");
			for (Map.Entry<String, XhighCounts> role : new TreeMap<>(xhigh.getOrDefault(harness, Map.of())).entrySet())
				lines.add("  " + name + " " + role.getKey() + ": " + describe(role.getValue()));
			lines.add("  " + name + " total: " + describe(xhigh(harness)));
		}
		lines.addAll(tasks.render());
		lines.addAll(tierMerge.render());
		return lines;
	}

	/**
	 * Describes the usage of a row.
	 *
	 * @param usage the usage
	 * @return the sessions and tokens, with their shares
	 */
	private String describe(Usage usage)
	{
		String noun = "sessions";
		if (usage.sessions() == 1)
			noun = "session";
		return usage.sessions() + " " + noun + " (" + percent(sessionShare(usage)) + " of sessions, " +
			usage.counted() + " with counts), " + usage.tokens() + " tokens (" + percent(tokenShare(usage)) +
			" of tokens): input " + usage.input() + ", cached input " + usage.cachedInput() + ", output " +
			usage.output();
	}

	/**
	 * Describes the counts of one harness and role.
	 *
	 * @param counts the counts
	 * @return the xhigh sessions, the started sessions that are the denominator, the share and the unclassified
	 *   sessions
	 */
	private static String describe(XhighCounts counts)
	{
		return counts.xhigh() + " xhigh of " + counts.started() + " started (" + percent(counts.share()) + "), " +
			counts.unclassified() + " without model or effort";
	}

	/**
	 * Formats a share.
	 *
	 * @param share the share, or {@link Double#NaN} if it has no denominator
	 * @return the percentage with one decimal, or {@code no share}
	 */
	private static String percent(double share)
	{
		if (Double.isNaN(share))
			return "no share";
		return String.format(Locale.ROOT, "%.1f%%", share * 100);
	}
}
