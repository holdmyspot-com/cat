package com.holdmyspot.cat.common.secrets;

import java.lang.invoke.MethodHandles;

import com.holdmyspot.cat.common.optimizer.contract.WorkspaceReadBudget;

/**
 * Exposes narrowly scoped {@link WorkspaceReadBudget} access to the module's other packages and tests.
 */
public final class WorkspaceReadBudgetSecrets
{
	private static WorkspaceReadBudgetAccess workspaceReadBudgetAccess;

	/**
	 * Returns the {@link WorkspaceReadBudget} access point.
	 *
	 * @return the access point
	 * @throws AssertionError if {@code WorkspaceReadBudget} cannot initialize or fails to register access
	 */
	public static WorkspaceReadBudgetAccess getWorkspaceReadBudgetAccess()
	{
		WorkspaceReadBudgetAccess access = workspaceReadBudgetAccess;
		if (access == null)
		{
			ensureClassInitialized(WorkspaceReadBudget.class);
			access = workspaceReadBudgetAccess;
			if (access == null)
				throw new AssertionError(WorkspaceReadBudget.class.getName() + " did not register WorkspaceReadBudgetAccess");
		}
		return access;
	}

	/**
	 * Registers the implementation supplied by {@link WorkspaceReadBudget}.
	 *
	 * @param access the implementation registered by the owning class
	 */
	public static void setWorkspaceReadBudgetAccess(WorkspaceReadBudgetAccess access)
	{
		workspaceReadBudgetAccess = access;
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
	private WorkspaceReadBudgetSecrets()
	{
	}
}
