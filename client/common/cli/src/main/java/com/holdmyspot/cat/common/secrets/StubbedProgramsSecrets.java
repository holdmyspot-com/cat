package com.holdmyspot.cat.common.secrets;

import java.lang.invoke.MethodHandles;

import com.holdmyspot.cat.common.StubbedPrograms;

/**
 * Exposes narrowly scoped {@link StubbedPrograms} access required by tests.
 */
public final class StubbedProgramsSecrets
{
	private static StubbedProgramsAccess stubbedProgramsAccess;

	/**
	 * Returns the {@link StubbedPrograms} access point.
	 *
	 * @return the access point
	 * @throws AssertionError if {@code StubbedPrograms} cannot initialize or fails to register access
	 */
	public static StubbedProgramsAccess getStubbedProgramsAccess()
	{
		StubbedProgramsAccess access = stubbedProgramsAccess;
		if (access == null)
		{
			ensureClassInitialized(StubbedPrograms.class);
			access = stubbedProgramsAccess;
			if (access == null)
				throw new AssertionError(StubbedPrograms.class.getName() + " did not register StubbedProgramsAccess");
		}
		return access;
	}

	/**
	 * Registers the implementation supplied by {@link StubbedPrograms}.
	 *
	 * @param access the implementation registered by the owning class
	 */
	public static void setStubbedProgramsAccess(StubbedProgramsAccess access)
	{
		stubbedProgramsAccess = access;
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
	private StubbedProgramsSecrets()
	{
	}
}
