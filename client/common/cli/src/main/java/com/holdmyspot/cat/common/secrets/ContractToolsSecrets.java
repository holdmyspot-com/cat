package com.holdmyspot.cat.common.secrets;

import java.lang.invoke.MethodHandles;

import com.holdmyspot.cat.common.optimizer.proposal.ContractTools;

/**
 * Exposes narrowly scoped {@link ContractTools} access to the module's other packages and tests, through
 * {@link ContractToolsAccess}.
 */
public final class ContractToolsSecrets
{
	private static ContractToolsAccess contractToolsAccess;

	/**
	 * Returns the {@link ContractTools} access point.
	 *
	 * @return the access point
	 * @throws AssertionError if {@code ContractTools} cannot initialize or fails to register access
	 */
	public static ContractToolsAccess getContractToolsAccess()
	{
		ContractToolsAccess access = contractToolsAccess;
		if (access == null)
		{
			ensureClassInitialized(ContractTools.class);
			access = contractToolsAccess;
			if (access == null)
				throw new AssertionError(ContractTools.class.getName() + " did not register ContractToolsAccess");
		}
		return access;
	}

	/**
	 * Registers the implementation supplied by {@link ContractTools}.
	 *
	 * @param access the implementation registered by the owning class
	 */
	public static void setContractToolsAccess(ContractToolsAccess access)
	{
		contractToolsAccess = access;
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
	private ContractToolsSecrets()
	{
	}
}
