package com.holdmyspot.cat.common.optimizer.campaign;

import java.util.Optional;

/**
 * The outcome that a delivery's entry in the prompt certification history is labelled with.
 */
public enum DeliveryLabel
{
	/**
	 * A prompt certified candidate was delivered.
	 */
	PROMPT_CERTIFIED("prompt certified", "certified"),
	/**
	 * A candidate proven better than the incumbent, but prompt not certified, was kept and delivered.
	 */
	IMPROVED_PROMPT_NOT_CERTIFIED("improved, prompt not certified", "improved, not certified"),
	/**
	 * The user explicitly accepted a prompt-uncertified candidate.
	 */
	PROMPT_NOT_CERTIFIED("prompt not certified", "not certified"),
	/**
	 * The user kept the incumbent, and only the prompt tests were delivered.
	 */
	INCUMBENT_KEPT("incumbent kept", "incumbent kept");

	private final String label;
	private final String earlierLabel;

	/**
	 * Creates a label.
	 *
	 * @param label        the text that the user sees
	 * @param earlierLabel the text that earlier versions of CAT showed and stored, which {@link #fromLabel(String)}
	 *                     still reads
	 */
	DeliveryLabel(String label, String earlierLabel)
	{
		this.label = label;
		this.earlierLabel = earlierLabel;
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
	 * Returns the label of a delivery.
	 *
	 * @param outcome the label of the delivery request, or {@code null} if the user kept the incumbent
	 * @return the label
	 * @throws IllegalArgumentException if {@code outcome} never accompanies a delivered candidate
	 */
	public static DeliveryLabel of(Outcome outcome)
	{
		if (outcome == null)
			return INCUMBENT_KEPT;
		return switch (outcome)
		{
			case PROMPT_CERTIFIED -> PROMPT_CERTIFIED;
			case IMPROVED_PROMPT_NOT_CERTIFIED -> IMPROVED_PROMPT_NOT_CERTIFIED;
			case PROMPT_NOT_CERTIFIED -> PROMPT_NOT_CERTIFIED;
			case BELOW_MINIMUM, BELOW_CONTROL, BELOW_INCUMBENT, INCONCLUSIVE, STOPPED_FOR_CONTRACT_REVISION,
				STOPPED_FOR_TEST_REVISION, TESTING_ENVIRONMENT_CHANGED, UNSUPPORTED_INSTRUCTION_SOURCE,
				INELIGIBLE_TRIAL_EFFECT, UNSUPPORTED_OUTPUT, UNSUPPORTED_TEST_INTERACTION,
				INVALID_STATISTICAL_ASSUMPTIONS -> throw new IllegalArgumentException("A delivery is never labelled \"" +
				outcome.label() + "\".");
		};
	}

	/**
	 * Returns the label that a text names, in the wording that CAT shows or in the wording that earlier versions
	 * showed and stored.
	 *
	 * @param label the text that the user sees
	 * @return the label, or empty if no label has that text
	 * @throws NullPointerException if {@code label} is null
	 */
	public static Optional<DeliveryLabel> fromLabel(String label)
	{
		for (DeliveryLabel value : values())
		{
			if (value.label.equals(label) || value.earlierLabel.equals(label))
				return Optional.of(value);
		}
		return Optional.empty();
	}
}
