package com.holdmyspot.cat.common.optimizer.campaign;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.optimizer.port.RequestUsage;
import com.holdmyspot.cat.common.optimizer.port.TokenUsage;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * What the driver recorded about one nested session that it started. The driver writes the record when the session
 * starts, without what the session went on to do, and writes it again when the session ends or is interrupted with
 * what it observed: the token counts, the model requests, the first action and the number of tool calls.
 * <p>
 * A record that comes from evidence that the driver did not write, such as a benchmark's retained sessions, can lack
 * the role, the harness session ID, the model or the effort.
 * <p>
 * A trial session works on one task, which is the trial that it runs. A retry of the trial and a session that resumes
 * it work on the same task, so their records name the same trial. A session of any other role, such as an evaluator
 * or an author, names no task.
 * <p>
 * <b>Thread Safety:</b> This class is thread-safe.
 *
 * @param harness          the harness that ran the session
 * @param stage            the stage that was running when the session started
 * @param role             the label of the session's role, such as {@code evaluator}, or {@code null} if the record
 *                         carries no label
 * @param agent            the session's agent, or {@code null} if its role has none
 * @param sessionId        the harness's own ID of the session, or {@code null} if the harness reported none
 * @param model            the model that the session ran under, or {@code null} if the record does not show it
 * @param effort           the reasoning effort that the session ran under, or {@code null} if the record does not show
 *                         it
 * @param usage            the token counts that the harness reported for the session, or {@code null} if the session
 *                         has not ended or its harness reports no counts
 * @param task             the trial that the session ran, or {@code null} if the session is not a trial session or the
 *                         record does not show its trial
 * @param firstAction      the first thing that the session did: the name of the tool that its first root tool call ran,
 *                         or {@link #ANSWER} if it answered without calling a tool; {@code null} if the session has not
 *                         ended or its result does not show what it did
 * @param requests         the model requests whose token counts the harness reported, each once, in the order in which
 *                         the harness first reported them. A harness can report the session's counts without reporting
 *                         every request, so the requests can add up to less than {@code usage}.
 * @param subagentRequests the model requests that the harness recorded for the session's subagents apart from the
 *                         events that it reported while the session ran, so {@code requests} can lack them; a request
 *                         can appear in both
 * @param toolCalls        the number of tool calls that the session's root agent and subagents made, each call once, or
 *                         {@code null} if the session has not ended, its result does not show what it did or its
 *                         harness handle cannot tell the number. A session that answered without a tool call has none,
 *                         which is not the same as not knowing.
 * @param observedModel    the model that the harness reported the session ran on, which can be the concrete model that
 *                         {@code model}, an alias, resolved to, or {@code null} if the session has not ended or the
 *                         harness reported none
 * @param observedEffort   the reasoning effort that the harness reported the session ran on, or {@code null} if the
 *                         session has not ended or the harness reported none
 */
public record SessionUsageRecord(Harness harness, OptimizationStage stage, String role, String agent,
	String sessionId, String model, String effort, TokenUsage usage, TrialKey task, String firstAction,
	List<RequestUsage> requests, List<RequestUsage> subagentRequests, Integer toolCalls, String observedModel,
	String observedEffort)
{
	/**
	 * The first action of a session that answered without calling a tool.
	 */
	public static final String ANSWER = "answer";

	/**
	 * Creates a record.
	 *
	 * @param harness          the harness that ran the session
	 * @param stage            the stage that was running when the session started
	 * @param role             the label of the session's role, or {@code null} if the record carries none
	 * @param agent            the session's agent, or {@code null} if its role has none
	 * @param sessionId        the harness's own ID of the session, or {@code null} if the harness reported none
	 * @param model            the model that the session ran under, or {@code null} if the record does not show it
	 * @param effort           the reasoning effort that the session ran under, or {@code null} if the record does not
	 *                         show it
	 * @param usage            the token counts that the harness reported, or {@code null} if there are none
	 * @param task             the trial that the session ran, or {@code null} if the record names none
	 * @param firstAction      the first thing that the session did, or {@code null} if the record does not show it
	 * @param requests         the model requests whose token counts the harness reported
	 * @param subagentRequests the model requests that the harness recorded for the session's subagents
	 * @param toolCalls        the number of tool calls that the session's root agent and subagents made, or {@code null}
	 *                         if the record does not show it
	 * @param observedModel    the model that the harness reported the session ran on, or {@code null} if the record does
	 *                         not show it
	 * @param observedEffort   the reasoning effort that the harness reported the session ran on, or {@code null} if the
	 *                         record does not show it
	 * @throws NullPointerException     if {@code harness}, {@code stage}, {@code requests} or {@code subagentRequests}
	 *                                  are null, or {@code requests} or {@code subagentRequests} contain null
	 * @throws IllegalArgumentException if {@code role}, {@code agent}, {@code sessionId}, {@code model}, {@code effort},
	 *                                  {@code firstAction}, {@code observedModel} or {@code observedEffort} is blank, or
	 *                                  {@code toolCalls} is negative
	 */
	public SessionUsageRecord
	{
		requireThat(harness, "harness").isNotNull();
		requireThat(stage, "stage").isNotNull();
		if (role != null)
			requireThat(role, "role").isNotBlank();
		if (agent != null)
			requireThat(agent, "agent").isNotBlank();
		if (sessionId != null)
			requireThat(sessionId, "sessionId").isNotBlank();
		if (model != null)
			requireThat(model, "model").isNotBlank();
		if (effort != null)
			requireThat(effort, "effort").isNotBlank();
		if (firstAction != null)
			requireThat(firstAction, "firstAction").isNotBlank();
		requireThat(requests, "requests").isNotNull();
		requireThat(subagentRequests, "subagentRequests").isNotNull();
		if (toolCalls != null)
			requireThat(toolCalls, "toolCalls").isNotNegative();
		if (observedModel != null)
			requireThat(observedModel, "observedModel").isNotBlank();
		if (observedEffort != null)
			requireThat(observedEffort, "observedEffort").isNotBlank();
		requests = List.copyOf(requests);
		subagentRequests = List.copyOf(subagentRequests);
	}

	/**
	 * Creates a record that does not show which model its session ran on.
	 *
	 * @param harness     the harness that ran the session
	 * @param stage       the stage that was running when the session started
	 * @param role        the label of the session's role, or {@code null} if the record carries none
	 * @param agent       the session's agent, or {@code null} if its role has none
	 * @param sessionId   the harness's own ID of the session, or {@code null} if the harness reported none
	 * @param model       the model that the session ran under, or {@code null} if the record does not show it
	 * @param effort      the reasoning effort that the session ran under, or {@code null} if the record does not show it
	 * @param usage       the token counts that the harness reported, or {@code null} if there are none
	 * @param task        the trial that the session ran, or {@code null} if the record names none
	 * @param firstAction the first thing that the session did, or {@code null} if the record does not show it
	 * @param requests    the model requests whose token counts the harness reported
	 * @param toolCalls   the number of tool calls that the session's root agent and subagents made, or {@code null} if
	 *                    the record does not show it
	 * @throws NullPointerException     if {@code harness}, {@code stage} or {@code requests} are null, or
	 *                                  {@code requests} contains null
	 * @throws IllegalArgumentException if {@code role}, {@code agent}, {@code sessionId}, {@code model}, {@code effort}
	 *                                  or {@code firstAction} is blank, or {@code toolCalls} is negative
	 */
	public SessionUsageRecord(Harness harness, OptimizationStage stage, String role, String agent, String sessionId,
		String model, String effort, TokenUsage usage, TrialKey task, String firstAction,
		List<RequestUsage> requests, Integer toolCalls)
	{
		this(harness, stage, role, agent, sessionId, model, effort, usage, task, firstAction, requests, List.of(),
			toolCalls, null, null);
	}

	/**
	 * Creates a record that does not show how many tool calls its session made.
	 *
	 * @param harness     the harness that ran the session
	 * @param stage       the stage that was running when the session started
	 * @param role        the label of the session's role, or {@code null} if the record carries none
	 * @param agent       the session's agent, or {@code null} if its role has none
	 * @param sessionId   the harness's own ID of the session, or {@code null} if the harness reported none
	 * @param model       the model that the session ran under, or {@code null} if the record does not show it
	 * @param effort      the reasoning effort that the session ran under, or {@code null} if the record does not show it
	 * @param usage       the token counts that the harness reported, or {@code null} if there are none
	 * @param task        the trial that the session ran, or {@code null} if the record names none
	 * @param firstAction the first thing that the session did, or {@code null} if the record does not show it
	 * @param requests    the model requests whose token counts the harness reported
	 * @throws NullPointerException     if {@code harness}, {@code stage} or {@code requests} are null, or
	 *                                  {@code requests} contains null
	 * @throws IllegalArgumentException if {@code role}, {@code agent}, {@code sessionId}, {@code model}, {@code effort}
	 *                                  or {@code firstAction} is blank
	 */
	public SessionUsageRecord(Harness harness, OptimizationStage stage, String role, String agent, String sessionId,
		String model, String effort, TokenUsage usage, TrialKey task, String firstAction, List<RequestUsage> requests)
	{
		this(harness, stage, role, agent, sessionId, model, effort, usage, task, firstAction, requests, List.of(),
			null, null, null);
	}

	/**
	 * Creates a record that names no task, first action or model request.
	 *
	 * @param harness   the harness that ran the session
	 * @param stage     the stage that was running when the session started
	 * @param role      the label of the session's role, or {@code null} if the record carries none
	 * @param agent     the session's agent, or {@code null} if its role has none
	 * @param sessionId the harness's own ID of the session, or {@code null} if the harness reported none
	 * @param model     the model that the session ran under, or {@code null} if the record does not show it
	 * @param effort    the reasoning effort that the session ran under, or {@code null} if the record does not show it
	 * @param usage     the token counts that the harness reported, or {@code null} if there are none
	 * @throws NullPointerException     if {@code harness} or {@code stage} are null
	 * @throws IllegalArgumentException if {@code role}, {@code agent}, {@code sessionId}, {@code model} or {@code effort}
	 *                                  is blank
	 */
	public SessionUsageRecord(Harness harness, OptimizationStage stage, String role, String agent, String sessionId,
		String model, String effort, TokenUsage usage)
	{
		this(harness, stage, role, agent, sessionId, model, effort, usage, null, null, List.of(), List.of(), null, null,
			null);
	}

	/**
	 * Returns this record with token counts.
	 *
	 * @param counts the counts that the harness reported, or {@code null} if it reported none
	 * @return a copy of this record that holds {@code counts}
	 */
	public SessionUsageRecord withUsage(TokenUsage counts)
	{
		return new SessionUsageRecord(harness, stage, role, agent, sessionId, model, effort, counts, task, firstAction,
			requests, subagentRequests, toolCalls, observedModel, observedEffort);
	}

	/**
	 * Returns this record with a harness session ID.
	 *
	 * @param id the harness's own ID of the session
	 * @return a copy of this record that holds {@code id}
	 * @throws NullPointerException     if {@code id} is null
	 * @throws IllegalArgumentException if {@code id} is blank
	 */
	public SessionUsageRecord withSessionId(String id)
	{
		requireThat(id, "id").isNotBlank();
		return new SessionUsageRecord(harness, stage, role, agent, id, model, effort, usage, task, firstAction,
			requests, subagentRequests, toolCalls, observedModel, observedEffort);
	}

	/**
	 * Returns this record with the trial that its session ran.
	 *
	 * @param trial the trial
	 * @return a copy of this record that names {@code trial} as its task
	 * @throws NullPointerException if {@code trial} is null
	 */
	public SessionUsageRecord withTask(TrialKey trial)
	{
		requireThat(trial, "trial").isNotNull();
		return new SessionUsageRecord(harness, stage, role, agent, sessionId, model, effort, usage, trial, firstAction,
			requests, subagentRequests, toolCalls, observedModel, observedEffort);
	}

	/**
	 * Returns this record with what its session was observed to do.
	 *
	 * @param action   the first thing that the session did, or {@code null} if its result does not show it
	 * @param reported the model requests whose token counts the harness reported
	 * @return a copy of this record that holds {@code action} and {@code reported}
	 * @throws NullPointerException     if {@code reported} is null or contains null
	 * @throws IllegalArgumentException if {@code action} is blank
	 */
	public SessionUsageRecord withObserved(String action, List<RequestUsage> reported)
	{
		return new SessionUsageRecord(harness, stage, role, agent, sessionId, model, effort, usage, task, action,
			reported, subagentRequests, toolCalls, observedModel, observedEffort);
	}

	/**
	 * Returns this record with the model requests that the harness recorded for its session's subagents.
	 *
	 * @param recorded the requests
	 * @return a copy of this record that holds {@code recorded} as its subagent requests
	 * @throws NullPointerException if {@code recorded} is null or contains null
	 */
	public SessionUsageRecord withSubagentRequests(List<RequestUsage> recorded)
	{
		return new SessionUsageRecord(harness, stage, role, agent, sessionId, model, effort, usage, task, firstAction,
			requests, recorded, toolCalls, observedModel, observedEffort);
	}

	/**
	 * Returns this record with the number of tool calls that its session made.
	 *
	 * @param count the number of tool calls that the session's root agent and subagents made
	 * @return a copy of this record that holds {@code count}
	 * @throws IllegalArgumentException if {@code count} is negative
	 */
	public SessionUsageRecord withToolCalls(int count)
	{
		return new SessionUsageRecord(harness, stage, role, agent, sessionId, model, effort, usage, task, firstAction,
			requests, subagentRequests, count, observedModel, observedEffort);
	}

	/**
	 * Returns this record with the model and effort that the harness reported for its session.
	 *
	 * @param reportedModel  the model that the session ran on, or {@code null} if the harness reported none
	 * @param reportedEffort the reasoning effort that the session ran on, or {@code null} if the harness reported none
	 * @return a copy of this record that holds {@code reportedModel} and {@code reportedEffort}
	 * @throws IllegalArgumentException if {@code reportedModel} or {@code reportedEffort} are blank
	 */
	public SessionUsageRecord withObservedModel(String reportedModel, String reportedEffort)
	{
		return new SessionUsageRecord(harness, stage, role, agent, sessionId, model, effort, usage, task, firstAction,
			requests, subagentRequests, toolCalls, reportedModel, reportedEffort);
	}

	/**
	 * Returns this record with each value that it lacks taken from another record of the same session. The other
	 * record is the later write, and a session that two phases ran in, such as a contract author that a correction turn
	 * resumed or a trial that resumed after an interruption, reports cumulative counts, so the other record's counts
	 * replace this record's. The session's model requests are those of both records, each once: a request that both
	 * records report takes the other's counts, and the subagents' requests are combined the same way. The tool call
	 * count is cumulative in the same way, so the other record's count, if it has one, replaces this record's, and a
	 * record that shows none keeps the earlier count.
	 *
	 * @param other the later record of the session
	 * @return a record that holds this record's values and, where this record has none, the other's, except that the
	 *   other's counts and tool call count, if it has any, are the record's, and that its requests and subagent requests
	 *   are those of both records
	 * @throws NullPointerException if {@code other} is null
	 */
	SessionUsageRecord merge(SessionUsageRecord other)
	{
		requireThat(other, "other").isNotNull();
		return new SessionUsageRecord(harness, stage, first(role, other.role), first(agent, other.agent),
			sessionId, first(model, other.model), first(effort, other.effort), first(other.usage, usage),
			first(task, other.task), first(firstAction, other.firstAction), union(requests, other.requests),
			union(subagentRequests, other.subagentRequests), first(other.toolCalls, toolCalls),
			first(other.observedModel, observedModel), first(other.observedEffort, observedEffort));
	}

	/**
	 * Returns the requests of two records of one session, each request once.
	 *
	 * @param earlier the requests of the earlier record
	 * @param later   the requests of the later record
	 * @return the requests in the order in which they were first reported, where a request that both records report
	 *   takes the later record's counts
	 */
	private static List<RequestUsage> union(List<RequestUsage> earlier, List<RequestUsage> later)
	{
		Map<String, RequestUsage> byId = new LinkedHashMap<>();
		for (RequestUsage request : earlier)
			byId.put(request.id(), request);
		for (RequestUsage request : later)
			byId.put(request.id(), request);
		return new ArrayList<>(byId.values());
	}

	/**
	 * Returns the first value that is not null.
	 *
	 * @param <T> the type of the values
	 * @param first the preferred value
	 * @param second the value to use if {@code first} is null
	 * @return {@code first}, or {@code second} if {@code first} is null
	 */
	private static <T> T first(T first, T second)
	{
		if (first != null)
			return first;
		return second;
	}
}
