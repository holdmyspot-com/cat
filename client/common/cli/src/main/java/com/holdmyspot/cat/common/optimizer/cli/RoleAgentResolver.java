package com.holdmyspot.cat.common.optimizer.cli;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.optimizer.contract.AssertionEvaluatorTierResolution;
import com.holdmyspot.cat.common.optimizer.contract.RoleAgentResolution;
import com.holdmyspot.cat.common.optimizer.port.AssertionEvaluatorTiers;
import com.holdmyspot.cat.common.optimizer.port.RoleAgents;
import java.io.IOException;
import java.io.InterruptedIOException;
import java.util.Optional;

/**
 * Resolves a role agent through the runner of its harness, which {@link AssertionEvaluatorTiers} reads as it does for
 * an assertion evaluator agent, and refuses an agent that the harness does not define.
 * <p>
 * <b>Thread Safety:</b> This class is thread-safe if its resolver is.
 */
public final class RoleAgentResolver implements RoleAgents
{
	private final AssertionEvaluatorTiers resolver;

	/**
	 * Creates a resolver.
	 *
	 * @param resolver reads an agent definition's model and effort through the harness runner
	 * @throws NullPointerException if {@code resolver} is null
	 */
	public RoleAgentResolver(AssertionEvaluatorTiers resolver)
	{
		requireThat(resolver, "resolver").isNotNull();
		this.resolver = resolver;
	}

	@Override
	public RoleAgentResolution resolve(String agent) throws IOException
	{
		requireThat(agent, "agent").isNotBlank();
		Optional<AssertionEvaluatorTierResolution> resolution;
		try
		{
			resolution = resolver.resolve(agent);
		}
		catch (InterruptedException e)
		{
			Thread.currentThread().interrupt();
			InterruptedIOException interrupted = new InterruptedIOException("Interrupted while it resolved " + agent);
			interrupted.initCause(e);
			throw interrupted;
		}
		catch (IOException e)
		{
			throw new IOException("The agent " + agent + " could not be resolved: " + e.getMessage(), e);
		}
		if (resolution.isEmpty())
			throw new IOException("The harness defines no " + agent + " agent.");
		return new RoleAgentResolution(agent, resolution.get().model(), resolution.get().effort());
	}
}
