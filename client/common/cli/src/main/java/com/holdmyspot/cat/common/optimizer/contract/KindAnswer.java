package com.holdmyspot.cat.common.optimizer.contract;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

/**
 * A session's answer to one kind case, beside the case's correct answer.
 * <p>
 * <b>Thread Safety:</b> This class is thread-safe.
 *
 * @param caseId        the identifier of the kind case
 * @param correctAnswer the case's correct answer
 * @param answer        what the session answered: {@link TierKind#label()} or {@link TierKind#otherAnswer()} of the
 *                      case's kind, or {@value #INVALID} if the session's final response was not a valid answer
 */
public record KindAnswer(String caseId, String correctAnswer, String answer)
{
	/**
	 * The answer that stands for a session whose final response did not satisfy the role's result schema.
	 */
	public static final String INVALID = "invalid";

	/**
	 * Creates an answer.
	 *
	 * @param caseId        the identifier of the kind case
	 * @param correctAnswer the case's correct answer
	 * @param answer        the session's answer
	 * @throws NullPointerException     if any argument is null
	 * @throws IllegalArgumentException if any argument is blank
	 */
	public KindAnswer
	{
		requireThat(caseId, "caseId").isNotBlank();
		requireThat(correctAnswer, "correctAnswer").isNotBlank();
		requireThat(answer, "answer").isNotBlank();
	}

	/**
	 * Indicates whether the session answered as the case requires.
	 *
	 * @return {@code true} if the answer is the correct answer
	 */
	public boolean correct()
	{
		return answer.equals(correctAnswer);
	}
}
