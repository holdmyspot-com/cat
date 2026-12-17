package com.holdmyspot.cat.common.optimizer.port;

import java.util.Locale;

/**
 * The kind of work that a nested session performs.
 */
public enum SessionRole
{
	/**
	 * Runs one logical trial's turn sequence against a staged candidate.
	 */
	TRIAL,
	/**
	 * Evaluates one trial's evidence against the frozen rubric.
	 */
	EVALUATOR,
	/**
	 * Decides whether a failed development trial left the user without the turn's result.
	 */
	TRIAL_FAILURE_CLASSIFIER,
	/**
	 * Ranks the editing approaches for one cell before its round reserves prompt authors.
	 */
	PROMPT_APPROACH_RANKER,
	/**
	 * Edits a copy of the working candidate in response to failure evidence.
	 */
	PROMPT_AUTHOR,
	/**
	 * Inspects the prompt system and proposes a contract.
	 */
	CONTRACT_AUTHOR,
	/**
	 * Writes evaluator trials for one evaluated assertion, from material in its brief alone, and the problem type cases
	 * that measure a problem type's tier.
	 */
	EVALUATOR_TRIALS_AUTHOR,
	/**
	 * Settles the disagreements on an evaluated assertion's assertion tuning trials by rewriting its text, changing a
	 * trial's expected verdict or marking a trial faulty, and repairs a tuned text in which a refusal analysis found the
	 * cause of assertion evaluators' refused answers.
	 */
	ASSERTION_REWRITER,
	/**
	 * Writes, for each condition of one tuned assertion text, an altered text with that condition removed or negated,
	 * from that text with its requirement and evidence scope alone.
	 */
	ALTERED_TEXT_AUTHOR,
	/**
	 * Finds where the cause of an assertion evaluator's answer that CAT refused lies, from the refused answers, the
	 * evaluator's prompt, the assertion and the test case, and proposes a change there.
	 */
	EVALUATOR_REFUSAL_ANALYST;

	/**
	 * Returns the role's name as the token usage profile spells it.
	 *
	 * @return the lower-case name, with a space between words
	 */
	public String label()
	{
		return name().toLowerCase(Locale.ROOT).replace('_', ' ');
	}
}
