package com.holdmyspot.cat.common.optimizer.port;

import java.io.IOException;
import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;

/**
 * A nested session that has started.
 */
public interface SessionHandle
{
	/**
	 * Returns the session's result once it ends.
	 *
	 * @return a stage that completes with the result, or exceptionally with an {@link IOException} if the result
	 *   cannot be read
	 */
	CompletionStage<SessionResult> completion();

	/**
	 * Asks the session to stop. The completion then reports {@link SessionResult.Interrupted} unless the session
	 * had already ended. Interrupting a session that has ended does nothing.
	 *
	 * @throws IOException if the request cannot be delivered
	 */
	void interrupt() throws IOException;

	/**
	 * Returns the harness's own ID of the session once the harness reports it, which is before the session produces
	 * output. A handle whose harness gives the session no ID of its own answers that the session has none.
	 *
	 * @return a stage that completes with the ID as soon as the harness reports it, or with an empty value when the
	 *   session ends or the handle knows it never will
	 */
	default CompletionStage<Optional<String>> sessionId()
	{
		return CompletableFuture.completedFuture(Optional.empty());
	}

	/**
	 * Returns the token counts that the harness has reported for the session so far, which the driver reads after an
	 * interruption, because {@link SessionResult.Interrupted} carries none.
	 *
	 * @return the cumulative counts, or empty if the harness has reported none
	 */
	default Optional<TokenUsage> usage()
	{
		return Optional.empty();
	}

	/**
	 * Returns the model requests whose token counts the harness has reported for the session so far. A harness can
	 * report the session's counts without reporting every request, so the requests can add up to less than
	 * {@link #usage()}.
	 *
	 * @return each request once, in the order in which the harness first reported them; empty if the harness has
	 *   reported none
	 */
	default List<RequestUsage> requests()
	{
		return List.of();
	}

	/**
	 * Returns the model requests that the harness records for the session's subagents apart from the events that it
	 * reports while the session runs, so {@link #requests()} can lack them. A request can appear in both.
	 *
	 * @return each of those requests once; empty if the session has not ended, or the handle cannot tell or cannot read
	 *   the harness's records
	 */
	default List<RequestUsage> subagentRequests()
	{
		return List.of();
	}

	/**
	 * Returns the number of tool calls that the session's root agent and subagents have made so far, as far as the
	 * harness's events report them, each call once. The number of a resumed session includes the calls of its earlier
	 * turns.
	 *
	 * @return the number, or empty if the handle cannot tell
	 */
	default OptionalInt toolCallCount()
	{
		return OptionalInt.empty();
	}
}
