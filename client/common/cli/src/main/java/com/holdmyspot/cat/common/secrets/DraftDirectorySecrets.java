package com.holdmyspot.cat.common.secrets;

import java.lang.invoke.MethodHandles;

import com.holdmyspot.cat.common.optimizer.proposal.DraftDirectory;

/**
 * Exposes narrowly scoped {@link DraftDirectory} access to the module's other packages and tests, through
 * {@link DraftDirectoryAccess}.
 */
public final class DraftDirectorySecrets
{
	private static DraftDirectoryAccess draftDirectoryAccess;

	/**
	 * Returns the {@link DraftDirectory} access point.
	 *
	 * @return the access point
	 * @throws AssertionError if {@code DraftDirectory} cannot initialize or fails to register access
	 */
	public static DraftDirectoryAccess getDraftDirectoryAccess()
	{
		DraftDirectoryAccess access = draftDirectoryAccess;
		if (access == null)
		{
			ensureClassInitialized(DraftDirectory.class);
			access = draftDirectoryAccess;
			if (access == null)
				throw new AssertionError(DraftDirectory.class.getName() + " did not register DraftDirectoryAccess");
		}
		return access;
	}

	/**
	 * Registers the implementation supplied by {@link DraftDirectory}.
	 *
	 * @param access the implementation registered by the owning class
	 */
	public static void setDraftDirectoryAccess(DraftDirectoryAccess access)
	{
		draftDirectoryAccess = access;
	}

	/**
	 * Initializes a class that registers an access point.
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
	private DraftDirectorySecrets()
	{
	}
}
