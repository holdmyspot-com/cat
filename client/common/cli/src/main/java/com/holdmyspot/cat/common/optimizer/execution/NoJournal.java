package com.holdmyspot.cat.common.optimizer.execution;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.optimizer.contract.ProblemTypeCase;

import java.util.List;
import java.util.Optional;

/**
 * A journal that remembers nothing.
 * <p>
 * <b>Thread Safety:</b> This class is thread-safe.
 */
final class NoJournal implements TierJournal
{
	static final NoJournal INSTANCE = new NoJournal();

	/**
	 * Creates the journal.
	 */
	private NoJournal()
	{
	}

	@Override
	public Optional<String> answer(String key)
	{
		requireThat(key, "key").isNotNull();
		return Optional.empty();
	}

	@Override
	public void recordAnswer(String key, String answer)
	{
		requireThat(key, "key").isNotNull();
		requireThat(answer, "answer").isNotNull();
	}

	@Override
	public Optional<List<ProblemTypeCase>> cases(String key)
	{
		requireThat(key, "key").isNotNull();
		return Optional.empty();
	}

	@Override
	public void recordCases(String key, List<ProblemTypeCase> cases)
	{
		requireThat(key, "key").isNotNull();
		requireThat(cases, "cases").isNotNull();
	}
}
