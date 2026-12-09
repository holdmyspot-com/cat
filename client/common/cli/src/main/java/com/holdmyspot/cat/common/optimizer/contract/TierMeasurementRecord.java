package com.holdmyspot.cat.common.optimizer.contract;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import java.util.List;

/**
 * The record of how a problem type's tier was measured: each round's tier runs, the problem type cases that were
 * voided, and a digest of the problem type cases that the last round ran.
 * <p>
 * A round runs each tier in order from {@link AgentTier#LOW} and ends at the first tier that answers every case
 * correctly, or after {@link AgentTier#HIGH} when none does. A second round exists only after a replacement round.
 * <p>
 * <b>Thread Safety:</b> This class is thread-safe.
 *
 * @param rounds      the rounds, in the order that they ran; each holds the runs of its tiers in the order of the tiers
 * @param voidedCases the problem type cases that all three tiers answered wrongly with the same answer, which the
 *                    replacement round replaced; empty if no case was void
 * @param casesDigest the {@link ProblemTypeCases#digest() digest} of the problem type cases that the last round ran
 */
public record TierMeasurementRecord(List<List<TierRun>> rounds, List<ProblemTypeCase> voidedCases, String casesDigest)
{
	/**
	 * Creates a record.
	 *
	 * @param rounds      the rounds
	 * @param voidedCases the voided problem type cases
	 * @param casesDigest the digest of the problem type cases of the last round
	 * @throws NullPointerException     if any argument is null
	 * @throws IllegalArgumentException if there are no rounds or more than two, a round has no run, a round's tiers are
	 *                                  not in ascending order without repeats, a round runs a tier after a tier that
	 *                                  answered every case correctly, or {@code casesDigest} is blank
	 */
	public TierMeasurementRecord
	{
		requireThat(rounds, "rounds").isNotNull();
		requireThat(voidedCases, "voidedCases").isNotNull();
		requireThat(casesDigest, "casesDigest").isNotBlank();
		requireThat(rounds.size(), "rounds.size()").isBetween(1, 3);
		rounds = rounds.stream().map(List::copyOf).toList();
		voidedCases = List.copyOf(voidedCases);
		for (List<TierRun> round : rounds)
		{
			requireThat(round, "round").isNotEmpty();
			for (int i = 1; i < round.size(); ++i)
			{
				requireThat(round.get(i).tier(), "tier").isGreaterThan(round.get(i - 1).tier(), "previousTier");
				if (round.get(i - 1).answeredAllCorrectly())
					throw new IllegalArgumentException("A round runs no tier after the tier that answered every case");
			}
		}
	}

	/**
	 * Returns the runs of the last round, which decides the entry's tier.
	 *
	 * @return the runs, in the order of the tiers
	 */
	public List<TierRun> lastRound()
	{
		return rounds.getLast();
	}

	/**
	 * Indicates whether a tier answered every problem type case correctly in the last round.
	 *
	 * @return {@code true} if the last run of the last round answered every case correctly; {@code false} if no tier did
	 */
	public boolean passed()
	{
		return lastRound().getLast().answeredAllCorrectly();
	}
}
