package com.holdmyspot.cat.common.optimizer.execution;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.optimizer.campaign.SessionUsageRecord;
import com.holdmyspot.cat.common.optimizer.port.RequestUsage;
import com.holdmyspot.cat.common.optimizer.port.SessionHandle;
import com.holdmyspot.cat.common.optimizer.port.SessionResult;
import com.holdmyspot.cat.common.optimizer.port.TokenUsage;
import com.holdmyspot.cat.common.optimizer.store.CampaignStore;
import java.io.IOException;
import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Writes a campaign's session usage records for the nested sessions that its driver starts. A session's record is
 * written when the harness names the session, which is before the session produces output, and completed when the
 * session ends or is interrupted with what was observed: the session's token counts, the model requests whose own
 * counts the harness reported, those that it recorded for the session's subagents apart from its events, the session's
 * first action, the number of tool calls of its root agent and subagents and the model and effort that the harness
 * reported for it. What was not observed stays absent from the record. The two writes carry the same harness session
 * ID, so the session counts once.
 * <p>
 * The writes happen on the session's own threads, where an exception would vanish. The recorder keeps the first
 * failure instead, and {@link #check()} reports it on the driver's thread.
 */
public final class SessionUsageRecorder
{
	private final CampaignStore store;
	private final String campaignId;
	private final AtomicReference<Exception> failure = new AtomicReference<>();

	/**
	 * Creates a recorder.
	 *
	 * @param store the store that holds the records
	 * @param campaignId the identifier of the campaign that owns the sessions
	 * @throws NullPointerException if any argument is null
	 * @throws IllegalArgumentException if {@code campaignId} is blank
	 */
	public SessionUsageRecorder(CampaignStore store, String campaignId)
	{
		requireThat(store, "store").isNotNull();
		requireThat(campaignId, "campaignId").isNotBlank();
		this.store = store;
		this.campaignId = campaignId;
	}

	/**
	 * Starts recording a session that has started.
	 *
	 * @param handle the session
	 * @param template the record of the session without its harness session ID and token counts
	 * @throws NullPointerException if any argument is null
	 */
	public void track(SessionHandle handle, SessionUsageRecord template)
	{
		requireThat(handle, "handle").isNotNull();
		requireThat(template, "template").isNotNull();
		handle.sessionId().whenComplete((id, _) ->
		{
			if (id != null && id.isPresent())
				write(template.withSessionId(id.get()));
		});
		handle.completion().whenComplete((result, _) -> end(handle, template, result));
	}

	/**
	 * Completes the record of a session that ended.
	 *
	 * @param handle the session
	 * @param template the record of the session without its harness session ID and token counts
	 * @param result how the session ended, or {@code null} if its result could not be read
	 */
	private void end(SessionHandle handle, SessionUsageRecord template, SessionResult result)
	{
		Optional<String> id = handle.sessionId().toCompletableFuture().getNow(Optional.empty());
		TokenUsage usage = null;
		String firstAction = null;
		Integer toolCalls = null;
		String observedModel = null;
		String observedEffort = null;
		if (result instanceof SessionResult.Completed completed)
		{
			usage = completed.usage();
			observedModel = completed.model();
			observedEffort = completed.reasoning();
			firstAction = firstAction(completed);
			// The same evidence that names the first action shows that the result describes what the session did
			OptionalInt counted = handle.toolCallCount();
			if (firstAction != null && counted.isPresent())
				toolCalls = counted.getAsInt();
		}
		if (usage == null)
			usage = handle.usage().orElse(null);
		List<RequestUsage> requests = handle.requests();
		List<RequestUsage> subagentRequests = handle.subagentRequests();
		SessionUsageRecord ended = template.withUsage(usage).withObserved(firstAction, requests).
			withSubagentRequests(subagentRequests);
		if (toolCalls != null)
			ended = ended.withToolCalls(toolCalls);
		ended = ended.withObservedModel(observedModel, observedEffort);
		if (id.isPresent())
		{
			// The record written when the session started already says everything but what was observed
			boolean observedSomething = usage != null || firstAction != null || !requests.isEmpty() ||
				!subagentRequests.isEmpty() || observedModel != null;
			if (observedSomething)
				write(ended.withSessionId(id.get()));
			return;
		}
		write(ended);
	}

	/**
	 * Returns the first thing that a completed session did.
	 *
	 * @param completed the session's result
	 * @return the name of the tool that the root agent's first tool call ran, {@link SessionUsageRecord#ANSWER} if the
	 *   session answered without calling a tool, or {@code null} if the result shows neither
	 */
	private static String firstAction(SessionResult.Completed completed)
	{
		if (!completed.toolCalls().isEmpty())
			return completed.toolCalls().getFirst().tool();
		for (List<String> turn : completed.responses())
		{
			if (!turn.isEmpty())
				return SessionUsageRecord.ANSWER;
		}
		return null;
	}

	/**
	 * Appends a record, keeping the first failure.
	 *
	 * @param record the record
	 */
	private void write(SessionUsageRecord record)
	{
		try
		{
			synchronized (this)
			{
				store.appendSessionUsage(campaignId, record);
			}
		}
		catch (IOException | RuntimeException e)
		{
			failure.compareAndSet(null, e);
		}
	}

	/**
	 * Reports a failure to write a record, once.
	 *
	 * @throws IOException if a record could not be written since the last check
	 */
	public void check() throws IOException
	{
		Exception cause = failure.getAndSet(null);
		if (cause == null)
			return;
		if (cause instanceof IOException e)
			throw e;
		throw new IOException("A session usage record could not be written", cause);
	}
}
