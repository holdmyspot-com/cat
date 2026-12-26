package com.holdmyspot.cat.common.secrets;

import com.holdmyspot.cat.common.optimizer.cli.HarnessTrial;

import java.lang.invoke.MethodHandles;

/**
 * Gives tests the records that {@link HarnessTrial} exchanges with the owner of a trial.
 */
public final class HarnessTrialSecrets
{
	private static HarnessTrialAccess harnessTrialAccess;

	/**
	 * Returns the {@link HarnessTrial} access point.
	 *
	 * @return the access point
	 * @throws AssertionError if {@code HarnessTrial} cannot initialize or fails to register access
	 */
	public static HarnessTrialAccess getHarnessTrialAccess()
	{
		HarnessTrialAccess access = harnessTrialAccess;
		if (access == null)
		{
			ensureClassInitialized(HarnessTrial.class);
			access = harnessTrialAccess;
			if (access == null)
				throw new AssertionError(HarnessTrial.class.getName() + " did not register HarnessTrialAccess");
		}
		return access;
	}

	/**
	 * Registers the implementation supplied by {@link HarnessTrial}.
	 *
	 * @param access the implementation registered by the owning class
	 */
	public static void setHarnessTrialAccess(HarnessTrialAccess access)
	{
		harnessTrialAccess = access;
	}

	/**
	 * Initializes the class that registers the access point.
	 *
	 * @param owner the class to initialize
	 * @throws AssertionError if the class cannot be initialized
	 */
	private static void ensureClassInitialized(Class<?> owner)
	{
		try
		{
			MethodHandles.lookup().ensureInitialized(owner);
		}
		catch (IllegalAccessException e)
		{
			throw new AssertionError("Cannot initialize " + owner.getName(), e);
		}
	}

	/**
	 * Prevents utility-class construction.
	 */
	private HarnessTrialSecrets()
	{
	}
}
