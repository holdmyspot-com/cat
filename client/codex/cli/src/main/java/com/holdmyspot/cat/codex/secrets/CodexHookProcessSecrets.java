package com.holdmyspot.cat.codex.secrets;

import java.lang.invoke.MethodHandles;

import com.holdmyspot.cat.codex.optimizer.CodexHookProcess;

/**
 * Exposes narrowly scoped {@link CodexHookProcess} access required by tests.
 */
public final class CodexHookProcessSecrets
{
	private static CodexHookProcessAccess codexHookProcessAccess;

	/**
	 * Returns the {@link CodexHookProcess} access point.
	 *
	 * @return the access point
	 * @throws AssertionError if {@code CodexHookProcess} cannot initialize or fails to register access
	 */
	public static CodexHookProcessAccess getCodexHookProcessAccess()
	{
		CodexHookProcessAccess access = codexHookProcessAccess;
		if (access == null)
		{
			ensureClassInitialized(CodexHookProcess.class);
			access = codexHookProcessAccess;
			if (access == null)
				throw new AssertionError(CodexHookProcess.class.getName() + " did not register CodexHookProcessAccess");
		}
		return access;
	}

	/**
	 * Registers the implementation supplied by {@link CodexHookProcess}.
	 *
	 * @param access the implementation registered by the owning class
	 */
	public static void setCodexHookProcessAccess(CodexHookProcessAccess access)
	{
		codexHookProcessAccess = access;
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
	private CodexHookProcessSecrets()
	{
	}
}
