package com.holdmyspot.cat.common.optimizer.store;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

/**
 * The model and the effort that a harness reported for the sessions of a tier agent when the bundled tiers were
 * measured.
 * <p>
 * The agent definition names the model that the agent asks for, which can be an alias that the harness moves to a newer
 * model. This record holds what the harness reported the sessions ran on, so that a later session that ran on another
 * model shows that the alias moved.
 * <p>
 * <b>Thread Safety:</b> This class is immutable and thread-safe.
 *
 * @param model  the model that the harness reported
 * @param effort the reasoning effort that the harness reported, or {@code null} if it reports none
 */
public record ResolvedModel(String model, String effort)
{
	/**
	 * Creates a resolved model.
	 *
	 * @param model  the model that the harness reported
	 * @param effort the reasoning effort that the harness reported, or {@code null} if it reports none
	 * @throws NullPointerException     if {@code model} is null
	 * @throws IllegalArgumentException if {@code model} or {@code effort} are blank
	 */
	public ResolvedModel
	{
		requireThat(model, "model").isNotBlank();
		if (effort != null)
			requireThat(effort, "effort").isNotBlank();
	}
}
