package com.holdmyspot.cat.common.optimizer.contract;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static java.nio.charset.StandardCharsets.UTF_8;

import com.holdmyspot.cat.common.optimizer.inventory.Sha256;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.TreeMap;

/**
 * The problem type cases of one problem type, which the tier mapping stores beside the problem type's entry.
 * <p>
 * The cases have at least {@value #MINIMUM_PER_SIDE} cases whose correct answer is the problem type's label and at
 * least {@value #MINIMUM_PER_SIDE} whose correct answer is {@link TierProblemType#otherAnswer()}, and at least
 * {@value #MINIMUM} cases in all. A problem type with fewer cases than that has no problem type cases.
 * <p>
 * <b>Thread Safety:</b> This class is thread-safe.
 *
 * @param problemType  the problem type that the cases measure
 * @param cases the cases, in the order that a measurement runs them
 */
public record ProblemTypeCases(TierProblemType problemType, List<ProblemTypeCase> cases)
{
	/**
	 * The fewest cases that a problem type has.
	 */
	public static final int MINIMUM = 6;
	/**
	 * The fewest cases of each of the two correct answers.
	 */
	public static final int MINIMUM_PER_SIDE = 3;
	/**
	 * The most cases that a problem type has, which bounds the sessions that each tier runs.
	 */
	public static final int MAXIMUM = 12;

	/**
	 * Creates the cases of a problem type.
	 *
	 * @param problemType  the problem type
	 * @param cases the cases
	 * @throws NullPointerException     if any argument is null
	 * @throws IllegalArgumentException if there are fewer than {@value #MINIMUM} or more than {@value #MAXIMUM} cases,
	 *                                  fewer than {@value #MINIMUM_PER_SIDE} cases of either correct answer, two cases
	 *                                  share an identifier, a case's correct answer is neither of the problem type's two
	 *                                  answers, or a case's input names differ from {@link TierProblemType#inputNames()}
	 */
	public ProblemTypeCases
	{
		requireThat(problemType, "problemType").isNotNull();
		requireThat(cases, "cases").isNotNull();
		cases = List.copyOf(cases);
		requireThat(cases.size(), "cases.size()").isBetween(MINIMUM, MAXIMUM + 1);
		Set<String> ids = new HashSet<>();
		int applies = 0;
		int doesNotApply = 0;
		for (ProblemTypeCase problemTypeCase : cases)
		{
			if (!ids.add(problemTypeCase.id()))
				throw new IllegalArgumentException("Two problem type cases of " + problemType.label() + " have the id '" +
					problemTypeCase.id() + "'");
			if (!problemTypeCase.input().keySet().equals(problemType.inputNames()))
			{
				throw new IllegalArgumentException("The problem type case '" + problemTypeCase.id() + "' of " +
					problemType.label() + " holds " +
					new TreeMap<>(problemTypeCase.input()).keySet() + ", not " + problemType.inputNames().stream().sorted().
					toList());
			}
			if (problemTypeCase.correctAnswer().equals(problemType.label()))
				++applies;
			else if (problemTypeCase.correctAnswer().equals(problemType.otherAnswer()))
				++doesNotApply;
			else
			{
				throw new IllegalArgumentException("The problem type case '" + problemTypeCase.id() + "' of " +
					problemType.label() +
					" has the correct answer '" + problemTypeCase.correctAnswer() + "', which is neither '" +
					problemType.label() +
					"' nor '" + problemType.otherAnswer() + "'");
			}
		}
		if (applies < MINIMUM_PER_SIDE)
		{
			throw new IllegalArgumentException("The problem type cases of " + problemType.label() + " have " + applies +
				" whose correct " +
				"answer is '" + problemType.label() + "', and at least " + MINIMUM_PER_SIDE + " are required");
		}
		if (doesNotApply < MINIMUM_PER_SIDE)
		{
			throw new IllegalArgumentException("The problem type cases of " + problemType.label() + " have " + doesNotApply +
				" whose " +
				"correct answer is '" + problemType.otherAnswer() + "', and at least " + MINIMUM_PER_SIDE + " are required");
		}
	}

	/**
	 * Returns the cases with each voided case replaced by the case at the same position of {@code replacements}.
	 *
	 * @param voided       cases of this set, in any order
	 * @param replacements the replacement of each voided case, in the same order, each with the correct answer of the
	 *                     case that it replaces
	 * @return the cases, with each replacement in the position of the case that it replaces
	 * @throws NullPointerException     if any argument is null
	 * @throws IllegalArgumentException if the lists differ in size, a voided case is not one of these cases, or a
	 *                                  replacement's correct answer differs from the voided case's or its id is
	 *                                  already used
	 */
	public ProblemTypeCases replacing(List<ProblemTypeCase> voided, List<ProblemTypeCase> replacements)
	{
		requireThat(voided, "voided").isNotNull();
		requireThat(replacements, "replacements").size().isEqualTo(voided.size(), "voided.size()");
		List<ProblemTypeCase> updated = new ArrayList<>(cases);
		for (int i = 0; i < voided.size(); ++i)
		{
			int position = updated.indexOf(voided.get(i));
			if (position == -1)
			{
				throw new IllegalArgumentException("The problem type case '" + voided.get(i).id() +
					"' is not one of the cases of " +
					problemType.label());
			}
			ProblemTypeCase replacement = replacements.get(i);
			if (!replacement.correctAnswer().equals(voided.get(i).correctAnswer()))
			{
				throw new IllegalArgumentException("The replacement '" + replacement.id() + "' has the correct answer '" +
					replacement.correctAnswer() + "', but the case '" + voided.get(i).id() + "' that it replaces has '" +
					voided.get(i).correctAnswer() + "'");
			}
			updated.set(position, replacement);
		}
		return new ProblemTypeCases(problemType, updated);
	}

	/**
	 * Returns a digest of the cases, which changes when any case is added, removed or changed.
	 *
	 * @return the SHA-256 digest of the cases, in lower-case hexadecimal
	 */
	public String digest()
	{
		return digest(problemType, cases);
	}

	/**
	 * Returns a digest of cases of a problem type, which changes when any case is added, removed or changed. The cases
	 * need not satisfy the rules of a set of problem type cases.
	 *
	 * @param problemType the problem type
	 * @param cases       the cases
	 * @return the SHA-256 digest of the cases, in lower-case hexadecimal
	 * @throws NullPointerException if any argument is null
	 */
	public static String digest(TierProblemType problemType, List<ProblemTypeCase> cases)
	{
		requireThat(problemType, "problemType").isNotNull();
		requireThat(cases, "cases").isNotNull();
		StringBuilder canonical = new StringBuilder(problemType.label()).append('\n');
		for (ProblemTypeCase problemTypeCase : cases)
		{
			canonical.append(problemTypeCase.id().length()).append(':').append(problemTypeCase.id()).
				append(problemTypeCase.correctAnswer().length()).append(':').append(problemTypeCase.correctAnswer());
			new TreeMap<>(problemTypeCase.input()).forEach((name, text) -> canonical.append(name.length()).append(':').
				append(name).
				append(text.length()).append(':').append(text));
			canonical.append('\n');
		}
		return Sha256.of(canonical.toString().getBytes(UTF_8)).hex();
	}
}
