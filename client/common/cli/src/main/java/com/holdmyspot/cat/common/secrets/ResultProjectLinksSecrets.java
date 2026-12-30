package com.holdmyspot.cat.common.secrets;

import com.holdmyspot.cat.common.runner.ResultProjectLinks;

import java.lang.invoke.MethodHandles;

/**
 * Exposes how {@link ResultProjectLinks} creates a draft's declared links to the module's tests.
 */
public final class ResultProjectLinksSecrets
{
	private static ResultProjectLinksAccess resultProjectLinksAccess;

	/**
	 * Returns the {@link ResultProjectLinks} access point.
	 *
	 * @return the access point
	 * @throws AssertionError if {@code ResultProjectLinks} cannot initialize or fails to register access
	 */
	public static ResultProjectLinksAccess getResultProjectLinksAccess()
	{
		ResultProjectLinksAccess access = resultProjectLinksAccess;
		if (access == null)
		{
			ensureClassInitialized(ResultProjectLinks.class);
			access = resultProjectLinksAccess;
			if (access == null)
			{
				throw new AssertionError(ResultProjectLinks.class.getName() +
					" did not register ResultProjectLinksAccess");
			}
		}
		return access;
	}

	/**
	 * Registers the implementation supplied by {@link ResultProjectLinks}.
	 *
	 * @param access the implementation registered by the owning class
	 */
	public static void setResultProjectLinksAccess(ResultProjectLinksAccess access)
	{
		resultProjectLinksAccess = access;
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
	private ResultProjectLinksSecrets()
	{
	}
}
