package com.holdmyspot.cat.common.optimizer.port;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.optimizer.contract.ToolCall;
import com.holdmyspot.cat.common.runner.HarnessCapacity.Hold;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;

/**
 * How a nested session ended.
 * <p>
 * Only {@link Completed} carries evidence. Every other result yields no outcome.
 */
public sealed interface SessionResult
{
	/**
	 * Returns the rate-limit windows that the harness reported during the session.
	 *
	 * @return the windows, empty if the harness reported none
	 */
	List<RateLimitWindow> windows();

	/**
	 * The session ran to the end of its turns, or to its time limit.
	 * <p>
	 * A trial that the time limit cut off in a turn with model output or a running hook is completed with the replies
	 * it gave so far and {@code timedOut} set, because CAT records the time limit as the trial's outcome instead of
	 * retrying the trial. {@code responses} then holds fewer entries than the request had turns.
	 * <p>
	 * <b>Thread Safety:</b> This class is thread-safe.
	 *
	 * @param transcript the retained harness event archive
	 * @param responses each turn's assistant messages in order, ending with its final response
	 * @param effects the directory that holds the session's project effects
	 * @param initialProject a copy of the session's project as it was before the first turn, with the files that the
	 *   request added to the source
	 * @param model the model observed in harness events, or {@code null} if the events did not name one
	 * @param reasoning the reasoning configuration observed in harness events, or {@code null} if the events did not
	 *   name one
	 * @param usage the reported token usage, or {@code null} if the harness did not report it
	 * @param windows the rate-limit windows that the harness reported during the session
	 * @param promptSources the {@code PROMPT_SOURCES} measurement value that the harness was observed loading,
	 *   normalized so that staged paths do not appear in it, or {@code none} if the events showed nothing
	 *   loading
	 * @param toolCalls the root agent's calls in invocation order, with absent commands and exit statuses left null
	 * @param requestedTurns the number of turns requested for the session
	 * @param endedEarly whether the session ended before all requested turns
	 * @param settledAssertions the first completed turn at which each assertion became settled
	 * @param timedOut whether CAT stopped the session at its time limit, which leaves the turn that reached the limit
	 *   without a response
	 */
	record Completed(Path transcript, List<List<String>> responses, Path effects, Path initialProject, String model,
		String reasoning, TokenUsage usage, List<RateLimitWindow> windows, String promptSources, List<ToolCall> toolCalls,
		int requestedTurns, boolean endedEarly, Map<String, Integer> settledAssertions, boolean timedOut)
		implements SessionResult
	{
		/**
		 * Creates a completed result.
		 *
		 * @param transcript the retained harness event archive
		 * @param responses each turn's assistant messages in order, ending with its final response
		 * @param effects the directory that holds the session's project effects
		 * @param initialProject a copy of the session's project as it was before the first turn, with the files that
		 *   the request added to the source
		 * @param model the model observed in harness events, or {@code null} if the events did not name one
		 * @param reasoning the reasoning configuration observed in harness events, or {@code null} if the events did
		 *   not name one
		 * @param usage the reported token usage, or {@code null} if the harness did not report it
		 * @param windows the rate-limit windows that the harness reported during the session
		 * @param promptSources the {@code PROMPT_SOURCES} measurement value that the harness was observed loading
		 * @param toolCalls the root agent's calls in invocation order, with absent commands and exit statuses left null
		 * @param requestedTurns the number of turns requested for the session
		 * @param endedEarly whether the session ended before all requested turns
		 * @param settledAssertions the first completed turn at which each assertion became settled
		 * @param timedOut whether CAT stopped the session at its time limit
		 * @throws NullPointerException if {@code transcript}, {@code responses}, {@code effects},
		 *   {@code initialProject}, {@code windows}, {@code promptSources} or {@code toolCalls} are null, or a response
		 *   list, message or {@code toolCalls} element is null
		 * @throws IllegalArgumentException if {@code promptSources} is blank, or a session that ended early also timed
		 *   out
		 */
		public Completed
		{
			requireThat(transcript, "transcript").isNotNull();
			requireThat(responses, "responses").isNotNull();
			requireThat(effects, "effects").isNotNull();
			requireThat(initialProject, "initialProject").isNotNull();
			requireThat(windows, "windows").isNotNull();
			requireThat(promptSources, "promptSources").isNotBlank();
			responses = responses.stream().map(List::copyOf).toList();
			windows = List.copyOf(windows);
			toolCalls = List.copyOf(toolCalls);
			requireThat(requestedTurns, "requestedTurns").isGreaterThanOrEqualTo(responses.size());
			requireThat(settledAssertions, "settledAssertions").isNotNull();
			settledAssertions = Map.copyOf(settledAssertions);
			if (endedEarly && requestedTurns == responses.size())
				throw new IllegalArgumentException("An early end must leave at least one turn not run");
			if (endedEarly && timedOut)
				throw new IllegalArgumentException("A session that ended early did not reach its time limit");
		}

		/**
		 * Creates a completed result that did not reach its time limit.
		 *
		 * @param transcript the retained harness event archive
		 * @param responses each turn's assistant messages in order, ending with its final response
		 * @param effects the directory that holds the session's project effects
		 * @param initialProject a copy of the session's project as it was before the first turn, with the files that
		 *   the request added to the source
		 * @param model the model observed in harness events, or {@code null} if the events did not name one
		 * @param reasoning the reasoning configuration observed in harness events, or {@code null} if the events did
		 *   not name one
		 * @param usage the reported token usage, or {@code null} if the harness did not report it
		 * @param windows the rate-limit windows that the harness reported during the session
		 * @param promptSources the {@code PROMPT_SOURCES} measurement value that the harness was observed loading
		 * @param toolCalls the root agent's calls in invocation order, with absent commands and exit statuses left null
		 * @param requestedTurns the number of turns requested for the session
		 * @param endedEarly whether the session ended before all requested turns
		 * @param settledAssertions the first completed turn at which each assertion became settled
		 */
		public Completed(Path transcript, List<List<String>> responses, Path effects, Path initialProject, String model,
			String reasoning, TokenUsage usage, List<RateLimitWindow> windows, String promptSources, List<ToolCall> toolCalls,
			int requestedTurns, boolean endedEarly, Map<String, Integer> settledAssertions)
		{
			this(transcript, responses, effects, initialProject, model, reasoning, usage, windows, promptSources, toolCalls,
				requestedTurns, endedEarly, settledAssertions, false);
		}

		/**
		 * Creates a completed result without early-end metadata.
		 *
		 * @param transcript the retained harness event archive
		 * @param responses each turn's assistant messages in order, ending with its final response
		 * @param effects the directory that holds the session's project effects
		 * @param initialProject a copy of the session's project as it was before the first turn
		 * @param model the model observed in harness events, or {@code null} if the events did not name one
		 * @param reasoning the reasoning configuration observed in harness events, or {@code null} if not reported
		 * @param usage the reported token usage, or {@code null} if the harness did not report it
		 * @param windows the rate-limit windows reported during the session
		 * @param promptSources the normalized prompt-source measurement
		 * @param toolCalls the root agent's calls in invocation order
		 */
		public Completed(Path transcript, List<List<String>> responses, Path effects, Path initialProject, String model,
			String reasoning, TokenUsage usage, List<RateLimitWindow> windows, String promptSources, List<ToolCall> toolCalls)
		{
			this(transcript, responses, effects, initialProject, model, reasoning, usage, windows, promptSources, toolCalls,
				responses.size(), false, Map.of());
		}

		/**
		 * Returns the turn numbers that the session did not run.
		 *
		 * @return the unrun turn numbers, in order
		 */
		public List<Integer> turnsNotRun()
		{
			return java.util.stream.IntStream.rangeClosed(responses.size() + 1, requestedTurns).boxed().toList();
		}
	}

