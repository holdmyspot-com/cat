package com.holdmyspot.cat.common.secrets;

import java.lang.invoke.MethodHandles;

import com.holdmyspot.cat.common.optimizer.cli.HookCheck;

/**
 * Exposes narrowly scoped access, which tests require, to {@code HookOutputPipes}, the pipes from which
 * {@link HookCheck} reads a hook's output.
 */
public final class HookOutputPipesSecrets
{
	private static HookOutputPipesAccess hookOutputPipesAccess;

	/**
	 * Returns the access point to the hook output pipes.
	 *
	 * @return the access point
	 * @throws AssertionError if {@code HookCheck} cannot initialize or fails to register access
	 */
	public static HookOutputPipesAccess getHookOutputPipesAccess()
	{
		HookOutputPipesAccess access = hookOutputPipesAccess;
		if (access == null)
		{
			ensureClassInitialized(HookCheck.class);
			access = hookOutputPipesAccess;
			if (access == null)
				throw new AssertionError(HookCheck.class.getName() + " did not register HookOutputPipesAccess");
		}
		return access;
	}

	/**
	 * Registers the implementation supplied by {@link HookCheck}.
	 *
	 * @param access the implementation registered by the owning class
	 */
	public static void setHookOutputPipesAccess(HookOutputPipesAccess access)
	{
		hookOutputPipesAccess = access;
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
	private HookOutputPipesSecrets()
	{
	}
}
