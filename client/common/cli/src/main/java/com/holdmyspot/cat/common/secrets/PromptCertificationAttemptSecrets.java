package com.holdmyspot.cat.common.secrets;

import java.lang.invoke.MethodHandles;

import com.holdmyspot.cat.common.optimizer.campaign.PromptCertificationAttempt;

/**
 * Exposes narrowly scoped {@link PromptCertificationAttempt} access required by tests.
 */
public final class PromptCertificationAttemptSecrets
{
	private static PromptCertificationAttemptAccess promptCertificationAttemptAccess;

	/**
	 * Returns the {@link PromptCertificationAttempt} access point.
	 *
	 * @return the access point
	 * @throws AssertionError if {@code PromptCertificationAttempt} cannot initialize or fails to register access
	 */
	public static PromptCertificationAttemptAccess getPromptCertificationAttemptAccess()
	{
		PromptCertificationAttemptAccess access = promptCertificationAttemptAccess;
		if (access == null)
		{
			ensureClassInitialized(PromptCertificationAttempt.class);
			access = promptCertificationAttemptAccess;
			if (access == null)
				throw new AssertionError(PromptCertificationAttempt.class.getName() +
					" did not register PromptCertificationAttemptAccess");
		}
		return access;
	}

	/**
	 * Registers the implementation supplied by {@link PromptCertificationAttempt}.
	 *
	 * @param access the implementation registered by the owning class
	 */
	public static void setPromptCertificationAttemptAccess(PromptCertificationAttemptAccess access)
	{
		promptCertificationAttemptAccess = access;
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
	private PromptCertificationAttemptSecrets()
	{
	}
}
