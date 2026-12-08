package com.holdmyspot.cat.common.optimizer.cli;

import com.holdmyspot.cat.common.optimizer.port.SessionPort;

import java.util.Objects;

/**
 * Describes the installed harness's measurement and native evidence environment.
 *
 * @param harnessVersion     the version of the installed native harness
 * @param environmentVersion the harness's native session environment version
 * @param environmentRelease the CAT release that introduced that environment
 * @param evaluatorVersion       the native evidence reader and evaluator version
 * @param reportsExitStatus  whether the harness reports shell command exit status
 */
public record HarnessRuntime(String harnessVersion, int environmentVersion, String environmentRelease,
	int evaluatorVersion, boolean reportsExitStatus)
{
	/**
	 * Constructs the runtime identity.
	 *
	 * @throws NullPointerException     if an argument is null
	 * @throws IllegalArgumentException if a version is negative, or a version or the environment release is blank
	 */
	public HarnessRuntime
	{
		Objects.requireNonNull(environmentRelease, "environmentRelease");
		Objects.requireNonNull(harnessVersion, "harnessVersion");
		if (environmentVersion < 0 || evaluatorVersion < 0 || environmentRelease.isBlank() || harnessVersion.isBlank())
			throw new IllegalArgumentException("Invalid harness runtime identity");
	}

	/**
	 * Reads the harness's identity without starting a trial.
	 *
	 * @param harnessVersion the native harness version
	 * @param sessions       the harness's native adapter
	 * @return its runtime identity
	 */
	static HarnessRuntime read(String harnessVersion, SessionPort sessions)
	{
		return new HarnessRuntime(harnessVersion, sessions.sessionEnvironmentVersion(),
			sessions.sessionEnvironmentRelease(), sessions.evaluatorVersion(), sessions.reportsExitStatus());
	}
}
