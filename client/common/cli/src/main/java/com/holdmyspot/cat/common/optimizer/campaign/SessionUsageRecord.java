package com.holdmyspot.cat.common.optimizer.campaign;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.optimizer.port.TokenUsage;

/**
 * What the driver recorded about one nested session that it started. The driver writes the record when the session
 * starts, without token counts, and writes it again with the counts when the session ends or is interrupted.
 * <p>
 * A record that comes from evidence that the driver did not write, such as a benchmark's retained sessions, can lack
 * the role, the harness session ID, the model or the effort.
 * <p>
 * <b>Thread Safety:</b> This class is thread-safe.
 *
 * @param harness the harness that ran the session
 * @param stage the stage that was running when the session started
 * @param role the label of the session's role, such as {@code evaluator}, or {@code null} if the record carries no
 *   label
 * @param agent the session's agent, or {@code null} if its role has none
 * @param sessionId the harness's own ID of the session, or {@code null} if the harness reported none
 * @param model the model that the session ran under, or {@code null} if the record does not show it
 * @param effort the reasoning effort that the session ran under, or {@code null} if the record does not show it
 * @param usage the token counts that the harness reported for the session, or {@code null} if the session has not
 *   ended or its harness reports no counts
 */
public record SessionUsageRecord(Harness harness, OptimizationStage stage, String role, String agent,
	String sessionId, String model, String effort, TokenUsage usage)
{
	/**
	 * Creates a record.
	 *
	 * @param harness the harness that ran the session
	 * @param stage the stage that was running when the session started
	 * @param role the label of the session's role, or {@code null} if the record carries none
	 * @param agent the session's agent, or {@code null} if its role has none
	 * @param sessionId the harness's own ID of the session, or {@code null} if the harness reported none
	 * @param model the model that the session ran under, or {@code null} if the record does not show it
	 * @param effort the reasoning effort that the session ran under, or {@code null} if the record does not show it
	 * @param usage the token counts that the harness reported, or {@code null} if there are none
	 * @throws NullPointerException if {@code harness} or {@code stage} are null
	 * @throws IllegalArgumentException if {@code role}, {@code agent}, {@code sessionId}, {@code model} or
	 *   {@code effort} is blank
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
	}

	/**
	 * Returns this record with token counts.
	 *
	 * @param counts the counts that the harness reported, or {@code null} if it reported none
	 * @return a copy of this record that holds {@code counts}
	 */
	public SessionUsageRecord withUsage(TokenUsage counts)
	{
		return new SessionUsageRecord(harness, stage, role, agent, sessionId, model, effort, counts);
	}

	/**
	 * Returns this record with each value that it lacks taken from another record of the same session. The other
	 * record is the later write, and a session that two phases ran in, such as a contract author that a correction turn
	 * resumed, reports cumulative counts, so the other record's counts replace this record's.
	 *
	 * @param other the later record of the session
	 * @return a record that holds this record's values and, where this record has none, the other's, except that the
	 *   other's counts, if it has any, are the record's counts
	 * @throws NullPointerException if {@code other} is null
	 */
	SessionUsageRecord merge(SessionUsageRecord other)
	{
		requireThat(other, "other").isNotNull();
		return new SessionUsageRecord(harness, stage, first(role, other.role), first(agent, other.agent),
			sessionId, first(model, other.model), first(effort, other.effort), first(other.usage, usage));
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
