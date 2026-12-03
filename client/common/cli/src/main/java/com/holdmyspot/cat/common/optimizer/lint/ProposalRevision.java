package com.holdmyspot.cat.common.optimizer.lint;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import java.util.List;

/**
 * A change that a lint repair round made to the whole proposal so that its lint trials can run, as the proposal shows
 * it.
 *
 * @param round      the round's number among the loop's rounds, from 1
 * @param cause      the failures of the trial check that the round repaired, with their evidence
 * @param dependents the change to the proposal's dependents as a unified diff, empty if the round kept them
 * @param removed    each scope condition that the round removed, in the proposal's order
 */
public record ProposalRevision(int round, String cause, String dependents, List<RemovedCondition> removed)
{
	/**
	 * Creates a change.
	 *
	 * @param round      the round's number among the loop's rounds, from 1
	 * @param cause      the failures of the trial check that the round repaired
	 * @param dependents the change to the proposal's dependents as a unified diff, empty if the round kept them
	 * @param removed    each scope condition that the round removed
	 * @throws NullPointerException     if any of the arguments are null
	 * @throws IllegalArgumentException if {@code round} is not positive, {@code cause} is blank, or the round neither
	 *                                  changed the dependents nor removed a scope condition
	 */
	public ProposalRevision
	{
		requireThat(round, "round").isPositive();
		requireThat(cause, "cause").isNotBlank();
		requireThat(dependents, "dependents").isNotNull();
		removed = List.copyOf(removed);
		if (dependents.isEmpty())
			requireThat(removed, "removed").isNotEmpty();
	}

	/**
	 * A scope condition that a round removed, because the disposable fixtures that it added keep every required trial
	 * path of the condition inside the trial copy.
	 *
	 * @param condition the condition as the proposal showed it: its outcome, its requirements and its evidence
	 * @param fixtures  the fixtures, relative to the draft directory with {@code /} separators, in order
	 */
	public record RemovedCondition(String condition, List<String> fixtures)
	{
		/**
		 * Creates a removed condition.
		 *
		 * @param condition the condition as the proposal showed it
		 * @param fixtures  the fixtures, relative to the draft directory with {@code /} separators
		 * @throws NullPointerException     if any of the arguments are null
		 * @throws IllegalArgumentException if {@code condition} is blank, or {@code fixtures} is empty or holds a
		 *                                  blank path
		 */
		public RemovedCondition
		{
			requireThat(condition, "condition").isNotBlank();
			fixtures = List.copyOf(fixtures);
			requireThat(fixtures, "fixtures").isNotEmpty();
			for (String fixture : fixtures)
				requireThat(fixture, "fixture").isNotBlank();
		}
	}
}
