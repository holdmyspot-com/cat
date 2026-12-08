package com.holdmyspot.cat.common.optimizer.execution;

import com.holdmyspot.cat.common.optimizer.contract.TierKind;

import java.io.IOException;

/**
 * Chooses the probe that asks the kind cases of a kind.
 */
@FunctionalInterface
public interface KindProbes
{
	/**
	 * Returns the probe of a kind.
	 *
	 * @param kind the kind
	 * @return the probe
	 * @throws NullPointerException if {@code kind} is null
	 * @throws IOException          if the probe's directories cannot be created
	 */
	KindProbe of(TierKind kind) throws IOException;
}
