package com.holdmyspot.cat.common.secrets;

import java.lang.invoke.MethodHandles;

import com.holdmyspot.cat.common.LinkFreeFolder;

/**
 * Exposes narrowly scoped {@link LinkFreeFolder} access required by the tests of CAT's modules.
 */
public final class LinkFreeFolderSecrets
{
	private static LinkFreeFolderAccess linkFreeFolderAccess;

	/**
	 * Returns the {@link LinkFreeFolder} access point.
	 *
	 * @return the access point
	 * @throws AssertionError if {@code LinkFreeFolder} cannot initialize or fails to register access
	 */
	public static LinkFreeFolderAccess getLinkFreeFolderAccess()
	{
		LinkFreeFolderAccess access = linkFreeFolderAccess;
		if (access == null)
		{
			ensureClassInitialized(LinkFreeFolder.class);
			access = linkFreeFolderAccess;
			if (access == null)
				throw new AssertionError(LinkFreeFolder.class.getName() + " did not register LinkFreeFolderAccess");
		}
		return access;
	}

	/**
	 * Registers the implementation supplied by {@link LinkFreeFolder}.
	 *
	 * @param access the implementation registered by the owning class
	 */
	public static void setLinkFreeFolderAccess(LinkFreeFolderAccess access)
	{
		linkFreeFolderAccess = access;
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
	private LinkFreeFolderSecrets()
	{
	}
}
