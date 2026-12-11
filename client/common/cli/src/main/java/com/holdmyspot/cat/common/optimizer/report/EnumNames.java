package com.holdmyspot.cat.common.optimizer.report;

import java.util.Locale;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

/**
 * Converts enum constant names into locale-independent lower case for displayed text and identifiers, and back.
 * <p>
 * A name is read from its lower-case spelling or from the spelling that earlier versions wrote, which has {@code judge}
 * where the name has {@code evaluator}, {@code judged} where it has {@code evaluated}, {@code certified} where it has
 * {@code prompt_certified}, {@code not_certified} where it has {@code prompt_not_certified} and {@code certification}
 * where it has {@code prompt_certification} and {@code made_up_trials} where it has {@code evaluator_trials}.
 */
public final class EnumNames
{
	/**
	 * Prevents instantiation.
	 */
	private EnumNames()
	{
	}

	/**
	 * Returns an enum constant's name in locale-independent lower case, preserving underscores.
	 *
	 * @param value the enum constant whose name is converted
	 * @return the lower-case name
	 * @throws NullPointerException if {@code value} is null
	 */
	public static String lowerCase(Enum<?> value)
	{
		return value.name().toLowerCase(Locale.ROOT);
	}

	/**
	 * Returns an enum constant's name in locale-independent lower case, as earlier versions wrote it.
	 *
	 * @param value the enum constant whose name is converted
	 * @return the lower-case name
	 */
	private static String earlierSpelling(Enum<?> value)
	{
		return lowerCase(value).replace("evaluator_trials", "made_up_trials").replace("evaluated", "judged").
			replace("evaluator", "judge").
			replace("prompt_not_certified", "not_certified").replace("prompt_certified", "certified").
			replace("prompt_certification", "certification");
	}

	/**
	 * Returns the constant whose lower-case name, or whose name in earlier versions, equals a text.
	 *
	 * @param <E>  the constant's type
	 * @param text the lower-case name
	 * @param type the constant's type
	 * @return the constant
	 * @throws NullPointerException     if any of the arguments are null
	 * @throws IllegalArgumentException if no constant of {@code type} has the lower-case name {@code text}, in
	 *                                  either spelling
	 */
	public static <E extends Enum<E>> E parse(String text, Class<E> type)
	{
		requireThat(text, "text").isNotNull();
		for (E constant : type.getEnumConstants())
		{
			if (lowerCase(constant).equals(text) || earlierSpelling(constant).equals(text))
				return constant;
		}
		throw new IllegalArgumentException(text + " is not a " + type.getSimpleName());
	}
}
