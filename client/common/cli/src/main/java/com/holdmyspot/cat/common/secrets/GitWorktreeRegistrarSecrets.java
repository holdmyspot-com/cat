package com.holdmyspot.cat.common.secrets;

import java.lang.invoke.MethodHandles;

import com.holdmyspot.cat.common.optimizer.workspace.GitWorktreeRegistrar;

/**
 * Exposes narrowly scoped {@link GitWorktreeRegistrar} access required by the tests of CAT's modules.
 */
public final class GitWorktreeRegistrarSecrets
{
	private static GitWorktreeRegistrarAccess gitWorktreeRegistrarAccess;

	/**
	 * Returns the {@link GitWorktreeRegistrar} access point.
	 *
	 * @return the access point
	 * @throws AssertionError if {@code GitWorktreeRegistrar} cannot initialize or fails to register access
	 */
	public static GitWorktreeRegistrarAccess getGitWorktreeRegistrarAccess()
	{
		GitWorktreeRegistrarAccess access = gitWorktreeRegistrarAccess;
		if (access == null)
		{
			ensureClassInitialized(GitWorktreeRegistrar.class);
			access = gitWorktreeRegistrarAccess;
			if (access == null)
			{
				throw new AssertionError(GitWorktreeRegistrar.class.getName() +
					" did not register GitWorktreeRegistrarAccess");
			}
		}
		return access;
	}

	/**
	 * Registers the implementation supplied by {@link GitWorktreeRegistrar}.
	 *
	 * @param access the implementation registered by the owning class
	 */
	public static void setGitWorktreeRegistrarAccess(GitWorktreeRegistrarAccess access)
	{
		gitWorktreeRegistrarAccess = access;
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
	private GitWorktreeRegistrarSecrets()
	{
	}
}
