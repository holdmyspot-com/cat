package com.holdmyspot.cat.common.optimizer.contract;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import java.util.Locale;
import java.util.Optional;

/**
 * The cells that prompt certification tests and that a claim covers: the weakest cell only unless the user chooses
 * another at confirmation.
 * <p>
 * A test with one cell is prompt certified in that cell under every choice.
 */
public enum PromptCertificationScope
{
	/**
	 * Each test's weakest cell only: the lowest effort of the least capable model among the latest versions.
	 */
	WEAKEST_CELL("each test's weakest cell only"),
	/**
	 * Every cell of each model family's latest version.
	 */
	LATEST_VERSIONS("every cell of each model family's latest version"),
	/**
	 * The cells that the user described in revision feedback.
	 */
	DESCRIBED("the cells that you described in revision feedback");

	private final String summary;

	/**
	 * Creates a choice.
	 *
	 * @param summary the cells that the choice covers, as a phrase
	 */
	PromptCertificationScope(String summary)
	{
		this.summary = summary;
	}

	/**
	 * Returns the identifier that the {@code approve} command accepts.
	 *
	 * @return the identifier, such as {@code weakest_cell}
	 */
	public String id()
	{
		return name().toLowerCase(Locale.ROOT);
	}

	/**
	 * Returns the cells that the choice covers.
	 *
	 * @return a phrase, such as {@code each test's weakest cell only}
	 */
	public String summary()
	{
		return summary;
	}

	/**
	 * Returns the choice that an identifier names.
	 *
	 * @param id an identifier that the {@code approve} command received
	 * @return the choice, or empty if no choice has this identifier
	 * @throws NullPointerException if {@code id} is null
	 */
	public static Optional<PromptCertificationScope> fromId(String id)
	{
		requireThat(id, "id").isNotNull();
		for (PromptCertificationScope scope : values())
		{
			if (scope.id().equals(id))
				return Optional.of(scope);
		}
		return Optional.empty();
	}

	/**
	 * Describes every choice for a message that asks the user to choose one.
	 *
	 * @return text such as {@code weakest_cell (each test's weakest cell only), ...}
	 */
	public static String choices()
	{
		PromptCertificationScope[] scopes = values();
		StringBuilder text = new StringBuilder();
		for (int i = 0; i < scopes.length; ++i)
		{
			if (i == scopes.length - 1)
				text.append(" or ");
			else if (i > 0)
				text.append(", ");
			text.append(scopes[i].id()).append(" (").append(scopes[i].summary).append(')');
		}
		return text.toString();
	}
}
