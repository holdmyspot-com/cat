package com.holdmyspot.cat.common.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.HookFailure;
import java.io.IOException;
import java.nio.file.AccessDeniedException;
import org.testng.annotations.DataProvider;
import org.testng.annotations.Test;

/**
 * Tests how a hook's failure is described.
 */
public final class HookFailureTest
{
	/**
	 * Returns failures and the cause that each describes.
	 *
	 * @return the failures
	 */
	@DataProvider
	public Object[][] failures()
	{
		// The message states what failed, so the failure's type adds nothing
		Object[][] statedByMessage =
			{
				{new IOException("The input lacks cwd"), "The input lacks cwd"},
				{new IllegalArgumentException("SessionStart accepts no arguments"), "SessionStart accepts no arguments"}
			};
		// The message is a path alone, is missing, or is about a programming state, so the type says what failed
		Object[][] namedByType =
			{
				{new AccessDeniedException("/project/.cat"), "java.nio.file.AccessDeniedException: /project/.cat"},
				{new IOException(), "java.io.IOException"},
				{new IllegalStateException("closed"), "java.lang.IllegalStateException: closed"}
			};
		Object[][] failures = new Object[statedByMessage.length + namedByType.length][];
		System.arraycopy(statedByMessage, 0, failures, 0, statedByMessage.length);
		System.arraycopy(namedByType, 0, failures, statedByMessage.length, namedByType.length);
		return failures;
	}

	/**
	 * Verifies that a failure's cause is its message when the message states what failed, and also names the failure's
	 * type otherwise.
	 *
	 * @param failure the failure
	 * @param cause   the expected cause
	 */
	@Test(dataProvider = "failures")
	public void describesCause(Exception failure, String cause)
	{
		requireThat(HookFailure.describe(failure), "cause").isEqualTo(cause);
	}
}
