package com.holdmyspot.cat.common.optimizer.measurement.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.optimizer.port.RateLimitWindow;
import com.holdmyspot.cat.common.optimizer.port.TokenUsage;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

/**
 * What a session cost and how it ended.
 *
 * @param startedAt      when the driver started the session
 * @param durationNanos  the time from the start to the result, on the monotonic clock
 * @param outcome        how the session ended
 * @param correctionTurn {@code true} if CAT sent the session a correction turn
 * @param refusal        CAT's refusal of the final answer or the reason that the session did not complete; empty
 *                       if CAT accepted the answer
 * @param trialCount     the number of trials in the final answer, or 0 if the answer holds no list of trials
 * @param answerBytes    the size of the final answer in UTF-8
 * @param usage          the tokens that the harness reported, or empty if it reported none
 * @param model          the model that the harness reported, or empty if it reported none
 * @param windows        the rate-limit windows that the harness reported
 */
public record SessionMeasure(Instant startedAt, long durationNanos, SessionOutcome outcome, boolean correctionTurn,
	String refusal, int trialCount, long answerBytes, Optional<TokenUsage> usage, String model,
	List<RateLimitWindow> windows)
{
	/**
	 * Creates a measure.
	 *
	 * @param startedAt      when the driver started the session
	 * @param durationNanos  the time from the start to the result
	 * @param outcome        how the session ended
	 * @param correctionTurn {@code true} if CAT sent the session a correction turn
	 * @param refusal        CAT's refusal, or the reason that the session did not complete
	 * @param trialCount     the number of trials in the final answer
	 * @param answerBytes    the size of the final answer in UTF-8
	 * @param usage          the tokens that the harness reported
	 * @param model          the model that the harness reported
	 * @param windows        the rate-limit windows that the harness reported
	 * @throws NullPointerException     if an argument is null
	 * @throws IllegalArgumentException if a count or the duration is negative
	 */
	public SessionMeasure
	{
		requireThat(startedAt, "startedAt").isNotNull();
		requireThat(durationNanos, "durationNanos").isNotNegative();
		requireThat(outcome, "outcome").isNotNull();
		requireThat(refusal, "refusal").isNotNull();
		requireThat(trialCount, "trialCount").isNotNegative();
		requireThat(answerBytes, "answerBytes").isNotNegative();
		requireThat(usage, "usage").isNotNull();
		requireThat(model, "model").isNotNull();
		requireThat(windows, "windows").isNotNull();
		windows = List.copyOf(windows);
	}
}
