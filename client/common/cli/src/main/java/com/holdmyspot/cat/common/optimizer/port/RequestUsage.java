package com.holdmyspot.cat.common.optimizer.port;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

/**
 * The token counts that a harness reported for one model request of a nested session.
 * <p>
 * <b>Thread Safety:</b> This class is thread-safe.
 *
 * @param id    the identity of the request within its harness. A request that the harness reports again, such as one
 *              that a resumed session replays, keeps its identity, so it counts once.
 * @param usage the token counts of the request alone
 */
public record RequestUsage(String id, TokenUsage usage)
{
	/**
	 * Creates the usage of a request.
	 *
	 * @param id    the identity of the request within its harness
	 * @param usage the token counts of the request alone
	 * @throws NullPointerException     if any argument is null
	 * @throws IllegalArgumentException if {@code id} is blank
	 */
	public RequestUsage
	{
		requireThat(id, "id").isNotBlank();
		requireThat(usage, "usage").isNotNull();
	}
}
