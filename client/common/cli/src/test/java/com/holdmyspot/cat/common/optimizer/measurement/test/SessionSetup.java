package com.holdmyspot.cat.common.optimizer.measurement.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.optimizer.contract.TrialProfile;

/**
 * How a session was started.
 *
 * @param requested    the profile that the request named, which selection takes from the contract's evaluator
 * @param effective    the profile that the session started under, after the contract author's agent replaced it
 * @param agent        the agent that the session ran under, or empty if the port named none
 * @param promptSha256 the hexadecimal SHA-256 digest of the request's first turn, in UTF-8
 */
public record SessionSetup(TrialProfile requested, TrialProfile effective, String agent, String promptSha256)
{
	/**
	 * Creates a setup.
	 *
	 * @param requested    the profile that the request named
	 * @param effective    the profile that the session started under
	 * @param agent        the agent that the session ran under
	 * @param promptSha256 the digest of the request's first turn
	 * @throws NullPointerException if an argument is null
	 */
	public SessionSetup
	{
		requireThat(requested, "requested").isNotNull();
		requireThat(effective, "effective").isNotNull();
		requireThat(agent, "agent").isNotNull();
		requireThat(promptSha256, "promptSha256").isNotNull();
	}
}
