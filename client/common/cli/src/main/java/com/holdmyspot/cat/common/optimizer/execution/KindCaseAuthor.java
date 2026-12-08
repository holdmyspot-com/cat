package com.holdmyspot.cat.common.optimizer.execution;

import com.holdmyspot.cat.common.optimizer.contract.KindCase;
import com.holdmyspot.cat.common.optimizer.contract.KindCases;
import com.holdmyspot.cat.common.optimizer.contract.TierKind;

import java.io.IOException;
import java.util.List;

/**
 * Writes the kind cases that measure a kind, and the replacements for the cases that a measurement voided.
 * <p>
 * The author sees no tier's answers: a replacement is written from the voided case alone.
 */
public interface KindCaseAuthor
{
	/**
	 * Writes the kind cases of a kind.
	 *
	 * @param kind the kind
	 * @return the cases
	 * @throws NullPointerException if {@code kind} is null
	 * @throws IOException          if the cases cannot be written or are invalid
	 * @throws InterruptedException if the thread is interrupted while it waits
	 */
	KindCases write(TierKind kind) throws IOException, InterruptedException;

	/**
	 * Writes a replacement for each voided case, with the voided case's correct answer.
	 *
	 * @param kind   the kind
	 * @param voided the voided cases
	 * @return the replacements, in the order of {@code voided}
	 * @throws NullPointerException if any argument is null
	 * @throws IOException          if the replacements cannot be written or are invalid
	 * @throws InterruptedException if the thread is interrupted while it waits
	 */
	List<KindCase> replace(TierKind kind, List<KindCase> voided) throws IOException, InterruptedException;
}
