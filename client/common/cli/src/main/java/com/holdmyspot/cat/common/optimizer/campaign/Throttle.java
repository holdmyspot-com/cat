package com.holdmyspot.cat.common.optimizer.campaign;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.optimizer.port.RateLimitWindow;

import java.time.Instant;
import java.util.List;

/**
 * The response to the rate limits that the harness reports.
 * <p>
 * Utilization is the fraction of a reported rate-limit allowance consumed. At {@value #FREEZE_UTILIZATION} or more
 * of any allowance, the limit on simultaneous candidate trials stops growing, even when an allowance is exhausted: the
 * harness may draw on several accounts, so only a rejection shows that it cannot start another session. The limit
 * stops at the largest window that any rate-limit report found permitted since the last rejection, so a window that
 * dropped just before the report does not lower it: the window may regrow up to that level. A rate-limit
 * rejection or a provider refusal drops the limit to 1 and forgets that level, and no trials start until the
 * harness's shared hold ends; the shared hold, not this throttle, keeps the sequence of hold lengths. While
 * utilization stays at {@value #FREEZE_UTILIZATION} or more after the hold ends, the limit stays 1, and a report below
 * it lifts the limit. Until the harness reports a rate-limit window, the limit that the rejection set is the only
 * limit, and each session that completes after the hold ended doubles it, until it reaches the campaign's ceiling
 * and ends; a harness that reports no windows would otherwise keep the limit at 1 for the rest of the campaign. The
 * response adds no randomized pacing.
 * <p>
 * <b>Thread Safety:</b> This class is thread-safe.
 *
 * @param holdUntil  the earliest instant at which admissions may start, or {@link Instant#EPOCH} if none is held
 * @param windowCap  the largest permitted concurrency window, or 0 if none is imposed
 * @param backoffs   the shared hold's number of doubled holds when it last held admissions, or 0 after a trial
 *                   completed
 * @param peakWindow the largest concurrency window permitted when the harness reported its rate limits since the last
 *                   rejection or refusal, which becomes the window cap while utilization is
 *                   {@value #FREEZE_UTILIZATION} or more; 0 before any such report, including after a rejection
 */
public record Throttle(Instant holdUntil, int windowCap, int backoffs, int peakWindow)
{
	/**
	 * The utilization at which the window stops growing.
	 */
	public static final double FREEZE_UTILIZATION = 0.80;
	/**
	 * No throttling.
	 */
	public static final Throttle NONE = new Throttle(Instant.EPOCH, 0, 0, 0);

	/**
	 * Creates a throttle state.
	 *
	 * @param holdUntil  the earliest instant at which admissions may start, or {@link Instant#EPOCH} if none is held
	 * @param windowCap  the largest permitted concurrency window, or 0 if none is imposed
	 * @param backoffs   the shared hold's number of doubled holds when it last held admissions, or 0 after a trial
	 *                   completed
	 * @param peakWindow the largest concurrency window permitted when the harness reported its rate limits since the
	 *                   last rejection or refusal; 0 before any such report, including after a rejection
	 * @throws NullPointerException     if {@code holdUntil} is null
	 * @throws IllegalArgumentException if {@code windowCap}, {@code backoffs} or {@code peakWindow} are negative
	 */
	public Throttle
	{
		requireThat(holdUntil, "holdUntil").isNotNull();
		requireThat(windowCap, "windowCap").isNotNegative();
		requireThat(backoffs, "backoffs").isNotNegative();
		requireThat(peakWindow, "peakWindow").isNotNegative();
	}

