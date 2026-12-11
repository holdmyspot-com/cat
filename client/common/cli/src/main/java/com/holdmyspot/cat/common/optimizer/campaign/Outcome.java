package com.holdmyspot.cat.common.optimizer.campaign;

/**
 * The outcome of a prompt certification attempt or a campaign, with the label that the user sees.
 */
public enum Outcome
{
	/**
	 * Every cell (prompt test and trial profile) certified.
	 */
	PROMPT_CERTIFIED("prompt certified"),
	/**
	 * The user kept a candidate proven better than the original prompt system in at least one cell, with none proven
	 * worse and every other cell prompt certified or measured on at least 100 outcomes.
	 */
	IMPROVED_PROMPT_NOT_CERTIFIED("improved, prompt not certified"),
	/**
	 * A cell is proven below the minimum pass rate in the prompt certification attempt.
	 */
	BELOW_MINIMUM("prompt not certified: below minimum"),
	/**
	 * On some assertion of a cell, the candidate is proven to pass more than 5 percentage points less often than the
	 * incumbent with every target prompt file emptied.
	 */
	BELOW_CONTROL("prompt not certified: below control"),
	/**
	 * On some assertion of a cell, the candidate is proven to pass more than 5 percentage points less often than the
	 * incumbent, and no assertion is proven below control.
	 */
	BELOW_INCUMBENT("prompt not certified: below incumbent"),
	/**
	 * A cell reached its trial cap, or could no longer certify within it, without certifying or being proven below the
	 * minimum pass rate.
	 */
	INCONCLUSIVE("prompt not certified: inconclusive"),
	/**
	 * The user stopped a prompt certification attempt to revise the contract.
	 */
	STOPPED_FOR_CONTRACT_REVISION("prompt not certified: stopped for contract revision"),
	/**
	 * A test revision stopped a prompt certification attempt.
	 */
	STOPPED_FOR_TEST_REVISION("prompt not certified: stopped for test revision"),
	/**
	 * The user started a new measurement identity during a prompt certification attempt.
	 */
	TESTING_ENVIRONMENT_CHANGED("prompt not certified: testing environment changed"),
	/**
	 * A remote or MCP response supplies governing instructions.
	 */
	UNSUPPORTED_INSTRUCTION_SOURCE("prompt certification unavailable: unsupported instruction source"),
	/**
	 * A required trial path writes persistent state outside the trial copy, or lacks read-only credentials or a
	 * disposable fixture.
	 */
	INELIGIBLE_TRIAL_EFFECT("prompt certification unavailable: ineligible trial effect"),
	/**
	 * A material requirement produces image, audio or video output.
	 */
	UNSUPPORTED_OUTPUT("prompt certification unavailable: unsupported output"),
	/**
	 * A material obligation needs a follow-up turn chosen from the agent's reply.
	 */
	UNSUPPORTED_TEST_INTERACTION("prompt certification unavailable: unsupported test interaction"),
	/**
	 * A detected dependence between trials invalidates the formal procedure.
	 */
	INVALID_STATISTICAL_ASSUMPTIONS("prompt certification unavailable: invalid statistical assumptions"),
	/**
	 * The user explicitly accepted a candidate without prompt certification.
	 */
	PROMPT_NOT_CERTIFIED("prompt not certified");

	private final String label;

	/**
	 * Creates an outcome.
	 *
	 * @param label the text that the user sees
	 */
	Outcome(String label)
	{
		this.label = label;
	}

	/**
	 * Returns the text that the user sees.
	 *
	 * @return the label
	 */
	public String label()
	{
		return label;
	}

	/**
	 * Indicates whether this outcome reports that prompt certification is unavailable.
	 *
	 * @return {@code true} for the five {@code prompt certification unavailable} outcomes
	 */
	public boolean isUnavailable()
	{
		return switch (this)
		{
			case UNSUPPORTED_INSTRUCTION_SOURCE, INELIGIBLE_TRIAL_EFFECT, UNSUPPORTED_OUTPUT,
				UNSUPPORTED_TEST_INTERACTION, INVALID_STATISTICAL_ASSUMPTIONS -> true;
			case PROMPT_CERTIFIED, IMPROVED_PROMPT_NOT_CERTIFIED, BELOW_MINIMUM, BELOW_CONTROL, BELOW_INCUMBENT, INCONCLUSIVE,
				STOPPED_FOR_CONTRACT_REVISION, STOPPED_FOR_TEST_REVISION, TESTING_ENVIRONMENT_CHANGED,
				PROMPT_NOT_CERTIFIED -> false;
		};
	}
}
