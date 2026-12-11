package com.holdmyspot.cat.common.optimizer.contract;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import java.util.Map;

/**
 * Converts the reasons for an xhigh-tier setting that earlier versions stored to the reasons that CAT now stores.
 * <p>
 * <b>Thread Safety:</b> This class is immutable and thread-safe.
 */
public final class EarlierEvaluatorReasons
{
	/**
	 * The reasons that CAT now stores, by the reason that earlier versions stored for the same event.
	 */
	private static final Map<String, String> CURRENT_BY_EARLIER = Map.of(
		"refinement_exhausted", "no_cheaper_tier_passed",
		"validation_failed", "assertion_certification_failed",
		"void_trial_cap", "too_many_faulty_trials",
		"altered_check_failed", "trials_ignore_wording");

	/**
	 * Prevents instantiation.
	 */
	private EarlierEvaluatorReasons()
	{
	}

	/**
	 * Returns the reason that CAT now stores for a stored reason.
	 *
	 * @param reason the reason as stored, which may be one that earlier versions stored
	 * @return the reason that CAT now stores, which is {@code reason} itself if no earlier version stored it under
	 *   another name
	 * @throws NullPointerException if {@code reason} is null
	 */
	public static String current(String reason)
	{
		requireThat(reason, "reason").isNotNull();
		return CURRENT_BY_EARLIER.getOrDefault(reason, reason);
	}
}
