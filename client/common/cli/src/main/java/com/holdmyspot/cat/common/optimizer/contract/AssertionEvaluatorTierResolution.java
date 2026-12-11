package com.holdmyspot.cat.common.optimizer.contract;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import java.util.Optional;

/**
 * An assertion evaluator agent with the model and effort that its definition named when it was resolved.
 * <p>
 * An evaluator setting records the resolution that it was recorded under. It holds only while the agent, resolved
 * again, names the same model and effort: an edit to the definition that leaves both unchanged, such as to its
 * description or body, changes nothing.
 * <p>
 * <b>Thread Safety:</b> This class is thread-safe.
 *
 * @param agent the assertion evaluator agent's name, such as {@code assertion-evaluator-low}
 * @param model the model that the agent resolved to
 * @param effort the reasoning effort that the agent resolved to
 */
public record AssertionEvaluatorTierResolution(String agent, String model, String effort)
{
	/**
	 * Creates a resolution.
	 *
	 * @param agent the assertion evaluator agent's name
	 * @param model the model that the agent resolved to
	 * @param effort the reasoning effort that the agent resolved to
	 * @throws NullPointerException if any of the arguments are null
	 * @throws IllegalArgumentException if any of the arguments are blank, or {@code model} or {@code effort} contain
	 *   whitespace or the character {@code /}
	 */
	public AssertionEvaluatorTierResolution
	{
		requireThat(agent, "agent").isNotBlank();
		requireThat(model, "model").isNotBlank();
		requireThat(effort, "effort").isNotBlank();
		// Validates the dimensions as a session profile does
		new TrialProfile(model, effort);
	}

	/**
	 * Returns the profile that an assertion evaluator session runs under.
	 *
	 * @return the model and effort that the agent resolved to
	 */
	public TrialProfile profile()
	{
		return new TrialProfile(model, effort);
	}

	/**
	 * Indicates whether an evaluator setting that was recorded under this resolution still holds.
	 *
	 * @param current the resolution of the same agent now, or empty if the agent no longer exists
	 * @return {@code true} if the agent exists and resolves to the same model and effort
	 * @throws NullPointerException if {@code current} is null
	 */
	public boolean holdsFor(Optional<AssertionEvaluatorTierResolution> current)
	{
		requireThat(current, "current").isNotNull();
		return current.isPresent() && current.get().equals(this);
	}
}
