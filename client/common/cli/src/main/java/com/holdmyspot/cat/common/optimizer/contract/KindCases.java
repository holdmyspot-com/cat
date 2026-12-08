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
 * The kind cases of one kind, which the tier mapping stores beside the kind's entry.
 * <p>
 * The cases have at least {@value #MINIMUM_PER_SIDE} cases whose correct answer is the kind's label and at least
 * {@value #MINIMUM_PER_SIDE} whose correct answer is {@link TierKind#otherAnswer()}, and at least {@value #MINIMUM}
 * cases in all. A kind with fewer cases than that has no kind cases.
 * <p>
 * <b>Thread Safety:</b> This class is thread-safe.
 *
 * @param kind  the kind that the cases measure
 * @param cases the cases, in the order that a measurement runs them
 */
public record KindCases(TierKind kind, List<KindCase> cases)
{
	/**
	 * The fewest cases that a kind has.
	 */
	public static final int MINIMUM = 6;
	/**
	 * The fewest cases of each of the two correct answers.
	 */
	public static final int MINIMUM_PER_SIDE = 3;
	/**
	 * The most cases that a kind has, which bounds the sessions that each tier runs.
	 */
	public static final int MAXIMUM = 12;

	/**
	 * Creates the cases of a kind.
	 *
	 * @param kind  the kind
	 * @param cases the cases
	 * @throws NullPointerException     if any argument is null
	 * @throws IllegalArgumentException if there are fewer than {@value #MINIMUM} or more than {@value #MAXIMUM} cases,
	 *                                  fewer than {@value #MINIMUM_PER_SIDE} cases of either correct answer, two cases
	 *                                  share an identifier, a case's correct answer is neither of the kind's two
	 *                                  answers, or a case's input names differ from {@link TierKind#inputNames()}
	 */
	public KindCases
	{
		requireThat(kind, "kind").isNotNull();
		requireThat(cases, "cases").isNotNull();
		cases = List.copyOf(cases);
		requireThat(cases.size(), "cases.size()").isBetween(MINIMUM, MAXIMUM + 1);
		Set<String> ids = new HashSet<>();
		int applies = 0;
		int doesNotApply = 0;
		for (KindCase kindCase : cases)
		{
			if (!ids.add(kindCase.id()))
				throw new IllegalArgumentException("Two kind cases of " + kind.label() + " have the id '" +
					kindCase.id() + "'");
			if (!kindCase.input().keySet().equals(kind.inputNames()))
			{
				throw new IllegalArgumentException("The kind case '" + kindCase.id() + "' of " + kind.label() + " holds " +
					new TreeMap<>(kindCase.input()).keySet() + ", not " + kind.inputNames().stream().sorted().toList());
			}
			if (kindCase.correctAnswer().equals(kind.label()))
				++applies;
			else if (kindCase.correctAnswer().equals(kind.otherAnswer()))
				++doesNotApply;
			else
			{
				throw new IllegalArgumentException("The kind case '" + kindCase.id() + "' of " + kind.label() +
					" has the correct answer '" + kindCase.correctAnswer() + "', which is neither '" + kind.label() +
					"' nor '" + kind.otherAnswer() + "'");
			}
		}
		if (applies < MINIMUM_PER_SIDE)
		{
			throw new IllegalArgumentException("The kind cases of " + kind.label() + " have " + applies + " whose correct " +
				"answer is '" + kind.label() + "', and at least " + MINIMUM_PER_SIDE + " are required");
		}
		if (doesNotApply < MINIMUM_PER_SIDE)
		{
			throw new IllegalArgumentException("The kind cases of " + kind.label() + " have " + doesNotApply + " whose " +
				"correct answer is '" + kind.otherAnswer() + "', and at least " + MINIMUM_PER_SIDE + " are required");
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
	public KindCases replacing(List<KindCase> voided, List<KindCase> replacements)
	{
		requireThat(voided, "voided").isNotNull();
		requireThat(replacements, "replacements").size().isEqualTo(voided.size(), "voided.size()");
		List<KindCase> updated = new ArrayList<>(cases);
		for (int i = 0; i < voided.size(); ++i)
		{
			int position = updated.indexOf(voided.get(i));
			if (position == -1)
			{
				throw new IllegalArgumentException("The kind case '" + voided.get(i).id() + "' is not one of the cases of " +
					kind.label());
			}
			KindCase replacement = replacements.get(i);
			if (!replacement.correctAnswer().equals(voided.get(i).correctAnswer()))
			{
				throw new IllegalArgumentException("The replacement '" + replacement.id() + "' has the correct answer '" +
					replacement.correctAnswer() + "', but the case '" + voided.get(i).id() + "' that it replaces has '" +
					voided.get(i).correctAnswer() + "'");
			}
			updated.set(position, replacement);
		}
		return new KindCases(kind, updated);
	}

	/**
	 * Returns a digest of the cases, which changes when any case is added, removed or changed.
	 *
	 * @return the SHA-256 digest of the cases, in lower-case hexadecimal
	 */
	public String digest()
	{
		StringBuilder canonical = new StringBuilder(kind.label()).append('\n');
		for (KindCase kindCase : cases)
		{
			canonical.append(kindCase.id().length()).append(':').append(kindCase.id()).
				append(kindCase.correctAnswer().length()).append(':').append(kindCase.correctAnswer());
			new TreeMap<>(kindCase.input()).forEach((name, text) -> canonical.append(name.length()).append(':').append(name).
				append(text.length()).append(':').append(text));
			canonical.append('\n');
		}
		return Sha256.of(canonical.toString().getBytes(UTF_8)).hex();
	}
}