	/**
	 * The session stopped because CAT interrupted it.
	 * <p>
	 * <b>Thread Safety:</b> This class is thread-safe.
	 *
	 * @param windows the rate-limit windows that the harness reported during the session
	 */
	record Interrupted(List<RateLimitWindow> windows) implements SessionResult
	{
		/**
		 * Creates an interrupted result.
		 *
		 * @param windows the rate-limit windows that the harness reported during the session
		 * @throws NullPointerException if {@code windows} is null
		 */
		public Interrupted
		{
			requireThat(windows, "windows").isNotNull();
			windows = List.copyOf(windows);
		}
	}

	/**
	 * The provider rejected the session because of a rate limit.
	 * <p>
	 * <b>Thread Safety:</b> This class is thread-safe.
	 *
	 * @param hold the harness's shared hold after the session recorded the rejection
	 * @param windows the rate-limit windows that the harness reported during the session
	 */
	record RateLimited(Hold hold, List<RateLimitWindow> windows) implements SessionResult
	{
		/**
		 * Creates a rate-limited result.
		 *
		 * @param hold the harness's shared hold after the session recorded the rejection
		 * @param windows the rate-limit windows that the harness reported during the session
		 * @throws NullPointerException if any argument is null
		 */
		public RateLimited
		{
			requireThat(hold, "hold").isNotNull();
			requireThat(windows, "windows").isNotNull();
			windows = List.copyOf(windows);
		}
	}