	/**
	 * Returns the state after the harness reported its rate-limit windows. The peak window becomes the larger of itself
	 * and {@code window}. At {@value #FREEZE_UTILIZATION} or more of any reported window, the window cap becomes the
	 * peak window; below it, the state imposes no cap.
	 *
	 * @param windows the reported windows; an empty list leaves the state unchanged
	 * @param window  the active candidate's current concurrency window
	 * @return the updated state
	 * @throws NullPointerException     if {@code windows} is null or contains null
	 * @throws IllegalArgumentException if {@code window} is not positive
	 */
	public Throttle observe(List<RateLimitWindow> windows, int window)
	{
		requireThat(windows, "windows").isNotNull();
		requireThat(window, "window").isPositive();
		if (windows.isEmpty())
			return this;
		double utilization = 0;
		for (RateLimitWindow reported : windows)
			utilization = Math.max(utilization, reported.utilization());
		int peak = Math.max(peakWindow, window);
		if (utilization >= FREEZE_UTILIZATION)
			return new Throttle(holdUntil, peak, backoffs, peak);
		return new Throttle(holdUntil, 0, backoffs, peak);
	}

	/**
	 * Returns the state after the harness's shared hold stopped admissions.
	 *
	 * @param until    when the shared hold ends
	 * @param backoffs the shared hold's number of doubled holds
	 * @return the updated state, which holds admissions until the later of {@code until} and the current hold's end,
	 *   whose window cap is 1, and which has no peak window until the harness reports its rate limits again
	 * @throws NullPointerException     if {@code until} is null
	 * @throws IllegalArgumentException if {@code backoffs} is negative
	 */
	public Throttle hold(Instant until, int backoffs)
	{
		requireThat(until, "until").isNotNull();
		requireThat(backoffs, "backoffs").isNotNegative();
		Instant end = holdUntil;
		if (until.isAfter(end))
			end = until;
		return new Throttle(end, 1, backoffs, 0);
	}

	/**
	 * Indicates whether a session that completes at the supplied time lifts the window cap by one step. It does when a
	 * rejection imposed the cap, the harness has reported no rate-limit window since, and the hold has ended.
	 *
	 * @param at when the session completed
	 * @return {@code true} if {@link #ramp(Instant, int)} changes the state
	 * @throws NullPointerException if {@code at} is null
	 */
	public boolean rampsAt(Instant at)
	{
		requireThat(at, "at").isNotNull();
		return windowCap > 0 && peakWindow == 0 && !at.isBefore(holdUntil);
	}

	/**
	 * Returns the state after a session completed without reporting a rate-limit window. When
	 * {@link #rampsAt(Instant) the session lifts the cap}, the window cap doubles, and it ends once it reaches the
	 * ceiling.
	 *
	 * @param at      when the session completed
	 * @param ceiling the campaign's ceiling
	 * @return the updated state, or this state if the session lifts nothing
	 * @throws NullPointerException     if {@code at} is null
	 * @throws IllegalArgumentException if {@code ceiling} is not positive
	 */
	public Throttle ramp(Instant at, int ceiling)
	{
		requireThat(ceiling, "ceiling").isPositive();
		if (!rampsAt(at))
			return this;
		long doubled = 2L * windowCap;
		if (doubled >= ceiling)
			return new Throttle(holdUntil, 0, backoffs, peakWindow);
		return new Throttle(holdUntil, (int) doubled, backoffs, peakWindow);
	}

	/**
	 * Returns the state after a trial completed, which the shared hold also records as resetting its hold lengths.
	 *
	 * @return the updated state
	 */
	public Throttle afterCompletion()
	{
		if (backoffs == 0)
			return this;
		return new Throttle(holdUntil, windowCap, 0, peakWindow);
	}

	/**
	 * Indicates whether this throttle permits admission at the supplied time.
	 *
	 * @param now the current time
	 * @return {@code true} if no hold lasts beyond {@code now}
	 * @throws NullPointerException if {@code now} is null
	 */
	public boolean allowsAdmission(Instant now)
	{
		requireThat(now, "now").isNotNull();
		return !now.isBefore(holdUntil);
	}

	/**
	 * Applies the window cap to a concurrency window.
	 *
	 * @param window the window that the other limits permit
	 * @return the permitted window
	 * @throws IllegalArgumentException if {@code window} is not positive
	 */
	public int limit(int window)
	{
		requireThat(window, "window").isPositive();
		if (windowCap == 0)
			return window;
		return Math.min(window, windowCap);
	}
}
