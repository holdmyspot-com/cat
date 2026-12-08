package com.holdmyspot.cat.common.optimizer.contract;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

/**
 * A role's agent with the model and effort that its definition named when it was resolved.
 * <p>
 * <b>Thread Safety:</b> This class is thread-safe.
 *
 * @param agent the agent's name, such as {@code contract-author}
 * @param model the model that the agent resolved to
 * @param effort the reasoning effort that the agent resolved to
 */
public record RoleAgentResolution(String agent, String model, String effort)
{
	/**
	 * Creates a resolution.
	 *
	 * @param agent the agent's name
	 * @param model the model that the agent resolved to
	 * @param effort the reasoning effort that the agent resolved to
	 * @throws NullPointerException if any of the arguments are null
	 * @throws IllegalArgumentException if any of the arguments are blank, or {@code model} or {@code effort} contain
	 *   whitespace or the character {@code /}
	 */
	public RoleAgentResolution
	{
		requireThat(agent, "agent").isNotBlank();
		requireThat(model, "model").isNotBlank();
		requireThat(effort, "effort").isNotBlank();
		// Validates the dimensions as a session profile does
		new TrialProfile(model, effort);
	}

	/**
	 * Returns the profile that a session of the role runs under.
	 *
	 * @return the model and effort that the agent resolved to
	 */
	public TrialProfile profile()
	{
		return new TrialProfile(model, effort);
	}
}
