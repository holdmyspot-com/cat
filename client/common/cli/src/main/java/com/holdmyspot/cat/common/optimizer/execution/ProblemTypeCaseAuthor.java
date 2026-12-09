package com.holdmyspot.cat.common.optimizer.execution;

import com.holdmyspot.cat.common.optimizer.contract.ProblemTypeCase;
import com.holdmyspot.cat.common.optimizer.contract.ProblemTypeCases;
import com.holdmyspot.cat.common.optimizer.contract.TierProblemType;

import java.io.IOException;
import java.util.List;

/**
 * Writes the problem type cases that measure a problem type, and the replacements for the cases that a measurement
 * voided.
 * <p>
 * The author sees no tier's answers: a replacement is written from the voided case alone.
 */
public interface ProblemTypeCaseAuthor
{
	/**
	 * Writes the problem type cases of a problem type.
	 *
	 * @param problemType the problem type
	 * @return the cases
	 * @throws NullPointerException if {@code problemType} is null
	 * @throws IOException          if the cases cannot be written or are invalid
	 * @throws InterruptedException if the thread is interrupted while it waits
	 */
	ProblemTypeCases write(TierProblemType problemType) throws IOException, InterruptedException;

	/**
	 * Writes a replacement for each voided case, with the voided case's correct answer.
	 *
	 * @param problemType   the problem type
	 * @param voided the voided cases
	 * @return the replacements, in the order of {@code voided}
	 * @throws NullPointerException if any argument is null
	 * @throws IOException          if the replacements cannot be written or are invalid
	 * @throws InterruptedException if the thread is interrupted while it waits
	 */
	List<ProblemTypeCase> replace(TierProblemType problemType, List<ProblemTypeCase> voided) throws IOException,
		InterruptedException;
}
