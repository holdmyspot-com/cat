package com.holdmyspot.cat.common.secrets;

import com.holdmyspot.cat.common.WindowsProcessExit;
import java.lang.invoke.MethodHandles;

/**
 * Exposes to tests what {@link WindowsProcessExit} concludes from the answers of Windows.
 */
public final class WindowsProcessExitSecrets
{
	private static WindowsProcessExitAccess windowsProcessExitAccess;

	/**
	 * Returns the {@link WindowsProcessExit} access point.
	 *
	 * @return the access point
	 * @throws AssertionError if {@code WindowsProcessExit} cannot initialize or fails to register access
	 */
	public static WindowsProcessExitAccess getWindowsProcessExitAccess()
	{
		WindowsProcessExitAccess access = windowsProcessExitAccess;
		if (access == null)
		{
			ensureClassInitialized(WindowsProcessExit.class);
			access = windowsProcessExitAccess;
			if (access == null)
			{
				throw new AssertionError(WindowsProcessExit.class.getName() +
					" did not register WindowsProcessExitAccess");
			}
		}
		return access;
	}

	/**
	 * Registers the implementation supplied by {@link WindowsProcessExit}.
	 *
	 * @param access the implementation registered by the owning class
	 */
	public static void setWindowsProcessExitAccess(WindowsProcessExitAccess access)
	{
		windowsProcessExitAccess = access;
	}

	/**
	 * Initializes the class that registers the access point.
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
	private WindowsProcessExitSecrets()
	{
	}
}
