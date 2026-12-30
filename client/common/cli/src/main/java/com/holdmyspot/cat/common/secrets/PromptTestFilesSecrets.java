package com.holdmyspot.cat.common.secrets;

import java.lang.invoke.MethodHandles;

import com.holdmyspot.cat.common.optimizer.contract.PromptTestFiles;

/**
 * Exposes narrowly scoped {@link PromptTestFiles} access to the module's other packages and tests, through
 * {@link PromptTestFilesAccess}.
 */
public final class PromptTestFilesSecrets
{
	private static PromptTestFilesAccess promptTestFilesAccess;

	/**
	 * Returns the {@link PromptTestFiles} access point.
	 *
	 * @return the access point
	 * @throws AssertionError if {@code PromptTestFiles} cannot initialize or fails to register access
	 */
	public static PromptTestFilesAccess getPromptTestFilesAccess()
	{
		PromptTestFilesAccess access = promptTestFilesAccess;
		if (access == null)
		{
			ensureClassInitialized(PromptTestFiles.class);
			access = promptTestFilesAccess;
			if (access == null)
				throw new AssertionError(PromptTestFiles.class.getName() + " did not register PromptTestFilesAccess");
		}
		return access;
	}

	/**
	 * Registers the implementation supplied by {@link PromptTestFiles}.
	 *
	 * @param access the implementation registered by the owning class
	 */
	public static void setPromptTestFilesAccess(PromptTestFilesAccess access)
	{
		promptTestFilesAccess = access;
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
	private PromptTestFilesSecrets()
	{
	}
}
