package com.holdmyspot.cat.common.optimizer.contract;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import java.util.List;
import java.util.Optional;

/**
 * The test cases that new held-out sets replaced in one prompt test, and the test cases that those sets wrote.
 * <p>
 * Every replaced test case is a committed test case of the test, so that the split keeps it in the development part,
 * as it does a test case that an earlier campaign committed.
 *
 * @param earlier the test cases that the test held before the latest new set, of both parts
 * @param heldOut how many held-out test cases the new sets replaced
 * @param added   the test cases that the new sets wrote and that the test held unchanged when the latest set was
 *                written. Lint trials never run one of them while the test holds it unchanged. Empty for a proposal
 *                stored before they were recorded, in which every test case besides {@code earlier} counts as
 *                written by a new set.
 */
public record Replaced(List<TestCase> earlier, int heldOut, Optional<List<TestCase>> added)
{
	/**
	 * Creates the replaced test cases of a test.
	 *
	 * @param earlier the test cases that the test held before the latest new set, of both parts
	 * @param heldOut how many held-out test cases the new sets replaced
	 * @param added   the test cases that the new sets wrote and that the test held unchanged when the latest set
	 *                was written, or empty for a proposal stored before they were recorded
	 * @throws NullPointerException     if any of the arguments are null, or {@code earlier} or {@code added} contains
	 *                                  null
	 * @throws IllegalArgumentException if {@code earlier} is empty, or {@code heldOut} is negative or greater than the
	 *                                  number of earlier test cases
	 */
	public Replaced
	{
		earlier = List.copyOf(earlier);
		requireThat(earlier, "earlier").isNotEmpty();
		requireThat(heldOut, "heldOut").isBetween(0, true, earlier.size(), true);
		requireThat(added, "added").isNotNull();
		added = added.map(List::copyOf);
	}
}
