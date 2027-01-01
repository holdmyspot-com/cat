package com.holdmyspot.cat.codex.secrets;

import java.lang.invoke.MethodHandles;

import com.holdmyspot.cat.codex.CodexPostToolUseHook;

/**
 * Exposes narrowly scoped {@link CodexPostToolUseHook} access required by tests.
 */
public final class CodexPostToolUseHookSecrets
{
	private static CodexPostToolUseHookAccess codexPostToolUseHookAccess;

	/**
	 * Returns the {@link CodexPostToolUseHook} access point.
	 *
	 * @return the access point
	 * @throws AssertionError if {@code CodexPostToolUseHook} cannot initialize or fails to register access
	 */
	public static CodexPostToolUseHookAccess getCodexPostToolUseHookAccess()
	{
		CodexPostToolUseHookAccess access = codexPostToolUseHookAccess;
		if (access == null)
		{
			ensureClassInitialized(CodexPostToolUseHook.class);
			access = codexPostToolUseHookAccess;
			if (access == null)
			{
				throw new AssertionError(CodexPostToolUseHook.class.getName() +
					" did not register CodexPostToolUseHookAccess");
			}
		}
		return access;
	}

	/**
	 * Registers the implementation supplied by {@link CodexPostToolUseHook}.
	 *
	 * @param access the implementation registered by the owning class
	 */
	public static void setCodexPostToolUseHookAccess(CodexPostToolUseHookAccess access)
	{
		codexPostToolUseHookAccess = access;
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
	private CodexPostToolUseHookSecrets()
	{
	}
}
