package com.holdmyspot.cat.common.optimizer.port.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.optimizer.port.contract.test.OldWordScan;

import org.testng.annotations.Test;

/**
 * Guards the rename of the judge to the assertion evaluator in this module.
 */
public final class RenameCompleteTest
{
	/**
	 * Creates the test.
	 */
	public RenameCompleteTest()
	{
	}

	/**
	 * Verifies that no identifier and no file name of the module holds the word that the assertion evaluator replaced.
	 */
	@Test
	public void noIdentifierOrFileNameHoldsTheOldWord()
	{
		requireThat(String.join("; ", OldWordScan.findings()), "findings").isEmpty();
	}
}
