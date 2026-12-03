package com.holdmyspot.cat.common.optimizer.contract;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import java.util.List;

/**
 * The test cases that a new held-out set replaced in one prompt test.
 * <p>
 * Every one of them is a committed test case of the test, so that the split keeps it in the development part, as it
 * does a test case that an earlier campaign committed.
 *
 * @param earlier  the test cases that the test held before the new set, of both parts
 * @param heldOut  how many of {@code earlier} the split placed in the held-out part, which the new set replaced
 */
public record Replaced(List<TestCase> earlier, int heldOut)
{
	/**
	 * Creates the replaced test cases of a test.
	 *
	 * @param earlier the test cases that the test held before the new set, of both parts
	 * @param heldOut how many of {@code earlier} the split placed in the held-out part
	 * @throws NullPointerException     if {@code earlier} is null or contains null
	 * @throws IllegalArgumentException if {@code earlier} is empty, or {@code heldOut} is negative or greater than the
	 *                                  number of earlier test cases
	 */
	public Replaced
	{
		earlier = List.copyOf(earlier);
		requireThat(earlier, "earlier").isNotEmpty();
		requireThat(heldOut, "heldOut").isBetween(0, true, earlier.size(), true);
	}
}
