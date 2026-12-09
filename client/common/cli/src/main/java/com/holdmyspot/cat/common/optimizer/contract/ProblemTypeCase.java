package com.holdmyspot.cat.common.optimizer.contract;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import java.util.Map;

/**
 * A made-up case for one problem type, whose correct answer is fixed by construction. The case holds the texts that the
 * role's prompt takes ({@link TierProblemType#inputNames()}).
 * <p>
 * <b>Thread Safety:</b> This class is thread-safe.
 *
 * @param id            the identifier that the problem type's stored cases and measurement records use for the case
 * @param correctAnswer the answer that a session must give: the problem type's label, or
 *     {@link TierProblemType#otherAnswer()}
 * @param input         the case's texts, by name
 */
public record ProblemTypeCase(String id, String correctAnswer, Map<String, String> input)
{
	/**
	 * Creates a case.
	 *
	 * @param id            the case's identifier
	 * @param correctAnswer the correct answer
	 * @param input         the case's texts, by name
	 * @throws NullPointerException     if any argument is null
	 * @throws IllegalArgumentException if {@code id} or {@code correctAnswer} are blank, or {@code input} is empty or
	 *                                  holds a blank name or text
	 */
	public ProblemTypeCase
	{
		requireThat(id, "id").isNotBlank();
		requireThat(correctAnswer, "correctAnswer").isNotBlank();
		requireThat(input, "input").isNotEmpty();
		input.forEach((name, text) ->
		{
			requireThat(name, "name").isNotBlank();
			requireThat(text, name).isNotBlank();
		});
		input = Map.copyOf(input);
	}
}
