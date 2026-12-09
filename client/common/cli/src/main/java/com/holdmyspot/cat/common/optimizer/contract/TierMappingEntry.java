package com.holdmyspot.cat.common.optimizer.contract;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

/**
 * The tier that one harness's role runs a problem type at, with the model and effort that the tier resolved to when the
 * problem type was measured and the record of that measurement.
 * <p>
 * An entry whose measurement found a tier that answered every problem type case correctly names that tier. An entry
 * whose measurement found none names {@link AgentTier#HIGH} and records that no tier passed; it never names the tier
 * that scored best.
 * <p>
 * <b>Thread Safety:</b> This class is thread-safe.
 *
 * @param problemType        the problem type
 * @param harness     the harness whose agents the tiers resolved to, such as {@code claude}
 * @param tier        the tier that the problem type's sessions run at
 * @param model       the model that {@code tier} resolved to when the problem type was measured
 * @param effort      the effort that {@code tier} resolved to when the problem type was measured
 * @param measurement how the tier was measured
 */
public record TierMappingEntry(TierProblemType problemType, String harness, AgentTier tier, String model, String effort,
	TierMeasurementRecord measurement)
{
	/**
	 * Creates an entry.
	 *
	 * @param problemType        the problem type
	 * @param harness     the harness
	 * @param tier        the tier that the problem type's sessions run at
	 * @param model       the model that the tier resolved to
	 * @param effort      the effort that the tier resolved to
	 * @param measurement how the tier was measured
	 * @throws NullPointerException     if any argument is null
	 * @throws IllegalArgumentException if {@code harness}, {@code model} or {@code effort} are blank, the measurement
	 *                                  passed at a tier other than {@code tier}, the measurement found no passing tier
	 *                                  and {@code tier} is not {@link AgentTier#HIGH}, the last round did not run
	 *                                  {@link AgentTier#HIGH} when no tier passed, or {@code model} and {@code effort}
	 *                                  differ from those that the measurement recorded for {@code tier}
	 */
	public TierMappingEntry
	{
		requireThat(problemType, "problemType").isNotNull();
		requireThat(harness, "harness").isNotBlank();
		requireThat(tier, "tier").isNotNull();
		requireThat(model, "model").isNotBlank();
		requireThat(effort, "effort").isNotBlank();
		requireThat(measurement, "measurement").isNotNull();
		TierRun last = measurement.lastRound().getLast();
		if (measurement.passed())
			requireThat(tier, "tier").isEqualTo(last.tier(), "tierThatPassed");
		else
		{
			requireThat(tier, "tier").isEqualTo(AgentTier.HIGH);
			requireThat(last.tier(), "lastTierRun").isEqualTo(AgentTier.HIGH);
		}
		requireThat(model, "model").isEqualTo(last.model(), "modelOfTier");
		requireThat(effort, "effort").isEqualTo(last.effort(), "effortOfTier");
	}

	/**
	 * Returns the role that decides the problem type.
	 *
	 * @return the role
	 */
	public RoleAgent role()
	{
		return problemType.role();
	}

	/**
	 * Indicates whether a tier answered every problem type case correctly.
	 *
	 * @return {@code true} if the entry names that tier; {@code false} if it records that no tier passed
	 */
	public boolean passed()
	{
		return measurement.passed();
	}
}
