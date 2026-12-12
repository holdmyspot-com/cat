package com.holdmyspot.cat.common.optimizer.execution;

import com.holdmyspot.cat.common.optimizer.contract.ProblemTypeCase;

import java.io.IOException;
import java.util.List;
import java.util.Optional;

/**
 * Remembers the results of the sessions that a tier measurement completed, so that a measurement that is run again
 * after a failure repeats none of them. Each result belongs to one key that names the work that produced it, such as
 * one problem type case asked of one tier, and not to the order in which the work ran.
 * <p>
 * <b>Thread Safety:</b> Implementations are thread-safe.
 */
public interface TierJournal
{
	/**
	 * Returns a journal that remembers nothing.
	 *
	 * @return the journal
	 */
	static TierJournal none()
	{
		return NoJournal.INSTANCE;
	}

	/**
	 * Returns the answer that a session gave.
	 *
	 * @param key the key of the session's work
	 * @return the answer, or empty if the journal has none for the key
	 * @throws NullPointerException if {@code key} is null
	 * @throws IOException          if the journal cannot be read
	 */
	Optional<String> answer(String key) throws IOException;

	/**
	 * Remembers the answer that a session gave.
	 *
	 * @param key    the key of the session's work
	 * @param answer the answer
	 * @throws NullPointerException if any argument is null
	 * @throws IOException          if the journal cannot be written
	 */
	void recordAnswer(String key, String answer) throws IOException;

	/**
	 * Returns the cases that the contract author wrote.
	 *
	 * @param key the key of the author's work
	 * @return the cases, or empty if the journal has none for the key
	 * @throws NullPointerException if {@code key} is null
	 * @throws IOException          if the journal cannot be read
	 */
	Optional<List<ProblemTypeCase>> cases(String key) throws IOException;

	/**
	 * Remembers the cases that the contract author wrote.
	 *
	 * @param key   the key of the author's work
	 * @param cases the cases
	 * @throws NullPointerException if any argument is null
	 * @throws IOException          if the journal cannot be written
	 */
	void recordCases(String key, List<ProblemTypeCase> cases) throws IOException;
}