	/**
	 * The provider refused the session's request with HTTP status 403.
	 * <p>
	 * <b>Thread Safety:</b> This class is thread-safe.
	 *
	 * @param hold the harness's shared hold after the session recorded the refusal
	 * @param afterLongestHold {@code true} if the refusal followed the end of a hold of the longest length
	 * @param windows the rate-limit windows that the harness reported during the session
	 */
	record Refused(Hold hold, boolean afterLongestHold, List<RateLimitWindow> windows) implements SessionResult
	{
		/**
		 * Creates a refused result.
		 *
		 * @param hold the harness's shared hold after the session recorded the refusal
		 * @param afterLongestHold {@code true} if the refusal followed the end of a hold of the longest length
		 * @param windows the rate-limit windows that the harness reported during the session
		 * @throws NullPointerException if {@code hold} or {@code windows} are null
		 */
		public Refused
		{
			requireThat(hold, "hold").isNotNull();
			requireThat(windows, "windows").isNotNull();
			windows = List.copyOf(windows);
		}
	}

	/**
	 * No session started because it was refused: no request server serves the host session, or the request server or
	 * the child's runner refused the session. Every later session is refused the same way until the user
	 * acts on the reason, so the session is not retried.
	 * <p>
	 * <b>Thread Safety:</b> This class is thread-safe.
	 *
	 * @param reason why no session started and how the user fixes it, as the refusal states it
	 * @param windows the rate-limit windows that the harness reported during the session
	 */
	record LaunchRefused(String reason, List<RateLimitWindow> windows) implements SessionResult
	{
		/**
		 * Creates a launch-refused result.
		 *
		 * @param reason why no session started and how the user fixes it, as the refusal states it
		 * @param windows the rate-limit windows that the harness reported during the session
		 * @throws NullPointerException if any argument is null
		 * @throws IllegalArgumentException if {@code reason} is blank
		 */
		public LaunchRefused
		{
			requireThat(reason, "reason").isNotBlank();
			requireThat(windows, "windows").isNotNull();
			windows = List.copyOf(windows);
		}
	}

	/**
	 * The session ended without replying to every turn for a reason other than an interrupt, rate limit or refusal.
	 * <p>
	 * <b>Thread Safety:</b> This class is thread-safe.
	 *
	 * @param reason what went wrong, for the infrastructure-failure record
	 * @param windows the rate-limit windows that the harness reported during the session
	 */
	record Failed(String reason, List<RateLimitWindow> windows) implements SessionResult
	{
		/**
		 * Creates a failed result.
		 *
		 * @param reason what went wrong, for the infrastructure-failure record
		 * @param windows the rate-limit windows that the harness reported during the session
		 * @throws NullPointerException if any argument is null
		 * @throws IllegalArgumentException if {@code reason} is blank
		 */
		public Failed
		{
			requireThat(reason, "reason").isNotBlank();
			requireThat(windows, "windows").isNotNull();
			windows = List.copyOf(windows);
		}
	}
}
