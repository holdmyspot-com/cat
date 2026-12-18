package com.holdmyspot.cat.common.optimizer.measurement.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import org.testng.annotations.Test;

/**
 * Tests {@link TrialFormat}, which keeps a driver from measuring one format with the code of the other.
 */
public final class TrialFormatTest
{
	/**
	 * Creates the test.
	 */
	public TrialFormatTest()
	{
	}

	/**
	 * Verifies that this tree's evaluator trials protocol asks for trial stories.
	 */
	@Test
	public void thisTreeWritesStories()
	{
		// Requirement: R-I217
		requireThat(TrialFormat.ofProtocol(), "format").isEqualTo(TrialFormat.STORY);
	}

	/**
	 * Verifies that each arm is found by its name.
	 */
	@Test
	public void armIsFoundByName()
	{
		requireThat(TrialFormat.fromArm("activity"), "activity").isEqualTo(TrialFormat.ACTIVITY);
		requireThat(TrialFormat.fromArm("story"), "story").isEqualTo(TrialFormat.STORY);
	}
}
