package com.holdmyspot.cat.common.secrets;

import com.holdmyspot.cat.common.runner.HarnessProcessTermination;
import java.lang.invoke.MethodHandles;

/**
 * Exposes to tests the {@link HarnessProcessTermination} operations whose platform the caller chooses.
 */
public final class HarnessProcessTerminationSecrets
{
	private static HarnessProcessTerminationAccess harnessProcessTerminationAccess;

	/**
	 * Returns the {@link HarnessProcessTermination} access point.
	 *
	 * @return the access point
	 * @throws AssertionError if {@code HarnessProcessTermination} cannot initialize or fails to register access
	 */
	public static HarnessProcessTerminationAccess getHarnessProcessTerminationAccess()
	{
		HarnessProcessTerminationAccess access = harnessProcessTerminationAccess;
		if (access == null)
		{
			ensureClassInitialized(HarnessProcessTermination.class);
			access = harnessProcessTerminationAccess;
			if (access == null)
			{
				throw new AssertionError(HarnessProcessTermination.class.getName() +
					" did not register HarnessProcessTerminationAccess");
			}
		}
		return access;
	}

	/**
	 * Registers the implementation supplied by {@link HarnessProcessTermination}.
	 *
	 * @param access the implementation registered by the owning class
	 */
	public static void setHarnessProcessTerminationAccess(HarnessProcessTerminationAccess access)
	{
		harnessProcessTerminationAccess = access;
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
	private HarnessProcessTerminationSecrets()
	{
	}
}
